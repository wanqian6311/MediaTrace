package com.mediatrace.mobile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 媒体结果仓库：对应 MediaTrace background.js 中按标签页维护的 store、候选合并、分片归组、
 * B 站 DASH 音视频配对、清空后抑制旧地址等逻辑。纯 Java 实现，不依赖 Android API。
 */
public class MediaStore {
    public interface Scheduler {
        void postDelayed(Runnable runnable, long delayMs);
    }

    public interface Listener {
        void onMediaChanged();
    }

    public static final int MAX_ITEMS = 150;
    public static final long M4S_CLASSIFY_DELAY_MS = 250;
    public static final long BILIBILI_M4S_SETTLE_DELAY_MS = 3000;

    public static class DashEntry {
        public String key = "";
        public String fileKey = "";
        public String url = "";
        public String mediaTrack = "unknown";
        public int width;
        public int height;
        public Integer qualityId;
        public String qualityLabel;
        public double bandwidth;
        public Double size;
        public List<String> backupUrls = new ArrayList<>();
        public String frameRate;
        public String codecs;
        public String mimeType;
    }

    private static final class PendingM4s {
        String url;
        String contentType;
        String source;
    }

    private final LinkedHashMap<String, MediaItem> items = new LinkedHashMap<>();
    private final LinkedHashMap<String, Map<String, String>> headersByUrl = new LinkedHashMap<>();
    private final Set<String> staleKeys = new HashSet<>();
    private final Set<String> hlsSegmentGroups = new HashSet<>();
    private final Set<String> hlsManifestChildGroups = new HashSet<>();
    private final Set<String> hlsMediaRoots = new HashSet<>();
    private final Set<String> hlsChildPlaylists = new HashSet<>();
    private final LinkedHashMap<String, PendingM4s> pendingM4s = new LinkedHashMap<>();
    private final Map<String, DashEntry> dashMetadata = new HashMap<>();
    private boolean hlsTab;
    private boolean bilibiliSsr;
    private boolean tencentVideoPage;
    private long lastDetectedAt;
    private String pageUrl = "";
    private boolean detectionEnabled = true;
    private int pendingGeneration;
    private final Scheduler scheduler;
    private final Listener listener;

    public MediaStore(Scheduler scheduler, Listener listener) {
        this.scheduler = scheduler;
        this.listener = listener;
    }

    private void notifyChanged() {
        if (listener != null) listener.onMediaChanged();
    }

    private long nextDetectedAt() {
        lastDetectedAt = Math.max(System.currentTimeMillis(), lastDetectedAt + 1);
        return lastDetectedAt;
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }

    public boolean isDetectionEnabled() { return detectionEnabled; }

    public void setDetectionEnabled(boolean enabled) {
        this.detectionEnabled = enabled;
        if (!enabled) {
            clearWithSuppress();
        }
        notifyChanged();
    }

    public String getPageUrl() { return pageUrl; }

    /** 顶层页面地址变化时调用；地址不同则清空上一页的结果。返回是否发生了切换。 */
    public boolean setPage(String url) {
        if (url == null) url = "";
        if (url.equals(pageUrl)) return false;
        pageUrl = url;
        tencentVideoPage = MediaCore.isTencentVideoPage(url);
        resetAll();
        notifyChanged();
        return true;
    }

    private void resetAll() {
        items.clear();
        staleKeys.clear();
        hlsSegmentGroups.clear();
        hlsManifestChildGroups.clear();
        hlsMediaRoots.clear();
        hlsChildPlaylists.clear();
        pendingM4s.clear();
        pendingGeneration++;
        dashMetadata.clear();
        bilibiliSsr = false;
        hlsTab = false;
    }

    /** 手动“清空”：清除当前结果，并抑制播放器继续请求的旧地址，直到页面切换。 */
    public void clearWithSuppress() {
        Set<String> suppressed = new HashSet<>(staleKeys);
        for (MediaItem item : items.values()) {
            if (item.url != null) suppressed.addAll(staleMediaKeys(item.url, item.kind));
            if (item.audioUrl != null) suppressed.addAll(staleMediaKeys(item.audioUrl, ""));
        }
        boolean keepBilibili = bilibiliSsr;
        resetAll();
        staleKeys.addAll(suppressed);
        if (keepBilibili) bilibiliSsr = true;
        notifyChanged();
    }

    public int size() { return items.size(); }

