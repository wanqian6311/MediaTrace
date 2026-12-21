// 鸿蒙核心模块（MediaCore / DlnaCore / MediaStore）行为测试。
// 由 run_tests.sh 先把 entry/src/main/ets/core/*.ets 复制为 TypeScript 并用 tsc 编译到 build/out。
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const { MediaCore } = require('./build/out/MediaCore');
const { DlnaCore } = require('./build/out/DlnaCore');
const { MediaStore, DashEntry } = require('./build/out/MediaStore');
const { AdBlocker } = require('./build/out/AdBlocker');
const { UserData, FavoriteSite, CastRecord, WatchRecord } = require('./build/out/UserData');
let passed = 0;
function eq(name, actual, expected) {
  try { assert.deepStrictEqual(actual, expected); passed++; }
  catch (e) { console.log('FAIL ' + name + ': expected', JSON.stringify(expected), 'got', JSON.stringify(actual)); process.exitCode = 1; }
}
function ok(name, cond) { if (cond) passed++; else { console.log('FAIL ' + name); process.exitCode = 1; } }

// ---- MediaCore ----
eq('classify mp4', MediaCore.classifyUrl('https://cdn.test/video.MP4?token=x', ''), 'mp4');
eq('classify douyin mime', MediaCore.classifyUrl('https://v26-web.douyinvod.com/media-video-avc1/?mime_type=video_mp4', ''), 'mp4');
eq('classify douyin play', MediaCore.classifyUrl('https://www.douyin.com/aweme/v1/play/?video_id=test', ''), 'mp4');
eq('classify m3u8 mime', MediaCore.classifyUrl('https://cdn.test/play?id=1', 'application/vnd.apple.mpegurl'), 'm3u8');
eq('classify ts', MediaCore.classifyUrl('https://cdn.test/live/03_video.ts?token=x', ''), 'stream');
eq('classify flv', MediaCore.classifyUrl('https://live.test/channel.flv?token=x', ''), 'flv');
eq('classify m4s', MediaCore.classifyUrl('https://xy.bilivideo.com/video.m4s?deadline=1', 'video/mp4'), 'm4s');
eq('classify youtube', MediaCore.classifyUrl('https://rr1.googlevideo.com/videoplayback?itag=18&mime=video%2Fmp4', ''), 'youtube');
eq('classify image', MediaCore.classifyUrl('https://cdn.test/image.jpg', 'image/jpeg'), null);
eq('yt muxed', MediaCore.inferYouTubeTrack('https://rr.googlevideo.com/videoplayback?itag=18&mime=video%2Fmp4'), 'muxed');
eq('yt video', MediaCore.inferYouTubeTrack('https://rr.googlevideo.com/videoplayback?itag=137&mime=video%2Fmp4'), 'video');
eq('yt audio', MediaCore.inferYouTubeTrack('https://rr.googlevideo.com/videoplayback?itag=140&mime=audio%2Fmp4'), 'audio');
const yt1 = 'https://rr1.googlevideo.com/videoplayback?id=asset&itag=137&range=0-999&rn=1&rbuf=0&expire=1&sig=signed&n=throttled';
const yt2 = 'https://rr1.googlevideo.com/videoplayback?id=asset&itag=137&range=1000-1999&rn=2&rbuf=12&expire=1&sig=signed&n=throttled';
ok('yt normalized', !MediaCore.normalizeYouTubePlaybackUrl(yt1).includes('range=') && MediaCore.normalizeYouTubePlaybackUrl(yt1).includes('sig=signed'));
eq('yt key equal', MediaCore.youtubePlaybackKey(yt1), MediaCore.youtubePlaybackKey(yt2));
eq('douyin video', MediaCore.inferDouyinMp4Track('https://v11-weba.douyinvod.com/path/media-video-avc1/?mime_type=video_mp4', ''), 'video');
eq('douyin audio', MediaCore.inferDouyinMp4Track('https://v11-weba.douyinvod.com/path/media-audio-und-mp4a/?mime_type=video_mp4', ''), 'audio');
eq('m4s 30280', MediaCore.inferM4sTrack('https://xy.bilivideo.com/upgcxcode/16/23/39212942316/39212942316-1-30280.m4s?token=x', 'video/mp4'), 'audio');
const seg = 'https://ltscsysw.gtimg.com/signed/svp_50112/path/video.f322062.1.ts?index=5&start=42875&end=52666&brs=2942764&bre=3656599&ver=4&token=secret';
eq('tencent infer', MediaCore.inferTencentM3u8(seg, false), 'https://ltscsysw.gtimg.com/signed/svp_50112/path/video.f322062.ts.m3u8?ver=4');
ok('tencent svp', MediaCore.isTencentSvpSegment(seg));
eq('tencent other', MediaCore.inferTencentM3u8('https://other.test/video.f322062.1.ts?ver=4', false), null);
eq('tencent alternate page', MediaCore.inferTencentM3u8('https://cdn.example/video.f322062.5.ts?index=5&start=42875&ver=4&token=secret', true), 'https://cdn.example/video.f322062.ts.m3u8?ver=4');
eq('tencent numbered', MediaCore.inferTencentM3u8('https://cdn.example/B_signed/svp_50112/path/016_gzc_asset.f322062.1.ts?index=1&start=0&ver=4&token=secret', true), 'https://cdn.example/B_signed/svp_50112/path/gzc_asset.f322062.ts.m3u8?ver=4');
eq('tencent group', MediaCore.tencentVideoGroupKey('https://ltsbdy.gtimg.com/B_same/svp_50112/a/video.f1.ts.m3u8?ver=4', false), MediaCore.tencentVideoGroupKey('https://ltsbdy.gtimg.com/B_same/svp_50112/b/video.f2.ts.m3u8?ver=4', false));
const pa = 'https://hash.v.smtcdns.com/moviets.tc.qq.com/proxy-token/B_same/svp_50112/path/016_gzc_video.f1.ts.m3u8?ver=4';
const pb = 'https://hash.v.smtcdns.com/moviets.tc.qq.com/proxy-token/B_same/svp_50112/path/015_gzc_video.f1.ts.m3u8?ver=4';
eq('tencent proxy', MediaCore.tencentVideoGroupKey(pa, true), MediaCore.tencentVideoGroupKey(pb, true));
eq('youku vid', MediaCore.youkuVideoId('https://pl-ali.youku.com/playlist/m3u8?vid=XNTk3MzA5NzgzMg%3D%3D&type=cmfv4hd&ups_key=a'), 'XNTk3MzA5NzgzMg');
eq('youku group', MediaCore.youkuPlaylistGroupKey('https://pl-ali.youku.com/playlist/m3u8?vid=XNTk3MzA5NzgzMg%3D%3D&type=cmfv4hd&ups_key=a'), MediaCore.youkuPlaylistGroupKey('http://valipl.example/track/audio.m3u8?vid=XNTk3MzA5NzgzMg%3D%3D&vkey=b'));
const p1 = MediaCore.parseM3u8('#EXTM3U\n#EXTINF:4.25,\na.ts\n#EXTINF:5.75,\nb.ts\n#EXT-X-ENDLIST', 'https://cdn.test/master.m3u8');
eq('m3u8 duration', p1.duration, 10); eq('m3u8 segments', p1.segments, ['https://cdn.test/a.ts', 'https://cdn.test/b.ts']); ok('m3u8 vod', p1.hasEndList && p1.isMediaPlaylist);
const p2 = MediaCore.parseM3u8('#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXT-X-MAP:URI="init.m4s"\n#EXTINF:1.00,\n518629601.m4s', 'https://live.test/index.m3u8');
eq('live segs', p2.segments, ['https://live.test/init.m4s', 'https://live.test/518629601.m4s']); ok('live flag', !p2.hasEndList && p2.isMediaPlaylist);
const p3 = MediaCore.parseM3u8('#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,URI="audio/a.m3u8",GROUP-ID="aac"\n#EXT-X-STREAM-INF:BANDWIDTH=1,AUDIO="aac"\nvideo/v.m3u8', 'https://pl.test/playlist/master.m3u8');
eq('master variants', p3.variants, ['https://pl.test/playlist/audio/a.m3u8', 'https://pl.test/playlist/video/v.m3u8']); ok('master not media', !p3.isMediaPlaylist);
eq('media root', MediaCore.mediaRootKey('https://cdn.test/c1/video/master.m3u8?token=1'), 'media-root:https://cdn.test/c1');
eq('segment end', MediaCore.segmentEndSeconds('https://cdn.test/live/04_video.ts?index=4&start=48000&end=62000&token=b'), 62);
eq('format 65', MediaCore.formatDuration(65), '1:05'); eq('format 3661', MediaCore.formatDuration(3661), '1:01:01'); eq('format null', MediaCore.formatDuration(null), '未知');

