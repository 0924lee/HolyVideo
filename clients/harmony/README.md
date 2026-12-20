# HolyVideo HarmonyOS NEXT 客户端（ArkUI / ArkTS + N-API）

这是第 4 关的 HarmonyOS NEXT 原生 ArkUI 客户端，位于 `clients/harmony/`。业务逻辑通过 Rust `core/` 的 `hv-ffi` v1 C-ABI（JSON 信封）统一接入，界面使用 ArkUI 声明式 ArkTS 编写，原生桥接采用稳定的 Node-API（N-API）C++ 封装，不引入 ohos-rs 生成链。本目录不修改 `app/`、`leepark/` 与 `browse/`，也不修改现有 Android / Windows / iOS / x-catalog 工作流。

> **如实说明**：本机是 Linux，没有 DevEco Studio、HarmonyOS 模拟器或预装 OHOS SDK，也**没有在真机或模拟器上运行过界面**。开发机从 `isaced/setup-ohos@v1` 使用的同一镜像地址下载了 DevEco command-line-tools 6.1.1.300（hvigor 6.24.4 / ohpm 6.1.2.285 / API 24 SDK）到 `/tmp` 做本地验证，已实际完成：
>
> - `core` 的 `cargo check/test --workspace`（全部通过）；
> - `aarch64-unknown-linux-ohos` 目标下 `hv-ffi` 完整交叉编译（生成 `libhv_core.so` / `libhv_core.a`，aarch64 ELF）；
> - 纯逻辑宿主 Node 24 测试；
> - 宿主 `libhv_core.so` 的 C FFI 冒烟测试；
> - `ohpm install`、CMake/N-API 原生模块编译与 `hvigorw assembleHap --mode module -p module=entry@default -p product=default -p buildMode=release --no-daemon` 无签名 HAP 打包；
> - HAP `unzip -t` 校验、包内 rawfile / aarch64 原生库 / `module.json` 检查，以及 `libhvcore_napi.so` 的 `DT_NEEDED` 为 `libhv_core.so`（不是构建机绝对路径）。
>
> 仍未验证：真机/模拟器上的界面交互、AVPlayer 实际播放、Asset Store / DocumentViewPicker / ArkWeb 在设备上的真实表现，以及 X/PikPak 线上网络流程。CI 工作流会独立重新执行完整构建与校验。

## 目录结构

```
clients/harmony/
├── README.md                       # 本文件
├── .gitignore
├── build-profile.json5             # 工程级构建配置（compatible SDK 12 / target/compile SDK 24）
├── oh-package.json5 / oh-package-lock.json5
├── hvigorfile.ts
├── hvigor/hvigor-config.json5
├── AppScope/
│   ├── app.json5                   # bundleName com.holyvideo.harmony，GPL-3.0-only
│   └── resources/base/{element/string.json,media/app_icon.png}（自绘图标）
├── entry/                          # 主模块（entry）
│   ├── oh-package.json5            # 依赖本地类型包 libhvcore_napi.so
│   ├── build-profile.json5         # externalNativeOptions 指向 src/main/cpp/CMakeLists.txt，abiFilters arm64-v8a
│   ├── hvigorfile.ts
│   ├── libs/.gitkeep               # CI / 本地把 libhv_core.so 放到 entry/libs/arm64-v8a/（不提交二进制）
│   └── src/
│       ├── main/
│       │   ├── module.json5        # EntryAbility、minimal 权限 ohos.permission.INTERNET
│       │   ├── ets/
│       │   │   ├── entryability/EntryAbility.ets
│       │   │   ├── common/HvLogic.ts        # 纯 TS 逻辑与模型（ArkTS 与宿主机 Node 共用）
│       │   │   ├── pages/                   # Index、CatalogDetail、Player、Favorites、History、WebSniff
│       │   │   ├── services/                # HvCoreClient（N-API 封装）、业务服务、Asset Store、文件与日志
│       │   │   └── views/                   # 片库/插件/采集/LeePark/设置标签页与子面板
│       │   ├── cpp/
│       │   │   ├── CMakeLists.txt           # 链接预编译 libhv_core.so（arm64-v8a）
│       │   │   ├── napi_init.cpp            # N-API C++ 封装（同步 + napi_async_work 异步）
│       │   │   ├── include/hv_core.h        # 与 core/hv-ffi/include/hv_core.h 同步的副本
│       │   │   └── types/libhvcore_napi/    # Index.d.ts + oh-package.json5
│       │   └── resources/
│       │       ├── base/{element,media,profile/main_pages.json}
│       │       └── rawfile/{park_runtime.js,leehaven.js}  # 原样复制，未改动源文件
│       └── test/                   # Hypium Local Test 用例（List.test.ets / LocalUnit.test.ets）
├── tests/node/logic.test.mjs       # 宿主机 Node 24 纯逻辑测试（CI 必跑）
├── native-tests/hv_ffi_smoke.c     # 宿主机真实链接 libhv_core.so 的 C FFI 冒烟测试（CI 必跑）
└── scripts/                        # 预留本地辅助脚本目录
```

