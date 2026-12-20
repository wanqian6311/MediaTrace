package com.mediatrace.mobile;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 MediaTrace 的 src/core/dlna.js 与 native-host Program.cs 移植的 DLNA 协议辅助逻辑。
 * 不依赖 Android API。
 */
public final class DlnaCore {
    private DlnaCore() {}

    public static final String AVTRANSPORT_URN = "urn:schemas-upnp-org:service:AVTransport:1";

    private static final String[][] CANONICAL_HEADERS = {
            {"referer", "Referer"}, {"origin", "Origin"}, {"user-agent", "User-Agent"},
            {"cookie", "Cookie"}, {"authorization", "Authorization"}
    };

    // ---------------------------------------------------------------------
    // XML / 请求头辅助
    // ---------------------------------------------------------------------

    public static String escapeXml(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&apos;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    /** 只保留投屏/探测需要的请求头，并规范化名称（后出现的同名值覆盖先出现的）。 */
    public static Map<String, String> normalizeHeaders(Map<String, String> headers) {
        Map<String, String> result = new LinkedHashMap<>();
        if (headers == null) return result;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            String canonical = null;
            String key = entry.getKey().toLowerCase(Locale.ROOT);
            for (String[] pair : CANONICAL_HEADERS) {
                if (pair[0].equals(key)) { canonical = pair[1]; break; }
            }
            if (canonical != null && !entry.getValue().isEmpty()) result.put(canonical, entry.getValue());
        }
        return result;
    }

    /** 网页默认 Referer/Origin + 捕获到的请求头（对应 playbackHeadersForPage）。 */
    public static Map<String, String> playbackHeadersForPage(String pageUrl, Map<String, String> requestHeaders) {
        Map<String, String> defaults = new LinkedHashMap<>();
        try {
            if (pageUrl != null && !pageUrl.isEmpty()) {
                URL page = new URL(pageUrl);
                String host = page.getHost().toLowerCase(Locale.ROOT);
                defaults.put("Referer", page.toString());
                defaults.put("Origin", MediaCore.origin(pageUrl));
                if (Pattern.compile("(?:^|\\.)mgtv\\.com$").matcher(host).find()) {
                    defaults = new LinkedHashMap<>();
                    defaults.put("Referer", "https://www.mgtv.com/");
                    defaults.put("Origin", "https://www.mgtv.com");
                } else if (Pattern.compile("(?:^|\\.)bilibili\\.com$").matcher(host).find()) {
                    defaults = new LinkedHashMap<>();
                    defaults.put("Referer", "https://www.bilibili.com/");
                    defaults.put("Origin", "https://www.bilibili.com");
                } else if (Pattern.compile("(?:^|\\.)(?:douyin|iesdouyin)\\.com$").matcher(host).find()) {
                    defaults = new LinkedHashMap<>();
                    defaults.put("Referer", "https://www.douyin.com/");
                    defaults.put("Origin", "https://www.douyin.com");
                }
            }
        } catch (MalformedURLException ignored) { /* 页面地址不可用时使用捕获到的请求头 */ }
        Map<String, String> merged = new LinkedHashMap<>(defaults);
        if (requestHeaders != null) merged.putAll(normalizeHeaders(requestHeaders));
        return normalizeHeaders(merged);
    }

