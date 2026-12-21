# MediaTrace 安卓版（非官方移植）

> 本目录是基于 [MediaTrace](https://github.com/suaptv/MediaTrace)（原作者：**Su Plus**）开源方法的**修改版本**，不是官方原始版本，仅限非商业使用，不得用于人工智能或机器学习数据训练。原项目名称、来源、版权与《使用与授权声明》见仓库根目录 [`README.md`](../README.md) 的“来源与版权”“使用与授权声明”章节。

在应用内打开网页（内置浏览器），自动发现当前网页的 M3U8 / MP4 / FLV / M4S / 分片流地址，并投屏到局域网 DLNA 设备（电视、投影、播放器）。发现与投屏思路与上游浏览器扩展一致，只是把“扩展 + Native Host”合并进了一个 App。

## 相对上游的修改

- 新增安卓端应用：WebView 内置浏览器 + 请求拦截 / 注入脚本媒体发现 + SSDP / SOAP DLNA 投屏 + 底部控制条。
- 新增网页视频全屏：`MainActivity` 的 `MtChromeClient` 实现 `onShowCustomView` / `onHideCustomView`，全屏时把视频视图放入 `fullscreen_container`，隐藏系统栏并切到横屏，返回键或播放器退出全屏时恢复。
- 新增应用内广告拦截（`AdBlocker.java` + `assets/adblock.txt`，AdGuard / ABP 规则子集）。
- 新增首页可手动编辑的“常用网站”（默认仅保留 VidHub <https://vidhub1.cc/>，可手动添加）、自动记录的“观看记录”与“投屏记录”（视频名称可手动修改，支持打开观看 / 一键投屏 / 改名 / 删除 / 清空，本地持久化）。
- 新增不依赖 Gradle 的 APK 构建脚本、固定调试签名、版本号管理与 JVM 单元测试。
- 移除上游浏览器扩展、Safari 工程、Windows Native Host 与安装包脚本（原功能由本应用替代）。

## 功能

- **内置浏览器**：地址栏（输入网址或搜索内容）、前进 / 后退 / 刷新 / 首页、进度条、JS 弹窗处理；可在应用内直接打开视频网页观看与投屏。
- **网页视频全屏**：网页播放器点全屏按钮触发 `WebChromeClient.onShowCustomView`，视频铺满屏幕并自动横屏、隐藏系统栏与屏幕常亮；按返回键或播放器退出全屏按钮（`onHideCustomView`）恢复界面与方向。
- **常用网站**：首页“常用网站”默认仅保留 **VidHub（<https://vidhub1.cc/>）**，点“编辑”可手动添加、修改、删除、恢复默认（网址自动补全 `https://` 并校验，最多 30 个）；`UserData.java` 负责规范化与去重，`Prefs.java` 以 JSON 持久化（旧版本默认 6 个站点自动迁移为仅 VidHub），`MainActivity` 通过 `window.MT.setState` 同步到首页。
- **观看记录**：在应用内播放视频（`inject.js` 监听 `playing` 事件上报 `VIDEO_PLAYING`，并上报 `PAGE_TITLE` 页面标题）或投屏成功后自动记录页面地址、**视频名称**、类型、时长与时间；首页“观看记录”位于常用网站下方，可**打开观看**、**改名**、删除单条或清空（同一页面只保留最新一条，最多 30 条，手动改过的名称不会被覆盖）。
- **投屏记录**：每次投屏成功自动记录媒体地址、**视频名称**、类型、时长、请求头与设备；首页“投屏记录”位于观看记录下方，可**一键投屏**到当前选择的设备、**改名**、删除单条或清空（同一地址只保留最新一条，最多 30 条）。
- **自动检测**：开关持久化；开启后监测 M3U8、MP4、FLV、M4S、TS 分片等媒体地址。
- **媒体列表**：类型徽标、时长 / 清晰度 / 直播标识、域名、完整地址、解析状态（HLS 点播/直播、已读取元数据 KB 数、合并音视频轨等）、**投屏**、**复制地址**、**清空**（清空后抑制旧地址直到页面切换）。
- **投屏设备**：SSDP 自动搜索（附搜索日志）、手动添加 `description.xml` 或 AVTransport Control URL、选择 / 记住设备、删除设备、**下一集投屏**。
- **投屏控制**：底部控制条显示设备名与进度（每 4 秒查询 `GetPositionInfo`）、拖动进度条发送 `Seek(REL_TIME)`、停止投屏（发送 `Stop`）。
- **广告拦截**：内置 `assets/adblock.txt` 规则（AdGuard / Adblock Plus 语法子集，165 条）；`AdBlocker.java` 解析规则，`shouldInterceptRequest` 对广告 / 追踪请求返回空响应（主文档与媒体地址永不拦截），并向页面注入 CSS + MutationObserver 隐藏广告元素；媒体面板顶部有开关（默认开启）与已拦截数量显示。

## 与上游方法的对应关系

| 上游 MediaTrace | 安卓版实现 |
| --- | --- |
| `background.js` 中 `webRequest` 监听请求与响应头 | `MainActivity.MtWebViewClient.shouldInterceptRequest` 捕获请求，按 URL 分类并记录请求头 |
| `src/content.js`（DOM / 资源计时 / History / B 站 DASH） | `assets/inject.js`：DOM 扫描、`PerformanceObserver`、History 钩子、B 站 `playurlSSRData`/`__playinfo__` 解析 |
| `src/adapters/traffic-main.js`（fetch/XHR 钩子） | `assets/inject.js` 中的 `fetch` / `XMLHttpRequest` 钩子 |
| `src/core/media.js` | `MediaCore.java`（分类、轨道推断、分组键、腾讯/优酷/YouTube/抖音规则、M3U8 解析、FLV onMetaData、MP4 mvhd）+ `MediaProbe.java`（时长/分片探测） |
| `src/core/dlna.js` | `DlnaCore.java`（请求头规范化、页面默认 Referer/Origin、DIDL-Lite 含 `mt:HttpHeaders`、SOAP 信封、设备描述解析、进度解析） |
| `native-host/Program.cs`（SSDP / SOAP / 带请求头取流） | `DlnaClient.java`（`MulticastSocket` 逐网卡 SSDP、`HttpURLConnection` SOAP 与 Range 请求） |
| `background.js` 的 store、分片归组、M4S 延迟归类、B 站音视频配对、清空抑制 | `MediaStore.java` |
| `src/popup/*` | `MainActivity.java` + `res/layout/*` + `MediaAdapter` / `DeviceAdapter` |

说明：上游“顶层页面切换时按时间边界筛选条目”的批处理被简化为“页面地址变化即清空上一页结果”；移动 UA 下部分站点会返回移动版页面，行为可能与桌面浏览器不同。

## 目录结构

```text
android/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── assets/inject.js          # 页面注入脚本（安卓与鸿蒙共用同一份）
│   ├── assets/adblock.txt        # 广告拦截规则（AdGuard / ABP 语法子集，与鸿蒙共用）
│   ├── assets/home.html          # 内置首页（常用网站编辑、观看记录、投屏记录一键投屏，与鸿蒙共用）
│   ├── java/com/mediatrace/mobile/
│   │   ├── MainActivity.java     # 浏览器 + 面板 + 投屏控制 + 首页数据桥接
│   │   ├── MediaCore.java        # 媒体识别/解析（纯 Java）
│   │   ├── MediaProbe.java       # M3U8/MP4/FLV 探测（纯 Java）
│   │   ├── MediaStore.java       # 结果仓库与配对逻辑（纯 Java）
│   │   ├── MediaItem.java
│   │   ├── DlnaCore.java         # DLNA 协议辅助（纯 Java）
│   │   ├── DlnaClient.java       # SSDP/SOAP/HTTP（纯 Java）
│   │   ├── AdBlocker.java        # 广告拦截规则解析与匹配（纯 Java）
│   │   ├── UserData.java         # 常用网站、观看记录与投屏记录的默认值/规范化/去重/改名（纯 Java）
│   │   ├── FavoriteSite.java / CastRecord.java / WatchRecord.java
│   │   ├── DlnaDevice.java
│   │   ├── Prefs.java            # 设置、设备、常用网站、观看记录与投屏记录持久化
│   │   ├── MediaAdapter.java / DeviceAdapter.java
│   └── res/                      # 布局、颜色、样式、图标
├── tests/CoreTests.java          # 与上游 test/*.test.js 对齐的 JVM 单元测试
├── tools/build_apk.sh            # 不依赖 Gradle 的 APK 构建脚本
├── tools/test_core.sh            # 运行核心库单元测试
├── keystore/mediatrace-debug.jks # 调试签名（CI 与本地构建共用，保证签名一致）
├── build.gradle.kts / settings.gradle.kts / app/build.gradle.kts
└── dist/                         # 构建输出目录（不提交到仓库，APK 由 Actions 发布到 Releases）
```

## 构建

环境要求：JDK 17+（`javac`、`java`、`jar`、`keytool`）；Android SDK 已安装 `platforms;android-34` 与 `build-tools;35.0.0`（`aapt2`、`zipalign`、`d8`、`apksigner`）。纯 Android 框架 API 实现，不依赖 AndroidX 或其它第三方库。

### 方式一：命令行脚本（本仓库与 GitHub Actions 均使用此方式）

```bash
# Git Bash / macOS / Linux
export ANDROID_HOME=/path/to/Android/Sdk      # 默认取 %LOCALAPPDATA%\Android\Sdk
export JAVA_HOME=/path/to/jdk17+
cd android
./tools/build_apk.sh
# 产物：android/dist/MediaTrace-Android.apk（默认使用 keystore/mediatrace-debug.jks 调试签名，可直接 adb install）
```

- 版本号读取仓库根目录 `VERSION`（`主.次.修订`），`versionName` 取该值，`versionCode` 自动按 `主*10000 + 次*100 + 修订` 计算；可用环境变量 `VERSION_NAME` / `VERSION_CODE` 覆盖。
- 默认签名：`keystore/mediatrace-debug.jks`（storepass / keypass 均为 `android`，alias `mediatrace`）。使用自己的签名：`MT_KEYSTORE=... MT_KEYSTORE_PASS=... MT_KEY_ALIAS=... MT_KEY_PASS=... ./tools/build_apk.sh`。
- 推送 `v*` 标签后，GitHub Actions（`.github/workflows/release.yml`）会自动执行测试、构建并把 APK 上传到 Releases。

Windows PowerShell 也可以直接调用 Git Bash 执行上述脚本；如果 `build-tools;34.0.0` 的 `d8` 在较新 JDK 上出现内部错误，请使用脚本默认的 `35.0.0`（可用 `BUILD_TOOLS_VERSION` 覆盖）。

### 方式二：Android Studio

1. 用 Android Studio 打开 `android/` 目录（Gradle 8.7+，AGP 8.5.2，compileSdk 34，minSdk 26）。
2. 等待 Sync 完成后连接手机（开启 USB 调试）或启动模拟器，点击 Run。
3. 或执行 `./gradlew assembleDebug` 生成 `app/build/outputs/apk/debug/app-debug.apk`。

### 核心逻辑单元测试（不需要 Android SDK）

```bash
cd android
./tools/test_core.sh
# 201 项断言：分类、YouTube/抖音/M4S 轨道、FLV onMetaData、MP4 mvhd、M3U8、腾讯/优酷分组、
# DIDL/SOAP/设备描述解析、M3U8/MP4 探测、分片归组、清空抑制、M4S 延迟归类、B 站音视频配对、
# 广告拦截（域名/例外/通配符/$third-party/元素隐藏/生成脚本/内置规则）、
# 常用网站（默认仅 VidHub/旧默认迁移/地址规范化/去重/上限/与首页一致）、
# 观看记录与投屏记录（新增/置顶/去重/查找/删除/上限/视频名称/改名/改名后不被覆盖）等
```

## 安装与使用

1. 安装 APK：从仓库 Releases 页面下载 `MediaTrace-Android.apk`（或按上文本地构建 / Android Studio 运行），首次启动会进入内置首页。
2. 在顶部地址栏输入视频网站地址，或点击首页站点 **VidHub**（<https://vidhub1.cc/>）在应用内打开并播放视频。
3. **编辑常用网站**：首页“常用网站”右上角点 **编辑** → 修改名称 / 网址、删除或 **＋ 添加网站**（可 **恢复默认**，仅保留 VidHub）→ **保存**；网址可只填 `example.com`，自动补全 `https://`。
4. 点击底部 **媒体 (n)** 打开媒体面板，选择地址点击 **投屏**；或点击 **复制地址** 自行使用。
5. 首次投屏需先选择设备：底部 **设备** → **刷新搜索**（手机与电视需在同一局域网）；搜不到时展开 **手动添加设备**，填写设备名和 `description.xml`（如 `http://192.168.0.112:9030/description.xml`）。
6. 投屏成功后底部出现控制条，可查看进度、拖动快进、停止；勾选 **下一集投屏** 后，页面切集发现新地址会自动投到所选设备。
7. **观看记录**：在应用内播放视频后自动记入首页“观看记录”（常用网站下方），显示视频名称（页面标题），可 **打开观看**、**改名**、单条 **删除** 或 **清空**（需二次确认）。
8. **投屏记录**：每次投屏成功后自动记入首页“投屏记录”（观看记录下方），显示视频名称并可 **改名**；点 **一键投屏** 直接发送到当前设备，也可单条 **删除** 或 **清空**（需二次确认）。

## 验证状态

- 已在本机与 GitHub Actions（ubuntu-latest，JDK 17，Android SDK `platforms;android-34` + `build-tools;35.0.0`）用 Android SDK 工具链完成 `aapt2` 编译、`javac` 编译、`d8` 生成 DEX、`zipalign`、`apksigner` 签名，`aapt2 dump badging` 确认包名 `com.mediatrace.mobile`、启动 Activity、权限与资源（`assets/inject.js`、`assets/home.html`、`assets/adblock.txt`）均正确。
- 核心库 201 项 JVM 断言全部通过（含 `AdBlocker` 与内置 `adblock.txt` 规则校验、`UserData` 常用网站 / 观看记录 / 投屏记录逻辑、视频名称修改及默认站点与首页一致性）；`inject.js` 在 Node 沙箱中通过 `tests/inject_test.js`（15 项断言）验证了资源计时、DOM 扫描、fetch/XHR 钩子、页面标题与播放上报、去重、重复注入守卫与双端资源（`inject.js`、`home.html`、`adblock.txt`）一致性；首页交互通过 `tests/home_test.js`（125 项断言）在模拟 DOM 中验证了常用网站编辑、观看记录打开 / 改名 / 删除 / 清空、投屏记录一键投屏 / 改名 / 删除 / 清空与桥消息一致性。
- **未在真机或模拟器上实际运行**（本机未安装模拟器系统镜像），WebView 版本差异、具体网站兼容性需以真机为准。

## 已知限制

- 不支持受 DRM 保护的视频，也不会绕过登录、付费或网站访问控制；Blob/MSE、短时效签名地址可能无法复制或投屏。
- 投屏时由电视直接访问媒体地址：带自定义请求头的媒体通过 DIDL-Lite 的 `mt:HttpHeaders` 传递 Referer/Origin/User-Agent/Cookie/Authorization，但并非所有电视都识别该扩展；部分站点需要登录态或校验请求头，可能只能在 App 内播放、无法在电视上播放。B 站 DASH 的 `m4s + CurrentAudioURI` 仅部分设备支持。
- 观看记录与投屏记录保存在本机，卸载或清除应用数据后丢失；投屏记录保存的媒体地址可能带短时效签名（`token` / `expire` 等），过期后一键投屏会失败，重新在网页播放并投屏即可生成新记录。
- 观看记录依赖页面标题（`document.title`）作为视频名称，部分站点标题可能包含站点名或与视频名不完全一致，可在首页点 **改名** 手动修改（修改后不会被再次观看覆盖）。
- 安卓系统 WebView 对 HLS（m3u8）原生播放支持有限，页面可能无法直接播放 m3u8，但地址发现、复制与投屏不受影响。
- 未移植上游 iOS 专用的 AirPlay `.local` 地址查找；移动 UA 下部分站点返回移动页，可用站点菜单切换桌面版或期待后续适配。
- 仅使用 `addJavascriptInterface` 暴露一个 `post(String)` 方法，只解析固定的检测消息类型（含首页的 `SAVE_SITES` / `CAST_HISTORY` / `DELETE_HISTORY` / `CLEAR_HISTORY` / `RENAME_HISTORY` / `OPEN_WATCH` / `RENAME_WATCH` / `DELETE_WATCH` / `CLEAR_WATCH` 与 `PAGE_TITLE` / `VIDEO_PLAYING`），不执行网页传入的代码。
- 广告拦截为内置精简规则，不支持脚本注入（`##+js(...)`）与复杂选项；同域广告、视频贴片广告可能无法完全去除，误伤页面时可在媒体面板关闭 **广告拦截**。
