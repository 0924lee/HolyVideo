# HolyVideo Windows 客户端（WinUI 3 / .NET 8）

这是第 2 关的 Windows 原生客户端，位于 `clients/windows/`。业务逻辑通过 Rust `core/` 的 `hv-ffi` v1 C-ABI（JSON 信封）统一接入，界面使用原生 WinUI 3（NavigationView）。本目录不修改 `app/`、`leepark/` 与 `browse/`。

## 架构与目录

```
clients/windows/
├── HolyVideo.Windows.sln
├── native/win-x64/                 # 构建期放置 hv_core.dll（不提交二进制）
├── HolyVideo.Windows.Core/         # 纯 net8.0 类库（无 WinUI 依赖，可单元测试）
│   ├── Interop/
│   │   ├── HvCoreNative.cs         # hv_core.dll P/Invoke（Cdecl + UTF-8 + hv_string_free）
│   │   ├── HvCoreClient.cs         # 会话生命周期、信封解析、错误异常、hv_task_* 轮询
│   │   ├── CredentialLockerSecretStore.cs  # Win32 CredWriteW/CredReadW/CredDeleteW
│   │   ├── LeeparkLauncher.cs      # 检测/启动独立 Flutter Windows leepark 可执行文件
│   │   └── ...
│   ├── Logging/FileLogger.cs       # %LOCALAPPDATA%\HolyVideo\logs 文件日志
│   ├── Models/                     # 与 core JSON 契约对应的 DTO
│   ├── Services/                   # 目录、代理、X、PikPak、Telegram、插件、设置、收藏历史
│   ├── Utilities/                  # Cookie 解析、分组筛选、映射、媒体 URL 嗅探等纯逻辑
│   └── ViewModels/                 # 页面 ViewModel（依赖抽象接口，便于 fake 测试）
├── HolyVideo.Windows/              # WinUI 3 应用（unpackaged、自包含）
│   ├── Assets/park_runtime.js      # 从 core/hv-plugin/assets 复制的随包运行时副本
│   ├── Assets/leehaven.js          # 从 app/src/main/assets/park/sources 复制的示例插件
│   ├── Views/                      # XAML 页面 + code-behind
│   ├── Platform/                   # FilePicker（InitializeWithWindow）等 UI 辅助
│   └── app.manifest
└── HolyVideo.Windows.Tests/        # xUnit：真实加载 hv_core.dll 的 FFI 冒烟 + 业务逻辑测试
```

### FFI 绑定与库名

- `core/hv-ffi/Cargo.toml` 设置了 `[lib] name = "hv_core"`，因此 Windows 上 `cdylib` 产物是 `hv_core.dll`（Linux 为 `libhv_core.so`），C# `[DllImport("hv_core.dll")]` 与之保持一致。
- `HvCoreNative` 在静态构造函数注册 `NativeLibrary.SetDllImportResolver`：优先读取环境变量 `HV_CORE_LIB` 指定的路径，其次读取应用/测试输出目录的 `hv_core.dll`，再交给默认搜索。
- 所有入参用 `Marshal.StringToCoTaskMemUTF8` 编组；所有返回指针立即用 `Marshal.PtrToStringUTF8` 复制并在 `finally` 中调用 `hv_string_free`。
- 统一信封 `{"ok":true,"apiVersion":1,"value":...}` / `{"ok":false,"apiVersion":1,"error":{"code","message","status?","diagnostics?"}}` 映射为 `HvCoreException`。
- 异步任务（如 `x.collect`）使用 `hv_task_submit` + 定时 `hv_task_poll` + 取消 `hv_task_cancel`，不占用 WinUI 线程。
- 安全凭据（X Cookie、PikPak 会话/客户端配置）写入 Windows Credential Locker（`advapi32` 的 `CredWriteW`/`CredReadW`/`CredDeleteW`），不落明文文件，也不写入日志。

## 功能清单

