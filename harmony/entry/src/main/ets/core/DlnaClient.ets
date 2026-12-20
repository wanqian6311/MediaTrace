import { http, socket } from '@kit.NetworkKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { util } from '@kit.ArkTS';
import { AVTRANSPORT_URN, DlnaCore, DlnaDevice } from './DlnaCore';
import { MediaCore } from './MediaCore';

/**
 * 对应 MediaTrace 原生服务（native-host Program.cs）的 DLNA 实现：
 * SSDP 搜索、设备描述读取、SOAP 投屏/进度/快进，以及带自定义请求头的媒体探测请求。
 */

export class RangeResult {
  buffer: Uint8Array = new Uint8Array(0);
  partial: boolean = false;
}

export class M3u8Info {
  duration: number | null = null;
  streamType: string = '';
  segments: string[] = [];
  childPlaylists: string[] = [];
}

export class Mp4Info {
  duration: number | null = null;
  bytesRead: number = 0;
}

export class FlvInfo {
  duration: number | null = null;
  streamType: string = 'live';
  bytesRead: number = 0;
}

export class DlnaClient {
  static errorText(error: Object): string {
    try {
      const businessError = error as BusinessError;
      if (businessError.message !== undefined && businessError.message !== null) return businessError.message;
    } catch (e) {
      // 非 BusinessError
    }
    return String(error);
  }

  static delay(ms: number): Promise<void> {
    return new Promise<void>((resolve: () => void) => {
      setTimeout(() => resolve(), ms);
    });
  }

  private static buildHeader(headers: Map<string, string> | null, extra: Record<string, string> | null): Record<string, string> {
    const header: Record<string, string> = { 'Accept-Encoding': 'identity' };
    if (headers !== null) {
      headers.forEach((value: string, key: string) => {
        header[key] = value;
      });
    }
    if (extra !== null) {
      const keys: string[] = Object.keys(extra);
      for (const key of keys) header[key] = extra[key];
    }
    return header;
  }

  /** GET 文本（UTF-8）。非 2xx 抛出 Error("HTTP xxx")。 */
  static async fetchText(url: string, headers: Map<string, string> | null): Promise<string> {
    const request = http.createHttp();
    try {
      const options: http.HttpRequestOptions = {
        method: http.RequestMethod.GET,
        header: DlnaClient.buildHeader(headers, null),
        expectDataType: http.HttpDataType.STRING,
        connectTimeout: 6000,
        readTimeout: 10000,
        usingCache: false
      };
      let response: http.HttpResponse;
      try {
        response = await request.request(url, options);
      } catch (error) {
        throw new Error(DlnaClient.errorText(error as Object));
      }
      if (response.responseCode < 200 || response.responseCode >= 300) {
        throw new Error('HTTP ' + response.responseCode);
      }
      if (typeof response.result === 'string') return response.result as string;
      return '';
    } finally {
      request.destroy();
    }
  }

  /** 带 Range 的二进制 GET，最多读取 maxBytes 字节。 */
  static async fetchBytes(url: string, range: string, headers: Map<string, string> | null, maxBytes: number): Promise<RangeResult> {
    const request = http.createHttp();
    try {
      const options: http.HttpRequestOptions = {
        method: http.RequestMethod.GET,
        header: DlnaClient.buildHeader(headers, { 'Range': range }),
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 6000,
        readTimeout: 10000,
        usingCache: false
      };
      let response: http.HttpResponse;
      try {
        response = await request.request(url, options);
      } catch (error) {
        throw new Error(DlnaClient.errorText(error as Object));
      }
      if (response.responseCode !== 200 && response.responseCode !== 206) {
        throw new Error('HTTP ' + response.responseCode);
      }
      const result = new RangeResult();
      if (response.result instanceof ArrayBuffer) {
        const full: Uint8Array = new Uint8Array(response.result as ArrayBuffer);
        result.buffer = full.length > maxBytes ? full.slice(0, maxBytes) : full;
      }
      result.partial = response.responseCode === 206;
      return result;
    } finally {
      request.destroy();
    }
  }

  // -------------------------------------------------------------------
  // SSDP 搜索
  // -------------------------------------------------------------------

  static decodeUtf8(message: ArrayBuffer | string): string {
    if (typeof message === 'string') return message as string;
    const bytes: Uint8Array = new Uint8Array(message as ArrayBuffer);
    try {
      const decoder: util.TextDecoder = util.TextDecoder.create('utf-8');
      return decoder.decodeToString(bytes);
    } catch (e) {
      let text: string = '';
      for (let i = 0; i < bytes.length; i++) text += String.fromCharCode(bytes[i]);
      return text;
    }
  }

  private static msearch(st: string): string {
    return 'M-SEARCH * HTTP/1.1\r\n'
      + 'HOST: 239.255.255.250:1900\r\n'
      + 'MAN: "ssdp:discover"\r\n'
      + 'MX: 2\r\n'
      + 'ST: ' + st + '\r\n\r\n';
  }

