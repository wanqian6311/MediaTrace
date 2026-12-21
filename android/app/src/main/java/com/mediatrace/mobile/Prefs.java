package com.mediatrace.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 设置与设备列表的本地持久化（对应扩展 storage.local 中的 dlna* 设置）。 */
public class Prefs {
    private final SharedPreferences sp;

    public Prefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences("mediatrace", Context.MODE_PRIVATE);
    }

    public boolean isDetectionEnabled() { return sp.getBoolean("detectionEnabled", true); }

    public void setDetectionEnabled(boolean value) {
        sp.edit().putBoolean("detectionEnabled", value).apply();
    }

    public boolean isAdBlockEnabled() { return sp.getBoolean("adBlockEnabled", true); }

    public void setAdBlockEnabled(boolean value) {
        sp.edit().putBoolean("adBlockEnabled", value).apply();
    }

    public List<DlnaDevice> getDevices() {
        List<DlnaDevice> devices = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(sp.getString("dlnaDevices", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                DlnaDevice device = new DlnaDevice();
                device.id = o.optString("id", "");
                device.name = o.optString("name", "DLNA 设备");
                device.location = o.optString("location", "");
                device.controlURL = o.optString("controlURL", "");
                device.host = o.optString("host", "");
                device.manual = o.optBoolean("manual", false);
                if (!device.id.isEmpty() && !device.controlURL.isEmpty()) devices.add(device);
            }
        } catch (Exception ignored) { /* 损坏的缓存按空列表处理 */ }
        return devices;
    }

    public void saveDevices(List<DlnaDevice> devices) {
        JSONArray array = new JSONArray();
        Set<String> seen = new LinkedHashSet<>();
        for (DlnaDevice device : devices) {
            if (device == null || device.id == null || device.id.isEmpty()) continue;
            if (device.controlURL == null || device.controlURL.isEmpty()) continue;
            if (!seen.add(device.id)) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("id", device.id);
                o.put("name", device.name == null ? "DLNA 设备" : device.name);
                o.put("location", device.location == null ? "" : device.location);
                o.put("controlURL", device.controlURL);
                o.put("host", device.host == null ? "" : device.host);
                o.put("manual", device.manual);
                array.put(o);
            } catch (Exception ignored) { /* JSON 异常不会发生 */ }
        }
        sp.edit().putString("dlnaDevices", array.toString()).apply();
    }

    public String getSelectedDeviceId() {
        String id = sp.getString("dlnaSelectedDeviceId", null);
        return id == null || id.isEmpty() ? null : id;
    }

    public void setSelectedDeviceId(String id) {
        sp.edit().putString("dlnaSelectedDeviceId", id == null ? "" : id).apply();
    }

    public boolean isRememberDevice() { return sp.getBoolean("dlnaRememberDevice", true); }

    public void setRememberDevice(boolean value) { sp.edit().putBoolean("dlnaRememberDevice", value).apply(); }

    public boolean isAutoCastNext() { return sp.getBoolean("dlnaAutoCastNext", false); }

    public void setAutoCastNext(boolean value) { sp.edit().putBoolean("dlnaAutoCastNext", value).apply(); }

    public Set<String> getConnectedDeviceIds() {
        Set<String> ids = new LinkedHashSet<>();
        try {
            JSONArray array = new JSONArray(sp.getString("dlnaConnectedDeviceIds", "[]"));
            for (int i = 0; i < array.length(); i++) {
                String id = array.optString(i, "");
                if (!id.isEmpty()) ids.add(id);
            }
        } catch (Exception ignored) { /* 忽略损坏数据 */ }
        return ids;
    }

    public void saveConnectedDeviceIds(Set<String> ids) {
        JSONArray array = new JSONArray();
        for (String id : ids) array.put(id);
        sp.edit().putString("dlnaConnectedDeviceIds", array.toString()).apply();
    }

    // ---------------------------------------------------------------------
    // 首页常用网站与投屏记录（对应鸿蒙 Prefs.ets 的同名方法）
    // ---------------------------------------------------------------------

    /** 读取常用网站；从未保存过或数据损坏时返回默认站点列表（保存空列表则返回空列表）。 */
    public List<FavoriteSite> getSites() {
        String raw = sp.getString("favoriteSites", null);
        if (raw == null) return UserData.defaultSites();
        try {
            JSONArray array = new JSONArray(raw);
            List<FavoriteSite> sites = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                sites.add(new FavoriteSite(o.optString("name", ""), o.optString("url", "")));
            }
            List<FavoriteSite> normalized = UserData.normalizeSites(sites);
            // 旧版本保存的默认 6 个站点：升级后自动替换为新的默认站点（仅 VidHub）
            if (UserData.isLegacyDefaultSites(normalized)) {
                List<FavoriteSite> migrated = UserData.defaultSites();
                saveSites(migrated);
                return migrated;
            }
            return normalized;
        } catch (Exception e) {
            return UserData.defaultSites();
        }
    }

    public void saveSites(List<FavoriteSite> sites) {
        JSONArray array = new JSONArray();
        for (FavoriteSite site : UserData.normalizeSites(sites)) {
            try {
                JSONObject o = new JSONObject();
                o.put("name", site.name);
                o.put("url", site.url);
                array.put(o);
            } catch (Exception ignored) { /* JSON 异常不会发生 */ }
        }
        sp.edit().putString("favoriteSites", array.toString()).apply();
    }

    public List<CastRecord> getCastHistory() {
        String raw = sp.getString("castHistory", null);
        List<CastRecord> records = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return records;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                CastRecord record = new CastRecord();
                record.title = o.optString("title", "");
                record.titleEdited = o.optBoolean("titleEdited", false);
                record.url = o.optString("url", "");
                record.audioUrl = o.optString("audioUrl", "");
                record.kind = o.optString("kind", "");
                record.domain = o.optString("domain", "");
                record.pageUrl = o.optString("pageUrl", "");
                record.duration = o.has("duration") && !o.isNull("duration") ? o.optDouble("duration", 0) : null;
                record.deviceName = o.optString("deviceName", "");
                record.castAt = o.optLong("castAt", 0);
                JSONObject headers = o.optJSONObject("headers");
                if (headers != null) {
                    Iterator<String> keys = headers.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        String value = headers.optString(key, "");
                        if (!key.isEmpty() && !value.isEmpty()) record.headers.put(key, value);
                    }
                }
                records.add(record);
            }
            return UserData.normalizeHistory(records);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public void saveCastHistory(List<CastRecord> records) {
        JSONArray array = new JSONArray();
        for (CastRecord record : UserData.normalizeHistory(records)) {
            try {
                JSONObject o = new JSONObject();
                o.put("title", record.title);
                o.put("titleEdited", record.titleEdited);
                o.put("url", record.url);
                o.put("audioUrl", record.audioUrl);
                o.put("kind", record.kind);
                o.put("domain", record.domain);
                o.put("pageUrl", record.pageUrl);
                o.put("duration", record.duration == null ? JSONObject.NULL : record.duration);
                o.put("deviceName", record.deviceName);
                o.put("castAt", record.castAt);
                JSONObject headers = new JSONObject();
                for (Map.Entry<String, String> entry : record.headers.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) continue;
                    if (entry.getKey().isEmpty() || entry.getValue().isEmpty()) continue;
                    headers.put(entry.getKey(), entry.getValue());
                }
                o.put("headers", headers);
                array.put(o);
            } catch (Exception ignored) { /* JSON 异常不会发生 */ }
        }
        sp.edit().putString("castHistory", array.toString()).apply();
    }

    public List<WatchRecord> getWatchHistory() {
        String raw = sp.getString("watchHistory", null);
        List<WatchRecord> records = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return records;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                WatchRecord record = new WatchRecord();
                record.title = o.optString("title", "");
                record.titleEdited = o.optBoolean("titleEdited", false);
                record.pageUrl = o.optString("pageUrl", "");
                record.url = o.optString("url", "");
                record.kind = o.optString("kind", "");
                record.domain = o.optString("domain", "");
                record.duration = o.has("duration") && !o.isNull("duration") ? o.optDouble("duration", 0) : null;
                record.watchedAt = o.optLong("watchedAt", 0);
                records.add(record);
            }
            return UserData.normalizeWatchHistory(records);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public void saveWatchHistory(List<WatchRecord> records) {
        JSONArray array = new JSONArray();
        for (WatchRecord record : UserData.normalizeWatchHistory(records)) {
            try {
                JSONObject o = new JSONObject();
                o.put("title", record.title);
                o.put("titleEdited", record.titleEdited);
                o.put("pageUrl", record.pageUrl);
                o.put("url", record.url);
                o.put("kind", record.kind);
                o.put("domain", record.domain);
                o.put("duration", record.duration == null ? JSONObject.NULL : record.duration);
                o.put("watchedAt", record.watchedAt);
                array.put(o);
            } catch (Exception ignored) { /* JSON 异常不会发生 */ }
        }
        sp.edit().putString("watchHistory", array.toString()).apply();
    }
}