## 构建方式

### 方式一：DevEco Studio（图形界面）

1. 用 DevEco Studio 打开 `clients/harmony/`（Stage 模型，HarmonyOS NEXT，API 12+）。
2. 先准备原生库：在 `core/` 执行 `cargo build --release -p hv-ffi --target aarch64-unknown-linux-ohos`（需要 OpenHarmony SDK native 工具链，见下），把 `libhv_core.so` 复制到 `clients/harmony/entry/libs/arm64-v8a/libhv_core.so`。
3. 执行 `ohpm install` 后同步工程，使用 DevEco 的 **Build > Build Hap(s)/APP(s)** 构建；DevEco 调试运行会自动使用你自己的调试签名。
4. 若只需要未签名 HAP，可在 Build 配置中留空 `signingConfigs`（本仓库提交的 `build-profile.json5` 即为空签名配置），或命令行构建。

### 方式二：命令行（Linux / DevEco command-line-tools）

前置条件：

- Rust stable 与 `aarch64-unknown-linux-ohos` target（`rustup target add aarch64-unknown-linux-ohos`）；
- DevEco Studio 或 DevEco command-line-tools（`hvigorw`、`ohpm`、Node 与 HarmonyOS SDK，含 `native/llvm`、`native/sysroot`、`ohos.toolchain.cmake`）；
- `gcc`（仅用于宿主机 FFI 冒烟测试）。

```bash
# 1. 宿主机纯逻辑测试（Node 24 直接运行 .ts）
cd clients/harmony
node --test tests/node/logic.test.mjs
cd ../..

# 2. core 测试
cd core
cargo check --workspace
cargo test --workspace

# 3. 宿主 libhv_core.so 与 C FFI 冒烟
cargo build --release -p hv-ffi
cd ..
gcc -std=c11 -Wall -Wextra -I core/hv-ffi/include \
  clients/harmony/native-tests/hv_ffi_smoke.c \
  -L core/target/release -lhv_core \
  -Wl,-rpath,"$PWD/core/target/release" \
  -o /tmp/hv_ffi_smoke
/tmp/hv_ffi_smoke clients/harmony/entry/src/main/resources/rawfile/leehaven.js

# 4. 配置 OHOS NDK 工具链（示例变量，按实际 SDK 路径设置）
export OHOS_NDK_HOME=/path/to/sdk/default/openharmony/native
TOOLCHAIN_DIR=/tmp/ohos-clang
mkdir -p "$TOOLCHAIN_DIR"
cat > "$TOOLCHAIN_DIR/clang" <<EOF
#!/bin/sh
exec "$OHOS_NDK_HOME/llvm/bin/clang" -target aarch64-linux-ohos --sysroot="$OHOS_NDK_HOME/sysroot" -D__MUSL__ "\$@"
EOF
cat > "$TOOLCHAIN_DIR/clang++" <<EOF
#!/bin/sh
exec "$OHOS_NDK_HOME/llvm/bin/clang++" -target aarch64-linux-ohos --sysroot="$OHOS_NDK_HOME/sysroot" -D__MUSL__ "\$@"
EOF
chmod +x "$TOOLCHAIN_DIR/clang" "$TOOLCHAIN_DIR/clang++"
export LIBCLANG_PATH="$(dirname "$(find "$OHOS_NDK_HOME/llvm" -name 'libclang.so*' -print -quit)")"
export CC_aarch64_unknown_linux_ohos="$TOOLCHAIN_DIR/clang"
export CXX_aarch64_unknown_linux_ohos="$TOOLCHAIN_DIR/clang++"
export AR_aarch64_unknown_linux_ohos="$OHOS_NDK_HOME/llvm/bin/llvm-ar"
export CARGO_TARGET_AARCH64_UNKNOWN_LINUX_OHOS_LINKER="$TOOLCHAIN_DIR/clang"
export BINDGEN_EXTRA_CLANG_ARGS="--target=aarch64-linux-ohos --sysroot=$OHOS_NDK_HOME/sysroot -D__MUSL__"

# 5. 交叉编译 hv_core（cdylib + staticlib）
cd core
cargo build --release -p hv-ffi --target aarch64-unknown-linux-ohos
cd ..
mkdir -p clients/harmony/entry/libs/arm64-v8a
cp core/target/aarch64-unknown-linux-ohos/release/libhv_core.so \
  clients/harmony/entry/libs/arm64-v8a/libhv_core.so

# 6. 安装 OHPM 依赖（hypium 与本地 libhvcore_napi.so 类型包）并构建未签名 HAP
cd clients/harmony
ohpm install
hvigorw assembleHap \
  --mode module \
  -p module=entry@default \
  -p product=default \
  -p buildMode=release \
  --no-daemon
```

