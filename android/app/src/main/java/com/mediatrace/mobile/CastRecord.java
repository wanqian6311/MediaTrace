package com.mediatrace.mobile;

import java.util.LinkedHashMap;
import java.util.Map;

/** 一条投屏记录：保存成功投屏过的媒体地址、视频名称、请求头与设备，供首页“一键投屏”复用。 */
public class CastRecord {
    public String id = "";
    public String title = "";         // 视频名称（自动取页面标题，可手动修改）
    public boolean titleEdited = false;
    public String url = "";
    public String audioUrl = "";
    public String kind = "";          // m3u8 / mp4 / flv / m4s / stream / youtube
    public String domain = "";
    public String pageUrl = "";
    public Double duration;
    public Map<String, String> headers = new LinkedHashMap<>();
    public String deviceName = "";
    public long castAt;
}
