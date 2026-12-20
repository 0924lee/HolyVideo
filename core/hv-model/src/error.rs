use serde::{Deserialize, Serialize};

/// HolyVideo 核心统一错误类型。可序列化为 JSON，供 FFI 和平台壳显示。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, thiserror::Error)]
#[serde(rename_all = "camelCase")]
pub enum AppError {
    #[error("JSON 解析失败：{0}")]
    Json(String),
    #[error("校验失败：{0}")]
    Validation(String),
    #[error("存储错误：{0}")]
    Storage(String),
    #[error("网络错误：{0}")]
    Network(String),
    #[error("未找到：{0}")]
    NotFound(String),
    #[error("需要登录：{0}")]
    LoginRequired(String),
    #[error("登录已失效：{0}")]
    LoginInvalid(String),
    #[error("已限流：{0}")]
    RateLimited(String),
    #[error("已取消")]
    Cancelled,
    #[error("脚本错误：{0}")]
    Script(String),
    #[error("不支持：{0}")]
    Unsupported(String),
    #[error("配置错误：{0}")]
    Config(String),
    #[error("参数无效：{0}")]
    InvalidInput(String),
    #[error("内部错误：{0}")]
    Internal(String),
}

impl AppError {
    /// 稳定的机器可读错误码，用于 FFI 与 UI 分支。
    pub fn code(&self) -> &'static str {
        match self {
            AppError::Json(_) => "JSON",
            AppError::Validation(_) => "VALIDATION",
            AppError::Storage(_) => "STORAGE",
            AppError::Network(_) => "NETWORK",
            AppError::NotFound(_) => "NOT_FOUND",
            AppError::LoginRequired(_) => "LOGIN_REQUIRED",
            AppError::LoginInvalid(_) => "LOGIN_INVALID",
            AppError::RateLimited(_) => "RATE_LIMITED",
            AppError::Cancelled => "CANCELLED",
            AppError::Script(_) => "SCRIPT",
            AppError::Unsupported(_) => "UNSUPPORTED",
            AppError::Config(_) => "CONFIG",
            AppError::InvalidInput(_) => "INVALID_INPUT",
            AppError::Internal(_) => "INTERNAL",
        }
    }

    pub fn message(&self) -> String {
        self.to_string()
    }

    pub fn validation(message: impl Into<String>) -> Self {
        AppError::Validation(message.into())
    }

    pub fn json(message: impl Into<String>) -> Self {
        AppError::Json(message.into())
    }

    pub fn storage(message: impl Into<String>) -> Self {
        AppError::Storage(message.into())
    }

    pub fn invalid_input(message: impl Into<String>) -> Self {
        AppError::InvalidInput(message.into())
    }
}

impl From<serde_json::Error> for AppError {
    fn from(value: serde_json::Error) -> Self {
        AppError::Json(value.to_string())
    }
}

impl From<std::io::Error> for AppError {
    fn from(value: std::io::Error) -> Self {
        AppError::Storage(value.to_string())
    }
}
