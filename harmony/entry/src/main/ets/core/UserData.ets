import { url } from '@kit.ArkTS';

/** 首页“常用网站”中的一条记录（名称 + 地址）。 */
export class FavoriteSite {
  name: string = '';
  url: string = '';

  constructor(name: string = '', siteUrl: string = '') {
    this.name = name;
    this.url = siteUrl;
  }
}

/** 一条投屏记录：保存成功投屏过的媒体地址、视频名称、请求头与设备，供首页“一键投屏”复用。 */
export class CastRecord {
  id: string = '';
  title: string = '';
  titleEdited: boolean = false;
  url: string = '';
  audioUrl: string = '';
  kind: string = '';
  domain: string = '';
  pageUrl: string = '';
  duration: number | null = null;
  headers: Map<string, string> = new Map<string, string>();
  deviceName: string = '';
  castAt: number = 0;
}

/** 一条观看记录：在应用内观看过的视频（页面地址 + 视频名称），名称可手动修改。 */
export class WatchRecord {
  id: string = '';
  title: string = '';
  titleEdited: boolean = false;
  pageUrl: string = '';
  url: string = '';
  kind: string = '';
  domain: string = '';
  duration: number | null = null;
  watchedAt: number = 0;
}

/**
 * 常用网站、观看记录与投屏记录的默认值、规范化、去重与数量限制。
 * 与安卓端 UserData.java 的行为保持一致；持久化由 Prefs 负责。
 */
export class UserData {
  static readonly MAX_SITES: number = 30;
  static readonly MAX_HISTORY: number = 30;
  static readonly MAX_WATCH: number = 30;
  static readonly MAX_TITLE: number = 80;

  /** 旧版本默认的 6 个站点地址；升级时若本机仍保存着这份默认列表，则替换为新的默认站点。 */
  static readonly LEGACY_DEFAULT_SITE_URLS: string[] = [
    'https://www.bilibili.com/',
    'https://v.qq.com/',
    'https://www.mgtv.com/',
    'https://www.youku.com/',
    'https://www.douyin.com/',
    'https://m.youtube.com/'
  ];

  static defaultSites(): FavoriteSite[] {
    const sites: FavoriteSite[] = [];
    sites.push(new FavoriteSite('VidHub', 'https://vidhub1.cc/'));
    return sites;
  }

  /** 判断一组站点是否正好是旧版本的 6 个默认站点（用于一次性迁移到新的默认站点）。 */
  static isLegacyDefaultSites(sites: FavoriteSite[]): boolean {
    if (sites.length !== UserData.LEGACY_DEFAULT_SITE_URLS.length) return false;
    const legacy = new Set<string>();
    for (const url of UserData.LEGACY_DEFAULT_SITE_URLS) legacy.add(url);
    const current = new Set<string>();
    for (const site of sites) {
      const siteUrl: string | null = UserData.normalizeSiteUrl(site.url);
      if (siteUrl === null || !legacy.has(siteUrl)) return false;
      current.add(siteUrl);
    }
    return current.size === legacy.size;
  }

  /** 规范化用户输入的网站地址：补全 https://，只接受 http/https；无效返回 null。 */
  static normalizeSiteUrl(raw: string): string | null {
    let value: string = raw.trim();
    if (value.length === 0 || value.length > 2048) return null;
    if (value.startsWith('//')) value = 'https:' + value;
    const lower: string = value.toLowerCase();
    if (!lower.startsWith('http://') && !lower.startsWith('https://')) {
      if (value.indexOf('://') >= 0) return null;
      if (value.indexOf(' ') >= 0 || value.indexOf('\t') >= 0 || value.indexOf('\n') >= 0
        || value.indexOf('\r') >= 0) {
        return null;
      }
      if (value.indexOf('.') < 0 && !lower.startsWith('localhost')) return null;
      value = 'https://' + value;
    }
    try {
      const parsed: url.URL = new url.URL(value);
      const protocol: string = parsed.protocol.toLowerCase();
      if (protocol !== 'http:' && protocol !== 'https:') return null;
      if (parsed.hostname.length === 0) return null;
      return value;
    } catch (e) {
      return null;
    }
  }

  /** 取地址的主机名（小写、去掉开头的 www.）；解析失败返回空字符串。 */
  static hostOf(rawUrl: string): string {
    if (rawUrl.length === 0) return '';
    try {
      let host: string = new url.URL(rawUrl).hostname.toLowerCase();
      if (host.startsWith('www.')) host = host.substring(4);
      return host;
    } catch (e) {
      return '';
    }
  }