生成物位于 `clients/harmony/entry/build/.../*.hap`。

### CI 工作流（`.github/workflows/harmony-build.yml`）

触发条件：`workflow_dispatch`，以及推送到 `feat/multiplatform-rust-core` 且改动 `core/**`、`clients/harmony/**`、`.github/workflows/harmony-build.yml`。`permissions: contents: read`，runner `ubuntu-latest`，超时 120 分钟。

步骤：

1. `actions/checkout@v4`；
2. `actions/setup-node@v4`（Node 24）并运行宿主机纯逻辑测试；
3. `dtolnay/rust-toolchain@stable` 安装 Rust 与 `aarch64-unknown-linux-ohos` target；
4. `cargo test --workspace`；
5. 宿主机 `cargo build --release -p hv-ffi` 并编译运行 `native-tests/hv_ffi_smoke.c`（真实链接 `libhv_core.so`）；
6. 使用第三方 action `isaced/setup-ohos@v1`（`hvigor: true`）安装 DevEco command-line-tools（`hvigorw`/`ohpm`/Node/HarmonyOS SDK API 24）：
   - 该 action 从 GitHub Releases 镜像下载 `commandline-tools-linux-x64-6.1.1.300.zip`：`https://github.com/isaced/setup-ohos/releases/download/v1/commandline-tools-linux-x64-6.1.1.300.zip`；
   - 其内含 hvigor 6.24.4、ohpm 6.1.2.285、Node 18 与 HarmonyOS SDK API 24；不使用华为账号登录；
   - 备选方案为 `openharmony-rs/setup-ohos-sdk@v1`（仅 OpenHarmony native/sysroot）+ 另行获取 DevEco command-line-tools。如果镜像/action 不可用，工作流会明确停在该步骤并保留上面的 URL/action 日志，不会伪造成功；
7. 用 clang wrapper、`--sysroot`、`LIBCLANG_PATH`、`CC/CXX/AR` 与 `BINDGEN_EXTRA_CLANG_ARGS` 配置 Rust OHOS 交叉工具链（`rquickjs-sys` bindgen 需要 libclang）；
8. `cargo build --release -p hv-ffi --target aarch64-unknown-linux-ohos`，校验 `libhv_core.so` 是 `ELF ... shared object, ARM aarch64` 且导出 `hv_api_version`，复制到 `entry/libs/arm64-v8a/`；
9. `ohpm install`；
10. `hvigorw assembleHap --mode module -p module=entry@default -p product=default -p buildMode=release --no-daemon`（空签名配置，输出未签名 HAP）；
11. 校验 HAP：`unzip -t`；包内含 `module.json`/`module.json5`、`resources/rawfile/park_runtime.js`、`resources/rawfile/leehaven.js`、`libs/arm64-v8a/libhvcore_napi.so`、`libs/arm64-v8a/libhv_core.so`，且两份 `.so` 均为 aarch64 ELF 共享库；
12. 复制为 `HolyVideo-HarmonyOS-arm64-unsigned.hap`，用 `actions/upload-artifact@v4` 上传（artifact 名 `HolyVideo-HarmonyOS-arm64-unsigned`，`if-no-files-found: error`）。

