import { webview } from '@kit.ArkWeb';
import { window } from '@kit.ArkUI';
import { pasteboard } from '@kit.BasicServicesKit';
import { common } from '@kit.AbilityKit';
import { util } from '@kit.ArkTS';
import { DlnaCore, DlnaDevice } from '../core/DlnaCore';
import { DlnaClient, FlvInfo, M3u8Info, Mp4Info } from '../core/DlnaClient';
import { MediaCore } from '../core/MediaCore';
import { AdBlocker } from '../core/AdBlocker';
import { DashEntry, MediaItem, MediaStore } from '../core/MediaStore';
import { Prefs } from '../core/Prefs';
import { CastRecord, FavoriteSite, UserData, WatchRecord } from '../core/UserData';

class Bridge {
  private handler: (json: string) => void;

  constructor(handler: (json: string) => void) {
    this.handler = handler;
  }

  post(json: string): void {
    if (json.length > 0) this.handler(json);
  }
}

interface RawDashEntry {
  key?: string;
  fileKey?: string;
  url?: string;
  mediaTrack?: string;
  width?: number;
  height?: number;
  qualityId?: number;
  qualityLabel?: string;
  bandwidth?: number;
  size?: number;
  backupUrls?: string[];
  frameRate?: string | number;
  codecs?: string;
  mimeType?: string;
}

interface RawSite {
  name?: string;
  url?: string;
}

interface BridgeMessage {
  type?: string;
  url?: string;
  source?: string;
  contentType?: string;
  pageUrl?: string;
  duration?: number;
  changedAt?: number;
  entries?: RawDashEntry[];
  id?: string;
  sites?: RawSite[];
  title?: string;
  titleEdited?: boolean;
}

interface HomeSiteJson {
  name: string;
  url: string;
}

interface HomeHistoryJson {
  id: string;
  title: string;
  titleEdited: boolean;
  url: string;
  audioUrl: string;
  kind: string;
  domain: string;
  duration: number;
  deviceName: string;
  castAt: number;
}

interface HomeWatchJson {
  id: string;
  title: string;
  titleEdited: boolean;
  pageUrl: string;
  url: string;
  kind: string;
  domain: string;
  duration: number;
  watchedAt: number;
}

interface HomeStateJson {
  sites: HomeSiteJson[];
  history: HomeHistoryJson[];
  watch: HomeWatchJson[];
  device: string;
}

const COLOR_PRIMARY: string = '#007AFF';
const COLOR_TEXT: string = '#111111';
const COLOR_SECONDARY: string = '#6B6B70';
const COLOR_DANGER: string = '#FF3B30';
const COLOR_BG: string = '#F5F5F7';

/**
 * MediaTrace 鸿蒙版主界面：ArkWeb 内置浏览器 + 媒体发现面板 + DLNA 投屏面板。
 * 发现与投屏方法移植自 MediaTrace 扩展：onInterceptRequest（对应 webRequest）+ 文档开始注入脚本
 * （对应 content.js / traffic-main.js）+ UDP SSDP / HTTP SOAP（对应 native-host）。
 */
@Entry
@Component
struct Index {
  private webController: webview.WebviewController = new webview.WebviewController();
  private bridge: Bridge = new Bridge(() => {
  });
  private prefs: Prefs = new Prefs();
  private store: MediaStore = new MediaStore(() => {
  });

  @State scripts: ScriptItem[] = [];
  @State currentUrl: string = '';
  @State urlInput: string = '';
  @State progress: number = 0;
  @State detectEnabled: boolean = true;
  @State adBlockEnabled: boolean = true;
  @State adBlockedCount: number = 0;
  @State isFullScreen: boolean = false;

  @State items: MediaItem[] = [];
  @State devices: DlnaDevice[] = [];
  @State selectedDeviceId: string = '';
  @State connectedIds: string[] = [];

  @State sheetOpen: boolean = false;
  @State tabIndex: number = 0;

  @State deviceStatus: string = '尚未搜索设备';
  @State searching: boolean = false;
  @State logVisible: boolean = false;
  @State logText: string = '尚未开始搜索';
  @State manualVisible: boolean = false;
  @State manualName: string = '';
  @State manualUrl: string = '';
  @State rememberDevice: boolean = true;
  @State autoCastNext: boolean = false;

  @State castingActive: boolean = false;
  @State castingDeviceName: string = '';
  @State castInfo: string = '';
  @State castPercent: number = 0;

  private injectJs: string = '';
  private adBlocker: AdBlocker = AdBlocker.parse('');
  private userAgent: string = '';
  private favoriteSites: FavoriteSite[] = [];
  private castHistory: CastRecord[] = [];
  private watchHistory: WatchRecord[] = [];
  private currentPageTitle: string = '';
  private currentPageUrl: string = '';
  private castingDevice: DlnaDevice | null = null;
  private castingMediaUrl: string = '';
  private castingDuration: number = 0;
  private positionFailures: number = 0;
  private lastSeekAt: number = 0;
  private draggingSeek: boolean = false;
  private castTimer: number = -1;
  private autoCastTimer: number = -1;
  private autoCastInFlight: boolean = false;
  private autoCastSessionPage: string = '';
  private autoCastSessionMedia: string = '';
  private exitFullScreenAction: (() => void) | null = null;

  aboutToAppear(): void {
    const context = getContext(this) as common.UIAbilityContext;
    this.bridge = new Bridge((json: string) => {
      this.onBridgeMessage(json);
    });
    this.store = new MediaStore(() => {
      this.onStoreChanged();
    });
    this.prefs.init(context);
    this.detectEnabled = this.prefs.isDetectionEnabled();
    this.adBlockEnabled = this.prefs.isAdBlockEnabled();
    this.rememberDevice = this.prefs.isRememberDevice();
    this.autoCastNext = this.prefs.isAutoCastNext();
    this.devices = this.prefs.getDevices();
    this.selectedDeviceId = this.prefs.getSelectedDeviceId();
    if (this.findDevice(this.selectedDeviceId) === null) this.selectedDeviceId = '';
    this.connectedIds = this.prefs.getConnectedDeviceIds();
    this.favoriteSites = this.prefs.getSites();
    this.castHistory = this.prefs.getCastHistory();
    this.watchHistory = this.prefs.getWatchHistory();
    this.store.setDetectionEnabled(this.detectEnabled);
    try {
      const bytes: Uint8Array = context.resourceManager.getRawFileContentSync('inject.js');
      this.injectJs = util.TextDecoder.create('utf-8').decodeToString(bytes);
      this.scripts = [{ script: this.injectJs, scriptRules: ['*'] }];
    } catch (e) {
      this.injectJs = '';
    }
    try {
      const adBytes: Uint8Array = context.resourceManager.getRawFileContentSync('adblock.txt');
      this.adBlocker = AdBlocker.parse(util.TextDecoder.create('utf-8').decodeToString(adBytes));
    } catch (e) {
      this.adBlocker = AdBlocker.parse('');
    }
  }

  aboutToDisappear(): void {
    this.clearCastTimer();
    if (this.autoCastTimer >= 0) {
      clearTimeout(this.autoCastTimer);
      this.autoCastTimer = -1;
    }
  }

  onBackPress(): boolean {
    if (this.isFullScreen) {
      this.exitFullScreen();
      return true;
    }
    if (this.sheetOpen) {
      this.sheetOpen = false;
      return true;
    }
    try {
      if (this.webController.accessBackward()) {
        this.webController.backward();
        return true;
      }
    } catch (e) {
      // 忽略
    }
    return false;
  }

  // -------------------------------------------------------------------
  // 网页视频全屏（ArkWeb onFullScreenEnter / onFullScreenExit）
  // -------------------------------------------------------------------

  /** 网页进入全屏：隐藏应用自身的地址栏与底栏，并让主窗口进入沉浸式横屏。 */
  private enterFullScreen(exitAction: () => void): void {
    this.exitFullScreenAction = exitAction;
    this.sheetOpen = false;
    this.isFullScreen = true;
    this.updateWindowForFullScreen(true);
  }

  /** 退出全屏（返回键或网页自身退出）：恢复应用界面、系统栏与屏幕方向。 */
  private leaveFullScreen(): void {
    if (!this.isFullScreen) return;
    this.isFullScreen = false;
    this.exitFullScreenAction = null;
    this.updateWindowForFullScreen(false);
  }

