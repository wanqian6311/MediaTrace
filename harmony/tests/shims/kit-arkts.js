// Node 端模拟 @kit.ArkTS 的 url / util，用于在桌面验证鸿蒙核心逻辑。
const nodeUtil = require('util');

exports.url = { URL: globalThis.URL, URLSearchParams: globalThis.URLSearchParams };
exports.util = {
  TextDecoder: {
    create: function () {
      const decoder = new nodeUtil.TextDecoder('utf-8');
      return {
        decodeToString: function (bytes) {
          return decoder.decode(bytes);
        }
      };
    }
  }
};
