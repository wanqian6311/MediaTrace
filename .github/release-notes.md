基于上游 MediaTrace（作者 Su Plus，<https://github.com/suaptv/MediaTrace>）开源方法移植的移动端版本：安卓与鸿蒙双端，应用内浏览器打开网页并投屏到 DLNA 设备。

> 本版本为**修改版**，非官方原始版本；仅限非商业使用，禁止人工智能 / 机器学习数据训练。详见仓库 README 中的《使用与授权声明》。

## 下载

| 文件 | 说明 |
| --- | --- |
| `MediaTrace-Android.apk` | 安卓安装包（调试签名，minSdk 26 / targetSdk 34，包名 `com.mediatrace.mobile`） |
| `MediaTrace-Harmony-Source-*.zip` | 鸿蒙版 ArkTS 工程源码，用 DevEco Studio 5.0+ 打开、配置签名后运行 |
| `SHA256SUMS.txt` | 以上文件的 SHA-256 校验和 |

## 使用

1. 安卓：安装 APK 后打开 App，在地址栏输入视频网站地址或点击首页站点，播放视频。
2. 点底部“媒体 (n)”查看已发现的地址，点“投屏”或“复制地址”。
3. 先在“设备”页“刷新搜索”查找局域网 DLNA 设备，搜不到可手动添加 `http://电视IP:端口/description.xml`。
4. 去广告：安卓在底部“媒体 (n)”面板顶部、鸿蒙在底部栏切换“广告拦截 / 去广告”（默认开启），面板中显示已拦截的广告请求数量。

## 说明

- 不支持受 DRM 保护的视频，不绕过登录、付费或访问控制。
- 投屏由电视直接访问媒体地址，部分网站校验请求头，兼容性取决于电视。
- 鸿蒙版未在 Release 中提供 HAP 安装包：HarmonyOS NEXT 应用需要华为开发者签名，请下载源码后在 DevEco Studio 中配置签名并运行。