  private exitFullScreen(): void {
    const action: (() => void) | null = this.exitFullScreenAction;
    if (action !== null) {
      try {
        action();
      } catch (e) {
        // 页面可能已退出全屏
      }
    }
    this.leaveFullScreen();
  }

  private async updateWindowForFullScreen(fullscreen: boolean): Promise<void> {
    try {
      const context = getContext(this) as common.UIAbilityContext;
      const mainWindow: window.Window = await window.getLastWindow(context);
      if (fullscreen) {
        await mainWindow.setWindowLayoutFullScreen(true);
        await mainWindow.setSpecificSystemBarEnabled('status', false).catch(() => {
          // 部分设备不支持单独控制系统栏
        });
        await mainWindow.setSpecificSystemBarEnabled('navigation', false).catch(() => {
          // 部分设备不支持单独控制系统栏
        });
        await mainWindow.setSpecificSystemBarEnabled('navigationIndicator', false).catch(() => {
          // 部分设备不支持单独控制系统栏
        });
        await mainWindow.setPreferredOrientation(window.Orientation.AUTO_ROTATION_LANDSCAPE).catch(() => {
          // 部分设备不支持强制横屏
        });
      } else {
        await mainWindow.setPreferredOrientation(window.Orientation.UNSPECIFIED).catch(() => {
          // 忽略恢复方向失败
        });
        await mainWindow.setSpecificSystemBarEnabled('status', true).catch(() => {
          // 忽略恢复系统栏失败
        });
        await mainWindow.setSpecificSystemBarEnabled('navigation', true).catch(() => {
          // 忽略恢复系统栏失败
        });
        await mainWindow.setSpecificSystemBarEnabled('navigationIndicator', true).catch(() => {
          // 忽略恢复系统栏失败
        });
        await mainWindow.setWindowLayoutFullScreen(false).catch(() => {
          // 忽略恢复布局失败
        });
      }
    } catch (e) {
      // 窗口状态切换失败时仍保留界面层级的全屏布局
    }
  }

  // -------------------------------------------------------------------
  // 页面与发现
  // -------------------------------------------------------------------

  private onMainFrameUrl(url: string): void {
    if (url.length === 0 || url === this.currentPageUrl) return;
    this.currentPageUrl = url;
    this.currentPageTitle = '';
    this.currentUrl = url;
    if (url.startsWith('http://') || url.startsWith('https://')) this.urlInput = url;
    else if (this.isHomeUrl(url)) this.urlInput = '';
    this.store.setPage(url);
  }

  private onStoreChanged(): void {
    this.syncItems();
    this.startEnrichment();
    this.scheduleAutoCast();
  }

  private syncItems(): void {
    this.items = this.detectEnabled ? this.store.snapshot() : [];
  }

  private onDetectToggle(isOn: boolean): void {
    if (isOn === this.detectEnabled) return;
    this.detectEnabled = isOn;
    this.prefs.saveDetectionEnabled(isOn);
    this.store.setDetectionEnabled(isOn);
    if (isOn) {
      this.showToast('自动检测已开启，正在刷新页面以重新捕获媒体');
      this.reload();
    } else {
      this.items = [];
      this.showToast('自动检测已关闭，已清空当前页面检测结果');
    }
  }

  private onAdBlockToggle(): void {
    const next: boolean = !this.adBlockEnabled;
    this.adBlockEnabled = next;
    this.prefs.saveAdBlockEnabled(next);
    if (next) {
      this.showToast('广告拦截已开启：已按内置规则拦截广告与追踪请求，正在刷新页面');
    } else {
      this.showToast('广告拦截已关闭，正在刷新页面');
    }
    this.reload();
  }

  private onBridgeMessage(json: string): void {
    try {
      const msg: BridgeMessage = JSON.parse(json) as BridgeMessage;
      const type: string = msg.type !== undefined ? msg.type : '';
      if (type === 'DISCOVERED_URL') {
        const pageUrl: string = msg.pageUrl !== undefined ? msg.pageUrl : '';
        if (pageUrl.length > 0 && this.currentPageUrl.length > 0 && pageUrl !== this.currentPageUrl) return;
        this.store.addCandidate(msg.url !== undefined ? msg.url : '', msg.contentType !== undefined ? msg.contentType : '',
          msg.source !== undefined ? msg.source : 'dom', null);
      } else if (type === 'PAGE_NAVIGATION_STARTED' || type === 'PAGE_NAVIGATED') {
        if (msg.url !== undefined && msg.url.length > 0) this.onMainFrameUrl(msg.url);
      } else if (type === 'BILIBILI_DASH_METADATA') {
        const entries: DashEntry[] = [];
        const rawEntries: RawDashEntry[] = msg.entries !== undefined ? msg.entries : [];
        for (const raw of rawEntries) {
          const entry = new DashEntry();
          entry.key = raw.key !== undefined ? raw.key : '';
          entry.fileKey = raw.fileKey !== undefined ? raw.fileKey : '';
          entry.url = raw.url !== undefined ? raw.url : '';
          entry.mediaTrack = raw.mediaTrack !== undefined ? raw.mediaTrack : 'unknown';
          entry.width = raw.width !== undefined ? raw.width : 0;
          entry.height = raw.height !== undefined ? raw.height : 0;
          entry.qualityId = raw.qualityId !== undefined ? raw.qualityId : 0;
          entry.qualityLabel = raw.qualityLabel !== undefined ? raw.qualityLabel : '';
          entry.bandwidth = raw.bandwidth !== undefined ? raw.bandwidth : 0;
          entry.size = raw.size !== undefined ? raw.size : 0;
          entry.backupUrls = raw.backupUrls !== undefined ? raw.backupUrls : [];
          entry.frameRate = raw.frameRate !== undefined ? String(raw.frameRate) : '';
          entry.codecs = raw.codecs !== undefined ? raw.codecs : '';
          entry.mimeType = raw.mimeType !== undefined ? raw.mimeType : '';
          entries.push(entry);
        }
        this.store.applyBilibiliDash(entries, msg.duration !== undefined ? msg.duration : 0,
          msg.source !== undefined ? msg.source : '');
      } else if (type === 'SAVE_SITES') {
        const next: FavoriteSite[] = [];
        const rawSites: RawSite[] = msg.sites !== undefined ? msg.sites : [];
        for (const raw of rawSites) {
          next.push(new FavoriteSite(raw.name !== undefined ? raw.name : '', raw.url !== undefined ? raw.url : ''));
        }
        this.favoriteSites = UserData.normalizeSites(next);
        this.prefs.saveSites(this.favoriteSites);
        this.pushHomeState();
      } else if (type === 'CAST_HISTORY') {
        this.castHistoryRecord(msg.id !== undefined ? msg.id : '');
      } else if (type === 'DELETE_HISTORY') {
        this.castHistory = UserData.removeRecord(this.castHistory, msg.id !== undefined ? msg.id : '');
        this.prefs.saveCastHistory(this.castHistory);
        this.pushHomeState();
      } else if (type === 'CLEAR_HISTORY') {
        this.castHistory = [];
        this.prefs.saveCastHistory(this.castHistory);
        this.pushHomeState();
      } else if (type === 'RENAME_HISTORY') {
        this.castHistory = UserData.renameCast(this.castHistory, msg.id !== undefined ? msg.id : '',
          msg.title !== undefined ? msg.title : '');
        this.prefs.saveCastHistory(this.castHistory);
        this.pushHomeState();
      } else if (type === 'PAGE_TITLE') {
        const pageUrl: string = msg.pageUrl !== undefined ? msg.pageUrl : '';
        const title: string = msg.title !== undefined ? msg.title : '';
        if (this.isHttpUrl(pageUrl) && (this.currentPageUrl.length === 0 || pageUrl === this.currentPageUrl)) {
          this.currentPageTitle = title;
        }
      } else if (type === 'VIDEO_PLAYING') {
        let pageUrl: string = msg.pageUrl !== undefined ? msg.pageUrl : '';
        if (!this.isHttpUrl(pageUrl)) pageUrl = this.isHttpUrl(this.currentPageUrl) ? this.currentPageUrl : '';
        let title: string = msg.title !== undefined ? msg.title : '';
        if (title.length === 0) title = this.currentPageTitle;
        const mediaUrl: string = msg.url !== undefined ? msg.url : '';
        let kind: string = '';
        if (mediaUrl.length > 0) {
          const detected: string | null = MediaCore.classifyUrl(mediaUrl, '');
          if (detected !== null) kind = detected;
        }
        this.rememberWatch(pageUrl, title, mediaUrl, kind, msg.duration !== undefined ? msg.duration : 0);
      } else if (type === 'OPEN_WATCH') {
        const record: WatchRecord | null = UserData.findWatch(this.watchHistory, msg.id !== undefined ? msg.id : '');
        if (record !== null && this.isHttpUrl(record.pageUrl)) {
          try {
            this.webController.loadUrl(record.pageUrl);
          } catch (e) {
            this.showToast('无法打开该页面');
          }
        }
      } else if (type === 'RENAME_WATCH') {
        this.watchHistory = UserData.renameWatch(this.watchHistory, msg.id !== undefined ? msg.id : '',
          msg.title !== undefined ? msg.title : '');
        this.prefs.saveWatchHistory(this.watchHistory);
        this.pushHomeState();
      } else if (type === 'DELETE_WATCH') {
        this.watchHistory = UserData.removeWatch(this.watchHistory, msg.id !== undefined ? msg.id : '');
        this.prefs.saveWatchHistory(this.watchHistory);
        this.pushHomeState();
      } else if (type === 'CLEAR_WATCH') {
        this.watchHistory = [];
        this.prefs.saveWatchHistory(this.watchHistory);
        this.pushHomeState();
      }
    } catch (e) {
      // 忽略格式异常的消息
    }
  }