// FLV
const name = Buffer.from('onMetaData'); const key = Buffer.from('duration');
const data = Buffer.alloc(1 + 2 + name.length + 1 + 4 + 2 + key.length + 1 + 8 + 3); let p = 0;
data[p++] = 2; data.writeUInt16BE(name.length, p); p += 2; name.copy(data, p); p += name.length;
data[p++] = 8; data.writeUInt32BE(1, p); p += 4; data.writeUInt16BE(key.length, p); p += 2; key.copy(data, p); p += key.length;
data[p++] = 0; data.writeDoubleBE(125.5, p); p += 8; data[p++] = 0; data[p++] = 0; data[p++] = 9;
const flv = Buffer.alloc(9 + 4 + 11 + data.length + 4); flv.write('FLV', 0); flv[3] = 1; flv[4] = 5; flv.writeUInt32BE(9, 5);
const tag = 13; flv[tag] = 18; flv[tag + 1] = data.length >> 16; flv[tag + 2] = (data.length >> 8) & 255; flv[tag + 3] = data.length & 255; data.copy(flv, tag + 11);
const meta = MediaCore.parseFlvMetadata(new Uint8Array(flv));
ok('flv meta', meta !== null && meta.get('duration') === 125.5);

// MP4
const ftyp = Buffer.alloc(16); ftyp.writeUInt32BE(16, 0); ftyp.write('ftyp', 4); ftyp.write('isom', 8);
const mvhd = Buffer.alloc(108); mvhd.writeUInt32BE(108, 0); mvhd.write('mvhd', 4); mvhd.writeUInt32BE(1000, 8 + 12); mvhd.writeUInt32BE(125000, 8 + 16);
const moov = Buffer.alloc(8); moov.writeUInt32BE(8 + mvhd.length, 0); moov.write('moov', 4);
const mp4 = Buffer.concat([ftyp, moov, mvhd]);
eq('mp4 duration', MediaCore.findMp4Duration(new Uint8Array(mp4)), 125);

