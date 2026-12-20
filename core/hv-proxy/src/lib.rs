//! 只绑定 `127.0.0.1` 的本地 HTTP 回环流媒体代理。
//!
//! 参考 HolyVideo 的 `CmsProxy`/`CmsHeaderPolicy` 与 `rust/cms-tls`：
//! - 代理只监听回环地址，外部网络无法连接；
//! - 每条 route 指向一个上游媒体地址，支持自定义 Referer/Cookie/User-Agent；
//! - 传入的 `Range` 转发给上游，上游的 `206 Partial Content`/`Content-Range`
//!   原样返回，并按块流式转发响应体（不把整个视频读入内存）；
//! - `Referer`/`Origin` 指向 x.com / twitter.com 或头值包含这些域名的请求头会被丢弃，
//!   默认使用通用移动端 User-Agent（与 `CmsHeaderPolicy.USER_AGENT` 一致）。

use std::collections::BTreeMap;
use std::io::{self, Read, Write};
use std::net::{IpAddr, Ipv4Addr, SocketAddr, TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::thread::JoinHandle;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use thiserror::Error;
use url::Url;

#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum ProxyError {
    #[error("代理配置错误：{0}")]
    Config(String),
    #[error("上游地址无效：{0}")]
    InvalidUpstream(String),
    #[error("代理网络错误：{0}")]
    Network(String),
    #[error("代理已关闭")]
    Closed,
}

