// 仅用于桌面 Node 测试：把鸿蒙 @kit.* 模块的最小类型签名提供给 TypeScript 严格检查。
declare module '@kit.ArkTS' {
  export namespace url {
    class URLSearchParams { get(name: string): string | null; has(name: string): boolean; }
    class URL {
      constructor(input: string, base?: string | URL);
      href: string; protocol: string; hostname: string; host: string; pathname: string; origin: string; searchParams: URLSearchParams;
    }
  }
  export namespace util {
    class TextDecoder { static create(encoding?: string, options?: { ignoreBOM?: boolean }): TextDecoder; decodeToString(input: Uint8Array): string; }
  }
}
declare module '@kit.NetworkKit' {
  export namespace http {
    enum RequestMethod { GET = 'GET', POST = 'POST' }
    enum HttpDataType { STRING = 0, ARRAY_BUFFER = 1 }
    interface HttpRequestOptions { method?: RequestMethod; header?: Object; extraData?: string | Object | ArrayBuffer; expectDataType?: HttpDataType; connectTimeout?: number; readTimeout?: number; usingCache?: boolean; }
    interface HttpResponse { result: string | Object | ArrayBuffer; responseCode: number; header?: Object; }
    class HttpRequest { request(url: string, options?: HttpRequestOptions): Promise<HttpResponse>; destroy(): void; }
    function createHttp(): HttpRequest;
  }
  export namespace socket {
    interface NetAddress { address: string; port: number; family?: number; }
    interface UDPExtraOptions { broadcast?: boolean; multicast?: boolean; }
    interface UDPSendOptions { data: string | ArrayBuffer; address: NetAddress; }
    interface SocketMessageInfo { message: ArrayBuffer; remoteInfo: NetAddress; }
    class UDPSocket { bind(address: NetAddress): Promise<void>; setExtraOptions(options: UDPExtraOptions): Promise<void>; send(options: UDPSendOptions): Promise<void>; on(type: 'message', callback: (info: SocketMessageInfo) => void): void; off(type: 'message', callback?: (info: SocketMessageInfo) => void): void; close(): Promise<void>; }
    function constructUDPSocketInstance(): UDPSocket;
  }
}
declare module '@kit.BasicServicesKit' {
  export interface BusinessError { code: number; message: string; }
  export namespace pasteboard {
    const MIMETYPE_TEXT_PLAIN: string;
    interface PasteData { }
    function createData(mimeType: string, value: string): PasteData;
    interface SystemPasteboard { setData(data: PasteData): Promise<void>; }
    function getSystemPasteboard(): SystemPasteboard;
  }
}
declare module '@kit.ArkData' {
  export namespace preferences {
    type ValueType = number | string | boolean | Array<number> | Array<string> | Array<boolean> | ArrayBuffer;
    interface Options { name: string; }
    interface Preferences { getSync(key: string, defValue: ValueType): ValueType; putSync(key: string, value: ValueType): void; flush(): Promise<void>; }
    function getPreferencesSync(context: Object, options: Options): Preferences;
  }
}
declare module '@kit.AbilityKit' {
  export namespace common { interface Context { } interface UIAbilityContext extends Context { resourceManager: { getRawFileContentSync(name: string): Uint8Array } } }
}

declare function setTimeout(handler: Function, delay?: number): number;
declare function clearTimeout(id?: number): void;

declare module '@kit.ArkWeb' {
  export namespace webview {
    class WebviewController { loadUrl(url: string | Object): void; refresh(): void; backward(): void; forward(): void; accessBackward(): boolean; accessForward(): boolean; runJavaScript(script: string): Promise<string>; getUserAgent(): string; }
    namespace WebCookieManager { function fetchCookieSync(url: string, incognito?: boolean): string; }
  }
}
