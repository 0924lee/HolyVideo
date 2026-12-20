//! TDLib tdjson C-ABI 跨端抽象层与 Telegram 媒体模型。
//!
//! 未链接/未安装 TDLib 时也能编译和测试：`TdJsonApi` trait 允许多态注入，
//! 动态加载失败只会返回普通错误，不会 panic 或阻止链接。

mod client;
mod model;
mod tdjson;

pub use client::{
    TdClientSession, TdEvent, TdEventOutcome, TdRequestKind, TelegramConfig, TelegramCredentials,
    TelegramError,
};
pub use model::{
    TelegramAuth, TelegramCatalog, TelegramChatChoice, TelegramExportGuard, TelegramFileSnapshot,
    TelegramFlood, TelegramHistory, TelegramImport, TelegramLinks, TelegramPhase,
    TelegramPlayback, TelegramRead, TelegramRef, TelegramSlot, TelegramTarget, TelegramTime,
    TelegramVideoMessage,
};
pub use tdjson::{DynamicTdJson, TdJsonApi, TdJsonStatus};
