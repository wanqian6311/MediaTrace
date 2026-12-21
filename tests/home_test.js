// 验证首页 home.html 的交互逻辑（常用网站编辑 / 观看记录 / 投屏记录一键投屏 / 视频名称修改 / 桥消息与双端一致性）。
// 运行：node tests/home_test.js（仓库根目录或任意目录均可）
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

const ROOT = path.resolve(__dirname, '..');
const ANDROID_ASSETS = path.join(ROOT, 'android/app/src/main/assets');
const html = fs.readFileSync(path.join(ANDROID_ASSETS, 'home.html'), 'utf8');
const match = html.match(/<script>([\s\S]*?)<\/script>/);
if (!match) throw new Error('home.html 中找不到内联脚本');
const homeScript = match[1];

let passed = 0;
function ok(name, cond, detail) {
  if (cond) { passed++; return; }
  console.log('FAIL ' + name + (detail ? ': ' + detail : ''));
  process.exitCode = 1;
}
function eq(name, actual, expected) {
  try { assert.deepStrictEqual(actual, expected); passed++; }
  catch (e) { console.log('FAIL ' + name + ': expected', JSON.stringify(expected), 'got', JSON.stringify(actual)); process.exitCode = 1; }
}

function FakeNode(tag, text) {
  this.tagName = tag ? String(tag).toUpperCase() : '#text';
  this.children = [];
  this.className = '';
  this.id = '';
  this._text = text === undefined || text === null ? '' : String(text);
  this.style = {};
  this.attributes = {};
  this.listeners = {};
  this.value = '';
  this.disabled = false;
  this.type = '';
  this.onclick = null;
}
Object.defineProperty(FakeNode.prototype, 'textContent', {
  get() { return this._text + this.children.map((c) => c.textContent).join(''); },
  set(v) { this._text = v === undefined || v === null ? '' : String(v); this.children = []; }
});
FakeNode.prototype.appendChild = function (child) { this.children.push(child); return child; };
FakeNode.prototype.setAttribute = function (k, v) { this.attributes[k] = String(v); };
FakeNode.prototype.addEventListener = function (type, fn) { (this.listeners[type] = this.listeners[type] || []).push(fn); };
FakeNode.prototype.emit = function (type) { (this.listeners[type] || []).slice().forEach((fn) => fn()); };
FakeNode.prototype.focus = function () {};
FakeNode.prototype.click = function () { if (typeof this.onclick === 'function') this.onclick(); };
FakeNode.prototype.findAll = function (pred, out) {
  out = out || [];
  if (pred(this)) out.push(this);
  for (const child of this.children) child.findAll(pred, out);
  return out;
};

function createHomeSandbox() {
  const messages = [];
  const byId = {};
  const ids = ['sites-actions', 'sites-body', 'sites-msg', 'watch-actions', 'watch-body', 'watch-msg',
    'history-actions', 'history-device', 'history-body', 'history-msg'];
  for (const id of ids) {
    const node = new FakeNode('div');
    node.id = id;
    byId[id] = node;
  }
  const document = {
    createElement: (tag) => new FakeNode(tag),
    createTextNode: (text) => new FakeNode(null, text),
    getElementById: (id) => byId[id] || null,
    querySelectorAll: (selector) => {
      if (selector === '#sites-body input') return byId['sites-body'].findAll((n) => n.tagName === 'INPUT');
      return [];
    }
  };
  let timerId = 0;
  const timers = new Map();
  const sandbox = {
    document,
    console,
    JSON, Math, Date, URL, Set, Map, Object, Array, String, Number, isNaN, Promise,
    setTimeout: (fn, ms) => { const id = ++timerId; timers.set(id, { fn, ms }); return id; },
    clearTimeout: (id) => { timers.delete(id); }
  };
  sandbox.globalThis = sandbox;
  sandbox.window = sandbox;
  sandbox.MediaTrace = { post: (json) => messages.push(JSON.parse(json)) };
  vm.createContext(sandbox);
  return { sandbox, messages, byId, timers };
}