  /** 过滤无效地址、按地址去重、补全空名称，最多保留 MAX_SITES 条。 */
  static normalizeSites(input: FavoriteSite[]): FavoriteSite[] {
    const result: FavoriteSite[] = [];
    const seen = new Set<string>();
    for (const site of input) {
      const siteUrl: string | null = UserData.normalizeSiteUrl(site.url);
      if (siteUrl === null) continue;
      if (seen.has(siteUrl)) continue;
      seen.add(siteUrl);
      let name: string = site.name.trim();
      if (name.length > 40) name = name.substring(0, 40);
      if (name.length === 0) name = UserData.hostOf(siteUrl);
      result.push(new FavoriteSite(name, siteUrl));
      if (result.length >= UserData.MAX_SITES) break;
    }
    return result;
  }

  /** 规范化视频名称：合并空白、去首尾空格、最多 MAX_TITLE 个字符；为空时使用 fallback。 */
  static normalizeTitle(raw: string, fallback: string): string {
    let value: string = raw.replace(/\s+/g, ' ').trim();
    if (value.length > UserData.MAX_TITLE) value = value.substring(0, UserData.MAX_TITLE).trim();
    if (value.length > 0) return value;
    let alt: string = fallback.replace(/\s+/g, ' ').trim();
    if (alt.length > UserData.MAX_TITLE) alt = alt.substring(0, UserData.MAX_TITLE).trim();
    return alt.length > 0 ? alt : '未命名视频';
  }

  /** 由媒体地址或页面地址生成稳定的记录 ID（同一地址重复投屏 / 观看会更新原记录）。 */
  static recordId(rawUrl: string): string {
    let hash: number = 0;
    for (let i = 0; i < rawUrl.length; i++) {
      hash = (hash * 31 + rawUrl.charCodeAt(i)) | 0;
    }
    return (hash >>> 0).toString(16) + '-' + rawUrl.length.toString(16);
  }

  // -------------------------------------------------------------------
  // 投屏记录
  // -------------------------------------------------------------------

  private static copyOf(source: CastRecord): CastRecord {
    const copy = new CastRecord();
    copy.id = source.id;
    copy.title = source.title;
    copy.titleEdited = source.titleEdited;
    copy.url = source.url.trim();
    copy.audioUrl = source.audioUrl;
    copy.kind = source.kind;
    copy.domain = source.domain;
    copy.pageUrl = source.pageUrl;
    copy.duration = source.duration;
    copy.deviceName = source.deviceName;
    copy.castAt = source.castAt;
    source.headers.forEach((value: string, key: string) => {
      if (key.length > 0 && value.length > 0) copy.headers.set(key, value);
    });
    return copy;
  }

  /** 清洗投屏记录：丢弃无效记录、按地址去重（保留靠前的）、补全 ID / 域名 / 视频名称，最多 MAX_HISTORY 条。 */
  static normalizeHistory(input: CastRecord[]): CastRecord[] {
    const result: CastRecord[] = [];
    const seen = new Set<string>();
    for (const record of input) {
      if (record.url.trim().length === 0) continue;
      const clean: CastRecord = UserData.copyOf(record);
      clean.id = UserData.recordId(clean.url);
      if (seen.has(clean.id)) continue;
      seen.add(clean.id);
      if (clean.domain.length === 0) clean.domain = UserData.hostOf(clean.url);
      clean.title = UserData.normalizeTitle(clean.title, clean.domain);
      result.push(clean);
      if (result.length >= UserData.MAX_HISTORY) break;
    }
    return result;
  }

  /** 新增一次投屏记录：放在最前面，同一媒体地址的旧记录被替换（手动修改过的视频名称保留），最多 MAX_HISTORY 条。 */
  static recordCast(existing: CastRecord[], record: CastRecord): CastRecord[] {
    const result: CastRecord[] = [];
    if (record.url.trim().length === 0) {
      for (const item of existing) result.push(item);
      return result;
    }
    const clean: CastRecord = UserData.copyOf(record);
    clean.id = UserData.recordId(clean.url);
    if (clean.domain.length === 0) clean.domain = UserData.hostOf(clean.url);
    const previous: CastRecord | null = UserData.findRecord(existing, clean.id);
    if (previous !== null && previous.titleEdited) {
      clean.title = previous.title;
      clean.titleEdited = true;
    } else {
      clean.title = UserData.normalizeTitle(clean.title, clean.domain);
      clean.titleEdited = false;
    }
    result.push(clean);
    for (const item of existing) {
      if (item.url.trim().length === 0) continue;
      if (item.url.trim() === clean.url) continue;
      result.push(item);
      if (result.length >= UserData.MAX_HISTORY) break;
    }
    return result;
  }

