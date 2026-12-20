use std::collections::HashMap;

use serde_json::{json, Value};
use thiserror::Error;

use crate::model::{TelegramAuth, TelegramFlood, TelegramPhase};
use crate::tdjson::TdJsonApi;

#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum TelegramError {
    #[error("{0}")]
    Runtime(String),
    #[error("TDLib 错误 {code}：{message}")]
    Tdlib { code: i32, message: String },
    #[error("{0}")]
    Phase(String),
    #[error("Telegram 响应解析失败：{0}")]
    Parse(String),
    #[error("Telegram 请求超时：{0}")]
    Timeout(String),
    #[error("Telegram 需要等待 {seconds} 秒：{message}")]
    Flood { seconds: i32, message: String },
}

impl TelegramError {
    pub fn runtime(message: impl Into<String>) -> Self {
        TelegramError::Runtime(message.into())
    }

    pub fn phase(message: impl Into<String>) -> Self {
        TelegramError::Phase(message.into())
    }
}

impl From<TelegramError> for hv_model::AppError {
    fn from(value: TelegramError) -> Self {
        match value {
            TelegramError::Tdlib { code, message } => {
                if code == 401 || message.to_uppercase().contains("AUTHORIZATION") {
                    hv_model::AppError::LoginRequired(message)
                } else if code == 420 || code == 429 {
                    hv_model::AppError::RateLimited(message)
                } else {
                    hv_model::AppError::Network(format!("TDLib 错误 {}：{}", code, message))
                }
            }
            TelegramError::Runtime(message) | TelegramError::Parse(message) => {
                if message.contains("api_id") || message.contains("api_hash") {
                    hv_model::AppError::Config(message)
                } else {
                    hv_model::AppError::Unsupported(message)
                }
            }
            TelegramError::Phase(message) => hv_model::AppError::InvalidInput(message),
            TelegramError::Timeout(message) => hv_model::AppError::Network(message),
            TelegramError::Flood { seconds, message } => {
                hv_model::AppError::RateLimited(format!("等待 {} 秒：{}", seconds, message))
            }
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TelegramCredentials {
    pub api_id: i32,
    pub api_hash: String,
}

impl TelegramCredentials {
    pub fn validate(&self) -> Result<(), TelegramError> {
        if self.api_id <= 0 || self.api_hash.trim().is_empty() {
            return Err(TelegramError::runtime("api_id 和 api_hash 都要填。"));
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TelegramConfig {
    pub api_id: i32,
    pub api_hash: String,
    pub database_directory: String,
    pub files_directory: String,
    pub system_language_code: String,
    pub device_model: String,
    pub system_version: String,
    pub application_version: String,
    pub use_message_database: bool,
    pub use_secret_chats: bool,
    pub enable_storage_optimizer: bool,
    pub ignore_file_names: bool,
}

impl TelegramConfig {
    pub fn new(api_id: i32, api_hash: impl Into<String>, database_directory: impl Into<String>, files_directory: impl Into<String>) -> Self {
        Self {
            api_id,
            api_hash: api_hash.into(),
            database_directory: database_directory.into(),
            files_directory: files_directory.into(),
            system_language_code: "zh-hans".to_string(),
            device_model: "HolyVideo".to_string(),
            system_version: "Android".to_string(),
            application_version: "1.0".to_string(),
            use_message_database: true,
            use_secret_chats: false,
            enable_storage_optimizer: true,
            ignore_file_names: false,
        }
    }

    pub fn credentials(&self) -> TelegramCredentials {
        TelegramCredentials {
            api_id: self.api_id,
            api_hash: self.api_hash.clone(),
        }
    }

    pub fn tdlib_parameters(&self, extra: &str) -> Value {
        json!({
            "@type": "setTdlibParameters",
            "@extra": extra,
            "database_directory": self.database_directory,
            "files_directory": self.files_directory,
            "use_file_database": true,
            "use_chat_info_database": true,
            "use_message_database": self.use_message_database,
            "use_secret_chats": self.use_secret_chats,
            "api_id": self.api_id,
            "api_hash": self.api_hash,
            "system_language_code": self.system_language_code,
            "device_model": self.device_model,
            "system_version": self.system_version,
            "application_version": self.application_version,
            "enable_storage_optimizer": self.enable_storage_optimizer,
            "ignore_file_names": self.ignore_file_names,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum TdRequestKind {
    GetAuthorizationState,
    SetTdlibParameters,
    SetPhoneNumber(String),
    CheckCode(String),
    ResendCode,
    SetEmailAddress(String),
    CheckEmailCode(String),
    CheckPassword(String),
    RequestPasswordRecovery,
    CheckPasswordRecoveryCode(String),
    GetMe,
    LogOut,
    GetChatHistory {
        chat_id: i64,
        from_message_id: i64,
        limit: i32,
    },
    OpenChat(i64),
}

impl TdRequestKind {
    pub fn request_type(&self) -> &'static str {
        match self {
            TdRequestKind::GetAuthorizationState => "getAuthorizationState",
            TdRequestKind::SetTdlibParameters => "setTdlibParameters",
            TdRequestKind::SetPhoneNumber(_) => "setAuthenticationPhoneNumber",
            TdRequestKind::CheckCode(_) => "checkAuthenticationCode",
            TdRequestKind::ResendCode => "resendAuthenticationCode",
            TdRequestKind::SetEmailAddress(_) => "setAuthenticationEmailAddress",
            TdRequestKind::CheckEmailCode(_) => "checkAuthenticationEmailCode",
            TdRequestKind::CheckPassword(_) => "checkAuthenticationPassword",
            TdRequestKind::RequestPasswordRecovery => "requestAuthenticationPasswordRecovery",
            TdRequestKind::CheckPasswordRecoveryCode(_) => "checkAuthenticationPasswordRecoveryCode",
            TdRequestKind::GetMe => "getMe",
            TdRequestKind::LogOut => "logOut",
            TdRequestKind::GetChatHistory { .. } => "getChatHistory",
            TdRequestKind::OpenChat(_) => "openChat",
        }
    }

    pub fn to_value(&self, config: &TelegramConfig, extra: &str) -> Value {
        match self {
            TdRequestKind::GetAuthorizationState => json!({
                "@type": "getAuthorizationState",
                "@extra": extra,
            }),
            TdRequestKind::SetTdlibParameters => config.tdlib_parameters(extra),
            TdRequestKind::SetPhoneNumber(phone) => json!({
                "@type": "setAuthenticationPhoneNumber",
                "@extra": extra,
                "phone_number": phone,
                "settings": {
                    "@type": "phoneNumberAuthenticationSettings",
                    "allow_flash_call": false,
                    "allow_missed_call": false,
                    "is_current_phone_number": false,
                    "has_unknown_phone_number": false,
                    "allow_sms_retriever_api": false,
                }
            }),
            TdRequestKind::CheckCode(code) => json!({
                "@type": "checkAuthenticationCode",
                "@extra": extra,
                "code": code,
            }),
            TdRequestKind::ResendCode => json!({
                "@type": "resendAuthenticationCode",
                "@extra": extra,
            }),
            TdRequestKind::SetEmailAddress(email) => json!({
                "@type": "setAuthenticationEmailAddress",
                "@extra": extra,
                "email_address": email,
            }),
            TdRequestKind::CheckEmailCode(code) => json!({
                "@type": "checkAuthenticationEmailCode",
                "@extra": extra,
                "code": {
                    "@type": "emailAddressAuthenticationCode",
                    "code": code,
                }
            }),
            TdRequestKind::CheckPassword(password) => json!({
                "@type": "checkAuthenticationPassword",
                "@extra": extra,
                "password": password,
            }),
            TdRequestKind::RequestPasswordRecovery => json!({
                "@type": "requestAuthenticationPasswordRecovery",
                "@extra": extra,
            }),
            TdRequestKind::CheckPasswordRecoveryCode(code) => json!({
                "@type": "checkAuthenticationPasswordRecoveryCode",
                "@extra": extra,
                "recovery_code": code,
            }),
            TdRequestKind::GetMe => json!({
                "@type": "getMe",
                "@extra": extra,
            }),
            TdRequestKind::LogOut => json!({
                "@type": "logOut",
                "@extra": extra,
            }),
            TdRequestKind::GetChatHistory {
                chat_id,
                from_message_id,
                limit,
            } => json!({
                "@type": "getChatHistory",
                "@extra": extra,
                "chat_id": chat_id,
                "from_message_id": from_message_id,
                "offset": 0,
                "limit": limit,
                "only_local": false,
            }),
            TdRequestKind::OpenChat(chat_id) => json!({
                "@type": "openChat",
                "@extra": extra,
                "chat_id": chat_id,
            }),
        }
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct TdCompletion {
    pub extra: String,
    pub kind: TdRequestKind,
    pub result: Result<Value, TelegramError>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct TdEventOutcome {
    pub event: TdEvent,
    pub completed: Option<TdCompletion>,
}

#[derive(Debug, Clone, PartialEq)]
pub enum TdEvent {
    AuthorizationState {
        state_name: String,
        phase: Option<TelegramPhase>,
    },
    Ok {
        extra: Option<String>,
    },
    Error {
        extra: Option<String>,
        code: i32,
        message: String,
        flood_wait: Option<i32>,
    },
    ConnectionState {
        state: String,
    },
    Update {
        kind: String,
        raw: Value,
    },
    Other {
        raw: Value,
    },
}

/// 解析 TDLib 返回的一行 JSON 事件。
pub fn parse_td_event(text: &str) -> Result<TdEvent, TelegramError> {
    let value: Value = serde_json::from_str(text)
        .map_err(|error| TelegramError::Parse(error.to_string()))?;
    let kind = value
        .get("@type")
        .and_then(Value::as_str)
        .unwrap_or("")
        .to_string();
    let extra = value
        .get("@extra")
        .and_then(Value::as_str)
        .filter(|extra| !extra.is_empty())
        .map(str::to_string);
    match kind.as_str() {
        "updateAuthorizationState" => {
            let state_name = value
                .get("authorization_state")
                .and_then(|state| state.get("@type"))
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_string();
            let phase = TelegramAuth::phase(&state_name);
            Ok(TdEvent::AuthorizationState {
                state_name,
                phase,
            })
        }
        "ok" => Ok(TdEvent::Ok { extra }),
        "error" => {
            let code = value
                .get("code")
                .and_then(Value::as_i64)
                .unwrap_or(0) as i32;
            let message = value
                .get("message")
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_string();
            let flood_wait = TelegramFlood::seconds(code, &message);
            Ok(TdEvent::Error {
                extra,
                code,
                message,
                flood_wait,
            })
        }
        "updateConnectionState" => {
            let state = value
                .get("state")
                .and_then(|state| state.get("@type"))
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_string();
            Ok(TdEvent::ConnectionState { state })
        }
        _ if kind.starts_with("update") => Ok(TdEvent::Update { kind, raw: value }),
        _ => Ok(TdEvent::Other { raw: value }),
    }
}

/// 基于注入的 [`TdJsonApi`] 的请求/响应事件状态机。
pub struct TdClientSession {
    api: Box<dyn TdJsonApi>,
    client_id: i32,
    config: TelegramConfig,
    phase: TelegramPhase,
    ready: bool,
    pending: HashMap<String, TdRequestKind>,
    next_extra: u64,
    last_error: Option<TelegramError>,
}

impl TdClientSession {
    pub fn new(api: Box<dyn TdJsonApi>, config: TelegramConfig) -> Result<Self, TelegramError> {
        config.credentials().validate()?;
        let client_id = api.create_client_id()?;
        Ok(Self {
            api,
            client_id,
            config,
            phase: TelegramPhase::Connecting,
            ready: false,
            pending: HashMap::new(),
            next_extra: 0,
            last_error: None,
        })
    }

    pub fn client_id(&self) -> i32 {
        self.client_id
    }

    pub fn config(&self) -> &TelegramConfig {
        &self.config
    }

    pub fn phase(&self) -> TelegramPhase {
        self.phase
    }

    pub fn is_ready(&self) -> bool {
        self.ready
    }

    pub fn last_error(&self) -> Option<&TelegramError> {
        self.last_error.as_ref()
    }

    pub fn pending_count(&self) -> usize {
        self.pending.len()
    }

    pub fn start(&mut self) -> Result<String, TelegramError> {
        self.request(TdRequestKind::GetAuthorizationState)
    }

    pub fn request(&mut self, kind: TdRequestKind) -> Result<String, TelegramError> {
        self.next_extra += 1;
        let extra = format!("hv{}", self.next_extra);
        let value = kind.to_value(&self.config, &extra);
        self.api.send(self.client_id, &value.to_string())?;
        self.pending.insert(extra.clone(), kind);
        Ok(extra)
    }

    pub fn pump_once(
        &mut self,
        timeout_seconds: f64,
    ) -> Result<Option<TdEventOutcome>, TelegramError> {
        let Some(text) = self.api.receive(timeout_seconds)? else {
            return Ok(None);
        };
        let event = parse_td_event(&text)?;
        let mut completed = None;
        match &event {
            TdEvent::AuthorizationState { state_name, phase } => {
                if let Some(phase) = phase {
                    self.phase = *phase;
                }
                match state_name.as_str() {
                    "authorizationStateWaitTdlibParameters" => {
                        let _ = self.request(TdRequestKind::SetTdlibParameters)?;
                    }
                    "authorizationStateReady" => {
                        self.ready = true;
                    }
                    "authorizationStateLoggingOut"
                    | "authorizationStateClosing"
                    | "authorizationStateClosed" => {
                        self.ready = false;
                    }
                    _ => {}
                }
            }
            TdEvent::Ok { extra } => {
                if let Some(extra) = extra {
                    if let Some(kind) = self.pending.remove(extra) {
                        completed = Some(TdCompletion {
                            extra: extra.clone(),
                            kind,
                            result: Ok(Value::Null),
                        });
                    }
                }
            }
            TdEvent::Error {
                extra,
                code,
                message,
                ..
            } => {
                let error = if *code == 420 || *code == 429 {
                    TelegramError::Tdlib {
                        code: *code,
                        message: message.clone(),
                    }
                } else {
                    TelegramError::Tdlib {
                        code: *code,
                        message: message.clone(),
                    }
                };
                self.last_error = Some(error.clone());
                if let Some(extra) = extra {
                    if let Some(kind) = self.pending.remove(extra) {
                        completed = Some(TdCompletion {
                            extra: extra.clone(),
                            kind,
                            result: Err(error),
                        });
                    }
                }
            }
            _ => {}
        }
        Ok(Some(TdEventOutcome { event, completed }))
    }

    fn require_phase(
        &mut self,
        allowed: &[TelegramPhase],
        kind: TdRequestKind,
    ) -> Result<String, TelegramError> {
        if !allowed.contains(&self.phase) {
            return Err(TelegramError::phase("当前登录阶段不能执行这个操作。"));
        }
        self.request(kind)
    }

    pub fn submit_phone(&mut self, phone: &str) -> Result<String, TelegramError> {
        let text = phone.trim();
        if text.is_empty() {
            return Err(TelegramError::phase("这里还空着。"));
        }
        self.require_phase(
            &[TelegramPhase::NeedPhone],
            TdRequestKind::SetPhoneNumber(text.to_string()),
        )
    }

    pub fn submit_code(&mut self, code: &str) -> Result<String, TelegramError> {
        self.require_phase(
            &[TelegramPhase::NeedCode],
            TdRequestKind::CheckCode(code.trim().to_string()),
        )
    }

    pub fn resend_code(&mut self) -> Result<String, TelegramError> {
        self.require_phase(
            &[TelegramPhase::NeedCode, TelegramPhase::NeedEmailCode],
            TdRequestKind::ResendCode,
        )
    }

    pub fn submit_email(&mut self, email: &str) -> Result<String, TelegramError> {
        self.require_phase(
            &[TelegramPhase::NeedEmail],
            TdRequestKind::SetEmailAddress(email.trim().to_string()),
        )
    }

    pub fn submit_email_code(&mut self, code: &str) -> Result<String, TelegramError> {
        self.require_phase(
            &[TelegramPhase::NeedEmailCode],
            TdRequestKind::CheckEmailCode(code.trim().to_string()),
        )
    }

    pub fn submit_password(&mut self, password: &str) -> Result<String, TelegramError> {
        self.require_phase(
            &[TelegramPhase::NeedPassword],
            TdRequestKind::CheckPassword(password.to_string()),
        )
    }

    pub fn request_password_recovery(&mut self) -> Result<String, TelegramError> {
        self.require_phase(
            &[TelegramPhase::NeedPassword],
            TdRequestKind::RequestPasswordRecovery,
        )
    }

    pub fn submit_password_recovery_code(&mut self, code: &str) -> Result<String, TelegramError> {
        self.require_phase(
            &[TelegramPhase::NeedPassword],
            TdRequestKind::CheckPasswordRecoveryCode(code.trim().to_string()),
        )
    }

    pub fn get_me(&mut self) -> Result<String, TelegramError> {
        self.request(TdRequestKind::GetMe)
    }

    pub fn log_out(&mut self) -> Result<String, TelegramError> {
        self.request(TdRequestKind::LogOut)
    }

    pub fn open_chat(&mut self, chat_id: i64) -> Result<String, TelegramError> {
        self.request(TdRequestKind::OpenChat(chat_id))
    }

    pub fn get_chat_history(
        &mut self,
        chat_id: i64,
        from_message_id: i64,
        limit: i32,
    ) -> Result<String, TelegramError> {
        if limit <= 0 || limit > 100 {
            return Err(TelegramError::phase("分页大小无效。"));
        }
        self.request(TdRequestKind::GetChatHistory {
            chat_id,
            from_message_id,
            limit,
        })
    }
}
