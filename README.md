# MediaTrace 移动端（安卓 / 鸿蒙）

<p>
  <img src="https://github.com/wanqian6311/MediaTrace/actions/workflows/release.yml/badge.svg" alt="Build &amp; Release">
</p>

在手机 / 平板的应用内浏览器中打开视频网页，自动发现当前页面的 **M3U8 · MP4 · FLV · M4S · 网页媒体分片** 地址，并推送到局域网 **DLNA** 设备（电视、投影、播放器）。

> **修改版本声明**：本项目是基于 [MediaTrace](https://github.com/suaptv/MediaTrace)（原作者：**Su Plus**）开源方法移植的**移动端修改版本**，不是官方原始版本。原项目为浏览器扩展 + Native Host 形态；本仓库只保留安卓与鸿蒙两个端的实现，并沿用原项目的《使用与授权声明》（见文末）。原项目名称、署名与版权归原作者 **Su Plus** 所有；本仓库修改部分同样仅限非商业使用，禁止人工智能 / 机器学习数据训练。

---

## 来源与版权

- **原项目**：MediaTrace — 作者 **Su Plus**，仓库地址 <https://github.com/suaptv/MediaTrace>。原项目形态为 Chrome / Edge 浏览器扩展 + Native Host（SSDP / DLNA 转发），另含 Safari 工程；原项目的名称、源代码、文档、图片与《使用与授权声明》版权归原作者 **Su Plus** 所有。
- **本仓库**：[wanqian6311/MediaTrace](https://github.com/wanqian6311/MediaTrace)，是使用原项目开源方法实现的**安卓 + 鸿蒙移动端修改版本**，不是官方原始版本，与原作者不存在隶属、合作或背书关系。
- **版权保留**：本仓库保留了原项目名称、原作者署名、原项目链接与完整的《使用与授权声明》（见文末“使用与授权声明”），并在首页、安卓 / 鸿蒙子目录说明与 Release 说明中注明来源。修改或转载本仓库时，请同样保留上述署名与声明，并明确说明已经过修改。

## 修改内容

本仓库相对上游 MediaTrace 的改动如下：

| 类别 | 修改内容 |
| --- | --- |
| 新增安卓端 | `android/`：纯 Java 应用（无 AndroidX / 第三方依赖）。内置 WebView 浏览器、媒体发现、DLNA 投屏与底部控制条；包含清单、资源、固定调试签名与不依赖 Gradle 的构建脚本。 |
| 新增鸿蒙端 | `harmony/`：HarmonyOS NEXT（API 12 / 5.0.0 及以上）Stage 模型 ArkTS 工程。ArkWeb 内置浏览器 + `onInterceptRequest` 请求捕获 + UDP SSDP 搜索 + HTTP SOAP 投屏。 |
| 方法移植 | 上游 `background.js` 的 `webRequest` 监听 → 两端请求拦截（`shouldInterceptRequest` / `onInterceptRequest`）；`src/content.js` + `src/adapters/traffic-main.js` → 共用注入脚本 `inject.js`；`src/core/media.js` / `dlna.js` → `MediaCore` / `DlnaCore`；`native-host` 的 SSDP / SOAP → `DlnaClient`；`background.js` 的归组 / 配对 / 清空抑制 → `MediaStore`；`src/popup/*` → 移动端底部面板。 |
| 新增广告拦截 | 两端内置 `AdBlocker` 引擎与共用规则文件 `adblock.txt`（AdGuard / Adblock Plus 语法子集，165 条）：请求阶段拦截广告 / 追踪请求（主文档与媒体地址永不拦截），并注入 CSS + `MutationObserver` 隐藏广告元素；界面可开关并统计拦截数量。 |
| 新增常用网站编辑 | 首页“常用网站”默认仅保留 **VidHub（<https://vidhub1.cc/>）**，点击“编辑”可手动**添加、修改、删除、恢复默认**，网址自动补全 `https://` 并校验，最多 30 个，保存在本地；旧版本保存的默认 6 个站点在升级后自动迁移为新的默认站点。 |
| 新增观看记录 | 在应用内打开视频并播放后自动记录（页面地址、视频名称、类型、时长、时间），首页“观看记录”位于常用网站下方，显示**视频名称**（取页面标题），可 **打开观看**、**改名**、删除单条或清空（同一页面只保留最新一条，最多 30 条）；手动改过的名称不会被再次观看覆盖。 |
| 新增投屏记录 | 每次投屏成功自动记录媒体地址、**视频名称**、类型、时长、请求头与设备；首页“投屏记录”位于观看记录下方，显示视频名称、时间、上次投屏设备与当前设备，可**一键投屏**、**改名**、删除单条或清空（同一地址只保留最新一条，最多 30 条）。 |
| 新增网页视频全屏 | 安卓端实现 `WebChromeClient.onShowCustomView` / `onHideCustomView`，鸿蒙端监听 ArkWeb `onFullScreenEnter` / `onFullScreenExit`：网页视频点全屏后隐藏地址栏、底栏与系统栏，自动切到横屏并全屏播放；按返回键或播放器退出按钮恢复原界面与方向。 |
| 移除上游内容 | 移除浏览器扩展（`manifest.json`、`src/`、`background.js` 等）、Safari 工程、Windows Native Host 与安装脚本；这些功能由移动端应用内的浏览器与投屏模块替代。 |
| 工程化 | 新增 GitHub Actions 自动测试、构建 APK、打包鸿蒙源码并在推送 `v*` 标签时自动发布 Release；新增固定调试签名、`VERSION` 版本管理、核心库单元测试与首页交互沙箱测试。 |

---

## 它能做什么

```mermaid
flowchart LR
    A[应用内浏览器打开网页并播放视频] --> B[注入脚本 + 请求拦截自动发现媒体]
    B --> C[媒体面板：查看 / 复制 / 投屏]
    C --> D[SSDP 搜索或手动添加 DLNA 设备]
    D --> E[电视播放，底部控制条进度 / 快进 / 停止]
    C --> F[首页投屏记录：一键投屏]
    A --> G[首页观看记录：视频名称 / 改名 / 打开观看]
```

- **内置浏览器**：地址栏（网址或搜索词）、前进 / 后退 / 刷新 / 首页、进度条、JS 弹窗处理，首页内置常用视频站点入口。
- **自动发现**：监测 M3U8、MP4、FLV、M4S、TS 分片等地址；支持 YouTube / 抖音 / B 站 DASH / 腾讯 / 优酷的轨道推断与音视频配对。
- **媒体列表**：类型徽标、时长 / 清晰度 / 直播标识、解析状态、**投屏**、**复制地址**、**清空**。
- **投屏设备**：SSDP 自动搜索（附搜索日志）、手动添加 `description.xml` 或 AVTransport Control URL、记住设备、**下一集投屏**。
- **投屏控制**：进度同步（每 4 秒 `GetPositionInfo`）、拖动快进（`Seek REL_TIME`）、停止（`Stop`）。
- **常用网站**：默认仅保留 VidHub（<https://vidhub1.cc/>），首页“常用网站”可手动编辑（添加、修改、删除、恢复默认），本地持久化；修改后自动同步到安卓 / 鸿蒙原生端保存。
- **应用内观看**：内置浏览器直接播放视频网页，播放时自动记录观看历史，无需离开应用即可观看或投屏。
- **网页视频全屏**：网页播放器点全屏按钮即可进入系统级全屏（隐藏地址栏、底栏、状态栏与导航栏，自动横屏并保持屏幕常亮）；按系统返回键或播放器自带的退出全屏按钮返回页面。
- **观看记录**：首页“观看记录”按**视频名称**（取页面标题，可手动修改）保存看过的视频，支持 **打开观看**（回到页面继续看）、**改名**、删除与清空。
- **投屏记录**：首页“投屏记录”保存成功投屏过的媒体（含视频名称、地址、类型、时长、请求头与上次设备），显示视频名称且支持 **改名**；点击 **一键投屏** 直接发送到当前选择的设备；支持删除单条与清空。
- **广告拦截（去广告）**：内置 AdGuard / Adblock Plus 语法子集的精简规则（165 条：广告与追踪域名、通配符路径、通用与站点专用元素隐藏选择器）。请求拦截阶段直接屏蔽广告 / 追踪请求，同时注入 CSS 与 DOM 监听隐藏广告占位元素；安卓与鸿蒙共用同一份规则文件 `adblock.txt`，可在界面开关（默认开启）并查看已拦截数量。

> **不支持 DRM 网页**：只展示网页已经访问的普通媒体地址，不支持受 DRM（数字版权管理）保护的视频，也不会绕过 DRM、登录验证或网站访问控制。

## 下载与安装

发布包由 GitHub Actions 在推送 `v*` 标签时自动构建并发布到 [Releases](../../releases) 页面：

| 平台 | 产物 | 说明 |
| --- | --- | --- |
| 安卓 | `MediaTrace-Android.apk` | 调试签名（`android/keystore/mediatrace-debug.jks`），minSdk 26 / targetSdk 34，包名 `com.mediatrace.mobile`。下载后直接安装，或 `adb install MediaTrace-Android.apk`。 |
| 鸿蒙 | `MediaTrace-Harmony-Source-*.zip` | HarmonyOS NEXT（API 12+）ArkTS 工程源码。HarmonyOS NEXT 应用需要华为开发者签名，无法提供通用安装包：解压后用 DevEco Studio 5.0+ 打开、配置签名后运行。 |
| 校验 | `SHA256SUMS.txt` | 以上文件的 SHA-256 校验和。 |

## 使用步骤

1. 打开 App，在顶部地址栏输入视频网站地址，或点击首页 **常用网站** 中的 **VidHub**（<https://vidhub1.cc/>）在应用内打开并播放视频。
2. **编辑常用网站**：在首页“常用网站”卡片右上角点 **编辑**，修改名称 / 网址、点 **删除** 移除、点 **＋ 添加网站** 新增、点 **恢复默认** 还原为仅 VidHub，最后点 **保存**。网址可只填 `example.com` 这类域名（自动补全 `https://`）。
3. 点击底部 **媒体 (n)** 打开媒体面板，选择地址点击 **投屏**；或点击 **复制地址** 自行使用。
4. 首次投屏先选择设备：底部 **设备** → **刷新搜索**（手机与电视需在同一局域网）；搜不到时展开 **手动添加设备**，填写设备名和 `description.xml`（如 `http://192.168.0.112:9030/description.xml`）。
5. 投屏成功后底部出现控制条，可查看进度、拖动快进、停止；勾选 **下一集投屏** 后，页面切集发现新地址会自动投到所选设备。
6. **观看记录**：在应用内播放视频后会自动记入首页“观看记录”（位于常用网站下方），显示视频名称（页面标题）；点 **打开观看** 回到该页面继续观看，点 **改名** 可手动修改视频名称，也可单条 **删除** 或 **清空**。
7. **投屏记录一键投屏**：每次投屏成功后会自动记入首页“投屏记录”（位于观看记录下方），同样显示视频名称并支持 **改名**。下次在首页确认当前设备（卡片上方会显示“当前设备：xxx”），点击记录右侧的 **一键投屏** 即可再次发送到该设备；未选择设备时会提示并打开设备面板。记录可单条 **删除**，或点 **清空** 后再次确认清空全部。
8. 去广告：安卓在底部 **媒体 (n)** 面板顶部的 **广告拦截** 开关、鸿蒙在底部栏的 **去广告** 按钮切换（默认开启），面板中显示已拦截的广告请求数量；切换后会刷新当前页面。
9. 全屏：在网页视频播放器中点击全屏按钮即可全屏播放（自动横屏并隐藏应用栏与系统栏）；按系统返回键或播放器内的退出全屏按钮退出全屏。

## 仓库结构

```text
.
├── android/                     # 安卓版（纯 Java，无 AndroidX / 第三方依赖）
│   ├── app/src/main/            # 清单、Java 源码、assets（inject.js / home.html / adblock.txt）、res 资源
│   ├── keystore/                # 调试签名（用于 CI 与本地产出签名一致的 APK）
│   ├── tests/CoreTests.java     # 核心库 JVM 单元测试（201 项断言，含 AdBlocker、UserData、观看/投屏记录）
│   ├── tools/build_apk.sh       # 不依赖 Gradle 的 APK 构建脚本
│   ├── tools/test_core.sh       # 运行核心库单元测试
│   └── README.md                # 安卓端详细说明
├── harmony/                     # 鸿蒙版（Stage 模型 ArkTS，API 12+）
│   ├── entry/src/main/ets/      # core 核心库（MediaCore / DlnaCore / DlnaClient / MediaStore / AdBlocker / UserData / Prefs）
│   ├── entry/src/main/ets/pages/Index.ets   # 主页面（ArkWeb + 面板 + 投屏控制）
│   ├── entry/src/main/resources/rawfile/    # inject.js / home.html / adblock.txt（与安卓端保持一致）
│   ├── tests/                   # 桌面 Node 严格类型检查 + 165 项核心行为测试
│   └── README.md                # 鸿蒙端详细说明
├── tests/inject_test.js         # 共用资源（inject.js / home.html / adblock.txt）的 Node 沙箱与一致性测试
├── tests/home_test.js           # 首页交互测试（常用网站编辑、观看记录、投屏记录、视频名称改名、桥消息与双端一致性）
├── .github/workflows/release.yml  # CI：测试 → 打包 APK / 鸿蒙源码包 → 发布 Release
├── .github/release-notes.md     # Release 说明模板
└── VERSION                      # 版本号（安卓 versionName / versionCode 与产物命名唯一来源）
```

## 与上游方法的对应关系

| 上游 MediaTrace | 安卓版 | 鸿蒙版 |
| --- | --- | --- |
| `background.js` 的 `webRequest` 监听 | `MtWebViewClient.shouldInterceptRequest` | `Web.onInterceptRequest` |
| `src/content.js` + `src/adapters/traffic-main.js` | `assets/inject.js` | `resources/rawfile/inject.js`（`javaScriptOnDocumentStart` 注入） |
| `src/core/media.js` | `MediaCore.java` + `MediaProbe.java` | `ets/core/MediaCore.ets` + `DlnaClient.ets` 中的探测方法 |
| `src/core/dlna.js` | `DlnaCore.java` | `ets/core/DlnaCore.ets` |
| `native-host`（SSDP / SOAP） | `DlnaClient.java`（`MulticastSocket` + `HttpURLConnection`） | `ets/core/DlnaClient.ets`（UDP Socket + HTTP） |
| `background.js` 的 store / 归组 / 配对 | `MediaStore.java` | `ets/core/MediaStore.ets` |
| `src/popup/*` | `MainActivity.java` + `res/layout/*` | `ets/pages/Index.ets` |

## 本地构建与测试

### 安卓

环境：JDK 17+、Android SDK（`platforms;android-34`、`build-tools;35.0.0`）。

```bash
# 核心库单元测试（不需要 Android SDK）
bash android/tools/test_core.sh          # 201 项断言

# 注入脚本与双端资源一致性测试（需要 Node.js 18+）
node tests/inject_test.js                # 15 项断言

# 首页交互测试（常用网站编辑、观看记录、投屏记录、视频名称改名、桥消息一致性）
node tests/home_test.js                  # 125 项断言

# 构建并签名 APK（不依赖 Gradle；版本号读取根目录 VERSION）
ANDROID_HOME=/path/to/Android/Sdk bash android/tools/build_apk.sh
# 产物：android/dist/MediaTrace-Android.apk
```

- 默认使用仓库内 `android/keystore/mediatrace-debug.jks`（storepass / keypass 均为 `android`，alias `mediatrace`），保证每次构建签名一致、可覆盖安装。
- 使用自己的签名：`MT_KEYSTORE=/path/to.jks MT_KEYSTORE_PASS=xxx MT_KEY_ALIAS=xxx MT_KEY_PASS=xxx bash android/tools/build_apk.sh`。
- 版本号：`VERSION` 文件为 `主.次.修订`，`versionName` 取该值，`versionCode` 自动按 `主*10000 + 次*100 + 修订` 计算（如 `1.0.20` → `10020`）；也可用 `VERSION_NAME` / `VERSION_CODE` 临时覆盖。
- 也可以用 Android Studio 打开 `android/` 目录（Gradle 8.7+，AGP 8.5.2）直接运行，`app/build.gradle.kts` 同样读取 `VERSION`。

### 鸿蒙

```bash
# 桌面 Node 测试（严格类型检查 + 165 项核心行为测试，首次运行会安装 typescript）
bash harmony/tests/run_tests.sh
```

完整构建与真机运行：用 **DevEco Studio 5.0+** 打开 `harmony/` 目录，配置签名后运行 `entry` 模块，详见 [`harmony/README.md`](harmony/README.md)。（HarmonyOS NEXT 的 HAP 构建依赖 DevEco 命令行工具与华为开发者签名，GitHub Actions 不提供该 SDK，因此 CI 只做核心测试与源码打包。）

## GitHub Actions 自动打包与发布

工作流：[`.github/workflows/release.yml`](.github/workflows/release.yml)（名称 `Build & Release`）。

| 触发 | 行为 |
| --- | --- |
| `push` 到 `main`、`pull_request`、手动 `workflow_dispatch` | 运行安卓 201 项测试、注入脚本 15 项测试、首页 125 项测试、鸿蒙类型检查与 165 项测试；构建 APK 并上传 Artifacts；打包鸿蒙源码 zip |
| `push` 标签 `v*`（如 `v1.0.23`） | 在上述任务全部通过后，自动创建 / 更新 GitHub Release，并上传 `MediaTrace-Android.apk`、`MediaTrace-Harmony-Source-<tag>.zip`、`SHA256SUMS.txt`，说明正文由 `.github/release-notes.md` 与自动生成的提交记录组成 |

**发版流程：**

```bash
# 1. 修改根目录 VERSION（例如 1.0.22 → 1.0.23）
# 2. 提交并推送
git add -A && git commit -m "Release v1.0.23"
git push origin main
# 3. 打标签并推送，触发自动打包与 Release 发布
git tag v1.0.23
git push origin v1.0.23
```

工作流只需要仓库自带的 `GITHUB_TOKEN`（`permissions: contents: write`），无需额外 Secrets。若某个标签的构建失败，修复后删除远端标签并重新推送同一标签即可重新触发。

## 验证状态

- 安卓：核心库 201 项 JVM 断言（含广告拦截引擎、内置规则校验、常用网站、观看记录与投屏记录、视频名称修改逻辑）、注入脚本 15 项断言、首页交互 125 项断言全部通过；本机与 GitHub Actions 均使用 Android SDK 命令行工具链完成 `aapt2` → `javac` → `d8` → `zipalign` → `apksigner` 全流程构建与签名。**未在真机或模拟器上实际运行**（网页视频全屏已按 `WebChromeClient.onShowCustomView` / `onHideCustomView` 规范实现，但全屏交互与横屏切换仍需真机验证）。
- 鸿蒙：7 个核心 ArkTS 模块通过 TypeScript 严格模式类型检查，165 项行为测试通过（含广告拦截引擎与生成脚本的模拟 DOM 执行测试、常用网站、观看记录与投屏记录、视频名称修改逻辑）；**本机未安装 DevEco Studio 与鸿蒙 SDK，未执行 hvigor 编译，也未在真机 / 模拟器运行**（全屏通过 `onFullScreenEnter` / `onFullScreenExit` + 窗口沉浸式接口实现，同样需要真机验证）。
- 首页 `home.html` 通过 Node 模拟 DOM 验证了常用网站增删改 / 恢复默认（仅 VidHub）/ 非法地址拦截、观看记录打开 / 改名 / 删除 / 二次确认清空、投屏记录一键投屏 / 失败提示 / 改名 / 删除 / 二次确认清空，以及首页与安卓 / 鸿蒙桥消息和默认站点的一致性。
- 详见 [`android/README.md`](android/README.md) 与 [`harmony/README.md`](harmony/README.md) 的“验证状态”与“已知限制”。

## 常见问题

### 搜索不到 DLNA 设备

- 确认手机 / 平板和电视连接同一个 Wi-Fi，关闭路由器的 AP 隔离或访客网络隔离；
- 部分设备或系统版本会限制局域网组播，可改用 **手动添加设备** 填写 `description.xml` 或 Control URL；
- 投屏由电视直接访问媒体地址：部分站点校验 Referer / User-Agent / Cookie 等请求头，电视不支持自定义请求头时可能无法播放，可尝试在 App 内播放或复制地址到其他播放器。

### 没有发现视频

- 确认“自动检测”已打开；打开后刷新网页并重新播放；
- **DRM 加密网页不支持**；Blob/MSE、需要加密授权或使用短时效签名的媒体也可能无法识别、复制或投屏；
- 移动 UA 下部分站点会返回移动版页面，可通过站点菜单切换桌面版。

### 常用网站、观看记录与投屏记录

- 常用网站、观看记录与投屏记录保存在应用本地（安卓 `SharedPreferences`、鸿蒙 `Preferences`），卸载应用或清除应用数据后会被清空。
- 默认常用网站仅保留 **VidHub（<https://vidhub1.cc/>）**；如果本机保存的仍是旧版本默认的 6 个站点（B 站、腾讯、芒果、优酷、抖音、YouTube），升级后首次启动会自动替换为仅 VidHub。
- 首页“常用网站”点 **编辑** 可修改：名称可留空（自动使用域名），网址支持省略 `https://`；只接受 `http://` 或 `https://` 地址，非法网址会提示并阻止保存；最多保存 30 个站点。
- 观看记录在应用内播放视频（HTML5 视频触发 `playing` 事件）或投屏成功后写入，视频名称默认取页面标题（`document.title`），为空时回退为域名；同一页面只保留最新一条并置顶，最多 30 条。
- 观看记录与投屏记录都可以点 **改名** 手动修改视频名称（最多 80 个字符，不允许为空）；手动改过的名称会保留，之后同一视频再次观看或投屏不会覆盖。
- 投屏记录只在投屏成功后写入，同一媒体地址只保留最新一条并置顶，最多 30 条；记录中的媒体地址可能带有短时效签名（如 `token`、`expire`），过期后一键投屏会失败，此时重新在网页播放并投屏即可生成新记录。
- 记录中的 Referer / Origin / User-Agent 等请求头会一并保存复用，Cookie 在投屏时用应用内当前登录态刷新；**不会**保存或上传到任何服务器。

### 广告拦截没有生效 / 页面显示异常

- 内置规则是 AdGuard / Adblock Plus 规则的**精简子集**（约 165 条）：支持 `||domain^`、`@@` 例外、通配符路径、`$third-party`、`##` 元素隐藏；**不支持**脚本注入（`##+js(...)`）、复杂选项（`$domain=`、`$csp` 等）和需要登录态的同域广告。
- 视频贴片广告（如 YouTube 前贴片、部分国内站点的同域广告接口）可能无法完全去除，页面内仍可能看到短暂的广告占位或提示；遇到某站点功能异常（例如误隐藏了正常内容）时，可在面板中关闭 **广告拦截** 后刷新页面。
- 规则文件位于 `android/app/src/main/assets/adblock.txt` 与 `harmony/entry/src/main/resources/rawfile/adblock.txt`（两份必须保持字节一致，CI 会校验），可按相同语法自行增删规则。

### 网页视频不能全屏 / 全屏后仍是竖屏

- 网页视频全屏依赖网站播放器调用标准的 Fullscreen API（`requestFullscreen` / `webkitRequestFullscreen`），绝大多数 HTML5 播放器都支持；若某个站点的全屏按钮只是网页自己画的“网页全屏”样式，则不会触发系统全屏，可尝试旋转手机或使用站点自带的网页全屏按钮。
- 全屏时应用会强制切到横屏并隐藏地址栏、底栏与系统栏；退出全屏后会恢复进入前的屏幕方向。如果设备开启了方向锁定，退出全屏后仍按系统设置显示。
- 安卓端在 `onShowCustomView` 中承载 WebView 提供的视频视图；如果某个站点使用了非标准的全屏实现，可能无法进入全屏，可在浏览器中打开同一页面或用其他播放器打开媒体地址。

### 安卓与鸿蒙的差异

- 安卓端通过 `shouldInterceptRequest` 读取请求头；鸿蒙端未读取请求头，播放用请求头由页面地址默认 Referer / Origin、WebView UA 与 Cookie 构造，对请求头校验严格的站点可能无法投屏。
- 两端均未实现上游 iOS 专用的 AirPlay `.local` 地址查找。

## 使用与授权声明

MediaTrace 是一个**免费、仅限非商业用途**的源代码项目。在遵守以下条件的前提下，你可以学习、使用、复制、转载、分发和二次修改本项目：

- 必须保留项目名称、原作者/原项目来源以及本使用与授权声明；
- 修改或转载版本应明确说明已经过修改，不得使他人误认为是官方原始版本；
- 可以免费分享修改后的源代码或安装包，但不得收取软件费用、授权费用或强制捐赠；
- 不得将本项目或其修改版本用于任何直接或间接商业用途；本项目不提供商业使用、商业集成或商业再授权许可；
- 不得将本项目的代码、文档、图片、构建产物、测试数据或修改版本用于人工智能或机器学习的数据训练。

禁止的商业用途包括但不限于：销售软件或服务、付费下载、付费会员功能、广告或流量变现、企业内部商业部署、作为收费产品的组成部分、以本项目提供有偿技术服务，以及通过重新包装或预装获取商业利益。

禁止的 AI 数据用途包括但不限于：模型预训练、继续训练、微调、蒸馏、强化学习、检索语料库、向量化训练集、代码补全训练、模型评测数据集，以及为生成式人工智能或其他机器学习系统收集、复制、抓取、整理或提供本项目内容。仅使用普通工具阅读、搜索、编译或修改本项目，不视为数据训练；但不得将由此取得的项目内容加入任何训练数据集。

本项目按“现状”免费提供，不承诺适销性、特定用途适用性、持续维护或无错误。使用者应自行确认对媒体内容、网站服务、商标及第三方组件拥有合法使用权限，并自行承担使用、修改或分发产生的风险与责任。第三方代码和依赖仍分别适用其原有许可证。

本项目**禁止任何形式的商业使用**，不因署名、转载、修改、免费提供下载或保留本声明而获得商业使用权。无法确定某种使用方式是否属于商业用途时，应视为不被许可并停止使用，不得自行作扩大解释。

任何违反上述非商业限制的使用均超出本项目授权范围，相关复制、修改、分发、部署及衍生使用许可立即终止。项目权利人保留要求停止使用、删除相关副本以及依法追究版权责任的权利。本声明旨在明确授权边界并避免版权和使用许可纠纷。

---

<p align="center">原项目 MediaTrace © Su Plus（<a href="https://github.com/suaptv/MediaTrace">suaptv/MediaTrace</a>） · 本仓库为移动端修改版本（非官方） · 永久免费 · 允许非商业修改与转载 · 禁止商业使用及 AI 数据训练</p>
