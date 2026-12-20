package com.mediatrace.mobile;

import java.io.UnsupportedEncodingException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 MediaTrace 的 src/core/media.js 移植的纯 Java 媒体识别与解析逻辑。
 * 不依赖 Android API，可在 JVM 上直接单元测试。
 */
public final class MediaCore {
    private MediaCore() {}

    public static final int HEAD_BYTES = 1024 * 1024;
    public static final int FLV_HEAD_BYTES = 64 * 1024;
    public static final int MAX_PLAYLIST_DEPTH = 3;

    private static final Pattern P_M4S = Pattern.compile("\\.m4s$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_M3U8_RAW = Pattern.compile("\\.m3u8(?:$|\\?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_MP4 = Pattern.compile("\\.mp4$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_DOUYIN_PLAY = Pattern.compile("/aweme/v1/play/?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_FLV = Pattern.compile("\\.flv$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_STREAM = Pattern.compile("\\.(?:ts|cmfv|cmfa)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_GOOGLEVIDEO = Pattern.compile("(?:^|\\.)googlevideo\\.com$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_DOUYIN_HOST = Pattern.compile("(?:^|\\.)(?:douyin|iesdouyin|amemv|snssdk)\\.com$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_DOUYIN_AUDIO = Pattern.compile("/media-audio(?:[/_-]|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_DOUYIN_VIDEO = Pattern.compile("/media-video(?:[/_-]|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_BILI_AUDIO_ID = Pattern.compile("302\\d{2}\\.m4s$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_M4S_AUDIO_NAME = Pattern.compile("(?:^|[/_-])audio(?:[/_-]|\\.|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_M4S_VIDEO_NAME = Pattern.compile("(?:^|[/_-])video(?:[/_-]|\\.|$)|300\\d{2}\\.m4s$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_TENCENT_HOST = Pattern.compile("(?:^|\\.)(?:gtimg|qq)\\.com$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_TENCENT_SVP = Pattern.compile("/svp_[^/]+/", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_TENCENT_TS = Pattern.compile("(\\.f\\d+)\\.\\d+\\.ts$", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_TS_EXT = Pattern.compile("\\.ts$", Pattern.CASE_INSENSITIVE);

    public static final Set<Integer> YOUTUBE_MUXED_ITAGS = new HashSet<>(Arrays.asList(
            5, 6, 17, 18, 22, 34, 35, 36, 37, 38, 43, 44, 45, 46, 59, 78));

    // ---------------------------------------------------------------------
    // URL 辅助
    // ---------------------------------------------------------------------

    public static URL toUrl(String raw) {
        if (raw == null) return null;
        try {
            return new URL(raw);
        } catch (MalformedURLException e) {
            return null;
        }
    }

    public static String resolveUrl(String base, String ref) {
        if (ref == null) return null;
        try {
            return new URL(new URL(base), ref).toString();
        } catch (MalformedURLException e) {
            return ref;
        }
    }

    public static String host(String raw) {
        URL url = toUrl(raw);
        return url == null ? "" : url.getHost();
    }

    public static String path(String raw) {
        URL url = toUrl(raw);
        return url == null ? "" : url.getPath();
    }

    public static String origin(String raw) {
        URL url = toUrl(raw);
        if (url == null) return "";
        String scheme = url.getProtocol();
        String host = url.getHost();
        int port = url.getPort();
        int defaultPort = "https".equalsIgnoreCase(scheme) ? 443 : ("http".equalsIgnoreCase(scheme) ? 80 : -1);
        return scheme + "://" + host + (port > 0 && port != defaultPort ? ":" + port : "");
    }

    /** 取查询参数（原始 query 中第一个同名参数，URL 解码）。 */
    public static String queryParam(String rawUrl, String name) {
        URL url = toUrl(rawUrl);
        if (url == null) return null;
        String query = url.getQuery();
        if (query == null || query.isEmpty()) return null;
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            String value = eq >= 0 ? pair.substring(eq + 1) : "";
            if (key.equals(name)) return urlDecode(value);
        }
        return null;
    }

    public static String urlDecode(String value) {
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return value;
        }
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    // ---------------------------------------------------------------------
    // 分类与轨道推断（对应 media.js）
    // ---------------------------------------------------------------------

    public static String classifyUrl(String rawUrl, String contentType) {
        URL parsed = toUrl(rawUrl);
        if (parsed == null) return null;
        String pathname = lower(parsed.getPath());
        String hostname = parsed.getHost();
        String declaredMime = lower(queryParam(rawUrl, "mime_type"));
        if (declaredMime.isEmpty()) declaredMime = lower(queryParam(rawUrl, "mime"));
        String type = lower(contentType);

        if (P_GOOGLEVIDEO.matcher(hostname).find() && pathname.endsWith("/videoplayback")) return "youtube";
        if (P_M4S.matcher(pathname).find()) return "m4s";
        if (P_M3U8_RAW.matcher(rawUrl).find() || type.contains("mpegurl")) return "m3u8";
        if (P_MP4.matcher(pathname).find() || type.contains("video/mp4")
                || declaredMime.equals("video_mp4") || declaredMime.startsWith("video/mp4")) return "mp4";
        if (P_DOUYIN_PLAY.matcher(pathname).find() && P_DOUYIN_HOST.matcher(hostname).find()) return "mp4";
        if (P_FLV.matcher(pathname).find() || type.contains("video/x-flv")) return "flv";
        if (P_STREAM.matcher(pathname).find() || type.contains("video/mp2t") || type.contains("iso.segment")) return "stream";
        return null;
    }

    public static String inferYouTubeTrack(String rawUrl) {
        URL url = toUrl(rawUrl);
        if (url == null) return "unknown";
        String mime = lower(queryParam(rawUrl, "mime"));
        int itag = parseIntOr(queryParam(rawUrl, "itag"), Integer.MIN_VALUE);
        if (mime.startsWith("audio/")) return "audio";
        if (YOUTUBE_MUXED_ITAGS.contains(itag)) return "muxed";
        if (mime.startsWith("video/")) return "video";
        return "unknown";
    }

    public static String normalizeYouTubePlaybackUrl(String rawUrl) {
        URL url = toUrl(rawUrl);
        if (url == null) return rawUrl;
        if (!P_GOOGLEVIDEO.matcher(url.getHost()).find() || !url.getPath().endsWith("/videoplayback")) return rawUrl;
        String query = url.getQuery();
        if (query == null || query.isEmpty()) return rawUrl;
        StringBuilder kept = new StringBuilder();
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            if (key.equals("range") || key.equals("rn") || key.equals("rbuf") || key.equals("alr")) continue;
            if (kept.length() > 0) kept.append('&');
            kept.append(pair);
        }
        String base = rawUrl.contains("?") ? rawUrl.substring(0, rawUrl.indexOf('?')) : rawUrl;
        int hash = base.indexOf('#');
        if (hash >= 0) base = base.substring(0, hash);
        return kept.length() == 0 ? base : base + "?" + kept;
    }

    public static String youtubePlaybackKey(String rawUrl) {
        URL url = toUrl(rawUrl);
        if (url == null) return null;
        if (!P_GOOGLEVIDEO.matcher(url.getHost()).find() || !url.getPath().endsWith("/videoplayback")) return null;
        String mediaId = queryParam(rawUrl, "id");
        if (mediaId == null || mediaId.isEmpty()) mediaId = queryParam(rawUrl, "source");
        if (mediaId == null || mediaId.isEmpty()) mediaId = url.getPath();
        String itag = queryParam(rawUrl, "itag");
        if (itag == null || itag.isEmpty()) itag = queryParam(rawUrl, "mime");
        if (itag == null || itag.isEmpty()) itag = "unknown";
        return "youtube:" + mediaId + ":" + itag;
    }

    public static String inferDouyinMp4Track(String rawUrl, String contentType) {
        String pathname;
        try {
            pathname = lower(urlDecode(path(rawUrl)));
        } catch (RuntimeException e) {
            return "unknown";
        }
        if (P_DOUYIN_AUDIO.matcher(pathname).find()) return "audio";
        if (P_DOUYIN_VIDEO.matcher(pathname).find()) return "video";
        if (lower(contentType).startsWith("audio/")) return "audio";
        return "unknown";
    }

    public static String inferM4sTrack(String rawUrl, String contentType) {
        String name = lower(path(rawUrl));
        if (P_BILI_AUDIO_ID.matcher(name).find()) return "audio";
        String type = lower(contentType);
        if (type.startsWith("audio/")) return "audio";
        if (type.startsWith("video/")) return "video";
        if (P_M4S_AUDIO_NAME.matcher(name).find()) return "audio";
        if (P_M4S_VIDEO_NAME.matcher(name).find()) return "video";
        return "unknown";
    }

    // ---------------------------------------------------------------------
    // 分组键
    // ---------------------------------------------------------------------

    public static String streamGroupKey(String rawUrl) {
        URL url = toUrl(rawUrl);
        if (url == null) throw new IllegalArgumentException("bad url: " + rawUrl);
        String pathname = url.getPath();
        int slash = pathname.lastIndexOf('/');
        return "stream:" + origin(rawUrl) + pathname.substring(0, slash + 1);
    }

    public static String mediaRootKey(String rawUrl) {
        URL url = toUrl(rawUrl);
        if (url == null) throw new IllegalArgumentException("bad url: " + rawUrl);
        String firstSegment = "";
        for (String segment : url.getPath().split("/")) {
            if (!segment.isEmpty()) { firstSegment = segment; break; }
        }
        return "media-root:" + origin(rawUrl) + "/" + firstSegment;
    }

    public static String playlistKey(String rawUrl) {
        URL url = toUrl(rawUrl);
        if (url == null) throw new IllegalArgumentException("bad url: " + rawUrl);
        return origin(rawUrl) + url.getPath();
    }

    public static String youkuVideoId(String rawUrl) {
        String vid = queryParam(rawUrl, "vid");
        if (vid == null) return null;
        vid = vid.trim();
        if (vid.isEmpty()) return null;
        return vid.replaceAll("=+$", "");
    }

    public static String youkuPlaylistGroupKey(String rawUrl) {
        URL url = toUrl(rawUrl);
        if (url == null) return null;
        String pathname = url.getPath();
        if (!Pattern.compile("\\.m3u8$", Pattern.CASE_INSENSITIVE).matcher(pathname).find()
                && !Pattern.compile("/playlist/m3u8$", Pattern.CASE_INSENSITIVE).matcher(pathname).find()) return null;
        String vid = youkuVideoId(rawUrl);
        if (vid == null || vid.isEmpty()) return null;
        return "youku:" + vid;
    }

    public static Double segmentEndSeconds(String rawUrl) {
        String end = queryParam(rawUrl, "end");
        if (end == null) return null;
        double value;
        try {
            value = Double.parseDouble(end);
        } catch (NumberFormatException e) {
            return null;
        }
        if (Double.isNaN(value) || Double.isInfinite(value)) return null;
        return value >= 1000 ? value / 1000.0 : value;
    }

    public static boolean isTencentMediaHost(String hostname) {
        return P_TENCENT_HOST.matcher(hostname).find();
    }

    private static boolean isIndexedTs(URL url) {
        if (!P_TS_EXT.matcher(url.getPath()).find()) return false;
        String query = url.getQuery();
        if (query == null) return false;
        boolean hasIndex = false, hasStart = false;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            if (key.equals("index")) hasIndex = true;
            if (key.equals("start")) hasStart = true;
        }
        return hasIndex && hasStart;
    }

    public static String inferTencentM3u8(String rawUrl, boolean fromTencentPage) {
        URL url = toUrl(rawUrl);
        if (url == null) return null;
        boolean knownCdn = isTencentMediaHost(url.getHost()) && P_TENCENT_SVP.matcher(url.getPath()).find();
        if (!knownCdn && !(fromTencentPage && isIndexedTs(url))) return null;
        Matcher matcher = P_TENCENT_TS.matcher(url.getPath());
        if (!matcher.find()) return null;
        String playlistPath = matcher.replaceFirst("$1.ts.m3u8");
        playlistPath = playlistPath.replaceAll("/\\d+_([^/]+)$", "/$1");
        String ver = queryParam(rawUrl, "ver");
        String origin = origin(rawUrl);
        return origin + playlistPath + (ver != null && !ver.isEmpty() ? "?ver=" + ver : "");
    }

    public static boolean isTencentSvpSegment(String rawUrl) {
        URL url = toUrl(rawUrl);
        if (url == null) return false;
        return isTencentMediaHost(url.getHost()) && P_TENCENT_SVP.matcher(url.getPath()).find()
                && P_TS_EXT.matcher(url.getPath()).find();
    }

    public static boolean isTencentIndexedSegment(String rawUrl) {
        URL url = toUrl(rawUrl);
        return url != null && isIndexedTs(url);
    }

    public static String tencentVideoGroupKey(String rawUrl, boolean fromTencentPage) {
        URL url = toUrl(rawUrl);
        if (url == null) return null;
        if (!fromTencentPage && !isTencentMediaHost(url.getHost())) return null;
        String[] segments = url.getPath().split("/");
        List<String> parts = new ArrayList<>();
        for (String segment : segments) if (!segment.isEmpty()) parts.add(segment);
        int signedIndex = -1;
        for (int i = 0; i < parts.size(); i++) {
            if (parts.get(i).startsWith("B_")) { signedIndex = i; break; }
        }
        if (signedIndex < 0) return null;
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i <= signedIndex; i++) {
            if (i > 0) joined.append('/');
            joined.append(parts.get(i));
        }
        return "tencent:" + origin(rawUrl) + "/" + joined;
    }

    public static boolean isTencentVideoPage(String rawUrl) {
        return Pattern.compile("(?:^|\\.)v\\.qq\\.com$", Pattern.CASE_INSENSITIVE).matcher(host(rawUrl)).find();
    }

    public static boolean isBilibiliPage(String rawUrl) {
        return Pattern.compile("(?:^|\\.)bilibili\\.com$", Pattern.CASE_INSENSITIVE).matcher(host(rawUrl)).find();
    }

    public static boolean isBilibiliMediaHost(String rawUrl) {
        return Pattern.compile("(?:^|\\.)bilivideo\\.(?:com|cn)$", Pattern.CASE_INSENSITIVE).matcher(host(rawUrl)).find();
    }

    public static boolean isProtectedSite(String rawUrl) {
        return Pattern.compile("(?:^|\\.)(?:mgtv|xiaohongshu|bilibili|douyin|iesdouyin)\\.com$", Pattern.CASE_INSENSITIVE)
                .matcher(host(rawUrl)).find();
    }

    // ---------------------------------------------------------------------
    // M3U8
    // ---------------------------------------------------------------------

    public static final class M3u8Playlist {
        public double duration;
        public final List<String> variants = new ArrayList<>();
        public final List<String> segments = new ArrayList<>();
        public boolean hasEndList;
        public boolean isMediaPlaylist;
    }

    private static final Pattern P_EXT_X_MEDIA_URI = Pattern.compile("^#EXT-X-MEDIA:.*\\bURI=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_EXT_X_MAP_PART_URI = Pattern.compile("^#EXT-X-(?:MAP|PART):.*\\bURI=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    public static M3u8Playlist parseM3u8(String text, String baseUrl) {
        M3u8Playlist result = new M3u8Playlist();
        List<String> lines = new ArrayList<>();
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (!line.isEmpty()) lines.add(line);
        }
        double duration = 0;
        Set<String> variants = new LinkedHashSet<>();
        Set<String> segments = new LinkedHashSet<>();
        boolean hasEndList = lines.contains("#EXT-X-ENDLIST");
        boolean isMediaPlaylist = false;
        for (String line : lines) {
            if (line.startsWith("#EXTINF:") || line.startsWith("#EXT-X-TARGETDURATION:")
                    || line.startsWith("#EXT-X-MEDIA-SEQUENCE:") || line.startsWith("#EXT-X-MAP:")) {
                isMediaPlaylist = true;
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("#EXTINF:")) {
                String value = line.substring(8);
                int comma = value.indexOf(',');
                if (comma >= 0) value = value.substring(0, comma);
                try {
                    duration += Double.parseDouble(value.trim());
                } catch (NumberFormatException ignored) { /* skip malformed EXTINF */ }
            }
            Matcher media = P_EXT_X_MEDIA_URI.matcher(line);
            if (media.find()) variants.add(resolveUrl(baseUrl, media.group(1)));
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                for (int j = i + 1; j < lines.size(); j++) {
                    String next = lines.get(j);
                    if (!next.startsWith("#")) { variants.add(resolveUrl(baseUrl, next)); break; }
                }
            }
            Matcher attr = P_EXT_X_MAP_PART_URI.matcher(line);
            if (attr.find()) segments.add(resolveUrl(baseUrl, attr.group(1)));
            if (!line.startsWith("#")) {
                String childUrl = resolveUrl(baseUrl, line);
                if (!Pattern.compile("\\.m3u8(?:$|[?#])", Pattern.CASE_INSENSITIVE).matcher(childUrl).find()) {
                    segments.add(childUrl);
                }
            }
        }
        result.duration = duration;
        result.variants.addAll(variants);
        result.segments.addAll(segments);
        result.hasEndList = hasEndList;
        result.isMediaPlaylist = isMediaPlaylist;
        return result;
    }

    // ---------------------------------------------------------------------
    // FLV onMetaData (AMF0)
    // ---------------------------------------------------------------------

    private static final class AmfReader {
        final byte[] data;
        int pos;
        final int limit;

        AmfReader(byte[] data, int pos, int limit) {
            this.data = data;
            this.pos = pos;
            this.limit = limit;
        }

        private void require(int count) {
            if (pos + count > limit || pos + count > data.length) throw new IllegalStateException("AMF truncated");
        }

        private int u8() { require(1); return data[pos++] & 0xff; }

        private int u16() {
            require(2);
            int value = ((data[pos] & 0xff) << 8) | (data[pos + 1] & 0xff);
            pos += 2;
            return value;
        }

        private int u32() {
            require(4);
            int value = ((data[pos] & 0xff) << 24) | ((data[pos + 1] & 0xff) << 16)
                    | ((data[pos + 2] & 0xff) << 8) | (data[pos + 3] & 0xff);
            pos += 4;
            return value;
        }

        private double f64() {
            require(8);
            double value = ByteBuffer.wrap(data, pos, 8).getDouble();
            pos += 8;
            return value;
        }

        private String string(int length) {
            require(length);
            String value = new String(data, pos, length, StandardCharsets.UTF_8);
            pos += length;
            return value;
        }

        Object read() {
            int type = u8();
            switch (type) {
                case 0: return f64();
                case 1: return u8() != 0;
                case 2: return string(u16());
                case 5:
                case 6: return null;
                case 3:
                case 8: {
                    if (type == 8) pos += 4;
                    Map<String, Object> map = new LinkedHashMap<>();
                    while (pos + 3 <= limit) {
                        int length = u16();
                        if (length == 0 && (data[pos] & 0xff) == 9) { pos += 1; break; }
                        String key = string(length);
                        map.put(key, read());
                    }
                    return map;
                }
                case 10: {
                    int count = u32();
                    List<Object> list = new ArrayList<>();
                    for (int i = 0; i < count; i++) list.add(read());
                    return list;
                }
                case 11: {
                    double millis = f64();
                    pos += 2;
                    return millis;
                }
                default:
                    throw new IllegalStateException("Unsupported AMF type " + type);
            }
        }
    }

    private static int readUint24(byte[] data, int offset) {
        return ((data[offset] & 0xff) << 16) | ((data[offset + 1] & 0xff) << 8) | (data[offset + 2] & 0xff);
    }

    private static long readUint32(byte[] data, int offset) {
        return ((long) (data[offset] & 0xff) << 24) | ((long) (data[offset + 1] & 0xff) << 16)
                | ((long) (data[offset + 2] & 0xff) << 8) | (long) (data[offset + 3] & 0xff);
    }

    /** 返回 onMetaData 映射（含 duration 等字段）；不是 FLV 或没有脚本标签时返回 null。 */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseFlvMetadata(byte[] data) {
        if (data == null || data.length < 13) return null;
        if (data[0] != 0x46 || data[1] != 0x4c || data[2] != 0x56) return null;
        long offsetLong = readUint32(data, 5) + 4;
        if (offsetLong < 0 || offsetLong > data.length) return null;
        int offset = (int) offsetLong;
        while (offset + 11 <= data.length) {
            int tagType = data[offset] & 0xff;
            int dataSize = readUint24(data, offset + 1);
            int dataAt = offset + 11;
            long dataEndLong = (long) dataAt + dataSize;
            if (dataEndLong > data.length) break;
            int dataEnd = (int) dataEndLong;
            if (tagType == 18) {
                try {
                    AmfReader reader = new AmfReader(data, dataAt, dataEnd);
                    Object eventName = reader.read();
                    Object metadata = reader.read();
                    if ("onMetaData".equals(eventName) && metadata instanceof Map) {
                        return (Map<String, Object>) metadata;
                    }
                } catch (RuntimeException ignored) { /* malformed or unsupported script tag */ }
            }
            offset = dataEnd + 4;
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // MP4 mvhd
    // ---------------------------------------------------------------------

    private static String boxType(byte[] data, int offset) {
        if (offset + 4 > data.length) return "";
        return new String(data, offset, 4, StandardCharsets.ISO_8859_1);
    }

    private static long readUint64(byte[] data, int offset) {
        long high = readUint32(data, offset);
        long low = readUint32(data, offset + 4);
        return (high << 32) | low;
    }

    private static Double findMvhd(byte[] data, int start, int end) {
        int offset = start;
        while (offset + 8 <= end) {
            long size = readUint32(data, offset);
            String type = boxType(data, offset + 4);
            int header = 8;
            if (size == 1 && offset + 16 <= end) {
                long large = readUint64(data, offset + 8);
                if (large < 0) return null;
                size = large;
                header = 16;
            } else if (size == 0) {
                size = end - offset;
            }
            if (size < header || offset + size > end) return null;
            if ("moov".equals(type)) return findMvhd(data, offset + header, (int) (offset + size));
            if ("mvhd".equals(type)) {
                int p = offset + header;
                if (p >= end) return null;
                int version = data[p] & 0xff;
                int timescaleAt = version == 1 ? p + 20 : p + 12;
                int durationAt = version == 1 ? p + 24 : p + 16;
                if (durationAt + (version == 1 ? 8 : 4) > offset + size) return null;
                long timescale = readUint32(data, timescaleAt);
                double duration = version == 1 ? (double) readUint64(data, durationAt) : (double) readUint32(data, durationAt);
                if (timescale == 0) return null;
                return duration / (double) timescale;
            }
            offset += (int) size;
        }
        return null;
    }

    private static Double scanMvhd(byte[] data) {
        for (int typeAt = 4; typeAt + 24 < data.length; typeAt += 1) {
            if (!"mvhd".equals(boxType(data, typeAt))) continue;
            int boxAt = typeAt - 4;
            long size = readUint32(data, boxAt);
            if (size < 28 || boxAt + size > data.length) continue;
            int p = typeAt + 4;
            int version = data[p] & 0xff;
            if (version != 0 && version != 1) continue;
            int timescaleAt = version == 1 ? p + 20 : p + 12;
            int durationAt = version == 1 ? p + 24 : p + 16;
            if (durationAt + (version == 1 ? 8 : 4) > boxAt + size) continue;
            long timescale = readUint32(data, timescaleAt);
            double duration = version == 1 ? (double) readUint64(data, durationAt) : (double) readUint32(data, durationAt);
            if (timescale > 0 && !Double.isNaN(duration) && !Double.isInfinite(duration)) return duration / (double) timescale;
        }
        return null;
    }

    /** 从 MP4 头部（或尾部）字节中解析 mvhd 时长（秒）。 */
    public static Double findMp4Duration(byte[] data) {
        if (data == null || data.length < 8) return null;
        Double duration = findMvhd(data, 0, data.length);
        if (duration != null) return duration;
        return scanMvhd(data);
    }

    // ---------------------------------------------------------------------
    // 展示辅助
    // ---------------------------------------------------------------------

    public static String formatDuration(Double seconds) {
        if (seconds == null || seconds.isNaN() || seconds.isInfinite()) return "未知";
        long total = Math.max(0, Math.round(seconds));
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) return String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.ROOT, "%d:%02d", m, s);
    }

    private static int parseIntOr(String value, int fallback) {
        if (value == null) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
