import { preferences } from '@kit.ArkData';
import { common } from '@kit.AbilityKit';
import { DlnaDevice } from './DlnaCore';
import { CastRecord, FavoriteSite, UserData } from './UserData';

interface DeviceJson {
  id: string;
  name: string;
  location: string;
  controlURL: string;
  host: string;
  manual: boolean;
}

interface SiteJson {
  name?: string;
  url?: string;
}

interface HeaderJson {
  key?: string;
  value?: string;
}

interface CastRecordJson {
  url?: string;
  audioUrl?: string;
  kind?: string;
  domain?: string;
  pageUrl?: string;
  duration?: number | null;
  deviceName?: string;
  castAt?: number;
  headers?: HeaderJson[];
}

/** 设置与设备列表的本地持久化（对应扩展 storage.local 中的 dlna* 设置）。 */
export class Prefs {
  private store: preferences.Preferences | null = null;

  init(context: common.Context): void {
    try {
      const options: preferences.Options = { name: 'mediatrace' };
      this.store = preferences.getPreferencesSync(context, options);
    } catch (e) {
      this.store = null;
    }
  }

  private getBool(key: string, fallback: boolean): boolean {
    if (this.store === null) return fallback;
    try {
      const value = this.store.getSync(key, fallback);
      return typeof value === 'boolean' ? value as boolean : fallback;
    } catch (e) {
      return fallback;
    }
  }

  private getString(key: string, fallback: string): string {
    if (this.store === null) return fallback;
    try {
      const value = this.store.getSync(key, fallback);
      return typeof value === 'string' ? value as string : fallback;
    } catch (e) {
      return fallback;
    }
  }

  private put(key: string, value: preferences.ValueType): void {
    if (this.store === null) return;
    try {
      this.store.putSync(key, value);
      this.store.flush();
    } catch (e) {
      // 持久化失败不影响本次使用
    }
  }

  isDetectionEnabled(): boolean {
    return this.getBool('detectionEnabled', true);
  }

  saveDetectionEnabled(value: boolean): void {
    this.put('detectionEnabled', value);
  }

  isAdBlockEnabled(): boolean {
    return this.getBool('adBlockEnabled', true);
  }

  saveAdBlockEnabled(value: boolean): void {
    this.put('adBlockEnabled', value);
  }

  getDevices(): DlnaDevice[] {
    const devices: DlnaDevice[] = [];
    try {
      const raw: string = this.getString('dlnaDevices', '[]');
      const list = JSON.parse(raw) as DeviceJson[];
      for (const item of list) {
        const device = new DlnaDevice();
        device.id = item.id !== undefined ? item.id : '';
        device.name = item.name !== undefined ? item.name : 'DLNA 设备';
        device.location = item.location !== undefined ? item.location : '';
        device.controlURL = item.controlURL !== undefined ? item.controlURL : '';
        device.host = item.host !== undefined ? item.host : '';
        device.manual = item.manual === true;
        if (device.id.length > 0 && device.controlURL.length > 0) devices.push(device);
      }
    } catch (e) {
      // 损坏的缓存按空列表处理
    }
    return devices;
  }

  saveDevices(devices: DlnaDevice[]): void {
    const list: DeviceJson[] = [];
    const seen = new Set<string>();
    for (const device of devices) {
      if (device.id.length === 0 || device.controlURL.length === 0) continue;
      if (seen.has(device.id)) continue;
      seen.add(device.id);
      list.push({
        id: device.id,
        name: device.name,
        location: device.location,
        controlURL: device.controlURL,
        host: device.host,
        manual: device.manual
      });
    }
    this.put('dlnaDevices', JSON.stringify(list));
  }

  getSelectedDeviceId(): string {
    return this.getString('dlnaSelectedDeviceId', '');
  }

  saveSelectedDeviceId(id: string): void {
    this.put('dlnaSelectedDeviceId', id);
  }

  isRememberDevice(): boolean {
    return this.getBool('dlnaRememberDevice', true);
  }

