# HolyVideo iOS 客户端（SwiftUI + HvCoreKit）

这是第 3 关的 iOS 原生客户端，位于 `clients/apple/`。业务逻辑通过 Rust `core/` 的 `hv-ffi` v1 C-ABI（JSON 信封）统一接入，界面使用 iOS 16.0+ SwiftUI。本目录不修改 `app/`、`leepark/` 与 `browse/`。

## 目录结构

```
clients/apple/
├── HvCoreKit/                         # Swift Package（swift-tools-version 5.9）
│   ├── Package.swift                  # CHvCore C target + HvCoreKit Swift target + XCTest
│   ├── Sources/CHvCore/
│   │   ├── include/hv_core.h          # 从 core/hv-ffi/include/hv_core.h 复制的头文件
│   │   ├── include/module.modulemap   # module CHvCore
│   │   └── shim.c
│   ├── Sources/HvCoreKit/
│   │   ├── HvCoreNative.swift         # C 函数与字符串释放封装
│   │   ├── HvCoreClient.swift         # 会话、信封解析、错误、async 调用与任务轮询
│   │   ├── HvCoreError.swift          # HvCoreError / ErrorDescriber / HvJSON / JSONValue
│   │   ├── CatalogModels.swift        # 目录、片段、收藏、历史、插件源、版本模型
│   │   ├── XModels.swift / PikPakModels.swift / PluginModels.swift
│   │   ├── TelegramModels.swift / ProxyModels.swift
│   │   ├── CatalogService.swift / LibraryService.swift / ProxyService.swift
│   │   ├── XCollectService.swift / PikPakService.swift / TelegramService.swift
│   │   ├── PluginService.swift / Secrets.swift / Utilities.swift
│   │   └── ...
│   └── Tests/HvCoreKitTests/          # 真实链接 libhv_core.a 的 XCTest
├── HolyVideoApp/                      # SwiftUI App 源码与 Info.plist
│   ├── HolyVideoApp.swift / RootView.swift
│   ├── Support/                       # AppRuntime、AppLogger、SharedViews
│   └── Views/                         # 片库、播放器、插件、WebView 嗅探、采集、LeePark、设置
├── Resources/
│   ├── park_runtime.js                # 从 core/hv-plugin/assets 复制（core 内嵌同一份）
│   └── leehaven.js                    # 随包示例 Park 插件脚本
├── scripts/
│   ├── build_leepark_ios_frameworks.sh # 在隔离副本构建 leepark/ 的 iOS XCFrameworks
│   └── embed_leepark_extra_frameworks.sh # 构建阶段嵌入额外传递框架
├── project.yml                        # XcodeGen 配置（生成 HolyVideo.xcodeproj）
├── .gitignore                         # 忽略生成的 xcodeproj/Frameworks/build 等
└── README.md
```

## 构建与测试（macOS / Xcode 命令行）

前置条件：Xcode（含命令行工具与 iOS SDK）、Rust stable（含 `aarch64-apple-ios`、`aarch64-apple-ios-sim` 或宿主目标）、XcodeGen（`brew install xcodegen`）、Flutter 3.50.x（Dart >= 3.14.0）、CocoaPods 与 Python 3（用于构建 leepark/ 的 iOS add-to-app 框架）、以及 `cargo` 可用的 C 编译环境（Xcode clang 用于 `rusqlite` bundled SQLite 与 `rquickjs` QuickJS）。`core/hv-plugin/Cargo.toml` 已为 `rquickjs` 启用 `bindgen` feature，用于给缺少预置绑定的 iOS 目标（`aarch64-apple-ios` / `aarch64-apple-ios-sim`）生成 C 绑定，因此需要 Xcode 自带的 libclang（工作流会从 `xcode-select -p` 推导并设置 `LIBCLANG_PATH`）。仓库不提交 `clients/apple/Frameworks/`、生成的 `HolyVideo.xcodeproj` 与 IPA。

