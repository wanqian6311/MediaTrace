import { MediaCore } from './MediaCore';

/**
 * 从 MediaTrace 的 src/core/dlna.js 与 native-host Program.cs 移植到 ArkTS 的 DLNA 协议辅助逻辑。
 */

export const AVTRANSPORT_URN: string = 'urn:schemas-upnp-org:service:AVTransport:1';

export class DlnaDevice {
  id: string = '';
  name: string = '';
  location: string = '';
  controlURL: string = '';
  host: string = '';
  manual: boolean = false;

  copy(): DlnaDevice {
    const device = new DlnaDevice();
    device.id = this.id;
    device.name = this.name;
    device.location = this.location;
    device.controlURL = this.controlURL;
    device.host = this.host;
    device.manual = this.manual;
    return device;
  }
}

export class DlnaCore {
  private static readonly HEADER_NAMES: string[][] = [
    ['referer', 'Referer'], ['origin', 'Origin'], ['user-agent', 'User-Agent'],
    ['cookie', 'Cookie'], ['authorization', 'Authorization']
  ];

  static escapeXml(value: string): string {
    return value.replace(/[&<>"']/g, (character: string): string => {
      if (character === '&') return '&amp;';
      if (character === '<') return '&lt;';
      if (character === '>') return '&gt;';
      if (character === '"') return '&quot;';
      return '&apos;';
    });
  }

  static normalizeHeaders(headers: Map<string, string> | null): Map<string, string> {
    const result = new Map<string, string>();
    if (headers === null) return result;
    headers.forEach((value: string, key: string) => {
      const lower: string = key.toLowerCase();
      for (const pair of DlnaCore.HEADER_NAMES) {
        if (pair[0] === lower) {
          if (value.length > 0) result.set(pair[1], value);
          break;
        }
      }
    });
    return result;
  }

  static headersFromRecord(record: Record<string, string>): Map<string, string> {
    const map = new Map<string, string>();
    const keys: string[] = Object.keys(record);
    for (const key of keys) {
      map.set(key, record[key]);
    }
    return map;
  }

  /** 网页默认 Referer/Origin + 捕获到的请求头（对应 playbackHeadersForPage）。 */
  static playbackHeadersForPage(pageUrl: string, requestHeaders: Map<string, string> | null): Map<string, string> {
    const defaults = new Map<string, string>();
    const parsed = pageUrl.length > 0 ? MediaCore.parse(pageUrl) : null;
    if (parsed !== null) {
      const host: string = parsed.hostname.toLowerCase();
      defaults.set('Referer', parsed.href);
      defaults.set('Origin', parsed.origin);
      if (/(?:^|\.)mgtv\.com$/.test(host)) {
        defaults.set('Referer', 'https://www.mgtv.com/');
        defaults.set('Origin', 'https://www.mgtv.com');
      } else if (/(?:^|\.)bilibili\.com$/.test(host)) {
        defaults.set('Referer', 'https://www.bilibili.com/');
        defaults.set('Origin', 'https://www.bilibili.com');
      } else if (/(?:^|\.)(?:douyin|iesdouyin)\.com$/.test(host)) {
        defaults.set('Referer', 'https://www.douyin.com/');
        defaults.set('Origin', 'https://www.douyin.com');
      }
    }
    const merged = new Map<string, string>();
    defaults.forEach((value: string, key: string) => merged.set(key, value));
    DlnaCore.normalizeHeaders(requestHeaders).forEach((value: string, key: string) => merged.set(key, value));
    return DlnaCore.normalizeHeaders(merged);
  }

  static decodeXmlText(value: string): string {
    const named: string[][] = [['&amp;', '&'], ['&lt;', '<'], ['&gt;', '>'], ['&quot;', '"'], ['&apos;', "'"]];
    let result: string = value.replace(/&(?:amp|lt|gt|quot|apos|#\d+|#x[\da-f]+);/gi, (entity: string): string => {
      const lower: string = entity.toLowerCase();
      for (const pair of named) {
        if (pair[0] === lower) return pair[1];
      }
      const hex: boolean = lower.startsWith('&#x');
      const code: number = Number.parseInt(entity.substring(hex ? 3 : 2, entity.length - 1), hex ? 16 : 10);
      if (Number.isNaN(code) || code < 0 || code > 0x10ffff) return entity;
      return String.fromCodePoint(code);
    });
    return result.trim();
  }

