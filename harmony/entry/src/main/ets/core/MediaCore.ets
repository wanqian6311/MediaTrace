import { url } from '@kit.ArkTS';

/**
 * 从 MediaTrace 的 src/core/media.js 移植到 ArkTS 的媒体识别与解析逻辑。
 * 不依赖 UI 与网络，供 Index.ets / DlnaClient.ets 使用。
 */

export class ParsedUrl {
  href: string = '';
  protocol: string = '';
  hostname: string = '';
  host: string = '';
  pathname: string = '';
  origin: string = '';
  searchParams: url.URLSearchParams | null = null;
}

export class M3u8Playlist {
  duration: number = 0;
  variants: string[] = [];
  segments: string[] = [];
  hasEndList: boolean = false;
  isMediaPlaylist: boolean = false;
}

export class MediaCore {
  static readonly HEAD_BYTES: number = 1024 * 1024;
  static readonly FLV_HEAD_BYTES: number = 64 * 1024;
  static readonly MAX_PLAYLIST_DEPTH: number = 3;

  private static readonly YOUTUBE_MUXED_ITAGS: number[] = [5, 6, 17, 18, 22, 34, 35, 36, 37, 38, 43, 44, 45, 46, 59, 78];

  // -------------------------------------------------------------------
  // URL 辅助
  // -------------------------------------------------------------------

  static parse(raw: string, base?: string): ParsedUrl | null {
    try {
      let parsed: url.URL;
      if (base !== undefined && base.length > 0) {
        parsed = new url.URL(raw, base);
      } else {
        parsed = new url.URL(raw);
      }
      const result = new ParsedUrl();
      result.href = parsed.href;
      result.protocol = parsed.protocol;
      result.hostname = parsed.hostname;
      result.host = parsed.host;
      result.pathname = parsed.pathname;
      result.origin = parsed.origin;
      result.searchParams = parsed.searchParams;
      return result;
    } catch (e) {
      return null;
    }
  }

  static resolveUrl(base: string, ref: string): string {
    const parsed = MediaCore.parse(ref, base);
    return parsed === null ? ref : parsed.href;
  }

  static host(raw: string): string {
    const parsed = MediaCore.parse(raw);
    return parsed === null ? '' : parsed.hostname;
  }

  static path(raw: string): string {
    const parsed = MediaCore.parse(raw);
    return parsed === null ? '' : parsed.pathname;
  }

  static origin(raw: string): string {
    const parsed = MediaCore.parse(raw);
    return parsed === null ? '' : parsed.origin;
  }

  static queryParam(raw: string, name: string): string | null {
    const parsed = MediaCore.parse(raw);
    if (parsed === null || parsed.searchParams === null) return null;
    return parsed.searchParams.get(name);
  }

  static urlDecode(value: string): string {
    try {
      return decodeURIComponent(value);
    } catch (e) {
      return value;
    }
  }

  private static regexTest(pattern: string, flags: string, value: string): boolean {
    return new RegExp(pattern, flags).test(value);
  }

  // -------------------------------------------------------------------
  // 分类与轨道推断
  // -------------------------------------------------------------------

  static classifyUrl(rawUrl: string, contentType: string): string | null {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) return null;
    const pathname: string = parsed.pathname.toLowerCase();
    const hostname: string = parsed.hostname;
    let declaredMime: string = (MediaCore.queryParam(rawUrl, 'mime_type') ?? '').toLowerCase();
    if (declaredMime.length === 0) declaredMime = (MediaCore.queryParam(rawUrl, 'mime') ?? '').toLowerCase();
    const type: string = contentType.toLowerCase();