```bash
# 1. core 测试
cd core
cargo test --workspace

# 2. iOS 真机 + 模拟器静态库
cargo build --release -p hv-ffi --target aarch64-apple-ios
cargo build --release -p hv-ffi --target aarch64-apple-ios-sim

# 3. 宿主 macOS 静态库（供 SwiftPM 测试真实链接；放到仅含 .a 的目录，
#    避免 macOS 的 -lhv_core 优先选中同目录的 libhv_core.dylib）
cargo build --release -p hv-ffi
mkdir -p target/host-static
cp target/release/libhv_core.a target/host-static/libhv_core.a
cd ..

# 4. 用 xcodebuild 打包 HvCore.xcframework（静态库 + 头文件）
mkdir -p clients/apple/Frameworks
xcodebuild -create-xcframework \
  -library core/target/aarch64-apple-ios/release/libhv_core.a \
  -headers core/hv-ffi/include \
  -library core/target/aarch64-apple-ios-sim/release/libhv_core.a \
  -headers core/hv-ffi/include \
  -output clients/apple/Frameworks/HvCore.xcframework

# 5. SwiftPM 测试（真实链接宿主 libhv_core.a，覆盖 FFI、SQLite、插件、回环代理与解析）
cd clients/apple/HvCoreKit
swift test -Xlinker -L"$(cd ../../../core/target/host-static && pwd)"
cd ..

# 6. 在隔离副本构建 leepark/ 的 iOS XCFrameworks
#    同时输出到 clients/apple/Frameworks/LeePark/Debug/（含模拟器 kernel_blob.bin）
#    与 Frameworks/LeePark/Release/（真机 AOT）；目录已忽略
clients/apple/scripts/build_leepark_ios_frameworks.sh
#    模拟器运行/截图构建需使用 Debug 产物：工程默认链接 Release/，可在模拟器构建前替换：
#    rm -rf clients/apple/Frameworks/LeePark/Release
#    mv clients/apple/Frameworks/LeePark/Debug clients/apple/Frameworks/LeePark/Release

# 7. 生成 Xcode 工程并做无签名真机编译
xcodegen generate
xcodebuild -project HolyVideo.xcodeproj \
  -scheme HolyVideo \
  -configuration Release \
  -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  -derivedDataPath build/DerivedData \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" \
  build
```

`Package.swift` 通过 `linkerSettings` 声明 `.linkedLibrary("hv_core")`、`.linkedLibrary("resolv")`、`.linkedLibrary("iconv")` 以及 `Security`/`CoreFoundation` 框架；`swift test` 时用 `-Xlinker -L<宿主 libhv_core.a 所在目录>`（或先设置 `HV_CORE_LIB_DIR` 再运行 `swift test -Xlinker -L"$HV_CORE_LIB_DIR"`）指定库搜索路径。App 工程通过 `project.yml` 的 `LIBRARY_SEARCH_PATHS[sdk=...]` 指向 `HvCore.xcframework` 对应切片，使 Xcode 链接 HvCoreKit 的 `-lhv_core` 与 XCFramework 依赖都能解析。

### 本地 Linux 环境限制（如实说明）

本仓库当前开发机为 Linux，没有 Swift/Xcode/clang 的 Apple SDK，因此无法在本机编译 Swift 代码，也无法在本地交叉编译 `ring`、`rquickjs`、`rusqlite` bundled 等需要 Apple SDK 的 C 依赖。已经在本地验证：

- `cd core && cargo check --workspace && cargo test --workspace` 全部通过；
- 纯 Rust crate（`hv-model`、`hv-pikpak`、`hv-xcollect`、`hv-telegram`）可对本机添加的 `aarch64-apple-ios` / `aarch64-apple-ios-sim` 目标 `cargo check` 通过；
- `.github/workflows/ios-build.yml` 会在 `macos-latest` 上执行完整的 Xcode 编译、SwiftPM XCTest、无签名 IPA 打包与校验。