工程 `build-profile.json5` 使用 `modelVersion 6.1.1` 与 API 24 SDK 模板，`compatibleSdkVersion` 设为 `5.0.0(12)`，代码只使用 API 12 及之前的公开能力。`entry/src/main/cpp/CMakeLists.txt` 对导入的 `libhv_core.so` 设置 `IMPORTED_NO_SONAME TRUE`，确保 `libhvcore_napi.so` 的 `DT_NEEDED` 是 `libhv_core.so` 而不是构建机绝对路径。

## 无签名 HAP 与侧载/签名

工作流产物 `HolyVideo-HarmonyOS-arm64-unsigned.hap` 是**未签名**包，不能直接安装到普通 HarmonyOS NEXT 设备。侧载/安装前需要自行签名：

- 使用 **DevEco Studio** 打开工程，配置你自己的调试/发布签名（华为账号自动签名或自有 `.p12`/`.cer`/`.p7b` 证书），再用 DevEco 安装或构建已签名 HAP；
- 或在已配置签名材料的机器上通过 hvigor 配置 `signingConfigs` 后重新执行 `hvigorw assembleHap`；
- 不要尝试把未签名 HAP 直接 `hdc install` 到正式设备，系统会拒绝安装。

本仓库不包含签名证书、发布签名、自动更新或 OTA/AppGallery 发布流程。

## N-API 桥接与 FFI / ArkTS 对照

### 原生桥接策略

评估过 ohos-rs，但为了避免 CI 引入额外的代码生成/版本兼容面，采用稳定的 **N-API C++ 封装**：

- `entry/src/main/cpp/napi_init.cpp` 直接 `#include "hv_core.h"` 编译，CMake 链接预编译的 `libhv_core.so`（`arm64-v8a`，由 `aarch64-unknown-linux-ohos` 构建）。
- 所有从 `hv_core` 返回的 `char*` 都立即复制到 `std::string` 后再调用 `hv_string_free`；`NULL` 安全。
- `u64` 句柄（会话、异步任务）以十进制字符串传给 ArkTS，避免 JS `number` 精度问题。
- 同步方法用于初始化/销毁等短调用；`sessionCallAsync` / `sessionInfoAsync` / `taskSubmitAsync` / `taskPollAsync` 使用 N-API `napi_async_work` 在后台线程执行，避免阻塞 ArkUI 主线程。
- ArkTS 侧 `HvCoreClient` 解析统一信封 `{"ok":true,"apiVersion":1,"value":...}` / `{"ok":false,"apiVersion":1,"error":{code,message,status?}}`，映射为 `HvCoreError`，并对 `hv_task_submit` + `hv_task_poll` 进行轮询与协作式取消（`TaskCancellation`）。