    public MediaItem getById(String itemId) {
        if (itemId == null) return null;
        for (MediaItem item : items.values()) if (itemId.equals(item.id)) return item;
        return null;
    }

    public List<MediaItem> snapshot() {
        List<MediaItem> list = new ArrayList<>(items.values());
        Collections.sort(list, new Comparator<MediaItem>() {
            @Override public int compare(MediaItem a, MediaItem b) {
                return Long.compare(b.detectedAt, a.detectedAt);
            }
        });
        return list;
    }

    // ---------------------------------------------------------------------
    // 请求头缓存
    // ---------------------------------------------------------------------

    public void rememberHeaders(String url, Map<String, String> headers) {
        if (url == null) return;
        Map<String, String> normalized = DlnaCore.normalizeHeaders(headers);
        if (normalized.isEmpty()) return;
        headersByUrl.remove(url);
        headersByUrl.put(url, normalized);
        while (headersByUrl.size() > 500) {
            Iterator<String> it = headersByUrl.keySet().iterator();
            if (it.hasNext()) { it.next(); it.remove(); } else break;
        }
    }

    public Map<String, String> requestHeadersFor(String url) {
        Map<String, String> headers = headersByUrl.get(url);
        return headers == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<>(headers);
    }

    // ---------------------------------------------------------------------
    // 候选入口（对应 addCandidate / queueM4s / flushPendingM4s）
    // ---------------------------------------------------------------------

    public void addCandidate(String url, String contentType, String source, Map<String, String> headers) {
        if (!detectionEnabled || url == null) return;
        if (contentType == null) contentType = "";
        if (source == null) source = "network";
        Map<String, String> normalized = DlnaCore.normalizeHeaders(headers);
        if (normalized.isEmpty()) normalized = requestHeadersFor(url);
        String kind = MediaCore.classifyUrl(url, contentType);
        if (kind == null) return;
        boolean fromTencent = tencentVideoPage || MediaCore.isTencentVideoPage(pageUrl);

        if ("stream".equals(kind)) {
            String inferred = MediaCore.inferTencentM3u8(url, fromTencent);
            if (inferred != null) {
                addCandidate(inferred, "application/vnd.apple.mpegurl", "tencent-ts-derived", normalized);
                return;
            }
        }
        for (String key : staleMediaKeys(url, kind)) {
            if (staleKeys.contains(key)) return;
        }
        if ("stream".equals(kind)) {
            if (MediaCore.isTencentSvpSegment(url) || (fromTencent && MediaCore.isTencentIndexedSegment(url))) return;
            try {
                if (hlsSegmentGroups.contains(MediaCore.streamGroupKey(url))
                        || hlsManifestChildGroups.contains(MediaCore.streamGroupKey(url))
                        || hlsMediaRoots.contains(MediaCore.mediaRootKey(url))) return;
            } catch (RuntimeException ignored) { return; }
        }
        if ("m3u8".equals(kind)) {
            try {
                if (hlsChildPlaylists.contains(MediaCore.playlistKey(url))) return;
            } catch (RuntimeException ignored) { return; }
            hlsTab = true;
            clearPendingM4s();
            commitCandidate(url, contentType, source, kind, normalized);
            reconcileHlsSegments();
            notifyChanged();
            return;
        }
        if ("m4s".equals(kind)) {
            if (bilibiliSsr) return;
            boolean fromBilibili = MediaCore.isBilibiliPage(pageUrl) || MediaCore.isBilibiliMediaHost(url);
            if (fromBilibili && MediaCore.isBilibiliPage(pageUrl) && bilibiliSsr) return;
            try {
                if (hlsManifestChildGroups.contains(MediaCore.streamGroupKey(url))
                        || hlsMediaRoots.contains(MediaCore.mediaRootKey(url))) return;
            } catch (RuntimeException ignored) { return; }
            if (!hlsTab) queueM4s(url, contentType, source);
            return;
        }
        commitCandidate(url, contentType, source, kind, normalized);
        if ("mp4".equals(kind) && !"unknown".equals(MediaCore.inferDouyinMp4Track(url, contentType))) {
            reconcileDouyinMp4Tracks();
        }
        if ("youtube".equals(kind)) reconcileYouTubeTracks();
        notifyChanged();
    }