Swift 源码已经按 Swift 5.9 / iOS 16.0 可用 API 仔细自查，但最终仍需以 `ios-build.yml` 的 macOS 构建结果为准。

## 无签名 IPA 与侧载

工作流最后会生成 `clients/apple/HolyVideo-iOS-unsigned.ipa`（`Payload/HolyVideo.app`，包含 `Info.plist`、`park_runtime.js`、`leehaven.js` 与 arm64 Mach-O 可执行文件）。这是**未签名**构建，不能直接安装到普通设备，需要自行签名/侧载：

- 使用 **AltStore / SideStore** 导入 IPA 并用你自己的 Apple ID 重签（注意免费开发者账号的 7 天有效期与 3 个应用限制，SideStore 需要配对文件/Anisette 等按其文档配置）；
- 或使用 **TrollStore**（仅支持对应系统版本的设备，按 TrollStore 文档安装）；
- 或用 **Xcode** 打开 `project.yml` 生成的工程，在 Signing & Capabilities 中选择自己的 Team 并真机运行；
- 或使用其他自签工具（如 iOS App Signer + 自有开发者证书）。

`project.yml` 中 `CODE_SIGNING_ALLOWED` 等可由命令行覆盖，例如在具备签名证书与 Team 的机器上：

```bash
xcodebuild -project HolyVideo.xcodeproj -scheme HolyVideo -configuration Release \
  -sdk iphoneos -destination 'generic/platform=iOS' \
  DEVELOPMENT_TEAM=<你的 Team ID> CODE_SIGN_STYLE=Automatic CODE_SIGNING_ALLOWED=YES build
```

应用不包含自动更新/OTA、TestFlight 或 App Store 发布流程。

## 功能清单

- **片库**：Application Support 下真实 SQLite；目录列表、片段加载、搜索、筛选（全部/可播放/视频/PikPak/Telegram）、分组（不分组/按账号/按类型/按日期）、标签展示、收藏、播放历史；通过 `fileImporter` 导入 HolyVideo JSON，通过 `fileExporter` 导出规范目录 JSON；依赖 core 的 `catalog.parse`/`catalog.build_clips`/`storage.*`，未知字段由 core 往返保留。
- **播放器**：`AVPlayer` + SwiftUI `VideoPlayer`。远端 `http(s)` 地址优先调用 `proxy.start` + `proxy.add_route`（附带插件/嗅探提供的 Referer/Cookie/UA）转换为 `http://127.0.0.1:<随机端口>/...` 本地回环地址；支持 0.5×–2.0× 倍速、进度条拖动、续播（读取历史位置并写回 SQLite）、每 5 秒与结束时保存观看历史。`holyvideo-pp://`/`holyvideo-tg://`/缺失直链会显示明确提示而不是崩溃。
- **X 采集**：粘贴 Cookie 解析（`auth_token=...; ct0=...` 或 JSON），凭据写入 iOS Keychain；`x.collect` 通过 FFI 异步任务（`hv_task_submit`/`hv_task_poll`）执行并支持取消；支持包含转帖、跳过回复、保留他人来源视频、数量上限；结果 JSON 可导入片库；另提供 `x.parse_user/parse_timeline/parse_tweet` 辅助能力与单元测试。
- **PikPak**：账号登录（`pikpak.sign_in`，密码不保存，会话与客户端配置写入 Keychain）、分享链接解析、解析分享信息/文件列表/文件详情 JSON、从文件详情直接播放直链（经本地回环代理）、用当前视频节点调用 `pikpak.catalog_document` 生成目录并导入片库。
- **Telegram**：`telegram.tdjson_status` 状态检测与路径设置、`telegram.auth_phase` 授权阶段机展示、`telegram.links` 链接/`@username`/chatId 解析、`telegram.catalog_document` 生成目录并导入片库。iOS 上 core 会明确返回“禁止动态加载未签名 tdjson”的状态说明，不崩溃。
- **插件源**：随包内置 `park_runtime.js`（core 内嵌同一份）与 `leehaven.js` 示例脚本；支持 `plugin.load/manifest/feed/search/detail/videos/unload`，展示 manifest、首页条目、搜索、详情、分集与播放地址（含自定义请求头），播放走本地回环代理。
- **WKWebView 辅助与视频嗅探**：真实 `WKWebView` 打开页面，注入脚本观察 DOM 视频标签、fetch/XHR 与 performance resource entries 中形如 `.mp4/.m3u8/.mpd/.webm/.mov/.mkv/.ts/.flv` 的候选地址；点击播放时附带来源页面 Referer 与当前 WebView Cookie 经本地回环代理播放。
- **LeePark 标签页**：以 Flutter add-to-app 方式嵌入 `leepark/` 真实首页（FlutterEngine + FlutterViewController）；宿主实现 `Lee_park/platform.claimSourceEngine` 与 `Lee_park/downloads`（有限 `beginBackgroundTask` 租约，到期回调 `interrupted`），并注册 `GeneratedPluginRegistrant` 与 objective_c/sqlite3 native assets；构建在隔离副本中接入 `leepark/tools/ios_webview.py` 补丁，不修改 `leepark/`。
- **设置页**：主题（跟随系统/浅色/深色，保存到 core settings 并即时应用）、Application Support 数据目录信息、回环代理状态与停止按钮、诊断信息（core 版本 JSON、会话信息、代理状态、日志末尾，可复制）、GPL-3.0-only 关于信息与未签名侧载说明。