impl From<ProxyError> for hv_model::AppError {
    fn from(value: ProxyError) -> Self {
        match value {
            ProxyError::Config(message) | ProxyError::InvalidUpstream(message) => {
                hv_model::AppError::Config(message)
            }
            ProxyError::Network(message) => hv_model::AppError::Network(message),
            ProxyError::Closed => hv_model::AppError::Cancelled,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct ProxyConfig {
    /// 端口，0 表示由系统分配临时端口。地址永远固定为 127.0.0.1。
    pub port: u16,
}

impl Default for ProxyConfig {
    fn default() -> Self {
        Self { port: 0 }
    }
}

/// 与 Android `CmsHeaderPolicy` 一致的媒体请求头策略。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ProxyHeaderPolicy {
    pub user_agent: String,
}

impl Default for ProxyHeaderPolicy {
    fn default() -> Self {
        Self {
            user_agent: Self::DEFAULT_USER_AGENT.to_string(),
        }
    }
}

impl ProxyHeaderPolicy {
    pub const DEFAULT_USER_AGENT: &'static str = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    pub fn forbidden(&self, value: &str) -> bool {
        let text = value.trim();
        if text.is_empty() {
            return false;
        }
        let host = extract_host(text).to_lowercase();
        if host == "x.com"
            || host == "twitter.com"
            || host.ends_with(".x.com")
            || host.ends_with(".twitter.com")
        {
            return true;
        }
        let lower = text.to_lowercase();
        lower.contains("://x.com")
            || lower.contains("://twitter.com")
            || lower.contains("://mobile.x.com")
    }

    /// 清洗来自路由的自定义请求头，只保留安全头。
    pub fn sanitize_custom_headers<I>(&self, headers: I) -> BTreeMap<String, String>
    where
        I: IntoIterator<Item = (String, String)>,
    {
        let mut out = BTreeMap::new();
        for (raw_name, raw_value) in headers {
            let name = raw_name.trim().to_lowercase();
            if name.is_empty() || !valid_header_name(&name) {
                continue;
            }
            if BLOCKED_HEADERS.contains(&name.as_str()) {
                continue;
            }
            let value = raw_value.trim();
            if !valid_header_value(value) {
                continue;
            }
            if name == "referer" || name == "origin" {
                if !value.starts_with("https://") && !value.starts_with("http://") {
                    continue;
                }
                if self.forbidden(value) {
                    continue;
                }
            }
            if name == "user-agent" {
                if value.is_empty() || value.len() > 256 {
                    continue;
                }
            } else {
                let lower = value.to_lowercase();
                if lower.contains("x.com") || lower.contains("twitter.com") {
                    continue;
                }
            }
            out.insert(name, value.to_string());
        }
        out
    }

    /// 构造发往上游的实际请求头。
    pub fn upstream_headers(
        &self,
        route_headers: &BTreeMap<String, String>,
        range: Option<&str>,
    ) -> BTreeMap<String, String> {
        let mut out = route_headers.clone();
        if !out.contains_key("user-agent") {
            out.insert("user-agent".to_string(), self.user_agent.clone());
        }
        out.entry("accept-encoding".to_string())
            .or_insert_with(|| "identity".to_string());
        out.remove("range");
        if let Some(range) = range.filter(|value| valid_range(value)) {
            out.insert("range".to_string(), range.to_string());
        }
        out
    }
}

const BLOCKED_HEADERS: &[&str] = &[
    "host",
    "connection",
    "content-length",
    "transfer-encoding",
    "upgrade",
    "keep-alive",
    "proxy-connection",
    "proxy-authorization",
    "proxy-authenticate",
    "te",
    "trailer",
    "range",
];

fn extract_host(value: &str) -> String {
    let text = value.trim();
    if text.contains("://") {
        if let Ok(url) = Url::parse(text) {
            return url.host_str().unwrap_or("").to_string();
        }
        return String::new();
    }
    let without_scheme = text.trim_start_matches("//");
    without_scheme
        .split(['/', '?', '#'])
        .next()
        .unwrap_or("")
        .split(':')
        .next()
        .unwrap_or("")
        .to_string()
}

fn valid_header_name(name: &str) -> bool {
    !name.is_empty()
        && name.bytes().all(|b| {
            b.is_ascii_alphanumeric() || b == b'-' || b == b'_' || b == b'.'
        })
}

fn valid_header_value(value: &str) -> bool {
    !value.is_empty()
        && value.len() <= 2048
        && !value
            .chars()
            .any(|c| c == '\r' || c == '\n' || c == '\0' || (c.is_control() && c != '\t'))
}

fn valid_range(value: &str) -> bool {
    let trimmed = value.trim();
    trimmed.len() <= 128
        && trimmed.starts_with("bytes=")
        && trimmed
            .chars()
            .all(|c| c == 'b' || c == 'y' || c == 't' || c == 'e' || c == 's' || c == '='
                || c == '-' || c == ',' || c == ' ' || c.is_ascii_digit())
        && trimmed[6..].chars().any(|c| c.is_ascii_digit())
}

fn valid_upstream_url(raw: &str) -> Result<Url, ProxyError> {
    let url = Url::parse(raw.trim())
        .map_err(|_| ProxyError::InvalidUpstream("上游地址不是合法 URL。".to_string()))?;
    if url.scheme() != "http" && url.scheme() != "https" {
        return Err(ProxyError::InvalidUpstream(
            "只支持 http/https 上游地址。".to_string(),
        ));
    }
    if url.host_str().unwrap_or("").is_empty() {
        return Err(ProxyError::InvalidUpstream("上游地址缺少主机名。".to_string()));
    }
    Ok(url)
}

#[derive(Debug, Clone)]
struct ProxyRoute {
    upstream_url: String,
    headers: BTreeMap<String, String>,
}

struct ProxyState {
    routes: Mutex<BTreeMap<String, ProxyRoute>>,
    policy: ProxyHeaderPolicy,
    shutdown: AtomicBool,
    next_route: AtomicU64,
}

/// 运行中的本地代理服务器。`Drop` 时停止接收线程。
pub struct ProxyServer {
    state: Arc<ProxyState>,
    addr: SocketAddr,
    accept_thread: Option<JoinHandle<()>>,
}

impl ProxyServer {
    pub fn start(config: ProxyConfig) -> Result<Self, ProxyError> {
        Self::start_with_policy(config, ProxyHeaderPolicy::default())
    }

