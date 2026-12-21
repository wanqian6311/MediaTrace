// 验证安卓 / 鸿蒙共用的页面注入脚本 inject.js（Node 沙箱，无第三方依赖）。
// 运行：node tests/inject_test.js（仓库根目录或任意目录均可）
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

const ROOT = path.resolve(__dirname, '..');
const ANDROID_ASSETS = path.join(ROOT, 'android/app/src/main/assets');
const HARMONY_RAWFILE = path.join(ROOT, 'harmony/entry/src/main/resources/rawfile');
const injectPath = path.join(ANDROID_ASSETS, 'inject.js');
const code = fs.readFileSync(injectPath, 'utf8');

let passed = 0;
function ok(name, cond, detail) {
  if (cond) { passed++; return; }
  console.log('FAIL ' + name + (detail ? ': ' + detail : ''));
  process.exitCode = 1;
}

// 安卓与鸿蒙各自持有一份 inject.js / home.html / adblock.txt，必须保持字节一致
for (const file of ['inject.js', 'home.html', 'adblock.txt']) {
  const a = fs.readFileSync(path.join(ANDROID_ASSETS, file));
  const b = fs.readFileSync(path.join(HARMONY_RAWFILE, file));
  ok('shared asset identical: ' + file, a.equals(b));
}

function createSandbox(bridgeName) {
  const messages = [];
  const sandbox = {};
  sandbox.globalThis = sandbox;
  sandbox.console = console;
  sandbox.JSON = JSON; sandbox.Math = Math; sandbox.Date = Date; sandbox.URL = URL;
  sandbox.Set = Set; sandbox.Map = Map; sandbox.Number = Number; sandbox.String = String;
  sandbox.Object = Object; sandbox.Array = Array; sandbox.isFinite = isFinite;
  sandbox.setTimeout = () => 0;
  sandbox.clearTimeout = () => {};
  sandbox.setInterval = () => 0;
  sandbox.clearInterval = () => {};
  sandbox.location = { href: 'https://example.com/watch/1', hostname: 'example.com', pathname: '/watch/1' };
  sandbox[bridgeName] = { post: (json) => messages.push(JSON.parse(json)) };
  sandbox.history = { pushState: function () {}, replaceState: function () {} };
  sandbox.addEventListener = () => {};
  const videoEl = { currentSrc: 'https://cdn.test/movie.mp4', src: '', tagName: 'VIDEO', duration: 125 };
  const docListeners = {};
  sandbox.document = {
    readyState: 'complete',
    title: '测试视频 第 1 集',
    scripts: [],
    addEventListener: (type, fn) => { (docListeners[type] = docListeners[type] || []).push(fn); },
    querySelectorAll: (selector) => selector === 'video' ? [videoEl] : [],
    querySelector: () => null,
    createElement: () => ({ addEventListener: () => {}, dataset: {}, remove: () => {} }),
    documentElement: { append: () => {} }
  };
  sandbox.emitDocument = (type, event) => { (docListeners[type] || []).slice().forEach((fn) => fn(event)); };
  sandbox.performance = {
    getEntriesByType: () => [
      { name: 'https://cdn.test/v.m3u8?token=1' },
      { name: 'https://cdn.test/image.jpg' },
      { name: 'https://rr1.googlevideo.com/videoplayback?id=a&itag=137&mime=video%2Fmp4' }
    ]
  };
  sandbox.PerformanceObserver = class { constructor(cb) { this.cb = cb; } observe() {} };
  sandbox.MutationObserver = class { observe() {} };
  sandbox.XMLHttpRequest = class {
    constructor() { this.listeners = {}; this.responseURL = ''; this.requestUrl = ''; }
    addEventListener(type, fn) { (this.listeners[type] = this.listeners[type] || []).push(fn); }
    emit(type) { (this.listeners[type] || []).forEach((fn) => fn()); }
    getResponseHeader(name) { return String(name).toLowerCase() === 'content-type' ? (this.contentType || '') : ''; }
  };
  sandbox.XMLHttpRequest.prototype.open = function (method, url) { this.requestUrl = url; };
  sandbox.XMLHttpRequest.prototype.send = function () {};
  sandbox.fetch = function (input) {
    const requestUrl = typeof input === 'string' ? input : input.url;
    return Promise.resolve({
      url: requestUrl,
      headers: { get: () => 'application/vnd.apple.mpegurl' }
    });
  };
  vm.createContext(sandbox);
  return { sandbox, messages };
}