  // -------------------------------------------------------------------
  // 首页数据：常用网站与投屏记录（与 home.html 的 window.MT 交互）
  // -------------------------------------------------------------------

  private isHomeUrl(url: string): boolean {
    return url.startsWith('resource://rawfile') || url.endsWith('/home.html');
  }

  private isHttpUrl(url: string): boolean {
    return url.startsWith('http://') || url.startsWith('https://');
  }

  private pushHomeState(): void {
    if (!this.isHomeUrl(this.currentUrl)) return;
    try {
      const sitesJson: HomeSiteJson[] = [];
      for (const site of this.favoriteSites) {
        sitesJson.push({ name: site.name, url: site.url });
      }
      const historyJson: HomeHistoryJson[] = [];
      for (const record of this.castHistory) {
        historyJson.push({
          id: record.id,
          title: record.title,
          titleEdited: record.titleEdited,
          url: record.url,
          audioUrl: record.audioUrl,
          kind: record.kind,
          domain: record.domain,
          duration: record.duration !== null ? record.duration : 0,
          deviceName: record.deviceName,
          castAt: record.castAt
        });
      }
      const watchJson: HomeWatchJson[] = [];
      for (const record of this.watchHistory) {
        watchJson.push({
          id: record.id,
          title: record.title,
          titleEdited: record.titleEdited,
          pageUrl: record.pageUrl,
          url: record.url,
          kind: record.kind,
          domain: record.domain,
          duration: record.duration !== null ? record.duration : 0,
          watchedAt: record.watchedAt
        });
      }
      let deviceName: string = '';
      if (this.castingActive && this.castingDevice !== null) {
        deviceName = this.castingDevice.name;
      } else {
        const selected: DlnaDevice | null = this.findDevice(this.selectedDeviceId);
        if (selected !== null) deviceName = selected.name;
      }
      const state: HomeStateJson = { sites: sitesJson, history: historyJson, watch: watchJson, device: deviceName };
      const json: string = JSON.stringify(state);
      this.webController.runJavaScript('window.MT && window.MT.setState(' + json + ');').catch(() => {
        // 首页尚未就绪时忽略
      });
    } catch (e) {
      // 首页状态推送失败不影响主流程
    }
  }

  private notifyCastResult(id: string, ok: boolean, message: string): void {
    if (!this.isHomeUrl(this.currentUrl)) return;
    try {
      const js: string = 'window.MT && window.MT.onCastResult(' + JSON.stringify(id) + ','
        + (ok ? 'true' : 'false') + ',' + JSON.stringify(message) + ');';
      this.webController.runJavaScript(js).catch(() => {
        // 首页未就绪时忽略
      });
    } catch (e) {
      // 忽略
    }
  }

  private injectToPage(): void {
    if (this.injectJs.length > 0) {
      try {
        this.webController.runJavaScript(this.injectJs).catch(() => {
          // 页面尚未就绪时忽略，onPageEnd 会再次注入
        });
      } catch (e) {
        // 控制器尚未绑定时忽略
      }
    }
    // 广告拦截：隐藏页面中的广告占位元素（通用选择器 + 当前站点专用选择器）
    if (this.adBlockEnabled && this.currentPageUrl.startsWith('http')) {
      const script: string = this.adBlocker.cosmeticScript(this.currentPageUrl);
      if (script.length > 0) {
        try {
          this.webController.runJavaScript(script).catch(() => {
            // 页面尚未就绪时忽略
          });
        } catch (e) {
          // 控制器尚未绑定时忽略
        }
      }
    }
  }

  // -------------------------------------------------------------------
  // 地址栏与导航
  // -------------------------------------------------------------------

  private navigateFromInput(): void {
    const input: string = this.urlInput.trim();
    if (input.length === 0) return;
    let target: string = input;
    if (!input.startsWith('http://') && !input.startsWith('https://')) {
      if (input.includes('.') && !input.includes(' ')) target = 'https://' + input;
      else target = 'https://www.bing.com/search?q=' + encodeURIComponent(input);
    }
    this.urlInput = target;
    try {
      this.webController.loadUrl(target);
    } catch (e) {
      this.showToast('无法打开该地址');
    }
  }

  private goBack(): void {
    try {
      if (this.webController.accessBackward()) this.webController.backward();
    } catch (e) {
      // 忽略
    }
  }

  private goForward(): void {
    try {
      if (this.webController.accessForward()) this.webController.forward();
    } catch (e) {
      // 忽略
    }
  }

  private reload(): void {
    try {
      this.webController.refresh();
    } catch (e) {
      // 忽略
    }
  }

  private goHome(): void {
    try {
      this.webController.loadUrl($rawfile('home.html'));
    } catch (e) {
      // 忽略
    }
  }

  // -------------------------------------------------------------------
  // 元数据解析
  // -------------------------------------------------------------------

  private buildPlaybackHeaders(item: MediaItem): Map<string, string> {
    const captured = new Map<string, string>(item.requestHeaders);
    this.store.requestHeadersFor(item.url).forEach((value: string, key: string) => {
      if (!captured.has(key)) captured.set(key, value);
    });
    if (!captured.has('Cookie')) {
      try {
        const cookie: string = webview.WebCookieManager.fetchCookieSync(item.url, false);
        if (cookie.length > 0) captured.set('Cookie', cookie);
      } catch (e) {
        // CookieManager 不可用时忽略
      }
    }
    const page: string = (this.currentPageUrl.startsWith('http://') || this.currentPageUrl.startsWith('https://'))
      ? this.currentPageUrl : '';
    const headers: Map<string, string> = DlnaCore.playbackHeadersForPage(page, captured);
    if (!headers.has('User-Agent') && this.userAgent.length > 0) headers.set('User-Agent', this.userAgent);
    return headers;
  }

  private startEnrichment(): void {
    if (!this.detectEnabled) return;
    let changed: boolean = false;
    for (const item of this.store.snapshot()) {
      if (item.status !== 'idle') continue;
      if (item.kind !== 'm3u8' && item.kind !== 'mp4' && item.kind !== 'flv') continue;
      this.enrich(item);
      changed = true;
    }
    if (changed) this.items = this.store.snapshot();
  }

  private enrich(item: MediaItem): void {
    if (item.status !== 'idle') return;
    item.status = 'loading';
    const itemId: string = item.id;
    const kind: string = item.kind;
    const url: string = item.url;
    const headers: Map<string, string> = this.buildPlaybackHeaders(item);
    const run = async (): Promise<void> => {
      try {
        if (kind === 'm3u8') {
          const info: M3u8Info = await DlnaClient.getM3u8Info(url, headers);
          this.applyEnrichment(itemId, 'ready', '', info, null, null);
        } else if (kind === 'mp4') {
          const info: Mp4Info = await DlnaClient.getMp4Duration(url, headers);
          this.applyEnrichment(itemId, 'ready', '', null, info, null);
        } else {
          const info: FlvInfo = await DlnaClient.getFlvInfo(url, headers);
          this.applyEnrichment(itemId, 'ready', '', null, null, info);
        }
      } catch (error) {
        this.applyEnrichment(itemId, 'error', DlnaClient.errorText(error as Object), null, null, null);
      }
    };
    run();
  }

