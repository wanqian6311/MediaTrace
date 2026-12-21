package com.mediatrace.mobile;

/** 首页“常用网站”中的一条记录（名称 + 地址）。 */
public class FavoriteSite {
    public String name = "";
    public String url = "";

    public FavoriteSite() {
    }

    public FavoriteSite(String name, String url) {
        this.name = name == null ? "" : name;
        this.url = url == null ? "" : url;
    }
}
