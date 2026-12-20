//! # HolyVideo `hv-ffi` v1 门面
//!
//! 面向三端原生壳（Windows WinUI 3 / C#、iOS SwiftUI / Swift、鸿蒙 ArkUI / ohos-rs）
//! 的统一门面：
//! - 句柄式会话注册表 + 同步 `hv_session_call`；
//! - 异步任务 `hv_task_submit` / `hv_task_poll` / `hv_task_cancel`（真实工作线程）；
//! - 所有请求/响应都是 UTF-8 JSON 字符串，统一带 `apiVersion: 1`；
//! - C-ABI（`extern "C"`）导出，Rust panic 在边界处捕获，避免跨越 FFI；
//! - 调用方用 `hv_string_free` 释放库返回的字符串指针。
//!
//! ## UniFFI 可选路线
//!
//! v1 采用稳定 JSON/C-ABI 契约，因为鸿蒙 ohos-rs 与 WinUI 3 P/Invoke 对 C-ABI 支持最直接，
//! 且零额外构建依赖。后续可在本 crate 之上增加一个薄包装 crate（例如 `hv-ffi-uniffi`），
//! 用 `#[derive(uniffi::Object)]` 暴露同样的 `Session`/`Task` 方法并生成 Swift/Kotlin 绑定；
//! UniFFI 目前对 HarmonyOS 支持有限，因此不把它作为 v1 必需依赖。JSON 信封与 C-ABI
//! 保持向后兼容，平台壳可按需选择直接 P/Invoke 或生成绑定。

pub mod api;
mod ffi;
mod http;
mod plugin_worker;

pub use api::{
    call_session, cancel_task, create_session, destroy_session, poll_task, session_info,
    submit_task, FfiError, Session, API_VERSION, CORE_VERSION,
};
pub use ffi::*;
