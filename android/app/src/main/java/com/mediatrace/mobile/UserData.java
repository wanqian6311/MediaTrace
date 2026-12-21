package com.mediatrace.mobile;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 常用网站、观看记录与投屏记录的默认值、规范化、去重与数量限制（纯 Java）。
 * 与鸿蒙端 UserData.ets 的行为保持一致；持久化由各端 Prefs 负责。
 */
public class UserData {
    public static final int MAX_SITES = 30;
    public static final int MAX_HISTORY = 30;
    public static final int MAX_WATCH = 30;
    public static final int MAX_TITLE = 80;

    /** 旧版本默认的 6 个站点地址；升级时若本机仍保存着这份默认列表，则替换为新的默认站点。 */
    public static final String[] LEGACY_DEFAULT_SITE_URLS = {
            "https://www.bilibili.com/",
            "https://v.qq.com/",
            "https://www.mgtv.com/",
            "https://www.youku.com/",
            "https://www.douyin.com/",
            "https://m.youtube.com/"
    };

    public static List<FavoriteSite> defaultSites() {
        List<FavoriteSite> sites = new ArrayList<>();
        sites.add(new FavoriteSite("VidHub", "https://vidhub1.cc/"));
        return sites;
    }

    /** 判断一组站点是否正好是旧版本的 6 个默认站点（用于一次性迁移到新的默认站点）。 */
    public static boolean isLegacyDefaultSites(List<FavoriteSite> sites) {
        if (sites == null || sites.size() != LEGACY_DEFAULT_SITE_URLS.length) return false;
        Map<String, Boolean> legacy = new LinkedHashMap<>();
        for (String url : LEGACY_DEFAULT_SITE_URLS) legacy.put(url, Boolean.TRUE);
        Map<String, Boolean> current = new LinkedHashMap<>();
        for (FavoriteSite site : sites) {
            if (site == null) return false;
            String url = normalizeSiteUrl(site.url);
            if (url == null || !legacy.containsKey(url)) return false;
            current.put(url, Boolean.TRUE);
        }
        return current.size() == legacy.size();
    }