## FFI 方法与 Swift 绑定对照

| FFI 方法 | Swift 入口 |
| --- | --- |
| `hv_api_version` / `hv_version_json` / `hv_last_error` / `hv_string_free` | `HvCoreNative`、`HvCoreClient.versionJson()` |
| `hv_session_create` / `hv_session_destroy` / `hv_session_info` | `HvCoreClient.open(databasePath:)`、`close()`、`sessionInfo()` |
| `hv_session_call` | `HvCoreClient.callSync` / `call`（async 后台队列） |
| `hv_task_submit` / `hv_task_poll` / `hv_task_cancel` | `HvCoreClient.executeTask`（轮询状态、取消）、`cancelTask` |
| `catalog.parse` / `catalog.validate` / `catalog.build_clips` | `CatalogService.parse` / `validate` / `buildClips` |
| `storage.*`（设置/目录/片段/收藏/历史/插件源） | `SettingsService`、`CatalogService`、`LibraryService`、`PluginService` |
| `secrets.set/get/delete` | `HvCoreClient.call` 封装 + App 侧 `SecretStore`（`KeychainSecretStore` / `InMemorySecretStore`） |
| `x.parse_user/parse_timeline/parse_tweet/collect` | `XCollectService` |
| `pikpak.parse_share_link/parse_files/parse_detail/parse_share_info/catalog_document/sign_in` | `PikPakService` |
| `telegram.links/auth_phase/catalog_document/tdjson_status` | `TelegramService` |
| `plugin.load/manifest/feed/search/detail/videos/invoke/unload` | `PluginService` |
| `proxy.start/add_route/status/stop` | `ProxyService`、`PlaybackService` |

## 已知限制（如实说明，不粉饰）