// ---- DlnaCore ----
const headers = new Map([['Referer', 'https://site.test/'], ['Cookie', 'sid=a&b'], ['Accept', 'ignored']]);
const didl = DlnaCore.buildDidlLite('https://cdn.test/v.m3u8?a=1&b=2', 'm3u8', 'cdn.test', headers);
ok('didl headers', didl.includes('xmlns:mt="urn:mediatrace:metadata:1"') && didl.includes('<mt:Header name="Referer">https://site.test/</mt:Header>') && didl.includes('sid=a&amp;b') && !didl.includes('Accept'));
const env = DlnaCore.buildSetUriEnvelope('https://cdn.test/v.mp4?a=1&b=2', '', 'mp4', 'cdn.test', null);
ok('envelope escape', env.includes('CurrentURI>https://cdn.test/v.mp4?a=1&amp;b=2') && env.includes('&lt;DIDL-Lite'));
const dual = DlnaCore.buildSetUriEnvelope('https://cdn.test/video.m4s?a=1&b=2', 'https://cdn.test/audio.m4s?a=3&b=4', 'm4s', 'cdn.test', null);
ok('dual audio', dual.includes('<CurrentURI>https://cdn.test/video.m4s?a=1&amp;b=2</CurrentURI><CurrentAudioURI>https://cdn.test/audio.m4s?a=3&amp;b=4</CurrentAudioURI>'));
eq('dlna time', DlnaCore.formatDlnaTime(3723.9), '01:02:03');
ok('seek', DlnaCore.buildSeekEnvelope(3723.9).includes('<Unit>REL_TIME</Unit><Target>01:02:03</Target>'));
const norm = DlnaCore.normalizeHeaders(new Map([['origin', 'x'], ['Range', 'bytes=0-1'], ['authorization', 'Bearer x'], ['user-agent', 'UA']]));
ok('normalize', norm.get('Origin') === 'x' && norm.get('Authorization') === 'Bearer x' && !norm.has('Range') && norm.size === 3);
const mgtv = DlnaCore.playbackHeadersForPage('https://www.mgtv.com/b/894696/24537154.html?_source_=D', null);
ok('mgtv headers', mgtv.get('Referer') === 'https://www.mgtv.com/' && mgtv.get('Origin') === 'https://www.mgtv.com');
const bili = DlnaCore.playbackHeadersForPage('https://www.bilibili.com/video/BV1bB3Q6tEhE/', new Map([['user-agent', 'Safari']]));
ok('bili headers', bili.get('Referer') === 'https://www.bilibili.com/' && bili.get('User-Agent') === 'Safari');
const desc = '<?xml version="1.0"?><root><URLBase>http://192.168.0.112:9030/</URLBase><device><friendlyName>客厅播放器</friendlyName><UDN>uuid:renderer-1</UDN><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/upnp/control/AVTransport</controlURL></service></serviceList></device></root>';
const d1 = DlnaCore.parseDlnaDescription(desc, 'http://192.168.0.112:9030/description.xml');
ok('desc basic', d1.id === 'uuid:renderer-1' && d1.name === '客厅播放器' && d1.controlURL === 'http://192.168.0.112:9030/upnp/control/AVTransport' && d1.host === '192.168.0.112:9030');
const lebo = '<?xml version="1.0"?><root><device><friendlyName>乐播投屏</friendlyName><UDN>uuid:lebo-renderer</UDN><serviceList><service><serviceId>urn:upnp-org:serviceId:AVTransport</serviceId><controlURL>service/avtransport/control</controlURL></service></serviceList></device></root>';
const d2 = DlnaCore.parseDlnaDescription(lebo, 'http://192.168.0.88:15000/dlna/renderer');
ok('desc lebo', d2.id === 'uuid:lebo-renderer' && d2.controlURL === 'http://192.168.0.88:15000/dlna/service/avtransport/control');
const fallback = '<root><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>乐播兼容接收器</friendlyName><serviceList><service><controlURL>/lebo/control</controlURL></service></serviceList></device></root>';
eq('renderer fallback', DlnaCore.parseDlnaDescription(fallback, 'http://192.168.0.90:18000/rootDesc').controlURL, 'http://192.168.0.90:18000/lebo/control');
let threw = false; try { DlnaCore.parseDlnaDescription(fallback.replace('MediaRenderer', 'MediaServer'), 'http://192.168.0.90:18000/rootDesc'); } catch (e) { threw = String(e.message).includes('没有可确定的 AVTransport'); }
ok('non-renderer throws', threw);
const pos = DlnaCore.parsePositionInfo('<s:Envelope><s:Body><u:GetPositionInfoResponse><TrackDuration>00:45:30</TrackDuration><RelTime>00:01:23.500</RelTime></u:GetPositionInfoResponse></s:Body></s:Envelope>');
ok('position', Math.abs(pos[0] - 83.5) < 0.001 && Math.abs(pos[1] - 2730) < 0.001);

