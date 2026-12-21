import com.mediatrace.mobile.AdBlocker;
import com.mediatrace.mobile.CastRecord;
import com.mediatrace.mobile.DlnaCore;
import com.mediatrace.mobile.DlnaDevice;
import com.mediatrace.mobile.FavoriteSite;
import com.mediatrace.mobile.MediaCore;
import com.mediatrace.mobile.MediaItem;
import com.mediatrace.mobile.MediaProbe;
import com.mediatrace.mobile.MediaStore;
import com.mediatrace.mobile.UserData;
import com.mediatrace.mobile.WatchRecord;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 与上游 test/media.test.js、test/dlna.test.js 对齐的 JVM 单元测试（无第三方依赖）。
 * 运行：android/tools/test_core.sh
 */
public class CoreTests {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean condition) {
        if (condition) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }

    private static void eq(String name, Object actual, Object expected) {
        boolean same = expected == null ? actual == null : expected.equals(actual);
        if (same) passed++;
        else { failed++; System.out.println("FAIL: " + name + " -> expected [" + expected + "] but got [" + actual + "]"); }
    }

    private static String readFile(String path) throws Exception {
        java.io.File file = new java.io.File(path);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] concat(byte[]... arrays) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] a : arrays) out.write(a, 0, a.length);
        return out.toByteArray();
    }

    private static byte[] be32(long value) {
        return new byte[]{(byte) (value >>> 24), (byte) (value >>> 16), (byte) (value >>> 8), (byte) value};
    }

    public static void main(String[] args) throws Exception {
        testClassify();
        testYoutube();
        testDouyinAndM4s();
        testFlv();
        testMp4();
        testM3u8();
        testKeys();
        testTencent();
        testYouku();
        testFormatDuration();
        testDlna();
        testProbe();
        testStore();
        testAdBlocker();
        testUserData();
        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    private static void testClassify() {
        eq("classify mp4", MediaCore.classifyUrl("https://cdn.test/video.MP4?token=x", ""), "mp4");
        eq("classify douyin mime", MediaCore.classifyUrl("https://v26-web.douyinvod.com/media-video-avc1/?mime_type=video_mp4", ""), "mp4");
        eq("classify douyin play", MediaCore.classifyUrl("https://www.douyin.com/aweme/v1/play/?video_id=test", ""), "mp4");
        eq("classify m3u8 by mime", MediaCore.classifyUrl("https://cdn.test/play?id=1", "application/vnd.apple.mpegurl"), "m3u8");
        eq("classify ts", MediaCore.classifyUrl("https://cdn.test/live/03_video.ts?token=x", ""), "stream");
        eq("classify flv", MediaCore.classifyUrl("https://live.test/channel.flv?token=x", ""), "flv");
        eq("classify m4s", MediaCore.classifyUrl("https://xy.bilivideo.com/video.m4s?deadline=1", "video/mp4"), "m4s");
        eq("classify youtube", MediaCore.classifyUrl("https://rr1.googlevideo.com/videoplayback?itag=18&mime=video%2Fmp4", ""), "youtube");
        eq("classify image", MediaCore.classifyUrl("https://cdn.test/image.jpg", "image/jpeg"), null);
    }

    private static void testYoutube() {
        eq("yt muxed", MediaCore.inferYouTubeTrack("https://rr.googlevideo.com/videoplayback?itag=18&mime=video%2Fmp4"), "muxed");
        eq("yt video", MediaCore.inferYouTubeTrack("https://rr.googlevideo.com/videoplayback?itag=137&mime=video%2Fmp4"), "video");
        eq("yt audio", MediaCore.inferYouTubeTrack("https://rr.googlevideo.com/videoplayback?itag=140&mime=audio%2Fmp4"), "audio");
        String first = "https://rr1.googlevideo.com/videoplayback?id=asset&itag=137&range=0-999&rn=1&rbuf=0&expire=1&sig=signed&n=throttled";
        String second = "https://rr1.googlevideo.com/videoplayback?id=asset&itag=137&range=1000-1999&rn=2&rbuf=12&expire=1&sig=signed&n=throttled";
        String normalized = MediaCore.normalizeYouTubePlaybackUrl(first);
        check("yt normalized drops range", !normalized.contains("range=") && !normalized.contains("rn=") && !normalized.contains("rbuf="));
        check("yt normalized keeps sig/n", normalized.contains("sig=signed") && normalized.contains("n=throttled"));
        eq("yt key equal", MediaCore.youtubePlaybackKey(first), MediaCore.youtubePlaybackKey(second));
    }

    private static void testDouyinAndM4s() {
        eq("douyin video", MediaCore.inferDouyinMp4Track("https://v11-weba.douyinvod.com/path/media-video-avc1/?mime_type=video_mp4", ""), "video");
        eq("douyin audio", MediaCore.inferDouyinMp4Track("https://v11-weba.douyinvod.com/path/media-audio-und-mp4a/?mime_type=video_mp4", ""), "audio");
        eq("m4s video", MediaCore.inferM4sTrack("https://xy.bilivideo.com/video.m4s?token=x", ""), "video");
        eq("m4s audio", MediaCore.inferM4sTrack("https://xy.bilivideo.com/audio.m4s?token=x", ""), "audio");
        eq("m4s 30280", MediaCore.inferM4sTrack("https://xy.bilivideo.com/30280.m4s", ""), "audio");
        eq("m4s 30280 with video/mp4", MediaCore.inferM4sTrack("https://xy.bilivideo.com/upgcxcode/16/23/39212942316/39212942316-1-30280.m4s?token=x", "video/mp4"), "audio");
    }

    private static void testFlv() {
        byte[] name = "onMetaData".getBytes(StandardCharsets.UTF_8);
        byte[] key = "duration".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(2); data.write(0); data.write(name.length); data.write(name, 0, name.length);
        data.write(8); data.write(be32(1), 0, 4);
        data.write(0); data.write(key.length); data.write(key, 0, key.length);
        data.write(0);
        ByteBuffer.wrap(new byte[8]).putDouble(125.5);
        byte[] dbl = new byte[8];
        ByteBuffer.wrap(dbl).putDouble(125.5);
        data.write(dbl, 0, 8);
        data.write(0); data.write(0); data.write(9);
        byte[] dataBytes = data.toByteArray();

        byte[] header = new byte[13];
        header[0] = 'F'; header[1] = 'L'; header[2] = 'V'; header[3] = 1; header[4] = 5;
        System.arraycopy(be32(9), 0, header, 5, 4);
        byte[] tag = new byte[11];
        tag[0] = 18;
        tag[1] = (byte) (dataBytes.length >> 16); tag[2] = (byte) (dataBytes.length >> 8); tag[3] = (byte) dataBytes.length;
        byte[] flv = concat(header, tag, dataBytes, new byte[4]);
        Map<String, Object> metadata = MediaCore.parseFlvMetadata(flv);
        check("flv metadata parsed", metadata != null);
        eq("flv duration", metadata == null ? null : metadata.get("duration"), 125.5);
    }

    private static void testMp4() {
        // ftyp(16) + moov(8 + mvhd(108))
        byte[] ftyp = concat(be32(16), "ftyp".getBytes(StandardCharsets.ISO_8859_1), "isom".getBytes(StandardCharsets.ISO_8859_1), new byte[4]);
        byte[] mvhdPayload = new byte[100];
        mvhdPayload[0] = 0; // version 0
        ByteBuffer.wrap(mvhdPayload).putInt(12, 1000).putInt(16, 125000);
        byte[] mvhd = concat(be32(108), "mvhd".getBytes(StandardCharsets.ISO_8859_1), mvhdPayload);
        byte[] moov = concat(be32(8 + mvhd.length), "moov".getBytes(StandardCharsets.ISO_8859_1), mvhd);
        Double duration = MediaCore.findMp4Duration(concat(ftyp, moov));
        check("mp4 duration parsed", duration != null && Math.abs(duration - 125.0) < 0.001);
    }

    private static void testM3u8() {
        MediaCore.M3u8Playlist parsed = MediaCore.parseM3u8("#EXTM3U\n#EXTINF:4.25,\na.ts\n#EXTINF:5.75,\nb.ts\n#EXT-X-ENDLIST", "https://cdn.test/master.m3u8");
        eq("m3u8 duration", parsed.duration, 10.0);
        check("m3u8 endlist", parsed.hasEndList);
        check("m3u8 media playlist", parsed.isMediaPlaylist);
        check("m3u8 variants empty", parsed.variants.isEmpty());
        eq("m3u8 segments", parsed.segments, Arrays.asList("https://cdn.test/a.ts", "https://cdn.test/b.ts"));

        MediaCore.M3u8Playlist live = MediaCore.parseM3u8("#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXT-X-MAP:URI=\"init.m4s\"\n#EXTINF:1.00,\n518629601.m4s", "https://live.test/index.m3u8");
        eq("live duration", live.duration, 1.0);
        check("live not endlist", !live.hasEndList && live.isMediaPlaylist);
        eq("live segments", live.segments, Arrays.asList("https://live.test/init.m4s", "https://live.test/518629601.m4s"));

        MediaCore.M3u8Playlist master = MediaCore.parseM3u8("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n720/index.m3u8", "https://cdn.test/master.m3u8");
        eq("master variants", master.variants, Collections.singletonList("https://cdn.test/720/index.m3u8"));

        MediaCore.M3u8Playlist separate = MediaCore.parseM3u8("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"audio/a.m3u8\",GROUP-ID=\"aac\"\n#EXT-X-STREAM-INF:BANDWIDTH=1,AUDIO=\"aac\"\nvideo/v.m3u8", "https://pl.test/playlist/master.m3u8");
        eq("separate variants", separate.variants, Arrays.asList("https://pl.test/playlist/audio/a.m3u8", "https://pl.test/playlist/video/v.m3u8"));
        check("separate not media playlist", !separate.isMediaPlaylist);
    }

    private static void testKeys() {
        String a = "https://cdn.test/live/03_video.ts?index=3&start=36000&end=48000&token=a";
        String b = "https://cdn.test/live/04_video.ts?index=4&start=48000&end=62000&token=b";
        eq("stream group", MediaCore.streamGroupKey(a), MediaCore.streamGroupKey(b));
        eq("segment end", MediaCore.segmentEndSeconds(b), 62.0);
        eq("media root", MediaCore.mediaRootKey("https://cdn.test/c1/video/master.m3u8?token=1"), "media-root:https://cdn.test/c1");
        eq("media root m4s", MediaCore.mediaRootKey("https://cdn.test/c1/fragments/001.m4s?token=2"), "media-root:https://cdn.test/c1");
        check("media root differs", !MediaCore.mediaRootKey("https://cdn.test/c2/001.ts").equals(MediaCore.mediaRootKey("https://cdn.test/c1/001.ts")));
    }

    private static void testTencent() {
        String segment = "https://ltscsysw.gtimg.com/signed/svp_50112/path/video.f322062.1.ts?index=5&start=42875&end=52666&brs=2942764&bre=3656599&ver=4&token=secret";
        eq("tencent infer", MediaCore.inferTencentM3u8(segment, false), "https://ltscsysw.gtimg.com/signed/svp_50112/path/video.f322062.ts.m3u8?ver=4");
        check("tencent svp", MediaCore.isTencentSvpSegment(segment));
        eq("tencent other host", MediaCore.inferTencentM3u8("https://other.test/video.f322062.1.ts?ver=4", false), null);
        check("tencent other host not svp", !MediaCore.isTencentSvpSegment("https://other.test/video.f322062.1.ts?ver=4"));
        String qqSegment = "https://ltscsy.qq.com/B_signed/svp_50112/path/video.f322062.3.ts?index=3&ver=4&token=secret";
        eq("tencent qq infer", MediaCore.inferTencentM3u8(qqSegment, false), "https://ltscsy.qq.com/B_signed/svp_50112/path/video.f322062.ts.m3u8?ver=4");
        check("tencent qq svp", MediaCore.isTencentSvpSegment(qqSegment));
        String alternate = "https://cdn.example/video.f322062.5.ts?index=5&start=42875&ver=4&token=secret";
        eq("tencent alternate no page", MediaCore.inferTencentM3u8(alternate, false), null);
        eq("tencent alternate page", MediaCore.inferTencentM3u8(alternate, true), "https://cdn.example/video.f322062.ts.m3u8?ver=4");
        check("tencent indexed", MediaCore.isTencentIndexedSegment(alternate));
        String numbered = "https://cdn.example/B_signed/svp_50112/path/016_gzc_asset.f322062.1.ts?index=1&start=0&ver=4&token=secret";
        eq("tencent numbered", MediaCore.inferTencentM3u8(numbered, true), "https://cdn.example/B_signed/svp_50112/path/gzc_asset.f322062.ts.m3u8?ver=4");

        String ga = "https://ltsbdy.gtimg.com/B_same/svp_50112/a/video.f1.ts.m3u8?ver=4";
        String gb = "https://ltsbdy.gtimg.com/B_same/svp_50112/b/video.f2.ts.m3u8?ver=4";
        eq("tencent group same", MediaCore.tencentVideoGroupKey(ga, false), MediaCore.tencentVideoGroupKey(gb, false));
        check("tencent group differs", !MediaCore.tencentVideoGroupKey(ga, false).equals(MediaCore.tencentVideoGroupKey("https://ltsbdy.gtimg.com/B_other/svp_50112/a/video.m3u8", false)));
        eq("tencent group future", MediaCore.tencentVideoGroupKey("https://future-cdn.example/B_same/path/video.m3u8", true), "tencent:https://future-cdn.example/B_same");
        String proxyA = "https://hash.v.smtcdns.com/moviets.tc.qq.com/proxy-token/B_same/svp_50112/path/016_gzc_video.f1.ts.m3u8?ver=4";
        String proxyB = "https://hash.v.smtcdns.com/moviets.tc.qq.com/proxy-token/B_same/svp_50112/path/015_gzc_video.f1.ts.m3u8?ver=4";
        eq("tencent proxy group", MediaCore.tencentVideoGroupKey(proxyA, true), MediaCore.tencentVideoGroupKey(proxyB, true));
    }

    private static void testYouku() {
        String master = "https://pl-ali.youku.com/playlist/m3u8?vid=XNTk3MzA5NzgzMg%3D%3D&type=cmfv4hd&ups_key=a";
        String audio = "http://valipl.example/track/audio.m3u8?vid=XNTk3MzA5NzgzMg%3D%3D&vkey=b";
        String video = "http://other.example/track/video.m3u8?vid=XNTk3MzA5NzgzMg%3D%3D&vkey=c";
        eq("youku master/audio", MediaCore.youkuPlaylistGroupKey(master), MediaCore.youkuPlaylistGroupKey(audio));
        eq("youku master/video", MediaCore.youkuPlaylistGroupKey(master), MediaCore.youkuPlaylistGroupKey(video));
        eq("youku vid", MediaCore.youkuVideoId(master), "XNTk3MzA5NzgzMg");
        eq("youku vid mp4", MediaCore.youkuVideoId("https://cdn.test/v.mp4?vid=XNTk3MzA5NzgzMg"), "XNTk3MzA5NzgzMg");
    }

    private static void testFormatDuration() {
        eq("format 65", MediaCore.formatDuration(65.0), "1:05");
        eq("format 3661", MediaCore.formatDuration(3661.0), "1:01:01");
        eq("format null", MediaCore.formatDuration(null), "未知");
    }

    private static void testDlna() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Referer", "https://site.test/");
        headers.put("Cookie", "sid=a&b");
        headers.put("Accept", "ignored");
        String xml = DlnaCore.buildDidlLite("https://cdn.test/v.m3u8?a=1&b=2", "m3u8", "cdn.test", headers);
        check("didl xmlns", xml.contains("xmlns:mt=\"urn:mediatrace:metadata:1\""));
        check("didl referer", xml.contains("<mt:Header name=\"Referer\">https://site.test/</mt:Header>"));
        check("didl cookie escaped", xml.contains("sid=a&amp;b"));
        check("didl ignores accept", !xml.contains("Accept"));

        String env = DlnaCore.buildSetUriEnvelope("https://cdn.test/v.mp4?a=1&b=2", null, "mp4", "cdn.test", new LinkedHashMap<String, String>());
        check("envelope current uri escaped", env.contains("CurrentURI>https://cdn.test/v.mp4?a=1&amp;b=2"));
        check("envelope didl escaped", env.contains("&lt;DIDL-Lite"));

        String dual = DlnaCore.buildSetUriEnvelope("https://cdn.test/video.m4s?a=1&b=2", "https://cdn.test/audio.m4s?a=3&b=4", "m4s", "cdn.test", new LinkedHashMap<String, String>());
        check("envelope audio uri", dual.contains("<CurrentURI>https://cdn.test/video.m4s?a=1&amp;b=2</CurrentURI><CurrentAudioURI>https://cdn.test/audio.m4s?a=3&amp;b=4</CurrentAudioURI>"));

        eq("dlna time", DlnaCore.formatDlnaTime(3723.9), "01:02:03");
        check("seek envelope", DlnaCore.buildSeekEnvelope(3723.9).contains("<Unit>REL_TIME</Unit><Target>01:02:03</Target>"));

        Map<String, String> raw = new LinkedHashMap<>();
        raw.put("origin", "x"); raw.put("Range", "bytes=0-1"); raw.put("authorization", "Bearer x"); raw.put("user-agent", "UA");
        Map<String, String> normalized = DlnaCore.normalizeHeaders(raw);
        check("normalize headers", normalized.size() == 3 && "x".equals(normalized.get("Origin"))
                && "Bearer x".equals(normalized.get("Authorization")) && "UA".equals(normalized.get("User-Agent"))
                && !normalized.containsKey("Range"));

        Map<String, String> dup = new LinkedHashMap<>();
        dup.put("referer", "old"); dup.put("Referer", "new"); dup.put("COOKIE", "sid=1");
        Map<String, String> dedup = DlnaCore.normalizeHeaders(dup);
        check("normalize dedupe", dedup.size() == 2 && "new".equals(dedup.get("Referer")) && "sid=1".equals(dedup.get("Cookie")));

        Map<String, String> mgtv = DlnaCore.playbackHeadersForPage("https://www.mgtv.com/b/894696/24537154.html?_source_=D", null);
        check("mgtv headers", mgtv.size() == 2 && "https://www.mgtv.com/".equals(mgtv.get("Referer")) && "https://www.mgtv.com".equals(mgtv.get("Origin")));

        Map<String, String> override = new LinkedHashMap<>();
        override.put("referer", "https://www.mgtv.com/"); override.put("user-agent", "Safari");
        Map<String, String> mgtv2 = DlnaCore.playbackHeadersForPage("https://www.mgtv.com/b/1/2.html", override);
        check("mgtv override", mgtv2.size() == 3 && "Safari".equals(mgtv2.get("User-Agent")) && "https://www.mgtv.com/".equals(mgtv2.get("Referer")));

        Map<String, String> bili = DlnaCore.playbackHeadersForPage("https://www.bilibili.com/video/BV1bB3Q6tEhE/", null);
        check("bilibili headers", "https://www.bilibili.com/".equals(bili.get("Referer")) && "https://www.bilibili.com".equals(bili.get("Origin")));
        Map<String, String> douyin = DlnaCore.playbackHeadersForPage("https://www.douyin.com/video/123456789", null);
        check("douyin headers", "https://www.douyin.com/".equals(douyin.get("Referer")) && "https://www.douyin.com".equals(douyin.get("Origin")));

        String desc = "<?xml version=\"1.0\"?><root><URLBase>http://192.168.0.112:9030/</URLBase><device>"
                + "<friendlyName>客厅播放器</friendlyName><UDN>uuid:renderer-1</UDN><serviceList><service>"
                + "<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>"
                + "<controlURL>/upnp/control/AVTransport</controlURL></service></serviceList></device></root>";
        DlnaDevice d1 = DlnaCore.parseDlnaDescription(desc, "http://192.168.0.112:9030/description.xml");
        check("desc id/name", "uuid:renderer-1".equals(d1.id) && "客厅播放器".equals(d1.name));
        check("desc control", "http://192.168.0.112:9030/upnp/control/AVTransport".equals(d1.controlURL) && "192.168.0.112:9030".equals(d1.host));

        String lebo = "<?xml version=\"1.0\"?><root><device><friendlyName>乐播投屏</friendlyName>"
                + "<UDN>uuid:lebo-renderer</UDN><serviceList><service>"
                + "<serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>"
                + "<controlURL>service/avtransport/control</controlURL></service></serviceList></device></root>";
        DlnaDevice d2 = DlnaCore.parseDlnaDescription(lebo, "http://192.168.0.88:15000/dlna/renderer");
        check("lebo serviceId", "uuid:lebo-renderer".equals(d2.id) && "乐播投屏".equals(d2.name)
                && "http://192.168.0.88:15000/dlna/service/avtransport/control".equals(d2.controlURL));

        String hp = "<?xml version=\"1.0\"?><root xmlns=\"urn:schemas-upnp-org:device-1-0\">"
                + "<device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>"
                + "<friendlyName>投屏电视（索尼）G5</friendlyName><manufacturer>Microsoft Corporation</manufacturer>"
                + "<UDN>uuid:0a2ef09a-8280-84f4-6fe6-6377164bae46</UDN><serviceList><service>"
                + "<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>"
                + "<serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>"
                + "<controlURL>_urn:schemas-upnp-org:service:AVTransport_control</controlURL>"
                + "</service><service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType>"
                + "<controlURL>_urn:schemas-upnp-org:service:ConnectionManager_control</controlURL>"
                + "</service></serviceList></device><URLBase>http://192.168.0.100:49152</URLBase></root>";
        DlnaDevice d3 = DlnaCore.parseDlnaDescription(hp, "http://192.168.0.100:49152/description.xml");
        check("hp device", "uuid:0a2ef09a-8280-84f4-6fe6-6377164bae46".equals(d3.id) && "投屏电视（索尼）G5".equals(d3.name)
                && "http://192.168.0.100:49152/_urn:schemas-upnp-org:service:AVTransport_control".equals(d3.controlURL)
                && "192.168.0.100:49152".equals(d3.host));

        String fallback = "<root><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>"
                + "<friendlyName>乐播兼容接收器</friendlyName><serviceList><service>"
                + "<controlURL>/lebo/control</controlURL></service></serviceList></device></root>";
        DlnaDevice d4 = DlnaCore.parseDlnaDescription(fallback, "http://192.168.0.90:18000/rootDesc");
        eq("renderer fallback", d4.controlURL, "http://192.168.0.90:18000/lebo/control");
        boolean threw = false;
        try { DlnaCore.parseDlnaDescription(fallback.replace("MediaRenderer", "MediaServer"), "http://192.168.0.90:18000/rootDesc"); }
        catch (RuntimeException e) { threw = e.getMessage().contains("没有可确定的 AVTransport"); }
        check("non-renderer throws", threw);

        double[] pos = DlnaCore.parsePositionInfo("<s:Envelope><s:Body><u:GetPositionInfoResponse><TrackDuration>00:45:30</TrackDuration><RelTime>00:01:23.500</RelTime></u:GetPositionInfoResponse></s:Body></s:Envelope>");
        check("position parse", Math.abs(pos[0] - 83.5) < 0.001 && Math.abs(pos[1] - 2730) < 0.001);
    }

    private static void testProbe() throws Exception {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("https://pl.test/master.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n720/index.m3u8");
        files.put("https://pl.test/720/index.m3u8", "#EXTM3U\n#EXTINF:4.0,\nseg1.ts\n#EXTINF:6.0,\nseg2.ts\n#EXT-X-ENDLIST");
        MediaProbe.M3u8Info m3u8 = MediaProbe.getM3u8Info("https://pl.test/master.m3u8", new MediaProbe.TextFetcher() {
            @Override public String fetchText(String url) { return files.get(url); }
        });
        eq("probe m3u8 duration", m3u8.duration, 10.0);
        eq("probe m3u8 type", m3u8.streamType, "vod");
        eq("probe m3u8 child playlist", m3u8.childPlaylists, Collections.singletonList("https://pl.test/720/index.m3u8"));
        eq("probe m3u8 segments", m3u8.segments, Arrays.asList("https://pl.test/720/seg1.ts", "https://pl.test/720/seg2.ts"));

        final byte[] head = new byte[1024];
        MediaProbe.Mp4Info mp4 = MediaProbe.getMp4Duration("https://cdn.test/v.mp4", new MediaProbe.RangeFetcher() {
            @Override public MediaProbe.RangeResult fetchRange(String url, String range) {
                MediaProbe.RangeResult r = new MediaProbe.RangeResult();
                r.buffer = new byte[]{1, 2, 3};
                r.partial = range.startsWith("bytes=0");
                return r;
            }
        });
        eq("probe mp4 bytesRead", mp4.bytesRead, 6);
        check("probe mp4 null duration", mp4.duration == null);
    }

    private static void testStore() {
        final List<Runnable> scheduled = new ArrayList<>();
        MediaStore store = new MediaStore(new MediaStore.Scheduler() {
            @Override public void postDelayed(Runnable runnable, long delayMs) { scheduled.add(runnable); }
        }, null);
        store.setPage("https://www.example.com/watch/1");

        // 1. 同一目录的 TS 分片归组为一条
        store.addCandidate("https://cdn.test/live/03_video.ts?index=3&start=0&end=4000", "", "network", null);
        store.addCandidate("https://cdn.test/live/04_video.ts?index=4&start=4000&end=8000", "", "network", null);
        eq("stream grouped", store.size(), 1);
        MediaItem stream = store.snapshot().get(0);
        eq("stream kind", stream.kind, "stream");
        eq("stream count", stream.segmentCount, 2);
        eq("stream duration", stream.duration, 8.0);

        // 2. M3U8 到达后，同目录 TS 分片被移除
        store.addCandidate("https://cdn.test/live/index.m3u8?token=1", "", "network", null);
        eq("hls supersedes segments", store.size(), 1);
        eq("hls item kind", store.snapshot().get(0).kind, "m3u8");
        store.addCandidate("https://cdn.test/live/05_video.ts?index=5&start=8000&end=12000", "", "network", null);
        eq("hls suppresses later segments", store.size(), 1);

        // 3. 清空后抑制旧地址，新地址仍可发现
        store.clearWithSuppress();
        eq("cleared", store.size(), 0);
        store.addCandidate("https://cdn.test/live/index.m3u8?token=1", "", "network", null);
        eq("stale suppressed", store.size(), 0);
        store.addCandidate("https://cdn.test/live/other.m3u8?token=2", "", "network", null);
        eq("new m3u8 after clear", store.size(), 1);

        // 4. 页面切换清空
        store.setPage("https://www.example.com/watch/2");
        eq("page switch resets", store.size(), 0);

        // 5. M4S 延迟归类 + B 站音视频配对
        store.setPage("https://www.bilibili.com/video/BV1test/");
        store.addCandidate("https://xy.bilivideo.com/upgcxcode/a/123-1-30080.m4s?token=1", "video/mp4", "network", null);
        store.addCandidate("https://xy.bilivideo.com/upgcxcode/a/123-1-30280.m4s?token=1", "video/mp4", "network", null);
        eq("m4s queued not committed", store.size(), 0);
        check("m4s flush scheduled", !scheduled.isEmpty());
        for (Runnable runnable : new ArrayList<>(scheduled)) runnable.run();
        scheduled.clear();
        eq("m4s paired into one", store.size(), 1);
        MediaItem video = store.snapshot().get(0);
        check("m4s video has audioUrl", "video".equals(video.mediaTrack) && video.audioUrl != null && video.audioUrl.contains("30280"));
        check("m4s ready on bilibili", "ready".equals(video.status));

        // 6. 权威 DASH 元数据替换 m4s 列表并带清晰度
        List<MediaStore.DashEntry> entries = new ArrayList<>();
        MediaStore.DashEntry v1080 = new MediaStore.DashEntry();
        v1080.key = "video|80|avc1|1920|1080|u1"; v1080.fileKey = "v1080.m4s";
        v1080.url = "https://xy.bilivideo.com/dash/v1080.m4s?token=9"; v1080.mediaTrack = "video";
        v1080.width = 1920; v1080.height = 1080; v1080.qualityId = 80; v1080.bandwidth = 3000;
        v1080.codecs = "avc1.640032"; v1080.qualityLabel = "高清 1080P";
        MediaStore.DashEntry a64 = new MediaStore.DashEntry();
        a64.key = "audio|30280|mp4a|0|0|u2"; a64.fileKey = "30280.m4s";
        a64.url = "https://xy.bilivideo.com/dash/30280.m4s?token=9"; a64.mediaTrack = "audio";
        a64.qualityId = 30280; a64.bandwidth = 128; a64.codecs = "mp4a.40.2";
        entries.add(v1080); entries.add(a64);
        check("dash applied", store.applyBilibiliDash(entries, 305.0, "window.__playinfo__"));
        eq("dash single merged video", store.size(), 1);
        MediaItem merged = store.snapshot().get(0);
        check("dash video fields", merged.url.contains("v1080.m4s")
                && merged.resolutionWidth == 1920 && merged.audioUrl != null && merged.audioUrl.contains("30280.m4s")
                && "高清 1080P".equals(merged.qualityLabel) && merged.duration != null && Math.abs(merged.duration - 305.0) < 0.001);

        // 7. 配对播放项：点击音频轨也应投视频轨并携带音频
        MediaItem paired = store.pairedPlaybackItem(merged);
        check("paired playback keeps audio", paired.audioUrl != null && paired.audioUrl.contains("30280.m4s"));
    }

    private static void testAdBlocker() throws Exception {
        // ---- AdBlocker（广告拦截引擎） ----
        String filterText = "! comment\n[Adblock Plus 2.0]\n||ads.example.com^\n||tracker.test^\n@@||tracker.test/allow^\n/banner/*\n||cdn.test^$third-party\n||first.test^$~third-party\n##.ad-box\nwww.example.com##.sponsor\nwww.example.com#@#.keep\nwww.example.com##+js(alert)\n";
        AdBlocker blocker = AdBlocker.parse(filterText);
        check("adblock domain block", blocker.shouldBlock("https://ads.example.com/a.js", "https://www.example.com/"));
        check("adblock subdomain block", blocker.shouldBlock("https://img.ads.example.com/a.js", "https://www.example.com/"));
        check("adblock unrelated allowed", !blocker.shouldBlock("https://www.example.com/app.js", "https://www.example.com/"));
        check("adblock suffix trap", !blocker.shouldBlock("https://notads.example.com.evil.test/a.js", "https://www.example.com/"));
        check("adblock exception domain path", !blocker.shouldBlock("https://tracker.test/allow/x.js", "https://www.example.com/"));
        check("adblock exception path only", blocker.shouldBlock("https://tracker.test/other.js", "https://www.example.com/"));
        check("adblock wildcard pattern", blocker.shouldBlock("https://img.example.com/banner/1.png", "https://www.example.com/"));
        check("adblock third-party only same site", !blocker.shouldBlock("https://cdn.test/a.js", "https://www.cdn.test/"));
        check("adblock third-party only cross site", blocker.shouldBlock("https://cdn.test/a.js", "https://www.example.com/"));
        check("adblock first-party only cross site", !blocker.shouldBlock("https://first.test/a.js", "https://www.example.com/"));
        check("adblock first-party only same site", blocker.shouldBlock("https://first.test/a.js", "https://m.first.test/"));
        check("adblock non-http ignored", !blocker.shouldBlock("data:image/png;base64,xx", "https://www.example.com/"));
        check("adblock rule count", blocker.ruleCount() == 8);
        List<String> sels = blocker.cosmeticSelectors("https://www.example.com/watch");
        check("adblock global cosmetic", sels.contains(".ad-box"));
        check("adblock host cosmetic", sels.contains(".sponsor"));
        check("adblock cosmetic exception and scriptlet skipped", !sels.contains(".keep") && !blocker.cosmeticSelectors("https://other.test/").contains(".sponsor"));
        String script = blocker.cosmeticScript("https://www.example.com/watch");
        check("adblock script content", script.contains("__mediatraceAdBlock") && script.contains(".ad-box{display:none!important}")
                && script.contains("MutationObserver") && script.contains("display','none','important'"));
        check("adblock script empty without cosmetic rules", AdBlocker.parse("||ads.example.com^\n").cosmeticScript("https://www.example.com/").isEmpty());
        // 内置规则文件
        String bundled = readFile("app/src/main/assets/adblock.txt");
        AdBlocker builtIn = AdBlocker.parse(bundled);
        check("adblock bundled parsed", builtIn.ruleCount() > 100);
        check("adblock bundled doubleclick", builtIn.shouldBlock("https://googleads.g.doubleclick.net/pagead/js/adsbygoogle.js", "https://www.example.com/"));
        check("adblock bundled baidu ad", builtIn.shouldBlock("https://pos.baidu.com/xx?type=1", "https://www.example.com/"));
        check("adblock bundled gdt", builtIn.shouldBlock("https://mi.gdt.qq.com/gdt_mview.fcg", "https://www.example.com/"));
        check("adblock bundled media not blocked", !builtIn.shouldBlock("https://upos-sz-mirror.bilivideo.com/upgcxcode/a.m4s?token=1", "https://www.bilibili.com/")
                && !builtIn.shouldBlock("https://cdn.example.com/movie.mp4", "https://www.example.com/"));
        List<String> ytSelectors = builtIn.cosmeticSelectors("https://www.youtube.com/watch?v=1");
        check("adblock bundled youtube cosmetic", ytSelectors.contains(".ytp-ad-module") && ytSelectors.contains(".adsbygoogle"));
        check("adblock bundled cosmetic host isolation", !builtIn.cosmeticSelectors("https://www.example.com/").contains(".ytp-ad-module"));
        check("adblock bundled empty page", builtIn.cosmeticScript("").contains(".adsbygoogle"));
    }

    // ---- 常用网站与投屏记录（UserData） ----
    private static void testUserData() throws Exception {
        List<FavoriteSite> defaults = UserData.defaultSites();
        check("sites default count", defaults.size() == 1);
        check("sites default first", "VidHub".equals(defaults.get(0).name) && "https://vidhub1.cc/".equals(defaults.get(0).url));
        String home = readFile("app/src/main/assets/home.html");
        boolean homeHasAll = true;
        for (FavoriteSite site : defaults) {
            if (!home.contains("'" + site.url + "'") || !home.contains("'" + site.name + "'")) homeHasAll = false;
        }
        check("sites default matches home.html", homeHasAll);
        check("sites legacy default old list", UserData.isLegacyDefaultSites(oldDefaultSites()));
        List<FavoriteSite> customSites = new ArrayList<>(oldDefaultSites());
        customSites.add(new FavoriteSite("VidHub", "https://vidhub1.cc/"));
        check("sites legacy default custom list not legacy", !UserData.isLegacyDefaultSites(customSites));
        check("sites legacy default new default not legacy", !UserData.isLegacyDefaultSites(defaults));

        check("site url add https", "https://bilibili.com".equals(UserData.normalizeSiteUrl("bilibili.com")));
        check("site url trim", "https://v.qq.com/".equals(UserData.normalizeSiteUrl("  https://v.qq.com/  ")));
        check("site url protocol relative", "https://example.com/a".equals(UserData.normalizeSiteUrl("//example.com/a")));
        check("site url localhost", "https://localhost:8080/x".equals(UserData.normalizeSiteUrl("localhost:8080/x")));
        check("site url keep http", "http://192.168.1.2:8080/".equals(UserData.normalizeSiteUrl("http://192.168.1.2:8080/")));
        check("site url reject javascript", UserData.normalizeSiteUrl("javascript:alert(1)") == null);
        check("site url reject ftp", UserData.normalizeSiteUrl("ftp://example.com/a") == null);
        check("site url reject spaces", UserData.normalizeSiteUrl("not a url") == null);
        check("site url reject bare word", UserData.normalizeSiteUrl("hello") == null);
        check("site url reject empty", UserData.normalizeSiteUrl("   ") == null && UserData.normalizeSiteUrl(null) == null);
        check("site url reject missing host", UserData.normalizeSiteUrl("https://") == null);
        check("site host strips www", "bilibili.com".equals(UserData.hostOf("https://www.bilibili.com/video/1")));
        check("site host invalid", "".equals(UserData.hostOf("not-a-url")));

        List<FavoriteSite> raw = new ArrayList<>();
        raw.add(new FavoriteSite("  我的B站  ", "www.bilibili.com"));
        raw.add(new FavoriteSite("", "https://www.example.com/path"));
        raw.add(new FavoriteSite("重复站点", "https://www.bilibili.com"));
        raw.add(new FavoriteSite("坏链接", "javascript:alert(1)"));
        raw.add(new FavoriteSite(null, "v.qq.com"));
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 50; i++) longName.append('站');
        raw.add(new FavoriteSite(longName.toString(), "https://long.test/"));
        List<FavoriteSite> normalized = UserData.normalizeSites(raw);
        check("sites normalize size", normalized.size() == 4);
        check("sites normalize trims name", "我的B站".equals(normalized.get(0).name) && "https://www.bilibili.com".equals(normalized.get(0).url));
        check("sites normalize default name from host", "example.com".equals(normalized.get(1).name));
        check("sites normalize null name", "v.qq.com".equals(normalized.get(2).name) && "https://v.qq.com".equals(normalized.get(2).url));
        check("sites normalize name length", normalized.get(3).name.length() == 40);

        List<FavoriteSite> manySites = new ArrayList<>();
        for (int i = 0; i < 35; i++) manySites.add(new FavoriteSite("站点" + i, "https://site" + i + ".test/"));
        check("sites cap 30", UserData.normalizeSites(manySites).size() == 30);
        check("sites empty ok", UserData.normalizeSites(new ArrayList<>()).isEmpty() && UserData.normalizeSites(null).isEmpty());

        CastRecord first = new CastRecord();
        first.url = "https://cdn.test/a.m3u8?token=1";
        first.kind = "m3u8";
        first.duration = 120.5;
        first.deviceName = "客厅电视";
        first.castAt = 1000L;
        first.headers.put("Referer", "https://www.bilibili.com/");
        List<CastRecord> history = UserData.recordCast(new ArrayList<>(), first);
        check("history record added", history.size() == 1);
        check("history record id", history.get(0).id.equals(UserData.recordId(first.url)) && !history.get(0).id.isEmpty());
        check("history domain fallback", "cdn.test".equals(history.get(0).domain));
        check("history duration kept", history.get(0).duration != null && Math.abs(history.get(0).duration - 120.5) < 0.001);
        check("history header kept", "https://www.bilibili.com/".equals(history.get(0).headers.get("Referer")));

        CastRecord second = new CastRecord();
        second.url = "https://cdn.test/b.mp4";
        second.kind = "mp4";
        second.deviceName = "卧室投影";
        second.castAt = 2000L;
        history = UserData.recordCast(history, second);
        check("history newest first", history.size() == 2 && history.get(0).url.equals(second.url));

        CastRecord again = new CastRecord();
        again.url = first.url;
        again.kind = "m3u8";
        again.deviceName = "卧室投影";
        again.castAt = 3000L;
        history = UserData.recordCast(history, again);
        check("history dedupe moves to front", history.size() == 2 && history.get(0).url.equals(first.url)
                && history.get(0).castAt == 3000L && "卧室投影".equals(history.get(0).deviceName));
        check("history old record removed", history.get(1).url.equals(second.url));
        check("history empty url ignored", UserData.recordCast(history, new CastRecord()).size() == 2);

        check("history find", UserData.findRecord(history, UserData.recordId(first.url)) != null
                && UserData.findRecord(history, "missing") == null);
        List<CastRecord> removed = UserData.removeRecord(history, UserData.recordId(first.url));
        check("history remove", removed.size() == 1 && removed.get(0).url.equals(second.url));
        check("history record id stable", UserData.recordId(first.url).equals(UserData.recordId(new String(first.url))));
        check("history record id differs", !UserData.recordId(first.url).equals(UserData.recordId(second.url)));

        List<CastRecord> manyRecords = new ArrayList<>();
        for (int i = 0; i < 35; i++) {
            CastRecord record = new CastRecord();
            record.url = "https://cdn.test/v" + i + ".mp4";
            record.kind = "mp4";
            manyRecords.add(record);
        }
        List<CastRecord> capped = UserData.normalizeHistory(manyRecords);
        check("history cap 30", capped.size() == 30 && capped.get(0).url.equals("https://cdn.test/v0.mp4"));
        check("history normalize skips empty", UserData.normalizeHistory(Collections.singletonList(new CastRecord())).isEmpty());
        List<CastRecord> dup = new ArrayList<>();
        CastRecord d1 = new CastRecord();
        d1.url = first.url;
        d1.deviceName = "A";
        CastRecord d2 = new CastRecord();
        d2.url = first.url;
        d2.deviceName = "B";
        dup.add(d1);
        dup.add(d2);
        List<CastRecord> deduped = UserData.normalizeHistory(dup);
        check("history normalize dedupe", deduped.size() == 1 && "A".equals(deduped.get(0).deviceName));

        // ---- 视频名称（投屏记录） ----
        CastRecord titled = new CastRecord();
        titled.url = "https://cdn.test/title.m3u8";
        titled.kind = "m3u8";
        titled.title = "  短剧 第 1 集  ";
        List<CastRecord> titledHistory = UserData.recordCast(new ArrayList<>(), titled);
        check("history title trimmed", "短剧 第 1 集".equals(titledHistory.get(0).title) && !titledHistory.get(0).titleEdited);
        CastRecord untitled = new CastRecord();
        untitled.url = "https://cdn.test/no-title.mp4";
        untitled.kind = "mp4";
        List<CastRecord> untitledHistory = UserData.recordCast(new ArrayList<>(), untitled);
        check("history title fallback domain", "cdn.test".equals(untitledHistory.get(0).title));
        String longTitle = "";
        for (int i = 0; i < 100; i++) longTitle += "剧";
        check("history title capped", UserData.normalizeTitle(longTitle, "").length() == 80);
        check("history title blank fallback", "未命名视频".equals(UserData.normalizeTitle("   ", "")));
        List<CastRecord> renamedCast = UserData.renameCast(titledHistory, titledHistory.get(0).id, "  我的剧名  ");
        check("history rename sets title", "我的剧名".equals(renamedCast.get(0).title) && renamedCast.get(0).titleEdited);
        check("history rename keeps others", UserData.renameCast(titledHistory, "missing", "X").get(0).title.equals("短剧 第 1 集"));
        check("history rename empty falls back", "短剧 第 1 集".equals(UserData.renameCast(titledHistory, titledHistory.get(0).id, "   ").get(0).title));
        CastRecord recast = new CastRecord();
        recast.url = titled.url;
        recast.kind = "m3u8";
        recast.title = "自动标题";
        List<CastRecord> afterRecast = UserData.recordCast(renamedCast, recast);
        check("history recast keeps edited title", "我的剧名".equals(afterRecast.get(0).title) && afterRecast.get(0).titleEdited);
        List<CastRecord> afterAutoRecast = UserData.recordCast(titledHistory, recast);
        check("history recast updates auto title", "自动标题".equals(afterAutoRecast.get(0).title) && !afterAutoRecast.get(0).titleEdited);

        // ---- 观看记录（WatchRecord） ----
        WatchRecord watch1 = new WatchRecord();
        watch1.pageUrl = "https://vidhub1.cc/v/1";
        watch1.title = "短剧 第 1 集";
        watch1.url = "https://cdn.test/1.m3u8";
        watch1.kind = "m3u8";
        watch1.duration = 125.0;
        watch1.watchedAt = 5000L;
        List<WatchRecord> watchHistory = UserData.recordWatch(new ArrayList<>(), watch1);
        check("watch record added", watchHistory.size() == 1);
        check("watch record id from page url", watchHistory.get(0).id.equals(UserData.recordId(watch1.pageUrl)));
        check("watch record domain fallback", "vidhub1.cc".equals(watchHistory.get(0).domain));
        check("watch record title kept", "短剧 第 1 集".equals(watchHistory.get(0).title));
        WatchRecord watch2 = new WatchRecord();
        watch2.pageUrl = "https://vidhub1.cc/v/2";
        watch2.title = "短剧 第 2 集";
        watch2.watchedAt = 6000L;
        watchHistory = UserData.recordWatch(watchHistory, watch2);
        check("watch newest first", watchHistory.size() == 2 && "https://vidhub1.cc/v/2".equals(watchHistory.get(0).pageUrl));
        WatchRecord watchAgain = new WatchRecord();
        watchAgain.pageUrl = watch1.pageUrl;
        watchAgain.title = "短剧 第 1 集（新标题）";
        watchAgain.watchedAt = 7000L;
        watchHistory = UserData.recordWatch(watchHistory, watchAgain);
        check("watch dedupe moves to front", watchHistory.size() == 2 && watchHistory.get(0).pageUrl.equals(watch1.pageUrl)
                && watchHistory.get(0).watchedAt == 7000L && "短剧 第 1 集（新标题）".equals(watchHistory.get(0).title));
        List<WatchRecord> renamedWatch = UserData.renameWatch(watchHistory, watchHistory.get(0).id, "  我改的名字 ");
        check("watch rename sets title", "我改的名字".equals(renamedWatch.get(0).title) && renamedWatch.get(0).titleEdited);
        WatchRecord watchRecast = new WatchRecord();
        watchRecast.pageUrl = watch1.pageUrl;
        watchRecast.title = "自动标题";
        watchRecast.watchedAt = 8000L;
        List<WatchRecord> afterWatchRecast = UserData.recordWatch(renamedWatch, watchRecast);
        check("watch recast keeps edited title", "我改的名字".equals(afterWatchRecast.get(0).title) && afterWatchRecast.get(0).titleEdited
                && afterWatchRecast.get(0).watchedAt == 8000L);
        WatchRecord untitledWatch = new WatchRecord();
        untitledWatch.pageUrl = watch1.pageUrl;
        check("watch title fallback domain", "vidhub1.cc".equals(UserData.recordWatch(new ArrayList<>(), untitledWatch).get(0).title));
        check("watch empty ignored", UserData.recordWatch(watchHistory, new WatchRecord()).size() == 2);
        check("watch find", UserData.findWatch(watchHistory, UserData.recordId(watch1.pageUrl)) != null
                && UserData.findWatch(watchHistory, "missing") == null);
        List<WatchRecord> removedWatch = UserData.removeWatch(watchHistory, UserData.recordId(watch1.pageUrl));
        check("watch remove", removedWatch.size() == 1 && "https://vidhub1.cc/v/2".equals(removedWatch.get(0).pageUrl));
        List<WatchRecord> manyWatch = new ArrayList<>();
        for (int i = 0; i < 35; i++) {
            WatchRecord record = new WatchRecord();
            record.pageUrl = "https://vidhub1.cc/v/" + i;
            record.title = "剧 " + i;
            manyWatch.add(record);
        }
        List<WatchRecord> cappedWatch = UserData.normalizeWatchHistory(manyWatch);
        check("watch cap 30", cappedWatch.size() == 30 && "https://vidhub1.cc/v/0".equals(cappedWatch.get(0).pageUrl));
        check("watch normalize skips empty", UserData.normalizeWatchHistory(Collections.singletonList(new WatchRecord())).isEmpty());
        WatchRecord dupWatchA = new WatchRecord();
        dupWatchA.pageUrl = watch1.pageUrl;
        dupWatchA.title = "A";
        WatchRecord dupWatchB = new WatchRecord();
        dupWatchB.pageUrl = watch1.pageUrl;
        dupWatchB.title = "B";
        List<WatchRecord> dedupedWatch = UserData.normalizeWatchHistory(java.util.Arrays.asList(dupWatchA, dupWatchB));
        check("watch normalize dedupe", dedupedWatch.size() == 1 && "A".equals(dedupedWatch.get(0).title));
    }

    private static List<FavoriteSite> oldDefaultSites() {
        List<FavoriteSite> sites = new ArrayList<>();
        sites.add(new FavoriteSite("哔哩哔哩", "https://www.bilibili.com/"));
        sites.add(new FavoriteSite("腾讯视频", "https://v.qq.com/"));
        sites.add(new FavoriteSite("芒果 TV", "https://www.mgtv.com/"));
        sites.add(new FavoriteSite("优酷", "https://www.youku.com/"));
        sites.add(new FavoriteSite("抖音", "https://www.douyin.com/"));
        sites.add(new FavoriteSite("YouTube", "https://m.youtube.com/"));
        return sites;
    }
}