    public static String decodeXmlText(String value) {
        if (value == null) return "";
        Matcher matcher = Pattern.compile("&(?:amp|lt|gt|quot|apos|#\\d+|#x[\\da-f]+);", Pattern.CASE_INSENSITIVE).matcher(value);
        StringBuffer out = new StringBuffer();
        while (matcher.find()) {
            String entity = matcher.group();
            String lower = entity.toLowerCase(Locale.ROOT);
            String replacement;
            switch (lower) {
                case "&amp;": replacement = "&"; break;
                case "&lt;": replacement = "<"; break;
                case "&gt;": replacement = ">"; break;
                case "&quot;": replacement = "\""; break;
                case "&apos;": replacement = "'"; break;
                default: {
                    boolean hex = lower.startsWith("&#x");
                    try {
                        int code = Integer.parseInt(entity.substring(hex ? 3 : 2, entity.length() - 1), hex ? 16 : 10);
                        replacement = new String(Character.toChars(code));
                    } catch (RuntimeException e) {
                        replacement = entity;
                    }
                }
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString().trim();
    }

    /** 取 XML 中指定本地名的第一个元素文本（忽略命名空间前缀和内部标签）。 */
    public static String xmlValue(String xml, String localName) {
        Pattern pattern = Pattern.compile("<(?:[\\w-]+:)?" + Pattern.quote(localName) + "\\b[^>]*>([\\s\\S]*?)</(?:[\\w-]+:)?" + Pattern.quote(localName) + ">",
                Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(xml);
        if (!matcher.find()) return "";
        String inner = matcher.group(1).replaceAll("<[^>]+>", "");
        return decodeXmlText(inner);
    }

    // ---------------------------------------------------------------------
    // 设备描述解析（对应 parseDlnaDescription / Program.cs LoadDevice）
    // ---------------------------------------------------------------------

    public static DlnaDevice parseDlnaDescription(String xml, String location) {
        List<String[]> services = new ArrayList<>();
        Matcher serviceMatcher = Pattern.compile("<(?:[\\w-]+:)?service\\b[^>]*>[\\s\\S]*?</(?:[\\w-]+:)?service>", Pattern.CASE_INSENSITIVE).matcher(xml);
        while (serviceMatcher.find()) {
            String block = serviceMatcher.group();
            services.add(new String[]{xmlValue(block, "serviceType"), xmlValue(block, "serviceId"), xmlValue(block, "controlURL")});
        }
        String[] selected = null;
        for (String[] service : services) {
            if (service[0] != null && service[0].toLowerCase(Locale.ROOT).contains("avtransport")) { selected = service; break; }
        }
        if (selected == null) {
            for (String[] service : services) {
                if (service[1] != null && service[1].toLowerCase(Locale.ROOT).contains("avtransport")) { selected = service; break; }
            }
        }
        if (selected == null) {
            List<String[]> controlled = new ArrayList<>();
            for (String[] service : services) if (service[2] != null && !service[2].isEmpty()) controlled.add(service);
            boolean mediaRenderer = xmlValue(xml, "deviceType").toLowerCase(Locale.ROOT).contains("mediarenderer");
            if (mediaRenderer && controlled.size() == 1) selected = controlled.get(0);
        }
        if (selected == null) throw new IllegalArgumentException("设备描述中没有可确定的 AVTransport 服务");
        String controlPath = selected[2];
        if (controlPath == null || controlPath.isEmpty()) throw new IllegalArgumentException("AVTransport 服务缺少 controlURL");
        String urlBase = xmlValue(xml, "URLBase");
        String base = location;
        if (urlBase != null && !urlBase.isEmpty()) {
            try {
                base = new URL(new URL(location), urlBase).toString();
            } catch (MalformedURLException e) {
                base = location;
            }
        }
        String controlURL;
        try {
            controlURL = new URL(new URL(base), controlPath).toString();
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("AVTransport 控制地址无效");
        }
        String name = xmlValue(xml, "friendlyName");
        if (name.isEmpty()) name = "DLNA 设备";
        String udn = xmlValue(xml, "UDN");
        DlnaDevice device = new DlnaDevice();
        device.id = udn.isEmpty() ? controlURL : udn;
        device.name = name;
        device.location = location;
        device.controlURL = controlURL;
        try {
            device.host = new URL(controlURL).getAuthority();
        } catch (MalformedURLException e) {
            device.host = "";
        }
        return device;
    }

    // ---------------------------------------------------------------------
    // DIDL-Lite / SOAP 信封（对应 dlna.js 与 Program.cs Cast）
    // ---------------------------------------------------------------------

    public static String mediaMimeType(String kind) {
        if ("m3u8".equals(kind)) return "application/vnd.apple.mpegurl";
        if ("flv".equals(kind)) return "video/x-flv";
        if ("m4s".equals(kind)) return "video/iso.segment";
        return "video/mp4";
    }

    public static String buildDidlLite(String url, String kind, String title, Map<String, String> headers) {
        StringBuilder customHeaders = new StringBuilder();
        for (Map.Entry<String, String> entry : normalizeHeaders(headers).entrySet()) {
            customHeaders.append("<mt:Header name=\"").append(escapeXml(entry.getKey())).append("\">")
                    .append(escapeXml(entry.getValue())).append("</mt:Header>");
        }
        String safeTitle = title == null || title.isEmpty() ? "MediaTrace" : title;
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" "
                + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" "
                + "xmlns:mt=\"urn:mediatrace:metadata:1\">"
                + "<item id=\"0\" parentID=\"0\" restricted=\"1\"><dc:title>" + escapeXml(safeTitle) + "</dc:title>"
                + "<upnp:class>object.item.videoItem</upnp:class>"
                + "<res protocolInfo=\"http-get:*:" + mediaMimeType(kind) + ":*\">" + escapeXml(url) + "</res>"
                + "<mt:HttpHeaders>" + customHeaders + "</mt:HttpHeaders></item></DIDL-Lite>";
    }

    public static String buildSetUriEnvelope(String url, String audioUrl, String kind, String title, Map<String, String> headers) {
        String audio = audioUrl == null || audioUrl.isEmpty() ? "" : "<CurrentAudioURI>" + escapeXml(audioUrl) + "</CurrentAudioURI>";
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
                + "<s:Body><u:SetAVTransportURI xmlns:u=\"" + AVTRANSPORT_URN + "\">"
                + "<InstanceID>0</InstanceID><CurrentURI>" + escapeXml(url) + "</CurrentURI>" + audio
                + "<CurrentURIMetaData>" + escapeXml(buildDidlLite(url, kind, title, headers)) + "</CurrentURIMetaData>"
                + "</u:SetAVTransportURI></s:Body></s:Envelope>";
    }

    public static String buildPlayEnvelope() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                + "<u:Play xmlns:u=\"" + AVTRANSPORT_URN + "\"><InstanceID>0</InstanceID><Speed>1</Speed>"
                + "</u:Play></s:Body></s:Envelope>";
    }

    public static String buildPauseEnvelope() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                + "<u:Pause xmlns:u=\"" + AVTRANSPORT_URN + "\"><InstanceID>0</InstanceID>"
                + "</u:Pause></s:Body></s:Envelope>";
    }

    public static String buildStopEnvelope() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                + "<u:Stop xmlns:u=\"" + AVTRANSPORT_URN + "\"><InstanceID>0</InstanceID>"
                + "</u:Stop></s:Body></s:Envelope>";
    }

