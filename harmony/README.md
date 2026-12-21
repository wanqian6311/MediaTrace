# MediaTrace 鸿蒙版（非官方移植）

> 本目录是基于 [MediaTrace](https://github.com/suaptv/MediaTrace)（原作者：**Su Plus**）开源方法的**修改版本**，不是官方原始版本，仅限非商业使用，不得用于人工智能或机器学习数据训练。原项目名称、来源、版权与《使用与授权声明》见仓库根目录 [`README.md`](../README.md) 的“来源与版权”“使用与授权声明”章节。

面向 HarmonyOS NEXT（API 12 / 5.0.0 及以上）的 Stage 模型 ArkTS 工程：在应用内用 ArkWeb 打开网页，自动发现 M3U8 / MP4 / FLV / M4S / 分片流地址，并投屏到局域网 DLNA 设备。

## 相对上游的修改

- 新增鸿蒙端工程：ArkWeb 内置浏览器 + `onInterceptRequest` 请求捕获 + 文档开始注入 `inject.js` + UDP SSDP / HTTP SOAP 投屏 + 底部控制条。
- 新增网页视频全屏：`Index.ets` 监听 ArkWeb `onFullScreenEnter` / `onFullScreenExit`，全屏时隐藏地址栏与底栏、通过窗口接口隐藏系统栏并切换横屏，返回键或网页退出全屏时恢复。
- 新增应用内广告拦截（`AdBlocker.ets` + `rawfile/adblock.txt`，AdGuard / ABP 规则子集）。
- 新增首页可手动编辑的“常用网站”（默认仅保留 VidHub <https://vidhub1.cc/>，可手动添加）、自动记录的“观看记录”与“投屏记录”（视频名称可手动修改，支持打开观看 / 一键投屏 / 改名 / 删除 / 清空，本地持久化）。
- 新增桌面 Node 严格类型检查与核心行为测试（含广告隐藏脚本的模拟 DOM 执行测试）。
- 移除上游浏览器扩展、Safari 工程、Windows Native Host 与安装包脚本（原功能由本应用替代）。

## 功能

- **内置浏览器**：地址栏（网址或搜索词）、前进 / 后退 / 刷新 / 首页、进度条；可在应用内直接打开视频网页观看与投屏。
- **网页视频全屏**：网页播放器点全屏按钮触发 `onFullScreenEnter`，隐藏地址栏 / 底栏 / 系统栏并进入沉浸式横屏全屏；按返回键（调用 `FullScreenExitHandler.exitFullScreen()`）或网页自身退出全屏（`onFullScreenExit`）恢复界面与方向。
- **常用网站**：首页“常用网站”默认仅保留 **VidHub（<https://vidhub1.cc/>）**，点“编辑”可手动添加、修改、删除、恢复默认（网址自动补全 `https://` 并校验，最多 30 个）；`UserData.ets` 负责规范化与去重，`Prefs.ets` 以 JSON 持久化（旧版本默认 6 个站点自动迁移为仅 VidHub），`Index.ets` 通过 `window.MT.setState` 同步到首页。
- **观看记录**：在应用内播放视频（`inject.js` 监听 `playing` 事件上报 `VIDEO_PLAYING`，并上报 `PAGE_TITLE` 页面标题）或投屏成功后自动记录页面地址、**视频名称**、类型、时长与时间；首页“观看记录”位于常用网站下方，可**打开观看**、**改名**、删除单条或清空（同一页面只保留最新一条，最多 30 条，手动改过的名称不会被覆盖）。
- **投屏记录**：每次投屏成功自动记录媒体地址、**视频名称**、类型、时长、请求头与设备；首页“投屏记录”位于观看记录下方，可**一键投屏**到当前选择的设备、**改名**、删除单条或清空（同一地址只保留最新一条，最多 30 条）。
- **自动检测**：开关持久化；监测 M3U8、MP4、FLV、M4S、TS 分片等地址。
- **媒体列表**：类型徽标、时长 / 清晰度 / 直播标识、域名、地址、状态、**投屏**、**复制地址**、**清空**。
- **投屏设备**：SSDP 自动搜索（附搜索日志）、手动添加 `description.xml` / AVTransport Control URL、选择 / 记住设备、删除、**下一集投屏**。
- **投屏控制**：进度同步（每 4 秒 `GetPositionInfo`）、拖动快进（`Seek REL_TIME`）、停止（`Stop`）。
- **广告拦截**：内置 `rawfile/adblock.txt` 规则（AdGuard / Adblock Plus 语法子集，165 条）；`AdBlocker.ets` 解析规则，`onInterceptRequest` 对广告 / 追踪请求返回空响应（主文档与媒体地址永不拦截），并注入 CSS + MutationObserver 隐藏广告元素；底部栏有 **去广告** 开关（默认开启），媒体面板显示已拦截数量。

## 与上游方法的对应关系

| 上游 MediaTrace | 鸿蒙版实现 |
| --- | --- |
| `background.js` 中 `webRequest` 监听 | `Index.ets` 中 `Web.onInterceptRequest` 捕获请求并分类 |
| `src/content.js` + `src/adapters/traffic-main.js` | `resources/rawfile/inject.js`，通过 `javaScriptOnDocumentStart` 在文档开始注入（fetch/XHR 钩子、PerformanceObserver、DOM 扫描、History、B 站 DASH） |
| `src/core/media.js` | `ets/core/MediaCore.ets`（`@kit.ArkTS` 的 `url.URL` 解析地址；M3U8/FLV/MP4 解析与上游算法一致） |
| `src/core/dlna.js` | `ets/core/DlnaCore.ets` |
| `native-host/Program.cs` | `ets/core/DlnaClient.ets`（`@kit.NetworkKit` 的 UDP Socket 发送 M-SEARCH、HTTP 模块发送 SOAP 与 Range 请求） |
| `background.js` 的 store / 归组 / 配对 / 抑制 | `ets/core/MediaStore.ets` |
| `src/popup/*` | `ets/pages/Index.ets`（媒体面板、设备面板、投屏控制条） |
| 扩展 `storage.local` | `ets/core/Prefs.ets`（`@kit.ArkData` preferences） |

## 目录结构

```text
harmony/
├── AppScope/app.json5                       # 包名 com.mediatrace.mobile、应用图标与名称
├── build-profile.json5                      # compatibleSdkVersion 5.0.0(12)
├── hvigorfile.ts / oh-package.json5 / hvigor/hvigor-config.json5
└── entry/
    ├── build-profile.json5 / hvigorfile.ts / oh-package.json5
    └── src/main/
        ├── module.json5                     # 权限：INTERNET、GET_NETWORK_INFO
        ├── ets/entryability/EntryAbility.ets
        ├── ets/pages/Index.ets              # 主页面（ArkWeb + 面板 + 投屏控制 + 首页数据桥接）
        ├── ets/core/MediaCore.ets
        ├── ets/core/MediaProbe 相关方法位于 DlnaClient.ets（getM3u8Info / getMp4Duration / getFlvInfo）
        ├── ets/core/DlnaCore.ets
        ├── ets/core/DlnaClient.ets
        ├── ets/core/MediaStore.ets
        ├── ets/core/AdBlocker.ets            # 广告拦截规则解析与匹配
        ├── ets/core/UserData.ets             # 常用网站、观看记录与投屏记录的默认值/规范化/去重/改名
        ├── ets/core/Prefs.ets                # 设置、设备、常用网站、观看记录与投屏记录持久化
        └── resources/
            ├── base/element/*.json
            ├── base/media/app_icon.png、start_icon.png
            ├── base/profile/main_pages.json
            └── rawfile/inject.js、home.html、adblock.txt
└── tests/                                   # 桌面 Node 测试（不参与 HAP 构建）
    ├── run_tests.sh                         # 严格类型检查 + 编译 + 行为测试
    ├── core_tests.js                        # 165 项核心行为断言
    ├── stubs.d.ts                           # @kit.* 最小类型签名
    ├── shims/kit-arkts.js                   # Node 端模拟 @kit.ArkTS 的 url / util
    ├── tsconfig.check.json / tsconfig.build.json
    └── package.json                         # 仅依赖 typescript
```

## 构建与运行（DevEco Studio）

1. 安装 **DevEco Studio 5.0 或更高版本**（HarmonyOS NEXT，API 12+ SDK）。
2. `File → Open` 打开 `harmony/` 目录，等待 `ohpm` 与 hvigor 同步（工程无第三方依赖）。
3. 配置签名：`File → Project Structure → Signing Configs`，登录华为开发者账号后勾选 **Automatically generate signature**（真机运行必须签名；模拟器也需按 IDE 提示完成签名）。
4. 连接真机（开启开发者模式与 USB 调试）或启动模拟器，点击 Run 运行 `entry` 模块。
5. 命令行构建（可选，需本机已安装 DevEco 命令行工具与签名配置）：

   ```bash
   cd harmony
   hvigorw assembleHap --mode module -p product=default -p buildMode=debug
   # 产物：entry/build/default/outputs/default/entry-default-signed.hap
   ```

权限说明：`ohos.permission.INTERNET` 与 `ohos.permission.GET_NETWORK_INFO` 均为安装时授予的普通权限，无需运行时弹窗。若个别设备/系统版本限制局域网组播导致自动搜索不到设备，请在设备面板使用 **手动添加设备**。

## 桌面测试（无需 DevEco Studio）

```bash
bash harmony/tests/run_tests.sh
```

脚本会把 `entry/src/main/ets/core/*.ets` 复制为 `.ts`，用 TypeScript 严格模式检查全部 7 个核心模块，再把 `MediaCore` / `DlnaCore` / `MediaStore` / `AdBlocker` / `UserData` 编译为 CommonJS 并运行 `core_tests.js`（165 项断言，含在模拟 DOM 中执行广告隐藏脚本的测试、常用网站 / 观看记录 / 投屏记录与视频名称修改逻辑测试）。首次运行会在 `harmony/tests/` 下安装 `typescript` 开发依赖（需 Node.js 18+ 与 npm）。

## 发布包说明

仓库 Releases 中的 `MediaTrace-Harmony-Source-<tag>.zip` 由 GitHub Actions 自动打包（即本目录源码，排除测试依赖与构建产物）。HAP 需要华为开发者签名，请在 DevEco Studio 中打开源码自行签名构建；GitHub Actions 不包含 HarmonyOS SDK，只运行上述桌面测试与源码打包。

## 使用步骤

1. 打开 App，在地址栏输入视频网站地址或点击首页站点 **VidHub**（<https://vidhub1.cc/>），在应用内播放视频。
2. **编辑常用网站**：首页“常用网站”右上角点 **编辑** → 修改名称 / 网址、删除或 **＋ 添加网站**（可 **恢复默认**，仅保留 VidHub）→ **保存**；网址可只填 `example.com`，自动补全 `https://`。
3. 点击底部 **媒体 (n)**，在列表中点击 **投屏** 或 **复制地址**。
4. 底部 **设备** → **刷新搜索** 查找局域网 DLNA 设备（同一 Wi-Fi）；搜不到时展开 **手动添加设备** 填写 `description.xml` 或 Control URL。
5. 投屏成功后底部出现控制条，可查看进度、拖动快进、停止；勾选 **下一集投屏** 可自动续投。
6. **观看记录**：在应用内播放视频后自动记入首页“观看记录”（常用网站下方），显示视频名称（页面标题），可 **打开观看**、**改名**、单条 **删除** 或 **清空**（需二次确认）。
7. **投屏记录**：每次投屏成功后自动记入首页“投屏记录”（观看记录下方），显示视频名称并可 **改名**；点 **一键投屏** 直接发送到当前设备，也可单条 **删除** 或 **清空**（需二次确认）。

## 验证状态

- `MediaCore.ets`、`DlnaCore.ets`、`MediaStore.ets`、`DlnaClient.ets`、`Prefs.ets`、`AdBlocker.ets`、`UserData.ets` 已通过 TypeScript 严格模式类型检查；并用 Node 模拟 `@kit.ArkTS` 的 `url`/`util` 运行了 165 项行为测试（分类、轨道推断、腾讯/优酷分组、M3U8/FLV/MP4 解析、设备描述解析、DIDL/SOAP、分片归组、清空抑制、M4S 延迟归类、B 站音视频配对、广告拦截规则与隐藏脚本执行、常用网站规范化、观看记录与投屏记录及视频名称修改逻辑等），全部通过（`bash harmony/tests/run_tests.sh`，GitHub Actions 的 harmony 任务同样执行）。
- `Index.ets` 的非 UI 逻辑段已通过类型检查；`inject.js`、`home.html` 与安卓版共用，已在 `tests/inject_test.js` 与 `tests/home_test.js` 中验证并校验双端文件一致。
- **本机未安装 DevEco Studio 与鸿蒙 SDK，未执行 hvigor 编译，也未在真机/模拟器运行**。首次在 DevEco 中打开时如遇 API 版本差异，请按报错提示微调（重点关注：`javaScriptOnDocumentStart` 需 API 11+、`WebCookieManager.fetchCookieSync` 需 API 12、`UDPSocket.setExtraOptions` 的选项字段随 SDK 版本可能略有差异，相关调用均已包裹 try/catch）。

## 已知限制

- 不支持 DRM 视频，不绕过登录、付费或访问控制；Blob/MSE、短时效签名地址可能无法复制或投屏。
- 鸿蒙端未从 `onInterceptRequest` 读取请求头，播放用请求头由页面地址默认 Referer/Origin、WebView UA 与 Cookie（`fetchCookieSync`）构造；对请求头校验严格的站点可能无法投屏。
- 观看记录与投屏记录保存在本机，卸载或清除应用数据后丢失；投屏记录保存的媒体地址可能带短时效签名（`token` / `expire` 等），过期后一键投屏会失败，重新在网页播放并投屏即可生成新记录。
- 观看记录依赖页面标题（`document.title`）作为视频名称，部分站点标题可能包含站点名或与视频名不完全一致，可在首页点 **改名** 手动修改（修改后不会被再次观看覆盖）。
- 电视直接访问媒体地址：自定义请求头通过 DIDL-Lite 的 `mt:HttpHeaders` 传递，兼容性取决于电视；B 站 DASH 的 `m4s + CurrentAudioURI` 仅部分设备支持。
- 未实现上游 iOS 专用的 AirPlay `.local` 地址查找。
- 广告拦截为内置精简规则，不支持脚本注入（`##+js(...)`）与复杂选项；同域广告、视频贴片广告可能无法完全去除，误伤页面时可在底部栏关闭 **去广告**。
