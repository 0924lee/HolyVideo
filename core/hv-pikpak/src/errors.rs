use std::sync::OnceLock;

use regex::Regex;
use thiserror::Error;

/// PikPak SDK 错误语义的 Rust 等价物。
#[derive(Debug, Clone, PartialEq, Eq, Error)]
#[error("{message}")]
pub struct PikPakError {
    pub message: String,
    pub code: String,
    pub status: i32,
    pub captcha_required: bool,
    pub refresh_token_invalid: bool,
    pub interactive_login_required: bool,
    pub network: bool,
}

impl PikPakError {
    pub fn new(message: impl Into<String>) -> Self {
        Self {
            message: message.into(),
            code: "ERROR".to_string(),
            status: 0,
            captcha_required: false,
            refresh_token_invalid: false,
            interactive_login_required: false,
            network: false,
        }
    }

    pub fn validation(message: impl Into<String>) -> Self {
        Self {
            code: "CONFIG".to_string(),
            ..Self::new(message)
        }
    }

    pub fn not_found(message: impl Into<String>) -> Self {
        Self {
            code: "NOT_FOUND".to_string(),
            status: 404,
            ..Self::new(message)
        }
    }

    pub fn network(message: impl Into<String>) -> Self {
        Self {
            code: "NETWORK".to_string(),
            network: true,
            ..Self::new(message)
        }
    }

    pub fn captcha(message: impl Into<String>) -> Self {
        Self {
            code: "CAPTCHA".to_string(),
            captcha_required: true,
            ..Self::new(message)
        }
    }

    pub fn with_status(mut self, status: i32) -> Self {
        self.status = status;
        self
    }

    pub fn with_code(mut self, code: impl Into<String>) -> Self {
        self.code = code.into();
        self
    }
}

/// 脱敏工具：任何日志/错误文本不得泄露 token、密码或密钥。
pub struct PikPakSecrets;

impl PikPakSecrets {
    pub fn redact(value: &str) -> String {
        let bearer = bearer_regex();
        let without_bearer = bearer.replace_all(value, "redacted");
        assignment_regex()
            .replace_all(&without_bearer, "${1}${2}redacted")
            .into_owned()
    }

    pub fn looks_secret(text: &str) -> bool {
        let lower = text.to_lowercase();
        lower.contains("access_token")
            || lower.contains("refresh_token")
            || lower.contains("client_secret")
            || lower.contains("password")
    }
}

fn bearer_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)bearer\s+\S+").expect("bearer regex"))
}

fn assignment_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r#"(?i)(access[_-]?token|refresh[_-]?token|client[_-]?secret|captcha[_-]?token|password|api[_-]?hash|auth[_-]?token)("\s*:\s*"|\s*[:=]\s*)([^\s,}"]+)"#,
        )
        .expect("secret assignment regex")
    })
}

/// 对照 Android `PikPakErrors`。
pub struct PikPakErrors;

impl PikPakErrors {
    pub fn user_message(error: &PikPakError) -> String {
        if error.interactive_login_required {
            return "登录已失效，请重新输入密码。".to_string();
        }
        if error.captcha_required {
            return "需要验证后才能继续。请先在 PikPak 里完成验证，再回到这里点登录。这里没有官方登录页。"
                .to_string();
        }
        if error.refresh_token_invalid {
            return "登录已失效，请重新输入密码。".to_string();
        }
        if error.network {
            return "网络没有连上。".to_string();
        }
        let text = error.message.clone();
        if PikPakSecrets::looks_secret(&text) {
            return "没有完成。请重试。".to_string();
        }
        let cleaned: String = PikPakSecrets::redact(&text).chars().take(80).collect();
        if cleaned.trim().is_empty() {
            "没有完成。".to_string()
        } else {
            cleaned
        }
    }

    pub fn scan_detail(error: &PikPakError) -> String {
        let text = PikPakSecrets::redact(&error.message);
        let lower = text.to_lowercase();
        if lower.contains("http")
            || lower.contains("token")
            || lower.contains('@')
            || lower.contains("bearer")
        {
            return "PikPakError".to_string();
        }
        let short: String = text.chars().take(80).collect();
        if short.trim().is_empty() {
            "PikPakError".to_string()
        } else {
            short
        }
    }
}
