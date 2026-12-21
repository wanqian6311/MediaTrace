import { DlnaCore } from './DlnaCore';
import { MediaCore } from './MediaCore';

/** 一条被发现的媒体资源（对应 MediaTrace 扩展 store 中的 item）。 */
export class MediaItem {
  id: string = '';
  title: string = '';
  url: string = '';
  kind: string = '';
  source: string = '';
  domain: string = '';
  pageUrl: string = '';
  duration: number | null = null;
  streamType: string = '';
  mediaTrack: string = '';
  resolutionWidth: number = 0;
  resolutionHeight: number = 0;
  qualityId: number = 0;
  qualityLabel: string = '';
  frameRate: string = '';
  codecs: string = '';
  audioUrl: string = '';
  audioQualityId: number = 0;
  audioCodecs: string = '';
  backupUrls: string[] = [];
  audioBackupUrls: string[] = [];
  status: string = 'idle';
  error: string = '';
  bytesRead: number = 0;
  segmentCount: number = 0;
  detectedAt: number = 0;
  bandwidth: number = 0;
  size: number = 0;
  requestHeaders: Map<string, string> = new Map<string, string>();
  hlsChildGroups: string[] = [];
  hlsChildPlaylists: string[] = [];

  hasResolution(): boolean {
    return this.resolutionWidth > 0 && this.resolutionHeight > 0;
  }

  durationLabel(): string {
    if (this.hasResolution()) return this.resolutionWidth + '×' + this.resolutionHeight;
    if (this.streamType === 'live') return '直播';
    return MediaCore.formatDuration(this.duration);
  }

  statusText(): string {
    if (this.status === 'loading') return '正在读取元数据…';
    if (this.status === 'error') return '读取失败：' + (this.error.length > 0 ? this.error : '未知错误');
    if (this.kind === 'stream') return '已归组 ' + Math.max(1, this.segmentCount) + ' 个媒体分片';
    if (this.kind === 'm4s') {
      const track: string = this.audioUrl.length > 0 ? '合并'
        : this.mediaTrack === 'audio' ? '音频' : this.mediaTrack === 'video' ? '视频' : 'M4S';
      const compactQuality: string = this.qualityLabel
        .replace(/^真彩\s*/i, '')
        .replace(/^(?:超清|高清|清晰|流畅)\s*/i, '')
        .trim();
      const quality: string = compactQuality.length > 0 ? ' · ' + compactQuality
        : (this.qualityId > 0 && this.mediaTrack !== 'audio' ? ' · QN' + this.qualityId : '');
      const c: string = this.codecs.toLowerCase();
      let codec: string = '';
      if (c.startsWith('avc1')) codec = ' · H.264';
      else if (c.startsWith('hvc1') || c.startsWith('hev1')) codec = ' · H.265';
      else if (c.startsWith('av01')) codec = ' · AV1';
      else if (c.startsWith('mp4a')) codec = ' · AAC';
      return track + quality + codec;
    }
    if (this.kind === 'youtube') {
      const merged: boolean = this.audioUrl.length > 0 || this.mediaTrack === 'muxed';
      const track: string = merged ? '音视频合并' : this.mediaTrack === 'audio' ? '音频轨'
        : this.mediaTrack === 'video' ? '视频轨' : '媒体轨';
      return 'YouTube 点播 · ' + track;
    }
    if (this.kind === 'flv') {
      const type: string = this.streamType === 'live' ? '直播' : '点播';
      return type + ' · 已读取 ' + Math.round(this.bytesRead / 1024) + ' KB 片头';
    }
    if (this.kind === 'm3u8') {
      if (this.streamType === 'live') return 'HLS 直播';
      if (this.streamType === 'vod') return 'HLS 点播';
      return 'HLS 播放列表已解析';
    }
    if (this.kind === 'mp4') {
      if (this.audioUrl.length > 0) return '抖音点播 · 音视频合并流';
      if (this.mediaTrack === 'audio') return '抖音点播 · 音频轨';
      if (this.bytesRead > 0) return '已读取 ' + Math.round(this.bytesRead / 1024) + ' KB 元数据';
    }
    return this.duration === null ? '未找到时长' : '播放列表已解析';
  }

