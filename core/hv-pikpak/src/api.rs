use std::collections::BTreeMap;
use std::sync::Mutex;

use percent_encoding::{utf8_percent_encode, AsciiSet, NON_ALPHANUMERIC};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use url::Url;

use crate::catalog::{PikPakNode, PikPakVariantDraft};
use crate::errors::{PikPakError, PikPakSecrets};

const SEGMENT_SET: &AsciiSet = &NON_ALPHANUMERIC
    .remove(b'-')
    .remove(b'_')
    .remove(b'.')
    .remove(b'~');

/// 可注入的 HTTP 传输层；平台壳可使用系统网络栈。
pub trait PikPakHttp {
    fn send(&self, request: &PikPakHttpRequest) -> Result<PikPakHttpResponse, PikPakError>;
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PikPakHttpRequest {
    pub method: String,
    pub url: String,
    pub headers: BTreeMap<String, String>,
    pub body: Option<Vec<u8>>,
}

impl PikPakHttpRequest {
    pub fn get(url: impl Into<String>, headers: BTreeMap<String, String>) -> Self {
        Self {
            method: "GET".to_string(),
            url: url.into(),
            headers,
            body: None,
        }
    }

    pub fn post_json(url: impl Into<String>, headers: BTreeMap<String, String>, body: &Value) -> Self {
        Self {
            method: "POST".to_string(),
            url: url.into(),
            headers,
            body: Some(body.to_string().into_bytes()),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakHttpResponse {
    pub status: i32,
    pub url: String,
    pub headers: BTreeMap<String, String>,
    pub body: Vec<u8>,
}

impl PikPakHttpResponse {
    pub fn json(status: i32, url: impl Into<String>, body: Value) -> Self {
        Self {
            status,
            url: url.into(),
            headers: BTreeMap::new(),
            body: body.to_string().into_bytes(),
        }
    }

    pub fn body_text(&self) -> String {
        String::from_utf8_lossy(&self.body).into_owned()
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PikPakConfig {
    pub user_base: String,
    pub drive_base: String,
    pub client_id: String,
    pub client_secret: String,
    pub device_id: String,
}

impl PikPakConfig {
    pub const DEFAULT_USER_BASE: &'static str = "https://user.mypikpak.com";
    pub const DEFAULT_DRIVE_BASE: &'static str = "https://api-drive.mypikpak.com";

    pub fn new(
        client_id: impl Into<String>,
        client_secret: impl Into<String>,
        device_id: impl Into<String>,
    ) -> Self {
        Self {
            user_base: Self::DEFAULT_USER_BASE.to_string(),
            drive_base: Self::DEFAULT_DRIVE_BASE.to_string(),
            client_id: client_id.into(),
            client_secret: client_secret.into(),
            device_id: device_id.into(),
        }
    }

    pub fn with_bases(mut self, user_base: impl Into<String>, drive_base: impl Into<String>) -> Self {
        self.user_base = user_base.into();
        self.drive_base = drive_base.into();
        self
    }
}

/// 登录会话（可序列化到系统安全存储）。不包含密码。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PikPakSession {
    #[serde(default, alias = "access_token")]
    pub access_token: String,
    #[serde(default, alias = "refresh_token")]
    pub refresh_token: String,
    #[serde(default)]
    pub sub: String,
    #[serde(default, alias = "expires_at")]
    pub expires_at_millis: i64,
    #[serde(default, alias = "profile_id")]
    pub profile_id: String,
    #[serde(default, alias = "device_id")]
    pub device_id: String,
    #[serde(default)]
    pub scope: String,
}

impl PikPakSession {
    pub fn is_expired(&self, now_millis: i64) -> bool {
        self.expires_at_millis > 0 && now_millis >= self.expires_at_millis
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakFileList {
    pub files: Vec<PikPakNode>,
    pub next_page_token: String,
    pub sync_time: String,
    pub version: String,
    pub version_outdated: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakVideoInfo {
    pub width: i32,
    pub height: i32,
    pub duration: i64,
    pub bit_rate: i64,
    pub frame_rate: i32,
    pub video_codec: String,
    pub audio_codec: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakDownloadLink {
    pub url: String,
    pub token: String,
    pub expire: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakMediaDetail {
    pub media_id: String,
    pub media_name: String,
    pub resolution_name: String,
    pub is_origin: bool,
    pub is_default: bool,
    pub video: Option<PikPakVideoInfo>,
    pub link: Option<PikPakDownloadLink>,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakFileDetail {
    pub node: PikPakNode,
    pub web_content_link: String,
    pub links: BTreeMap<String, PikPakDownloadLink>,
    pub medias: Vec<PikPakMediaDetail>,
}

impl PikPakFileDetail {
    pub fn download_url(&self) -> Option<String> {
        if !self.web_content_link.is_empty() {
            return Some(self.web_content_link.clone());
        }
        for key in [
            "application/octet-stream",
            "application/octet-stream; charset=utf-8",
            "origin",
            "download",
        ] {
            if let Some(link) = self.links.get(key) {
                if !link.url.is_empty() {
                    return Some(link.url.clone());
                }
            }
        }
        self.links
            .values()
            .find(|link| !link.url.is_empty())
            .map(|link| link.url.clone())
    }

    pub fn media_url(&self, media_id: &str) -> Option<String> {
        self.medias
            .iter()
            .find(|media| media.media_id == media_id)
            .and_then(|media| media.link.as_ref())
            .map(|link| link.url.clone())
            .filter(|url| !url.is_empty())
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakShareInfo {
    pub share_status: String,
    pub share_status_text: String,
    pub pass_code_token: String,
    pub title: String,
    pub file_num: String,
    pub expiration_at: String,
    pub owner_id: String,
    pub files: Vec<PikPakNode>,
    pub next_page_token: String,
    pub forbid_follow: bool,
}

/// API 客户端。所有请求都通过注入的 [`PikPakHttp`]。
pub struct PikPakClient {
    http: Box<dyn PikPakHttp>,
    config: PikPakConfig,
    session: Mutex<Option<PikPakSession>>,
    now_millis: Box<dyn Fn() -> i64>,
}

impl PikPakClient {
    pub fn new(http: Box<dyn PikPakHttp>, config: PikPakConfig) -> Self {
        Self {
            http,
            config,
            session: Mutex::new(None),
            now_millis: Box::new(default_now_millis),
        }
    }

    pub fn with_clock(
        http: Box<dyn PikPakHttp>,
        config: PikPakConfig,
        now_millis: impl Fn() -> i64 + 'static,
    ) -> Self {
        Self {
            http,
            config,
            session: Mutex::new(None),
            now_millis: Box::new(now_millis),
        }
    }

    pub fn config(&self) -> &PikPakConfig {
        &self.config
    }

    pub fn set_session(&self, session: Option<PikPakSession>) {
        if let Ok(mut guard) = self.session.lock() {
            *guard = session;
        }
    }

    pub fn session(&self) -> Option<PikPakSession> {
        self.session.lock().ok().and_then(|guard| guard.clone())
    }

    fn base_headers(&self) -> BTreeMap<String, String> {
        let mut headers = BTreeMap::new();
        headers.insert("Accept".to_string(), "application/json".to_string());
        headers.insert("Content-Type".to_string(), "application/json".to_string());
        headers.insert(
            "User-Agent".to_string(),
            "HolyVideo-Core/0.1 (PikPak)".to_string(),
        );
        if !self.config.client_id.is_empty() {
            headers.insert("X-Client-ID".to_string(), self.config.client_id.clone());
        }
        if !self.config.device_id.is_empty() {
            headers.insert("X-Device-Id".to_string(), self.config.device_id.clone());
        }
        headers
    }

    fn endpoint(&self, base: &str, path: &str, query: &[(&str, String)]) -> String {
        let raw = format!("{}{}", base.trim_end_matches('/'), path);
        if query.is_empty() {
            return raw;
        }
        let Ok(mut url) = Url::parse(&raw) else {
            return raw;
        };
        {
            let mut pairs = url.query_pairs_mut();
            for (key, value) in query {
                if !value.is_empty() {
                    pairs.append_pair(key, value);
                }
            }
        }
        url.to_string()
    }

    fn post_auth(&self, path: &str, body: &Value) -> Result<Value, PikPakError> {
        let url = self.endpoint(&self.config.user_base, path, &[]);
        let request = PikPakHttpRequest::post_json(url, self.base_headers(), body);
        let response = self
            .http
            .send(&request)
            .map_err(|error| error)?;
        self.decode_json(&response)
    }

    fn decode_json(&self, response: &PikPakHttpResponse) -> Result<Value, PikPakError> {
        let text = response.body_text();
        if !(200..300).contains(&response.status) {
            return Err(error_from_response(response.status, &text));
        }
        if text.trim().is_empty() {
            return Ok(Value::Null);
        }
        serde_json::from_str(&text).map_err(|_| {
            PikPakError::new(format!("PikPak 返回的内容无法解析（HTTP {}）。", response.status))
                .with_status(response.status)
                .with_code("PARSE")
        })
    }

    /// 账号密码登录，对应 `/v1/auth/signin`。需要验证码时把 captcha_token 一并传入。
    pub fn sign_in(
        &self,
        username: &str,
        password: &str,
        captcha_token: Option<&str>,
    ) -> Result<PikPakSession, PikPakError> {
        if username.trim().is_empty() || password.is_empty() {
            return Err(PikPakError::validation("账号和密码都要填。"));
        }
        if self.config.client_id.is_empty() {
            return Err(PikPakError::validation("缺少 PikPak 客户端配置。"));
        }
        let mut body = json!({
            "client_id": self.config.client_id,
            "client_secret": self.config.client_secret,
            "grant_type": "password",
            "username": username.trim(),
            "password": password,
        });
        if let Some(token) = captcha_token.filter(|token| !token.trim().is_empty()) {
            body.as_object_mut()
                .expect("object")
                .insert("captcha_token".to_string(), json!(token.trim()));
        }
        let value = self.post_auth("/v1/auth/signin", &body)?;
        let access_token = value_str(&value, &["access_token", "accessToken"]);
        if access_token.is_empty() {
            return Err(PikPakError::new("登录响应缺少 access_token。").with_code("PARSE"));
        }
        let refresh_token = value_str(&value, &["refresh_token", "refreshToken"]);
        let sub = value_str(&value, &["sub"]);
        let expires_in = value_i64(&value, &["expires_in", "expiresIn"]).unwrap_or(0);
        let now = (self.now_millis)();
        let session = PikPakSession {
            access_token,
            refresh_token,
            sub,
            expires_at_millis: if expires_in > 0 {
                now + expires_in * 1000
            } else {
                0
            },
            profile_id: self.config.client_id.clone(),
            device_id: self.config.device_id.clone(),
            scope: value_str(&value, &["scope"]),
        };
        self.set_session(Some(session.clone()));
        Ok(session)
    }

    /// 用 refresh_token 刷新登录态。
    pub fn refresh(&self) -> Result<PikPakSession, PikPakError> {
        let current = self
            .session()
            .ok_or_else(|| PikPakError::validation("请先登录网盘。"))?;
        if current.refresh_token.is_empty() {
            let mut error = PikPakError::new("登录已失效，请重新输入密码。");
            error.refresh_token_invalid = true;
            error.interactive_login_required = true;
            return Err(error);
        }
        let body = json!({
            "client_id": self.config.client_id,
            "client_secret": self.config.client_secret,
            "grant_type": "refresh_token",
            "refresh_token": current.refresh_token,
        });
        let value = self.post_auth("/v1/auth/token", &body).map_err(|mut error| {
            if error.status == 401 || error.status == 400 {
                error.refresh_token_invalid = true;
                error.interactive_login_required = true;
            }
            error
        })?;
        let access_token = value_str(&value, &["access_token", "accessToken"]);
        if access_token.is_empty() {
            return Err(PikPakError::new("刷新响应缺少 access_token。").with_code("PARSE"));
        }
        let refresh_token = {
            let next = value_str(&value, &["refresh_token", "refreshToken"]);
            if next.is_empty() {
                current.refresh_token.clone()
            } else {
                next
            }
        };
        let sub = {
            let next = value_str(&value, &["sub"]);
            if next.is_empty() {
                current.sub.clone()
            } else {
                next
            }
        };
        let expires_in = value_i64(&value, &["expires_in", "expiresIn"]).unwrap_or(0);
        let session = PikPakSession {
            access_token,
            refresh_token,
            sub,
            expires_at_millis: if expires_in > 0 {
                (self.now_millis)() + expires_in * 1000
            } else {
                0
            },
            profile_id: current.profile_id,
            device_id: current.device_id,
            scope: {
                let next = value_str(&value, &["scope"]);
                if next.is_empty() {
                    current.scope
                } else {
                    next
                }
            },
        };
        self.set_session(Some(session.clone()));
        Ok(session)
    }

    fn authenticated_json(
        &self,
        method: &str,
        base: &str,
        path: &str,
        query: &[(&str, String)],
        body: Option<&Value>,
    ) -> Result<Value, PikPakError> {
        let mut session = self
            .session()
            .ok_or_else(|| PikPakError::validation("请先登录网盘。"))?;
        for attempt in 0..2 {
            let mut headers = self.base_headers();
            headers.insert(
                "Authorization".to_string(),
                format!("Bearer {}", session.access_token),
            );
            let url = self.endpoint(base, path, query);
            let request = if let Some(body) = body {
                PikPakHttpRequest {
                    method: method.to_string(),
                    url,
                    headers,
                    body: Some(body.to_string().into_bytes()),
                }
            } else {
                PikPakHttpRequest {
                    method: method.to_string(),
                    url,
                    headers,
                    body: None,
                }
            };
            let response = self.http.send(&request)?;
            if response.status == 401 && attempt == 0 && !session.refresh_token.is_empty() {
                session = self.refresh()?;
                continue;
            }
            if response.status == 401 {
                let mut error = error_from_response(401, &response.body_text());
                error.refresh_token_invalid = true;
                error.interactive_login_required = true;
                return Err(error);
            }
            return self.decode_json(&response);
        }
        Err(PikPakError::validation("请求重试次数超过上限。"))
    }

    fn optional_auth_json(
        &self,
        base: &str,
        path: &str,
        query: &[(&str, String)],
    ) -> Result<Value, PikPakError> {
        if self.session().is_some() {
            return self.authenticated_json("GET", base, path, query, None);
        }
        let mut headers = self.base_headers();
        headers.insert("Authorization".to_string(), String::new());
        let url = self.endpoint(base, path, query);
        let response = self
            .http
            .send(&PikPakHttpRequest::get(url, headers))?;
        self.decode_json(&response)
    }

    /// 列出文件夹（paged）。返回的节点结构与 Android `FileStat` 一致。
    pub fn list_files(
        &self,
        parent_id: &str,
        page_token: &str,
        limit: usize,
        filters: Option<&str>,
    ) -> Result<PikPakFileList, PikPakError> {
        let mut query: Vec<(&str, String)> = Vec::new();
        query.push(("parent_id", parent_id.to_string()));
        if !page_token.is_empty() {
            query.push(("page_token", page_token.to_string()));
        }
        if limit > 0 {
            query.push(("limit", limit.to_string()));
        }
        if let Some(filters) = filters {
            if !filters.is_empty() {
                query.push(("filters", filters.to_string()));
            }
        }
        let value = self.authenticated_json(
            "GET",
            &self.config.drive_base,
            "/drive/v1/files",
            &query,
            None,
        )?;
        parse_file_list(&value)
    }

    /// 读取文件详情（含 links 与转码 medias）。
    pub fn get_file_detail(&self, file_id: &str) -> Result<PikPakFileDetail, PikPakError> {
        if file_id.trim().is_empty() {
            return Err(PikPakError::validation("文件编号不能为空。"));
        }
        let encoded = utf8_percent_encode(file_id, SEGMENT_SET).to_string();
        let path = format!("/drive/v1/files/{}", encoded);
        let query = vec![
            ("thumbnail_size", "SIZE_LARGE".to_string()),
            ("with_audit", "true".to_string()),
        ];
        let value = self.authenticated_json(
            "GET",
            &self.config.drive_base,
            &path,
            &query,
            None,
        )?;
        parse_file_detail(&value)
    }

    /// 读取分享根信息（`/drive/v1/share`）。
    pub fn share_info(
        &self,
        share_id: &str,
        pass_code: Option<&str>,
    ) -> Result<PikPakShareInfo, PikPakError> {
        if share_id.trim().is_empty() {
            return Err(PikPakError::validation("分享编号不能为空。"));
        }
        let mut query: Vec<(&str, String)> = vec![
            ("share_id", share_id.to_string()),
            ("limit", "100".to_string()),
            ("thumbnail_size", "SIZE_LARGE".to_string()),
        ];
        if let Some(code) = pass_code.filter(|code| !code.trim().is_empty()) {
            query.push(("pass_code", code.trim().to_string()));
        }
        let value = self.optional_auth_json(
            &self.config.drive_base,
            "/drive/v1/share",
            &query,
        )?;
        parse_share_info(&value)
    }

    /// 列出分享里的文件（`/drive/v1/share/detail`）。
    pub fn share_files(
        &self,
        share_id: &str,
        pass_code_token: &str,
        parent_id: &str,
        page_token: &str,
        limit: usize,
    ) -> Result<PikPakShareInfo, PikPakError> {
        if share_id.trim().is_empty() {
            return Err(PikPakError::validation("分享编号不能为空。"));
        }
        let mut query: Vec<(&str, String)> = vec![
            ("share_id", share_id.to_string()),
            ("limit", if limit > 0 { limit } else { 100 }.to_string()),
            ("thumbnail_size", "SIZE_LARGE".to_string()),
        ];
        if !pass_code_token.is_empty() {
            query.push(("pass_code_token", pass_code_token.to_string()));
        }
        if !parent_id.is_empty() {
            query.push(("parent_id", parent_id.to_string()));
        }
        if !page_token.is_empty() {
            query.push(("page_token", page_token.to_string()));
        }
        let value = self.optional_auth_json(
            &self.config.drive_base,
            "/drive/v1/share/detail",
            &query,
        )?;
        parse_share_info(&value)
    }

    /// 解析可播放的 CDN 地址（仅用于当下播放，不应写进目录）。
    pub fn resolve_download_url(
        &self,
        file_id: &str,
        media_id: Option<&str>,
    ) -> Result<String, PikPakError> {
        let detail = self.get_file_detail(file_id)?;
        match media_id.filter(|id| !id.is_empty()) {
            None => detail
                .download_url()
                .ok_or_else(|| PikPakError::not_found("这条没有可用的网盘文件地址。")),
            Some(media) => detail
                .media_url(media)
                .ok_or_else(|| PikPakError::not_found("这个清晰度没有返回地址。")),
        }
    }
}

fn default_now_millis() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

fn error_from_response(status: i32, body: &str) -> PikPakError {
    let value: Option<Value> = serde_json::from_str(body).ok();
    let mut code = String::new();
    let mut message = String::new();
    if let Some(value) = value.as_ref() {
        if value.is_object() {
            code = value_str(value, &["error", "error_code", "errorCode"]);
            message = value_str(
                value,
                &["error_description", "errorDescription", "message", "detail"],
            );
        }
    }
    if message.is_empty() {
        message = PikPakSecrets::redact(body.trim()).chars().take(160).collect();
    } else {
        message = PikPakSecrets::redact(&message);
    }
    if message.is_empty() {
        message = format!("PikPak 返回 HTTP {}。", status);
    }
    let lower = format!("{} {}", code, message).to_lowercase();
    let mut error = PikPakError::new(message).with_status(status);
    if !code.is_empty() {
        error = error.with_code(code);
    }
    if lower.contains("captcha") || lower.contains("verification") || lower.contains("verify") {
        error.captcha_required = true;
    }
    if lower.contains("invalid_grant")
        || lower.contains("refresh_token")
        || lower.contains("refresh token")
        || lower.contains("token expired")
    {
        error.refresh_token_invalid = true;
    }
    if status == 401 && !error.captcha_required {
        error.refresh_token_invalid = true;
    }
    error
}

fn value_str(value: &Value, keys: &[&str]) -> String {
    let Some(map) = value.as_object() else {
        return String::new();
    };
    for key in keys {
        if let Some(item) = map.get(*key) {
            match item {
                Value::String(text) => {
                    if !text.trim().is_empty() {
                        return text.trim().to_string();
                    }
                }
                Value::Number(number) => return number.to_string(),
                _ => {}
            }
        }
    }
    String::new()
}

fn value_i64(value: &Value, keys: &[&str]) -> Option<i64> {
    let map = value.as_object()?;
    for key in keys {
        let item = map.get(*key)?;
        match item {
            Value::Number(number) => {
                if let Some(v) = number.as_i64() {
                    return Some(v);
                }
                if let Some(v) = number.as_f64() {
                    return Some(v as i64);
                }
            }
            Value::String(text) => {
                if let Ok(v) = text.trim().parse::<i64>() {
                    return Some(v);
                }
                if let Ok(v) = text.trim().parse::<f64>() {
                    return Some(v as i64);
                }
            }
            _ => {}
        }
    }
    None
}

fn map_get<'a>(map: &'a serde_json::Map<String, Value>, keys: &[&str]) -> Option<&'a Value> {
    keys.iter().find_map(|key| map.get(*key))
}

fn str_field(map: &serde_json::Map<String, Value>, keys: &[&str]) -> String {
    match map_get(map, keys) {
        Some(Value::String(text)) => text.clone(),
        Some(Value::Number(number)) => number.to_string(),
        Some(Value::Bool(flag)) => flag.to_string(),
        _ => String::new(),
    }
}

fn bool_field(map: &serde_json::Map<String, Value>, keys: &[&str]) -> bool {
    match map_get(map, keys) {
        Some(Value::Bool(flag)) => *flag,
        Some(Value::Number(number)) => number.as_i64() == Some(1),
        Some(Value::String(text)) => text == "1" || text.eq_ignore_ascii_case("true"),
        _ => false,
    }
}

fn i64_field(map: &serde_json::Map<String, Value>, keys: &[&str]) -> i64 {
    match map_get(map, keys) {
        Some(Value::Number(number)) => number
            .as_i64()
            .or_else(|| number.as_f64().map(|v| v as i64))
            .unwrap_or(0),
        Some(Value::String(text)) => text
            .trim()
            .parse::<i64>()
            .ok()
            .or_else(|| text.trim().parse::<f64>().ok().map(|v| v as i64))
            .unwrap_or(0),
        _ => 0,
    }
}

fn parse_video(value: &Value) -> Option<PikPakVideoInfo> {
    let map = value.as_object()?;
    Some(PikPakVideoInfo {
        width: i64_field(map, &["width"]) as i32,
        height: i64_field(map, &["height"]) as i32,
        duration: i64_field(map, &["duration"]),
        bit_rate: i64_field(map, &["bit_rate", "bitRate", "bitrate"]),
        frame_rate: i64_field(map, &["frame_rate", "frameRate"]) as i32,
        video_codec: str_field(map, &["video_codec", "videoCodec"]),
        audio_codec: str_field(map, &["audio_codec", "audioCodec"]),
    })
}

fn parse_link(value: &Value) -> Option<PikPakDownloadLink> {
    let map = value.as_object()?;
    Some(PikPakDownloadLink {
        url: str_field(map, &["url"]),
        token: str_field(map, &["token"]),
        expire: str_field(map, &["expire"]),
    })
}

fn parse_media(value: &Value) -> Option<PikPakMediaDetail> {
    let map = value.as_object()?;
    let video = map_get(map, &["video"]).and_then(parse_video);
    let link = map_get(map, &["link"]).and_then(parse_link);
    Some(PikPakMediaDetail {
        media_id: str_field(map, &["media_id", "mediaId"]),
        media_name: str_field(map, &["media_name", "mediaName"]),
        resolution_name: str_field(map, &["resolution_name", "resolutionName"]),
        is_origin: bool_field(map, &["is_origin", "isOrigin", "origin"]),
        is_default: bool_field(map, &["is_default", "isDefault", "default"]),
        video,
        link,
    })
}

fn draft_of_media(media: &PikPakMediaDetail) -> Option<PikPakVariantDraft> {
    if media.is_origin {
        let video = media.video.as_ref();
        return Some(PikPakVariantDraft {
            media_id: None,
            label: "原文件".to_string(),
            width: video.map(|v| v.width).unwrap_or(0),
            height: video.map(|v| v.height).unwrap_or(0),
            bit_rate: video.map(|v| v.bit_rate as i32).unwrap_or(0),
            original: true,
        });
    }
    let video = media.video.as_ref()?;
    let link = media.link.as_ref()?;
    if link.url.is_empty() || media.media_id.is_empty() {
        return None;
    }
    let label = if !media.resolution_name.is_empty() {
        media.resolution_name.clone()
    } else {
        media.media_name.clone()
    };
    Some(PikPakVariantDraft {
        media_id: Some(media.media_id.clone()),
        label,
        width: video.width,
        height: video.height,
        bit_rate: video.bit_rate.min(i32::MAX as i64) as i32,
        original: false,
    })
}

/// 解析单个 PikPak 文件对象。
pub fn parse_node(value: &Value) -> Option<PikPakNode> {
    let map = value.as_object()?;
    let kind = str_field(map, &["kind"]).to_lowercase();
    let id = str_field(map, &["id"]);
    let name = str_field(map, &["name"]);
    if id.is_empty() {
        return None;
    }
    let medias: Vec<PikPakMediaDetail> = map_get(map, &["medias"])
        .and_then(Value::as_array)
        .map(|rows| rows.iter().filter_map(parse_media).collect())
        .unwrap_or_default();
    let variants: Vec<PikPakVariantDraft> = medias.iter().filter_map(draft_of_media).collect();
    let first_video = medias.iter().find_map(|media| media.video.as_ref());
    let params = map_get(map, &["params"]).and_then(Value::as_object);
    let duration = params
        .and_then(|p| {
            let value = i64_field(p, &["duration"]);
            if value > 0 {
                Some(value)
            } else {
                None
            }
        })
        .or_else(|| first_video.map(|video| video.duration))
        .unwrap_or(0);
    let width = params
        .map(|p| i64_field(p, &["width"]))
        .filter(|v| *v > 0)
        .or_else(|| first_video.map(|video| video.width as i64))
        .unwrap_or(0) as i32;
    let height = params
        .map(|p| i64_field(p, &["height"]))
        .filter(|v| *v > 0)
        .or_else(|| first_video.map(|video| video.height as i64))
        .unwrap_or(0) as i32;
    let extension = {
        let direct = str_field(map, &["file_extension", "fileExtension"]);
        if !direct.is_empty() {
            direct
        } else {
            name.rsplit_once('.')
                .map(|(_, ext)| ext.to_string())
                .unwrap_or_default()
        }
    };
    Some(PikPakNode {
        id,
        name,
        folder: kind.contains("folder"),
        mime: str_field(map, &["mime_type", "mimeType", "mime"]),
        extension,
        size: i64_field(map, &["size"]),
        hash: str_field(map, &["hash"]),
        thumbnail: str_field(
            map,
            &["thumbnail_link", "thumbnailLink", "thumbnail", "web_content_link"],
        ),
        duration_sec: duration,
        width,
        height,
        variants,
    })
}

/// 解析 `/drive/v1/files` 列表响应。
pub fn parse_file_list(value: &Value) -> Result<PikPakFileList, PikPakError> {
    let Some(map) = value.as_object() else {
        return Err(PikPakError::new("文件列表响应无效。").with_code("PARSE"));
    };
    let files = map_get(map, &["files"])
        .and_then(Value::as_array)
        .map(|rows| rows.iter().filter_map(parse_node).collect())
        .unwrap_or_default();
    Ok(PikPakFileList {
        files,
        next_page_token: str_field(map, &["next_page_token", "nextPageToken"]),
        sync_time: str_field(map, &["sync_time", "syncTime"]),
        version: str_field(map, &["version"]),
        version_outdated: bool_field(map, &["version_outdated", "versionOutdated"]),
    })
}

/// 解析 `/drive/v1/files/{id}` 详情响应（包含 links 与 medias）。
pub fn parse_file_detail(value: &Value) -> Result<PikPakFileDetail, PikPakError> {
    let Some(map) = value.as_object() else {
        return Err(PikPakError::new("文件详情响应无效。").with_code("PARSE"));
    };
    let node = parse_node(value)
        .ok_or_else(|| PikPakError::new("文件详情缺少 id 或名称。").with_code("PARSE"))?;
    let links = map_get(map, &["links"])
        .and_then(Value::as_object)
        .map(|link_map| {
            link_map
                .iter()
                .filter_map(|(key, link)| parse_link(link).map(|link| (key.clone(), link)))
                .collect()
        })
        .unwrap_or_default();
    let medias = map_get(map, &["medias"])
        .and_then(Value::as_array)
        .map(|rows| rows.iter().filter_map(parse_media).collect())
        .unwrap_or_default();
    Ok(PikPakFileDetail {
        node,
        web_content_link: str_field(map, &["web_content_link", "webContentLink"]),
        links,
        medias,
    })
}

/// 解析分享信息响应（`/drive/v1/share` 与 `/drive/v1/share/detail`）。
pub fn parse_share_info(value: &Value) -> Result<PikPakShareInfo, PikPakError> {
    let Some(map) = value.as_object() else {
        return Err(PikPakError::new("分享响应无效。").with_code("PARSE"));
    };
    let owner_id = map_get(map, &["owner"])
        .and_then(Value::as_object)
        .map(|owner| str_field(owner, &["id", "user_id", "userId"]))
        .unwrap_or_default();
    let files = map_get(map, &["files"])
        .and_then(Value::as_array)
        .map(|rows| rows.iter().filter_map(parse_node).collect())
        .unwrap_or_default();
    let info = PikPakShareInfo {
        share_status: str_field(map, &["share_status", "shareStatus"]),
        share_status_text: str_field(map, &["share_status_text", "shareStatusText"]),
        pass_code_token: str_field(map, &["pass_code_token", "passCodeToken"]),
        title: str_field(map, &["title"]),
        file_num: str_field(map, &["file_num", "fileNum"]),
        expiration_at: str_field(map, &["expiration_at", "expirationAt"]),
        owner_id,
        files,
        next_page_token: str_field(map, &["next_page_token", "nextPageToken"]),
        forbid_follow: bool_field(map, &["forbid_follow", "forbidFollow"]),
    };
    Ok(info)
}
