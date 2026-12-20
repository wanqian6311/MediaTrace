package com.mediatrace.mobile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 对应 MediaTrace 原生服务（native-host Program.cs）的 DLNA 实现：
 * SSDP 搜索、设备描述读取、SOAP 投屏/进度/快进，以及带自定义请求头的媒体探测请求。
 * 纯 Java 实现，不依赖 Android API。
 */
public final class DlnaClient {
    private DlnaClient() {}

    private static final String SSDP_HOST = "239.255.255.250";
    private static final int SSDP_PORT = 1900;
    private static final String[] SEARCH_TARGETS = {
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:schemas-upnp-org:service:AVTransport:1",
            "ssdp:all"
    };

    public interface LogSink {
        void log(String line);
    }

    // ---------------------------------------------------------------------
    // HTTP 基础请求
    // ---------------------------------------------------------------------

    private static HttpURLConnection open(String url, Map<String, String> headers, String range) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(10000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept-Encoding", "identity");
        if (range != null) connection.setRequestProperty("Range", range);
        for (Map.Entry<String, String> entry : DlnaCore.normalizeHeaders(headers).entrySet()) {
            connection.setRequestProperty(entry.getKey(), entry.getValue());
        }
        return connection;
    }

    private static byte[] readLimited(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int remaining = limit;
        try {
            while (remaining > 0) {
                int count = input.read(buffer, 0, Math.min(buffer.length, remaining));
                if (count <= 0) break;
                output.write(buffer, 0, count);
                remaining -= count;
            }
        } finally {
            input.close();
        }
        return output.toByteArray();
    }

    /** 以 UTF-8 读取文本，最多读取 maxBytes 字节。非 2xx 抛出 IOException。 */
    public static String fetchText(String url, Map<String, String> headers, int maxBytes) throws IOException {
        HttpURLConnection connection = open(url, headers, null);
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            return new String(readLimited(connection.getInputStream(), maxBytes), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }

    public static MediaProbe.RangeResult fetchBytes(String url, String range, Map<String, String> headers, int maxBytes) throws IOException {
        HttpURLConnection connection = open(url, headers, range);
        try {
            int code = connection.getResponseCode();
            if (code != 200 && code != 206) throw new IOException("HTTP " + code);
            MediaProbe.RangeResult result = new MediaProbe.RangeResult();
            result.buffer = readLimited(connection.getInputStream(), maxBytes);
            result.partial = code == 206;
            return result;
        } finally {
            connection.disconnect();
        }
    }

    public static MediaProbe.TextFetcher textFetcher(final Map<String, String> headers) {
        return new MediaProbe.TextFetcher() {
            @Override public String fetchText(String url) throws Exception {
                return DlnaClient.fetchText(url, headers, 2 * 1024 * 1024);
            }
        };
    }

    public static MediaProbe.RangeFetcher rangeFetcher(final Map<String, String> headers) {
        return new MediaProbe.RangeFetcher() {
            @Override public MediaProbe.RangeResult fetchRange(String url, String range) throws Exception {
                return DlnaClient.fetchBytes(url, range, headers, MediaCore.HEAD_BYTES);
            }
        };
    }

    public static MediaProbe.LimitedFetcher limitedFetcher(final Map<String, String> headers) {
        return new MediaProbe.LimitedFetcher() {
            @Override public byte[] fetchLimited(String url, int byteLimit) throws Exception {
                return DlnaClient.fetchBytes(url, "bytes=0-" + (byteLimit - 1), headers, byteLimit).buffer;
            }
        };
    }

    // ---------------------------------------------------------------------
    // SSDP 搜索
    // ---------------------------------------------------------------------

    public static List<DlnaDevice> discover(LogSink logSink) throws Exception {
        final LogSink sink = logSink == null ? new LogSink() { @Override public void log(String line) {} } : logSink;
        final Set<String> locations = Collections.synchronizedSet(new HashSet<String>());
        List<InetAddress> addresses = localIpv4Addresses();
        if (addresses.isEmpty()) throw new IOException("没有可用于 SSDP 搜索的 IPv4 局域网接口");
        sink.log("发现 " + addresses.size() + " 个局域网 IPv4 地址，开始发送 M-SEARCH");
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, addresses.size()));
        List<Future<?>> futures = new ArrayList<>();
        for (final InetAddress address : addresses) {
            futures.add(pool.submit(new Runnable() {
                @Override public void run() {
                    try {
                        searchOnInterface(address, locations, sink);
                    } catch (Exception error) {
                        sink.log("[网卡 " + address.getHostAddress() + "] 搜索失败：" + error.getMessage());
                    }
                }
            }));
        }
        for (Future<?> future : futures) {
            try { future.get(8, TimeUnit.SECONDS); } catch (Exception ignored) { /* 单个网卡超时不影响整体 */ }
        }
        pool.shutdownNow();