  clone(): MediaItem {
    const copy = new MediaItem();
    copy.id = this.id;
    copy.url = this.url;
    copy.kind = this.kind;
    copy.source = this.source;
    copy.domain = this.domain;
    copy.pageUrl = this.pageUrl;
    copy.duration = this.duration;
    copy.streamType = this.streamType;
    copy.mediaTrack = this.mediaTrack;
    copy.resolutionWidth = this.resolutionWidth;
    copy.resolutionHeight = this.resolutionHeight;
    copy.qualityId = this.qualityId;
    copy.qualityLabel = this.qualityLabel;
    copy.frameRate = this.frameRate;
    copy.codecs = this.codecs;
    copy.audioUrl = this.audioUrl;
    copy.audioQualityId = this.audioQualityId;
    copy.audioCodecs = this.audioCodecs;
    copy.backupUrls = this.backupUrls.slice();
    copy.audioBackupUrls = this.audioBackupUrls.slice();
    copy.status = this.status;
    copy.error = this.error;
    copy.bytesRead = this.bytesRead;
    copy.segmentCount = this.segmentCount;
    copy.detectedAt = this.detectedAt;
    copy.bandwidth = this.bandwidth;
    copy.size = this.size;
    copy.requestHeaders = new Map<string, string>(this.requestHeaders);
    copy.hlsChildGroups = this.hlsChildGroups.slice();
    copy.hlsChildPlaylists = this.hlsChildPlaylists.slice();
    return copy;
  }
}

/** B 站 DASH 元数据条目（对应 BILIBILI_DASH_METADATA 消息中的 entry）。 */
export class DashEntry {
  key: string = '';
  fileKey: string = '';
  url: string = '';
  mediaTrack: string = 'unknown';
  width: number = 0;
  height: number = 0;
  qualityId: number = 0;
  qualityLabel: string = '';
  bandwidth: number = 0;
  size: number = 0;
  backupUrls: string[] = [];
  frameRate: string = '';
  codecs: string = '';
  mimeType: string = '';
}

class PendingM4s {
  url: string = '';
  contentType: string = '';
  source: string = '';
}

/**
 * 媒体结果仓库：对应 MediaTrace background.js 的 store、候选合并、分片归组、
 * B 站 DASH 音视频配对、清空后抑制旧地址等逻辑。
 */
export class MediaStore {
  static readonly MAX_ITEMS: number = 150;
  static readonly M4S_CLASSIFY_DELAY_MS: number = 250;
  static readonly BILIBILI_M4S_SETTLE_DELAY_MS: number = 3000;

  private items: Map<string, MediaItem> = new Map<string, MediaItem>();
  private headersByUrl: Map<string, Map<string, string>> = new Map<string, Map<string, string>>();
  private staleKeys: Set<string> = new Set<string>();
  private hlsSegmentGroups: Set<string> = new Set<string>();
  private hlsManifestChildGroups: Set<string> = new Set<string>();
  private hlsMediaRoots: Set<string> = new Set<string>();
  private hlsChildPlaylists: Set<string> = new Set<string>();
  private pendingM4s: Map<string, PendingM4s> = new Map<string, PendingM4s>();
  private dashMetadata: Map<string, DashEntry> = new Map<string, DashEntry>();
  private hlsTab: boolean = false;
  private bilibiliSsr: boolean = false;
  private tencentVideoPage: boolean = false;
  private lastDetectedAt: number = 0;
  private pageUrl: string = '';
  private detectionEnabled: boolean = true;
  private pendingGeneration: number = 0;
  private listener: () => void;

  constructor(listener: () => void) {
    this.listener = listener;
  }

  private notifyChanged(): void {
    this.listener();
  }

  private nextDetectedAt(): number {
    this.lastDetectedAt = Math.max(Date.now(), this.lastDetectedAt + 1);
    return this.lastDetectedAt;
  }

  private newId(): string {
    let id: string = '';
    for (let i = 0; i < 3; i++) {
      id += Math.floor(Math.random() * 0xffffffff).toString(16);
    }
    return id + '-' + this.nextDetectedAt().toString(16);
  }

  isDetectionEnabled(): boolean {
    return this.detectionEnabled;
  }

  setDetectionEnabled(enabled: boolean): void {
    this.detectionEnabled = enabled;
    if (!enabled) this.clearWithSuppress();
    this.notifyChanged();
  }

  getPageUrl(): string {
    return this.pageUrl;
  }

  /** 顶层页面地址变化时调用；地址不同则清空上一页的结果。返回是否发生了切换。 */
  setPage(url: string): boolean {
    if (url === this.pageUrl) return false;
    this.pageUrl = url;
    this.tencentVideoPage = MediaCore.isTencentVideoPage(url);
    this.resetAll();
    this.notifyChanged();
    return true;
  }

  private resetAll(): void {
    this.items.clear();
    this.staleKeys.clear();
    this.hlsSegmentGroups.clear();
    this.hlsManifestChildGroups.clear();
    this.hlsMediaRoots.clear();
    this.hlsChildPlaylists.clear();
    this.pendingM4s.clear();
    this.pendingGeneration++;
    this.dashMetadata.clear();
    this.bilibiliSsr = false;
    this.hlsTab = false;
  }

