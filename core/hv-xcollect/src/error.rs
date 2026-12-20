use thiserror::Error;

/// 与 Android `XCollectException` 对齐的异常结构。
#[derive(Debug, Clone, PartialEq, Eq, Error)]
#[error("{message}")]
pub struct XCollectError {
    pub message: String,
    pub invalidates_login: bool,
    pub cancelled: bool,
}

impl XCollectError {
    pub fn new(message: impl Into<String>) -> Self {
        Self {
            message: message.into(),
            invalidates_login: false,
            cancelled: false,
        }
    }

    pub fn login_invalid(message: impl Into<String>) -> Self {
        Self {
            message: message.into(),
            invalidates_login: true,
            cancelled: false,
        }
    }

    pub fn cancelled() -> Self {
        Self {
            message: "已取消。".to_string(),
            invalidates_login: false,
            cancelled: true,
        }
    }
}