| `hv_core` C-ABI / FFI 方法 | N-API 导出（`libhvcore_napi.so`） | ArkTS 入口 |
| --- | --- | --- |
| `hv_api_version` / `hv_version_json` / `hv_last_error` / `hv_string_free` | `apiVersion` / `versionJson` / `lastError`（字符串复制后由原生层释放） | `HvCoreClient.apiVersion/versionJson/versionInfo/lastError` |
| `hv_session_create` / `hv_session_destroy` / `hv_session_info` | `sessionCreate` / `sessionDestroy` / `sessionInfo`、`sessionInfoAsync` | `HvCoreClient.open()` / `close()` / `sessionInfoSync()` / `sessionInfoAsync()` |
| `hv_session_call` | `sessionCall` / `sessionCallAsync` | `HvCoreClient.callValue` / `callEmpty` |
| `hv_task_submit` / `hv_task_poll` / `hv_task_cancel` | `taskSubmit` / `taskPoll` / `taskCancel`、`taskSubmitAsync` / `taskPollAsync` | `HvCoreClient.executeTask`（用于 `x.collect`） |
| `ping` / `version` / `capabilities` | 通过 `sessionCall` | 诊断页/核心测试 |
| `catalog.parse` / `catalog.validate` / `catalog.build_clips` | 通过 `sessionCall` | `CatalogService.parse/validate/buildClips` |
| `storage.*`（设置/目录/片段/收藏/历史/插件源） | 通过 `sessionCall` | `SettingsService`、`CatalogService`、`LibraryService` |
| `secrets.*` | 通过 `sessionCall` | 保留 FFI 封装；App 实际使用 `AssetSecretStore`（Asset Store Kit） |
| `x.parse_user/parse_timeline/parse_tweet/collect` | 通过 `sessionCall` / `taskSubmit` | `XCollectService` |
| `pikpak.parse_share_link/parse_files/parse_detail/parse_share_info/catalog_document/sign_in` | 通过 `sessionCall` | `PikPakService` |
| `telegram.links/auth_phase/catalog_document/tdjson_status` | 通过 `sessionCall` | `TelegramService` |
| `plugin.load/manifest/feed/search/detail/videos/invoke/unload` | 通过 `sessionCall` | `PluginService` |
| `proxy.start/add_route/status/stop` | 通过 `sessionCall` | `ProxyService`、`PlaybackService` |

`core/hv-telegram/src/tdjson.rs` 增加了 HarmonyOS 分支：`telegram.tdjson_status` 在 OHOS 上返回明确的“不允许动态加载未签名 tdjson”说明而不崩溃，与 iOS 行为一致；Linux/Windows/macOS 逻辑不变。

## 功能清单

- **片库/首页**：沙箱 `filesDir/HolyVideo/data/holyvideo.db` 真实 SQLite；目录列表、通过 DocumentViewPicker 导入 JSON（`catalog.parse` 校验、规范 JSON 写盘、`storage.upsert_catalog` / `catalog.build_clips` / `storage.upsert_clips`）；目录详情支持搜索、筛选（全部/可播放/视频/PikPak/Telegram）、分组（不分组/按账号/按类型/按日期）、片段收藏、播放、导出 JSON（DocumentViewPicker）与删除目录；收藏/历史页面。收藏与历史只存本机 SQLite，不回写站点。
- **播放器**：`AVPlayer` + `XComponent(SURFACE)`。远端 `http(s)` 地址先调用 `proxy.start` + `proxy.add_route` 转为 `http://127.0.0.1:<端口>/...` 回环地址播放；带自定义请求头（插件/嗅探的 Referer/Cookie）；支持 0.5×/0.75×/1.0×/1.25×/1.5×/2.0× 倍速、进度拖动、续播（读取历史位置）；播放中每 5 秒及结束时通过 `storage.upsert_history` 写回历史。`holyvideo-pp://`、`holyvideo-tg://` 或缺失直链给出明确提示，不崩溃。
- **X 采集**：粘贴 Cookie 解析（`auth_token=...; ct0=...`、多行键值或 JSON），保存/读取使用 Asset Store Kit；`x.collect` 走 `hv_task_submit`/`hv_task_poll` 异步任务（后台线程 + 定时轮询）并支持取消；支持包含转帖、跳过回复、保留他人来源视频、数量上限；结果摘要/JSON 展示并可导入片库；另封装 `x.parse_user/parse_timeline/parse_tweet`。
- **PikPak**：登录（`pikpak.sign_in`，密码不保存，会话令牌与客户端配置写入 Asset Store）、分享链接解析、解析粘贴的分享信息/文件列表/文件详情 JSON、按文件详情直链或清晰度经本地回环代理播放、用当前解析结果生成目录并导入片库。
- **Telegram**：tdjson 路径设置与状态检测（OHOS 返回明确未加载说明）、完整授权阶段机展示与 `telegram.auth_phase` 查询、`telegram.links` 解析、粘贴频道媒体 JSON 调用 `telegram.catalog_document` 生成目录并导入片库。
- **插件源**：rawfile 内置 `park_runtime.js` 与 `leehaven.js`（原样复制、未改动）；支持加载/卸载 Park 插件，manifest 展示、首页 feed、搜索、详情、章节选择、播放地址提取（含 headers）并经本地回环代理播放。另提供 **ArkWeb 网页辅助/嗅探页**：输入 URL 打开网页，在页面加载后注入脚本包装 `fetch`/`XHR` 并扫描 `video/source/a` 与 `performance resource entries`，轮询收集候选媒体地址；播放时附带页面 Referer 与 ArkWeb Cookie 经代理播放。
- **LeePark 入口**：说明 Flutter 模块独立接入方式，明确未内嵌 Flutter 模块，不修改 `leepark/`。
- **设置**：主题（跟随系统/浅色/深色，保存到 core settings 并更新根背景）、沙箱数据目录/数据库/目录 JSON/日志路径、回环代理状态刷新与停止、诊断信息（core 版本、会话信息、代理状态、目录数、日志末尾）、GPL-3.0-only 关于信息与未签名构建说明。