    private void commitCandidate(String url, String contentType, String source, String kind, Map<String, String> headers) {
        if ("youtube".equals(kind)) url = MediaCore.normalizeYouTubePlaybackUrl(url);
        String youkuVid = MediaCore.youkuVideoId(url);
        if (youkuVid != null && !"m3u8".equals(kind) && items.containsKey("youku:" + youkuVid)) return;
        if (youkuVid != null && "m3u8".equals(kind)) {
            Iterator<Map.Entry<String, MediaItem>> it = items.entrySet().iterator();
            while (it.hasNext()) {
                MediaItem candidate = it.next().getValue();
                if (!"m3u8".equals(candidate.kind) && youkuVid.equals(MediaCore.youkuVideoId(candidate.url))) it.remove();
            }
        }
        String key;
        if ("m3u8".equals(kind)) {
            String youkuKey = MediaCore.youkuPlaylistGroupKey(url);
            String tencentKey = MediaCore.tencentVideoGroupKey(url, "tencent-ts-derived".equals(source) || tencentVideoPage);
            key = youkuKey != null ? youkuKey : (tencentKey != null ? tencentKey : url);
        } else if ("stream".equals(kind)) {
            key = MediaCore.streamGroupKey(url);
        } else if ("youtube".equals(kind)) {
            String youtubeKey = MediaCore.youtubePlaybackKey(url);
            key = youtubeKey != null ? youtubeKey : url;
        } else {
            key = url;
        }
        MediaItem existing = items.get(key);
        if (existing != null && !pageUrl.equals(existing.pageUrl)) {
            items.remove(key);
            existing = null;
        }
        if (existing != null && "stream".equals(kind)) {
            existing.url = url;
            existing.segmentCount = (existing.segmentCount == null ? 0 : existing.segmentCount) + 1;
            existing.detectedAt = nextDetectedAt();
            Double end = MediaCore.segmentEndSeconds(url);
            double current = existing.duration == null ? 0 : existing.duration;
            double next = Math.max(current, end == null ? 0 : end);
            existing.duration = next > 0 ? next : null;
            return;
        }
        if (existing != null) {
            existing.requestHeaders.putAll(DlnaCore.normalizeHeaders(headers));
            if ("m4s".equals(kind)) {
                String inferred = MediaCore.inferM4sTrack(url, contentType);
                if (!"unknown".equals(inferred)) existing.mediaTrack = inferred;
            } else if ("youtube".equals(kind)) {
                String inferred = MediaCore.inferYouTubeTrack(url);
                if (!"unknown".equals(inferred)) existing.mediaTrack = inferred;
            } else if ("mp4".equals(kind)) {
                String inferred = MediaCore.inferDouyinMp4Track(url, contentType);
                if (!"unknown".equals(inferred)) existing.mediaTrack = inferred;
            }
            return;
        }
        MediaItem item = new MediaItem();
        item.id = id();
        item.url = url;
        item.kind = kind;
        item.source = source;
        item.domain = MediaCore.host(url);
        item.pageUrl = pageUrl;
        item.duration = "stream".equals(kind) ? MediaCore.segmentEndSeconds(url) : null;
        item.streamType = "stream".equals(kind) ? "live" : null;
        if ("m4s".equals(kind)) item.mediaTrack = MediaCore.inferM4sTrack(url, contentType);
        else if ("youtube".equals(kind)) item.mediaTrack = MediaCore.inferYouTubeTrack(url);
        else if ("mp4".equals(kind)) item.mediaTrack = MediaCore.inferDouyinMp4Track(url, contentType);

        String m4sKey = "";
        if ("m4s".equals(kind)) {
            String pathname = MediaCore.path(url);
            int slash = pathname.lastIndexOf('/');
            m4sKey = MediaCore.urlDecode(slash >= 0 ? pathname.substring(slash + 1) : pathname).toLowerCase(Locale.ROOT);
            DashEntry dash = dashMetadata.get(m4sKey);
            if (dash != null) {
                item.resolutionWidth = dash.width;
                item.resolutionHeight = dash.height;
                item.qualityId = dash.qualityId;
                item.qualityLabel = dash.qualityLabel;
                item.frameRate = dash.frameRate;
                item.codecs = dash.codecs;
            }
        }
        item.status = "stream".equals(kind) || "youtube".equals(kind) ? "ready" : "idle";
        item.segmentCount = "stream".equals(kind) ? 1 : null;
        item.detectedAt = nextDetectedAt();
        item.requestHeaders = new LinkedHashMap<>(DlnaCore.normalizeHeaders(headers));
        items.put(key, item);
        while (items.size() > MAX_ITEMS) {
            Iterator<String> it = items.keySet().iterator();
            if (it.hasNext()) { it.next(); it.remove(); } else break;
        }
    }

