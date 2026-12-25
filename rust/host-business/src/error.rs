use serde::Serialize;

#[derive(Debug, Clone, Copy, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub enum ErrorKind {
    PluginInput,
    CmsNotJson,
    CmsHtml,
    CmsProtocol,
    CmsNoPlayable,
    CmsRejected,
    IllegalArgument,
    XCollect,
    Fallback,
    Native,
}

#[derive(Debug, Clone, Serialize)]
pub struct BizError {
    pub kind: ErrorKind,
    pub message: String,
}

impl BizError {
    pub fn plugin_input(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::PluginInput, message: message.into() }
    }
    pub fn cms_not_json(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::CmsNotJson, message: message.into() }
    }
    pub fn cms_html(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::CmsHtml, message: message.into() }
    }
    pub fn cms_protocol(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::CmsProtocol, message: message.into() }
    }
    pub fn cms_no_playable(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::CmsNoPlayable, message: message.into() }
    }
    pub fn cms_rejected(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::CmsRejected, message: message.into() }
    }
    pub fn illegal_argument(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::IllegalArgument, message: message.into() }
    }
    pub fn x_collect(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::XCollect, message: message.into() }
    }
    pub fn fallback(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::Fallback, message: message.into() }
    }
    pub fn native(message: impl Into<String>) -> Self {
        Self { kind: ErrorKind::Native, message: message.into() }
    }
}

pub type BizResult<T> = Result<T, BizError>;