1. **本机未实际编译 Swift**：如上所述，Linux 环境没有 Xcode/Swift，Swift 侧只做了人工静态自查与 YAML 校验；需要以 `macos-latest` 上 `ios-build.yml` 的 `swift test`、`xcodebuild` 结果为准。
2. **PikPak 在线浏览未接入 FFI**：v1 `hv-ffi` 只暴露登录、解析与目录文档接口，没有在线分享/文件列表/详情拉取与 CDN 刷新直链接口。当前 PikPak 页是“登录 + 解析粘贴的分享/文件 JSON + 文件详情直链播放 + 生成目录”，目录里的 `holyvideo-pp://` 引用不能直接播放，会提示去 PikPak 页解析直链。
3. **Telegram 依赖 TDLib 且 iOS 禁止动态加载**：`tdjson` 需要用户自行提供，但 iOS 不允许应用动态加载未签名 dylib，core 在 iOS 上会返回明确的未加载状态说明且不崩溃。v1 core 不含真实 TDLib 会话驱动；Telegram 页只提供状态检测、授权阶段机展示、链接解析、目录 JSON 生成与导入，真实登录/拉流/播放 Telegram 引用需要在宿主工程静态集成 TDLib 并由平台壳持有 `TdClientSession`。
4. **X 采集依赖线上接口**：`x.collect` 由 core 内置 HTTP 请求访问 X 接口，受网络、限流、账号 Cookie 有效性影响；取消异步任务是协作式的（Rust 侧当前只标记取消，正在进行的 HTTP 请求可能到返回后才结束）；应用不读取浏览器、不绕过 CAPTCHA，也不做外部账号登录/点赞/评论/关注/历史回写。
5. **播放器能力边界**：AVPlayer 播放本地回环代理的 http(s) 流或本地文件；不包含 DRM/CENC 解密、HLS 预取/转码、画中画、后台音频、弹幕/评论、下载到相册。HLS/TS 的实际可播性取决于 core 转发与 AVPlayer 支持；`holyvideo-pp://`、`holyvideo-tg://` 与缺失直链只显示说明。应用切后台后系统可能暂停 AVPlayer，本地回环代理路由表随会话释放。
6. **插件宿主限制**：core 只执行 Park 脚本与内嵌 `park_runtime.js`，宿主 HTTP 使用 core 原生 `ureq`，不内置浏览器验证/Cloudflare 过挑战逻辑；旧式 QuickJS 插件未迁移到 v1。需要浏览器验证的源可以在插件页用 WKWebView 辅助/嗅探，但嗅探仅能观察注入脚本可见的 DOM/fetch/XHR/资源计时地址，无法保证捕获所有流，也不会把 WebView 响应回填给插件宿主。
7. **LeePark 集成边界**：`leepark/` 以 Flutter 3.50.x add-to-app 框架嵌入同一进程，构建产物不入库；iOS 不实现 Android 专属的 `Lee_park/http`、`Lee_park/media`、后台订阅 JobService、音声后台播放与网页播放器 Android 隔离等能力，Dart 侧按平台守卫降级。iOS 仍受限于未签名构建与真机未验证，需以 macOS CI 与真机冒烟为准。
8. **安全与权限边界**：X Cookie 与 PikPak 会话/配置保存在 iOS Keychain（`kSecClassGenericPassword`，`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`），不写入日志或目录；FFI 的 `secrets.*` 在 core 中仍是进程内内存实现，App 侧使用 Keychain 存储而不依赖它。收藏与历史只存本机 SQLite，不回写站点。WebView 嗅探播放会把当前页面 Cookie 交给本地回环代理，请只在可信页面使用。
9. **未签名与更新**：不包含代码签名、IPA 签名、自动更新/OTA、App Store/TestFlight 流程；未签名 IPA 需要 AltStore/SideStore/TrollStore/自签等方式侧载。

## 许可证

与仓库根目录 `LICENSE` 一致，采用 **GPL-3.0-only**。`core/` 与 `clients/apple/` 独立重写；`clients/apple/Resources/park_runtime.js` 与 `leehaven.js` 复制自本仓库现有 `core/hv-plugin/assets/park_runtime.js` 与 `clients/windows/HolyVideo.Windows/Assets/leehaven.js`（原文件未改动，同属 GPL-3.0-only）。未复制 HGhubX、Hentai-Park、FlClash/prism_ui、KernelSU 的源码或图标；界面图标使用系统 SF Symbols 或自绘/文字。