  saveRememberDevice(value: boolean): void {
    this.put('dlnaRememberDevice', value);
  }

  isAutoCastNext(): boolean {
    return this.getBool('dlnaAutoCastNext', false);
  }

  saveAutoCastNext(value: boolean): void {
    this.put('dlnaAutoCastNext', value);
  }

  getConnectedDeviceIds(): string[] {
    const ids: string[] = [];
    try {
      const raw: string = this.getString('dlnaConnectedDeviceIds', '[]');
      const list = JSON.parse(raw) as string[];
      for (const id of list) {
        if (typeof id === 'string' && id.length > 0) ids.push(id);
      }
    } catch (e) {
      // 忽略损坏数据
    }
    return ids;
  }

  saveConnectedDeviceIds(ids: string[]): void {
    this.put('dlnaConnectedDeviceIds', JSON.stringify(ids));
  }

  // ---------------------------------------------------------------------
  // 首页常用网站与投屏记录（对应安卓 Prefs.java 的同名方法）
  // ---------------------------------------------------------------------

  /** 读取常用网站；从未保存过或数据损坏时返回默认站点列表（保存空列表则返回空列表）。 */
  getSites(): FavoriteSite[] {
    const raw: string = this.getString('favoriteSites', '');
    if (raw.length === 0) return UserData.defaultSites();
    try {
      const list = JSON.parse(raw) as SiteJson[];
      const sites: FavoriteSite[] = [];
      for (const item of list) {
        sites.push(new FavoriteSite(item.name !== undefined ? item.name : '', item.url !== undefined ? item.url : ''));
      }
      return UserData.normalizeSites(sites);
    } catch (e) {
      return UserData.defaultSites();
    }
  }

  saveSites(sites: FavoriteSite[]): void {
    const list: SiteJson[] = [];
    for (const site of UserData.normalizeSites(sites)) {
      list.push({ name: site.name, url: site.url });
    }
    this.put('favoriteSites', JSON.stringify(list));
  }

  getCastHistory(): CastRecord[] {
    const raw: string = this.getString('castHistory', '');
    if (raw.length === 0) return [];
    try {
      const list = JSON.parse(raw) as CastRecordJson[];
      const records: CastRecord[] = [];
      for (const item of list) {
        const record = new CastRecord();
        record.url = item.url !== undefined ? item.url : '';
        record.audioUrl = item.audioUrl !== undefined ? item.audioUrl : '';
        record.kind = item.kind !== undefined ? item.kind : '';
        record.domain = item.domain !== undefined ? item.domain : '';
        record.pageUrl = item.pageUrl !== undefined ? item.pageUrl : '';
        record.duration = item.duration !== undefined && item.duration !== null ? item.duration : null;
        record.deviceName = item.deviceName !== undefined ? item.deviceName : '';
        record.castAt = item.castAt !== undefined ? item.castAt : 0;
        if (item.headers !== undefined) {
          for (const header of item.headers) {
            const key: string = header.key !== undefined ? header.key : '';
            const value: string = header.value !== undefined ? header.value : '';
            if (key.length > 0 && value.length > 0) record.headers.set(key, value);
          }
        }
        records.push(record);
      }
      return UserData.normalizeHistory(records);
    } catch (e) {
      return [];
    }
  }

  saveCastHistory(records: CastRecord[]): void {
    const list: CastRecordJson[] = [];
    for (const record of UserData.normalizeHistory(records)) {
      const headers: HeaderJson[] = [];
      record.headers.forEach((value: string, key: string) => {
        headers.push({ key: key, value: value });
      });
      list.push({
        url: record.url,
        audioUrl: record.audioUrl,
        kind: record.kind,
        domain: record.domain,
        pageUrl: record.pageUrl,
        duration: record.duration,
        deviceName: record.deviceName,
        castAt: record.castAt,
        headers: headers
      });
    }
    this.put('castHistory', JSON.stringify(list));
  }
}