    if (MediaCore.regexTest('(?:^|\\.)googlevideo\\.com$', 'i', hostname) && pathname.endsWith('/videoplayback')) return 'youtube';
    if (/\.m4s$/.test(pathname)) return 'm4s';
    if (/\.m3u8(?:$|\?)/i.test(rawUrl) || type.includes('mpegurl')) return 'm3u8';
    if (/\.mp4$/.test(pathname) || type.includes('video/mp4')
      || declaredMime === 'video_mp4' || declaredMime.startsWith('video/mp4')) return 'mp4';
    if (/\/aweme\/v1\/play\/?$/i.test(pathname)
      && /(?:^|\.)(?:douyin|iesdouyin|amemv|snssdk)\.com$/i.test(hostname)) return 'mp4';
    if (/\.flv$/.test(pathname) || type.includes('video/x-flv')) return 'flv';
    if (/\.(?:ts|cmfv|cmfa)$/.test(pathname) || type.includes('video/mp2t') || type.includes('iso.segment')) return 'stream';
    return null;
  }

  static inferYouTubeTrack(rawUrl: string): string {
    const mime: string = (MediaCore.queryParam(rawUrl, 'mime') ?? '').toLowerCase();
    const itagText: string | null = MediaCore.queryParam(rawUrl, 'itag');
    let itag: number = -1;
    if (itagText !== null) {
      const parsed: number = Number.parseInt(itagText, 10);
      if (!Number.isNaN(parsed)) itag = parsed;
    }
    if (mime.startsWith('audio/')) return 'audio';
    if (MediaCore.YOUTUBE_MUXED_ITAGS.includes(itag)) return 'muxed';
    if (mime.startsWith('video/')) return 'video';
    return 'unknown';
  }

  static normalizeYouTubePlaybackUrl(rawUrl: string): string {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) return rawUrl;
    if (!MediaCore.regexTest('(?:^|\\.)googlevideo\\.com$', 'i', parsed.hostname)) return rawUrl;
    if (!parsed.pathname.endsWith('/videoplayback')) return rawUrl;
    const qIndex: number = rawUrl.indexOf('?');
    if (qIndex < 0) return rawUrl;
    let base: string = rawUrl.substring(0, qIndex);
    const hashIndex: number = base.indexOf('#');
    if (hashIndex >= 0) base = base.substring(0, hashIndex);
    let query: string = rawUrl.substring(qIndex + 1);
    const hashIndex2: number = query.indexOf('#');
    if (hashIndex2 >= 0) query = query.substring(0, hashIndex2);
    const kept: string[] = [];
    for (const pair of query.split('&')) {
      if (pair.length === 0) continue;
      const eq: number = pair.indexOf('=');
      const key: string = eq >= 0 ? pair.substring(0, eq) : pair;
      if (key === 'range' || key === 'rn' || key === 'rbuf' || key === 'alr') continue;
      kept.push(pair);
    }
    return kept.length === 0 ? base : base + '?' + kept.join('&');
  }

  static youtubePlaybackKey(rawUrl: string): string | null {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) return null;
    if (!MediaCore.regexTest('(?:^|\\.)googlevideo\\.com$', 'i', parsed.hostname)) return null;
    if (!parsed.pathname.endsWith('/videoplayback')) return null;
    let mediaId: string | null = MediaCore.queryParam(rawUrl, 'id');
    if (mediaId === null || mediaId.length === 0) mediaId = MediaCore.queryParam(rawUrl, 'source');
    if (mediaId === null || mediaId.length === 0) mediaId = parsed.pathname;
    let itag: string | null = MediaCore.queryParam(rawUrl, 'itag');
    if (itag === null || itag.length === 0) itag = MediaCore.queryParam(rawUrl, 'mime');
    if (itag === null || itag.length === 0) itag = 'unknown';
    return 'youtube:' + mediaId + ':' + itag;
  }

  static inferDouyinMp4Track(rawUrl: string, contentType: string): string {
    const pathname: string = MediaCore.urlDecode(MediaCore.path(rawUrl)).toLowerCase();
    if (/\/media-audio(?:[\/_-]|$)/.test(pathname)) return 'audio';
    if (/\/media-video(?:[\/_-]|$)/.test(pathname)) return 'video';
    if (contentType.toLowerCase().startsWith('audio/')) return 'audio';
    return 'unknown';
  }

  static inferM4sTrack(rawUrl: string, contentType: string): string {
    const name: string = MediaCore.path(rawUrl).toLowerCase();
    if (/302\d{2}\.m4s$/.test(name)) return 'audio';
    const type: string = contentType.toLowerCase();
    if (type.startsWith('audio/')) return 'audio';
    if (type.startsWith('video/')) return 'video';
    if (/(?:^|[\/_-])audio(?:[\/_-]|\.|$)/.test(name)) return 'audio';
    if (/(?:^|[\/_-])video(?:[\/_-]|\.|$)|300\d{2}\.m4s$/.test(name)) return 'video';
    return 'unknown';
  }

  // -------------------------------------------------------------------
  // 分组键
  // -------------------------------------------------------------------

  static streamGroupKey(rawUrl: string): string {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) throw new Error('bad url: ' + rawUrl);
    const pathname: string = parsed.pathname;
    const slash: number = pathname.lastIndexOf('/');
    return 'stream:' + MediaCore.origin(rawUrl) + pathname.substring(0, slash + 1);
  }

  static mediaRootKey(rawUrl: string): string {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) throw new Error('bad url: ' + rawUrl);
    let firstSegment: string = '';
    for (const segment of parsed.pathname.split('/')) {
      if (segment.length > 0) {
        firstSegment = segment;
        break;
      }
    }
    return 'media-root:' + MediaCore.origin(rawUrl) + '/' + firstSegment;
  }

  static playlistKey(rawUrl: string): string {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) throw new Error('bad url: ' + rawUrl);
    return MediaCore.origin(rawUrl) + parsed.pathname;
  }

  static youkuVideoId(rawUrl: string): string | null {
    const vid: string | null = MediaCore.queryParam(rawUrl, 'vid');
    if (vid === null) return null;
    const trimmed: string = vid.trim();
    if (trimmed.length === 0) return null;
    return trimmed.replace(/=+$/, '');
  }

  static youkuPlaylistGroupKey(rawUrl: string): string | null {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) return null;
    const pathname: string = parsed.pathname;
    if (!/\.m3u8$/i.test(pathname) && !/\/playlist\/m3u8$/i.test(pathname)) return null;
    const vid: string | null = MediaCore.youkuVideoId(rawUrl);
    if (vid === null || vid.length === 0) return null;
    return 'youku:' + vid;
  }

  static segmentEndSeconds(rawUrl: string): number | null {
    const end: string | null = MediaCore.queryParam(rawUrl, 'end');
    if (end === null) return null;
    const value: number = Number.parseFloat(end);
    if (Number.isNaN(value) || !Number.isFinite(value)) return null;
    return value >= 1000 ? value / 1000 : value;
  }

  static isTencentMediaHost(hostname: string): boolean {
    return /(?:^|\.)(?:gtimg|qq)\.com$/i.test(hostname);
  }

  private static isIndexedTs(parsed: ParsedUrl): boolean {
    if (!/\.ts$/i.test(parsed.pathname)) return false;
    if (parsed.searchParams === null) return false;
    return parsed.searchParams.has('index') && parsed.searchParams.has('start');
  }

  static inferTencentM3u8(rawUrl: string, fromTencentPage: boolean): string | null {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) return null;
    const knownCdn: boolean = MediaCore.isTencentMediaHost(parsed.hostname) && /\/svp_[^/]+\//i.test(parsed.pathname);
    if (!knownCdn && !(fromTencentPage && MediaCore.isIndexedTs(parsed))) return null;
    if (!/(\.f\d+)\.\d+\.ts$/i.test(parsed.pathname)) return null;
    let playlistPath: string = parsed.pathname.replace(/(\.f\d+)\.\d+\.ts$/i, '$1.ts.m3u8');
    playlistPath = playlistPath.replace(/\/\d+_([^/]+)$/, '/$1');
    const ver: string | null = MediaCore.queryParam(rawUrl, 'ver');
    return MediaCore.origin(rawUrl) + playlistPath + (ver !== null && ver.length > 0 ? '?ver=' + ver : '');
  }

  static isTencentSvpSegment(rawUrl: string): boolean {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) return false;
    return MediaCore.isTencentMediaHost(parsed.hostname) && /\/svp_[^/]+\//i.test(parsed.pathname)
      && /\.ts$/i.test(parsed.pathname);
  }

  static isTencentIndexedSegment(rawUrl: string): boolean {
    const parsed = MediaCore.parse(rawUrl);
    return parsed !== null && MediaCore.isIndexedTs(parsed);
  }

  static tencentVideoGroupKey(rawUrl: string, fromTencentPage: boolean): string | null {
    const parsed = MediaCore.parse(rawUrl);
    if (parsed === null) return null;
    if (!fromTencentPage && !MediaCore.isTencentMediaHost(parsed.hostname)) return null;
    const parts: string[] = [];
    for (const segment of parsed.pathname.split('/')) {
      if (segment.length > 0) parts.push(segment);
    }
    let signedIndex: number = -1;
    for (let i = 0; i < parts.length; i++) {
      if (parts[i].startsWith('B_')) {
        signedIndex = i;
        break;
      }
    }
    if (signedIndex < 0) return null;
    const joined: string[] = [];
    for (let i = 0; i <= signedIndex; i++) joined.push(parts[i]);
    return 'tencent:' + MediaCore.origin(rawUrl) + '/' + joined.join('/');
  }

  static isTencentVideoPage(rawUrl: string): boolean {
    return /(?:^|\.)v\.qq\.com$/i.test(MediaCore.host(rawUrl));
  }

  static isBilibiliPage(rawUrl: string): boolean {
    return /(?:^|\.)bilibili\.com$/i.test(MediaCore.host(rawUrl));
  }

  static isBilibiliMediaHost(rawUrl: string): boolean {
    return /(?:^|\.)bilivideo\.(?:com|cn)$/i.test(MediaCore.host(rawUrl));
  }

  // -------------------------------------------------------------------
  // M3U8
  // -------------------------------------------------------------------

  static parseM3u8(text: string, baseUrl: string): M3u8Playlist {
    const result = new M3u8Playlist();
    const lines: string[] = [];
    for (const rawLine of text.split(/\r?\n/)) {
      const line: string = rawLine.trim();
      if (line.length > 0) lines.push(line);
    }
    let duration: number = 0;
    const variants: string[] = [];
    const segments: string[] = [];
    let hasEndList: boolean = false;
    let isMediaPlaylist: boolean = false;
    for (const line of lines) {
      if (line === '#EXT-X-ENDLIST') hasEndList = true;
      if (line.startsWith('#EXTINF:') || line.startsWith('#EXT-X-TARGETDURATION:')
        || line.startsWith('#EXT-X-MEDIA-SEQUENCE:') || line.startsWith('#EXT-X-MAP:')) {
        isMediaPlaylist = true;
      }
    }
    for (let i = 0; i < lines.length; i++) {
      const line: string = lines[i];
      if (line.startsWith('#EXTINF:')) {
        let value: string = line.substring(8);
        const comma: number = value.indexOf(',');
        if (comma >= 0) value = value.substring(0, comma);
        const parsed: number = Number.parseFloat(value.trim());
        if (!Number.isNaN(parsed)) duration += parsed;
      }
      const mediaMatch = /^#EXT-X-MEDIA:.*\bURI="([^"]+)"/i.exec(line);
      if (mediaMatch !== null) {
        const resolved: string = MediaCore.resolveUrl(baseUrl, mediaMatch[1]);
        if (!variants.includes(resolved)) variants.push(resolved);
      }
      if (line.startsWith('#EXT-X-STREAM-INF:')) {
        for (let j = i + 1; j < lines.length; j++) {
          const next: string = lines[j];
          if (!next.startsWith('#')) {
            const resolved: string = MediaCore.resolveUrl(baseUrl, next);
            if (!variants.includes(resolved)) variants.push(resolved);
            break;
          }
        }
      }
      const attrMatch = /^#EXT-X-(?:MAP|PART):.*\bURI="([^"]+)"/i.exec(line);
      if (attrMatch !== null) {
        const resolved: string = MediaCore.resolveUrl(baseUrl, attrMatch[1]);
        if (!segments.includes(resolved)) segments.push(resolved);
      }
      if (!line.startsWith('#')) {
        const childUrl: string = MediaCore.resolveUrl(baseUrl, line);
        if (!/\.m3u8(?:$|[?#])/i.test(childUrl) && !segments.includes(childUrl)) segments.push(childUrl);
      }
    }
    result.duration = duration;
    result.variants = variants;
    result.segments = segments;
    result.hasEndList = hasEndList;
    result.isMediaPlaylist = isMediaPlaylist;
    return result;
  }

  // -------------------------------------------------------------------
  // FLV onMetaData (AMF0)
  // -------------------------------------------------------------------

  static parseFlvMetadata(data: Uint8Array): Map<string, Object> | null {
    if (data.length < 13) return null;
    if (data[0] !== 0x46 || data[1] !== 0x4c || data[2] !== 0x56) return null;
    const offset: number = MediaCore.readUint32(data, 5) + 4;
    if (offset < 0 || offset > data.length) return null;
    let cursor: number = offset;
    while (cursor + 11 <= data.length) {
      const tagType: number = data[cursor];
      const dataSize: number = (data[cursor + 1] << 16) | (data[cursor + 2] << 8) | data[cursor + 3];
      const dataAt: number = cursor + 11;
      const dataEnd: number = dataAt + dataSize;
      if (dataEnd > data.length) break;
      if (tagType === 18) {
        try {
          const reader = new AmfReader(data, dataAt, dataEnd);
          const eventName: Object | null = reader.readValue();
          const metadata: Object | null = reader.readValue();
          if (String(eventName) === 'onMetaData' && metadata !== null) {
            return metadata as Map<string, Object>;
          }
        } catch (e) {
          // 畸形或不支持的 script tag，继续查找下一个
        }
      }
      cursor = dataEnd + 4;
    }
    return null;
  }

  // -------------------------------------------------------------------
  // MP4 mvhd
  // -------------------------------------------------------------------

  static readUint32(data: Uint8Array, offset: number): number {
    return ((data[offset] << 24) >>> 0) + (data[offset + 1] << 16) + (data[offset + 2] << 8) + data[offset + 3];
  }

  private static readUint64(data: Uint8Array, offset: number): number {
    const high: number = MediaCore.readUint32(data, offset);
    const low: number = MediaCore.readUint32(data, offset + 4);
    return high * 4294967296 + low;
  }

  private static boxType(data: Uint8Array, offset: number): string {
    if (offset + 4 > data.length) return '';
    return String.fromCharCode(data[offset], data[offset + 1], data[offset + 2], data[offset + 3]);
  }

  private static findMvhd(data: Uint8Array, start: number, end: number): number | null {
    let offset: number = start;
    while (offset + 8 <= end) {
      let size: number = MediaCore.readUint32(data, offset);
      const type: string = MediaCore.boxType(data, offset + 4);
      let header: number = 8;
      if (size === 1 && offset + 16 <= end) {
        const large: number = MediaCore.readUint64(data, offset + 8);
        if (!Number.isFinite(large)) return null;
        size = large;
        header = 16;
      } else if (size === 0) {
        size = end - offset;
      }
      if (size < header || offset + size > end) return null;
      if (type === 'moov') return MediaCore.findMvhd(data, offset + header, offset + size);
      if (type === 'mvhd') {
        const p: number = offset + header;
        if (p >= end) return null;
        const version: number = data[p];
        const timescaleAt: number = version === 1 ? p + 20 : p + 12;
        const durationAt: number = version === 1 ? p + 24 : p + 16;
        if (durationAt + (version === 1 ? 8 : 4) > offset + size) return null;
        const timescale: number = MediaCore.readUint32(data, timescaleAt);
        const duration: number = version === 1 ? MediaCore.readUint64(data, durationAt) : MediaCore.readUint32(data, durationAt);
        if (timescale === 0) return null;
        return duration / timescale;
      }
      offset += size;
    }
    return null;
  }

  private static scanMvhd(data: Uint8Array): number | null {
    for (let typeAt = 4; typeAt + 24 < data.length; typeAt++) {
      if (MediaCore.boxType(data, typeAt) !== 'mvhd') continue;
      const boxAt: number = typeAt - 4;
      const size: number = MediaCore.readUint32(data, boxAt);
      if (size < 28 || boxAt + size > data.length) continue;
      const p: number = typeAt + 4;
      const version: number = data[p];
      if (version !== 0 && version !== 1) continue;
      const timescaleAt: number = version === 1 ? p + 20 : p + 12;
      const durationAt: number = version === 1 ? p + 24 : p + 16;
      if (durationAt + (version === 1 ? 8 : 4) > boxAt + size) continue;
      const timescale: number = MediaCore.readUint32(data, timescaleAt);
      const duration: number = version === 1 ? MediaCore.readUint64(data, durationAt) : MediaCore.readUint32(data, durationAt);
      if (timescale > 0 && Number.isFinite(duration)) return duration / timescale;
    }
    return null;
  }

  static findMp4Duration(data: Uint8Array): number | null {
    if (data.length < 8) return null;
    const direct: number | null = MediaCore.findMvhd(data, 0, data.length);
    if (direct !== null) return direct;
    return MediaCore.scanMvhd(data);
  }

  // -------------------------------------------------------------------
  // 展示辅助
  // -------------------------------------------------------------------

  static formatDuration(seconds: number | null): string {
    if (seconds === null || Number.isNaN(seconds) || !Number.isFinite(seconds)) return '未知';
    const total: number = Math.max(0, Math.round(seconds));
    const h: number = Math.floor(total / 3600);
    const m: number = Math.floor((total % 3600) / 60);
    const s: number = total % 60;
    const mm: string = m < 10 ? '0' + m : '' + m;
    const ss: string = s < 10 ? '0' + s : '' + s;
    if (h > 0) return h + ':' + mm + ':' + ss;
    return m + ':' + ss;
  }
}

class AmfReader {
  private data: Uint8Array;
  private pos: number;
  private limit: number;

  constructor(data: Uint8Array, pos: number, limit: number) {
    this.data = data;
    this.pos = pos;
    this.limit = limit;
  }

  private require(count: number): void {
    if (this.pos + count > this.limit || this.pos + count > this.data.length) throw new Error('AMF truncated');
  }

  private u8(): number {
    this.require(1);
    const value: number = this.data[this.pos];
    this.pos += 1;
    return value;
  }

  private u16(): number {
    this.require(2);
    const value: number = (this.data[this.pos] << 8) | this.data[this.pos + 1];
    this.pos += 2;
    return value;
  }

  private u32(): number {
    this.require(4);
    const value: number = MediaCore.readUint32(this.data, this.pos);
    this.pos += 4;
    return value;
  }

  private f64(): number {
    this.require(8);
    const view = new DataView(this.data.buffer, this.data.byteOffset + this.pos, 8);
    const value: number = view.getFloat64(0);
    this.pos += 8;
    return value;
  }

  private str(length: number): string {
    this.require(length);
    let result: string = '';
    for (let i = 0; i < length; i++) {
      result += String.fromCharCode(this.data[this.pos + i]);
    }
    this.pos += length;
    return result;
  }

  readValue(): Object | null {
    const type: number = this.u8();
    if (type === 0) return this.f64();
    if (type === 1) return this.u8() !== 0;
    if (type === 2) return this.str(this.u16());
    if (type === 5 || type === 6) return null;
    if (type === 3 || type === 8) {
      if (type === 8) this.pos += 4;
      return this.readObjectBody();
    }
    if (type === 10) {
      const count: number = this.u32();
      const list: Object[] = [];
      for (let i = 0; i < count; i++) {
        const item: Object | null = this.readValue();
        list.push(item === null ? '' : item);
      }
      return list;
    }
    if (type === 11) {
      const value: number = this.f64();
      this.pos += 2;
      return value;
    }
    throw new Error('Unsupported AMF type ' + type);
  }

  private readObjectBody(): Map<string, Object> {
    const map = new Map<string, Object>();
    while (this.pos + 3 <= this.limit) {
      const length: number = this.u16();
      if (length === 0 && this.data[this.pos] === 9) {
        this.pos += 1;
        break;
      }
      const key: string = this.str(length);
      const value: Object | null = this.readValue();
      map.set(key, value === null ? '' : value);
    }
    return map;
  }
}
