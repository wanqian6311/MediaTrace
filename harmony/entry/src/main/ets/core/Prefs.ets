import { preferences } from '@kit.ArkData';
import { common } from '@kit.AbilityKit';
import { DlnaDevice } from './DlnaCore';

interface DeviceJson {
  id: string;
  name: string;
  location: string;
  controlURL: string;
  host: string;
  manual: boolean;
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
}