    /** 规范化用户输入的网站地址：补全 https://，只接受 http/https；无效返回 null。 */
    public static String normalizeSiteUrl(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.isEmpty() || value.length() > 2048) return null;
        if (value.startsWith("//")) value = "https:" + value;
        String lower = value.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            if (value.indexOf("://") >= 0) return null;
            if (value.indexOf(' ') >= 0 || value.indexOf('\t') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
                return null;
            }
            if (value.indexOf('.') < 0 && !lower.startsWith("localhost")) return null;
            value = "https://" + value;
        }
        try {
            URL parsed = new URL(value);
            String protocol = parsed.getProtocol() == null ? "" : parsed.getProtocol().toLowerCase(Locale.ROOT);
            if (!"http".equals(protocol) && !"https".equals(protocol)) return null;
            String host = parsed.getHost();
            if (host == null || host.isEmpty()) return null;
            return value;
        } catch (MalformedURLException e) {
            return null;
        }
    }

    /** 取地址的主机名（小写、去掉开头的 www.）；解析失败返回空字符串。 */
    public static String hostOf(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return "";
        try {
            String host = new URL(rawUrl).getHost();
            if (host == null) return "";
            host = host.toLowerCase(Locale.ROOT);
            if (host.startsWith("www.")) host = host.substring(4);
            return host;
        } catch (MalformedURLException e) {
            return "";
        }
    }

    /** 过滤无效地址、按地址去重、补全空名称，最多保留 MAX_SITES 条。 */
    public static List<FavoriteSite> normalizeSites(List<FavoriteSite> input) {
        List<FavoriteSite> result = new ArrayList<>();
        if (input == null) return result;
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (FavoriteSite site : input) {
            if (site == null) continue;
            String url = normalizeSiteUrl(site.url);
            if (url == null) continue;
            if (seen.containsKey(url)) continue;
            seen.put(url, Boolean.TRUE);
            String name = site.name == null ? "" : site.name.trim();
            if (name.length() > 40) name = name.substring(0, 40);
            if (name.isEmpty()) name = hostOf(url);
            result.add(new FavoriteSite(name, url));
            if (result.size() >= MAX_SITES) break;
        }
        return result;
    }

    /** 规范化视频名称：合并空白、去首尾空格、最多 MAX_TITLE 个字符；为空时使用 fallback。 */
    public static String normalizeTitle(String raw, String fallback) {
        String value = raw == null ? "" : raw.replaceAll("\\s+", " ").trim();
        if (value.length() > MAX_TITLE) value = value.substring(0, MAX_TITLE).trim();
        if (!value.isEmpty()) return value;
        String alt = fallback == null ? "" : fallback.replaceAll("\\s+", " ").trim();
        if (alt.length() > MAX_TITLE) alt = alt.substring(0, MAX_TITLE).trim();
        return alt.isEmpty() ? "未命名视频" : alt;
    }

    /** 由媒体地址或页面地址生成稳定的记录 ID（同一地址重复投屏 / 观看会更新原记录）。 */
    public static String recordId(String url) {
        String value = url == null ? "" : url;
        return Integer.toHexString(value.hashCode()) + "-" + Integer.toHexString(value.length());
    }

    // ---------------------------------------------------------------------
    // 投屏记录
    // ---------------------------------------------------------------------

    private static CastRecord copyOf(CastRecord source) {
        CastRecord copy = new CastRecord();
        copy.id = source.id == null ? "" : source.id;
        copy.title = source.title == null ? "" : source.title;
        copy.titleEdited = source.titleEdited;
        copy.url = source.url == null ? "" : source.url.trim();
        copy.audioUrl = source.audioUrl == null ? "" : source.audioUrl;
        copy.kind = source.kind == null ? "" : source.kind;
        copy.domain = source.domain == null ? "" : source.domain;
        copy.pageUrl = source.pageUrl == null ? "" : source.pageUrl;
        copy.duration = source.duration;
        copy.deviceName = source.deviceName == null ? "" : source.deviceName;
        copy.castAt = source.castAt;
        if (source.headers != null) {
            for (Map.Entry<String, String> entry : source.headers.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                if (entry.getKey().isEmpty() || entry.getValue().isEmpty()) continue;
                copy.headers.put(entry.getKey(), entry.getValue());
            }
        }
        return copy;
    }

    /** 清洗投屏记录：丢弃无效记录、按地址去重（保留靠前的）、补全 ID / 域名 / 视频名称，最多 MAX_HISTORY 条。 */
    public static List<CastRecord> normalizeHistory(List<CastRecord> input) {
        List<CastRecord> result = new ArrayList<>();
        if (input == null) return result;
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (CastRecord record : input) {
            if (record == null || record.url == null || record.url.trim().isEmpty()) continue;
            CastRecord clean = copyOf(record);
            clean.id = recordId(clean.url);
            if (seen.containsKey(clean.id)) continue;
            seen.put(clean.id, Boolean.TRUE);
            if (clean.domain.isEmpty()) clean.domain = hostOf(clean.url);
            clean.title = normalizeTitle(clean.title, clean.domain);
            result.add(clean);
            if (result.size() >= MAX_HISTORY) break;
        }
        return result;
    }

    /** 新增一次投屏记录：放在最前面，同一媒体地址的旧记录被替换（手动修改过的视频名称保留），最多 MAX_HISTORY 条。 */
    public static List<CastRecord> recordCast(List<CastRecord> existing, CastRecord record) {
        List<CastRecord> result = new ArrayList<>();
        if (record == null || record.url == null || record.url.trim().isEmpty()) {
            if (existing != null) result.addAll(existing);
            return result;
        }
        CastRecord clean = copyOf(record);
        clean.id = recordId(clean.url);
        if (clean.domain.isEmpty()) clean.domain = hostOf(clean.url);
        CastRecord previous = findRecord(existing, clean.id);
        if (previous != null && previous.titleEdited) {
            clean.title = previous.title;
            clean.titleEdited = true;
        } else {
            clean.title = normalizeTitle(clean.title, clean.domain);
            clean.titleEdited = false;
        }
        result.add(clean);
        if (existing != null) {
            for (CastRecord item : existing) {
                if (item == null || item.url == null || item.url.trim().isEmpty()) continue;
                if (item.url.trim().equals(clean.url)) continue;
                result.add(item);
                if (result.size() >= MAX_HISTORY) break;
            }
        }
        return result;
    }

    /** 手动修改投屏记录的视频名称（titleEdited 置为 true，之后同一地址再次投屏不会覆盖）。 */
    public static List<CastRecord> renameCast(List<CastRecord> history, String id, String title) {
        List<CastRecord> result = new ArrayList<>();
        if (history == null) return result;
        for (CastRecord item : history) {
            if (item == null) continue;
            if (id != null && id.equals(item.id)) {
                CastRecord copy = copyOf(item);
                copy.title = normalizeTitle(title, item.title);
                copy.titleEdited = true;
                result.add(copy);
            } else {
                result.add(item);
            }
        }
        return result;
    }

    public static CastRecord findRecord(List<CastRecord> history, String id) {
        if (history == null || id == null || id.isEmpty()) return null;
        for (CastRecord record : history) {
            if (record != null && id.equals(record.id)) return record;
        }
        return null;
    }

    public static List<CastRecord> removeRecord(List<CastRecord> history, String id) {
        List<CastRecord> result = new ArrayList<>();
        if (history == null) return result;
        for (CastRecord record : history) {
            if (record == null) continue;
            if (id != null && id.equals(record.id)) continue;
            result.add(record);
        }
        return result;
    }

    // ---------------------------------------------------------------------
    // 观看记录
    // ---------------------------------------------------------------------

    private static WatchRecord copyWatchOf(WatchRecord source) {
        WatchRecord copy = new WatchRecord();
        copy.id = source.id == null ? "" : source.id;
        copy.title = source.title == null ? "" : source.title;
        copy.titleEdited = source.titleEdited;
        copy.pageUrl = source.pageUrl == null ? "" : source.pageUrl.trim();
        copy.url = source.url == null ? "" : source.url.trim();
        copy.kind = source.kind == null ? "" : source.kind;
        copy.domain = source.domain == null ? "" : source.domain;
        copy.duration = source.duration;
        copy.watchedAt = source.watchedAt;
        return copy;
    }

    private static String watchKey(WatchRecord record) {
        String page = record.pageUrl == null ? "" : record.pageUrl.trim();
        return page.isEmpty() ? (record.url == null ? "" : record.url.trim()) : page;
    }

    /** 清洗观看记录：丢弃无效记录、按页面地址去重（保留靠前的）、补全 ID / 域名 / 视频名称，最多 MAX_WATCH 条。 */
    public static List<WatchRecord> normalizeWatchHistory(List<WatchRecord> input) {
        List<WatchRecord> result = new ArrayList<>();
        if (input == null) return result;
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (WatchRecord record : input) {
            if (record == null) continue;
            String key = watchKey(record);
            if (key.isEmpty()) continue;
            WatchRecord clean = copyWatchOf(record);
            clean.id = recordId(key);
            if (seen.containsKey(clean.id)) continue;
            seen.put(clean.id, Boolean.TRUE);
            if (clean.domain.isEmpty()) clean.domain = hostOf(key);
            clean.title = normalizeTitle(clean.title, clean.domain);
            result.add(clean);
            if (result.size() >= MAX_WATCH) break;
        }
        return result;
    }

    /** 新增一次观看记录：放在最前面，同一页面的旧记录被替换（手动修改过的视频名称保留），最多 MAX_WATCH 条。 */
    public static List<WatchRecord> recordWatch(List<WatchRecord> existing, WatchRecord record) {
        List<WatchRecord> result = new ArrayList<>();
        if (record == null) {
            if (existing != null) result.addAll(existing);
            return result;
        }
        String key = watchKey(record);
        if (key.isEmpty()) {
            if (existing != null) result.addAll(existing);
            return result;
        }
        WatchRecord clean = copyWatchOf(record);
        clean.id = recordId(key);
        if (clean.domain.isEmpty()) clean.domain = hostOf(key);
        WatchRecord previous = findWatch(existing, clean.id);
        if (previous != null && previous.titleEdited) {
            clean.title = previous.title;
            clean.titleEdited = true;
        } else {
            clean.title = normalizeTitle(clean.title, clean.domain);
            clean.titleEdited = false;
        }
        result.add(clean);
        if (existing != null) {
            for (WatchRecord item : existing) {
                if (item == null) continue;
                String itemKey = watchKey(item);
                if (itemKey.isEmpty()) continue;
                if (recordId(itemKey).equals(clean.id)) continue;
                result.add(item);
                if (result.size() >= MAX_WATCH) break;
            }
        }
        return result;
    }

    /** 手动修改观看记录的视频名称（titleEdited 置为 true，之后同一页面再次观看不会覆盖）。 */
    public static List<WatchRecord> renameWatch(List<WatchRecord> history, String id, String title) {
        List<WatchRecord> result = new ArrayList<>();
        if (history == null) return result;
        for (WatchRecord item : history) {
            if (item == null) continue;
            if (id != null && id.equals(item.id)) {
                WatchRecord copy = copyWatchOf(item);
                copy.title = normalizeTitle(title, item.title);
                copy.titleEdited = true;
                result.add(copy);
            } else {
                result.add(item);
            }
        }
        return result;
    }

    public static WatchRecord findWatch(List<WatchRecord> history, String id) {
        if (history == null || id == null || id.isEmpty()) return null;
        for (WatchRecord record : history) {
            if (record != null && id.equals(record.id)) return record;
        }
        return null;
    }

    public static List<WatchRecord> removeWatch(List<WatchRecord> history, String id) {
        List<WatchRecord> result = new ArrayList<>();
        if (history == null) return result;
        for (WatchRecord record : history) {
            if (record == null) continue;
            if (id != null && id.equals(record.id)) continue;
            result.add(record);
        }
        return result;
    }
}