## 与 Android 版本的差异（如实说明）

Android `app/`（Miuix + Media3/ExoPlayer + WebView + Kotlin 原生库）仍是完整功能基线；本 HarmonyOS 客户端只覆盖 v1 `core` 暴露的能力：

- 不包含 CMS/MacCMS 解析、CENC/DRM 解密、HLS 预取、图片解密、弹幕/评论、画中画、后台音频、下载到相册、应用内更新/OTA；
- Android 的站点插件/浏览嗅探/下载/媒体库集成等平台特有实现没有照搬；本端使用 Park 插件 + ArkWeb 嗅探的简化组合；
- Android 的设置/片库/X/PikPak/Telegram 等页面交互与本端并非逐像素一致，但核心数据契约与 FFI 用法对齐 Windows/iOS 客户端；
- Android 的调试/正式签名、Flutter `leepark/` 模块均不在本端构建内。

## 已知限制（不粉饰）

1. **未在真机/模拟器验证界面**：本机为无图形/无模拟器的 Linux，ArkTS 编译、CMake/N-API 原生库构建与 HAP 打包已用上述命令行工具镜像本地实测通过，但没有实际启动应用或操作页面，也没有验证 AVPlayer 播放、Asset Store、DocumentViewPicker、ArkWeb 嗅探在设备上的运行时行为；这些仍需在真机或 DevEco 模拟器上验证。
2. **PikPak 在线浏览未接入 FFI**：v1 `hv-ffi` 只提供登录、解析与目录文档接口，没有在线分享/文件列表/详情拉取与 CDN 刷新直链接口。当前 PikPak 页是“登录 + 解析粘贴的分享/文件 JSON + 文件详情直链播放 + 生成目录”；目录里的 `holyvideo-pp://` 引用不能直接播放，会提示到 PikPak 页解析直链。
3. **Telegram 依赖 TDLib 且 OHOS 不动态加载未签名 .so**：`telegram.tdjson_status` 在 HarmonyOS 上直接返回明确未加载说明（core 的 OHOS 分支），不会崩溃。v1 core 不含真实 TDLib 会话驱动；Telegram 页只提供状态检测、授权阶段机展示、链接解析、目录 JSON 生成与导入，真实登录/拉流/播放 Telegram 引用需要在宿主工程中静态集成 TDLib 并由平台壳持有 `TdClientSession`。
4. **X 采集依赖线上接口**：`x.collect` 由 core 内置 HTTP 请求访问 X 接口，受网络、限流、账号 Cookie 有效性影响；取消是协作式的（正在进行的 HTTP 请求可能到返回后才结束）；应用不读取浏览器、不绕过 CAPTCHA，也不做外部账号登录/点赞/评论/关注/历史回写。
5. **播放器能力边界**：`AVPlayer` 播放本地回环代理的 http(s) 流或本地 `file://`；不包含 DRM/CENC 解密、HLS 预取/转码、画中画、后台音频、弹幕/评论、下载到相册。HLS/TS 的实际可播性取决于 core 转发与 AVPlayer 支持。`holyvideo-pp://`、`holyvideo-tg://` 与缺失直链只显示说明。应用切后台后系统可能暂停 AVPlayer，本地回环代理路由表随会话释放。
6. **插件宿主限制**：core 只执行 Park 脚本与内嵌 `park_runtime.js`，宿主 HTTP 使用 core 原生 `ureq`，不内置浏览器验证/Cloudflare 过挑战逻辑；旧式 QuickJS 插件未迁移到 v1。ArkWeb 嗅探通过页面加载后注入脚本观察 DOM/fetch/XHR/资源计时，**不能保证**捕获所有流（例如加载前已发出的请求、加密/分片流、Web Worker 内请求），也不会把 WebView 响应/Cookie 回填给插件宿主。按要求需浏览器验证的源可在嗅探页手动打开，但插件 `plugin.load/feed/...` 本身仍走 core HTTP。
7. **LeePark 未集成**：本客户端不包含 Flutter 引擎、OpenHarmony Flutter 适配产物或 `leepark/` 编译结果，只提供独立接入说明页，不修改 `leepark/`。
8. **安全存储**：X Cookie、PikPak 会话/配置通过 Asset Store Kit（`@ohos.security.asset`）保存，由系统托管密钥加密，不写入日志或目录；`secrets.*` FFI 在 core 中仍是进程内内存实现，App 侧不依赖它。收藏与历史只存本机 SQLite，不回写站点。ArkWeb 嗅探播放会把当前页面 Cookie 交给本地回环代理，请只在可信页面使用。
9. **主题**：主题保存到 core settings，并即时更新根页面背景色；卡片/文字仍使用固定浅色对比风格，未实现完整的系统深浅色资源切换。
10. **Local Test 限制**：`entry/src/test/` 已放入 Hypium 用例，但 `hvigorw test`（Local Test）在 Linux runner 上会挂起（OpenHarmony 官方 FAQ：Linux 环境暂不支持单元测试，`isaced/setup-ohos` README 也注明 Local Test 仅 macOS/Windows 可用）。因此 CI 在 Linux 上不执行 `hvigorw test`，而是执行宿主机 Node 纯逻辑测试与 C FFI 冒烟；Hypium 用例可在 macOS/Windows DevEco 或设备模拟器中运行。
11. **未签名与更新**：不包含代码签名、HAP 签名、自动更新/OTA、AppGallery 发布流程；未签名 HAP 需要自行签名后侧载。