  static xmlValue(xml: string, localName: string): string {
    const pattern = new RegExp('<(?:[\\w-]+:)?' + localName + '\\b[^>]*>([\\s\\S]*?)</(?:[\\w-]+:)?' + localName + '>', 'i');
    const match = pattern.exec(xml);
    if (match === null) return '';
    return DlnaCore.decodeXmlText(match[1].replace(/<[^>]+>/g, ''));
  }

  /** 对应 parseDlnaDescription / Program.cs LoadDevice。 */
  static parseDlnaDescription(xml: string, location: string): DlnaDevice {
    const services: string[][] = [];
    const servicePattern = /<(?:[\w-]+:)?service\b[^>]*>[\s\S]*?<\/(?:[\w-]+:)?service>/gi;
    let serviceMatch: RegExpExecArray | null = servicePattern.exec(xml);
    while (serviceMatch !== null) {
      const block: string = serviceMatch[0];
      services.push([
        DlnaCore.xmlValue(block, 'serviceType'),
        DlnaCore.xmlValue(block, 'serviceId'),
        DlnaCore.xmlValue(block, 'controlURL')
      ]);
      serviceMatch = servicePattern.exec(xml);
    }
    let selected: string[] | null = null;
    for (const service of services) {
      if (service[0].toLowerCase().includes('avtransport')) {
        selected = service;
        break;
      }
    }
    if (selected === null) {
      for (const service of services) {
        if (service[1].toLowerCase().includes('avtransport')) {
          selected = service;
          break;
        }
      }
    }
    if (selected === null) {
      const controlled: string[][] = [];
      for (const service of services) {
        if (service[2].length > 0) controlled.push(service);
      }
      const mediaRenderer: boolean = DlnaCore.xmlValue(xml, 'deviceType').toLowerCase().includes('mediarenderer');
      if (mediaRenderer && controlled.length === 1) selected = controlled[0];
    }
    if (selected === null) throw new Error('设备描述中没有可确定的 AVTransport 服务');
    const controlPath: string = selected[2];
    if (controlPath.length === 0) throw new Error('AVTransport 服务缺少 controlURL');
    const urlBase: string = DlnaCore.xmlValue(xml, 'URLBase');
    let base: string = location;
    if (urlBase.length > 0) {
      const resolvedBase = MediaCore.parse(urlBase, location);
      if (resolvedBase !== null) base = resolvedBase.href;
    }
    const controlParsed = MediaCore.parse(controlPath, base);
    if (controlParsed === null) throw new Error('AVTransport 控制地址无效');
    const controlURL: string = controlParsed.href;
    let name: string = DlnaCore.xmlValue(xml, 'friendlyName');
    if (name.length === 0) name = 'DLNA 设备';
    const udn: string = DlnaCore.xmlValue(xml, 'UDN');
    const device = new DlnaDevice();
    device.id = udn.length === 0 ? controlURL : udn;
    device.name = name;
    device.location = location;
    device.controlURL = controlURL;
    device.host = controlParsed.host;
    return device;
  }

  // -------------------------------------------------------------------
  // DIDL-Lite / SOAP
  // -------------------------------------------------------------------

  static mediaMimeType(kind: string): string {
    if (kind === 'm3u8') return 'application/vnd.apple.mpegurl';
    if (kind === 'flv') return 'video/x-flv';
    if (kind === 'm4s') return 'video/iso.segment';
    return 'video/mp4';
  }

