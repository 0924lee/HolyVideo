# HolyVideo 跨端 core 架构说明（第 1 关）

## 1. 目标与约束

- **Android 端 UI 与行为不变**：`app/`（Miuix）与 `leepark/`（Flutter）零改动；本仓库新增的 `core/` 是平行、隔离的 Rust Workspace，不被 Android 现有 Gradle 构建引用。
- **Windows（WinUI 3 / C#）、iOS（SwiftUI / Swift）、鸿蒙（ArkUI / ArkTS + ohos-rs）** 使用各自原生 UI，业务逻辑统一沉到 `core/`。
- **Flutter leepark 保留**：现有 Flutter 代码保持原样；后续可按需通过 `dart:ffi` 或平台通道复用 `core/`。
- **干净重写**：`core/` 代码对照 HolyVideo 自己的 `app/src/main/java/com/holyvideo/app/` 与 `rust/cms-tls/` 独立实现；未复制 HGhubX、Hentai-Park、FlClash/prism_ui、KernelSU 的源码或图标。
- **许可证一致**：`core/` 与仓库根目录 `LICENSE` 一致，采用 **GPL-3.0-only**（`core/Cargo.toml` 的 `[workspace.package].license`，各 crate 继承）；从仓库内复制的 `park_runtime.js`、测试夹具与源码脚本同属本仓库 GPL-3.0-only 许可。
- **真实可运行**：全部 crate 真实编译、真实执行测试（SQLite、rquickjs、真实本地 HTTP 代理、tdjson C-ABI 抽象、FFI v1 端到端）。

## 2. 分层与 Crate 依赖

```
                     ┌──────────────────────────────┐
                     │            hv-ffi            │  v1 统一门面（C-ABI + JSON + 句柄 + 异步任务）
                     └──────────────────────────────┘
        ┌───────────┬───────────┬───────────┬───────────┬───────────┬───────────┐
   ┌────────▼───┐ ┌─▼────────┐ ┌▼─────────┐ ┌▼────────┐ ┌▼────────┐ ┌▼─────────┐
   │ hv-model   │ │hv-storage│ │hv-xcollect│ │hv-pikpak│ │hv-plugin│ │hv-proxy  │ hv-telegram
   └────────────┘ └──────────┘ └──────────┘ └─────────┘ └─────────┘ └──────────┘
```

- `hv-model`：统一领域模型与目录 JSON 兼容层（无网络、无平台依赖）。
- `hv-storage`：rusqlite（bundled）SQLite 持久化、`user_version` 迁移（对齐 Room v10）、`SecretStore` 抽象与内存实现。
- `hv-xcollect`：X 采集器（UserMedia / UserTweets / TweetResultByRestId、转发/引用/外链、他人来源视频开关）。
- `hv-pikpak`：PikPak 分享链接、目录/媒体响应解析、质量排序、目录遍历、鉴权与请求封装。
- `hv-plugin`：rquickjs 嵌入引擎 + HolyVideo `park_runtime.js` + DOM/URL polyfill + 宿主函数（request/crypto/cookies/persist/log/url.resolve）。
- `hv-proxy`：只绑定 `127.0.0.1` 的本地流媒体代理（自定义头策略、Range 转发、流式转发）。
- `hv-telegram`：TDLib `tdjson` C-ABI 动态加载抽象、请求/响应事件状态机、媒体模型与目录规则。
- `hv-ffi`：面向三端原生壳的统一 v1 门面（`cdylib` + `staticlib` + `rlib`）。

## 3. Android 功能 → core crate → 四端接入对照矩阵