    private static List<String> staleMediaKeys(String url, String kind) {
        List<String> keys = new ArrayList<>();
        keys.add(url);
        try {
            if ("stream".equals(kind)) keys.add("stream:" + MediaCore.streamGroupKey(url));
            if ("youtube".equals(kind)) {
                String youtubeKey = MediaCore.youtubePlaybackKey(url);
                keys.add("youtube:" + (youtubeKey != null ? youtubeKey : url));
            }
        } catch (RuntimeException ignored) { /* 忽略非法地址 */ }
        return keys;
    }

    private void reconcileHlsSegments() {
        Set<String> groups = new HashSet<>();
        Set<String> mediaRoots = new HashSet<>();
        Set<String> childGroups = new HashSet<>();
        Set<String> childPlaylists = new HashSet<>();
        for (MediaItem item : items.values()) {
            if (!"m3u8".equals(item.kind)) continue;
            try {
                groups.add(MediaCore.streamGroupKey(item.url));
                mediaRoots.add(MediaCore.mediaRootKey(item.url));
            } catch (RuntimeException ignored) { /* 忽略非法地址 */ }
            childGroups.addAll(item.hlsChildGroups);
            childPlaylists.addAll(item.hlsChildPlaylists);
        }
        hlsSegmentGroups.clear();
        hlsSegmentGroups.addAll(groups);
        hlsMediaRoots.clear();
        hlsMediaRoots.addAll(mediaRoots);
        hlsManifestChildGroups.clear();
        hlsManifestChildGroups.addAll(childGroups);
        hlsChildPlaylists.clear();
        hlsChildPlaylists.addAll(childPlaylists);
        Iterator<Map.Entry<String, MediaItem>> it = items.entrySet().iterator();
        while (it.hasNext()) {
            MediaItem item = it.next().getValue();
            if ("m3u8".equals(item.kind)) {
                try {
                    if (hlsChildPlaylists.contains(MediaCore.playlistKey(item.url))) it.remove();
                } catch (RuntimeException ignored) { /* 忽略非法地址 */ }
            } else if ("stream".equals(item.kind) || "m4s".equals(item.kind)) {
                try {
                    if (groups.contains(MediaCore.streamGroupKey(item.url))
                            || childGroups.contains(MediaCore.streamGroupKey(item.url))
                            || mediaRoots.contains(MediaCore.mediaRootKey(item.url))) it.remove();
                } catch (RuntimeException ignored) { /* 忽略非法地址 */ }
            }
        }
    }

    public void registerHlsManifestChildren(List<String> segmentUrls) {
        if (segmentUrls == null) return;
        for (String url : segmentUrls) {
            try { hlsManifestChildGroups.add(MediaCore.streamGroupKey(url)); } catch (RuntimeException ignored) { /* 非法 URI */ }
        }
        Iterator<Map.Entry<String, MediaItem>> it = items.entrySet().iterator();
        while (it.hasNext()) {
            MediaItem item = it.next().getValue();
            if (!"stream".equals(item.kind) && !"m4s".equals(item.kind)) continue;
            try {
                if (hlsManifestChildGroups.contains(MediaCore.streamGroupKey(item.url))) it.remove();
            } catch (RuntimeException ignored) { /* 忽略非法地址 */ }
        }
    }

    public void registerHlsChildPlaylists(MediaItem parentItem, List<String> childUrls) {
        if (childUrls == null || parentItem == null) return;
        for (String url : childUrls) {
            try { hlsChildPlaylists.add(MediaCore.playlistKey(url)); } catch (RuntimeException ignored) { /* 非法 URI */ }
        }
        Iterator<Map.Entry<String, MediaItem>> it = items.entrySet().iterator();
        while (it.hasNext()) {
            MediaItem item = it.next().getValue();
            if (item.id.equals(parentItem.id) || !"m3u8".equals(item.kind)) continue;
            try {
                if (hlsChildPlaylists.contains(MediaCore.playlistKey(item.url))) it.remove();
            } catch (RuntimeException ignored) { /* 忽略非法地址 */ }
        }
    }

    // ---------------------------------------------------------------------
    // M4S 延迟归类与轨道配对
    // ---------------------------------------------------------------------

    private void clearPendingM4s() {
        pendingM4s.clear();
        pendingGeneration++;
    }