function buttons(root, label) {
  return root.findAll((n) => n.tagName === 'BUTTON' && n.textContent.trim() === label);
}
function oneButton(root, label) {
  const list = buttons(root, label);
  assert.strictEqual(list.length, 1, '按钮“' + label + '”数量应为 1，实际 ' + list.length);
  return list[0];
}

const env = createHomeSandbox();
vm.runInContext(homeScript, env.sandbox);
const sandbox = env.sandbox;
const sitesActions = env.byId['sites-actions'];
const sitesBody = env.byId['sites-body'];
const sitesMsg = env.byId['sites-msg'];
const watchActions = env.byId['watch-actions'];
const watchBody = env.byId['watch-body'];
const watchMsg = env.byId['watch-msg'];
const historyActions = env.byId['history-actions'];
const historyBody = env.byId['history-body'];
const historyDevice = env.byId['history-device'];
const historyMsg = env.byId['history-msg'];

// ---- 初始渲染 ----
ok('home initial single site', sitesBody.findAll((n) => n.className === 'site').length === 1);
eq('home initial site href', sitesBody.findAll((n) => n.tagName === 'A')[0].attributes.href, 'https://vidhub1.cc/');
ok('home initial site name', sitesBody.findAll((n) => n.className === 'site')[0].textContent.includes('VidHub'));
ok('home initial watch empty', watchBody.textContent.includes('还没有观看记录'));
ok('home initial no watch clear button', buttons(watchActions, '清空').length === 0);
ok('home initial history empty', historyBody.textContent.includes('还没有投屏记录'));
ok('home initial device hint', historyDevice.textContent.includes('未选择设备'));
ok('home initial no clear button', buttons(historyActions, '清空').length === 0);
ok('home exposes MT api', typeof sandbox.MT.setState === 'function' && typeof sandbox.MT.onCastResult === 'function');

// ---- setState 推送数据 ----
const now = Date.now();
sandbox.MT.setState({
  sites: [
    { name: '自定义站点', url: 'example.com/v' },
    { name: '', url: 'https://www.foo.test/' },
    { name: '坏站点', url: 'javascript:alert(1)' }
  ],
  watch: [
    { id: 'w1', title: '短剧 第 1 集', titleEdited: false, pageUrl: 'https://vidhub1.cc/v/1', url: 'https://cdn.test/a.m3u8', kind: 'm3u8', domain: 'vidhub1.cc', duration: 125, watchedAt: now },
    { id: 'w2', title: '', titleEdited: false, pageUrl: 'https://vidhub1.cc/v/2', url: '', kind: 'mp4', domain: '', duration: 0, watchedAt: now - 86400000 },
    { id: 'w3', title: '坏记录', pageUrl: '', url: '' }
  ],
  history: [
    { id: 'h1', title: '第 1 集', titleEdited: false, url: 'https://cdn.test/a.m3u8?token=1', kind: 'm3u8', domain: 'cdn.test', duration: 65, deviceName: '客厅电视', castAt: now },
    { id: 'h2', title: '', titleEdited: false, url: 'https://cdn.test/b.mp4', kind: 'mp4', domain: '', duration: 0, deviceName: '卧室投影', castAt: now - 86400000 }
  ],
  device: '客厅电视'
});
eq('home setState sites filtered', sitesBody.findAll((n) => n.className === 'site').length, 2);
eq('home setState site href normalized', sitesBody.findAll((n) => n.tagName === 'A')[0].attributes.href, 'https://example.com/v');
ok('home setState empty name fallback', sitesBody.findAll((n) => n.className === 'site')[1].textContent.includes('foo.test'));
ok('home setState device hint', historyDevice.textContent.includes('当前设备：客厅电视'));

let watchItems = watchBody.findAll((n) => n.className === 'hist-item');
eq('home watch rows', watchItems.length, 2);
ok('home watch row uses video title', watchItems[0].textContent.includes('短剧 第 1 集') && watchItems[0].textContent.includes('M3U8')
  && watchItems[0].textContent.includes('vidhub1.cc') && watchItems[0].textContent.includes('时长 2:05'));
ok('home watch row page url shown', watchItems[0].textContent.includes('https://vidhub1.cc/v/1'));
ok('home watch row fallback title', watchItems[1].textContent.includes('vidhub1.cc') && watchItems[1].textContent.includes('MP4'));
ok('home watch row actions', buttons(watchItems[0], '打开观看').length === 1 && buttons(watchItems[0], '改名').length === 1 && buttons(watchItems[0], '删除').length === 1);

