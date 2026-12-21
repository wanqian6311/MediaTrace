package com.mediatrace.mobile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 一条被发现的媒体资源（对应 MediaTrace 扩展 store 中的 item）。 */
public class MediaItem {
    public String id = "";
    public String title = "";         // 视频名称（页面标题）
    public String url = "";
    public String kind = "";          // m3u8 / mp4 / flv / m4s / stream / youtube
    public String source = "";
    public String domain = "";
    public String pageUrl = "";
    public Double duration;
    public String streamType;         // live / vod
    public String mediaTrack;         // video / audio / muxed / unknown
    public Integer resolutionWidth;
    public Integer resolutionHeight;
    public Integer qualityId;
    public String qualityLabel;
    public Object frameRate;
    public String codecs;
    public String audioUrl;
    public Integer audioQualityId;
    public String audioCodecs;
    public List<String> backupUrls = new ArrayList<>();
    public List<String> audioBackupUrls = new ArrayList<>();
    public String status = "idle";    // idle / loading / ready / error
    public String error;
    public Integer bytesRead;
    public Integer segmentCount;
    public long detectedAt;
    public long loadingStartedAt;
    public Double bandwidth;
    public Double size;
    public Map<String, String> requestHeaders = new LinkedHashMap<>();
    public List<String> hlsChildGroups = new ArrayList<>();
    public List<String> hlsChildPlaylists = new ArrayList<>();

    public boolean hasResolution() {
        return resolutionWidth != null && resolutionHeight != null && resolutionWidth > 0 && resolutionHeight > 0;
    }

    /** 列表右上角显示的时长/清晰度标签。 */
    public String durationLabel() {
        if (hasResolution()) return resolutionWidth + "×" + resolutionHeight;
        if ("live".equals(streamType)) return "直播";
        return MediaCore.formatDuration(duration);
    }

    /** 与 popup.js statusText 对应的状态文案。 */
    public String statusText() {
        if ("loading".equals(status)) return "正在读取元数据…";
        if ("error".equals(status)) return "读取失败：" + (error == null ? "未知错误" : error);
        if ("stream".equals(kind)) return "已归组 " + (segmentCount == null ? 1 : segmentCount) + " 个媒体分片";
        if ("m4s".equals(kind)) {
            String track = audioUrl != null && !audioUrl.isEmpty() ? "合并"
                    : "audio".equals(mediaTrack) ? "音频" : "video".equals(mediaTrack) ? "视频" : "M4S";
            String compactQuality = qualityLabel == null ? "" : qualityLabel;
            compactQuality = compactQuality.replaceFirst("(?i)^真彩\\s*", "")
                    .replaceFirst("^(?:超清|高清|清晰|流畅)\\s*", "").trim();
            String quality = !compactQuality.isEmpty() ? " · " + compactQuality
                    : (qualityId != null && !"audio".equals(mediaTrack) ? " · QN" + qualityId : "");
            String codec = "";
            String c = codecs == null ? "" : codecs.toLowerCase(Locale.ROOT);
            if (c.startsWith("avc1")) codec = " · H.264";
            else if (c.startsWith("hvc1") || c.startsWith("hev1")) codec = " · H.265";
            else if (c.startsWith("av01")) codec = " · AV1";
            else if (c.startsWith("mp4a")) codec = " · AAC";
            return track + quality + codec;
        }
        if ("youtube".equals(kind)) {
            boolean merged = (audioUrl != null && !audioUrl.isEmpty()) || "muxed".equals(mediaTrack);
            String track = merged ? "音视频合并" : "audio".equals(mediaTrack) ? "音频轨" : "video".equals(mediaTrack) ? "视频轨" : "媒体轨";
            return "YouTube 点播 · " + track;
        }
        if ("flv".equals(kind)) {
            String type = "live".equals(streamType) ? "直播" : "点播";
            int kb = bytesRead == null ? 0 : Math.round(bytesRead / 1024f);
            return type + " · 已读取 " + kb + " KB 片头";
        }
        if ("m3u8".equals(kind)) {
            if ("live".equals(streamType)) return "HLS 直播";
            if ("vod".equals(streamType)) return "HLS 点播";
            return "HLS 播放列表已解析";
        }
        if ("mp4".equals(kind)) {
            if (audioUrl != null && !audioUrl.isEmpty()) return "抖音点播 · 音视频合并流";
            if ("audio".equals(mediaTrack)) return "抖音点播 · 音频轨";
            if (bytesRead != null && bytesRead > 0) return "已读取 " + Math.round(bytesRead / 1024f) + " KB 元数据";
        }
        return duration == null ? "未找到时长" : "播放列表已解析";
    }
}