  /** 手动“清空”：清除当前结果，并抑制播放器继续请求的旧地址，直到页面切换。 */
  clearWithSuppress(): void {
    const suppressed = new Set<string>(this.staleKeys);
    this.items.forEach((item: MediaItem) => {
      if (item.url.length > 0) {
        for (const key of MediaStore.staleMediaKeys(item.url, item.kind)) suppressed.add(key);
      }
      if (item.audioUrl.length > 0) {
        for (const key of MediaStore.staleMediaKeys(item.audioUrl, '')) suppressed.add(key);
      }
    });
    const keepBilibili: boolean = this.bilibiliSsr;
    this.resetAll();
    suppressed.forEach((key: string) => this.staleKeys.add(key));
    if (keepBilibili) this.bilibiliSsr = true;
    this.notifyChanged();
  }

  size(): number {
    return this.items.size;
  }

  getById(itemId: string): MediaItem | null {
    let found: MediaItem | null = null;
    for (const item of this.items.values()) {
      if (item.id === itemId) {
        found = item;
        break;
      }
    }
    return found;
  }

  snapshot(): MediaItem[] {
    const list: MediaItem[] = [];
    this.items.forEach((item: MediaItem) => list.push(item));
    list.sort((a: MediaItem, b: MediaItem): number => b.detectedAt - a.detectedAt);
    return list;
  }

  // -------------------------------------------------------------------
  // 请求头缓存
  // -------------------------------------------------------------------

  rememberHeaders(url: string, headers: Map<string, string> | null): void {
    const normalized: Map<string, string> = DlnaCore.normalizeHeaders(headers);
    if (normalized.size === 0) return;
    this.headersByUrl.delete(url);
    this.headersByUrl.set(url, normalized);
    while (this.headersByUrl.size > 500) {
      const keys: string[] = [];
      this.headersByUrl.forEach((value: Map<string, string>, key: string) => keys.push(key));
      if (keys.length === 0) break;
      this.headersByUrl.delete(keys[0]);
    }
  }

  requestHeadersFor(url: string): Map<string, string> {
    const headers: Map<string, string> | undefined = this.headersByUrl.get(url);
    return headers === undefined ? new Map<string, string>() : new Map<string, string>(headers);
  }

  // -------------------------------------------------------------------
  // 候选入口
  // -------------------------------------------------------------------

  addCandidate(url: string, contentType: string, source: string, headers: Map<string, string> | null): void {
    if (!this.detectionEnabled || url.length === 0) return;
    let normalized: Map<string, string> = DlnaCore.normalizeHeaders(headers);
    if (normalized.size === 0) normalized = this.requestHeadersFor(url);
    const kind: string | null = MediaCore.classifyUrl(url, contentType);
    if (kind === null) return;
    const fromTencent: boolean = this.tencentVideoPage || MediaCore.isTencentVideoPage(this.pageUrl);

    if (kind === 'stream') {
      const inferred: string | null = MediaCore.inferTencentM3u8(url, fromTencent);
      if (inferred !== null) {
        this.addCandidate(inferred, 'application/vnd.apple.mpegurl', 'tencent-ts-derived', normalized);
        return;
      }
    }
    for (const key of MediaStore.staleMediaKeys(url, kind)) {
      if (this.staleKeys.has(key)) return;
    }
    if (kind === 'stream') {
      if (MediaCore.isTencentSvpSegment(url) || (fromTencent && MediaCore.isTencentIndexedSegment(url))) return;
      try {
        if (this.hlsSegmentGroups.has(MediaCore.streamGroupKey(url))
          || this.hlsManifestChildGroups.has(MediaCore.streamGroupKey(url))
          || this.hlsMediaRoots.has(MediaCore.mediaRootKey(url))) return;
      } catch (e) {
        return;
      }
    }
    if (kind === 'm3u8') {
      try {
        if (this.hlsChildPlaylists.has(MediaCore.playlistKey(url))) return;
      } catch (e) {
        return;
      }
      this.hlsTab = true;
      this.clearPendingM4s();
      this.commitCandidate(url, contentType, source, kind, normalized);
      this.reconcileHlsSegments();
      this.notifyChanged();
      return;
    }
    if (kind === 'm4s') {
      if (this.bilibiliSsr) return;
      try {
        if (this.hlsManifestChildGroups.has(MediaCore.streamGroupKey(url))
          || this.hlsMediaRoots.has(MediaCore.mediaRootKey(url))) return;
      } catch (e) {
        return;
      }
      if (!this.hlsTab) this.queueM4s(url, contentType, source);
      return;
    }
    this.commitCandidate(url, contentType, source, kind, normalized);
    if (kind === 'mp4' && MediaCore.inferDouyinMp4Track(url, contentType) !== 'unknown') {
      this.reconcileDouyinMp4Tracks();
    }
    if (kind === 'youtube') this.reconcileYouTubeTracks();
    this.notifyChanged();
  }