let histItems = historyBody.findAll((n) => n.className === 'hist-item');
eq('home history rows', histItems.length, 2);
ok('home history row uses video title', histItems[0].textContent.includes('第 1 集') && histItems[0].textContent.includes('M3U8')
  && histItems[0].textContent.includes('时长 1:05') && histItems[0].textContent.includes('上次投到 客厅电视'));
ok('home history fallback title', histItems[1].textContent.includes('cdn.test') && histItems[1].textContent.includes('MP4'));

// ---- 观看记录：打开观看 / 改名 / 删除 / 清空 ----
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[0], '打开观看').click();
eq('home open watch posts message', env.messages[env.messages.length - 1], { type: 'OPEN_WATCH', id: 'w1' });

// 改名（成功）
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[0], '改名').click();
let renameInputs = watchBody.findAll((n) => n.className === 'rename-input');
eq('home watch rename input shown', renameInputs.length, 1);
eq('home watch rename input value', renameInputs[0].value, '短剧 第 1 集');
renameInputs[0].value = '  我的短剧 第一集  ';
renameInputs[0].emit('input');
const beforeWatchRename = env.messages.length;
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[0], '保存').click();
eq('home watch rename posts message', env.messages.length, beforeWatchRename + 1);
eq('home watch rename payload', env.messages[env.messages.length - 1], { type: 'RENAME_WATCH', id: 'w1', title: '我的短剧 第一集' });
watchItems = watchBody.findAll((n) => n.className === 'hist-item');
ok('home watch rename updates title', watchItems[0].textContent.includes('我的短剧 第一集'));
ok('home watch rename message', watchMsg.textContent.includes('视频名称已修改'));

// 改名（空名称被拒绝）
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[0], '改名').click();
renameInputs = watchBody.findAll((n) => n.className === 'rename-input');
renameInputs[0].value = '   ';
renameInputs[0].emit('input');
const beforeEmptyRename = env.messages.length;
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[0], '保存').click();
ok('home watch empty rename rejected', env.messages.length === beforeEmptyRename && watchMsg.textContent.includes('视频名称不能为空'));
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[0], '取消').click();
ok('home watch rename cancel restores row', watchBody.findAll((n) => n.className === 'rename-input').length === 0
  && watchBody.findAll((n) => n.className === 'hist-item')[0].textContent.includes('我的短剧 第一集'));

// 改名（超长截断到 80 字）
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[0], '改名').click();
renameInputs = watchBody.findAll((n) => n.className === 'rename-input');
renameInputs[0].value = '剧'.repeat(100);
renameInputs[0].emit('input');
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[0], '保存').click();
eq('home watch rename caps length', env.messages[env.messages.length - 1].title.length, 80);

// 删除观看记录
const beforeWatchDelete = env.messages.length;
oneButton(watchBody.findAll((n) => n.className === 'hist-item')[1], '删除').click();
eq('home watch delete posts message', env.messages.length, beforeWatchDelete + 1);
eq('home watch delete payload', env.messages[env.messages.length - 1], { type: 'DELETE_WATCH', id: 'w2' });
eq('home watch delete removes row', watchBody.findAll((n) => n.className === 'hist-item').length, 1);

// 清空观看记录（二次确认）
sandbox.MT.setState({
  watch: [
    { id: 'x1', title: '剧 A', pageUrl: 'https://vidhub1.cc/a', url: '', kind: 'm3u8', domain: 'vidhub1.cc', duration: 0, watchedAt: now },
    { id: 'x2', title: '剧 B', pageUrl: 'https://vidhub1.cc/b', url: '', kind: 'm3u8', domain: 'vidhub1.cc', duration: 0, watchedAt: now }
  ]
});
const beforeWatchClear = env.messages.length;
oneButton(watchActions, '清空').click();
ok('home watch clear needs confirm', buttons(watchActions, '确认清空？').length === 1 && env.messages.length === beforeWatchClear);
oneButton(watchActions, '确认清空？').click();
eq('home watch clear posts message', env.messages[env.messages.length - 1], { type: 'CLEAR_WATCH' });
ok('home watch clear empties list', watchBody.textContent.includes('还没有观看记录'));

