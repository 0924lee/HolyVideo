use std::collections::{BTreeMap, HashMap};
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

use aes::cipher::{BlockDecrypt, KeyInit};
use aes::{Aes128, Aes192, Aes256};
use aes_gcm::aead::{Aead, Payload};
use aes_gcm::{Aes128Gcm, Aes256Gcm};
use base64::{engine::general_purpose::STANDARD as BASE64, Engine as _};
use hmac::{Hmac, Mac};
use md5::{Digest as _, Md5};
use rand::RngCore;
use serde_json::{json, Map, Value};
use sha1::Sha1;
use sha2::Sha256;
use url::Url;

/// 可注入 HTTP 客户端：三端原生壳（或测试）实现此 trait。
pub trait HostHttpClient: Send + Sync {
    fn request(&self, request: &HostHttpRequest) -> Result<HostHttpResponse, HostHttpError>;
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HostHttpRequest {
    pub method: String,
    pub url: String,
    pub headers: BTreeMap<String, String>,
    pub body: Option<Vec<u8>>,
    pub timeout_ms: u64,
    pub follow_redirects: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HostHttpResponse {
    pub status: u16,
    pub url: String,
    pub headers: BTreeMap<String, String>,
    pub body: Vec<u8>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HostHttpError {
    pub code: String,
    pub message: String,
    pub diagnostics: BTreeMap<String, String>,
    pub status: Option<u16>,
}

impl HostHttpError {
    pub fn network(message: impl Into<String>) -> Self {
        let mut diagnostics = BTreeMap::new();
        diagnostics.insert("reason".to_string(), "NETWORK".to_string());
        diagnostics.insert("transport".to_string(), "native".to_string());
        Self {
            code: "NETWORK".to_string(),
            message: message.into(),
            diagnostics,
            status: None,
        }
    }

    pub fn message(message: impl Into<String>) -> Self {
        Self {
            code: "APP_ERROR".to_string(),
            message: message.into(),
            diagnostics: BTreeMap::new(),
            status: None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct LogEntry {
    pub key: String,
    pub level: String,
    pub message: String,
}

#[derive(Debug, Clone)]
struct HostCookie {
    name: String,
    value: String,
    domain: String,
    path: String,
    expires_at_ms: i64,
    secure: bool,
}

#[derive(Debug, Default)]
struct CookieJar {
    /// source -> cookies
    entries: HashMap<String, Vec<HostCookie>>,
}

fn now_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_millis() as i64)
        .unwrap_or(0)
}

fn host_of(raw: &str) -> String {
    Url::parse(raw)
        .ok()
        .and_then(|url| url.host_str().map(|h| h.to_lowercase()))
        .unwrap_or_default()
}

fn path_of(raw: &str) -> String {
    Url::parse(raw)
        .ok()
        .map(|url| url.path().to_string())
        .filter(|path| !path.is_empty())
        .unwrap_or_else(|| "/".to_string())
}

fn same_site(domain: &str, host: &str) -> bool {
    let left = domain.trim().trim_start_matches('.').to_lowercase();
    let right = host.trim().to_lowercase();
    if left.is_empty() || right.is_empty() {
        return false;
    }
    right == left || right.ends_with(&format!(".{}", left))
}

impl CookieJar {
    fn matching(&mut self, source: &str, url: &str) -> Vec<HostCookie> {
        let host = host_of(url);
        let path = path_of(url);
        let https = url.starts_with("https://");
        let now = now_ms();
        let Some(list) = self.entries.get_mut(source) else {
            return Vec::new();
        };
        list.retain(|cookie| cookie.expires_at_ms <= 0 || cookie.expires_at_ms > now);
        list.iter()
            .filter(|cookie| {
                (!cookie.secure || https)
                    && same_site(&cookie.domain, &host)
                    && path.starts_with(if cookie.path.is_empty() {
                        "/"
                    } else {
                        cookie.path.as_str()
                    })
            })
            .cloned()
            .collect()
    }

    fn header(&mut self, source: &str, url: &str) -> String {
        self.matching(source, url)
            .into_iter()
            .map(|cookie| format!("{}={}", cookie.name, cookie.value))
            .collect::<Vec<_>>()
            .join("; ")
    }

    fn get(&mut self, source: &str, url: &str) -> BTreeMap<String, String> {
        self.matching(source, url)
            .into_iter()
            .map(|cookie| (cookie.name, cookie.value))
            .collect()
    }

    fn set(&mut self, source: &str, url: &str, values: &BTreeMap<String, String>) {
        if values.is_empty() {
            return;
        }
        let host = host_of(url);
        if host.is_empty() {
            return;
        }
        let secure = url.starts_with("https://");
        let list = self.entries.entry(source.to_string()).or_default();
        for (name, value) in values {
            if name.trim().is_empty() {
                continue;
            }
            list.retain(|cookie| !(cookie.name == *name && same_site(&cookie.domain, &host)));
            list.push(HostCookie {
                name: name.trim().to_string(),
                value: value.clone(),
                domain: host.clone(),
                path: "/".to_string(),
                expires_at_ms: 0,
                secure,
            });
        }
    }

    fn clear(&mut self, source: &str, url: &str) {
        let host = host_of(url);
        let Some(list) = self.entries.get_mut(source) else {
            return;
        };
        list.retain(|cookie| {
            !(host.is_empty()
                || same_site(&cookie.domain, &host)
                || same_site(&host, &cookie.domain))
        });
    }

    fn store_set_cookie(&mut self, source: &str, url: &str, raw: &str) {
        for line in raw.split('\n') {
            let line = line.trim();
            if line.is_empty() {
                continue;
            }
            let mut parts = line.split(';');
            let Some(pair) = parts.next() else { continue };
            let Some((name, value)) = pair.split_once('=') else {
                continue;
            };
            let name = name.trim();
            if name.is_empty() {
                continue;
            }
            let mut domain = host_of(url);
            let mut path = "/".to_string();
            let mut expires = 0i64;
            let mut secure = url.starts_with("https://");
            for attr in parts {
                let attr = attr.trim();
                let lower = attr.to_lowercase();
                if let Some(rest) = lower.strip_prefix("domain=") {
                    let _ = rest;
                    if let Some((_, value)) = attr.split_once('=') {
                        domain = value.trim().trim_start_matches('.').to_lowercase();
                    }
                } else if lower.starts_with("path=") {
                    if let Some((_, value)) = attr.split_once('=') {
                        let cleaned = value.trim();
                        if !cleaned.is_empty() {
                            path = cleaned.to_string();
                        }
                    }
                } else if lower.starts_with("max-age=") {
                    if let Some((_, value)) = attr.split_once('=') {
                        if let Ok(seconds) = value.trim().parse::<i64>() {
                            expires = if seconds <= 0 {
                                1
                            } else {
                                now_ms() + seconds * 1000
                            };
                        }
                    }
                } else if lower == "secure" {
                    secure = true;
                }
            }
            if domain.is_empty() {
                continue;
            }
            let cookie = HostCookie {
                name: name.to_string(),
                value: value.trim().to_string(),
                domain,
                path,
                expires_at_ms: expires,
                secure,
            };
            let list = self.entries.entry(source.to_string()).or_default();
            list.retain(|item| {
                !(item.name == cookie.name
                    && item.domain == cookie.domain
                    && item.path == cookie.path)
            });
            if cookie.expires_at_ms <= 0 || cookie.expires_at_ms > now_ms() {
                list.push(cookie);
            }
        }
    }

    fn forget(&mut self, source: &str) {
        self.entries.remove(source);
    }
}

pub(crate) struct HostState {
    http: Arc<dyn HostHttpClient>,
    cookies: CookieJar,
    store: BTreeMap<String, Value>,
    logs: Vec<LogEntry>,
}

struct HostError {
    code: String,
    message: String,
    status: Option<u16>,
    diagnostics: BTreeMap<String, String>,
    url: String,
}

impl HostError {
    fn config(message: impl Into<String>) -> Self {
        Self {
            code: "CONFIG".to_string(),
            message: message.into(),
            status: None,
            diagnostics: BTreeMap::new(),
            url: String::new(),
        }
    }

    fn unsupported(message: impl Into<String>) -> Self {
        Self {
            code: "UNSUPPORTED".to_string(),
            message: message.into(),
            status: None,
            diagnostics: BTreeMap::new(),
            url: String::new(),
        }
    }

    fn parse(message: impl Into<String>) -> Self {
        Self {
            code: "PARSE".to_string(),
            message: message.into(),
            status: None,
            diagnostics: BTreeMap::new(),
            url: String::new(),
        }
    }

    fn from_http(error: HostHttpError) -> Self {
        Self {
            code: error.code,
            message: error.message,
            status: error.status,
            diagnostics: error.diagnostics,
            url: String::new(),
        }
    }
}

impl HostState {
    fn dispatch(&mut self, op: &str, payload: &str) -> Value {
        let parsed: Value = serde_json::from_str(payload).unwrap_or_else(|_| json!({}));
        let result: Result<Value, HostError> = match op {
            "request" => self.op_request(&parsed),
            "crypto" => self.op_crypto(&parsed),
            "cookies" => self.op_cookies(&parsed),
            "persist" => self.op_persist(&parsed),
            "log" => self.op_log(&parsed),
            "url.resolve" => Self::op_url_resolve(&parsed),
            other => Err(HostError::unsupported(format!("不支持的宿主调用：{}", other))),
        };
        match result {
            Ok(value) => json!({"ok": true, "value": value}),
            Err(error) => {
                let mut diagnostic_values = Map::new();
                for (key, value) in &error.diagnostics {
                    diagnostic_values.insert(key.clone(), Value::String(value.clone()));
                }
                let mut error_value = Map::new();
                error_value.insert("code".to_string(), json!(error.code));
                error_value.insert("message".to_string(), json!(error.message));
                error_value.insert("userFacing".to_string(), json!(error.message));
                if let Some(status) = error.status {
                    error_value.insert("status".to_string(), json!(status));
                }
                if !error.url.is_empty() {
                    error_value.insert("url".to_string(), json!(error.url));
                }
                error_value.insert("diagnostics".to_string(), Value::Object(diagnostic_values));
                json!({"ok": false, "error": Value::Object(error_value)})
            }
        }
    }

    fn cookie_source<'a>(&self, payload: &'a Value, args: Option<&'a Value>) -> String {
        for candidate in [args, Some(payload)] {
            if let Some(candidate) = candidate {
                if let Some(source) = candidate.get("source").and_then(Value::as_str) {
                    if !source.trim().is_empty() {
                        return source.to_string();
                    }
                }
            }
        }
        payload
            .get("key")
            .and_then(Value::as_str)
            .unwrap_or("default")
            .to_string()
    }

    fn op_request(&mut self, payload: &Value) -> Result<Value, HostError> {
        let method = payload
            .get("method")
            .and_then(Value::as_str)
            .unwrap_or("GET")
            .trim()
            .to_uppercase();
        if !["GET", "POST", "PUT", "PATCH", "DELETE", "HEAD"].contains(&method.as_str()) {
            return Err(HostError::config("不支持这个请求方法。"));
        }
        let url_text = payload
            .get("url")
            .and_then(Value::as_str)
            .unwrap_or("")
            .trim()
            .to_string();
        let url = Url::parse(&url_text).map_err(|_| HostError::config("地址无效"))?;
        if url.scheme() != "http" && url.scheme() != "https" {
            return Err(HostError::config("地址无效"));
        }
        let source = self.cookie_source(payload, None);
        let mut headers = BTreeMap::new();
        if let Some(Value::Object(map)) = payload.get("headers") {
            for (name, value) in map {
                let key = name.trim().to_lowercase();
                let lower = key.as_str();
                if key.is_empty()
                    || matches!(
                        lower,
                        "host" | "content-length" | "connection" | "transfer-encoding" | "cookie"
                    )
                {
                    continue;
                }
                let text = match value {
                    Value::String(text) => text.clone(),
                    Value::Number(number) => number.to_string(),
                    Value::Bool(flag) => flag.to_string(),
                    _ => continue,
                };
                if text.contains('\r') || text.contains('\n') {
                    return Err(HostError::config("请求头无效"));
                }
                headers.insert(key, text);
            }
        }
        if !headers.contains_key("user-agent") {
            headers.insert(
                "user-agent".to_string(),
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36".to_string(),
            );
        }
        let jar_header = self.cookies.header(&source, &url_text);
        if !jar_header.is_empty() {
            headers.insert("cookie".to_string(), jar_header);
        }
        let body = if let Some(base64_text) = payload
            .get("bodyBase64")
            .and_then(Value::as_str)
            .filter(|text| !text.trim().is_empty())
        {
            let compact: String = base64_text.chars().filter(|c| !c.is_whitespace()).collect();
            Some(
                BASE64
                    .decode(compact.as_bytes())
                    .map_err(|_| HostError::config("请求正文不是合法的 Base64。"))?,
            )
        } else {
            payload
                .get("body")
                .and_then(Value::as_str)
                .filter(|text| !text.is_empty())
                .map(|text| text.as_bytes().to_vec())
        };
        let body = if method == "GET" || method == "HEAD" {
            None
        } else {
            body
        };
        let timeout_ms = payload
            .get("timeout")
            .or_else(|| payload.get("timeoutMs"))
            .and_then(Value::as_i64)
            .map(|value| value as u64)
            .unwrap_or(30_000)
            .clamp(1_000, 120_000);
        let follow_redirects = payload
            .get("followRedirects")
            .and_then(Value::as_bool)
            .unwrap_or(true);
        let response_type = payload
            .get("responseType")
            .and_then(Value::as_str)
            .unwrap_or("text")
            .to_lowercase();
        let request = HostHttpRequest {
            method: method.clone(),
            url: url_text.clone(),
            headers,
            body,
            timeout_ms,
            follow_redirects,
        };
        let response = self.http.request(&request).map_err(|error| {
            let mut error = HostError::from_http(error);
            error.url = url_text.clone();
            error
        })?;
        if let Some(set_cookie) = response.headers.get("set-cookie") {
            self.cookies.store_set_cookie(&source, &response.url, set_cookie);
        }
        for (name, value) in &response.headers {
            if name.eq_ignore_ascii_case("set-cookie") {
                self.cookies.store_set_cookie(&source, &response.url, value);
            }
        }
        if matches!(response.status, 403 | 429 | 503) {
            let sample: String = String::from_utf8_lossy(&response.body)
                .chars()
                .take(8_000)
                .collect::<String>()
                .to_lowercase();
            if sample.contains("challenges.cloudflare.com")
                || sample.contains("cf-challenge")
                || sample.contains("just a moment")
            {
                let mut diagnostics = BTreeMap::new();
                diagnostics.insert("transport".to_string(), "native".to_string());
                diagnostics.insert("reason".to_string(), "CONNECTION".to_string());
                if let Some(host) = url.host_str() {
                    diagnostics.insert("host".to_string(), host.to_string());
                }
                return Err(HostError {
                    code: "CLOUDFLARE".to_string(),
                    message: "需要浏览器验证".to_string(),
                    status: Some(response.status),
                    diagnostics,
                    url: url_text,
                });
            }
        }
        let body_text = if response_type == "base64" {
            BASE64.encode(&response.body)
        } else {
            String::from_utf8_lossy(&response.body).into_owned()
        };
        let mut header_values = Map::new();
        for (name, value) in &response.headers {
            if name.eq_ignore_ascii_case("set-cookie") {
                continue;
            }
            let lower = name.to_lowercase();
            header_values.insert(lower.clone(), json!(value));
            header_values.insert(name.clone(), json!(value));
            let title: String = lower
                .split('-')
                .map(|part| {
                    let mut chars = part.chars();
                    match chars.next() {
                        Some(first) => format!("{}{}", first.to_uppercase(), chars.as_str()),
                        None => String::new(),
                    }
                })
                .collect::<Vec<_>>()
                .join("-");
            header_values.entry(title).or_insert_with(|| json!(value));
        }
        let final_url = if response.url.is_empty() {
            url_text
        } else {
            response.url
        };
        Ok(json!({
            "status": response.status as i64,
            "headers": Value::Object(header_values),
            "body": body_text,
            "url": final_url,
        }))
    }

    fn op_crypto(&mut self, payload: &Value) -> Result<Value, HostError> {
        let op = payload.get("op").and_then(Value::as_str).unwrap_or("");
        let args = payload.get("args").cloned().unwrap_or_else(|| json!({}));
        crypto_call(op, &args)
    }

    fn op_cookies(&mut self, payload: &Value) -> Result<Value, HostError> {
        let op = payload.get("op").and_then(Value::as_str).unwrap_or("");
        let args = payload.get("args").cloned().unwrap_or_else(|| json!({}));
        let source = self.cookie_source(payload, Some(&args));
        let url = args.get("url").and_then(Value::as_str).unwrap_or("");
        match op {
            "get" => {
                let map = self.cookies.get(&source, url);
                let mut out = Map::new();
                for (key, value) in map {
                    out.insert(key, Value::String(value));
                }
                Ok(Value::Object(out))
            }
            "set" => {
                let mut values = BTreeMap::new();
                if let Some(Value::Object(map)) = args.get("cookies") {
                    for (key, value) in map {
                        let text = match value {
                            Value::String(text) => text.clone(),
                            Value::Number(number) => number.to_string(),
                            Value::Bool(flag) => flag.to_string(),
                            _ => String::new(),
                        };
                        values.insert(key.clone(), text);
                    }
                }
                self.cookies.set(&source, url, &values);
                Ok(Value::Bool(true))
            }
            "clear" => {
                self.cookies.clear(&source, url);
                Ok(Value::Bool(true))
            }
            _ => Err(HostError::unsupported("不支持的 cookie 操作")),
        }
    }

    fn op_persist(&mut self, payload: &Value) -> Result<Value, HostError> {
        let key = payload
            .get("key")
            .and_then(Value::as_str)
            .unwrap_or("default")
            .to_string();
        let data = payload.get("data").cloned().unwrap_or_else(|| json!({}));
        self.store.insert(key, data);
        Ok(Value::Null)
    }

    fn op_log(&mut self, payload: &Value) -> Result<Value, HostError> {
        let key = payload
            .get("key")
            .and_then(Value::as_str)
            .unwrap_or("")
            .to_string();
        let level = payload
            .get("level")
            .and_then(Value::as_str)
            .unwrap_or("info")
            .to_string();
        let message = payload.get("message").map(|value| value.to_string()).unwrap_or_default();
        self.logs.push(LogEntry {
            key,
            level,
            message,
        });
        if self.logs.len() > 500 {
            self.logs.drain(0..(self.logs.len() - 500));
        }
        Ok(Value::Null)
    }

    fn op_url_resolve(payload: &Value) -> Result<Value, HostError> {
        let input = payload.get("input").and_then(Value::as_str).unwrap_or("");
        let base = payload
            .get("base")
            .and_then(Value::as_str)
            .unwrap_or("")
            .trim();
        let url = if base.is_empty() {
            Url::parse(input).map_err(|_| HostError::config("地址无效"))?
        } else {
            let base_url = Url::parse(base).map_err(|_| HostError::config("地址无效"))?;
            base_url
                .join(input)
                .map_err(|_| HostError::config("地址无效"))?
        };
        let protocol = format!("{}:", url.scheme());
        let port = url.port().map(|value| value.to_string()).unwrap_or_default();
        let hostname = url.host_str().unwrap_or("").to_string();
        let host = if port.is_empty() {
            hostname.clone()
        } else {
            format!("{}:{}", hostname, port)
        };
        let search = url
            .query()
            .map(|value| format!("?{}", value))
            .unwrap_or_default();
        let hash = url
            .fragment()
            .map(|value| format!("#{}", value))
            .unwrap_or_default();
        Ok(json!({
            "protocol": protocol,
            "username": url.username(),
            "password": url.password().unwrap_or(""),
            "hostname": hostname,
            "port": port,
            "host": host,
            "pathname": url.path(),
            "search": search,
            "hash": hash,
            "href": url.as_str(),
            "origin": url.origin().ascii_serialization(),
        }))
    }
}

// ── Crypto helpers ──────────────────────────────────────

fn hex_decode(value: &str) -> Result<Vec<u8>, HostError> {
    let clean = value.trim().trim_start_matches("0x").trim_start_matches("0X");
    if clean.is_empty() {
        return Ok(Vec::new());
    }
    hex::decode(clean).map_err(|_| HostError::config("十六进制无效"))
}

fn bytes_array(data: &[u8]) -> Value {
    Value::Array(data.iter().map(|b| json!(*b)).collect())
}

fn byte_list(value: &Value) -> Result<Vec<u8>, HostError> {
    let Some(array) = value.as_array() else {
        return Err(HostError::config("字节数组无效"));
    };
    let mut out = Vec::with_capacity(array.len());
    for item in array {
        let number = item.as_i64().ok_or_else(|| HostError::config("字节数组无效"))?;
        if !(0..=255).contains(&number) {
            return Err(HostError::config("字节数组无效"));
        }
        out.push(number as u8);
    }
    Ok(out)
}

fn arg_text(args: &Value, key: &str) -> String {
    match args.get(key) {
        Some(Value::String(text)) => text.clone(),
        Some(Value::Number(number)) => number.to_string(),
        Some(Value::Bool(flag)) => flag.to_string(),
        _ => String::new(),
    }
}

fn crypto_call(op: &str, args: &Value) -> Result<Value, HostError> {
    match op {
        "md5Hex" => {
            if let Some(Value::Array(items)) = args.get("text") {
                let mut out = Vec::new();
                for item in items {
                    let text = match item {
                        Value::String(text) => text.clone(),
                        Value::Number(number) => number.to_string(),
                        _ => String::new(),
                    };
                    out.push(Value::String(hex::encode(Md5::digest(text.as_bytes()))));
                }
                Ok(Value::Array(out))
            } else {
                let text = arg_text(args, "text");
                Ok(Value::String(hex::encode(Md5::digest(text.as_bytes()))))
            }
        }
        "sha256Hex" => {
            let text = arg_text(args, "text");
            Ok(Value::String(hex::encode(Sha256::digest(text.as_bytes()))))
        }
        "hmacSha256Hex" => {
            let key = arg_text(args, "key");
            let text = arg_text(args, "text");
            let mut mac = <Hmac<Sha256> as Mac>::new_from_slice(key.as_bytes())
                .map_err(|_| HostError::config("密钥无效"))?;
            mac.update(text.as_bytes());
            Ok(Value::String(hex::encode(mac.finalize().into_bytes())))
        }
        "aesEcbDecrypt" => {
            let base64_text = arg_text(args, "base64");
            let key = arg_text(args, "key");
            let data = BASE64
                .decode(base64_text.trim().as_bytes())
                .map_err(|_| HostError::config("密文不是合法的 Base64"))?;
            aes_ecb_decrypt(&data, key.as_bytes())
        }
        "aesGcmEncrypt" => {
            let key = hex_decode(&arg_text(args, "key"))?;
            let iv = hex_decode(&arg_text(args, "iv"))?;
            if iv.len() != 12 {
                return Err(HostError::config("AES-GCM 参数无效"));
            }
            let plaintext = hex_decode(&arg_text(args, "plaintext"))?;
            let aad = if args.get("aad").is_some() {
                hex_decode(&arg_text(args, "aad"))?
            } else {
                Vec::new()
            };
            let result = gcm_crypt(true, &key, &iv, &plaintext, &aad)?;
            Ok(bytes_array(&result))
        }
        "aesGcmDecrypt" => {
            let key = hex_decode(&arg_text(args, "key"))?;
            let iv = hex_decode(&arg_text(args, "iv"))?;
            if iv.len() != 12 {
                return Err(HostError::config("AES-GCM 参数无效"));
            }
            let ciphertext = hex_decode(&arg_text(args, "ciphertext"))?;
            if ciphertext.len() < 16 {
                return Err(HostError::config("AES-GCM 密文无效"));
            }
            let aad = if args.get("aad").is_some() {
                hex_decode(&arg_text(args, "aad"))?
            } else {
                Vec::new()
            };
            let result = gcm_crypt(false, &key, &iv, &ciphertext, &aad)?;
            Ok(bytes_array(&result))
        }
        "uuid" => {
            let mut bytes = [0u8; 16];
            rand::thread_rng().fill_bytes(&mut bytes);
            bytes[6] = (bytes[6] & 0x0f) | 0x40;
            bytes[8] = (bytes[8] & 0x3f) | 0x80;
            let hex_text = hex::encode(bytes);
            Ok(Value::String(format!(
                "{}-{}-{}-{}-{}",
                &hex_text[0..8],
                &hex_text[8..12],
                &hex_text[12..16],
                &hex_text[16..20],
                &hex_text[20..32]
            )))
        }
        "digestBytes" => {
            let algorithm = arg_text(args, "algorithm").to_lowercase();
            let data = byte_list(args.get("bytes").unwrap_or(&Value::Null))?;
            let digest = match algorithm.as_str() {
                "sha1" => Sha1::digest(&data).to_vec(),
                "sha256" => Sha256::digest(&data).to_vec(),
                _ => return Err(HostError::config("摘要算法无效")),
            };
            Ok(bytes_array(&digest))
        }
        "randomBytes" => {
            let length = args
                .get("length")
                .and_then(Value::as_i64)
                .ok_or_else(|| HostError::config("参数无效"))?;
            if !(1..=65_536).contains(&length) {
                return Err(HostError::config("随机字节长度无效"));
            }
            let mut bytes = vec![0u8; length as usize];
            rand::thread_rng().fill_bytes(&mut bytes);
            Ok(bytes_array(&bytes))
        }
        _ => Err(HostError::unsupported("不支持的加密操作")),
    }
}

fn aes_ecb_decrypt(data: &[u8], key: &[u8]) -> Result<Value, HostError> {
    if !matches!(key.len(), 16 | 24 | 32) {
        return Err(HostError::config("密钥长度无效"));
    }
    if data.is_empty() || data.len() % 16 != 0 {
        return Err(HostError::parse("AES-ECB 密文无效"));
    }
    let mut buffer = data.to_vec();
    match key.len() {
        16 => {
            let cipher = <Aes128 as KeyInit>::new_from_slice(key)
                .map_err(|_| HostError::config("密钥长度无效"))?;
            for chunk in buffer.chunks_mut(16) {
                let block = aes::cipher::generic_array::GenericArray::from_mut_slice(chunk);
                cipher.decrypt_block(block);
            }
        }
        24 => {
            let cipher = <Aes192 as KeyInit>::new_from_slice(key)
                .map_err(|_| HostError::config("密钥长度无效"))?;
            for chunk in buffer.chunks_mut(16) {
                let block = aes::cipher::generic_array::GenericArray::from_mut_slice(chunk);
                cipher.decrypt_block(block);
            }
        }
        _ => {
            let cipher = <Aes256 as KeyInit>::new_from_slice(key)
                .map_err(|_| HostError::config("密钥长度无效"))?;
            for chunk in buffer.chunks_mut(16) {
                let block = aes::cipher::generic_array::GenericArray::from_mut_slice(chunk);
                cipher.decrypt_block(block);
            }
        }
    }
    let pad = *buffer.last().unwrap_or(&0) as usize;
    if pad == 0 || pad > 16 || pad > buffer.len() {
        return Err(HostError::parse("AES-ECB 解密失败"));
    }
    let split = buffer.len() - pad;
    if buffer[split..].iter().any(|byte| *byte as usize != pad) {
        return Err(HostError::parse("AES-ECB 解密失败"));
    }
    buffer.truncate(split);
    Ok(Value::String(String::from_utf8_lossy(&buffer).into_owned()))
}

fn gcm_crypt(
    encrypt: bool,
    key: &[u8],
    iv: &[u8],
    data: &[u8],
    aad: &[u8],
) -> Result<Vec<u8>, HostError> {
    let nonce = aes_gcm::Nonce::from_slice(iv);
    let payload = Payload { msg: data, aad };
    match key.len() {
        16 => {
            let cipher = Aes128Gcm::new_from_slice(key)
                .map_err(|_| HostError::config("AES-GCM 密钥无效"))?;
            if encrypt {
                cipher.encrypt(nonce, payload)
            } else {
                cipher.decrypt(nonce, payload)
            }
        }
        32 => {
            let cipher = Aes256Gcm::new_from_slice(key)
                .map_err(|_| HostError::config("AES-GCM 密钥无效"))?;
            if encrypt {
                cipher.encrypt(nonce, payload)
            } else {
                cipher.decrypt(nonce, payload)
            }
        }
        _ => return Err(HostError::config("AES-GCM 参数无效")),
    }
    .map_err(|_| HostError::config("AES-GCM 解密失败"))
}

pub(crate) fn new_state(http: Arc<dyn HostHttpClient>) -> HostStateHandle {
    std::rc::Rc::new(std::cell::RefCell::new(HostState {
        http,
        cookies: CookieJar::default(),
        store: BTreeMap::new(),
        logs: Vec::new(),
    }))
}

pub(crate) type HostStateHandle = std::rc::Rc<std::cell::RefCell<HostState>>;

pub(crate) struct HostDispatch;

impl HostDispatch {
    pub(crate) fn call(state: &HostStateHandle, op: &str, payload: &str) -> String {
        let response = state.borrow_mut().dispatch(op, payload);
        serde_json::to_string(&response).unwrap_or_else(|_| {
            "{\"ok\":false,\"error\":{\"code\":\"INTERNAL\",\"message\":\"宿主响应序列化失败\"}}"
                .to_string()
        })
    }

    pub(crate) fn logs(state: &HostStateHandle) -> Vec<LogEntry> {
        state.borrow().logs.clone()
    }

    pub(crate) fn store_data(state: &HostStateHandle, key: &str) -> Value {
        state
            .borrow()
            .store
            .get(key)
            .cloned()
            .unwrap_or_else(|| json!({}))
    }

    pub(crate) fn seed_store(state: &HostStateHandle, key: &str, data: Value) {
        state.borrow_mut().store.insert(key.to_string(), data);
    }

    pub(crate) fn forget(state: &HostStateHandle, key: &str) {
        let mut guard = state.borrow_mut();
        guard.store.remove(key);
        guard.cookies.forget(key);
    }
}