  static async discover(log: (line: string) => void): Promise<DlnaDevice[]> {
    const locations: string[] = [];
    const udp: socket.UDPSocket = socket.constructUDPSocketInstance();
    const bindAddress: socket.NetAddress = { address: '0.0.0.0', port: 0, family: 1 };
    try {
      await udp.bind(bindAddress);
    } catch (error) {
      throw new Error('UDP 绑定失败：' + DlnaClient.errorText(error as Object));
    }
    try {
      const extra: socket.UDPExtraOptions = { broadcast: true, multicast: true };
      await udp.setExtraOptions(extra);
    } catch (e) {
      // 部分设备/版本不支持额外选项时继续尝试发送
    }
    udp.on('message', (info: socket.SocketMessageInfo) => {
      try {
        const text: string = DlnaClient.decodeUtf8(info.message);
        for (const rawLine of text.split('\n')) {
          const line: string = rawLine.trim();
          if (!line.toLowerCase().startsWith('location:')) continue;
          const location: string = line.substring(line.indexOf(':') + 1).trim();
          if ((location.startsWith('http://') || location.startsWith('https://')) && !locations.includes(location)) {
            locations.push(location);
            log('收到 LOCATION：' + location);
          }
        }
      } catch (e) {
        // 忽略单条异常报文
      }
    });
    const target: socket.NetAddress = { address: '239.255.255.250', port: 1900, family: 1 };
    const targets: string[] = [
      'urn:schemas-upnp-org:device:MediaRenderer:1',
      'urn:schemas-upnp-org:service:AVTransport:1',
      'ssdp:all'
    ];
    for (const st of targets) {
      const options: socket.UDPSendOptions = { data: DlnaClient.msearch(st), address: target };
      try {
        await udp.send(options);
      } catch (error) {
        log('发送 M-SEARCH 失败：' + DlnaClient.errorText(error as Object));
      }
    }
    log('已发送 M-SEARCH 组播，等待设备响应…');
    await DlnaClient.delay(120);
    for (const st of targets) {
      const options: socket.UDPSendOptions = { data: DlnaClient.msearch(st), address: target };
      try {
        await udp.send(options);
      } catch (error) {
        // 重发失败忽略
      }
    }
    await DlnaClient.delay(4000);
    try {
      udp.off('message');
    } catch (e) {
      // 忽略
    }
    try {
      udp.close();
    } catch (e) {
      // 忽略
    }
    if (locations.length === 0) {
      log('未收到任何 SSDP 响应');
      return [];
    }
    const devices: DlnaDevice[] = [];
    const seen = new Set<string>();
    for (const location of locations) {
      try {
        const xml: string = await DlnaClient.fetchText(location, null);
        const device: DlnaDevice = DlnaCore.parseDlnaDescription(xml, location);
        const idKey: string = device.id.toLowerCase();
        if (!seen.has(idKey)) {
          seen.add(idKey);
          devices.push(device);
          log('解析成功：' + device.name + ' (' + device.host + ')');
        }
      } catch (error) {
        log('[忽略] ' + location + '：' + DlnaClient.errorText(error as Object));
      }
    }
    return devices;
  }

  // -------------------------------------------------------------------
  // 手动添加设备
  // -------------------------------------------------------------------