// ---- 一键投屏 ----
sandbox.MT.setState({
  history: [
    { id: 'h1', title: '第 1 集', titleEdited: false, url: 'https://cdn.test/a.m3u8?token=1', kind: 'm3u8', domain: 'cdn.test', duration: 65, deviceName: '客厅电视', castAt: now },
    { id: 'h2', title: '', titleEdited: false, url: 'https://cdn.test/b.mp4', kind: 'mp4', domain: '', duration: 0, deviceName: '卧室投影', castAt: now - 86400000 }
  ],
  device: '客厅电视'
});
oneButton(historyBody.findAll((n) => n.className === 'hist-item')[0], '一键投屏').click();
eq('home cast posts message', env.messages[env.messages.length - 1], { type: 'CAST_HISTORY', id: 'h1' });
let busyBtn = historyBody.findAll((n) => n.className === 'hist-item')[0].findAll((n) => n.className === 'cast-btn')[0];
ok('home cast button busy', busyBtn.textContent === '连接中…' && busyBtn.disabled === true);

sandbox.MT.onCastResult('h1', false, '设备离线');
let failedBtn = historyBody.findAll((n) => n.className === 'hist-item')[0].findAll((n) => n.className === 'cast-btn')[0];
ok('home cast failure resets button', failedBtn.textContent === '一键投屏' && failedBtn.disabled === false);
ok('home cast failure message', historyMsg.textContent.includes('设备离线'));

oneButton(historyBody.findAll((n) => n.className === 'hist-item')[0], '一键投屏').click();
sandbox.MT.onCastResult('h1', true, '');
ok('home cast success message', historyMsg.textContent.includes('已发送到设备'));

// ---- 投屏记录改名 ----
oneButton(historyBody.findAll((n) => n.className === 'hist-item')[0], '改名').click();
let castRenameInputs = historyBody.findAll((n) => n.className === 'rename-input');
eq('home cast rename input shown', castRenameInputs.length, 1);
eq('home cast rename input value', castRenameInputs[0].value, '第 1 集');
castRenameInputs[0].value = '我的剧名';
castRenameInputs[0].emit('input');
oneButton(historyBody.findAll((n) => n.className === 'hist-item')[0], '保存').click();
eq('home cast rename payload', env.messages[env.messages.length - 1], { type: 'RENAME_HISTORY', id: 'h1', title: '我的剧名' });
ok('home cast rename updates title', historyBody.findAll((n) => n.className === 'hist-item')[0].textContent.includes('我的剧名'));
ok('home cast rename message', historyMsg.textContent.includes('视频名称已修改'));

// ---- 编辑常用网站 ----
oneButton(sitesActions, '编辑').click();
let rows = sitesBody.findAll((n) => n.className === 'edit-row');
eq('home edit rows', rows.length, 2);
let inputs = rows[0].findAll((n) => n.tagName === 'INPUT');
ok('home edit input values', inputs[0].value === '自定义站点' && inputs[1].value === 'https://example.com/v');
inputs[0].value = '我的视频站';
inputs[0].emit('input');
inputs[1].value = 'https://video.example.org/list';
inputs[1].emit('input');

oneButton(sitesBody, '＋ 添加网站').click();
rows = sitesBody.findAll((n) => n.className === 'edit-row');
eq('home add row', rows.length, 3);
inputs = rows[2].findAll((n) => n.tagName === 'INPUT');
inputs[0].value = '新站点';
inputs[0].emit('input');
inputs[1].value = 'new.example.net';
inputs[1].emit('input');

rows[1].findAll((n) => n.tagName === 'BUTTON')[0].click();
rows = sitesBody.findAll((n) => n.className === 'edit-row');
eq('home delete row', rows.length, 2);