## 测试说明

- **宿主机纯逻辑测试**：`tests/node/logic.test.mjs` 直接导入 `entry/src/main/ets/common/HvLogic.ts`，用 Node 24 运行，覆盖 X Cookie 解析、纯 TS SHA-256/目录 ID、目录映射与片段筛选分组、插件结果解析、媒体 URL 嗅探、播放地址解析（含 `holyvideo-pp://`）、Telegram/PikPak 展示工具等。本机与 CI 均执行。
- **宿主机 FFI 冒烟**：`native-tests/hv_ffi_smoke.c` 真实 `#include "hv_core.h"` 并链接宿主 `libhv_core.so`，覆盖版本/错误信封/会话生命周期、目录解析/校验/Clip、存储设置、secrets、回环代理、Park 插件加载/首页/搜索/详情/视频/卸载、异步任务提交轮询、tdjson 状态与 rawfile `leehaven.js` 加载。本机与 CI 均执行。
- **ArkTS Hypium Local Test**：`entry/src/test/LocalUnit.test.ets` 覆盖纯逻辑子集；因 Linux 不支持 hvigor Local Test，未在 CI 执行。安装 `@ohos/hypium 1.0.25` 后可在 DevEco 的 Local Test（macOS/Windows）中运行。
- **HAP 内容校验**：CI 在 `hvigorw assembleHap` 后用 `unzip -t`/`unzip -l` 校验清单、rawfile 与 aarch64 原生库；本机已用同一校验逻辑验证通过。

## 许可证

与仓库根目录 `LICENSE` 一致，采用 **GPL-3.0-only**。`core/` 与 `clients/harmony/` 独立重写；`clients/harmony/entry/src/main/resources/rawfile/park_runtime.js` 与 `leehaven.js` 复制自本仓库现有 `core/hv-plugin/assets/park_runtime.js` 与 `clients/windows/HolyVideo.Windows/Assets/leehaven.js`（原文件未改动，同属 GPL-3.0-only）。未复制 HGhubX、Hentai-Park、FlClash/prism_ui、KernelSU 的源码或图标；应用图标由简单几何图形程序化自绘。