- **主目录**：浏览本地目录列表、搜索/筛选（全部/可播放/视频/PikPak/Telegram）、按账号/媒体类型/日期分组；通过 `FileOpenPicker` 导入 HolyVideo JSON（调用 `catalog.parse` 校验、保存规范 JSON、写入 `storage.upsert_catalog` / `catalog.build_clips` / `storage.upsert_clips`）；通过 `FileSavePicker` 导出规范 JSON；删除目录；视频行可收藏或跳转播放。
- **播放器**：`MediaPlayerElement` + `MediaPlayer`；远端 http(s) 地址优先调用 `proxy.start` + `proxy.add_route`（携带插件/嗅探给出的 Referer/Cookie/UA）转换为 `http://127.0.0.1:<随机端口>/...` 本地回环地址播放；支持进度条拖动、时间显示、倍速（0.5×–2×）、全屏（隐藏导航栏 + AppWindow 全屏）与 `MediaPlayer.MediaFailed` 错误提示；播放中定期写入观看历史。
- **X 采集**：Cookie 粘贴解析（`auth_token=...; ct0=...` / JSON）并保存到 Credential Locker；博主采集调用 `x.collect` 异步任务（可取消）；支持包含转帖、跳过回复、保留他人来源视频、数量上限；展示保留/跳过统计与 warnings；采集结果 JSON 可导入主目录。
- **PikPak**：账号登录（`pikpak.sign_in`，密码不保存，会话与客户端配置保存到 Credential Locker）、分享链接解析（`pikpak.parse_share_link`）、解析分享信息/文件列表/文件详情 JSON 展示节点列表、直链/清晰度播放（经本地代理）、由当前视频节点调用 `pikpak.catalog_document` 生成目录并导入主目录。
- **Telegram**：配置 `tdjson.dll` 路径（通过 `HV_TDJSON_PATH` 传给核心）并检测状态（`telegram.tdjson_status`，未安装时显示清晰说明不崩溃）；完整登录状态机阶段表与阶段转换展示（`telegram.auth_phase`）；链接/`@username`/chatId 解析（`telegram.links`）；粘贴频道媒体 JSON 调用 `telegram.catalog_document` 生成并导入目录。
- **插件源**：选择或粘贴 Park 插件脚本（可一键载入随包示例 `Assets/leehaven.js`，并显示随包 `Assets/park_runtime.js`），由 core 的 rquickjs 执行 `plugin.load/manifest/feed/search/detail/videos/unload`；展示首页/搜索条目、详情、章节与播放地址（含自定义请求头）；播放时走本地代理。内置 **WebView2 嗅探桥**：在 `Microsoft.UI.Xaml.Controls.WebView2` 中打开页面，监听 `WebResourceResponseReceived` 中形如 `.mp4/.m3u8/.webm/.ts` 或 `video/*`/`mpegurl` 的响应，点击播放时附带当前 Referer 与 WebView2 Cookie（经本地代理转发）。
- **LeePark（秘密基地）**：导航栏底部入口，自动检测随包 `leepark\leepark.exe` 及设置路径、同目录与 `leepark/`、`LeePark/` 子目录下的 `leepark.exe`/`LeePark.exe`/`Lee_park.exe`/`Park.App.exe`；可一键启动，检测到已运行窗口时直接激活；通过 `HV_LEEPARK_DATA_DIR` 将宿主数据目录下的 `leepark\` 共享为 LeePark 数据目录；缺失时显示清晰状态与配置入口，不修改 `leepark/` 源码。
- **收藏 / 历史**：本地 SQLite（`storage.*`）列表，支持继续播放与删除；不回写外部站点。
- **设置**：主题（跟随系统/浅色/深色，立即应用并保存）、数据目录（`windows-settings.json` 引导配置，下次启动生效）、日志导出（`FileSavePicker`）、tdjson 路径、LeePark 路径、core 版本/数据库信息展示。
- **日志**：写入 `%LOCALAPPDATA%\HolyVideo\logs\holyvideo-yyyyMMdd.log`，设置页可导出最近日志。

## 构建与运行

### 前置条件

- .NET SDK 8.0、Rust stable（MSVC 目标）、Windows 10 19041+ x64。
- 首次构建需要 NuGet 还原 `Microsoft.WindowsAppSDK 1.6.250602001`、`Microsoft.Windows.SDK.BuildTools 10.0.26100.1742`、`Microsoft.Web.WebView2 1.0.2903.40`；测试项目使用 `Microsoft.NET.Test.Sdk 17.11.1`、`xunit 2.9.2`、`xunit.runner.visualstudio 2.8.2`。
- 嗅探页需要 Microsoft Edge WebView2 Runtime（Windows 11 通常已内置）。

### 命令（在仓库根目录，PowerShell）

```powershell
# 1. 核心测试与 Windows 动态库
cd core
cargo test --workspace
cargo build --release -p hv-ffi
cd ..