| Android 现有能力（源码位置） | core crate / 模块 | v1 FFI / 原生入口 | Windows WinUI 3 | iOS SwiftUI | 鸿蒙 ArkUI | Flutter leepark |
| --- | --- | --- | --- | --- | --- | --- |
| 目录 JSON 解析/序列化（`catalog/Models.kt`、`CatalogParsers.kt`、`CatalogExport.kt`） | `hv-model::Catalog/Post/VideoItem/SourceVariant`（别名兼容、未知字段 `extra` 保留、往返保真） | `catalog.parse`、`catalog.validate`、`catalog.build_clips` | P/Invoke `hv_session_call` + `System.Text.Json` | C module map + `JSONDecoder` | ohos-rs NAPI + `JSON.parse` | 可保留现有 Dart 逻辑或后续 FFI 调用 |
| 目录条目展开/去重/排序（`CatalogJoiner.kt`） | `hv-model::Catalog::build_clips`、`FeedClip` | `catalog.parse` 统计 / `catalog.build_clips` | 同左 | 同左 | 同左 | 可选 FFI |
| 目录封面/排序/刷新（`CatalogRefresh.kt`、`CatalogListOrder.kt`） | 存储字段 + clips 模型；刷新编排留在平台层 | `storage.*` + 平台 UI 调度 | WinUI 服务层调用 FFI | Swift `ObservableObject` | ArkTS Store | leepark 暂保留现有实现 |
| 本地数据库（`data/Entities.kt`、`Daos.kt`、`HolyVideoDatabase.kt` v10） | `hv-storage::Database`（真实 SQLite，迁移 1→10，包含 catalogs/clips/playables/cms_*/plugin_*/watch_history/favorites/settings） | `storage.upsert_catalog`、`storage.catalogs`、`storage.upsert_clips`、`storage.clips_for_catalog`、`storage.upsert_favorite`、`storage.upsert_history`、`storage.upsert_plugin_source` 等 | 每端一个本地 SQLite 文件（可使用同一 schema） | Documents/Application Support 下 SQLite | 应用沙箱数据库路径 | 可按需接入 |
| 设置（`data/SettingsStore.kt` DataStore） | `hv-storage` `settings` KV 表（`set/get/delete/all`） | `storage.set_setting` / `storage.get_setting` / `storage.delete_setting` / `storage.all_settings` | 启动时读取并应用主题/播放偏好 | 同左 | 同左 | 可保留现有 Flutter 设置 |
| 播放记录/收藏（`DramaSpaceEntities.kt`、`DramaSpaceDao.kt`） | `hv-model::Favorite/History` + `hv-storage` CRUD | `storage.upsert_favorite/favorites/delete_favorite`、`storage.upsert_history/history/delete_history` | 原生页面调用 | 同左 | 同左 | 本地存储 |
| X 目录采集（`xcollect/XCollector.kt`、`XTimeline.kt`、`XCatalogWriter.kt`、`XHandles.kt`、`XSafety.kt`、`XCookiePaste.kt`） | `hv-xcollect`（可注入 `XTransport`；UserMedia/UserTweets/TweetResultByRestId；转发/引用/外链；`include_retweets`、`skip_replies`、`keep_foreign_videos`；安全过滤；Cookie 粘贴解析） | `x.parse_user`、`x.parse_timeline`、`x.parse_tweet`、`x.collect` | `hv_session_call("x.collect", ...)`（内部 ureq）或平台注入 HTTP | 同左 | 同左 | 可选 |
| X 登录 cookie 加密保存（`XCookieStore.kt`） | `hv-storage::SecretStore` trait + `SERVICE_X_COOKIES` | v1：`secrets.set/get/delete`（当前内存实现，见已知限制） | 第 2 关接 Windows Credential Locker | 第 2 关接 iOS Keychain | 第 2 关接 HUKS | — |
| PikPak 分享/目录/媒体（`pikpak/PikPakCatalog.kt`、`PikPakRef.kt`、`PikPakWalk.kt`、`PikPakCredentialStore.kt`、`PikPakErrors.kt`） | `hv-pikpak`（`PikPakShareLink`、`PikPakRef`、`PikPakPlayback`、`PikPakCatalog`、`PikPakQualities`、`PikPakWalk`、`PikPakPages`、`PikPakFolderPages`、`PikPakClient` 鉴权/刷新/列表/详情/分享请求封装） | `pikpak.parse_share_link`、`pikpak.parse_files`、`pikpak.parse_detail`、`pikpak.parse_share_info`、`pikpak.catalog_document`、`pikpak.sign_in` | 原生设置页登录调用 FFI；HTTP 可注入 | 同左 | 同左 | 可选 |
| 插件宿主与 LeePark Park 脚本（`plugin/PluginHost.kt`、`park/ParkEngine.kt`、`park/ParkCrypto.kt`、`park/ParkCookies.kt`、`assets/park/runtime/park_runtime.js`） | `hv-plugin`：rquickjs 真实执行 `park_runtime.js`；宿主函数 `request/crypto/cookies/persist/log` + `url.resolve`；DOM/URL polyfill；`ParkEngine::feed/search/detail/videos`；旧式 `PluginPlayInfo` 解析 | `plugin.load`、`plugin.manifest`、`plugin.invoke`、`plugin.feed`、`plugin.search`、`plugin.detail`、`plugin.videos`、`plugin.unload` | WinUI 页面使用 manifest/page/detail/video 数据；脚本线程隔离在核心 | SwiftUI 同左 | ArkUI 同左 | **leepark 保留现有 Flutter 实现**，后续可选复用 |
| 旧式 QuickJS 插件播放地址解析（`plugin/PluginPlayResult.kt`） | `hv-plugin::PluginPlayInfo` | 通过 Rust API / 后续接入 | 同左 | 同左 | 同左 | 保留现有 |
| 本地流媒体代理与请求头策略（`cms/CmsProxy.kt`、`CmsHeaderPolicy.kt`、`rust/cms-tls/`） | `hv-proxy`：仅绑定 `127.0.0.1`，路由 token、参考/UA/Cookie 策略（禁止 x.com/twitter.com）、Range 转发、16KB 块流式转发 | `proxy.start`、`proxy.add_route`、`proxy.status`、`proxy.stop` | `Windows.Media.Playback`/WebView2 播放本地 URL | `AVPlayer` 播放本地 URL | ArkUI `Video`/AVPlayer 播放本地 URL | 可通过平台通道/FFI 使用 |
| Telegram 登录与目录（`telegram/TelegramModel.kt`、`TelegramClient.kt`、`TelegramCatalog.kt`、`TelegramNative.kt` 等） | `hv-telegram`：`TdJsonApi` trait + `DynamicTdJson`（libloading 动态加载 tdjson 符号）；`TdClientSession` 状态机（授权阶段、`@extra` 请求响应关联、FloodWait）；`TelegramLinks/Ref/Playback/Import/Read/Catalog/ExportGuard` | `telegram.links`、`telegram.auth_phase`、`telegram.catalog_document`、`telegram.tdjson_status` | 各端提供 `tdjson.dll`；原生会话由平台壳承载 | 链接 `libtdjson.dylib`（或静态集成） | 鸿蒙侧加载/集成 tdjson，ArkTS 管理 UI 状态 | 可选 |
| 跨端错误模型 | `hv-model::AppError` + 各 crate 专属错误（统一映射 FFI 错误 JSON） | 信封 `{"ok":false,"error":{"code","message"}}` | `HvError` 解码 | `Error` 映射 | 异常映射 | — |
| 统一门面/异步调用 | `hv-ffi`：句柄表、`hv_session_call`、`hv_task_submit/poll/cancel`、`hv_string_free`、`hv_api_version` | 见 `hv-ffi/include/hv_core.h` | C# P/Invoke | Swift C 互操作 | ohos-rs NAPI 包装 | Dart FFI 可选 |