    private void queueM4s(String url, String contentType, String source) {
        PendingM4s pending = pendingM4s.get(url);
        if (pending == null) {
            pending = new PendingM4s();
            pending.url = url;
            pendingM4s.put(url, pending);
        }
        if (contentType != null && !contentType.isEmpty()) pending.contentType = contentType;
        if (pending.source == null) pending.source = source;
        final int generation = ++pendingGeneration;
        boolean isBilibili = MediaCore.isBilibiliPage(pageUrl) || MediaCore.isBilibiliMediaHost(url);
        long delay = isBilibili ? BILIBILI_M4S_SETTLE_DELAY_MS : M4S_CLASSIFY_DELAY_MS;
        scheduler.postDelayed(new Runnable() {
            @Override public void run() {
                if (generation == pendingGeneration) flushPendingM4s();
            }
        }, delay);
    }

    private void flushPendingM4s() {
        if (pendingM4s.isEmpty()) return;
        List<PendingM4s> pending = new ArrayList<>(pendingM4s.values());
        pendingM4s.clear();
        if (!detectionEnabled || hlsTab) return;
        boolean isBilibili = MediaCore.isBilibiliPage(pageUrl);
        for (PendingM4s candidate : pending) {
            commitCandidate(candidate.url, candidate.contentType == null ? "" : candidate.contentType, candidate.source, "m4s",
                    new LinkedHashMap<String, String>());
            if (MediaCore.isBilibiliMediaHost(candidate.url)) isBilibili = true;
        }
        reconcileBilibiliDashTracks();
        if (isBilibili) {
            for (MediaItem item : items.values()) {
                if ("m4s".equals(item.kind)) item.status = "ready";
            }
        }
        notifyChanged();
    }

    private void reconcileBilibiliDashTracks() {
        List<MediaItem> m4sItems = new ArrayList<>();
        for (MediaItem item : items.values()) if ("m4s".equals(item.kind)) m4sItems.add(item);
        boolean belongs = MediaCore.isBilibiliPage(pageUrl);
        if (!belongs) {
            for (MediaItem item : m4sItems) {
                if (Pattern.compile("(?:^|\\.)bilivideo\\.com$", Pattern.CASE_INSENSITIVE).matcher(MediaCore.host(item.url)).find()) {
                    belongs = true;
                    break;
                }
            }
        }
        if (!belongs) return;
        List<MediaItem> videos = new ArrayList<>();
        List<MediaItem> audios = new ArrayList<>();
        for (MediaItem item : m4sItems) {
            if ("video".equals(item.mediaTrack)) videos.add(item);
            if ("audio".equals(item.mediaTrack)) audios.add(item);
        }
        if (videos.isEmpty() || audios.isEmpty()) return;
        Collections.sort(audios, new Comparator<MediaItem>() {
            @Override public int compare(MediaItem a, MediaItem b) {
                int result = Double.compare(b.bandwidth == null ? 0 : b.bandwidth, a.bandwidth == null ? 0 : a.bandwidth);
                if (result != 0) return result;
                result = Integer.compare(audioRank(b), audioRank(a));
                if (result != 0) return result;
                return Long.compare(b.detectedAt, a.detectedAt);
            }
        });
        MediaItem audio = audios.get(0);
        for (MediaItem video : videos) {
            video.audioUrl = audio.url;
            video.audioQualityId = audio.qualityId;
            video.audioCodecs = audio.codecs;
            video.audioBackupUrls = new ArrayList<>(audio.backupUrls);
            Map<String, String> merged = new LinkedHashMap<>(audio.requestHeaders);
            merged.putAll(video.requestHeaders);
            video.requestHeaders = merged;
        }
        final String audioUrl = audio.url;
        Iterator<Map.Entry<String, MediaItem>> it = items.entrySet().iterator();
        while (it.hasNext()) {
            MediaItem item = it.next().getValue();
            if ("m4s".equals(item.kind) && "audio".equals(item.mediaTrack) && audioUrl.equals(item.url)) it.remove();
        }
    }

    private static int audioRank(MediaItem item) {
        Matcher matcher = Pattern.compile("-1-(30280|30232|30216)\\.m4s", Pattern.CASE_INSENSITIVE).matcher(item.url);
        if (!matcher.find()) return 0;
        String id = matcher.group(1);
        if ("30280".equals(id)) return 3;
        if ("30232".equals(id)) return 2;
        if ("30216".equals(id)) return 1;
        return 0;
    }