# 2. 把产物放到客户端期望的位置（Linux 产物为 libhv_core.so；Windows 为 hv_core.dll）
New-Item -ItemType Directory -Force clients\windows\native\win-x64 | Out-Null
Copy-Item core\target\release\hv_core.dll clients\windows\native\win-x64\hv_core.dll -Force

# 3. 构建、测试与发布
dotnet build clients\windows\HolyVideo.Windows.sln -c Release
dotnet test clients\windows\HolyVideo.Windows.Tests\HolyVideo.Windows.Tests.csproj -c Release
# 测试项目会条件复制 native\win-x64\hv_core.dll 到输出目录，也可用环境变量指定：
# $env:HV_CORE_LIB = (Resolve-Path clients\windows\native\win-x64\hv_core.dll).Path

dotnet publish clients\windows\HolyVideo.Windows\HolyVideo.Windows.csproj -c Release -r win-x64 --self-contained true -o clients\windows\publish\win-x64
```

在 Linux 上也可以用 .NET 8 SDK 对 `HolyVideo.Windows.Core` / `HolyVideo.Windows.Tests` 做离线验证（需要先 `cargo build --release -p hv-ffi` 得到 `libhv_core.so`）：`HV_CORE_LIB=core/target/release/libhv_core.so dotnet test clients/windows/HolyVideo.Windows.Tests/HolyVideo.Windows.Tests.csproj -c Release`。WinUI 3 应用本身仍需在 Windows 上完成 XAML 编译与发布。

发布目录应包含 `HolyVideo.Windows.exe`、`hv_core.dll`、`Assets\park_runtime.js`、`Assets\leehaven.js` 与随包 LeePark 模块 `leepark\leepark.exe`/`leepark\flutter_windows.dll`/`leepark\data\flutter_assets`（以及 Windows App SDK 自包含运行时文件）。仓库不提交二进制：`.github/workflows/windows-build.yml` 会在 windows-latest 上先 `cargo test --workspace`、`cargo build --release -p hv-ffi`，复制 DLL 后再运行真实 FFI 冒烟测试，并用 Flutter 3.50.2 在 `leepark/` 执行 `flutter build windows --release`，把产物复制到发布目录的 `leepark\` 子目录，最后上传 `HolyVideo-Windows-x64-portable.zip`。

### 数据与日志位置

- 引导配置：`%LOCALAPPDATA%\HolyVideo\windows-settings.json`（仅数据目录，不含凭据）
- 数据库与目录 JSON：默认 `%LOCALAPPDATA%\HolyVideo\data\`（`holyvideo.db` + `catalogs\`），可在设置页修改，下次启动生效
- 日志：`%LOCALAPPDATA%\HolyVideo\logs\`
- WebView2 用户数据：`%LOCALAPPDATA%\HolyVideo\WebView2\`
- 凭据：Windows Credential Locker（target 形如 `holyvideo.x.cookies:default`、`holyvideo.pikpak.session:default`）

## 已知限制（如实说明）

1. **WinUI XAML 仍需在 Windows 上编译**：本地 Linux 环境不能运行 Windows 的 `XamlCompiler.exe`（依赖 `kernel32.dll`），因此无法在本机完整构建 WinUI 3 应用；Core 类库、测试项目与 WinUI code-behind 的类型检查可在 Linux 上用 .NET 8 SDK 提前验证，最终 XAML 编译、打包和真实运行需要在 windows-latest 上完成，见工作流。
2. **PikPak 在线浏览尚未接入 FFI**：v1 `hv-ffi` 只暴露 `pikpak.sign_in`、`pikpak.parse_share_link`、`pikpak.parse_files/detail/share_info`、`pikpak.catalog_document`，没有在线列表/分享拉取与 CDN 刷新直链接口。因此当前 PikPak 页是“登录 + 解析粘贴的分享/文件 JSON + 直链播放 + 生成目录”，目录里的 `holyvideo-pp://` 引用无法直接播放，会提示到 PikPak 页解析出直链后播放。
3. **Telegram 依赖外部 tdjson 与平台壳**：`tdjson.dll` 需要用户自行提供（可设置路径或放入应用目录/PATH）。v1 core 仅提供 `DynamicTdJson` 动态加载抽象、状态机、链接/目录模型，不包含真实 TDLib 会话驱动；因此当前页面只展示状态机、tdjson 检测、链接解析与目录导入，真实登录/拉取频道媒体/播放 Telegram 引用（`holyvideo-tg://`）需要在平台壳接入 TDLib 会话后才能工作；播放 `holyvideo-tg://` 会给出明确提示而非崩溃。
4. **X 采集依赖线上接口**：`x.collect` 由 core 内置 HTTP 请求访问 X 接口，受网络、限流、账号 Cookie 有效性影响；取消异步任务是协作式的（Rust 侧当前只标记取消，正在进行的 HTTP 请求可能到返回后才结束）；应用不会读取浏览器，也不会绕过 CAPTCHA。
5. **播放器能力**：仅支持 http/https 流（经本地代理）、本地 `file://`/路径；不包含 DRM/CENC 解密、HLS 预取、画中画、后台音频、弹幕/评论；`MediaPlayer` 对 HLS/TS 的支持取决于 Windows 媒体组件。
6. **插件宿主限制**：core 的 `hv-plugin` 只执行 Park 脚本与内嵌 `park_runtime.js`，宿主 HTTP 使用 core 原生 `ureq`，不内置真实浏览器验证/Cloudflare 过挑战逻辑；需要浏览器验证的源可以在插件页用 WebView2 打开并通过嗅探播放，但 v1 未把 WebView2 响应/Cookie 回填给插件宿主。旧式 QuickJS 插件未迁移到 v1。
7. **安全与权限边界**：Credential Locker 仅在 Windows 生效（测试使用内存实现）；不实现外部站点登录/关注/点赞/评论/置顶，收藏与历史仅保存在本地。WebView2 嗅探播放时会把当前 Cookie 交给本地回环代理转发给媒体请求，请只在可信页面使用。
8. **LeePark 为独立 Flutter Windows 进程**：仓库仅提交 `leepark/windows/` 运行壳，不提交 Flutter 构建产物；CI 用 Flutter 3.50.2 构建 Release 并随便携包放入 `leepark\leepark.exe` 及全部 Flutter DLL 与 `data\flutter_assets`。宿主 `LeeparkLauncher` 通过 `HV_LEEPARK_DATA_DIR` 共享数据目录并支持激活已有窗口；LeePark 在 Windows 上仍按 Dart 平台守卫禁用内置视频、网页播放/在线游戏等移动端能力，WebView2 插件为 beta 且无按源 Profile 隔离。
9. **应用标识与更新**：unpackaged 自包含部署，不含 MSIX 安装器、代码签名、自动更新/OTA。

## 许可证

与仓库根目录 `LICENSE` 一致，采用 GPL-3.0-only。`Assets/park_runtime.js` 与 `Assets/leehaven.js` 复制自本仓库现有 `core/hv-plugin/assets/park_runtime.js` 与 `app/src/main/assets/park/sources/Leehaven.js`（原文件未改动）。未复制 HGhubX、Hentai-Park、FlClash/prism_ui、KernelSU 的代码或图标。