  private commitCandidate(url: string, contentType: string, source: string, kind: string, headers: Map<string, string>): void {
    let targetUrl: string = url;
    if (kind === 'youtube') targetUrl = MediaCore.normalizeYouTubePlaybackUrl(url);
    const youkuVid: string | null = MediaCore.youkuVideoId(targetUrl);
    if (youkuVid !== null && kind !== 'm3u8' && this.items.has('youku:' + youkuVid)) return;
    if (youkuVid !== null && kind === 'm3u8') {
      const toDelete: string[] = [];
      this.items.forEach((candidate: MediaItem, key: string) => {
        if (candidate.kind !== 'm3u8' && MediaCore.youkuVideoId(candidate.url) === youkuVid) toDelete.push(key);
      });
      for (const key of toDelete) this.items.delete(key);
    }
    let key: string = targetUrl;
    if (kind === 'm3u8') {
      const youkuKey: string | null = MediaCore.youkuPlaylistGroupKey(targetUrl);
      const tencentKey: string | null = MediaCore.tencentVideoGroupKey(targetUrl,
        source === 'tencent-ts-derived' || this.tencentVideoPage);
      if (youkuKey !== null) key = youkuKey;
      else if (tencentKey !== null) key = tencentKey;
    } else if (kind === 'stream') {
      key = MediaCore.streamGroupKey(targetUrl);
    } else if (kind === 'youtube') {
      const youtubeKey: string | null = MediaCore.youtubePlaybackKey(targetUrl);
      key = youtubeKey !== null ? youtubeKey : targetUrl;
    }
    let existing: MediaItem | undefined = this.items.get(key);
    if (existing !== undefined && existing.pageUrl !== this.pageUrl) {
      this.items.delete(key);
      existing = undefined;
    }
    if (existing !== undefined && kind === 'stream') {
      existing.url = targetUrl;
      existing.segmentCount = existing.segmentCount + 1;
      existing.detectedAt = this.nextDetectedAt();
      const end: number | null = MediaCore.segmentEndSeconds(targetUrl);
      const current: number = existing.duration === null ? 0 : existing.duration;
      const next: number = Math.max(current, end === null ? 0 : end);
      existing.duration = next > 0 ? next : null;
      return;
    }
    if (existing !== undefined) {
      const mergedItem: MediaItem = existing;
      DlnaCore.normalizeHeaders(headers).forEach((value: string, headerKey: string) => {
        mergedItem.requestHeaders.set(headerKey, value);
      });
      if (kind === 'm4s') {
        const inferred: string = MediaCore.inferM4sTrack(targetUrl, contentType);
        if (inferred !== 'unknown') mergedItem.mediaTrack = inferred;
      } else if (kind === 'youtube') {
        const inferred: string = MediaCore.inferYouTubeTrack(targetUrl);
        if (inferred !== 'unknown') mergedItem.mediaTrack = inferred;
      } else if (kind === 'mp4') {
        const inferred: string = MediaCore.inferDouyinMp4Track(targetUrl, contentType);
        if (inferred !== 'unknown') mergedItem.mediaTrack = inferred;
      }
      return;
    }
    const item = new MediaItem();
    item.id = this.newId();
    item.url = targetUrl;
    item.kind = kind;
    item.source = source;
    item.domain = MediaCore.host(targetUrl);
    item.pageUrl = this.pageUrl;
    item.duration = kind === 'stream' ? MediaCore.segmentEndSeconds(targetUrl) : null;
    item.streamType = kind === 'stream' ? 'live' : '';
    if (kind === 'm4s') item.mediaTrack = MediaCore.inferM4sTrack(targetUrl, contentType);
    else if (kind === 'youtube') item.mediaTrack = MediaCore.inferYouTubeTrack(targetUrl);
    else if (kind === 'mp4') item.mediaTrack = MediaCore.inferDouyinMp4Track(targetUrl, contentType);

    if (kind === 'm4s') {
      const pathname: string = MediaCore.path(targetUrl);
      const slash: number = pathname.lastIndexOf('/');
      const m4sKey: string = MediaCore.urlDecode(slash >= 0 ? pathname.substring(slash + 1) : pathname).toLowerCase();
      const dash: DashEntry | undefined = this.dashMetadata.get(m4sKey);
      if (dash !== undefined) {
        item.resolutionWidth = dash.width;
        item.resolutionHeight = dash.height;
        item.qualityId = dash.qualityId;
        item.qualityLabel = dash.qualityLabel;
        item.frameRate = dash.frameRate;
        item.codecs = dash.codecs;
      }
    }
    item.status = kind === 'stream' || kind === 'youtube' ? 'ready' : 'idle';
    item.segmentCount = kind === 'stream' ? 1 : 0;
    item.detectedAt = this.nextDetectedAt();
    item.requestHeaders = new Map<string, string>(DlnaCore.normalizeHeaders(headers));
    this.items.set(key, item);
    while (this.items.size > MediaStore.MAX_ITEMS) {
      const keys: string[] = [];
      this.items.forEach((value: MediaItem, itemKey: string) => keys.push(itemKey));
      if (keys.length === 0) break;
      this.items.delete(keys[0]);
    }
  }