  private applyEnrichment(itemId: string, status: string, error: string, m3u8Info: M3u8Info | null,
    mp4Info: Mp4Info | null, flvInfo: FlvInfo | null): void {
    const item: MediaItem | null = this.store.getById(itemId);
    if (item === null) return;
    item.status = status;
    item.error = error;
    if (m3u8Info !== null) {
      item.duration = m3u8Info.duration;
      item.streamType = m3u8Info.streamType;
      const groups: string[] = [];
      for (const segment of m3u8Info.segments) {
        try {
          const groupKey: string = MediaCore.streamGroupKey(segment);
          if (!groups.includes(groupKey)) groups.push(groupKey);
        } catch (e) {
          // 非法地址
        }
      }
      item.hlsChildGroups = groups;
      const playlists: string[] = [];
      for (const child of m3u8Info.childPlaylists) {
        try {
          const playlistKey: string = MediaCore.playlistKey(child);
          if (!playlists.includes(playlistKey)) playlists.push(playlistKey);
        } catch (e) {
          // 非法地址
        }
      }
      item.hlsChildPlaylists = playlists;
      this.store.registerHlsManifestChildren(m3u8Info.segments);
      this.store.registerHlsChildPlaylists(item, m3u8Info.childPlaylists);
    }
    if (mp4Info !== null) {
      item.duration = mp4Info.duration;
      item.bytesRead = mp4Info.bytesRead;
      item.streamType = 'vod';
    }
    if (flvInfo !== null) {
      item.duration = flvInfo.duration;
      item.bytesRead = flvInfo.bytesRead;
      item.streamType = flvInfo.streamType;
    }
    this.items = this.store.snapshot();
  }

  // -------------------------------------------------------------------
  // 投屏
  // -------------------------------------------------------------------

  private findDevice(id: string): DlnaDevice | null {
    if (id.length === 0) return null;
    for (const device of this.devices) {
      if (device.id === id) return device;
    }
    return null;
  }

  private castItem(item: MediaItem): void {
    const device: DlnaDevice | null = this.findDevice(this.selectedDeviceId);
    if (device === null) {
      this.openSheet(1);
      this.deviceStatus = '请先选择一个 DLNA 设备';
      this.showToast('请先选择一个 DLNA 设备');
      return;
    }
    this.performCast(item, device);
  }

  private performCast(item: MediaItem, device: DlnaDevice): void {
    const playback: MediaItem = this.store.pairedPlaybackItem(item);
    playback.title = this.currentPageTitle;
    const headers: Map<string, string> = this.buildPlaybackHeaders(playback);
    this.showToast('正在连接 ' + device.name + ' …');
    const run = async (): Promise<void> => {
      try {
        await DlnaClient.cast(device, playback.url, playback.audioUrl, playback.kind, playback.domain, headers);
        this.onCastSuccess(device, playback);
      } catch (error) {
        const message: string = DlnaClient.errorText(error as Object);
        this.deviceStatus = message;
        this.showToast('投屏失败：' + message);
      }
    };
    run();
  }

  private onCastSuccess(device: DlnaDevice, playback: MediaItem): void {
    if (!this.connectedIds.includes(device.id)) {
      const connected: string[] = this.connectedIds.slice();
      connected.push(device.id);
      this.connectedIds = connected;
      this.prefs.saveConnectedDeviceIds(connected);
    }
    if (this.rememberDevice) {
      this.selectedDeviceId = device.id;
      this.prefs.saveSelectedDeviceId(device.id);
    }
    this.autoCastSessionPage = this.currentPageUrl;
    this.autoCastSessionMedia = playback.url;
    this.rememberCast(device, playback);
    this.rememberWatchForPlayback(playback);
    this.showToast('已发送到设备：' + device.name);
    this.startCastingSession(device, playback);
  }

  /** 记录一次观看（页面地址 + 视频名称）：同一页面只保留最新一条并置顶，手动改过的名称不会被覆盖。 */
  private rememberWatch(pageUrl: string, title: string, url: string, kind: string, duration: number): void {
    try {
      if (!this.isHttpUrl(pageUrl)) return;
      const record = new WatchRecord();
      record.pageUrl = pageUrl;
      record.title = title;
      record.url = url;
      record.kind = kind;
      record.domain = UserData.hostOf(pageUrl);
      record.duration = duration > 0 ? duration : null;
      record.watchedAt = Date.now();
      this.watchHistory = UserData.recordWatch(this.watchHistory, record);
      this.prefs.saveWatchHistory(this.watchHistory);
      this.pushHomeState();
    } catch (e) {
      // 记录失败不影响观看
    }
  }

  private rememberWatchForPlayback(playback: MediaItem): void {
    const pageUrl: string = this.isHttpUrl(this.currentPageUrl) ? this.currentPageUrl : playback.pageUrl;
    const title: string = playback.title.length > 0 ? playback.title : this.currentPageTitle;
    let kind: string = playback.kind;
    if (kind.length === 0 && playback.url.length > 0) {
      const detected: string | null = MediaCore.classifyUrl(playback.url, '');
      if (detected !== null) kind = detected;
    }
    const duration: number = playback.duration !== null ? playback.duration : 0;
    this.rememberWatch(pageUrl, title, playback.url, kind, duration);
  }

  /** 投屏成功后写入首页“投屏记录”（同一媒体地址只保留最新一条并置顶）。 */
  private rememberCast(device: DlnaDevice, playback: MediaItem): void {
    try {
      const record = new CastRecord();
      record.title = playback.title.length > 0 ? playback.title : this.currentPageTitle;
      record.titleEdited = false;
      record.url = playback.url;
      record.audioUrl = playback.audioUrl;
      record.kind = playback.kind;
      record.domain = playback.domain.length > 0 ? playback.domain : UserData.hostOf(playback.url);
      const httpPage: boolean = this.currentPageUrl.startsWith('http://') || this.currentPageUrl.startsWith('https://');
      record.pageUrl = httpPage ? this.currentPageUrl : playback.pageUrl;
      record.duration = playback.duration;
      record.deviceName = device.name;
      record.castAt = Date.now();
      record.headers = this.buildPlaybackHeaders(playback);
      this.castHistory = UserData.recordCast(this.castHistory, record);
      this.prefs.saveCastHistory(this.castHistory);
      this.pushHomeState();
    } catch (e) {
      // 记录失败不影响投屏
    }
  }

  /** 首页“一键投屏”：按保存的地址、类型与请求头直接投到当前选择的设备。 */
  private castHistoryRecord(id: string): void {
    const record: CastRecord | null = UserData.findRecord(this.castHistory, id);
    if (record === null) {
      this.notifyCastResult(id, false, '投屏记录不存在');
      return;
    }
    const device: DlnaDevice | null = this.findDevice(this.selectedDeviceId);
    if (device === null) {
      this.openSheet(1);
      this.deviceStatus = '请先选择一个 DLNA 设备';
      this.showToast('请先选择一个 DLNA 设备');
      this.notifyCastResult(id, false, '请先选择设备');
      return;
    }
    const headers: Map<string, string> = this.buildHistoryHeaders(record);
    this.autoCastInFlight = true;
    const run = async (): Promise<void> => {
      try {
        await DlnaClient.cast(device, record.url, record.audioUrl, record.kind, record.domain, headers);
        this.autoCastInFlight = false;
        const playback = new MediaItem();
        playback.title = record.title;
        playback.url = record.url;
        playback.audioUrl = record.audioUrl;
        playback.kind = record.kind;
        playback.domain = record.domain;
        playback.pageUrl = record.pageUrl;
        playback.duration = record.duration;
        playback.status = 'ready';
        playback.requestHeaders = headers;
        this.onCastSuccess(device, playback);
        this.notifyCastResult(id, true, '');
      } catch (error) {
        this.autoCastInFlight = false;
        const message: string = DlnaClient.errorText(error as Object);
        this.deviceStatus = message;
        this.showToast('投屏失败：' + message);
        this.notifyCastResult(id, false, message);
      }
    };
    run();
  }