    private void reconcileDouyinMp4Tracks() {
        List<MediaItem> videos = new ArrayList<>();
        List<MediaItem> audios = new ArrayList<>();
        for (MediaItem item : items.values()) {
            if (!"mp4".equals(item.kind)) continue;
            if ("video".equals(item.mediaTrack)) videos.add(item);
            else if ("audio".equals(item.mediaTrack)) audios.add(item);
        }
        if (videos.isEmpty() || audios.isEmpty()) return;
        for (MediaItem video : videos) {
            String key = sessionKey(video);
            MediaItem best = null;
            long bestDelta = Long.MAX_VALUE;
            for (MediaItem candidate : audios) {
                if (!key.isEmpty() && !key.equals(sessionKey(candidate))) continue;
                long delta = Math.abs(candidate.detectedAt - video.detectedAt);
                if (delta < bestDelta) { bestDelta = delta; best = candidate; }
            }
            if (best == null) continue;
            video.audioUrl = best.url;
            Map<String, String> merged = new LinkedHashMap<>(best.requestHeaders);
            merged.putAll(video.requestHeaders);
            video.requestHeaders = merged;
        }
        final Set<String> pairedAudioUrls = new HashSet<>();
        for (MediaItem video : videos) if (video.audioUrl != null) pairedAudioUrls.add(video.audioUrl);
        Iterator<Map.Entry<String, MediaItem>> it = items.entrySet().iterator();
        while (it.hasNext()) {
            MediaItem item = it.next().getValue();
            if ("mp4".equals(item.kind) && "audio".equals(item.mediaTrack) && pairedAudioUrls.contains(item.url)) it.remove();
        }
    }

    private static String sessionKey(MediaItem item) {
        String value = MediaCore.queryParam(item.url, "l");
        if (value == null || value.isEmpty()) value = MediaCore.queryParam(item.url, "dy_q");
        return value == null ? "" : value;
    }

    private void reconcileYouTubeTracks() {
        List<MediaItem> videos = new ArrayList<>();
        List<MediaItem> audios = new ArrayList<>();
        for (MediaItem item : items.values()) {
            if (!"youtube".equals(item.kind)) continue;
            if ("video".equals(item.mediaTrack)) videos.add(item);
            if ("audio".equals(item.mediaTrack)) audios.add(item);
        }
        if (videos.isEmpty() || audios.isEmpty()) return;
        for (MediaItem video : videos) {
            MediaItem best = null;
            long bestDelta = Long.MAX_VALUE;
            for (MediaItem audio : audios) {
                long delta = Math.abs(audio.detectedAt - video.detectedAt);
                if (delta < bestDelta) { bestDelta = delta; best = audio; }
            }
            if (best == null) continue;
            video.audioUrl = best.url;
            Map<String, String> merged = new LinkedHashMap<>(best.requestHeaders);
            merged.putAll(video.requestHeaders);
            video.requestHeaders = merged;
        }
        final Set<String> pairedAudioUrls = new HashSet<>();
        for (MediaItem video : videos) if (video.audioUrl != null) pairedAudioUrls.add(video.audioUrl);
        Iterator<Map.Entry<String, MediaItem>> it = items.entrySet().iterator();
        while (it.hasNext()) {
            MediaItem item = it.next().getValue();
            if ("youtube".equals(item.kind) && "audio".equals(item.mediaTrack) && pairedAudioUrls.contains(item.url)) it.remove();
        }
    }

    // ---------------------------------------------------------------------
    // B 站 DASH 元数据（对应 BILIBILI_DASH_METADATA）
    // ---------------------------------------------------------------------

    private static final Set<String> AUTHORITATIVE_SOURCES = new HashSet<>(java.util.Arrays.asList(
            "playurlSSRData", "window.__playinfo__", "window.playinfo", "window.playurl-api"));

    private static int codecRank(String codecs) {
        String c = codecs == null ? "" : codecs;
        if (c.toLowerCase(Locale.ROOT).startsWith("avc1")) return 0;
        if (c.toLowerCase(Locale.ROOT).startsWith("hvc1") || c.toLowerCase(Locale.ROOT).startsWith("hev1")) return 1;
        if (c.toLowerCase(Locale.ROOT).startsWith("av01")) return 2;
        return 3;
    }