  private static staleMediaKeys(url: string, kind: string): string[] {
    const keys: string[] = [url];
    try {
      if (kind === 'stream') keys.push('stream:' + MediaCore.streamGroupKey(url));
      if (kind === 'youtube') {
        const youtubeKey: string | null = MediaCore.youtubePlaybackKey(url);
        keys.push('youtube:' + (youtubeKey !== null ? youtubeKey : url));
      }
    } catch (e) {
      // 忽略非法地址
    }
    return keys;
  }

  private reconcileHlsSegments(): void {
    const groups = new Set<string>();
    const mediaRoots = new Set<string>();
    const childGroups = new Set<string>();
    const childPlaylists = new Set<string>();
    this.items.forEach((item: MediaItem) => {
      if (item.kind !== 'm3u8') return;
      try {
        groups.add(MediaCore.streamGroupKey(item.url));
        mediaRoots.add(MediaCore.mediaRootKey(item.url));
      } catch (e) {
        // 忽略非法地址
      }
      for (const group of item.hlsChildGroups) childGroups.add(group);
      for (const playlist of item.hlsChildPlaylists) childPlaylists.add(playlist);
    });
    this.hlsSegmentGroups = groups;
    this.hlsMediaRoots = mediaRoots;
    this.hlsManifestChildGroups = childGroups;
    this.hlsChildPlaylists = childPlaylists;
    const toDelete: string[] = [];
    this.items.forEach((item: MediaItem, key: string) => {
      try {
        if (item.kind === 'm3u8') {
          if (this.hlsChildPlaylists.has(MediaCore.playlistKey(item.url))) toDelete.push(key);
        } else if (item.kind === 'stream' || item.kind === 'm4s') {
          if (groups.has(MediaCore.streamGroupKey(item.url))
            || childGroups.has(MediaCore.streamGroupKey(item.url))
            || mediaRoots.has(MediaCore.mediaRootKey(item.url))) toDelete.push(key);
        }
      } catch (e) {
        // 忽略非法地址
      }
    });
    for (const key of toDelete) this.items.delete(key);
  }

  registerHlsManifestChildren(segmentUrls: string[]): void {
    for (const url of segmentUrls) {
      try {
        this.hlsManifestChildGroups.add(MediaCore.streamGroupKey(url));
      } catch (e) {
        // 非法 URI
      }
    }
    const toDelete: string[] = [];
    this.items.forEach((item: MediaItem, key: string) => {
      if (item.kind !== 'stream' && item.kind !== 'm4s') return;
      try {
        if (this.hlsManifestChildGroups.has(MediaCore.streamGroupKey(item.url))) toDelete.push(key);
      } catch (e) {
        // 忽略非法地址
      }
    });
    for (const key of toDelete) this.items.delete(key);
  }

  registerHlsChildPlaylists(parentItem: MediaItem, childUrls: string[]): void {
    for (const url of childUrls) {
      try {
        this.hlsChildPlaylists.add(MediaCore.playlistKey(url));
      } catch (e) {
        // 非法 URI
      }
    }
    const toDelete: string[] = [];
    this.items.forEach((item: MediaItem, key: string) => {
      if (item.id === parentItem.id || item.kind !== 'm3u8') return;
      try {
        if (this.hlsChildPlaylists.has(MediaCore.playlistKey(item.url))) toDelete.push(key);
      } catch (e) {
        // 忽略非法地址
      }
    });
    for (const key of toDelete) this.items.delete(key);
  }

  // -------------------------------------------------------------------
  // M4S 延迟归类与轨道配对
  // -------------------------------------------------------------------

  private clearPendingM4s(): void {
    this.pendingM4s.clear();
    this.pendingGeneration++;
  }

  private queueM4s(url: string, contentType: string, source: string): void {
    let pending: PendingM4s | undefined = this.pendingM4s.get(url);
    if (pending === undefined) {
      pending = new PendingM4s();
      pending.url = url;
      this.pendingM4s.set(url, pending);
    }
    if (contentType.length > 0) pending.contentType = contentType;
    if (pending.source.length === 0) pending.source = source;
    const generation: number = ++this.pendingGeneration;
    const isBilibili: boolean = MediaCore.isBilibiliPage(this.pageUrl) || MediaCore.isBilibiliMediaHost(url);
    const delay: number = isBilibili ? MediaStore.BILIBILI_M4S_SETTLE_DELAY_MS : MediaStore.M4S_CLASSIFY_DELAY_MS;
    setTimeout(() => {
      if (generation === this.pendingGeneration) this.flushPendingM4s();
    }, delay);
  }