    pub fn start_with_policy(config: ProxyConfig, policy: ProxyHeaderPolicy) -> Result<Self, ProxyError> {
        // 红线：只绑定 IPv4 回环 127.0.0.1。
        let bind = SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), config.port);
        let listener =
            TcpListener::bind(bind).map_err(|error| ProxyError::Network(error.to_string()))?;
        let addr = listener
            .local_addr()
            .map_err(|error| ProxyError::Network(error.to_string()))?;
        listener
            .set_nonblocking(true)
            .map_err(|error| ProxyError::Network(error.to_string()))?;
        let state = Arc::new(ProxyState {
            routes: Mutex::new(BTreeMap::new()),
            policy,
            shutdown: AtomicBool::new(false),
            next_route: AtomicU64::new(1),
        });
        let accept_thread = {
            let shared = state.clone();
            std::thread::Builder::new()
                .name("hv-proxy-accept".to_string())
                .spawn(move || accept_loop(listener, shared))
                .map_err(|error| ProxyError::Network(error.to_string()))?
        };
        Ok(ProxyServer {
            state,
            addr,
            accept_thread: Some(accept_thread),
        })
    }

    pub fn local_addr(&self) -> SocketAddr {
        self.addr
    }

    pub fn base_url(&self) -> String {
        format!("http://127.0.0.1:{}", self.addr.port())
    }

    /// 注册一条上游路由，返回给播放器使用的本地回环地址。
    pub fn add_route<I, K, V>(
        &self,
        upstream_url: &str,
        headers: I,
    ) -> Result<String, ProxyError>
    where
        I: IntoIterator<Item = (K, V)>,
        K: Into<String>,
        V: Into<String>,
    {
        if self.state.shutdown.load(Ordering::Relaxed) {
            return Err(ProxyError::Closed);
        }
        let url = valid_upstream_url(upstream_url)?;
        let cleaned = self.state.policy.sanitize_custom_headers(
            headers
                .into_iter()
                .map(|(key, value)| (key.into(), value.into())),
        );
        let token = format!(
            "r{:016x}",
            self.state.next_route.fetch_add(1, Ordering::Relaxed)
        );
        self.state.routes.lock().map_err(|_| {
            ProxyError::Config("路由表锁已损坏。".to_string())
        })?.insert(
            token.clone(),
            ProxyRoute {
                upstream_url: url.to_string(),
                headers: cleaned,
            },
        );
        Ok(format!("{}/{}", self.base_url(), token))
    }

    pub fn remove_route(&self, local_url: &str) -> bool {
        let Some(token) = local_url.rsplit('/').next() else {
            return false;
        };
        self.state
            .routes
            .lock()
            .map(|mut routes| routes.remove(token).is_some())
            .unwrap_or(false)
    }

    pub fn route_count(&self) -> usize {
        self.state.routes.lock().map(|routes| routes.len()).unwrap_or(0)
    }

    pub fn shutdown(&self) {
        self.state.shutdown.store(true, Ordering::SeqCst);
    }
}

impl Drop for ProxyServer {
    fn drop(&mut self) {
        self.shutdown();
        if let Some(handle) = self.accept_thread.take() {
            let _ = handle.join();
        }
    }
}

fn accept_loop(listener: TcpListener, state: Arc<ProxyState>) {
    while !state.shutdown.load(Ordering::Relaxed) {
        match listener.accept() {
            Ok((stream, _peer)) => {
                // Windows 的 accept 会让新连接继承监听 socket 的非阻塞模式（Unix 不会）。
                // 监听 socket 为了轮询 shutdown 设为非阻塞，处理线程却依赖阻塞 read 与
                // set_read_timeout/set_write_timeout；必须先显式切回阻塞模式，否则请求
                // 字节尚未到达时 read 会立刻 WouldBlock 并提前丢弃连接（发出 RST）。
                if stream.set_nonblocking(false).is_err() {
                    continue;
                }
                let state = state.clone();
                let _ = std::thread::Builder::new()
                    .name("hv-proxy-conn".to_string())
                    .spawn(move || {
                        let _ = handle_connection(stream, state);
                    });
            }
            Err(error) if error.kind() == io::ErrorKind::WouldBlock => {
                std::thread::sleep(Duration::from_millis(10));
            }
            Err(_) => {
                if state.shutdown.load(Ordering::Relaxed) {
                    break;
                }
                std::thread::sleep(Duration::from_millis(10));
            }
        }
    }
}