// ---- AdBlocker ----
const filterText = '! comment\n[Adblock Plus 2.0]\n||ads.example.com^\n||tracker.test^\n@@||tracker.test/allow^\n/banner/*\n||cdn.test^$third-party\n||first.test^$~third-party\n##.ad-box\nwww.example.com##.sponsor\nwww.example.com#@#.keep\nwww.example.com##+js(alert)\n';
const blocker = AdBlocker.parse(filterText);
eq('adblock domain block', blocker.shouldBlock('https://ads.example.com/a.js', 'https://www.example.com/'), true);
eq('adblock subdomain block', blocker.shouldBlock('https://img.ads.example.com/a.js', 'https://www.example.com/'), true);
eq('adblock unrelated allowed', blocker.shouldBlock('https://www.example.com/app.js', 'https://www.example.com/'), false);
eq('adblock suffix trap', blocker.shouldBlock('https://notads.example.com.evil.test/a.js', 'https://www.example.com/'), false);
eq('adblock exception domain path', blocker.shouldBlock('https://tracker.test/allow/x.js', 'https://www.example.com/'), false);
eq('adblock exception path only', blocker.shouldBlock('https://tracker.test/other.js', 'https://www.example.com/'), true);
eq('adblock wildcard pattern', blocker.shouldBlock('https://img.example.com/banner/1.png', 'https://www.example.com/'), true);
eq('adblock third-party only same site', blocker.shouldBlock('https://cdn.test/a.js', 'https://www.cdn.test/'), false);
eq('adblock third-party only cross site', blocker.shouldBlock('https://cdn.test/a.js', 'https://www.example.com/'), true);
eq('adblock first-party only cross site', blocker.shouldBlock('https://first.test/a.js', 'https://www.example.com/'), false);
eq('adblock first-party only same site', blocker.shouldBlock('https://first.test/a.js', 'https://m.first.test/'), true);
eq('adblock non-http ignored', blocker.shouldBlock('data:image/png;base64,xx', 'https://www.example.com/'), false);
eq('adblock rule count', blocker.ruleCount(), 8);
const sels = blocker.cosmeticSelectors('https://www.example.com/watch');
ok('adblock global cosmetic', sels.includes('.ad-box'));
ok('adblock host cosmetic', sels.includes('.sponsor'));
ok('adblock cosmetic exception and scriptlet skipped', !sels.includes('.keep') && !blocker.cosmeticSelectors('https://other.test/').includes('.sponsor'));
const script = blocker.cosmeticScript('https://www.example.com/watch');
ok('adblock script content', script.includes('__mediatraceAdBlock') && script.includes('.ad-box{display:none!important}')
  && script.includes('MutationObserver') && script.includes("display','none','important'"));
eq('adblock script empty without cosmetic rules', AdBlocker.parse('||ads.example.com^\n').cosmeticScript('https://www.example.com/'), '');