  private flushPendingM4s(): void {
    if (this.pendingM4s.size === 0) return;
    const pending: PendingM4s[] = [];
    this.pendingM4s.forEach((candidate: PendingM4s) => pending.push(candidate));
    this.pendingM4s.clear();
    if (!this.detectionEnabled || this.hlsTab) return;
    let isBilibili: boolean = MediaCore.isBilibiliPage(this.pageUrl);
    for (const candidate of pending) {
      this.commitCandidate(candidate.url, candidate.contentType, candidate.source, 'm4s', new Map<string, string>());
      if (MediaCore.isBilibiliMediaHost(candidate.url)) isBilibili = true;
    }
    this.reconcileBilibiliDashTracks();
    if (isBilibili) {
      this.items.forEach((item: MediaItem) => {
        if (item.kind === 'm4s') item.status = 'ready';
      });
    }
    this.notifyChanged();
  }

  private reconcileBilibiliDashTracks(): void {
    const m4sItems: MediaItem[] = [];
    this.items.forEach((item: MediaItem) => {
      if (item.kind === 'm4s') m4sItems.push(item);
    });
    let belongs: boolean = MediaCore.isBilibiliPage(this.pageUrl);
    if (!belongs) {
      for (const item of m4sItems) {
        if (/(?:^|\.)bilivideo\.com$/i.test(MediaCore.host(item.url))) {
          belongs = true;
          break;
        }
      }
    }
    if (!belongs) return;
    const videos: MediaItem[] = [];
    const audios: MediaItem[] = [];
    for (const item of m4sItems) {
      if (item.mediaTrack === 'video') videos.push(item);
      if (item.mediaTrack === 'audio') audios.push(item);
    }
    if (videos.length === 0 || audios.length === 0) return;
    audios.sort((a: MediaItem, b: MediaItem): number => {
      const byBandwidth: number = b.bandwidth - a.bandwidth;
      if (byBandwidth !== 0) return byBandwidth;
      const byRank: number = MediaStore.audioRank(b) - MediaStore.audioRank(a);
      if (byRank !== 0) return byRank;
      return b.detectedAt - a.detectedAt;
    });
    const audio: MediaItem = audios[0];
    for (const video of videos) {
      video.audioUrl = audio.url;
      video.audioQualityId = audio.qualityId;
      video.audioCodecs = audio.codecs;
      video.audioBackupUrls = audio.backupUrls.slice();
      const merged = new Map<string, string>(audio.requestHeaders);
      video.requestHeaders.forEach((value: string, key: string) => merged.set(key, value));
      video.requestHeaders = merged;
    }
    const toDelete: string[] = [];
    this.items.forEach((item: MediaItem, key: string) => {
      if (item.kind === 'm4s' && item.mediaTrack === 'audio' && item.url === audio.url) toDelete.push(key);
    });
    for (const key of toDelete) this.items.delete(key);
  }

  private static audioRank(item: MediaItem): number {
    const match = /-1-(30280|30232|30216)\.m4s/i.exec(item.url);
    if (match === null) return 0;
    if (match[1] === '30280') return 3;
    if (match[1] === '30232') return 2;
    if (match[1] === '30216') return 1;
    return 0;
  }

  private reconcileDouyinMp4Tracks(): void {
    const videos: MediaItem[] = [];
    const audios: MediaItem[] = [];
    this.items.forEach((item: MediaItem) => {
      if (item.kind !== 'mp4') return;
      if (item.mediaTrack === 'video') videos.push(item);
      else if (item.mediaTrack === 'audio') audios.push(item);
    });
    if (videos.length === 0 || audios.length === 0) return;
    for (const video of videos) {
      const key: string = MediaStore.sessionKey(video);
      let best: MediaItem | null = null;
      let bestDelta: number = Number.MAX_VALUE;
      for (const candidate of audios) {
        if (key.length > 0 && key !== MediaStore.sessionKey(candidate)) continue;
        const delta: number = Math.abs(candidate.detectedAt - video.detectedAt);
        if (delta < bestDelta) {
          bestDelta = delta;
          best = candidate;
        }
      }
      if (best === null) continue;
      video.audioUrl = best.url;
      const merged = new Map<string, string>(best.requestHeaders);
      video.requestHeaders.forEach((value: string, headerKey: string) => merged.set(headerKey, value));
      video.requestHeaders = merged;
    }
    this.removePairedAudio('mp4', videos);
  }

  private static sessionKey(item: MediaItem): string {
    let value: string | null = MediaCore.queryParam(item.url, 'l');
    if (value === null || value.length === 0) value = MediaCore.queryParam(item.url, 'dy_q');
    return value === null ? '' : value;
  }