const beforeSave = env.messages.length;
oneButton(sitesActions, '保存').click();
eq('home save posts once', env.messages.length, beforeSave + 1);
eq('home save message type', env.messages[env.messages.length - 1].type, 'SAVE_SITES');
eq('home save payload', env.messages[env.messages.length - 1].sites, [
  { name: '我的视频站', url: 'https://video.example.org/list' },
  { name: '新站点', url: 'https://new.example.net' }
]);
ok('home save exits edit mode', buttons(sitesActions, '编辑').length === 1);
eq('home save renders links', sitesBody.findAll((n) => n.className === 'site').length, 2);
ok('home save message', sitesMsg.textContent.includes('常用网站已保存'));

// 非法地址不提交
oneButton(sitesActions, '编辑').click();
rows = sitesBody.findAll((n) => n.className === 'edit-row');
inputs = rows[0].findAll((n) => n.tagName === 'INPUT');
inputs[1].value = 'javascript:alert(1)';
inputs[1].emit('input');
const beforeInvalid = env.messages.length;
oneButton(sitesActions, '保存').click();
ok('home invalid url rejected', env.messages.length === beforeInvalid && sitesMsg.textContent.includes('格式不正确'));
oneButton(sitesActions, '取消').click();
eq('home cancel edit keeps sites', sitesBody.findAll((n) => n.className === 'site').length, 2);

// 恢复默认并保存：仅保留 VidHub
oneButton(sitesActions, '编辑').click();
oneButton(sitesBody, '恢复默认').click();
eq('home reset rows', sitesBody.findAll((n) => n.className === 'edit-row').length, 1);
oneButton(sitesActions, '保存').click();
const resetMsg = env.messages[env.messages.length - 1];
ok('home reset saves defaults', resetMsg.type === 'SAVE_SITES' && resetMsg.sites.length === 1
  && resetMsg.sites[0].name === 'VidHub' && resetMsg.sites[0].url === 'https://vidhub1.cc/');

// ---- 删除与清空投屏记录 ----
const beforeDelete = env.messages.length;
oneButton(historyBody.findAll((n) => n.className === 'hist-item')[1], '删除').click();
eq('home delete posts message', env.messages.length, beforeDelete + 1);
eq('home delete payload', env.messages[env.messages.length - 1], { type: 'DELETE_HISTORY', id: 'h2' });
eq('home delete removes row', historyBody.findAll((n) => n.className === 'hist-item').length, 1);

sandbox.MT.setState({
  history: [
    { id: 'c1', title: '甲', url: 'https://cdn.test/1.m3u8', kind: 'm3u8', domain: 'cdn.test', duration: 0, deviceName: '', castAt: now },
    { id: 'c2', title: '乙', url: 'https://cdn.test/2.m3u8', kind: 'm3u8', domain: 'cdn.test', duration: 0, deviceName: '', castAt: now }
  ],
  device: ''
});
const beforeClear = env.messages.length;
oneButton(historyActions, '清空').click();
ok('home clear needs confirm', buttons(historyActions, '确认清空？').length === 1 && env.messages.length === beforeClear);
oneButton(historyActions, '确认清空？').click();
eq('home clear posts message', env.messages[env.messages.length - 1], { type: 'CLEAR_HISTORY' });
ok('home clear empties list', historyBody.textContent.includes('还没有投屏记录'));
ok('home setState keeps sites when omitted', sitesBody.findAll((n) => n.className === 'site').length === 1);