  /** 手动修改投屏记录的视频名称（titleEdited 置为 true，之后同一地址再次投屏不会覆盖）。 */
  static renameCast(history: CastRecord[], id: string, title: string): CastRecord[] {
    const result: CastRecord[] = [];
    for (const item of history) {
      if (id.length > 0 && item.id === id) {
        const copy: CastRecord = UserData.copyOf(item);
        copy.title = UserData.normalizeTitle(title, item.title);
        copy.titleEdited = true;
        result.push(copy);
      } else {
        result.push(item);
      }
    }
    return result;
  }

  static findRecord(history: CastRecord[], id: string): CastRecord | null {
    if (id.length === 0) return null;
    for (const record of history) {
      if (record.id === id) return record;
    }
    return null;
  }

  static removeRecord(history: CastRecord[], id: string): CastRecord[] {
    const result: CastRecord[] = [];
    for (const record of history) {
      if (id.length > 0 && record.id === id) continue;
      result.push(record);
    }
    return result;
  }

  // -------------------------------------------------------------------
  // 观看记录
  // -------------------------------------------------------------------

  private static copyWatchOf(source: WatchRecord): WatchRecord {
    const copy = new WatchRecord();
    copy.id = source.id;
    copy.title = source.title;
    copy.titleEdited = source.titleEdited;
    copy.pageUrl = source.pageUrl.trim();
    copy.url = source.url.trim();
    copy.kind = source.kind;
    copy.domain = source.domain;
    copy.duration = source.duration;
    copy.watchedAt = source.watchedAt;
    return copy;
  }

  private static watchKey(record: WatchRecord): string {
    const page: string = record.pageUrl.trim();
    return page.length > 0 ? page : record.url.trim();
  }

  /** 清洗观看记录：丢弃无效记录、按页面地址去重（保留靠前的）、补全 ID / 域名 / 视频名称，最多 MAX_WATCH 条。 */
  static normalizeWatchHistory(input: WatchRecord[]): WatchRecord[] {
    const result: WatchRecord[] = [];
    const seen = new Set<string>();
    for (const record of input) {
      const key: string = UserData.watchKey(record);
      if (key.length === 0) continue;
      const clean: WatchRecord = UserData.copyWatchOf(record);
      clean.id = UserData.recordId(key);
      if (seen.has(clean.id)) continue;
      seen.add(clean.id);
      if (clean.domain.length === 0) clean.domain = UserData.hostOf(key);
      clean.title = UserData.normalizeTitle(clean.title, clean.domain);
      result.push(clean);
      if (result.length >= UserData.MAX_WATCH) break;
    }
    return result;
  }

  /** 新增一次观看记录：放在最前面，同一页面的旧记录被替换（手动修改过的视频名称保留），最多 MAX_WATCH 条。 */
  static recordWatch(existing: WatchRecord[], record: WatchRecord): WatchRecord[] {
    const result: WatchRecord[] = [];
    const key: string = UserData.watchKey(record);
    if (key.length === 0) {
      for (const item of existing) result.push(item);
      return result;
    }
    const clean: WatchRecord = UserData.copyWatchOf(record);
    clean.id = UserData.recordId(key);
    if (clean.domain.length === 0) clean.domain = UserData.hostOf(key);
    const previous: WatchRecord | null = UserData.findWatch(existing, clean.id);
    if (previous !== null && previous.titleEdited) {
      clean.title = previous.title;
      clean.titleEdited = true;
    } else {
      clean.title = UserData.normalizeTitle(clean.title, clean.domain);
      clean.titleEdited = false;
    }
    result.push(clean);
    for (const item of existing) {
      const itemKey: string = UserData.watchKey(item);
      if (itemKey.length === 0) continue;
      if (UserData.recordId(itemKey) === clean.id) continue;
      result.push(item);
      if (result.length >= UserData.MAX_WATCH) break;
    }
    return result;
  }

  /** 手动修改观看记录的视频名称（titleEdited 置为 true，之后同一页面再次观看不会覆盖）。 */
  static renameWatch(history: WatchRecord[], id: string, title: string): WatchRecord[] {
    const result: WatchRecord[] = [];
    for (const item of history) {
      if (id.length > 0 && item.id === id) {
        const copy: WatchRecord = UserData.copyWatchOf(item);
        copy.title = UserData.normalizeTitle(title, item.title);
        copy.titleEdited = true;
        result.push(copy);
      } else {
        result.push(item);
      }
    }
    return result;
  }

  static findWatch(history: WatchRecord[], id: string): WatchRecord | null {
    if (id.length === 0) return null;
    for (const record of history) {
      if (record.id === id) return record;
    }
    return null;
  }

  static removeWatch(history: WatchRecord[], id: string): WatchRecord[] {
    const result: WatchRecord[] = [];
    for (const record of history) {
      if (id.length > 0 && record.id === id) continue;
      result.push(record);
    }
    return result;
  }
}