    public static String buildPositionEnvelope() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                + "<u:GetPositionInfo xmlns:u=\"" + AVTRANSPORT_URN + "\"><InstanceID>0</InstanceID>"
                + "</u:GetPositionInfo></s:Body></s:Envelope>";
    }

    public static String formatDlnaTime(double seconds) {
        long total = Math.max(0, (long) Math.floor(seconds));
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long remainder = total % 60;
        return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, remainder);
    }

    public static String buildSeekEnvelope(double seconds) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                + "<u:Seek xmlns:u=\"" + AVTRANSPORT_URN + "\"><InstanceID>0</InstanceID>"
                + "<Unit>REL_TIME</Unit><Target>" + formatDlnaTime(seconds) + "</Target></u:Seek></s:Body></s:Envelope>";
    }

    /** 解析 "HH:MM:SS(.fff)" 或 "H:MM:SS" 为秒；无法解析返回 -1。 */
    public static double parseClock(String value) {
        if (value == null) return -1;
        String text = value.trim();
        Matcher matcher = Pattern.compile("^(\\d+):(\\d{1,2}):(\\d{1,2})(?:\\.(\\d+))?$").matcher(text);
        if (!matcher.find()) return -1;
        try {
            long hours = Long.parseLong(matcher.group(1));
            long minutes = Long.parseLong(matcher.group(2));
            long seconds = Long.parseLong(matcher.group(3));
            double fraction = 0;
            if (matcher.group(4) != null) fraction = Double.parseDouble("0." + matcher.group(4));
            return hours * 3600.0 + minutes * 60.0 + seconds + fraction;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 返回 {position, duration}，未知项为 -1。 */
    public static double[] parsePositionInfo(String xml) {
        double position = parseClock(xmlValue(xml, "RelTime"));
        double duration = parseClock(xmlValue(xml, "TrackDuration"));
        return new double[]{position, duration};
    }
}
