package com.mediatrace.mobile;

/** 一条观看记录：在应用内观看过的视频（页面地址 + 视频名称），名称可手动修改。 */
public class WatchRecord {
    public String id = "";
    public String title = "";         // 视频名称（自动取页面标题，可手动修改）
    public boolean titleEdited = false;
    public String pageUrl = "";
    public String url = "";           // 最近播放的媒体地址（可能为空）
    public String kind = "";          // m3u8 / mp4 / flv / m4s / stream / youtube
    public String domain = "";
    public Double duration;
    public long watchedAt;
}