    private static String codecFamily(String codecs) {
        String c = codecs == null ? "" : codecs.toLowerCase(Locale.ROOT);
        if (c.startsWith("avc1")) return "h264";
        if (c.startsWith("hvc1") || c.startsWith("hev1")) return "h265";
        if (c.startsWith("av01")) return "av1";
        return c.isEmpty() ? "other" : c;
    }

    public boolean applyBilibiliDash(List<DashEntry> entries, double duration, String source) {
        if (entries == null) return false;
        Map<String, DashEntry> metadata = new HashMap<>();
        for (DashEntry entry : entries) {
            if (entry == null) continue;
            if (entry.key != null && !entry.key.isEmpty()) metadata.put(entry.key.toLowerCase(Locale.ROOT), entry);
            if (entry.fileKey != null && !entry.fileKey.isEmpty()) {
                String fileKey = entry.fileKey.toLowerCase(Locale.ROOT);
                if (!metadata.containsKey(fileKey)) metadata.put(fileKey, entry);
            }
        }
        boolean authoritative = AUTHORITATIVE_SOURCES.contains(source);
        if (authoritative && bilibiliSsr) {
            int existingVideos = 0, incomingVideos = 0;
            for (MediaItem item : items.values()) {
                if ("m4s".equals(item.kind) && "video".equals(item.mediaTrack)) existingVideos++;
            }
            for (DashEntry entry : entries) {
                if (entry != null && "video".equals(entry.mediaTrack) && entry.url != null && !entry.url.isEmpty()) incomingVideos++;
            }
            if (existingVideos > incomingVideos) return false;
        }
        dashMetadata.clear();
        dashMetadata.putAll(metadata);
        if (authoritative) {
            bilibiliSsr = true;
            clearPendingM4s();
            Iterator<Map.Entry<String, MediaItem>> it = items.entrySet().iterator();
            while (it.hasNext()) {
                if ("m4s".equals(it.next().getValue().kind)) it.remove();
            }
            DashEntry audio = null;
            for (DashEntry entry : entries) {
                if (entry == null || !"audio".equals(entry.mediaTrack) || entry.url == null || entry.url.isEmpty()) continue;
                if (audio == null || entry.bandwidth > audio.bandwidth) audio = entry;
            }
            Map<String, DashEntry> videosByVariant = new LinkedHashMap<>();
            for (DashEntry entry : entries) {
                if (entry == null || !"video".equals(entry.mediaTrack) || entry.url == null || entry.url.isEmpty()) continue;
                int qualityKey = entry.qualityId != null ? entry.qualityId : (entry.width * 10000 + entry.height);
                String variantKey = qualityKey + "|" + codecFamily(entry.codecs);
                DashEntry previous = videosByVariant.get(variantKey);
                if (previous == null || entry.bandwidth > previous.bandwidth) videosByVariant.put(variantKey, entry);
            }
            List<DashEntry> selectedVideos = new ArrayList<>(videosByVariant.values());
            Collections.sort(selectedVideos, new Comparator<DashEntry>() {
                @Override public int compare(DashEntry a, DashEntry b) {
                    int qa = a.qualityId == null ? 0 : a.qualityId;
                    int qb = b.qualityId == null ? 0 : b.qualityId;
                    int result = Integer.compare(qb, qa);
                    if (result != 0) return result;
                    return Integer.compare(codecRank(a.codecs), codecRank(b.codecs));
                }
            });
            if (selectedVideos.isEmpty() && audio != null) {
                commitCandidate(audio.url, "audio/mp4", "bilibili-playurlSSRData", "m4s", new LinkedHashMap<String, String>());
                MediaItem audioItem = items.get(audio.url);
                if (audioItem != null) {
                    audioItem.mediaTrack = "audio";
                    audioItem.status = "ready";
                    audioItem.duration = duration > 0 ? duration : null;
                    audioItem.qualityId = audio.qualityId;
                    audioItem.bandwidth = audio.bandwidth;
                    audioItem.size = audio.size;
                    audioItem.codecs = audio.codecs;
                    audioItem.backupUrls = new ArrayList<>(audio.backupUrls);
                }
            }
            for (DashEntry detail : selectedVideos) {
                commitCandidate(detail.url, "video/mp4", "bilibili-playurlSSRData", "m4s", new LinkedHashMap<String, String>());
                MediaItem item = items.get(detail.url);
                if (item == null) continue;
                item.mediaTrack = "video";
                item.status = "ready";
                item.audioUrl = audio == null ? null : audio.url;
                item.audioQualityId = audio == null ? null : audio.qualityId;
                item.audioCodecs = audio == null ? null : audio.codecs;
                item.audioBackupUrls = audio == null ? new ArrayList<String>() : new ArrayList<>(audio.backupUrls);
                item.duration = duration > 0 ? duration : null;
                item.bandwidth = detail.bandwidth;
                item.size = detail.size;
                item.backupUrls = new ArrayList<>(detail.backupUrls);
                if (detail.width > 0 && detail.height > 0) {
                    item.resolutionWidth = detail.width;
                    item.resolutionHeight = detail.height;
                }
                item.qualityId = detail.qualityId;
                item.qualityLabel = detail.qualityLabel;
                item.frameRate = detail.frameRate;
                item.codecs = detail.codecs;
            }
        }
        for (MediaItem item : items.values()) {
            if (!"m4s".equals(item.kind)) continue;
            String pathname = MediaCore.path(item.url);
            int slash = pathname.lastIndexOf('/');
            String key = MediaCore.urlDecode(slash >= 0 ? pathname.substring(slash + 1) : pathname).toLowerCase(Locale.ROOT);
            DashEntry detail = metadata.get(key);
            if (detail == null) continue;
            if ("audio".equals(detail.mediaTrack) || "video".equals(detail.mediaTrack)) item.mediaTrack = detail.mediaTrack;
            item.resolutionWidth = detail.width;
            item.resolutionHeight = detail.height;
            item.qualityId = detail.qualityId;
            item.qualityLabel = detail.qualityLabel;
            item.frameRate = detail.frameRate;
            item.codecs = detail.codecs;
        }
        reconcileBilibiliDashTracks();
        notifyChanged();
        return true;
    }