async function run() {
  // ---- 安卓桥对象名 MediaTrace ----
  const a = createSandbox('MediaTrace');
  vm.runInContext(code, a.sandbox);
  const types = a.messages.map((m) => m.type);
  const urls = a.messages.filter((m) => m.type === 'DISCOVERED_URL').map((m) => m.url);
  ok('inject ready', types.includes('INJECT_READY'));
  ok('performance m3u8 discovered', urls.includes('https://cdn.test/v.m3u8?token=1'));
  ok('video currentSrc discovered', urls.includes('https://cdn.test/movie.mp4'));
  ok('image ignored', !urls.some((u) => u.includes('image.jpg')));
  ok('youtube playback discovered', urls.some((u) => u.includes('googlevideo.com/videoplayback')));

  // 页面标题（用于观看记录的视频名称）
  const titleMsg = a.messages.find((m) => m.type === 'PAGE_TITLE');
  ok('page title reported', !!titleMsg && titleMsg.title === '测试视频 第 1 集' && titleMsg.pageUrl === 'https://example.com/watch/1', JSON.stringify(titleMsg));

  // 视频开始播放（playing 事件）上报 VIDEO_PLAYING
  a.sandbox.emitDocument('playing', { target: { currentSrc: 'https://cdn.test/movie.mp4', src: '', tagName: 'VIDEO', duration: 125 } });
  const playMsg = a.messages.find((m) => m.type === 'VIDEO_PLAYING');
  ok('video playing reported', !!playMsg && playMsg.title === '测试视频 第 1 集'
    && playMsg.pageUrl === 'https://example.com/watch/1' && playMsg.url === 'https://cdn.test/movie.mp4'
    && playMsg.duration === 125, JSON.stringify(playMsg));

  // 重复注入应被守卫拦截
  const before = a.messages.length;
  vm.runInContext(code, a.sandbox);
  ok('re-injection guarded', a.messages.length === before);

  // fetch 钩子：响应头 content-type 为 mpegurl 的非扩展名地址应被上报
  a.sandbox.fetch('https://cdn.test/api/play?id=9');
  // XHR 钩子：open 记录地址，loadend 读取响应头
  const xhr = new a.sandbox.XMLHttpRequest();
  xhr.open('GET', 'https://cdn.test/api/xhr?id=3');
  xhr.contentType = 'application/vnd.apple.mpegurl';
  xhr.responseURL = 'https://cdn.test/api/xhr?id=3';
  xhr.send();
  xhr.emit('loadend');
  await new Promise((resolve) => setTimeout(resolve, 30));

  const urlsAfter = a.messages.filter((m) => m.type === 'DISCOVERED_URL');
  const fetchHit = urlsAfter.find((m) => m.url === 'https://cdn.test/api/play?id=9');
  const xhrHit = urlsAfter.find((m) => m.url === 'https://cdn.test/api/xhr?id=3');
  ok('fetch response content-type reported', !!fetchHit && fetchHit.source === 'page-fetch-response', JSON.stringify(fetchHit));
  ok('xhr response content-type reported', !!xhrHit && xhrHit.source === 'page-xhr-response', JSON.stringify(xhrHit));

  // ---- 鸿蒙桥对象名 MediaTraceBridge ----
  const h = createSandbox('MediaTraceBridge');
  vm.runInContext(code, h.sandbox);
  const hUrls = h.messages.filter((m) => m.type === 'DISCOVERED_URL').map((m) => m.url);
  ok('harmony bridge ready', h.messages.some((m) => m.type === 'INJECT_READY'));
  ok('harmony bridge discovers media', hUrls.includes('https://cdn.test/v.m3u8?token=1') && hUrls.includes('https://cdn.test/movie.mp4'));

  console.log('inject tests: passed=' + passed + (process.exitCode ? ' (with failures)' : ' failed=0'));
}

run().catch((e) => { console.error(e); process.exit(1); });