  static buildDidlLite(url: string, kind: string, title: string, headers: Map<string, string> | null): string {
    let customHeaders: string = '';
    DlnaCore.normalizeHeaders(headers).forEach((value: string, key: string) => {
      customHeaders += '<mt:Header name="' + DlnaCore.escapeXml(key) + '">' + DlnaCore.escapeXml(value) + '</mt:Header>';
    });
    const safeTitle: string = title.length === 0 ? 'MediaTrace' : title;
    return '<?xml version="1.0" encoding="UTF-8"?>'
      + '<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" '
      + 'xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" '
      + 'xmlns:mt="urn:mediatrace:metadata:1">'
      + '<item id="0" parentID="0" restricted="1"><dc:title>' + DlnaCore.escapeXml(safeTitle) + '</dc:title>'
      + '<upnp:class>object.item.videoItem</upnp:class>'
      + '<res protocolInfo="http-get:*:' + DlnaCore.mediaMimeType(kind) + ':*">' + DlnaCore.escapeXml(url) + '</res>'
      + '<mt:HttpHeaders>' + customHeaders + '</mt:HttpHeaders></item></DIDL-Lite>';
  }

  static buildSetUriEnvelope(url: string, audioUrl: string, kind: string, title: string, headers: Map<string, string> | null): string {
    const audio: string = audioUrl.length === 0 ? '' : '<CurrentAudioURI>' + DlnaCore.escapeXml(audioUrl) + '</CurrentAudioURI>';
    return '<?xml version="1.0" encoding="utf-8"?>'
      + '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">'
      + '<s:Body><u:SetAVTransportURI xmlns:u="' + AVTRANSPORT_URN + '">'
      + '<InstanceID>0</InstanceID><CurrentURI>' + DlnaCore.escapeXml(url) + '</CurrentURI>' + audio
      + '<CurrentURIMetaData>' + DlnaCore.escapeXml(DlnaCore.buildDidlLite(url, kind, title, headers)) + '</CurrentURIMetaData>'
      + '</u:SetAVTransportURI></s:Body></s:Envelope>';
  }

  private static soapEnvelope(action: string, body: string): string {
    return '<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
      + 's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>'
      + '<u:' + action + ' xmlns:u="' + AVTRANSPORT_URN + '">' + body + '</u:' + action + '></s:Body></s:Envelope>';
  }

  static buildPlayEnvelope(): string {
    return DlnaCore.soapEnvelope('Play', '<InstanceID>0</InstanceID><Speed>1</Speed>');
  }

  static buildPauseEnvelope(): string {
    return DlnaCore.soapEnvelope('Pause', '<InstanceID>0</InstanceID>');
  }

  static buildStopEnvelope(): string {
    return DlnaCore.soapEnvelope('Stop', '<InstanceID>0</InstanceID>');
  }

  static buildPositionEnvelope(): string {
    return DlnaCore.soapEnvelope('GetPositionInfo', '<InstanceID>0</InstanceID>');
  }

  static formatDlnaTime(seconds: number): string {
    const total: number = Math.max(0, Math.floor(seconds));
    const hours: number = Math.floor(total / 3600);
    const minutes: number = Math.floor((total % 3600) / 60);
    const remainder: number = total % 60;
    const hh: string = hours < 10 ? '0' + hours : '' + hours;
    const mm: string = minutes < 10 ? '0' + minutes : '' + minutes;
    const ss: string = remainder < 10 ? '0' + remainder : '' + remainder;
    return hh + ':' + mm + ':' + ss;
  }

  static buildSeekEnvelope(seconds: number): string {
    return DlnaCore.soapEnvelope('Seek',
      '<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>' + DlnaCore.formatDlnaTime(seconds) + '</Target>');
  }

  static parseClock(value: string): number {
    const match = /^(\d+):(\d{1,2}):(\d{1,2})(?:\.(\d+))?$/.exec(value.trim());
    if (match === null) return -1;
    const hours: number = Number.parseInt(match[1], 10);
    const minutes: number = Number.parseInt(match[2], 10);
    const seconds: number = Number.parseInt(match[3], 10);
    const fraction: number = match[4] !== undefined ? Number.parseFloat('0.' + match[4]) : 0;
    if (Number.isNaN(hours) || Number.isNaN(minutes) || Number.isNaN(seconds)) return -1;
    return hours * 3600 + minutes * 60 + seconds + fraction;
  }

  /** 返回 [position, duration]，未知项为 -1。 */
  static parsePositionInfo(xml: string): number[] {
    const position: number = DlnaCore.parseClock(DlnaCore.xmlValue(xml, 'RelTime'));
    const duration: number = DlnaCore.parseClock(DlnaCore.xmlValue(xml, 'TrackDuration'));
    return [position, duration];
  }
}