// 在模拟 DOM 中执行生成脚本：写入样式表、隐藏已有元素、重复注入被守卫拦截
const appended = [];
const hidden = [];
const mkEl = (sel) => ({ style: { setProperty: (k, v) => hidden.push(k + '=' + v) }, matches: (s) => s.split(',').includes(sel), querySelectorAll: () => [] });
const fakeEls = [mkEl('.ad-box'), mkEl('.sponsor')];
const sb = {
  document: {
    head: { appendChild: (el) => appended.push(el) },
    documentElement: { appendChild: () => {} },
    createElement: () => ({ id: '', textContent: '' }),
    querySelectorAll: () => fakeEls
  },
  MutationObserver: class { observe() {} }
};
sb.globalThis = sb;
vm.createContext(sb);
vm.runInContext(script, sb);
ok('adblock script appends style', appended.length === 1 && appended[0].textContent.includes('.ad-box{display:none!important}') && appended[0].textContent.includes('.sponsor{display:none!important}'));
ok('adblock script hides matching elements', hidden.length === 2 && hidden[0] === 'display=none' && hidden[1] === 'display=none');
vm.runInContext(script, sb);
ok('adblock script re-injection guarded', appended.length === 1);

// 内置规则文件
const bundled = fs.readFileSync(path.join(__dirname, '../entry/src/main/resources/rawfile/adblock.txt'), 'utf8');
const builtIn = AdBlocker.parse(bundled);
ok('adblock bundled parsed', builtIn.ruleCount() > 100);
eq('adblock bundled doubleclick', builtIn.shouldBlock('https://googleads.g.doubleclick.net/pagead/js/adsbygoogle.js', 'https://www.example.com/'), true);
eq('adblock bundled baidu ad', builtIn.shouldBlock('https://pos.baidu.com/xx?type=1', 'https://www.example.com/'), true);
eq('adblock bundled gdt', builtIn.shouldBlock('https://mi.gdt.qq.com/gdt_mview.fcg', 'https://www.example.com/'), true);
ok('adblock bundled media not blocked', !builtIn.shouldBlock('https://upos-sz-mirror.bilivideo.com/upgcxcode/a.m4s?token=1', 'https://www.bilibili.com/')
  && !builtIn.shouldBlock('https://cdn.example.com/movie.mp4', 'https://www.example.com/'));
const ytSelectors = builtIn.cosmeticSelectors('https://www.youtube.com/watch?v=1');
ok('adblock bundled youtube cosmetic', ytSelectors.includes('.ytp-ad-module') && ytSelectors.includes('.adsbygoogle'));
ok('adblock bundled cosmetic host isolation', !builtIn.cosmeticSelectors('https://www.example.com/').includes('.ytp-ad-module'));
ok('adblock bundled empty page', builtIn.cosmeticScript('').includes('.adsbygoogle'));

// ---- UserData（常用网站与投屏记录） ----
const defaults = UserData.defaultSites();
eq('sites default count', defaults.length, 1);
ok('sites default first', defaults[0].name === 'VidHub' && defaults[0].url === 'https://vidhub1.cc/');
const homeHtml = fs.readFileSync(path.join(__dirname, '../entry/src/main/resources/rawfile/home.html'), 'utf8');
ok('sites default matches home.html', defaults.every((s) => homeHtml.includes("'" + s.url + "'") && homeHtml.includes("'" + s.name + "'")));
const oldDefaultSites = [
  new FavoriteSite('哔哩哔哩', 'https://www.bilibili.com/'),
  new FavoriteSite('腾讯视频', 'https://v.qq.com/'),
  new FavoriteSite('芒果 TV', 'https://www.mgtv.com/'),
  new FavoriteSite('优酷', 'https://www.youku.com/'),
  new FavoriteSite('抖音', 'https://www.douyin.com/'),
  new FavoriteSite('YouTube', 'https://m.youtube.com/')
];
ok('sites legacy default old list', UserData.isLegacyDefaultSites(oldDefaultSites));
ok('sites legacy default custom list not legacy', !UserData.isLegacyDefaultSites(oldDefaultSites.concat([new FavoriteSite('VidHub', 'https://vidhub1.cc/')])));
ok('sites legacy default new default not legacy', !UserData.isLegacyDefaultSites(defaults));
eq('site url add https', UserData.normalizeSiteUrl('bilibili.com'), 'https://bilibili.com');
eq('site url trim', UserData.normalizeSiteUrl('  https://v.qq.com/  '), 'https://v.qq.com/');
eq('site url protocol relative', UserData.normalizeSiteUrl('//example.com/a'), 'https://example.com/a');
eq('site url localhost', UserData.normalizeSiteUrl('localhost:8080/x'), 'https://localhost:8080/x');
eq('site url keep http', UserData.normalizeSiteUrl('http://192.168.1.2:8080/'), 'http://192.168.1.2:8080/');
eq('site url reject javascript', UserData.normalizeSiteUrl('javascript:alert(1)'), null);
eq('site url reject ftp', UserData.normalizeSiteUrl('ftp://example.com/a'), null);
eq('site url reject spaces', UserData.normalizeSiteUrl('not a url'), null);
eq('site url reject bare word', UserData.normalizeSiteUrl('hello'), null);
eq('site url reject empty', UserData.normalizeSiteUrl('   '), null);
eq('site url reject missing host', UserData.normalizeSiteUrl('https://'), null);
eq('site host strips www', UserData.hostOf('https://www.bilibili.com/video/1'), 'bilibili.com');
eq('site host invalid', UserData.hostOf('not-a-url'), '');