  /** 复用记录中的请求头（Referer / Origin / UA 等），Cookie 用当前登录态刷新。 */
  private buildHistoryHeaders(record: CastRecord): Map<string, string> {
    const captured = new Map<string, string>(record.headers);
    try {
      const cookie: string = webview.WebCookieManager.fetchCookieSync(record.url, false);
      if (cookie.length > 0) captured.set('Cookie', cookie);
    } catch (e) {
      // CookieManager 不可用时沿用记录中的 Cookie
    }
    const headers: Map<string, string> = DlnaCore.playbackHeadersForPage(record.pageUrl, captured);
    if (!headers.has('User-Agent') && this.userAgent.length > 0) headers.set('User-Agent', this.userAgent);
    return headers;
  }

  private startCastingSession(device: DlnaDevice, playback: MediaItem): void {
    this.clearCastTimer();
    this.castingActive = true;
    this.castingDevice = device.copy();
    this.castingDeviceName = device.name;
    this.castingMediaUrl = playback.url;
    this.castingDuration = playback.duration !== null ? playback.duration : 0;
    this.positionFailures = 0;
    this.lastSeekAt = 0;
    this.castPercent = 0;
    this.castInfo = '正在连接 ' + device.name + ' …';
    this.pushHomeState();
    this.castTimer = setTimeout(() => {
      this.pollPosition();
    }, 1500);
  }

  private clearCastTimer(): void {
    if (this.castTimer >= 0) {
      clearTimeout(this.castTimer);
      this.castTimer = -1;
    }
  }

  private pollPosition(): void {
    if (!this.castingActive || this.castingDevice === null) return;
    const device: DlnaDevice = this.castingDevice;
    const run = async (): Promise<void> => {
      try {
        const positionInfo: number[] = await DlnaClient.position(device);
        if (!this.castingActive) return;
        this.positionFailures = 0;
        const position: number = Math.max(0, positionInfo[0]);
        const duration: number = positionInfo[1] > 0 ? positionInfo[1] : this.castingDuration;
        if (duration > 0) {
          this.castingDuration = duration;
          if (!this.draggingSeek && Date.now() - this.lastSeekAt > 2500) {
            this.castPercent = Math.min(1000, Math.max(0, Math.round(position / duration * 1000)));
          }
          this.castInfo = device.name + ' · ' + MediaCore.formatDuration(position) + ' / ' + MediaCore.formatDuration(duration);
        } else {
          this.castInfo = device.name + ' · ' + MediaCore.formatDuration(position);
        }
      } catch (error) {
        if (!this.castingActive) return;
        this.positionFailures++;
        if (this.positionFailures >= 3) {
          this.castingActive = false;
          this.castInfo = '设备无响应，已停止同步';
          this.showToast('投屏同步中断：设备未响应进度查询');
          return;
        }
      }
      if (this.castingActive) {
        this.castTimer = setTimeout(() => {
          this.pollPosition();
        }, 4000);
      }
    };
    run();
  }

  private onCastSliderChange(value: number, mode: SliderChangeMode): void {
    if (mode === SliderChangeMode.Begin) {
      this.draggingSeek = true;
      this.castPercent = Math.round(value);
    } else if (mode === SliderChangeMode.Moving) {
      this.castPercent = Math.round(value);
    } else if (mode === SliderChangeMode.End) {
      this.draggingSeek = false;
      this.castPercent = Math.round(value);
      if (this.castingActive && this.castingDevice !== null && this.castingDuration > 0) {
        const target: number = this.castingDuration * value / 1000;
        this.seekCasting(target);
      }
    }
  }

  private seekCasting(seconds: number): void {
    if (this.castingDevice === null) return;
    const device: DlnaDevice = this.castingDevice;
    this.lastSeekAt = Date.now();
    const run = async (): Promise<void> => {
      try {
        await DlnaClient.seek(device, seconds);
        this.showToast('已跳转到 ' + MediaCore.formatDuration(seconds));
      } catch (error) {
        this.showToast('快进失败：' + DlnaClient.errorText(error as Object));
      }
    };
    run();
  }

  private stopCasting(): void {
    const device: DlnaDevice | null = this.castingDevice;
    this.castingActive = false;
    this.clearCastTimer();
    this.castingDevice = null;
    this.castingDeviceName = '';
    this.castingMediaUrl = '';
    this.castingDuration = 0;
    this.autoCastSessionPage = '';
    this.autoCastSessionMedia = '';
    this.pushHomeState();
    if (device !== null) {
      const target: DlnaDevice = device;
      const run = async (): Promise<void> => {
        try {
          await DlnaClient.stop(target);
        } catch (e) {
          // 设备可能已停止
        }
      };
      run();
      this.showToast('已停止投屏');
    }
  }

  private scheduleAutoCast(): void {
    if (!this.autoCastNext || this.selectedDeviceId.length === 0) return;
    if (this.autoCastTimer >= 0) clearTimeout(this.autoCastTimer);
    this.autoCastTimer = setTimeout(() => {
      this.autoCastTimer = -1;
      this.runAutoCast();
    }, 800);
  }

  private runAutoCast(): void {
    if (!this.autoCastNext || this.autoCastInFlight) return;
    const device: DlnaDevice | null = this.findDevice(this.selectedDeviceId);
    if (device === null) return;
    let latest: MediaItem | null = null;
    for (const item of this.store.snapshot()) {
      if (item.kind === 'm3u8' || item.kind === 'mp4' || item.kind === 'flv' || item.kind === 'youtube') {
        latest = item;
        break;
      }
    }
    if (latest === null) return;
    if (latest.pageUrl.length > 0 && latest.pageUrl !== this.currentPageUrl) return;
    if (this.castingActive && latest.url === this.castingMediaUrl) return;
    if (this.currentPageUrl === this.autoCastSessionPage && latest.url === this.autoCastSessionMedia) return;
    this.autoCastInFlight = true;
    const playback: MediaItem = this.store.pairedPlaybackItem(latest);
    const headers: Map<string, string> = this.buildPlaybackHeaders(playback);
    const run = async (): Promise<void> => {
      try {
        await DlnaClient.cast(device, playback.url, playback.audioUrl, playback.kind, playback.domain, headers);
        this.autoCastInFlight = false;
        this.onCastSuccess(device, playback);
      } catch (error) {
        this.autoCastInFlight = false;
      }
    };
    run();
  }

  // -------------------------------------------------------------------
  // 设备管理
  // -------------------------------------------------------------------

  private refreshDevices(): void {
    if (this.searching) return;
    this.searching = true;
    this.deviceStatus = '正在搜索局域网设备…';
    const logs: string[] = ['[' + this.timeString() + '] 开始 SSDP 搜索'];
    this.logText = logs.join('\n');
    const run = async (): Promise<void> => {
      try {
        const found: DlnaDevice[] = await DlnaClient.discover((line: string) => {
          logs.push(line);
          this.logText = logs.join('\n');
        });
        const merged: DlnaDevice[] = this.devices.slice();
        for (const device of found) {
          let index: number = -1;
          for (let i = 0; i < merged.length; i++) {
            if (merged[i].id === device.id) {
              index = i;
              break;
            }
          }
          if (index >= 0) {
            if (merged[index].manual) device.manual = true;
            merged[index] = device;
          } else {
            merged.push(device);
          }
        }
        this.devices = merged;
        this.prefs.saveDevices(merged);
        this.searching = false;
        this.deviceStatus = '搜索完成 · ' + merged.length + ' 个设备';
        this.logText = logs.join('\n');
        this.pushHomeState();
        this.showToast(found.length > 0 ? '发现 ' + found.length + ' 个可用的 DLNA 设备'
          : '未发现可用设备，请确认设备位于同一局域网');
      } catch (error) {
        this.searching = false;
        const message: string = DlnaClient.errorText(error as Object);
        this.deviceStatus = '搜索失败：' + message;
        this.logText = logs.join('\n');
        this.showToast('搜索失败：' + message);
      }
    };
    run();
  }