    // ---------------------------------------------------------------------
    // 投屏时的音视频轨配对（对应 castDlna 中 playbackItem 选择）
    // ---------------------------------------------------------------------

    public MediaItem pairedPlaybackItem(MediaItem item) {
        if (item == null) return null;
        if (item.audioUrl != null && !item.audioUrl.isEmpty()) return item;
        List<MediaItem> all = new ArrayList<>(items.values());
        MediaItem pairedAudio = "video".equals(item.mediaTrack) ? nearestTrack(all, item, "audio") : ("audio".equals(item.mediaTrack) ? item : null);
        MediaItem pairedVideo = "audio".equals(item.mediaTrack) ? nearestTrack(all, item, "video") : ("video".equals(item.mediaTrack) ? item : null);
        boolean tracksArePaired = pairedVideo != null && pairedAudio != null
                && Math.abs(pairedVideo.detectedAt - pairedAudio.detectedAt) <= 120_000L;
        if (!tracksArePaired) return item;
        MediaItem copy = new MediaItem();
        copy.id = pairedVideo.id;
        copy.url = pairedVideo.url;
        copy.kind = pairedVideo.kind;
        copy.source = pairedVideo.source;
        copy.domain = pairedVideo.domain;
        copy.pageUrl = pairedVideo.pageUrl;
        copy.duration = pairedVideo.duration;
        copy.streamType = pairedVideo.streamType;
        copy.mediaTrack = pairedVideo.mediaTrack;
        copy.audioUrl = pairedAudio.url;
        copy.qualityId = pairedVideo.qualityId;
        copy.qualityLabel = pairedVideo.qualityLabel;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.putAll(pairedVideo.requestHeaders);
        headers.putAll(pairedAudio.requestHeaders);
        headers.putAll(item.requestHeaders);
        copy.requestHeaders = DlnaCore.normalizeHeaders(headers);
        return copy;
    }

    private static MediaItem nearestTrack(List<MediaItem> all, MediaItem item, String track) {
        MediaItem best = null;
        long bestDelta = Long.MAX_VALUE;
        for (MediaItem candidate : all) {
            if (candidate.id.equals(item.id)) continue;
            if (!track.equals(candidate.mediaTrack) || !candidate.kind.equals(item.kind)) continue;
            long delta = Math.abs(candidate.detectedAt - item.detectedAt);
            if (delta < bestDelta) { bestDelta = delta; best = candidate; }
        }
        return best;
    }

    /** 返回当前所有已发现媒体地址（用于调试/日志）。 */
    public List<String> urls() {
        List<String> result = new ArrayList<>();
        for (MediaItem item : items.values()) result.add(item.url);
        return result;
    }
}