  static async resolveManualDevice(name: string, address: string): Promise<DlnaDevice> {
    const input: string = address.trim();
    if (input.length === 0) throw new Error('请输入设备描述地址或 AVTransport Control URL');
    const parsed = MediaCore.parse(input);
    if (parsed === null) throw new Error('设备地址格式不正确');
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      throw new Error('设备地址需要以 http:// 或 https:// 开头');
    }
    try {
      const text: string = await DlnaClient.fetchText(parsed.href, null);
      if (/<(?:[\w-]+:)?(?:root|device)\b/i.test(text)) {
        const resolved: DlnaDevice = DlnaCore.parseDlnaDescription(text, parsed.href);
        if (name.trim().length > 0) resolved.name = name.trim();
        resolved.manual = true;
        return resolved;
      }
    } catch (e) {
      // 不是设备描述时按 Control URL 直接使用（与扩展 resolveManualDevice 一致）
    }
    const device = new DlnaDevice();
    device.id = 'manual-' + Date.now().toString(16);
    device.name = name.trim().length > 0 ? name.trim() : 'DLNA 设备';
    device.location = '';
    device.controlURL = parsed.href;
    device.host = parsed.host;
    device.manual = true;
    return device;
  }

  // -------------------------------------------------------------------
  // AVTransport SOAP
  // -------------------------------------------------------------------

  private static async soap(device: DlnaDevice, action: string, envelope: string): Promise<string> {
    if (device.controlURL.length === 0) throw new Error('设备缺少 AVTransport 控制地址');
    const request = http.createHttp();
    try {
      const header: Record<string, string> = {
        'Content-Type': 'text/xml; charset="utf-8"',
        'SOAPACTION': '"' + AVTRANSPORT_URN + '#' + action + '"'
      };
      const options: http.HttpRequestOptions = {
        method: http.RequestMethod.POST,
        header: header,
        extraData: envelope,
        expectDataType: http.HttpDataType.STRING,
        connectTimeout: 5000,
        readTimeout: 10000,
        usingCache: false
      };
      let response: http.HttpResponse;
      try {
        response = await request.request(device.controlURL, options);
      } catch (error) {
        throw new Error('DLNA ' + action + ' 请求失败：' + DlnaClient.errorText(error as Object));
      }
      if (response.responseCode < 200 || response.responseCode >= 300) {
        throw new Error('DLNA ' + action + ' failed, HTTP ' + response.responseCode);
      }
      if (typeof response.result === 'string') return response.result as string;
      return '';
    } finally {
      request.destroy();
    }
  }

  static async cast(device: DlnaDevice, url: string, audioUrl: string, kind: string, title: string,
    headers: Map<string, string> | null): Promise<void> {
    await DlnaClient.soap(device, 'SetAVTransportURI',
      DlnaCore.buildSetUriEnvelope(url, audioUrl, kind, title, headers));
    await DlnaClient.soap(device, 'Play', DlnaCore.buildPlayEnvelope());
  }

  /** 返回 [position, duration]，未知项为 -1。 */
  static async position(device: DlnaDevice): Promise<number[]> {
    const xml: string = await DlnaClient.soap(device, 'GetPositionInfo', DlnaCore.buildPositionEnvelope());
    return DlnaCore.parsePositionInfo(xml);
  }

  static async seek(device: DlnaDevice, seconds: number): Promise<void> {
    await DlnaClient.soap(device, 'Seek', DlnaCore.buildSeekEnvelope(seconds));
  }

  static async stop(device: DlnaDevice): Promise<void> {
    await DlnaClient.soap(device, 'Stop', DlnaCore.buildStopEnvelope());
  }

  // -------------------------------------------------------------------
  // 元数据探测（对应 media.js 的 getM3u8Info / getMp4Duration / getFlvInfo）
  // -------------------------------------------------------------------

  static async getM3u8Info(url: string, headers: Map<string, string>): Promise<M3u8Info> {
    return DlnaClient.getM3u8InfoDepth(url, headers, 0, new Set<string>());
  }

  private static async getM3u8InfoDepth(url: string, headers: Map<string, string>, depth: number,
    seen: Set<string>): Promise<M3u8Info> {
    if (depth > MediaCore.MAX_PLAYLIST_DEPTH || seen.has(url)) return new M3u8Info();
    seen.add(url);
    const text: string = await DlnaClient.fetchText(url, headers);
    const parsed = MediaCore.parseM3u8(text, url);
    if (parsed.isMediaPlaylist) {
      const info = new M3u8Info();
      info.duration = parsed.duration > 0 ? parsed.duration : null;
      info.streamType = parsed.hasEndList ? 'vod' : 'live';
      info.segments = parsed.segments;
      return info;
    }
    for (const variant of parsed.variants) {
      try {
        const info: M3u8Info = await DlnaClient.getM3u8InfoDepth(variant, headers, depth + 1, seen);
        if (info.streamType.length > 0) {
          const children: string[] = parsed.variants.slice();
          for (const child of info.childPlaylists) {
            if (!children.includes(child)) children.push(child);
          }
          info.childPlaylists = children;
          return info;
        }
      } catch (e) {
        // 尝试下一个清晰度
      }
    }
    const empty = new M3u8Info();
    empty.childPlaylists = parsed.variants;
    return empty;
  }

  static async getMp4Duration(url: string, headers: Map<string, string>): Promise<Mp4Info> {
    const info = new Mp4Info();
    const head: RangeResult = await DlnaClient.fetchBytes(url, 'bytes=0-' + (MediaCore.HEAD_BYTES - 1), headers, MediaCore.HEAD_BYTES);
    info.bytesRead = head.buffer.length;
    const direct: number | null = MediaCore.findMp4Duration(head.buffer);
    if (direct !== null) {
      info.duration = direct;
      return info;
    }
    if (!head.partial) return info;
    const tail: RangeResult = await DlnaClient.fetchBytes(url, 'bytes=-' + MediaCore.HEAD_BYTES, headers, MediaCore.HEAD_BYTES);
    info.bytesRead += tail.buffer.length;
    info.duration = MediaCore.findMp4Duration(tail.buffer);
    return info;
  }

  static async getFlvInfo(url: string, headers: Map<string, string>): Promise<FlvInfo> {
    const result: RangeResult = await DlnaClient.fetchBytes(url, 'bytes=0-' + (MediaCore.FLV_HEAD_BYTES - 1), headers, MediaCore.FLV_HEAD_BYTES);
    const metadata: Map<string, Object> | null = MediaCore.parseFlvMetadata(result.buffer);
    const info = new FlvInfo();
    info.bytesRead = result.buffer.length;
    if (metadata !== null) {
      const raw: Object | undefined = metadata.get('duration');
      if (raw !== undefined && typeof raw === 'number') {
        const value: number = raw as number;
        if (Number.isFinite(value) && value > 0) info.duration = value;
      }
    }
    info.streamType = info.duration !== null ? 'vod' : 'live';
    return info;
  }
}