        List<String> locationList = new ArrayList<>(locations);
        if (locationList.isEmpty()) {
            sink.log("未收到任何 SSDP 响应");
            return new ArrayList<>();
        }
        List<DlnaDevice> devices = new ArrayList<>();
        ExecutorService loaders = Executors.newFixedThreadPool(Math.min(4, locationList.size()));
        List<Future<DlnaDevice>> loading = new ArrayList<>();
        for (final String location : locationList) {
            loading.add(loaders.submit(new Callable<DlnaDevice>() {
                @Override public DlnaDevice call() {
                    try {
                        String xml = fetchText(location, null, 512 * 1024);
                        DlnaDevice device = DlnaCore.parseDlnaDescription(xml, location);
                        sink.log("解析成功：" + device.name + " (" + device.host + ")");
                        return device;
                    } catch (Exception error) {
                        sink.log("[忽略] " + location + "：" + error.getMessage());
                        return null;
                    }
                }
            }));
        }
        Set<String> seenIds = new HashSet<>();
        for (Future<DlnaDevice> future : loading) {
            try {
                DlnaDevice device = future.get(12, TimeUnit.SECONDS);
                if (device != null && seenIds.add(device.id.toLowerCase(Locale.ROOT))) devices.add(device);
            } catch (Exception ignored) { /* 忽略异常设备描述 */ }
        }
        loaders.shutdownNow();
        return devices;
    }

    private static List<InetAddress> localIpv4Addresses() {
        List<InetAddress> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) return result;
            for (NetworkInterface networkInterface : Collections.list(interfaces)) {
                if (!networkInterface.isUp() || networkInterface.isLoopback() || !networkInterface.supportsMulticast()) continue;
                for (InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
                    if (!(address instanceof Inet4Address) || address.isLoopbackAddress() || address.isAnyLocalAddress()) continue;
                    if (seen.add(address.getHostAddress())) result.add(address);
                }
            }
        } catch (Exception ignored) { /* 枚举失败时返回已收集到的地址 */ }
        return result;
    }

    private static void searchOnInterface(InetAddress localAddress, Set<String> locations, LogSink sink) throws IOException {
        MulticastSocket socket = null;
        try {
            socket = new MulticastSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(localAddress, 0));
            NetworkInterface networkInterface = NetworkInterface.getByInetAddress(localAddress);
            if (networkInterface != null) socket.setNetworkInterface(networkInterface);
            socket.setTimeToLive(2);
            try { socket.setLoopbackMode(false); } catch (Exception ignored) { /* 某些设备不支持 */ }
            InetAddress group = InetAddress.getByName(SSDP_HOST);
            InetSocketAddress target = new InetSocketAddress(group, SSDP_PORT);
            List<byte[]> requests = new ArrayList<>();
            for (String st : SEARCH_TARGETS) {
                String message = "M-SEARCH * HTTP/1.1\r\nHOST: " + SSDP_HOST + ":" + SSDP_PORT
                        + "\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + st + "\r\n\r\n";
                requests.add(message.getBytes(StandardCharsets.US_ASCII));
            }
            for (byte[] request : requests) socket.send(new DatagramPacket(request, request.length, target));
            sink.log("[网卡 " + localAddress.getHostAddress() + "] 已发送 M-SEARCH");
            try { Thread.sleep(120); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            for (byte[] request : requests) socket.send(new DatagramPacket(request, request.length, target));

            long deadline = System.currentTimeMillis() + 4000;
            socket.setSoTimeout(300);
            byte[] buffer = new byte[4096];
            while (System.currentTimeMillis() < deadline) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    String response = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                    for (String line : response.replace("\r\n", "\n").split("\n")) {
                        if (!line.toLowerCase(Locale.ROOT).startsWith("location:")) continue;
                        String location = line.substring(line.indexOf(':') + 1).trim();
                        if (location.startsWith("http://") || location.startsWith("https://")) {
                            if (locations.add(location)) sink.log("收到 LOCATION：" + location);
                        }
                    }
                } catch (SocketTimeoutException ignored) {
                    /* 继续等待直到总超时 */
                } catch (IOException error) {
                    break;
                }
            }
        } finally {
            if (socket != null) socket.close();
        }
    }

    // ---------------------------------------------------------------------
    // 手动添加设备
    // ---------------------------------------------------------------------

    public static DlnaDevice resolveManualDevice(String name, String address) throws IOException {
        String input = address == null ? "" : address.trim();
        if (input.isEmpty()) throw new IllegalArgumentException("请输入设备描述地址或 AVTransport Control URL");
        URL parsed;
        try {
            parsed = new URL(input);
        } catch (Exception e) {
            throw new IllegalArgumentException("设备地址格式不正确");
        }
        if (!"http".equalsIgnoreCase(parsed.getProtocol()) && !"https".equalsIgnoreCase(parsed.getProtocol())) {
            throw new IllegalArgumentException("设备地址需要以 http:// 或 https:// 开头");
        }
        try {
            String text = fetchText(parsed.toString(), null, 512 * 1024);
            if (Pattern.compile("<(?:[\\w-]+:)?(?:root|device)\\b", Pattern.CASE_INSENSITIVE).matcher(text).find()) {
                DlnaDevice resolved = DlnaCore.parseDlnaDescription(text, parsed.toString());
                if (name != null && !name.trim().isEmpty()) resolved.name = name.trim();
                resolved.manual = true;
                return resolved;
            }
        } catch (Exception ignored) {
            /* 不是设备描述时按 Control URL 直接使用（与扩展 resolveManualDevice 一致） */
        }
        DlnaDevice device = new DlnaDevice();
        device.id = UUID.randomUUID().toString();
        device.name = name == null || name.trim().isEmpty() ? "DLNA 设备" : name.trim();
        device.location = "";
        device.controlURL = parsed.toString();
        device.host = parsed.getAuthority();
        device.manual = true;
        return device;
    }

    // ---------------------------------------------------------------------
    // AVTransport SOAP
    // ---------------------------------------------------------------------

    public static void cast(DlnaDevice device, String url, String audioUrl, String kind, String title,
                            Map<String, String> headers) throws IOException {
        requireControl(device);
        soap(device, "SetAVTransportURI", DlnaCore.buildSetUriEnvelope(url, audioUrl, kind, title, headers));
        soap(device, "Play", DlnaCore.buildPlayEnvelope());
    }

    public static double[] position(DlnaDevice device) throws IOException {
        requireControl(device);
        String xml = soap(device, "GetPositionInfo", DlnaCore.buildPositionEnvelope());
        return DlnaCore.parsePositionInfo(xml);
    }

    public static void seek(DlnaDevice device, double seconds) throws IOException {
        requireControl(device);
        soap(device, "Seek", DlnaCore.buildSeekEnvelope(seconds));
    }

    public static void stop(DlnaDevice device) throws IOException {
        requireControl(device);
        soap(device, "Stop", DlnaCore.buildStopEnvelope());
    }

    private static void requireControl(DlnaDevice device) throws IOException {
        if (device == null || device.controlURL == null || device.controlURL.isEmpty()) {
            throw new IOException("设备缺少 AVTransport 控制地址");
        }
    }

    private static String soap(DlnaDevice device, String action, String envelope) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(device.controlURL).openConnection(Proxy.NO_PROXY);
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(10000);
        connection.setDoOutput(true);
        connection.setUseCaches(false);
        connection.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
        connection.setRequestProperty("SOAPACTION", "\"" + DlnaCore.AVTRANSPORT_URN + "#" + action + "\"");
        try {
            byte[] body = envelope.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            OutputStream output = connection.getOutputStream();
            try { output.write(body); } finally { output.close(); }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                String detail = "";
                try {
                    InputStream errorStream = connection.getErrorStream();
                    if (errorStream != null) detail = new String(readLimited(errorStream, 4096), StandardCharsets.UTF_8);
                } catch (Exception ignored) { /* 忽略错误响应体读取失败 */ }
                if (detail.length() > 200) detail = detail.substring(0, 200);
                throw new IOException("DLNA " + action + " failed, HTTP " + code + (detail.isEmpty() ? "" : " " + detail.replaceAll("\\s+", " ")));
            }
            InputStream input = connection.getInputStream();
            String response = input == null ? "" : new String(readLimited(input, 256 * 1024), StandardCharsets.UTF_8);
            return response;
        } finally {
            connection.disconnect();
        }
    }

    /** 供调试/日志使用：去掉 XML 标签后的简单文本。 */
    public static String stripTags(String xml) {
        if (xml == null) return "";
        return xml.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
    }

    static String safe(Map<String, String> headers) {
        return headers == null ? "" : new LinkedHashMap<>(headers).toString();
    }
}