  private reconcileYouTubeTracks(): void {
    const videos: MediaItem[] = [];
    const audios: MediaItem[] = [];
    this.items.forEach((item: MediaItem) => {
      if (item.kind !== 'youtube') return;
      if (item.mediaTrack === 'video') videos.push(item);
      if (item.mediaTrack === 'audio') audios.push(item);
    });
    if (videos.length === 0 || audios.length === 0) return;
    for (const video of videos) {
      let best: MediaItem | null = null;
      let bestDelta: number = Number.MAX_VALUE;
      for (const audio of audios) {
        const delta: number = Math.abs(audio.detectedAt - video.detectedAt);
        if (delta < bestDelta) {
          bestDelta = delta;
          best = audio;
        }
      }
      if (best === null) continue;
      video.audioUrl = best.url;
      const merged = new Map<string, string>(best.requestHeaders);
      video.requestHeaders.forEach((value: string, headerKey: string) => merged.set(headerKey, value));
      video.requestHeaders = merged;
    }
    this.removePairedAudio('youtube', videos);
  }

  private removePairedAudio(kind: string, videos: MediaItem[]): void {
    const paired = new Set<string>();
    for (const video of videos) {
      if (video.audioUrl.length > 0) paired.add(video.audioUrl);
    }
    const toDelete: string[] = [];
    this.items.forEach((item: MediaItem, key: string) => {
      if (item.kind === kind && item.mediaTrack === 'audio' && paired.has(item.url)) toDelete.push(key);
    });
    for (const key of toDelete) this.items.delete(key);
  }

  // -------------------------------------------------------------------
  // B 站 DASH 元数据
  // -------------------------------------------------------------------

  private static isAuthoritativeSource(source: string): boolean {
    return source === 'playurlSSRData' || source === 'window.__playinfo__'
      || source === 'window.playinfo' || source === 'window.playurl-api';
  }

  private static codecRank(codecs: string): number {
    const c: string = codecs.toLowerCase();
    if (c.startsWith('avc1')) return 0;
    if (c.startsWith('hvc1') || c.startsWith('hev1')) return 1;
    if (c.startsWith('av01')) return 2;
    return 3;
  }

  private static codecFamily(codecs: string): string {
    const c: string = codecs.toLowerCase();
    if (c.startsWith('avc1')) return 'h264';
    if (c.startsWith('hvc1') || c.startsWith('hev1')) return 'h265';
    if (c.startsWith('av01')) return 'av1';
    return c.length > 0 ? c : 'other';
  }