  private addManualDevice(): void {
    const name: string = this.manualName.trim();
    const address: string = this.manualUrl.trim();
    if (address.length === 0) {
      this.showToast('请输入设备描述地址或 AVTransport Control URL');
      return;
    }
    this.deviceStatus = '正在解析设备描述…';
    const run = async (): Promise<void> => {
      try {
        const resolved: DlnaDevice = await DlnaClient.resolveManualDevice(name, address);
        const next: DlnaDevice[] = [];
        for (const device of this.devices) {
          if (device.id === resolved.id || device.controlURL === resolved.controlURL) continue;
          next.push(device);
        }
        next.push(resolved);
        this.devices = next;
        this.prefs.saveDevices(next);
        this.manualVisible = false;
        this.manualName = '';
        this.manualUrl = '';
        this.deviceStatus = '已添加 · ' + resolved.name;
        this.showToast('设备已添加：' + resolved.name);
      } catch (error) {
        const message: string = DlnaClient.errorText(error as Object);
        this.deviceStatus = message;
        this.showToast('添加失败：' + message);
      }
    };
    run();
  }

  private selectDevice(device: DlnaDevice): void {
    this.selectedDeviceId = device.id;
    if (this.rememberDevice) this.prefs.saveSelectedDeviceId(device.id);
    this.pushHomeState();
    this.showToast('已选择设备：' + device.name);
  }

  private removeDevice(device: DlnaDevice): void {
    const next: DlnaDevice[] = [];
    for (const item of this.devices) {
      if (item.id !== device.id) next.push(item);
    }
    this.devices = next;
    if (this.selectedDeviceId === device.id) {
      this.selectedDeviceId = '';
      this.prefs.saveSelectedDeviceId('');
    }
    const connected: string[] = [];
    for (const id of this.connectedIds) {
      if (id !== device.id) connected.push(id);
    }
    this.connectedIds = connected;
    this.prefs.saveDevices(next);
    this.prefs.saveConnectedDeviceIds(connected);
    this.deviceStatus = '已删除 · ' + device.name;
    this.pushHomeState();
  }

  private onAutoCastNextChange(value: boolean): void {
    if (value && this.selectedDeviceId.length === 0) {
      this.autoCastNext = false;
      this.showToast('请先选择一个 DLNA 设备，再开启下一集投屏');
      return;
    }
    this.autoCastNext = value;
    this.prefs.saveAutoCastNext(value);
    if (value) {
      this.showToast('下一集投屏已开启：当前视频和之后检测到的新视频将投到所选设备');
      this.scheduleAutoCast();
    } else if (this.autoCastTimer >= 0) {
      clearTimeout(this.autoCastTimer);
      this.autoCastTimer = -1;
    }
  }

