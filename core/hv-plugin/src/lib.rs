//! 真实嵌入式 JS 引擎（rquickjs）上的 Park 插件运行时。
//!
//! 加载 HolyVideo 自己的 `park_runtime.js`，在 Rust 侧实现宿主函数
//! `request` / `crypto` / `cookies` / `persist` / `log`（网络通过
//! [`HostHttpClient`] 注入），并提供 `url.resolve` 与 DOM/URL polyfill。
//! 支持首页（feed）、搜索（search）、详情（detail）与播放地址提取（videos）。

mod engine;
mod host;
mod play_info;

pub use engine::{
    parse_video_list, ParkEngine, ParkVideo, PluginError, PARK_POLYFILL_JS, PARK_RUNTIME_JS,
};
pub use host::{
    HostHttpClient, HostHttpError, HostHttpRequest, HostHttpResponse, LogEntry,
};
pub use play_info::{PluginPlayInfo, PluginPlayQuality, PluginPlayResult};