const rawSites = [
  new FavoriteSite('  我的B站  ', 'www.bilibili.com'),
  new FavoriteSite('', 'https://www.example.com/path'),
  new FavoriteSite('重复站点', 'https://www.bilibili.com'),
  new FavoriteSite('坏链接', 'javascript:alert(1)'),
  new FavoriteSite('', 'v.qq.com'),
  new FavoriteSite('站'.repeat(50), 'https://long.test/')
];
const normalizedSites = UserData.normalizeSites(rawSites);
eq('sites normalize size', normalizedSites.length, 4);
ok('sites normalize trims name', normalizedSites[0].name === '我的B站' && normalizedSites[0].url === 'https://www.bilibili.com');
eq('sites normalize default name from host', normalizedSites[1].name, 'example.com');
ok('sites normalize empty name', normalizedSites[2].name === 'v.qq.com' && normalizedSites[2].url === 'https://v.qq.com');
eq('sites normalize name length', normalizedSites[3].name.length, 40);
const manySites = [];
for (let i = 0; i < 35; i++) manySites.push(new FavoriteSite('站点' + i, 'https://site' + i + '.test/'));
eq('sites cap 30', UserData.normalizeSites(manySites).length, 30);
eq('sites empty ok', UserData.normalizeSites([]).length, 0);

const rec1 = new CastRecord();
rec1.url = 'https://cdn.test/a.m3u8?token=1';
rec1.kind = 'm3u8';
rec1.duration = 120.5;
rec1.deviceName = '客厅电视';
rec1.castAt = 1000;
rec1.headers.set('Referer', 'https://www.bilibili.com/');
let history = UserData.recordCast([], rec1);
eq('history record added', history.length, 1);
ok('history record id', history[0].id === UserData.recordId(rec1.url) && history[0].id.length > 0);
eq('history domain fallback', history[0].domain, 'cdn.test');
ok('history duration kept', history[0].duration === 120.5);
eq('history header kept', history[0].headers.get('Referer'), 'https://www.bilibili.com/');

const rec2 = new CastRecord();
rec2.url = 'https://cdn.test/b.mp4';
rec2.kind = 'mp4';
rec2.deviceName = '卧室投影';
rec2.castAt = 2000;
history = UserData.recordCast(history, rec2);
ok('history newest first', history.length === 2 && history[0].url === rec2.url);

const rec3 = new CastRecord();
rec3.url = rec1.url;
rec3.kind = 'm3u8';
rec3.deviceName = '卧室投影';
rec3.castAt = 3000;
history = UserData.recordCast(history, rec3);
ok('history dedupe moves to front', history.length === 2 && history[0].url === rec1.url && history[0].castAt === 3000 && history[0].deviceName === '卧室投影');
ok('history old record removed', history[1].url === rec2.url);
eq('history empty url ignored', UserData.recordCast(history, new CastRecord()).length, 2);
ok('history find', UserData.findRecord(history, UserData.recordId(rec1.url)) !== null && UserData.findRecord(history, 'missing') === null);
const removedRecords = UserData.removeRecord(history, UserData.recordId(rec1.url));
ok('history remove', removedRecords.length === 1 && removedRecords[0].url === rec2.url);
ok('history record id stable', UserData.recordId(rec1.url) === UserData.recordId('' + rec1.url));
ok('history record id differs', UserData.recordId(rec1.url) !== UserData.recordId(rec2.url));

const manyRecords = [];
for (let i = 0; i < 35; i++) {
  const r = new CastRecord();
  r.url = 'https://cdn.test/v' + i + '.mp4';
  r.kind = 'mp4';
  manyRecords.push(r);
}
const cappedHistory = UserData.normalizeHistory(manyRecords);
ok('history cap 30', cappedHistory.length === 30 && cappedHistory[0].url === 'https://cdn.test/v0.mp4');
eq('history normalize skips empty', UserData.normalizeHistory([new CastRecord()]).length, 0);
const dupA = new CastRecord(); dupA.url = rec1.url; dupA.deviceName = 'A';
const dupB = new CastRecord(); dupB.url = rec1.url; dupB.deviceName = 'B';
const dedupedHistory = UserData.normalizeHistory([dupA, dupB]);
ok('history normalize dedupe', dedupedHistory.length === 1 && dedupedHistory[0].deviceName === 'A');