  private copyUrl(item: MediaItem): void {
    try {
      const data: pasteboard.PasteData = pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, item.url);
      pasteboard.getSystemPasteboard().setData(data);
      this.showToast('已复制地址');
    } catch (e) {
      this.showToast('复制失败');
    }
  }

  private confirmClear(): void {
    AlertDialog.show({
      title: '清空检测结果？',
      message: '将清除当前网页已经捕获的全部媒体地址，此操作无法撤销。',
      autoCancel: true,
      primaryButton: {
        value: '取消',
        action: () => {
        }
      },
      secondaryButton: {
        value: '清空',
        fontColor: COLOR_DANGER,
        action: () => {
          this.store.clearWithSuppress();
          this.items = [];
        }
      }
    });
  }

  private openSheet(tab: number): void {
    this.tabIndex = tab;
    this.sheetOpen = true;
  }

  private timeString(): string {
    const now = new Date();
    const h: number = now.getHours();
    const m: number = now.getMinutes();
    const s: number = now.getSeconds();
    return (h < 10 ? '0' + h : '' + h) + ':' + (m < 10 ? '0' + m : '' + m) + ':' + (s < 10 ? '0' + s : '' + s);
  }

  private showToast(message: string): void {
    try {
      this.getUIContext().getPromptAction().showToast({ message: message, duration: 2000 });
    } catch (e) {
      // 忽略
    }
  }

  private badgeColor(kind: string): string {
    if (kind === 'm3u8') return '#FF8A00';
    if (kind === 'mp4') return '#007AFF';
    if (kind === 'flv') return '#FF3B30';
    if (kind === 'm4s') return '#AF52DE';
    if (kind === 'stream') return '#5856D6';
    if (kind === 'youtube') return '#FF2D55';
    return '#8E8E93';
  }

  private deviceButtonText(): string {
    if (this.castingActive && this.castingDeviceName.length > 0) return '投屏中: ' + this.castingDeviceName;
    const selected: DlnaDevice | null = this.findDevice(this.selectedDeviceId);
    return selected === null ? '设备: 未选择' : '设备: ' + selected.name;
  }

  private deviceSubtitle(device: DlnaDevice): string {
    let text: string = device.host.length > 0 ? device.host : '';
    if (device.id === this.selectedDeviceId) text += ' · 已选择';
    if (this.connectedIds.includes(device.id)) text += ' · 已投屏过';
    if (device.manual) text += ' · 手动';
    return text;
  }

  // -------------------------------------------------------------------
  // 界面
  // -------------------------------------------------------------------

  build() {
    Stack({ alignContent: Alignment.TopStart }) {
      Column() {
        // 地址栏
        Row() {
          Text('‹')
            .fontSize(24).fontColor('#333333').width(28).textAlign(TextAlign.Center)
            .onClick(() => {
              this.goBack();
            })
          Text('›')
            .fontSize(24).fontColor('#333333').width(28).textAlign(TextAlign.Center)
            .onClick(() => {
              this.goForward();
            })
          TextInput({ text: this.urlInput, placeholder: '输入网址或搜索内容' })
            .layoutWeight(1).height(38).fontSize(14).fontColor(COLOR_TEXT)
            .backgroundColor('#F2F2F7').borderRadius(9).padding({ left: 10, right: 10 })
            .enterKeyType(EnterKeyType.Go)
            .onChange((value: string) => {
              this.urlInput = value;
            })
            .onSubmit(() => {
              this.navigateFromInput();
            })
          Text('前往')
            .fontSize(13).fontColor('#FFFFFF').padding({ left: 10, right: 10, top: 8, bottom: 8 })
            .backgroundColor(COLOR_PRIMARY).borderRadius(18).margin({ left: 4 })
            .onClick(() => {
              this.navigateFromInput();
            })
          Text('⟳')
            .fontSize(20).fontColor('#333333').width(28).textAlign(TextAlign.Center)
            .onClick(() => {
              this.reload();
            })
          Text('⌂')
            .fontSize(20).fontColor('#333333').width(28).textAlign(TextAlign.Center)
            .onClick(() => {
              this.goHome();
            })
        }
        .width('100%').height(52).backgroundColor('#FFFFFF').padding({ left: 4, right: 4 })
        .alignItems(VerticalAlign.Center)
        .visibility(this.isFullScreen ? Visibility.None : Visibility.Visible)

        Progress({ value: this.progress, total: 100, type: ProgressType.Linear })
          .width('100%').height(2).color(COLOR_PRIMARY)
          .visibility(this.isFullScreen ? Visibility.None : Visibility.Visible)

        // 内置浏览器
        Web({ src: $rawfile('home.html'), controller: this.webController })
          .width('100%').layoutWeight(1)
          .backgroundColor(this.isFullScreen ? '#000000' : '#FFFFFF')
          .javaScriptAccess(true)
          .domStorageAccess(true)
          .databaseAccess(true)
          .mediaPlayGestureAccess(false)
          .mixedMode(MixedMode.Compatibility)
          .javaScriptProxy({
            object: this.bridge,
            name: 'MediaTraceBridge',
            methodList: ['post'],
            controller: this.webController
          })
          .javaScriptOnDocumentStart(this.scripts)
          .onControllerAttached(() => {
            try {
              this.userAgent = this.webController.getUserAgent();
            } catch (e) {
              this.userAgent = '';
            }
          })
          .onFullScreenEnter((event) => {
            const handler = event.handler;
            this.enterFullScreen(() => {
              handler.exitFullScreen();
            });
          })
          .onFullScreenExit(() => {
            this.leaveFullScreen();
          })
          .onPageBegin((event) => {
            this.progress = 5;
            this.onMainFrameUrl(event.url);
            this.injectToPage();
          })
          .onPageEnd((event) => {
            this.progress = 100;
            this.onMainFrameUrl(event.url);
            this.injectToPage();
            if (this.isHomeUrl(event.url)) this.pushHomeState();
          })
          .onProgressChange((event) => {
            this.progress = event.newProgress;
          })
          .onInterceptRequest((event) => {
            try {
              const url: string = event.request.getRequestUrl();
              if (url.startsWith('http://') || url.startsWith('https://')) {
                const isMain: boolean = event.request.isMainFrame();
                if (isMain && event.request.getRequestMethod().toUpperCase() === 'GET') {
                  this.onMainFrameUrl(url);
                }
                const isMedia: boolean = MediaCore.classifyUrl(url, '') !== null;
                if (isMedia) {
                  this.store.addCandidate(url, '', 'network', null);
                }
                // 广告拦截：主文档与媒体地址永不拦截，其余请求按规则返回空响应
                if (this.adBlockEnabled && !isMain && !isMedia && this.adBlocker.shouldBlock(url, this.currentPageUrl)) {
                  this.adBlockedCount = this.adBlockedCount + 1;
                  const blocked = new WebResourceResponse();
                  blocked.setResponseData('');
                  blocked.setResponseEncoding('utf-8');
                  blocked.setResponseMimeType('text/plain');
                  blocked.setResponseCode(200);
                  blocked.setReasonMessage('OK');
                  blocked.setResponseHeader([
                    { headerKey: 'Cache-Control', headerValue: 'no-store' },
                    { headerKey: 'Access-Control-Allow-Origin', headerValue: '*' }
                  ]);
                  return blocked;
                }
              }
            } catch (e) {
              // 拦截失败不影响页面加载
            }
            return null;
          })

        // 投屏控制条
        if (this.castingActive) {
          Column() {
            Row() {
              Text(this.castInfo)
                .fontSize(12).fontColor(COLOR_PRIMARY).layoutWeight(1).maxLines(1)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
              Text('停止')
                .fontSize(12).fontColor(COLOR_DANGER).padding({ left: 12, right: 12, top: 6, bottom: 6 })
                .backgroundColor('#FFFFFF').borderRadius(12)
                .onClick(() => {
                  this.stopCasting();
                })
            }
            .width('100%').alignItems(VerticalAlign.Center)

            Slider({ value: this.castPercent, min: 0, max: 1000, step: 1, style: SliderStyle.OutSet })
              .width('100%').blockColor(COLOR_PRIMARY).trackColor('#C7E0FF').selectedColor(COLOR_PRIMARY)
              .onChange((value: number, mode: SliderChangeMode) => {
                this.onCastSliderChange(value, mode);
              })
          }
          .width('100%').backgroundColor('#EAF4FF').padding({ left: 12, right: 12, top: 6, bottom: 2 })
          .visibility(this.isFullScreen ? Visibility.None : Visibility.Visible)
        }

        // 底部栏
        Row() {
          Row() {
            Toggle({ type: ToggleType.Switch, isOn: this.detectEnabled })
              .selectedColor(COLOR_PRIMARY)
              .onChange((isOn: boolean) => {
                this.onDetectToggle(isOn);
              })
            Text('自动检测').fontSize(12).fontColor(COLOR_TEXT).margin({ left: 2 })
          }
          .alignItems(VerticalAlign.Center)

          Text('去广告')
            .fontSize(12)
            .fontColor(this.adBlockEnabled ? '#FFFFFF' : COLOR_TEXT)
            .height(36).textAlign(TextAlign.Center)
            .padding({ top: 9, left: 8, right: 8 })
            .backgroundColor(this.adBlockEnabled ? COLOR_PRIMARY : '#F2F2F7')
            .borderRadius(18).margin({ left: 6 })
            .onClick(() => {
              this.onAdBlockToggle();
            })

          Text('媒体 (' + this.items.length + ')')
            .fontSize(12).fontColor(COLOR_TEXT).layoutWeight(1).height(36).textAlign(TextAlign.Center)
            .padding({ top: 9 }).backgroundColor('#F2F2F7').borderRadius(18).margin({ left: 6 })
            .onClick(() => {
              this.openSheet(0);
            })

          Text(this.deviceButtonText())
            .fontSize(12).fontColor(COLOR_TEXT).layoutWeight(1).height(36).textAlign(TextAlign.Center)
            .padding({ top: 9 }).backgroundColor('#F2F2F7').borderRadius(18).margin({ left: 6 })
            .maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
            .onClick(() => {
              this.openSheet(1);
            })
        }
        .width('100%').height(52).backgroundColor('#FFFFFF').padding({ left: 8, right: 8 })
        .alignItems(VerticalAlign.Center)
        .visibility(this.isFullScreen ? Visibility.None : Visibility.Visible)
      }
      .width('100%').height('100%').backgroundColor(COLOR_BG)

      // 底部面板
      if (this.sheetOpen) {
        Stack({ alignContent: Alignment.Bottom }) {
          Column()
            .width('100%').height('100%').backgroundColor('#80000000')
            .onClick(() => {
              this.sheetOpen = false;
            })

          Column() {
            Row() {
              Text(this.tabIndex === 0 ? '当前网页媒体' : '投屏设备')
                .fontSize(17).fontWeight(FontWeight.Bold).fontColor(COLOR_TEXT).layoutWeight(1)
              Text('关闭')
                .fontSize(12).fontColor('#333333').padding({ left: 14, right: 14, top: 8, bottom: 8 })
                .backgroundColor('#F2F2F7').borderRadius(12)
                .onClick(() => {
                  this.sheetOpen = false;
                })
            }
            .width('100%').padding({ left: 16, right: 12, top: 14, bottom: 6 }).alignItems(VerticalAlign.Center)

            Row() {
              Text('媒体')
                .fontSize(14).fontColor(this.tabIndex === 0 ? COLOR_PRIMARY : COLOR_SECONDARY)
                .fontWeight(this.tabIndex === 0 ? FontWeight.Bold : FontWeight.Normal)
                .padding({ top: 4, bottom: 4 })
                .onClick(() => {
                  this.tabIndex = 0;
                })
              Text('投屏设备')
                .fontSize(14).fontColor(this.tabIndex === 1 ? COLOR_PRIMARY : COLOR_SECONDARY)
                .fontWeight(this.tabIndex === 1 ? FontWeight.Bold : FontWeight.Normal)
                .padding({ top: 4, bottom: 4 }).margin({ left: 20 })
                .onClick(() => {
                  this.tabIndex = 1;
                })
            }
            .width('100%').padding({ left: 16, bottom: 8 }).alignItems(VerticalAlign.Center)

            Divider().color('#EEEEEE')

            if (this.tabIndex === 0) {
              this.mediaPanel()
            } else {
              this.devicePanel()
            }
          }
          .width('100%').height('88%').backgroundColor('#FFFFFF')
          .borderRadius({ topLeft: 18, topRight: 18 })
        }
        .width('100%').height('100%')
      }
    }
    .width('100%').height('100%')
  }

  @Builder
  mediaPanel() {
    Column() {
      Row() {
        Text(this.detectEnabled ? ('发现 ' + this.items.length + ' 个媒体资源') : '检测功能已关闭')
          .fontSize(12).fontColor(COLOR_SECONDARY).layoutWeight(1)
        Text('清空')
          .fontSize(12).fontColor(COLOR_DANGER).padding({ left: 12, right: 12, top: 6, bottom: 6 })
          .backgroundColor('#F2F2F7').borderRadius(12)
          .onClick(() => {
            this.confirmClear();
          })
      }
      .width('100%').padding({ left: 16, right: 12, top: 10, bottom: 6 }).alignItems(VerticalAlign.Center)

      Row() {
        Text(this.adBlockEnabled
          ? ('广告拦截已开启 · 已拦截 ' + this.adBlockedCount + ' 条广告请求 · 规则 ' + this.adBlocker.ruleCount() + ' 条')
          : ('广告拦截已关闭 · 规则 ' + this.adBlocker.ruleCount() + ' 条'))
          .fontSize(11).fontColor(COLOR_SECONDARY).layoutWeight(1)
      }
      .width('100%').padding({ left: 16, right: 12, bottom: 4 })

      if (this.items.length === 0) {
        Column() {
          Text(this.detectEnabled ? '暂未发现媒体流' : '打开“自动检测”后，应用会监测 M3U8、MP4、FLV、M4S 和分片流')
            .fontSize(13).fontColor(COLOR_SECONDARY).textAlign(TextAlign.Center)
          if (this.detectEnabled) {
            Text('请先播放视频，然后重新打开面板')
              .fontSize(12).fontColor('#9A9AA0').margin({ top: 6 }).textAlign(TextAlign.Center)
          }
        }
        .width('100%').layoutWeight(1).justifyContent(FlexAlign.Center).padding(24)
      } else {
        List() {
          ForEach(this.items, (item: MediaItem) => {
            ListItem() {
              this.mediaCard(item)
            }
          }, (item: MediaItem) => item.id + '|' + item.status + '|' + item.duration + '|' + item.segmentCount
            + '|' + item.audioUrl + '|' + item.qualityLabel + '|' + item.resolutionWidth + '|' + item.bytesRead
            + '|' + item.streamType + '|' + item.error)
        }
        .width('100%').layoutWeight(1).padding({ bottom: 12 })
      }
    }
    .width('100%').layoutWeight(1)
  }

  @Builder
  mediaCard(item: MediaItem) {
    Column() {
      Row() {
        Text(item.kind.toUpperCase())
          .fontSize(10).fontColor('#FFFFFF').fontWeight(FontWeight.Bold)
          .padding({ left: 7, right: 7, top: 2, bottom: 2 })
          .backgroundColor(this.badgeColor(item.kind)).borderRadius(5)
        Text(item.durationLabel())
          .fontSize(11).fontColor(COLOR_SECONDARY).margin({ left: 8 }).layoutWeight(1)
      }
      .width('100%').alignItems(VerticalAlign.Center)

      Text(item.domain)
        .fontSize(14).fontWeight(FontWeight.Bold).fontColor(COLOR_TEXT).margin({ top: 6 })
        .maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis }).width('100%')
      Text(item.url)
        .fontSize(11).fontColor(COLOR_SECONDARY).margin({ top: 2 })
        .maxLines(2).textOverflow({ overflow: TextOverflow.Ellipsis }).width('100%')

      Row() {
        Text(item.statusText())
          .fontSize(11).fontColor(COLOR_SECONDARY).layoutWeight(1).maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        Text('投屏')
          .fontSize(12).fontColor('#FFFFFF').padding({ left: 16, right: 16, top: 7, bottom: 7 })
          .backgroundColor(COLOR_PRIMARY).borderRadius(18)
          .onClick(() => {
            this.castItem(item);
          })
        Text('复制地址')
          .fontSize(12).fontColor('#333333').padding({ left: 14, right: 14, top: 7, bottom: 7 })
          .backgroundColor('#F2F2F7').borderRadius(12).margin({ left: 8 })
          .onClick(() => {
            this.copyUrl(item);
          })
      }
      .width('100%').margin({ top: 8 }).alignItems(VerticalAlign.Center)

      Divider().color('#F0F0F0').margin({ top: 10 })
    }
    .width('100%').padding({ left: 16, right: 16, top: 10, bottom: 2 }).alignItems(HorizontalAlign.Start)
  }

  @Builder
  devicePanel() {
    Column() {
      Row() {
        Text(this.deviceStatus)
          .fontSize(12).fontColor(COLOR_SECONDARY).layoutWeight(1).maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        Text(this.searching ? '搜索中…' : '刷新搜索')
          .fontSize(13).fontColor('#FFFFFF').padding({ left: 12, right: 12, top: 8, bottom: 8 })
          .backgroundColor(this.searching ? '#99C7FF' : COLOR_PRIMARY).borderRadius(18)
          .onClick(() => {
            this.refreshDevices();
          })
      }
      .width('100%').padding({ left: 16, right: 12, top: 10, bottom: 4 }).alignItems(VerticalAlign.Center)

      Row() {
        Row() {
          Checkbox({ name: 'remember' })
            .select(this.rememberDevice).selectedColor(COLOR_PRIMARY)
            .onChange((value: boolean) => {
              this.rememberDevice = value;
              this.prefs.saveRememberDevice(value);
              if (!value) {
                this.selectedDeviceId = '';
                this.prefs.saveSelectedDeviceId('');
              }
            })
          Text('投屏成功后记住设备').fontSize(12).fontColor(COLOR_TEXT).margin({ left: 4 })
        }
        .alignItems(VerticalAlign.Center)

        Row() {
          Checkbox({ name: 'autoNext' })
            .select(this.autoCastNext).selectedColor(COLOR_PRIMARY)
            .onChange((value: boolean) => {
              this.onAutoCastNextChange(value);
            })
          Text('下一集投屏').fontSize(12).fontColor(COLOR_TEXT).margin({ left: 4 })
        }
        .alignItems(VerticalAlign.Center).margin({ left: 10 })
      }
      .width('100%').padding({ left: 12, right: 12, top: 2, bottom: 2 }).alignItems(VerticalAlign.Center)

      Row() {
        Text(this.manualVisible ? '手动添加设备 ▴' : '手动添加设备 ▾')
          .fontSize(12).fontColor(COLOR_PRIMARY).padding(8)
          .onClick(() => {
            this.manualVisible = !this.manualVisible;
          })
        Text(this.logVisible ? '搜索日志 ▴' : '搜索日志 ▾')
          .fontSize(12).fontColor(COLOR_PRIMARY).padding(8).margin({ left: 8 })
          .onClick(() => {
            this.logVisible = !this.logVisible;
          })
      }
      .width('100%').padding({ left: 10, right: 12 }).alignItems(VerticalAlign.Center)

      if (this.manualVisible) {
        Column() {
          TextInput({ placeholder: '设备名称（可选，如：客厅电视）', text: this.manualName })
            .height(40).fontSize(13).backgroundColor('#F2F2F7').borderRadius(9)
            .onChange((value: string) => {
              this.manualName = value;
            })
          TextInput({ placeholder: 'description.xml 或 AVTransport Control URL', text: this.manualUrl })
            .height(40).fontSize(13).backgroundColor('#F2F2F7').borderRadius(9).margin({ top: 6 })
            .onChange((value: string) => {
              this.manualUrl = value;
            })
          Text('添加')
            .width('100%').height(38).textAlign(TextAlign.Center).fontSize(13).fontColor('#FFFFFF')
            .padding({ top: 9 }).backgroundColor(COLOR_PRIMARY).borderRadius(19).margin({ top: 6 })
            .onClick(() => {
              this.addManualDevice();
            })
        }
        .width('100%').padding({ left: 12, right: 12, bottom: 4 })
      }

      if (this.logVisible) {
        Text(this.logText)
          .fontSize(10).fontColor('#444444').backgroundColor('#F2F2F7').borderRadius(8)
          .padding(8).width('92%').constraintSize({ maxHeight: 110 }).maxLines(8)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .margin({ left: 12, right: 12, bottom: 4 })
      }

      if (this.devices.length === 0) {
        Column() {
          Text('没有设备，请点击“刷新搜索”').fontSize(13).fontColor(COLOR_SECONDARY)
          Text('搜索不到时可手动添加设备地址').fontSize(12).fontColor('#9A9AA0').margin({ top: 6 })
        }
        .width('100%').layoutWeight(1).justifyContent(FlexAlign.Center).padding(24)
      } else {
        List() {
          ForEach(this.devices, (device: DlnaDevice) => {
            ListItem() {
              this.deviceRow(device)
            }
          }, (device: DlnaDevice) => device.id + '|' + this.selectedDeviceId + '|' + this.connectedIds.includes(device.id)
            + '|' + device.name)
        }
        .width('100%').layoutWeight(1).padding({ bottom: 12 })
      }
    }
    .width('100%').layoutWeight(1)
  }

  @Builder
  deviceRow(device: DlnaDevice) {
    Row() {
      Column() {
        Text(device.name)
          .fontSize(14).fontWeight(FontWeight.Bold)
          .fontColor(device.id === this.selectedDeviceId ? COLOR_PRIMARY : COLOR_TEXT)
          .maxLines(1).textOverflow({ overflow: TextOverflow.Ellipsis })
        Text(this.deviceSubtitle(device))
          .fontSize(11).fontColor(COLOR_SECONDARY).margin({ top: 2 }).maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .alignItems(HorizontalAlign.Start).layoutWeight(1)

      Text('删除')
        .fontSize(12).fontColor(COLOR_DANGER).padding({ left: 12, right: 12, top: 6, bottom: 6 })
        .backgroundColor('#F2F2F7').borderRadius(12)
        .onClick(() => {
          this.removeDevice(device);
        })
    }
    .width('100%').padding({ left: 16, right: 14, top: 10, bottom: 10 }).alignItems(VerticalAlign.Center)
    .backgroundColor(device.id === this.selectedDeviceId ? '#EAF4FF' : '#FFFFFF')
    .onClick(() => {
      this.selectDevice(device);
    })
  }
}
