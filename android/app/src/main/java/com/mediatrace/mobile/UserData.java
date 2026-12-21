package com.mediatrace.mobile;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 常用网站与投屏记录的默认值、规范化、去重与数量限制（纯 Java）。
 * 与鸿蒙端 UserData.ets 的行为保持一致；持久化由各端 Prefs 负责。
 */
public class UserData {
    public static final int MAX_SITES = 30;
    public static final int MAX_HISTORY = 30;

    public static List<FavoriteSite> defaultSites() {
        List<FavoriteSite> sites = new ArrayList<>();
        sites.add(new FavoriteSite("哔哩哔哩", "https://www.bilibili.com/"));
        sites.add(new FavoriteSite("腾讯视频", "https://v.qq.com/"));
        sites.add(new FavoriteSite("芒果 TV", "https://www.mgtv.com/"));
        sites.add(new FavoriteSite("优酷", "https://www.youku.com/"));
        sites.add(new FavoriteSite("抖音", "https://www.douyin.com/"));
        sites.add(new FavoriteSite("YouTube", "https://m.youtube.com/"));
        return sites;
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

    /** 由媒体地址生成稳定的记录 ID（同一地址重复投屏会更新原记录）。 */
    public static String recordId(String url) {
        String value = url == null ? "" : url;
        return Integer.toHexString(value.hashCode()) + "-" + Integer.toHexString(value.length());
    }

    private static CastRecord copyOf(CastRecord source) {
        CastRecord copy = new CastRecord();
        copy.id = source.id == null ? "" : source.id;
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

    /** 清洗历史列表：丢弃无效记录、按地址去重（保留靠前的）、补全 ID 与域名，最多 MAX_HISTORY 条。 */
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
            result.add(clean);
            if (result.size() >= MAX_HISTORY) break;
        }
        return result;
    }

    /** 新增一次投屏记录：放在最前面，同一媒体地址的旧记录被替换，最多 MAX_HISTORY 条。 */
    public static List<CastRecord> recordCast(List<CastRecord> existing, CastRecord record) {
        List<CastRecord> result = new ArrayList<>();
        if (record == null || record.url == null || record.url.trim().isEmpty()) {
            if (existing != null) result.addAll(existing);
            return result;
        }
        CastRecord clean = copyOf(record);
        clean.id = recordId(clean.url);
        if (clean.domain.isEmpty()) clean.domain = hostOf(clean.url);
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
}
