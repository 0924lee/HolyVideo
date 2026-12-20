# HolyVideo core（Rust 跨端底座）

四端共享业务逻辑的隔离 Rust Workspace：Windows（WinUI 3）、iOS（SwiftUI）、鸿蒙（ArkUI）使用各自原生 UI，最终通过统一 `hv-ffi` v1 门面接入；Android 现有 Miuix UI 与 Flutter `leepark/` 保持零改动。

详细架构、对照矩阵、平台能力边界与第 2 关接入方式见 [ARCHITECTURE.md](./ARCHITECTURE.md)。

## 许可证

`core/` 与 HolyVideo 仓库保持一致，采用 **GPL-3.0-only**（见仓库根目录 `LICENSE`），并已在 `core/Cargo.toml` 的 `[workspace.package]` 中声明，各 crate 通过 `license.workspace = true` 继承。

## 构建与测试

环境：Rust 1.85+（本机验证 1.100.1）、C 编译器（`rusqlite` bundled SQLite 与 `rquickjs-sys` QuickJS 编译需要）、网络首次拉取 crates.io 依赖。

> Apple 平台说明：`hv-plugin` 为 `rquickjs` 启用了 `bindgen` feature，用于给 `rquickjs-sys` 未预置绑定的 iOS 目标（`aarch64-apple-ios`、`aarch64-apple-ios-sim`）生成绑定；在 macOS 上交叉编译 iOS 需要 Xcode 自带 libclang（可设置 `LIBCLANG_PATH` 指向 `$(xcode-select -p)/Toolchains/XcodeDefault.xctoolchain/usr/lib`）。`hv-telegram` 在 iOS 上不动态加载 tdjson，调用 `telegram.tdjson_status` 会返回明确的未加载说明。

```bash
cd core
cargo check --workspace
cargo test --workspace
```

单独测试某个 crate：

```bash
cargo test -p hv-model
cargo test -p hv-storage
cargo test -p hv-xcollect
cargo test -p hv-pikpak
cargo test -p hv-plugin
cargo test -p hv-proxy
cargo test -p hv-telegram
cargo test -p hv-ffi
```

`hv-ffi` 同时产出 `rlib`/`staticlib`/`cdylib`（`[lib] name = "hv_core"`，因此 Windows 产物为 `hv_core.dll`、Linux 为 `libhv_core.so`）；C 头文件在 `hv-ffi/include/hv_core.h`。

## Crate 列表

| Crate | 说明 |
| --- | --- |
| `hv-model` | 统一领域模型 `Catalog/Post/VideoItem/SourceVariant/FeedClip/Favorite/History/PluginSource`、`AppError`、与 Android 目录 JSON 100% 兼容的解析/序列化/校验/Clip 展开（未知字段 `extra` 保留）。 |
| `hv-storage` | rusqlite（bundled）真实持久化：schema `user_version` 1→10 迁移、目录/视频/收藏/历史/插件源/插件存储/设置 CRUD、三端系统钥匙串抽象 `SecretStore` + `MemorySecretStore`。 |
| `hv-xcollect` | 对照 Android `xcollect/`：UserMedia/UserTweets/TweetResultByRestId 解析、转发/引用/外链处理、`keep_foreign_videos` 开关、安全过滤、Cookie 粘贴、最佳 MP4/时长/封面与目录 JSON/Markdown 导出、可注入 `XTransport`。 |
| `hv-pikpak` | 对照 Android `pikpak/`：分享链接解析、目录/文件详情/分享响应解析、质量档位、目录遍历/分页、`pp1`/`holyvideo-pp://` 引用、登录/刷新/列表/详情/分享 API 封装（可注入 `PikPakHttp`）。 |
| `hv-plugin` | rquickjs 真实嵌入式 JS 引擎：加载 HolyVideo `park_runtime.js`、DOM/URL polyfill、宿主函数（请求/加密/Cookie/持久化/日志），真实执行 `Park` 插件脚本的 feed/search/detail/videos；含旧式 `PluginPlayInfo` 解析。 |
| `hv-proxy` | 仅绑定 `127.0.0.1` 的本地回环流媒体代理：自定义 Referer/Cookie/User-Agent 策略（过滤 x.com/twitter.com）、Range 转发、流式转发。 |
| `hv-telegram` | TDLib `tdjson` C-ABI 动态加载/函数指针 trait（未链接库可编译测试）、请求/响应事件状态机、授权阶段、FloodWait、链接/播放/目录/导出护栏模型。 |
| `hv-ffi` | 统一 v1 门面：句柄式会话、同步/异步（任务）接口、JSON 进出、C-ABI 导出、apiVersion 与错误信封。 |

## FFI v1 快速示例

```c
#include "hv_core.h"

uint32_t version = hv_api_version();               /* == 1 */
uint64_t session = hv_session_create("{}");
char *response = hv_session_call(
    session,
    "catalog.parse",
    "{\"text\":\"{\\\"meta\\\":{\\\"name\\\":\\\"demo\\\"},\\\"posts\\\":[]}\"}"
);
/* response: {"ok":true,"apiVersion":1,"value":{...}} */
hv_string_free(response);
hv_session_destroy(session);
```

常用方法：`ping`、`version`、`capabilities`、`catalog.parse/validate/build_clips`、`storage.*`、`secrets.*`、`x.parse_user/parse_timeline/parse_tweet/collect`、`pikpak.*`、`plugin.load/manifest/invoke/feed/search/detail/videos/unload`、`proxy.start/add_route/status/stop`、`telegram.links/auth_phase/catalog_document/tdjson_status`。

## 测试夹具

- `hv-xcollect/tests/fixtures/*.json` 复制自 HolyVideo `app/src/test/resources/xcollect/`。
- `hv-plugin/tests/fixtures/Leehaven.js` 复制自 HolyVideo `app/src/main/assets/park/sources/Leehaven.js`；`hv-plugin/assets/park_runtime.js` 复制自 `app/src/main/assets/park/runtime/park_runtime.js`。
- 原仓库文件均未改动。