## 4. 平台专属能力边界

以下能力**不属于 core/**，由各端原生壳实现；core 只提供数据/纯业务逻辑或稳定接口：

1. **WebView 嗅探与浏览器回退**
   - Android：`ParkBrowser`/`CmsContentSniffer`/`WebViewMediaFetch` 等现有实现保持不变。
   - Windows：WebView2（CoreWebView2）请求拦截与 sniffing；iOS：`WKWebView`/`WKURLSchemeHandler`；鸿蒙：ArkWeb。
   - core 的 `hv-plugin` 宿主 `request` 返回诊断（`CLOUDFLARE`/`NETWORK`/`reason`），**不执行浏览器**；`mode: "browser"` 由平台壳在真实 WebView 中完成并回填响应/cookie。`hv-ffi` 当前注入的 `UreqHostHttp` 只做原生 HTTP。
2. **系统播放器/播放器栈**
   - Android：Media3/ExoPlayer（含 `CmsCenc` 解密、`PikPakStreamSource`、Telegram 分块缓冲等）。
   - Windows：MediaPlayer/WinUI MediaPlayerElement；iOS：AVPlayer/AVPlayerItem 自定义资源加载；鸿蒙：ArkUI Video/AVPlayer。
   - core 输出 `best_mp4_url`/`variants`/`holyvideo-pp://` 引用/`hv-proxy` 本地回环地址与 headers；**不包含 ExoPlayer/Media3、DRM/CENC 解密、播放器 UI、画中画、后台音频、弹幕/评论区**。`holyvideo-pp://` 的真实 CDN 解析由平台用 `hv-pikpak` 客户端按需换取（避免把签名 URL 写进目录）。
   - CMS（MacCMS）解析、CENC 解密与嗅探等尚未在 v1 core 实现，`hv-storage` 已保留 `cms_*` 表结构以便第 2 关迁移。
3. **系统钥匙串/安全存储**
   - 边界：`hv-storage::SecretStore` trait；v1 仅提供 `MemorySecretStore` 测试实现（FFI `secrets.*` 也是进程内内存）。
   - Windows：Credential Locker（`CredWriteW/CredReadW/CredDeleteW`，target 用 `service:account`）。
   - iOS：Keychain `kSecClassGenericPassword`，`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`。
   - 鸿蒙：HUKS 设备密钥 + Preferences/RelationalStore 密文保存（或 Asset Store）。
   - 第 2 关应把平台实现注入 `hv-ffi`（回调/额外 C-ABI 或由壳层直接持有密钥并在启动时注入）。
4. **更新机制**
   - Android：现有应用更新/OTA 不动；Windows：MSIX/App Installer 或自更新；iOS：App Store/TestFlight；鸿蒙：AppGallery/应用市场；core 不实现更新器，插件清单版本校验可复用 `hv-plugin`/`hv-storage`。
5. **TDLib 二进制分发**
   - core 只定义 `TdJsonApi` 函数指针抽象与动态加载器；各端负责随包/动态提供 tdjson 动态库与目录权限；未链接/未安装时编译与测试仍可运行。
6. **权限、文件选择器、下载到本地、系统分享、通知、媒体库扫描**：平台专属 UI 能力，不属于 core v1。

## 5. 第 2 关起的接入方式

### 5.1 C-ABI / JSON 契约（三端共同）

头文件：`hv-ffi/include/hv_core.h`。

- 版本校验：`hv_api_version() == 1`，`hv_version_json()` 返回 `{apiVersion, coreVersion, crates}`。
- 会话：`hv_session_create(config_json) -> u64`（0 失败，原因见 `hv_last_error()`）；`hv_session_destroy(handle)`。
- 同步：`hv_session_call(handle, method, payload_json) -> char*`，返回统一信封：
  - 成功：`{"ok":true,"apiVersion":1,"value":...}`
  - 失败：`{"ok":false,"apiVersion":1,"error":{"code":"...","message":"...","status?":...,"diagnostics?":{...}}}`
- 异步：`hv_task_submit(handle, method, payload_json) -> task_handle`；`hv_task_poll(task_handle)` 返回 `{"apiVersion":1,"state":"pending|running|done|failed|cancelled",...}`（`done` 带 `ok:true,value`，`failed` 带 `ok:false,error`）；`hv_task_cancel(task_handle)`。
- 内存所有权：所有返回的 `char*` 由 `hv_string_free` 释放；入参 `const char*` 生命周期由调用方保证；**NULL 安全**；FFI 边界捕获 Rust panic。
- 线程：句柄线程安全；`hv_session_call` 同步阻塞；长任务建议用 `hv_task_submit`，UI 线程轮询或由平台定时器驱动。
- 调用顺序：`hv_api_version` → `hv_session_create` → `hv_session_call`（如 `catalog.parse` / `storage.*` / `plugin.load` / `x.collect` / `proxy.*`）→ `hv_session_destroy`。

### 5.2 Windows（WinUI 3 / C#）

- 将 `hv_ffi.dll`（`cdylib`）随 MSIX 分发，或用 `staticlib` 链接进 C++/WinRT 桥。
- C#：`[DllImport("hv_ffi.dll", CallingConvention = CallingConvention.Cdecl)]` 声明 `hv_api_version/hv_session_create/hv_session_call/hv_string_free/...`；UTF-8 用 `Marshal.StringToCoTaskMemUTF8` / `Marshal.PtrToStringUTF8`；JSON 用 `System.Text.Json`；`hv_session_call` 的指针立即复制并释放。
- 第 2 关系统钥匙串：用 C#/C++ 实现 Credential Locker 并在 `hv-ffi` 增加桥接注入（或用本地加密文件 + DPAPI 作为过渡，但不能明文落盘）。
- WebView2 负责需要浏览器验证的源；播放用 WinUI MediaPlayerElement / WebView2，本地地址来自 `proxy.add_route`。
- UI 不直接做业务逻辑：目录/插件/收藏历史由 core 返回 JSON，C# ViewModel 渲染。

### 5.3 iOS（SwiftUI / Swift）

- 将 `libhv_ffi.a` 做成 XCFramework 或通过 Swift Package 的 C target 暴露 `hv_core.h`；`import hv_core`。
- `OpaquePointer`/`UnsafePointer<CChar>` 调用 C 函数；`JSONDecoder` 解析信封；`Task.detached` 调同步接口或轮询 `hv_task_poll`；注意 Swift 字符串转 UTF-8 C 字符串（`strdup` + defer free）并释放返回指针。
- Keychain 实现 `SecretStore`（service=`holyvideo.*`，account 用 SHA-256(账号) 或原始账号，值存 JSON/密钥字节）；第 2 关通过 FFI 桥接或 Swift 侧持有后注入。
- `WKWebView` 负责 browser 模式；`AVPlayer` 播本地代理地址。SwiftUI 只负责界面与状态展示。

### 5.4 鸿蒙（ArkUI / ArkTS + ohos-rs）

- 通过 `ohos-rs` 生成 NAPI 模块包装 `hv-ffi` 的 C-ABI（参考 `hv_core.h`），ArkTS 侧 `import hvCore from 'libhv_core.so'`；JSON 用 `JSON.parse/stringify`；字符串用 UTF8 转换后立即释放。
- 异步任务：ArkTS 侧用 `taskpool`/Worker 调 `hv_task_submit` + 定时器轮询 `hv_task_poll`，或由 NAPI 回调包装。
- 安全存储：HUKS 派生/保管密钥，密文落 Preferences；第 2 关桥接到 core。
- Web 组件（ArkWeb）负责 browser 模式；`Video` 组件/AVPlayer 播放本地回环代理地址。
- 页面用 ArkUI 原生声明式 UI，业务数据全部来自 FFI JSON。

### 5.5 Flutter leepark

- 保持现有 Flutter UI 与 Dart 逻辑不动；`core/` 与 `app/`、`leepark/` 在仓库中完全隔离。
- 后续可通过 `dart:ffi`（`DynamicLibrary.open("libhv_ffi.so")` 等）调用同一 JSON 门面，或通过平台通道复用原生壳已初始化的 core。
- Android 现有 `app/`（Miuix）与 `leepark/` 第 1 关零改动；若未来 Android 也接入 core，应新增桥接而非改动现有页面。

### 5.6 UniFFI 可选路线

v1 选择 JSON + C-ABI，因为 WinUI 3 P/Invoke、Swift C 互操作、鸿蒙 ohos-rs 对 C ABI 支持最成熟且零额外构建依赖。UniFFI 可作为**可选**增量：新增薄 crate（例如 `hv-ffi-uniffi`）以 `#[derive(uniffi::Object)]` 包装 `hv-ffi::api::Session`/任务句柄，用 `uniffi-bindgen` 生成 Swift/Kotlin 强类型绑定；鸿蒙仍可直接用 C-ABI。未在 v1 引入，避免增加构建链与鸿蒙适配风险。

## 6. 数据契约摘要

- **目录 JSON**：根 `{meta, posts}`（兼容根数组 / `items` / `data`）。`meta` 支持 `name/account/accounts/post_count/source/folder_id/folder_path/note/collected_at_shanghai`；`posts[]` 支持 `account/id/url/caption/created_at_shanghai/possibly_sensitive/videos`；`videos[]` 支持 `media_key/media_type/duration_ms/duration/width/height/preview_image_url/best_mp4_url/best_mp4_bit_rate/variants`，以及 `telegram`/`pikpak`/`mime_type` 等扩展字段。未知字段在每一层通过 `serde(flatten)` map 保留，往返不丢。
- **SQLite**：`hv-storage` schema v10 对齐 Android Room v10（1→10 迁移每一步在事务中执行并更新 `PRAGMA user_version`），额外 `settings` 表。
- **PikPak**：`pp1.<enc gcid>.<enc fileId>.<enc mediaId|->.<enc folderId>` 与 `holyvideo-pp://...` 不包含 CDN 签名；签名地址只在播放时由 `PikPakClient::resolve_download_url` 获取。
- **X**：`keep_foreign_videos` 默认关闭；开启后保留挂在帖子里的他人视频并纳入转帖；引用推文不当作自己的视频；外链推文只保留 `externalUrls`，不回头抓取被链接原帖。
- **Park 插件**：`Park.register` 定义 → `Park.setup` 返回 manifest → `Park.invoke` 调用 `feed/search/detail/videos`；宿主 HTTP 通过 `HostHttpClient` 注入，测试可用 Mock。

## 7. 测试策略

- 每个 crate 的真实测试：
  - `hv-model`：目录 JSON 往返保真（含未知字段）、别名兼容、PikPak/Telegram 目录、校验边界、Clip 展开排序去重。
  - `hv-storage`：真实 SQLite 内存/文件、v1→v10 迁移与回填、Telegram 封面 5→6 迁移、CRUD、`SecretStore`。
  - `hv-xcollect`：现有 X 夹具全部规则（过滤/转发/他人来源/限流/缺 feature 重试/Cookie 粘贴/句柄）、外链与引用/转帖/TweetResultByRestId。
  - `hv-pikpak`：目录文档与脱敏、质量/遍历/分页/文件夹、分享链接校验、请求封装（登录/列表/详情/分享/401 刷新）、错误脱敏。
  - `hv-plugin`：真实 rquickjs 执行自写插件与仓库内现有 `Leehaven.js`（首页/搜索/详情/播放地址）、crypto 向量、cookie/persist、错误路径、旧式 `PluginPlayInfo`。
  - `hv-proxy`：真实本地上游服务器 + 回环代理，校验 Referer/Cookie/UA/Range/206/Content-Range、禁止头过滤、首块流式到达。
  - `hv-telegram`：tdjson 未安装时不崩溃、状态机完整登录链路与 `@extra` 响应关联、FloodWait、媒体模型/目录/导出护栏。
  - `hv-ffi`：C-ABI 版本/句柄/NULL 安全、目录+存储+安全存储、插件与异步任务、PikPak/Telegram/X 解析、真实回环代理端到端。
- 夹具来源：`hv-xcollect/tests/fixtures/*.json` 与 `hv-plugin/tests/fixtures/Leehaven.js` 复制自 HolyVideo 本仓库现有测试资源与账号脚本（未改动原文件）。

## 8. 已知限制（v1）

- `hv-ffi` 内 `secrets.*` 当前为内存实现，尚未桥接三端系统钥匙串（trait 已就绪）。
- FFI v1 只暴露了常用存储 CRUD；CMS/MacCMS 解析、CENC 解密、HLS 预取、图片解密等 Android 现有复杂模块未迁移，保留给后续关卡。
- `hv-telegram` 已实现 tdjson 动态加载抽象与完整请求/响应状态机，但 FFI v1 仅暴露模型/解析/目录/状态检测；真实 TDLib 会话驱动需要平台壳持有 `TdClientSession`（或后续在 FFI 增加会话绑定）。
- `hv-plugin` 目前聚焦 Park 脚本（`park_runtime.js`），未在 core 重写旧式 QuickJS 插件宿主全部加密/P256/HTMLQuery 函数（已迁移 `PluginPlayInfo` 解析）；旧插件仍走 Android 现有实现。
- 本地回环代理的 `hv-ffi` 会话共享一个代理实例；`proxy.add_route` 路由表随会话释放，长生命周期播放建议壳层管理会话生命周期。
- 需要真实网络的服务（X/PikPak 线上接口、TDLib、真实源站）在测试中均用可注入 mock 覆盖，未在单元测试访问公网。
