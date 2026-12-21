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

/** 一条投屏记录：保存成功投屏过的媒体地址、请求头与设备，供首页“一键投屏”复用。 */
export class CastRecord {
  id: string = '';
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

/**
 * 常用网站与投屏记录的默认值、规范化、去重与数量限制。
 * 与安卓端 UserData.java 的行为保持一致；持久化由 Prefs 负责。
 */
export class UserData {
  static readonly MAX_SITES: number = 30;
  static readonly MAX_HISTORY: number = 30;

  static defaultSites(): FavoriteSite[] {
    const sites: FavoriteSite[] = [];
    sites.push(new FavoriteSite('哔哩哔哩', 'https://www.bilibili.com/'));
    sites.push(new FavoriteSite('腾讯视频', 'https://v.qq.com/'));
    sites.push(new FavoriteSite('芒果 TV', 'https://www.mgtv.com/'));
    sites.push(new FavoriteSite('优酷', 'https://www.youku.com/'));
    sites.push(new FavoriteSite('抖音', 'https://www.douyin.com/'));
    sites.push(new FavoriteSite('YouTube', 'https://m.youtube.com/'));
    return sites;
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

  /** 由媒体地址生成稳定的记录 ID（同一地址重复投屏会更新原记录）。 */
  static recordId(rawUrl: string): string {
    let hash: number = 0;
    for (let i = 0; i < rawUrl.length; i++) {
      hash = (hash * 31 + rawUrl.charCodeAt(i)) | 0;
    }
    return (hash >>> 0).toString(16) + '-' + rawUrl.length.toString(16);
  }

  private static copyOf(source: CastRecord): CastRecord {
    const copy = new CastRecord();
    copy.id = source.id;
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

  /** 清洗历史列表：丢弃无效记录、按地址去重（保留靠前的）、补全 ID 与域名，最多 MAX_HISTORY 条。 */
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
      result.push(clean);
      if (result.length >= UserData.MAX_HISTORY) break;
    }
    return result;
  }

  /** 新增一次投屏记录：放在最前面，同一媒体地址的旧记录被替换，最多 MAX_HISTORY 条。 */
  static recordCast(existing: CastRecord[], record: CastRecord): CastRecord[] {
    const result: CastRecord[] = [];
    if (record.url.trim().length === 0) {
      for (const item of existing) result.push(item);
      return result;
    }
    const clean: CastRecord = UserData.copyOf(record);
    clean.id = UserData.recordId(clean.url);
    if (clean.domain.length === 0) clean.domain = UserData.hostOf(clean.url);
    result.push(clean);
    for (const item of existing) {
      if (item.url.trim().length === 0) continue;
      if (item.url.trim() === clean.url) continue;
      result.push(item);
      if (result.length >= UserData.MAX_HISTORY) break;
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
}
