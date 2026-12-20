package com.mediatrace.mobile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 对应 media.js 中的 getM3u8Info / getMp4Duration / getFlvInfo。
 * 通过接口注入取数实现，便于在 JVM 上用假数据测试，也便于 Android 端用带自定义请求头的 HTTP 实现。
 */
public final class MediaProbe {
    private MediaProbe() {}

    public interface TextFetcher {
        String fetchText(String url) throws Exception;
    }

    public interface RangeFetcher {
        RangeResult fetchRange(String url, String range) throws Exception;
    }

    public interface LimitedFetcher {
        byte[] fetchLimited(String url, int byteLimit) throws Exception;
    }

    public static final class RangeResult {
        public byte[] buffer = new byte[0];
        public boolean partial;
    }

    public static final class M3u8Info {
        public Double duration;
        public String streamType;
        public List<String> segments = new ArrayList<>();
        public List<String> childPlaylists = new ArrayList<>();
    }

    public static final class Mp4Info {
        public Double duration;
        public int bytesRead;
    }

    public static final class FlvInfo {
        public Double duration;
        public String streamType;
        public int bytesRead;
    }

    public static M3u8Info getM3u8Info(String url, TextFetcher fetcher) throws Exception {
        return getM3u8Info(url, fetcher, 0, new HashSet<String>());
    }

    private static M3u8Info getM3u8Info(String url, TextFetcher fetcher, int depth, Set<String> seen) throws Exception {
        M3u8Info empty = new M3u8Info();
        if (depth > MediaCore.MAX_PLAYLIST_DEPTH || seen.contains(url)) return empty;
        seen.add(url);
        MediaCore.M3u8Playlist parsed = MediaCore.parseM3u8(fetcher.fetchText(url), url);
        if (parsed.isMediaPlaylist) {
            M3u8Info info = new M3u8Info();
            info.duration = parsed.duration > 0 ? parsed.duration : null;
            info.streamType = parsed.hasEndList ? "vod" : "live";
            info.segments = parsed.segments;
            return info;
        }
        for (String variant : parsed.variants) {
            try {
                M3u8Info info = getM3u8Info(variant, fetcher, depth + 1, seen);
                if (info.streamType != null) {
                    Set<String> children = new LinkedHashSet<>(parsed.variants);
                    children.addAll(info.childPlaylists);
                    info.childPlaylists = new ArrayList<>(children);
                    return info;
                }
            } catch (Exception ignored) { /* 尝试下一个清晰度 */ }
        }
        M3u8Info info = new M3u8Info();
        info.childPlaylists = parsed.variants;
        return info;
    }

    public static Mp4Info getMp4Duration(String url, RangeFetcher fetcher) throws Exception {
        Mp4Info info = new Mp4Info();
        RangeResult head = fetcher.fetchRange(url, "bytes=0-" + (MediaCore.HEAD_BYTES - 1));
        Double duration = MediaCore.findMp4Duration(head.buffer);
        info.bytesRead = head.buffer == null ? 0 : head.buffer.length;
        if (duration != null) {
            info.duration = duration;
            return info;
        }
        if (!head.partial) return info;
        RangeResult tail = fetcher.fetchRange(url, "bytes=-" + MediaCore.HEAD_BYTES);
        duration = MediaCore.findMp4Duration(tail.buffer);
        info.duration = duration;
        info.bytesRead += tail.buffer == null ? 0 : tail.buffer.length;
        return info;
    }

    public static FlvInfo getFlvInfo(String url, LimitedFetcher fetcher) throws Exception {
        byte[] buffer = fetcher.fetchLimited(url, MediaCore.FLV_HEAD_BYTES);
        Map<String, Object> metadata = MediaCore.parseFlvMetadata(buffer);
        Double duration = null;
        if (metadata != null) {
            Object raw = metadata.get("duration");
            if (raw instanceof Number) {
                double value = ((Number) raw).doubleValue();
                if (!Double.isNaN(value) && !Double.isInfinite(value) && value > 0) duration = value;
            }
        }
        FlvInfo info = new FlvInfo();
        info.duration = duration;
        info.streamType = duration != null ? "vod" : "live";
        info.bytesRead = buffer == null ? 0 : buffer.length;
        return info;
    }
}