  applyBilibiliDash(entries: DashEntry[], duration: number, source: string): boolean {
    const metadata = new Map<string, DashEntry>();
    for (const entry of entries) {
      if (entry.key.length > 0) metadata.set(entry.key.toLowerCase(), entry);
      if (entry.fileKey.length > 0) {
        const fileKey: string = entry.fileKey.toLowerCase();
        if (!metadata.has(fileKey)) metadata.set(fileKey, entry);
      }
    }
    const authoritative: boolean = MediaStore.isAuthoritativeSource(source);
    if (authoritative && this.bilibiliSsr) {
      let existingVideos: number = 0;
      let incomingVideos: number = 0;
      this.items.forEach((item: MediaItem) => {
        if (item.kind === 'm4s' && item.mediaTrack === 'video') existingVideos++;
      });
      for (const entry of entries) {
        if (entry.mediaTrack === 'video' && entry.url.length > 0) incomingVideos++;
      }
      if (existingVideos > incomingVideos) return false;
    }
    this.dashMetadata = metadata;
    if (authoritative) {
      this.bilibiliSsr = true;
      this.clearPendingM4s();
      const stale: string[] = [];
      this.items.forEach((item: MediaItem, key: string) => {
        if (item.kind === 'm4s') stale.push(key);
      });
      for (const key of stale) this.items.delete(key);

      let audio: DashEntry | null = null;
      for (const entry of entries) {
        if (entry.mediaTrack !== 'audio' || entry.url.length === 0) continue;
        if (audio === null || entry.bandwidth > audio.bandwidth) audio = entry;
      }
      const variantKeys: string[] = [];
      const variantMap = new Map<string, DashEntry>();
      for (const entry of entries) {
        if (entry.mediaTrack !== 'video' || entry.url.length === 0) continue;
        const qualityKey: string = entry.qualityId > 0 ? '' + entry.qualityId : (entry.width * 10000 + entry.height) + '';
        const variantKey: string = qualityKey + '|' + MediaStore.codecFamily(entry.codecs);
        const previous: DashEntry | undefined = variantMap.get(variantKey);
        if (previous === undefined) {
          variantKeys.push(variantKey);
          variantMap.set(variantKey, entry);
        } else if (entry.bandwidth > previous.bandwidth) {
          variantMap.set(variantKey, entry);
        }
      }
      const selectedVideos: DashEntry[] = [];
      for (const variantKey of variantKeys) {
        const entry: DashEntry | undefined = variantMap.get(variantKey);
        if (entry !== undefined) selectedVideos.push(entry);
      }
      selectedVideos.sort((a: DashEntry, b: DashEntry): number => {
        const byQuality: number = b.qualityId - a.qualityId;
        if (byQuality !== 0) return byQuality;
        return MediaStore.codecRank(a.codecs) - MediaStore.codecRank(b.codecs);
      });
      if (selectedVideos.length === 0 && audio !== null) {
        this.commitCandidate(audio.url, 'audio/mp4', 'bilibili-playurlSSRData', 'm4s', new Map<string, string>());
        const audioItem: MediaItem | undefined = this.items.get(audio.url);
        if (audioItem !== undefined) {
          audioItem.mediaTrack = 'audio';
          audioItem.status = 'ready';
          audioItem.duration = duration > 0 ? duration : null;
          audioItem.qualityId = audio.qualityId;
          audioItem.bandwidth = audio.bandwidth;
          audioItem.size = audio.size;
          audioItem.codecs = audio.codecs;
          audioItem.backupUrls = audio.backupUrls.slice();
        }
      }
      for (const detail of selectedVideos) {
        this.commitCandidate(detail.url, 'video/mp4', 'bilibili-playurlSSRData', 'm4s', new Map<string, string>());
        const item: MediaItem | undefined = this.items.get(detail.url);
        if (item === undefined) continue;
        item.mediaTrack = 'video';
        item.status = 'ready';
        if (audio !== null) {
          item.audioUrl = audio.url;
          item.audioQualityId = audio.qualityId;
          item.audioCodecs = audio.codecs;
          item.audioBackupUrls = audio.backupUrls.slice();
        }
        item.duration = duration > 0 ? duration : null;
        item.bandwidth = detail.bandwidth;
        item.size = detail.size;
        item.backupUrls = detail.backupUrls.slice();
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
    this.items.forEach((item: MediaItem) => {
      if (item.kind !== 'm4s') return;
      const pathname: string = MediaCore.path(item.url);
      const slash: number = pathname.lastIndexOf('/');
      const key: string = MediaCore.urlDecode(slash >= 0 ? pathname.substring(slash + 1) : pathname).toLowerCase();
      const detail: DashEntry | undefined = metadata.get(key);
      if (detail === undefined) return;
      if (detail.mediaTrack === 'audio' || detail.mediaTrack === 'video') item.mediaTrack = detail.mediaTrack;
      item.resolutionWidth = detail.width;
      item.resolutionHeight = detail.height;
      item.qualityId = detail.qualityId;
      item.qualityLabel = detail.qualityLabel;
      item.frameRate = detail.frameRate;
      item.codecs = detail.codecs;
    });
    this.reconcileBilibiliDashTracks();
    this.notifyChanged();
    return true;
  }

  // -------------------------------------------------------------------
  // 投屏时的音视频轨配对
  // -------------------------------------------------------------------

  pairedPlaybackItem(item: MediaItem): MediaItem {
    if (item.audioUrl.length > 0) return item;
    const all: MediaItem[] = [];
    this.items.forEach((candidate: MediaItem) => all.push(candidate));
    let pairedAudio: MediaItem | null = null;
    let pairedVideo: MediaItem | null = null;
    if (item.mediaTrack === 'video') pairedAudio = this.nearestTrack(all, item, 'audio');
    else if (item.mediaTrack === 'audio') pairedAudio = item;
    if (item.mediaTrack === 'audio') pairedVideo = this.nearestTrack(all, item, 'video');
    else if (item.mediaTrack === 'video') pairedVideo = item;
    const tracksArePaired: boolean = pairedVideo !== null && pairedAudio !== null
      && Math.abs(pairedVideo.detectedAt - pairedAudio.detectedAt) <= 120000;
    if (!tracksArePaired) return item;
    const video: MediaItem = pairedVideo as MediaItem;
    const audio: MediaItem = pairedAudio as MediaItem;
    const copy: MediaItem = video.clone();
    copy.audioUrl = audio.url;
    const headers = new Map<string, string>(video.requestHeaders);
    audio.requestHeaders.forEach((value: string, key: string) => headers.set(key, value));
    item.requestHeaders.forEach((value: string, key: string) => headers.set(key, value));
    copy.requestHeaders = DlnaCore.normalizeHeaders(headers);
    return copy;
  }

  private nearestTrack(all: MediaItem[], item: MediaItem, track: string): MediaItem | null {
    let best: MediaItem | null = null;
    let bestDelta: number = Number.MAX_VALUE;
    for (const candidate of all) {
      if (candidate.id === item.id) continue;
      if (candidate.mediaTrack !== track || candidate.kind !== item.kind) continue;
      const delta: number = Math.abs(candidate.detectedAt - item.detectedAt);
      if (delta < bestDelta) {
        bestDelta = delta;
        best = candidate;
      }
    }
    return best;
  }
}