struct ClientRequest {
    method: String,
    path: String,
    headers: BTreeMap<String, String>,
}

fn read_client_request(stream: &mut TcpStream) -> io::Result<Option<ClientRequest>> {
    stream.set_read_timeout(Some(Duration::from_secs(10)))?;
    stream.set_write_timeout(Some(Duration::from_secs(30)))?;
    let mut buffer = Vec::with_capacity(4096);
    let mut chunk = [0u8; 2048];
    loop {
        let read = stream.read(&mut chunk)?;
        if read == 0 {
            return Ok(None);
        }
        buffer.extend_from_slice(&chunk[..read]);
        if buffer.windows(4).any(|w| w == b"\r\n\r\n") {
            break;
        }
        if buffer.len() > 64 * 1024 {
            return Ok(None);
        }
    }
    let text = String::from_utf8_lossy(&buffer);
    let head = text.split("\r\n\r\n").next().unwrap_or("");
    let mut lines = head.split("\r\n");
    let Some(request_line) = lines.next() else {
        return Ok(None);
    };
    let parts: Vec<&str> = request_line.split_whitespace().collect();
    if parts.len() < 3 {
        return Ok(None);
    }
    let method = parts[0].to_uppercase();
    let target = parts[1];
    let path = target.split('?').next().unwrap_or(target).to_string();
    let mut headers = BTreeMap::new();
    for line in lines {
        if let Some((name, value)) = line.split_once(':') {
            let key = name.trim().to_lowercase();
            if !key.is_empty() {
                headers.insert(key, value.trim().to_string());
            }
        }
    }
    Ok(Some(ClientRequest {
        method,
        path,
        headers,
    }))
}

fn handle_connection(mut stream: TcpStream, state: Arc<ProxyState>) -> io::Result<()> {
    let request = match read_client_request(&mut stream)? {
        Some(request) => request,
        None => {
            let _ = write_simple(&mut stream, 400, "Bad Request", "bad request");
            return Ok(());
        }
    };
    if request.method != "GET" && request.method != "HEAD" {
        return write_simple(&mut stream, 405, "Method Not Allowed", "method not allowed");
    }
    let token = request.path.trim_start_matches('/');
    if token.is_empty() || token.contains('/') {
        return write_simple(&mut stream, 404, "Not Found", "not found");
    }
    let route = match state.routes.lock() {
        Ok(routes) => routes.get(token).cloned(),
        Err(_) => None,
    };
    let Some(route) = route else {
        return write_simple(&mut stream, 404, "Not Found", "not found");
    };
    let range = request
        .headers
        .get("range")
        .map(String::as_str)
        .filter(|value| valid_range(value));
    let headers = state.policy.upstream_headers(&route.headers, range);
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(10))
        .timeout_read(Duration::from_secs(30))
        .timeout_write(Duration::from_secs(30))
        .redirects(5)
        .build();
    let mut upstream = agent.request(&request.method, &route.upstream_url);
    for (name, value) in &headers {
        upstream = upstream.set(name, value);
    }
    let response = match upstream.call() {
        Ok(response) => response,
        Err(ureq::Error::Status(_, response)) => response,
        Err(ureq::Error::Transport(error)) => {
            return write_simple(
                &mut stream,
                502,
                "Bad Gateway",
                &format!("upstream error: {}", error),
            );
        }
    };
    let status = response.status();
    let reason = response.status_text().trim();
    let reason = if reason.is_empty() { "OK" } else { reason };
    let mut head = format!("HTTP/1.1 {} {}\r\n", status, reason);
    const SAFE_RESPONSE_HEADERS: &[&str] = &[
        "content-type",
        "content-length",
        "content-range",
        "accept-ranges",
        "cache-control",
        "etag",
        "last-modified",
        "expires",
        "content-disposition",
        "content-encoding",
        "content-language",
    ];
    for name in SAFE_RESPONSE_HEADERS {
        if let Some(value) = response.header(name) {
            if !value.is_empty() && valid_header_value(value) {
                head.push_str(name);
                head.push_str(": ");
                head.push_str(value);
                head.push_str("\r\n");
            }
        }
    }
    head.push_str("Connection: close\r\n\r\n");
    stream.write_all(head.as_bytes())?;
    stream.flush()?;
    if request.method == "HEAD" || status == 204 || status == 304 {
        return Ok(());
    }
    let mut reader = response.into_reader();
    let mut buffer = [0u8; 16 * 1024];
    loop {
        let read = match reader.read(&mut buffer) {
            Ok(0) => break,
            Ok(read) => read,
            Err(_) => break,
        };
        if stream.write_all(&buffer[..read]).is_err() {
            break;
        }
        let _ = stream.flush();
    }
    Ok(())
}