// ---- 视频名称（投屏记录） ----
const titled = new CastRecord();
titled.url = 'https://cdn.test/title.m3u8';
titled.kind = 'm3u8';
titled.title = '  短剧 第 1 集  ';
const titledHistory = UserData.recordCast([], titled);
ok('history title trimmed', titledHistory[0].title === '短剧 第 1 集' && titledHistory[0].titleEdited === false);
const untitled = new CastRecord();
untitled.url = 'https://cdn.test/no-title.mp4';
untitled.kind = 'mp4';
eq('history title fallback domain', UserData.recordCast([], untitled)[0].title, 'cdn.test');
eq('history title capped', UserData.normalizeTitle('剧'.repeat(100), '').length, 80);
eq('history title blank fallback', UserData.normalizeTitle('   ', ''), '未命名视频');
const renamedCast = UserData.renameCast(titledHistory, titledHistory[0].id, '  我的剧名  ');
ok('history rename sets title', renamedCast[0].title === '我的剧名' && renamedCast[0].titleEdited === true);
eq('history rename keeps others', UserData.renameCast(titledHistory, 'missing', 'X')[0].title, '短剧 第 1 集');
eq('history rename empty falls back', UserData.renameCast(titledHistory, titledHistory[0].id, '   ')[0].title, '短剧 第 1 集');
const recast = new CastRecord();
recast.url = titled.url;
recast.kind = 'm3u8';
recast.title = '自动标题';
const afterRecast = UserData.recordCast(renamedCast, recast);
ok('history recast keeps edited title', afterRecast[0].title === '我的剧名' && afterRecast[0].titleEdited === true);
const afterAutoRecast = UserData.recordCast(titledHistory, recast);
ok('history recast updates auto title', afterAutoRecast[0].title === '自动标题' && afterAutoRecast[0].titleEdited === false);

// ---- 观看记录（WatchRecord） ----
const watch1 = new WatchRecord();
watch1.pageUrl = 'https://vidhub1.cc/v/1';
watch1.title = '短剧 第 1 集';
watch1.url = 'https://cdn.test/1.m3u8';
watch1.kind = 'm3u8';
watch1.duration = 125;
watch1.watchedAt = 5000;
let watchHistory = UserData.recordWatch([], watch1);
eq('watch record added', watchHistory.length, 1);
ok('watch record id from page url', watchHistory[0].id === UserData.recordId(watch1.pageUrl));
eq('watch record domain fallback', watchHistory[0].domain, 'vidhub1.cc');
eq('watch record title kept', watchHistory[0].title, '短剧 第 1 集');
const watch2 = new WatchRecord();
watch2.pageUrl = 'https://vidhub1.cc/v/2';
watch2.title = '短剧 第 2 集';
watch2.watchedAt = 6000;
watchHistory = UserData.recordWatch(watchHistory, watch2);
ok('watch newest first', watchHistory.length === 2 && watchHistory[0].pageUrl === 'https://vidhub1.cc/v/2');
const watchAgain = new WatchRecord();
watchAgain.pageUrl = watch1.pageUrl;
watchAgain.title = '短剧 第 1 集（新标题）';
watchAgain.watchedAt = 7000;
watchHistory = UserData.recordWatch(watchHistory, watchAgain);
ok('watch dedupe moves to front', watchHistory.length === 2 && watchHistory[0].pageUrl === watch1.pageUrl
  && watchHistory[0].watchedAt === 7000 && watchHistory[0].title === '短剧 第 1 集（新标题）');
const renamedWatch = UserData.renameWatch(watchHistory, watchHistory[0].id, '  我改的名字 ');
ok('watch rename sets title', renamedWatch[0].title === '我改的名字' && renamedWatch[0].titleEdited === true);
const watchRecast = new WatchRecord();
watchRecast.pageUrl = watch1.pageUrl;
watchRecast.title = '自动标题';
watchRecast.watchedAt = 8000;
const afterWatchRecast = UserData.recordWatch(renamedWatch, watchRecast);
ok('watch recast keeps edited title', afterWatchRecast[0].title === '我改的名字' && afterWatchRecast[0].titleEdited === true
  && afterWatchRecast[0].watchedAt === 8000);