// ---- 默认站点与桥消息在首页 / 安卓 / 鸿蒙三处保持一致 ----
const androidMain = fs.readFileSync(path.join(ROOT, 'android/app/src/main/java/com/mediatrace/mobile/MainActivity.java'), 'utf8');
const androidUserData = fs.readFileSync(path.join(ROOT, 'android/app/src/main/java/com/mediatrace/mobile/UserData.java'), 'utf8');
const harmonyIndex = fs.readFileSync(path.join(ROOT, 'harmony/entry/src/main/ets/pages/Index.ets'), 'utf8');
const harmonyUserData = fs.readFileSync(path.join(ROOT, 'harmony/entry/src/main/ets/core/UserData.ets'), 'utf8');
const injectJs = fs.readFileSync(path.join(ANDROID_ASSETS, 'inject.js'), 'utf8');
const defaultSites = [];
const pattern = /\{\s*name:\s*'([^']+)',\s*url:\s*'([^']+)'\s*\}/g;
let siteMatch;
while ((siteMatch = pattern.exec(homeScript)) !== null) defaultSites.push({ name: siteMatch[1], url: siteMatch[2] });
eq('home default sites count', defaultSites.length, 1);
eq('home default site', defaultSites[0], { name: 'VidHub', url: 'https://vidhub1.cc/' });
for (const site of defaultSites) {
  ok('android default site ' + site.url, androidUserData.includes('new FavoriteSite("' + site.name + '", "' + site.url + '")'));
  ok('harmony default site ' + site.url, harmonyUserData.includes("new FavoriteSite('" + site.name + "', '" + site.url + "')"));
}
for (const type of ['SAVE_SITES', 'CAST_HISTORY', 'DELETE_HISTORY', 'CLEAR_HISTORY', 'RENAME_HISTORY',
  'OPEN_WATCH', 'RENAME_WATCH', 'DELETE_WATCH', 'CLEAR_WATCH', 'PAGE_TITLE', 'VIDEO_PLAYING']) {
  ok('android handles ' + type, androidMain.includes('"' + type + '"'));
  ok('harmony handles ' + type, harmonyIndex.includes("'" + type + "'"));
}
for (const type of ['SAVE_SITES', 'CAST_HISTORY', 'DELETE_HISTORY', 'CLEAR_HISTORY', 'RENAME_HISTORY',
  'OPEN_WATCH', 'RENAME_WATCH', 'DELETE_WATCH', 'CLEAR_WATCH']) {
  ok('home posts ' + type, homeScript.includes("type: '" + type + "'"));
}
ok('inject posts PAGE_TITLE', injectJs.includes('type: "PAGE_TITLE"'));
ok('inject posts VIDEO_PLAYING', injectJs.includes('type: "VIDEO_PLAYING"'));
ok('android pushes home state', androidMain.includes('window.MT && window.MT.setState'));
ok('harmony pushes home state', harmonyIndex.includes('window.MT && window.MT.setState'));
ok('android cast result callback', androidMain.includes('window.MT && window.MT.onCastResult'));
ok('harmony cast result callback', harmonyIndex.includes('window.MT && window.MT.onCastResult'));
ok('android records cast history', androidMain.includes('UserData.recordCast(castHistory, record)'));
ok('harmony records cast history', harmonyIndex.includes('UserData.recordCast(this.castHistory, record)'));
ok('android records watch history', androidMain.includes('UserData.recordWatch(watchHistory, record)'));
ok('harmony records watch history', harmonyIndex.includes('UserData.recordWatch(this.watchHistory, record)'));
ok('android renames cast record', androidMain.includes('UserData.renameCast('));
ok('harmony renames cast record', harmonyIndex.includes('UserData.renameCast('));
ok('android renames watch record', androidMain.includes('UserData.renameWatch('));
ok('harmony renames watch record', harmonyIndex.includes('UserData.renameWatch('));

// ---- 网页视频全屏：安卓 WebChromeClient 回调与鸿蒙 ArkWeb 全屏事件 ----
const androidLayout = fs.readFileSync(path.join(ROOT, 'android/app/src/main/res/layout/activity_main.xml'), 'utf8');
ok('android overrides onShowCustomView', androidMain.includes('public void onShowCustomView(View view, CustomViewCallback callback)'));
ok('android overrides onHideCustomView', androidMain.includes('public void onHideCustomView()'));
ok('android has fullscreen container', androidLayout.includes('android:id="@+id/fullscreen_container"'));
ok('android back exits fullscreen', androidMain.includes('if (fullscreenView != null) { exitFullscreen(); return; }'));
ok('harmony listens fullscreen enter', harmonyIndex.includes('.onFullScreenEnter((event) => {'));
ok('harmony listens fullscreen exit', harmonyIndex.includes('.onFullScreenExit(() => {'));
ok('harmony exits fullscreen via handler', harmonyIndex.includes('handler.exitFullScreen()'));
ok('harmony hides bars in fullscreen', harmonyIndex.includes('this.isFullScreen ? Visibility.None : Visibility.Visible'));

console.log('home tests: passed=' + passed + (process.exitCode ? ' (with failures)' : ' failed=0'));