fn write_simple(stream: &mut TcpStream, status: u16, reason: &str, body: &str) -> io::Result<()> {
    let response = format!(
        "HTTP/1.1 {} {}\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
        status,
        reason,
        body.len(),
        body
    );
    stream.write_all(response.as_bytes())?;
    stream.flush()
}

#[cfg(test)]
mod policy_tests {
    use super::*;

    #[test]
    fn header_policy_matches_cms_rules() {
        let policy = ProxyHeaderPolicy::default();
        assert!(policy.forbidden("https://x.com/foo"));
        assert!(policy.forbidden("https://twitter.com/foo"));
        assert!(policy.forbidden("https://mobile.x.com/foo"));
        assert!(policy.forbidden("https://sub.twitter.com/foo"));
        assert!(!policy.forbidden("https://site.example/foo"));
        assert!(!policy.forbidden(""));
        let cleaned = policy.sanitize_custom_headers(vec![
            ("Referer".to_string(), "https://x.com/foo".to_string()),
            ("Origin".to_string(), "https://twitter.com".to_string()),
            ("Cookie".to_string(), "sid=ok".to_string()),
            ("X-Test".to_string(), "see https://x.com".to_string()),
            ("User-Agent".to_string(), "Custom/1.0".to_string()),
            ("Host".to_string(), "evil.example".to_string()),
            ("Referer2".to_string(), "https://site.example/page".to_string()),
            ("Bad\r\nName".to_string(), "value".to_string()),
        ]);
        assert!(!cleaned.contains_key("referer"));
        assert!(!cleaned.contains_key("origin"));
        assert!(!cleaned.contains_key("x-test"));
        assert!(!cleaned.contains_key("host"));
        assert_eq!(cleaned.get("cookie").map(String::as_str), Some("sid=ok"));
        assert_eq!(cleaned.get("user-agent").map(String::as_str), Some("Custom/1.0"));
        assert_eq!(
            cleaned.get("referer2").map(String::as_str),
            Some("https://site.example/page")
        );
    }

    #[test]
    fn upstream_headers_apply_default_ua_and_range() {
        let policy = ProxyHeaderPolicy::default();
        let route = policy.sanitize_custom_headers(vec![(
            "Referer".to_string(),
            "https://site.example/page".to_string(),
        )]);
        let headers = policy.upstream_headers(&route, Some("bytes=10-19"));
        assert_eq!(
            headers.get("user-agent").map(String::as_str),
            Some(ProxyHeaderPolicy::DEFAULT_USER_AGENT)
        );
        assert_eq!(headers.get("range").map(String::as_str), Some("bytes=10-19"));
        assert_eq!(headers.get("accept-encoding").map(String::as_str), Some("identity"));
        let without = policy.upstream_headers(&route, Some("not-a-range"));
        assert!(!without.contains_key("range"));
    }
}
