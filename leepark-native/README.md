# leepark-native

从 Hentai-Park（AGPL-3.0，版本 `0.17.5+96`，commit `25b6ab2`）移植到 HolyVideo LeePark 的 Rust 业务核心与内置资源。

## 内容

- `native/park-ffi`：uniffi 入口（`uniffi.park_ffi`）。导出 `ProgressStore`、`SourceService`、`Request`、`ChapterKey`、错误枚举与全局函数。
- `native/park-domain`：作品/章节/小说/酒馆/过滤规则/设置等纯领域模型与本地化静态表。
- `native/park-runtime`：QuickJS（`rquickjs`）插件运行时、脚本目录与状态；内置脚本通过 `loadBundledPlugins` 写入 `<filesDir>/park/sources/<key>.js` 与 `sources.json`。
- `native/park-net`：HTTP/2 + rustls 传输、Cookie 分区、挑战/确认、WebView 代理接口与直播聊天客户端。
- `native/park-media`：图片（解密/裁剪/缓存池）、视频源/本地代理、下载与 HLS/媒体路由。
- `native/park-storage`：SQLite（`park-storage/src/schema.sql`，`PRAGMA user_version = 10`）、进度账本、订阅、酒馆、游戏下载、本机凭据加密（AES-256-GCM，文件名为 AAD）。
- `assets/`：上游内置站点脚本（102 个 `.js` + `index.json`，含上游独有的 `shuishi`）、`park_runtime.js`、i18n、搜索表、词条翻译与世界书词表。
- `apk-assets/`：APK 额外资源（`park_polyfills.js`、AGPL 许可证文本）。
- `tools/build_android.py`：使用 Android NDK 构建 `libpark_ffi.so` 并运行 `park-bindgen` 生成 Kotlin 绑定。

## 构建

Gradle 任务 `:app:buildLeeParkNative` 会调用：

```
python3 leepark-native/tools/build_android.py <NDK> <app/build/generated/leepark-native> arm64-v8a
```

需要 Rust 工具链（含 `aarch64-linux-android` target）、Android NDK 与 `libclang`（`rquickjs` 的 bindgen 在 Android target 需要，设置 `LIBCLANG_PATH`）。
产物：`jniLibs/arm64-v8a/libpark_ffi.so` 与 `kotlin/uniffi/park_ffi/park_ffi.kt`，已被 `app/build.gradle.kts` 加入 sourceSets。

`park_polyfills.js` 由上游 `clients/web/scripts/build-polyfills.mjs` 的相同逻辑打包
（`core-js-pure` URL/URLSearchParams + `linkedom/worker` DOMParser，经 esbuild 打成 IIFE）。

## 未移植

- `native/park-daemon`（桌面 sidecar HTTP 服务）与 `clients/linux`（桌面客户端）：不影响 Android / `:leepark`。
- 上游 Android Kotlin/Compose 界面文件未复制；原生界面在本仓库 `app/src/main/java/com/holyvideo/app/leepark/` 独立实现。

## 许可证

本目录中的 Rust 核心、脚本与资源来自 AGPL-3.0 的 Hentai-Park，版权归上游作者所有。
保留 `LICENSE`（AGPL-3.0）；`NOTICE.md` 说明移植来源与组合许可证影响。