const untitledWatch = new WatchRecord();
untitledWatch.pageUrl = watch1.pageUrl;
eq('watch title fallback domain', UserData.recordWatch([], untitledWatch)[0].title, 'vidhub1.cc');
eq('watch empty ignored', UserData.recordWatch(watchHistory, new WatchRecord()).length, 2);
ok('watch find', UserData.findWatch(watchHistory, UserData.recordId(watch1.pageUrl)) !== null && UserData.findWatch(watchHistory, 'missing') === null);
const removedWatch = UserData.removeWatch(watchHistory, UserData.recordId(watch1.pageUrl));
ok('watch remove', removedWatch.length === 1 && removedWatch[0].pageUrl === 'https://vidhub1.cc/v/2');
const manyWatch = [];
for (let i = 0; i < 35; i++) {
  const w = new WatchRecord();
  w.pageUrl = 'https://vidhub1.cc/v/' + i;
  w.title = '剧 ' + i;
  manyWatch.push(w);
}
const cappedWatch = UserData.normalizeWatchHistory(manyWatch);
ok('watch cap 30', cappedWatch.length === 30 && cappedWatch[0].pageUrl === 'https://vidhub1.cc/v/0');
eq('watch normalize skips empty', UserData.normalizeWatchHistory([new WatchRecord()]).length, 0);
const dupWatchA = new WatchRecord(); dupWatchA.pageUrl = watch1.pageUrl; dupWatchA.title = 'A';
const dupWatchB = new WatchRecord(); dupWatchB.pageUrl = watch1.pageUrl; dupWatchB.title = 'B';
const dedupedWatch = UserData.normalizeWatchHistory([dupWatchA, dupWatchB]);
ok('watch normalize dedupe', dedupedWatch.length === 1 && dedupedWatch[0].title === 'A');

// ---- MediaStore ----
const store = new MediaStore(() => {});
store.setPage('https://www.example.com/watch/1');
store.addCandidate('https://cdn.test/live/03_video.ts?index=3&start=0&end=4000', '', 'network', null);
store.addCandidate('https://cdn.test/live/04_video.ts?index=4&start=4000&end=8000', '', 'network', null);
eq('stream grouped', store.size(), 1);
eq('stream count', store.snapshot()[0].segmentCount, 2);
eq('stream duration', store.snapshot()[0].duration, 8);
store.addCandidate('https://cdn.test/live/index.m3u8?token=1', '', 'network', null);
eq('hls supersedes', store.size(), 1); eq('hls kind', store.snapshot()[0].kind, 'm3u8');
store.addCandidate('https://cdn.test/live/05_video.ts?index=5&start=8000&end=12000', '', 'network', null);
eq('hls suppresses later', store.size(), 1);
store.clearWithSuppress(); eq('cleared', store.size(), 0);
store.addCandidate('https://cdn.test/live/index.m3u8?token=1', '', 'network', null);
eq('stale suppressed', store.size(), 0);
store.addCandidate('https://cdn.test/live/other.m3u8?token=2', '', 'network', null);
eq('new after clear', store.size(), 1);
store.setPage('https://www.example.com/watch/2'); eq('page switch reset', store.size(), 0);
store.setPage('https://www.bilibili.com/video/BV1test/');
store.addCandidate('https://xy.bilivideo.com/upgcxcode/a/123-1-30080.m4s?token=1', 'video/mp4', 'network', null);
store.addCandidate('https://xy.bilivideo.com/upgcxcode/a/123-1-30280.m4s?token=1', 'video/mp4', 'network', null);
eq('m4s queued', store.size(), 0);
// 触发 B 站 M4S 延迟归类（3 秒）
setTimeout(() => {
  eq('m4s paired', store.size(), 1);
  const video = store.snapshot()[0];
  ok('m4s audioUrl', video.mediaTrack === 'video' && video.audioUrl.includes('30280') && video.status === 'ready');
  const entries = [];
  const v = new DashEntry();
  v.key = 'video|80|avc1|1920|1080|u1'; v.fileKey = 'v1080.m4s'; v.url = 'https://xy.bilivideo.com/dash/v1080.m4s?token=9';
  v.mediaTrack = 'video'; v.width = 1920; v.height = 1080; v.qualityId = 80; v.bandwidth = 3000; v.codecs = 'avc1.640032'; v.qualityLabel = '高清 1080P';
  const a = new DashEntry();
  a.key = 'audio|30280|mp4a|0|0|u2'; a.fileKey = '30280.m4s'; a.url = 'https://xy.bilivideo.com/dash/30280.m4s?token=9';
  a.mediaTrack = 'audio'; a.qualityId = 30280; a.bandwidth = 128; a.codecs = 'mp4a.40.2';
  entries.push(v); entries.push(a);
  ok('dash applied', store.applyBilibiliDash(entries, 305, 'window.__playinfo__'));
  eq('dash merged size', store.size(), 1);
  const merged = store.snapshot()[0];
  ok('dash fields', merged.url.includes('v1080.m4s') && merged.resolutionWidth === 1920 && merged.audioUrl.includes('30280.m4s') && merged.qualityLabel === '高清 1080P' && merged.duration === 305);
  const paired = store.pairedPlaybackItem(merged);
  ok('paired keeps audio', paired.audioUrl.includes('30280.m4s'));
  console.log('passed=' + passed + (process.exitCode ? ' (with failures)' : ' failed=0'));
}, 3300);
