use std::collections::HashMap;

use crate::error::XCollectError;

/// 用户填写的 X 登录 cookie。值不会写进目录、日志或错误文本。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct XSession {
    pub auth_token: String,
    pub ct0: String,
}

impl XSession {
    pub fn new(auth_token: impl Into<String>, ct0: impl Into<String>) -> Self {
        Self {
            auth_token: auth_token.into(),
            ct0: ct0.into(),
        }
    }

    pub fn validate(&self) -> Result<(), XCollectError> {
        if self.auth_token.trim().is_empty() || self.ct0.trim().is_empty() {
            return Err(XCollectError::new(
                "需要 auth_token 和 ct0。应用不会读取浏览器。",
            ));
        }
        if self.auth_token.chars().any(header_unsafe) || self.ct0.chars().any(header_unsafe) {
            return Err(XCollectError::new("cookie 里不能包含换行或分号。"));
        }
        Ok(())
    }

    pub fn cookie_header(&self) -> String {
        format!("auth_token={}; ct0={}", self.auth_token, self.ct0)
    }

    pub fn redact(&self, text: &str) -> String {
        let mut cleaned = text.to_string();
        if self.auth_token.chars().count() >= 6 {
            cleaned = cleaned.replace(&self.auth_token, "***");
        }
        if self.ct0.chars().count() >= 6 {
            cleaned = cleaned.replace(&self.ct0, "***");
        }
        cleaned
    }
}

fn header_unsafe(ch: char) -> bool {
    ch == '\n' || ch == '\r' || ch == ';'
}

/// 单次 HTTP 响应（由平台/测试注入的 [`XTransport`] 返回）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct XHttpResult {
    pub code: i32,
    pub body: String,
}

impl XHttpResult {
    pub fn new(code: i32, body: impl Into<String>) -> Self {
        Self {
            code,
            body: body.into(),
        }
    }
}

/// 可注入 HTTP 传输层。平台壳或测试实现它即可替换网络。
pub trait XTransport {
    fn get(
        &self,
        url: &str,
        headers: &HashMap<String, String>,
    ) -> Result<XHttpResult, XCollectError>;
}
