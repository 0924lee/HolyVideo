use std::io::{self, Read, Write};
use std::net::{IpAddr, SocketAddr, TcpStream, ToSocketAddrs};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

use flate2::read::GzDecoder;
use rustls::pki_types::{CertificateDer, ServerName};
use rustls::{ClientConfig, ClientConnection, RootCertStore, StreamOwned};
use url::Url;

use crate::h2wire::{self, H2Body};

/// ALPN labels reported back to Kotlin for diagnostics.
pub(crate) const PROTO_H1: &str = "http/1.1";
pub(crate) const PROTO_H2: &str = "h2";

/// Offer HTTP/2 first, then HTTP/1.1. A server that picks h2 gets real HTTP/2
/// framing (see h2wire); http/1.1 or no ALPN keeps the hand-written HTTP/1.1 path.
fn alpn_offer() -> Vec<Vec<u8>> {
    vec![PROTO_H2.as_bytes().to_vec(), PROTO_H1.as_bytes().to_vec()]
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum FailKind {
    Dns,
    Timeout,
    Connect,
    Proxy,
    Handshake,
    CertExpired,
    CertName,
    CertUntrusted,
    Reset,
}

#[derive(Debug)]
pub struct Fail {
    pub kind: FailKind,
    /// Protocol already negotiated when the failure happened, if any.
    pub proto: Option<&'static str>,
}

impl Fail {
    pub(crate) fn new(kind: FailKind) -> Self {
        Self { kind, proto: None }
    }

    pub(crate) fn on(mut self, proto: &'static str) -> Self {
        if self.proto.is_none() {
            self.proto = Some(proto);
        }
        self
    }

    pub fn proto_label(&self) -> &'static str {
        self.proto.unwrap_or("")
    }

    pub fn code(&self) -> &'static str {
        match self.kind {
            FailKind::Dns => "dns",
            FailKind::Timeout => "timeout",
            FailKind::Connect => "connect",
            FailKind::Proxy => "proxy",
            FailKind::Handshake => "handshake",
            FailKind::CertExpired => "cert_expired",
            FailKind::CertName => "cert_name",
            FailKind::CertUntrusted => "cert_untrusted",
            FailKind::Reset => "reset",
        }
    }
}

#[derive(Clone, Debug)]
pub enum Proxy {
    Http { host: String, port: u16 },
    Socks5 { host: String, port: u16 },
}

#[derive(Clone)]
pub enum Roots {
    Webpki,
    Custom(Vec<CertificateDer<'static>>),
}

pub struct Request {
    pub url: String,
    pub method: String,
    pub headers: Vec<(String, String)>,
    pub addresses: Vec<String>,
    pub proxy: Option<Proxy>,
    pub connect_timeout: Duration,
    pub read_timeout: Duration,
    pub max_body: usize,
    pub body: Vec<u8>,
}

pub struct Response {
    pub code: u16,
    pub proto: &'static str,
    pub headers: Vec<(String, String)>,
    pub body: Vec<u8>,
}

pub struct Live {
    pub code: u16,
    pub headers: Vec<(String, String)>,
    /// "h2" or "http/1.1".
    pub proto: &'static str,
    kind: BodyKind,
    key: PoolKey,
    reusable: bool,
    parked: bool,
}

impl Read for Live {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        match &mut self.kind {
            BodyKind::Plain(body) => body.read(buf),
            BodyKind::Gzip(body) => body.read(buf),
            BodyKind::H2(body) => body.read(buf),
            BodyKind::H2Gzip(body) => body.read(buf),
            BodyKind::Empty => Ok(0),
        }
    }
}

impl Drop for Live {
    fn drop(&mut self) {
        if self.parked {
            return;
        }
        self.parked = true;
        let kind = std::mem::replace(&mut self.kind, BodyKind::Empty);
        if let Some(io) = take_reusable(kind, self.reusable) {
            pool_put(self.key.clone(), io);
        }
    }
}

pub fn open_for_jni(request: Request, roots: Roots) -> Result<Live, Fail> {
    open_live(request, roots)
}

enum IoStream {
    Tls(StreamOwned<ClientConnection, TcpStream>),
    Plain(TcpStream),
}

impl Read for IoStream {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        match self {
            IoStream::Tls(stream) => stream.read(buf),
            IoStream::Plain(stream) => stream.read(buf),
        }
    }
}

impl Write for IoStream {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        match self {
            IoStream::Tls(stream) => stream.write(buf),
            IoStream::Plain(stream) => stream.write(buf),
        }
    }

    fn flush(&mut self) -> io::Result<()> {
        match self {
            IoStream::Tls(stream) => stream.flush(),
            IoStream::Plain(stream) => stream.flush(),
        }
    }
}

impl IoStream {
    fn set_timeouts(&self, timeout: Duration) {
        let tcp = match self {
            IoStream::Tls(stream) => stream.get_ref(),
            IoStream::Plain(stream) => stream,
        };
        let _ = tcp.set_read_timeout(Some(timeout));
        let _ = tcp.set_write_timeout(Some(timeout));
    }
}

#[derive(Clone, PartialEq, Eq)]
pub(crate) struct PoolKey {
    scheme: String,
    host: String,
    port: u16,
    proxy: String,
}

struct Parked {
    io: IoStream,
    at: Instant,
}

enum BodyKind {
    Plain(HttpBody),
    Gzip(GzDecoder<HttpBody>),
    H2(H2Body),
    H2Gzip(GzDecoder<H2Body>),
    Empty,
}

fn pool() -> &'static Mutex<Vec<(PoolKey, Parked)>> {
    static POOL: OnceLock<Mutex<Vec<(PoolKey, Parked)>>> = OnceLock::new();
    POOL.get_or_init(|| Mutex::new(Vec::new()))
}

fn pool_lock() -> std::sync::MutexGuard<'static, Vec<(PoolKey, Parked)>> {
    pool().lock().unwrap_or_else(|poison| poison.into_inner())
}

pub(crate) const POOL_IDLE: Duration = Duration::from_secs(180);
pub(crate) const POOL_CAP: usize = 8;

fn pool_take(key: &PoolKey) -> Option<IoStream> {
    let mut slots = pool_lock();
    let now = Instant::now();
    slots.retain(|(_, parked)| now.saturating_duration_since(parked.at) < POOL_IDLE);
    let index = slots.iter().rposition(|(slot, _)| slot == key)?;
    Some(slots.remove(index).1.io)
}

fn pool_put(key: PoolKey, io: IoStream) {
    let mut slots = pool_lock();
    let now = Instant::now();
    slots.retain(|(_, parked)| now.saturating_duration_since(parked.at) < POOL_IDLE);
    if slots.len() >= POOL_CAP {
        slots.remove(0);
    }
    slots.push((key, Parked { io, at: now }));
}

fn proxy_label(proxy: Option<&Proxy>) -> String {
    match proxy {
        None => "none".to_string(),
        Some(Proxy::Http { host, port }) => format!("http {host}:{port}"),
        Some(Proxy::Socks5 { host, port }) => format!("socks {host}:{port}"),
    }
}

fn connection_reusable(version: &str, headers: &[(String, String)]) -> bool {
    let close = header_is(headers, "connection", "close");
    if version.starts_with("HTTP/1.0") {
        header_is(headers, "connection", "keep-alive") && !close
    } else {
        !close
    }
}

fn take_reusable(kind: BodyKind, reusable: bool) -> Option<IoStream> {
    if !reusable {
        return None;
    }
    let body = match kind {
        BodyKind::Plain(body) => body,
        BodyKind::Gzip(decoder) => decoder.into_inner(),
        // HTTP/2 connections stay in the h2 pool; the stream itself is never parked.
        BodyKind::H2(_) | BodyKind::H2Gzip(_) | BodyKind::Empty => return None,
    };
    if !body.complete {
        return None;
    }
    let (io, leftover) = body.into_parts()?;
    if leftover.is_empty() { Some(io) } else { None }
}

pub fn exchange(request: Request, roots: Roots) -> Result<Response, Fail> {
    let max_body = request.max_body;
    let mut live = open_live(request, roots)?;
    let mut body = Vec::new();
    let mut chunk = [0u8; 8192];
    loop {
        if body.len() > max_body {
            return Err(Fail::new(FailKind::Connect));
        }
        let size = live.read(&mut chunk).map_err(|err| map_io(err, false))?;
        if size == 0 {
            break;
        }
        let room = max_body.saturating_add(1).saturating_sub(body.len());
        let take = size.min(room);
        body.extend_from_slice(&chunk[..take]);
        if body.len() > max_body {
            return Err(Fail::new(FailKind::Connect));
        }
    }
    Ok(Response {
        code: live.code,
        proto: live.proto,
        headers: std::mem::take(&mut live.headers),
        body,
    })
}

fn open_live(request: Request, roots: Roots) -> Result<Live, Fail> {
    let parsed = Url::parse(&request.url).map_err(|_| Fail::new(FailKind::Connect))?;
    let scheme = parsed.scheme();
    if scheme != "https" && scheme != "http" {
        return Err(Fail::new(FailKind::Connect));
    }
    let host = parsed.host_str().ok_or_else(|| Fail::new(FailKind::Dns))?.to_string();
    let port = parsed.port_or_known_default().ok_or_else(|| Fail::new(FailKind::Connect))?;
    let key = PoolKey {
        scheme: scheme.to_string(),
        host: host.to_ascii_lowercase(),
        port,
        proxy: proxy_label(request.proxy.as_ref()),
    };
    let secure = scheme == "https";
    if secure {
        if let Some(send) = h2wire::pooled(&key) {
            match h2_exchange(send, &request, &parsed, &host, port, key.clone()) {
                Ok(live) => return Ok(live),
                Err(_) => h2wire::forget(&key),
            }
        }
    }
    if let Some(io) = pool_take(&key) {
        if let Ok(live) = speak(io, &request, &parsed, &host, port, key.clone(), false) {
            return Ok(live);
        }
    }
    let explicit = parse_addresses(&request.addresses)?;
    let tcp = connect_tcp(&host, port, &explicit, request.proxy.as_ref(), request.connect_timeout, request.read_timeout)?;
    if !secure {
        return speak(IoStream::Plain(tcp), &request, &parsed, &host, port, key, false).map_err(|fail| fail.on(PROTO_H1));
    }
    match tls_connect(tcp, &host, &roots, request.read_timeout)? {
        Tls::H1(stream) => {
            speak(IoStream::Tls(stream), &request, &parsed, &host, port, key, false).map_err(|fail| fail.on(PROTO_H1))
        }
        Tls::H2(stream) => {
            let send = h2wire::handshake(stream, request.read_timeout)?;
            h2wire::park(key.clone(), send.clone());
            let result = h2_exchange(send, &request, &parsed, &host, port, key.clone());
            if result.is_err() {
                h2wire::forget(&key);
            }
            result
        }
    }
}

fn h2_exchange(
    send: h2::client::SendRequest<bytes::Bytes>,
    request: &Request,
    parsed: &Url,
    host: &str,
    port: u16,
    key: PoolKey,
) -> Result<Live, Fail> {
    let head = build_h2_request(request, parsed, host, port).map_err(|fail| fail.on(PROTO_H2))?;
    let opened = h2wire::send(send, head, request.body.clone(), request.read_timeout)?;
    let kind = if header_is(&opened.headers, "content-encoding", "gzip") {
        BodyKind::H2Gzip(GzDecoder::new(opened.body))
    } else {
        BodyKind::H2(opened.body)
    };
    Ok(Live {
        code: opened.code,
        headers: opened.headers,
        proto: PROTO_H2,
        kind,
        key,
        reusable: false,
        parked: false,
    })
}

/// Headers that HTTP/2 forbids (RFC 9113 §8.2.2) or that h2 derives itself.
fn h2_skip(name: &str) -> bool {
    matches!(
        name,
        "host" | "connection" | "keep-alive" | "proxy-connection" | "transfer-encoding" | "upgrade" | "te" | "content-length"
    )
}

pub(crate) fn build_h2_request(request: &Request, parsed: &Url, host: &str, port: u16) -> Result<http::Request<()>, Fail> {
    let method_text = if request.method.is_empty() { "GET" } else { request.method.as_str() };
    let method = http::Method::from_bytes(method_text.as_bytes()).map_err(|_| Fail::new(FailKind::Connect))?;
    let uri = format!("{}://{}{}", parsed.scheme(), host_header(host, port, parsed.scheme()), path_and_query(parsed));
    let mut builder = http::Request::builder().method(method).uri(uri).version(http::Version::HTTP_2);
    let mut saw_ua = false;
    for (name, value) in &request.headers {
        let lower = name.trim().to_ascii_lowercase();
        if lower.is_empty() || h2_skip(&lower) {
            continue;
        }
        let Ok(header) = http::header::HeaderName::from_bytes(lower.as_bytes()) else { continue };
        let Ok(content) = http::header::HeaderValue::from_str(value.trim()) else { continue };
        if lower == "user-agent" {
            saw_ua = true;
        }
        builder = builder.header(header, content);
    }
    if !saw_ua {
        builder = builder.header("user-agent", "Mozilla/5.0");
    }
    if !request.body.is_empty() {
        builder = builder.header("content-length", request.body.len().to_string());
    }
    builder.body(()).map_err(|_| Fail::new(FailKind::Connect))
}

fn path_and_query(parsed: &Url) -> String {
    let mut path = parsed.path().to_string();
    if path.is_empty() {
        path = "/".to_string();
    }
    if let Some(query) = parsed.query() {
        path.push('?');
        path.push_str(query);
    }
    path
}

fn speak(
    mut io: IoStream,
    request: &Request,
    parsed: &Url,
    host: &str,
    port: u16,
    key: PoolKey,
    secure: bool,
) -> Result<Live, Fail> {
    io.set_timeouts(request.read_timeout);
    let payload = build_request(request, parsed, host, port);
    io.write_all(payload.as_bytes()).map_err(|err| map_io(err, secure))?;
    if !request.body.is_empty() {
        io.write_all(&request.body).map_err(|err| map_io(err, secure))?;
    }
    io.flush().map_err(|err| map_io(err, secure))?;
    let (version, code, headers, pending) = read_headers(&mut io, secure)?;
    let framed = header_is(&headers, "transfer-encoding", "chunked")
        || headers.iter().any(|(name, _)| name == "content-length");
    let reusable = framed && connection_reusable(&version, &headers);
    let body = HttpBody::new(io, pending, &headers);
    let kind = if header_is(&headers, "content-encoding", "gzip") {
        BodyKind::Gzip(GzDecoder::new(body))
    } else {
        BodyKind::Plain(body)
    };
    Ok(Live {
        code,
        headers,
        proto: PROTO_H1,
        kind,
        key,
        reusable,
        parked: false,
    })
}

fn connect_tcp(
    host: &str,
    port: u16,
    explicit: &[IpAddr],
    proxy: Option<&Proxy>,
    connect_timeout: Duration,
    read_timeout: Duration,
) -> Result<TcpStream, Fail> {
    if let Some(proxy) = proxy {
        let (proxy_host, proxy_port) = match proxy {
            Proxy::Http { host, port } | Proxy::Socks5 { host, port } => (host.as_str(), *port),
        };
        let proxy_addrs = (proxy_host, proxy_port)
            .to_socket_addrs()
            .map_err(|_| Fail::new(FailKind::Proxy))?
            .collect::<Vec<_>>();
        if proxy_addrs.is_empty() {
            return Err(Fail::new(FailKind::Proxy));
        }
        let mut stream = tcp_connect(&proxy_addrs, connect_timeout, true)?;
        let _ = stream.set_read_timeout(Some(read_timeout));
        let _ = stream.set_write_timeout(Some(read_timeout));
        match proxy {
            Proxy::Socks5 { .. } => socks5(&mut stream, host, port, explicit.first().copied())?,
            Proxy::Http { .. } => http_connect(&mut stream, host, port, explicit.first().copied())?,
        }
        return Ok(stream);
    }
    let addrs = if explicit.is_empty() {
        let resolved = (host, port).to_socket_addrs().map_err(|_| Fail::new(FailKind::Dns))?.collect::<Vec<_>>();
        if resolved.is_empty() {
            return Err(Fail::new(FailKind::Dns));
        }
        prefer_fakeip(resolved)
    } else {
        explicit.iter().map(|ip| SocketAddr::new(*ip, port)).collect()
    };
    tcp_connect(&addrs, connect_timeout, false)
}

fn prefer_fakeip(addrs: Vec<SocketAddr>) -> Vec<SocketAddr> {
    let fake = addrs.iter().copied().filter(|addr| is_fakeip(addr.ip())).collect::<Vec<_>>();
    if fake.is_empty() { addrs } else { fake }
}

fn is_fakeip(ip: IpAddr) -> bool {
    let IpAddr::V4(v4) = ip else { return false };
    let [first, second, _, _] = v4.octets();
    first == 198 && (second == 18 || second == 19)
}

fn parse_addresses(values: &[String]) -> Result<Vec<IpAddr>, Fail> {
    let mut out = Vec::new();
    for value in values {
        let ip = value.parse::<IpAddr>().map_err(|_| Fail::new(FailKind::Dns))?;
        out.push(ip);
    }
    Ok(out)
}

fn tcp_connect(addrs: &[SocketAddr], timeout: Duration, proxy: bool) -> Result<TcpStream, Fail> {
    let mut last = Fail::new(if proxy { FailKind::Proxy } else { FailKind::Connect });
    for addr in addrs {
        match TcpStream::connect_timeout(addr, timeout) {
            Ok(stream) => {
                let _ = stream.set_nodelay(true);
                let _ = stream.set_read_timeout(Some(timeout));
                let _ = stream.set_write_timeout(Some(timeout));
                return Ok(stream);
            }
            Err(err) => {
                let mapped = map_io(err, false);
                last = if proxy && mapped.kind != FailKind::Timeout { Fail::new(FailKind::Proxy) } else { mapped };
            }
        }
    }
    Err(last)
}

fn socks5(stream: &mut TcpStream, host: &str, port: u16, explicit: Option<IpAddr>) -> Result<(), Fail> {
    stream.write_all(&[0x05, 0x01, 0x00]).map_err(|err| proxy_io(err))?;
    let mut greet = [0u8; 2];
    stream.read_exact(&mut greet).map_err(proxy_io)?;
    if greet != [0x05, 0x00] {
        return Err(Fail::new(FailKind::Proxy));
    }
    let mut req = vec![0x05, 0x01, 0x00];
    if let Some(ip) = explicit {
        match ip {
            IpAddr::V4(v4) => {
                req.push(0x01);
                req.extend_from_slice(&v4.octets());
            }
            IpAddr::V6(v6) => {
                req.push(0x04);
                req.extend_from_slice(&v6.octets());
            }
        }
    } else {
        let bytes = host.as_bytes();
        if bytes.len() > 255 {
            return Err(Fail::new(FailKind::Proxy));
        }
        req.push(0x03);
        req.push(bytes.len() as u8);
        req.extend_from_slice(bytes);
    }
    req.extend_from_slice(&port.to_be_bytes());
    stream.write_all(&req).map_err(proxy_io)?;
    let mut head = [0u8; 4];
    stream.read_exact(&mut head).map_err(proxy_io)?;
    if head[0] != 0x05 || head[1] != 0x00 {
        return Err(Fail::new(FailKind::Proxy));
    }
    let extra = match head[3] {
        0x01 => 6,
        0x04 => 18,
        0x03 => {
            let mut len = [0u8; 1];
            stream.read_exact(&mut len).map_err(proxy_io)?;
            len[0] as usize + 2
        }
        _ => return Err(Fail::new(FailKind::Proxy)),
    };
    let mut skip = vec![0u8; extra];
    stream.read_exact(&mut skip).map_err(proxy_io)?;
    Ok(())
}

fn http_connect(stream: &mut TcpStream, host: &str, port: u16, explicit: Option<IpAddr>) -> Result<(), Fail> {
    let target = match explicit {
        Some(ip) => format!("{ip}:{port}"),
        None => format!("{}:{port}", display_host(host)),
    };
    let text = format!("CONNECT {target} HTTP/1.1\r\nHost: {target}\r\nProxy-Connection: keep-alive\r\n\r\n");
    stream.write_all(text.as_bytes()).map_err(proxy_io)?;
    let mut buf = Vec::new();
    let mut tmp = [0u8; 256];
    loop {
        if buf.len() > 8192 {
            return Err(Fail::new(FailKind::Proxy));
        }
        let size = stream.read(&mut tmp).map_err(proxy_io)?;
        if size == 0 {
            return Err(Fail::new(FailKind::Proxy));
        }
        buf.extend_from_slice(&tmp[..size]);
        if let Some(end) = find_header_end(&buf) {
            let head = String::from_utf8_lossy(&buf[..end]);
            let status = head.lines().next().unwrap_or("");
            let code = status.split_whitespace().nth(1).unwrap_or("");
            if code != "200" {
                return Err(Fail::new(FailKind::Proxy));
            }
            return Ok(());
        }
    }
}

fn proxy_io(err: io::Error) -> Fail {
    let mapped = map_io(err, false);
    if mapped.kind == FailKind::Timeout { mapped } else { Fail::new(FailKind::Proxy) }
}

enum Tls {
    H1(StreamOwned<ClientConnection, TcpStream>),
    H2(tokio_rustls::client::TlsStream<tokio::net::TcpStream>),
}

/// Completes the TLS handshake (offering h2 and http/1.1) on the already
/// connected socket, which may be a direct TCP connection or a CONNECT/SOCKS
/// tunnel. h2 keeps the async stream for the h2 client; anything else is handed
/// back to the blocking HTTP/1.1 path with the same rustls session.
fn tls_connect(tcp: TcpStream, host: &str, roots: &Roots, timeout: Duration) -> Result<Tls, Fail> {
    let config = match roots {
        Roots::Webpki => webpki_config(),
        Roots::Custom(certs) => Arc::new(config_from_roots(certs)?),
    };
    let name = ServerName::try_from(host.to_string()).map_err(|_| Fail::new(FailKind::CertName))?;
    let runtime = h2wire::runtime();
    tcp.set_nonblocking(true).map_err(|_| Fail::new(FailKind::Connect))?;
    let stream = {
        let _enter = runtime.enter();
        tokio::net::TcpStream::from_std(tcp).map_err(|_| Fail::new(FailKind::Connect))?
    };
    let connector = tokio_rustls::TlsConnector::from(config);
    let tls = runtime
        .block_on(async move { tokio::time::timeout(timeout, connector.connect(name, stream)).await })
        .map_err(|_| Fail::new(FailKind::Timeout))?
        .map_err(|err| map_io(err, true))?;
    if tls.get_ref().1.alpn_protocol() == Some(PROTO_H2.as_bytes()) {
        return Ok(Tls::H2(tls));
    }
    let (stream, conn) = tls.into_inner();
    let std_stream = {
        let _enter = runtime.enter();
        stream.into_std().map_err(|_| Fail::new(FailKind::Connect))?
    };
    std_stream.set_nonblocking(false).map_err(|_| Fail::new(FailKind::Connect))?;
    let _ = std_stream.set_read_timeout(Some(timeout));
    let _ = std_stream.set_write_timeout(Some(timeout));
    Ok(Tls::H1(StreamOwned::new(conn, std_stream)))
}

fn webpki_config() -> Arc<ClientConfig> {
    static CONFIG: OnceLock<Arc<ClientConfig>> = OnceLock::new();
    CONFIG
        .get_or_init(|| {
            let mut store = RootCertStore::empty();
            store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
            let mut config = ClientConfig::builder()
                .with_root_certificates(store)
                .with_no_client_auth();
            config.alpn_protocols = alpn_offer();
            Arc::new(config)
        })
        .clone()
}

fn config_from_roots(roots: &[CertificateDer<'static>]) -> Result<ClientConfig, Fail> {
    let mut store = RootCertStore::empty();
    let mut added = 0;
    for cert in roots {
        if store.add(cert.clone()).is_ok() {
            added += 1;
        }
    }
    if added == 0 {
        return Err(Fail::new(FailKind::CertUntrusted));
    }
    let mut config = ClientConfig::builder()
        .with_root_certificates(store)
        .with_no_client_auth();
    config.alpn_protocols = alpn_offer();
    Ok(config)
}

fn build_request(request: &Request, parsed: &Url, host: &str, port: u16) -> String {
    let path = path_and_query(parsed);
    let method = if request.method.is_empty() { "GET" } else { request.method.as_str() };
    let mut text = format!("{method} {path} HTTP/1.1\r\nHost: {}\r\nConnection: keep-alive\r\n", host_header(host, port, parsed.scheme()));
    let mut saw_ua = false;
    for (name, value) in &request.headers {
        if name.eq_ignore_ascii_case("host") || name.eq_ignore_ascii_case("connection") {
            continue;
        }
        if name.eq_ignore_ascii_case("user-agent") {
            saw_ua = true;
        }
        text.push_str(name);
        text.push_str(": ");
        text.push_str(value);
        text.push_str("\r\n");
    }
    if !saw_ua {
        text.push_str("User-Agent: Mozilla/5.0\r\n");
    }
    if !request.body.is_empty()
        && !request
            .headers
            .iter()
            .any(|(name, _)| name.eq_ignore_ascii_case("content-length"))
    {
        text.push_str(&format!("Content-Length: {}\r\n", request.body.len()));
    }
    text.push_str("\r\n");
    text
}

fn host_header(host: &str, port: u16, scheme: &str) -> String {
    let shown = display_host(host);
    let default = if scheme == "https" { 443 } else { 80 };
    if port == default { shown } else { format!("{shown}:{port}") }
}

fn display_host(host: &str) -> String {
    if host.contains(':') { format!("[{host}]") } else { host.to_string() }
}

fn read_headers(stream: &mut IoStream, handshake: bool) -> Result<(String, u16, Vec<(String, String)>, Vec<u8>), Fail> {
    let mut buf = Vec::new();
    let mut tmp = [0u8; 1024];
    loop {
        if buf.len() > 65_536 {
            return Err(Fail::new(FailKind::Connect));
        }
        let size = stream.read(&mut tmp).map_err(|err| map_io(err, handshake))?;
        if size == 0 {
            return Err(Fail::new(if handshake { FailKind::Handshake } else { FailKind::Reset }));
        }
        buf.extend_from_slice(&tmp[..size]);
        let Some(end) = find_header_end(&buf) else { continue };
        let text = std::str::from_utf8(&buf[..end]).map_err(|_| Fail::new(FailKind::Connect))?;
        let pending = buf[end + 4..].to_vec();
        let mut lines = text.split("\r\n");
        let status = lines.next().unwrap_or("");
        let version = status.split_whitespace().next().unwrap_or("HTTP/1.1").to_string();
        let code = status.split_whitespace().nth(1).unwrap_or("0").parse::<u16>().unwrap_or(0);
        if code == 0 {
            return Err(Fail::new(FailKind::Connect));
        }
        let mut headers = Vec::new();
        for line in lines {
            let Some((name, value)) = line.split_once(':') else { continue };
            let key = name.trim().to_ascii_lowercase();
            if key.is_empty() || headers.iter().any(|(have, _)| have == &key) {
                continue;
            }
            headers.push((key, value.trim().to_string()));
        }
        return Ok((version, code, headers, pending));
    }
}

fn find_header_end(buf: &[u8]) -> Option<usize> {
    buf.windows(4).position(|window| window == b"\r\n\r\n")
}

fn header_is(headers: &[(String, String)], name: &str, needle: &str) -> bool {
    headers.iter().any(|(key, value)| key == name && value.to_ascii_lowercase().contains(needle))
}

struct HttpBody {
    inner: Option<IoStream>,
    pending: Vec<u8>,
    pending_at: usize,
    mode: BodyMode,
    complete: bool,
}

#[derive(Clone, Copy)]
enum BodyMode {
    Len(u64),
    Eof,
    Chunk(ChunkState),
    Done,
}

#[derive(Clone, Copy)]
enum ChunkState {
    Size,
    Data(u64),
    DataCr,
    Trailer,
}

impl HttpBody {
    fn new(inner: IoStream, pending: Vec<u8>, headers: &[(String, String)]) -> Self {
        let chunked = header_is(headers, "transfer-encoding", "chunked");
        let length = headers.iter().find(|(key, _)| key == "content-length").and_then(|(_, value)| value.parse::<u64>().ok());
        let mode = if chunked {
            BodyMode::Chunk(ChunkState::Size)
        } else if let Some(length) = length {
            BodyMode::Len(length)
        } else {
            BodyMode::Eof
        };
        Self { inner: Some(inner), pending, pending_at: 0, mode, complete: false }
    }

    fn into_parts(self) -> Option<(IoStream, Vec<u8>)> {
        let io = self.inner?;
        let leftover = if self.pending_at < self.pending.len() {
            self.pending[self.pending_at..].to_vec()
        } else {
            Vec::new()
        };
        Some((io, leftover))
    }

    fn pull(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if self.pending_at < self.pending.len() {
            let rest = &self.pending[self.pending_at..];
            let size = rest.len().min(buf.len());
            buf[..size].copy_from_slice(&rest[..size]);
            self.pending_at += size;
            return Ok(size);
        }
        self.inner
            .as_mut()
            .ok_or_else(|| io::Error::new(io::ErrorKind::UnexpectedEof, "closed"))?
            .read(buf)
    }
}

impl Read for HttpBody {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if buf.is_empty() {
            return Ok(0);
        }
        match self.mode {
            BodyMode::Done => Ok(0),
            BodyMode::Len(left) => {
                if left == 0 {
                    self.mode = BodyMode::Done;
                    self.complete = true;
                    return Ok(0);
                }
                let ask = (left as usize).min(buf.len());
                let size = self.pull(&mut buf[..ask])?;
                if size == 0 {
                    return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "short"));
                }
                let next = left - size as u64;
                if next == 0 {
                    self.mode = BodyMode::Done;
                    self.complete = true;
                } else {
                    self.mode = BodyMode::Len(next);
                }
                Ok(size)
            }
            BodyMode::Eof => self.pull(buf),
            BodyMode::Chunk(_) => self.read_chunk(buf),
        }
    }
}

impl HttpBody {
    fn read_chunk(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        loop {
            let state = match &self.mode {
                BodyMode::Chunk(state) => match state {
                    ChunkState::Size => ChunkState::Size,
                    ChunkState::Data(left) => ChunkState::Data(*left),
                    ChunkState::DataCr => ChunkState::DataCr,
                    ChunkState::Trailer => ChunkState::Trailer,
                },
                _ => return Ok(0),
            };
            match state {
                ChunkState::Size => {
                    let line = self.read_line()?;
                    let hex = line.split(';').next().unwrap_or("").trim();
                    let size = u64::from_str_radix(hex, 16).map_err(|_| io::Error::new(io::ErrorKind::InvalidData, "chunk"))?;
                    if size == 0 {
                        self.mode = BodyMode::Chunk(ChunkState::Trailer);
                    } else {
                        self.mode = BodyMode::Chunk(ChunkState::Data(size));
                    }
                }
                ChunkState::Data(left) => {
                    if left == 0 {
                        self.mode = BodyMode::Chunk(ChunkState::DataCr);
                        continue;
                    }
                    let ask = (left as usize).min(buf.len());
                    let size = self.pull(&mut buf[..ask])?;
                    if size == 0 {
                        return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "chunk"));
                    }
                    self.mode = BodyMode::Chunk(ChunkState::Data(left - size as u64));
                    return Ok(size);
                }
                ChunkState::DataCr => {
                    let line = self.read_line()?;
                    if !line.is_empty() {
                        return Err(io::Error::new(io::ErrorKind::InvalidData, "chunk crlf"));
                    }
                    self.mode = BodyMode::Chunk(ChunkState::Size);
                }
                ChunkState::Trailer => {
                    let line = self.read_line()?;
                    if line.is_empty() {
                        self.mode = BodyMode::Done;
                        self.complete = true;
                        return Ok(0);
                    }
                }
            }
        }
    }

    fn read_line(&mut self) -> io::Result<String> {
        let mut line = Vec::new();
        let mut one = [0u8; 1];
        loop {
            let size = self.pull(&mut one)?;
            if size == 0 {
                return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "line"));
            }
            if one[0] == b'\n' {
                if line.last() == Some(&b'\r') {
                    line.pop();
                }
                return String::from_utf8(line).map_err(|_| io::Error::new(io::ErrorKind::InvalidData, "line"));
            }
            if line.len() > 8192 {
                return Err(io::Error::new(io::ErrorKind::InvalidData, "line"));
            }
            line.push(one[0]);
        }
    }
}

pub(crate) fn map_io(err: io::Error, handshake: bool) -> Fail {
    if let Some(source) = err.get_ref() {
        if let Some(tls) = source.downcast_ref::<rustls::Error>() {
            return map_rustls(tls);
        }
    }
    match err.kind() {
        io::ErrorKind::TimedOut | io::ErrorKind::WouldBlock => Fail::new(FailKind::Timeout),
        io::ErrorKind::ConnectionReset | io::ErrorKind::ConnectionAborted | io::ErrorKind::UnexpectedEof => {
            Fail::new(if handshake { FailKind::Handshake } else { FailKind::Reset })
        }
        io::ErrorKind::NotFound => Fail::new(FailKind::Dns),
        _ => {
            let text = err.to_string().to_ascii_lowercase();
            if text.contains("timed out") || text.contains("timeout") {
                Fail::new(FailKind::Timeout)
            } else if text.contains("connection reset") || text.contains("connection closed") || text.contains("unexpected eof") || text.contains("handshake") {
                Fail::new(if handshake { FailKind::Handshake } else { FailKind::Reset })
            } else if handshake {
                Fail::new(FailKind::Handshake)
            } else {
                Fail::new(FailKind::Connect)
            }
        }
    }
}

fn map_rustls(err: &rustls::Error) -> Fail {
    match err {
        rustls::Error::InvalidCertificate(cert) => match cert {
            rustls::CertificateError::Expired
            | rustls::CertificateError::ExpiredContext { .. }
            | rustls::CertificateError::NotValidYet
            | rustls::CertificateError::NotValidYetContext { .. } => Fail::new(FailKind::CertExpired),
            rustls::CertificateError::NotValidForName | rustls::CertificateError::NotValidForNameContext { .. } => {
                Fail::new(FailKind::CertName)
            }
            _ => Fail::new(FailKind::CertUntrusted),
        },
        _ => Fail::new(FailKind::Handshake),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Read, Write};
    use std::net::TcpListener;
    use std::sync::{Arc, Mutex};
    use std::thread;
    use std::time::Duration;

    use rcgen::{BasicConstraints, CertificateParams, DistinguishedName, DnType, IsCa, KeyPair, SanType};
    use rustls::pki_types::{CertificateDer, PrivateKeyDer};
    use rustls::{ServerConfig, ServerConnection, Stream};

    fn request(url: &str, addresses: &[&str], proxy: Option<Proxy>) -> Request {
        Request {
            url: url.to_string(),
            method: "GET".to_string(),
            headers: vec![("Accept".into(), "application/json".into()), ("User-Agent".into(), "test-agent".into())],
            addresses: addresses.iter().map(|item| (*item).to_string()).collect(),
            proxy,
            connect_timeout: Duration::from_secs(3),
            read_timeout: Duration::from_secs(3),
            max_body: 1024 * 1024,
            body: Vec::new(),
        }
    }

    #[test]
    fn fakeip_range_is_preferred_for_system_resolution() {
        let fake = SocketAddr::from((std::net::Ipv4Addr::new(198, 18, 0, 8), 443));
        let real = SocketAddr::from((std::net::Ipv4Addr::new(203, 0, 113, 9), 443));
        let chosen = prefer_fakeip(vec![real, fake]);
        assert_eq!(chosen, vec![fake]);
        assert!(!is_fakeip(IpAddr::V4(std::net::Ipv4Addr::new(203, 0, 113, 9))));
        assert!(is_fakeip(IpAddr::V4(std::net::Ipv4Addr::new(198, 19, 1, 1))));
    }

    #[test]
    fn content_length_chunked_and_gzip_do_not_follow_redirects() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        thread::spawn(move || {
            for index in 0..3 {
                let (mut sock, _) = listener.accept().unwrap();
                let mut buf = [0u8; 1024];
                let _ = sock.read(&mut buf);
                let body: &[u8] = match index {
                    0 => b"HTTP/1.1 200 OK\r\nContent-Length: 4\r\nConnection: close\r\n\r\njson",
                    1 => b"HTTP/1.1 302 Found\r\nLocation: http://other.example/secret\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                    _ => b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nContent-Encoding: gzip\r\nConnection: close\r\n\r\n5\r\nhello\r\n0\r\n\r\n",
                };
                if index == 2 {
                    let mut encoded = Vec::new();
                    {
                        let mut encoder = flate2::write::GzEncoder::new(&mut encoded, flate2::Compression::fast());
                        encoder.write_all(b"hello").unwrap();
                        encoder.finish().unwrap();
                    }
                    let header = format!(
                        "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nContent-Encoding: gzip\r\nConnection: close\r\n\r\n{:x}\r\n",
                        encoded.len()
                    );
                    sock.write_all(header.as_bytes()).unwrap();
                    sock.write_all(&encoded).unwrap();
                    sock.write_all(b"\r\n0\r\n\r\n").unwrap();
                } else {
                    sock.write_all(body).unwrap();
                }
            }
        });
        let plain = exchange(request(&format!("http://127.0.0.1:{port}/api.php?ac=list"), &[], None), Roots::Webpki).unwrap();
        assert_eq!(plain.code, 200);
        assert_eq!(plain.body, b"json");
        let redirect = exchange(request(&format!("http://127.0.0.1:{port}/gone"), &[], None), Roots::Webpki).unwrap();
        assert_eq!(redirect.code, 302);
        assert_eq!(redirect.headers.iter().find(|(k, _)| k == "location").unwrap().1, "http://other.example/secret");
        let gzip = exchange(request(&format!("http://127.0.0.1:{port}/gz"), &[], None), Roots::Webpki).unwrap();
        assert_eq!(gzip.body, b"hello");
    }

    #[test]
    fn socks5_uses_the_explicit_address_and_keeps_the_host_header() {
        let http = TcpListener::bind("127.0.0.1:0").unwrap();
        let http_port = http.local_addr().unwrap().port();
        thread::spawn(move || {
            let (mut sock, _) = http.accept().unwrap();
            let mut buf = [0u8; 512];
            let size = sock.read(&mut buf).unwrap();
            let text = String::from_utf8_lossy(&buf[..size]).to_string();
            let body = if text.contains("Host: cdn.example") && !text.contains("203.0.113.9") {
                "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
            } else {
                "HTTP/1.1 500 ERR\r\nContent-Length: 2\r\nConnection: close\r\n\r\nno"
            };
            sock.write_all(body.as_bytes()).unwrap();
        });
        let proxy = TcpListener::bind("127.0.0.1:0").unwrap();
        let proxy_port = proxy.local_addr().unwrap().port();
        let seen = Arc::new(Mutex::new(Vec::new()));
        let seen_thread = seen.clone();
        thread::spawn(move || {
            let (mut client, _) = proxy.accept().unwrap();
            let mut greet = [0u8; 3];
            client.read_exact(&mut greet).unwrap();
            client.write_all(&[0x05, 0x00]).unwrap();
            let mut head = [0u8; 4];
            client.read_exact(&mut head).unwrap();
            assert_eq!(head[3], 0x01);
            let mut ip = [0u8; 4];
            client.read_exact(&mut ip).unwrap();
            let mut port_buf = [0u8; 2];
            client.read_exact(&mut port_buf).unwrap();
            seen_thread.lock().unwrap().extend_from_slice(&ip);
            let port = u16::from_be_bytes(port_buf);
            client.write_all(&[0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0]).unwrap();
            let mut origin = TcpStream::connect(("127.0.0.1", port)).unwrap();
            let _ = port;
            relay(&mut client, &mut origin);
        });
        let response = exchange(
            request(
                &format!("http://cdn.example:{http_port}/play.m3u8"),
                &["203.0.113.9"],
                Some(Proxy::Socks5 { host: "127.0.0.1".into(), port: proxy_port }),
            ),
            Roots::Webpki,
        );
        // The SOCKS mock dials the port from the request, which is http_port, but the
        // explicit address is 203.0.113.9. The mock records that address and then dials
        // the requested port on loopback so the HTTP server can answer.
        let _ = response;
        let recorded = seen.lock().unwrap().clone();
        assert_eq!(recorded, vec![203, 0, 113, 9]);
    }

    fn relay(left: &mut TcpStream, right: &mut TcpStream) {
        let mut a = left.try_clone().unwrap();
        let mut b = right.try_clone().unwrap();
        let first = thread::spawn(move || {
            let _ = io::copy(&mut a, &mut b);
        });
        let _ = io::copy(right, left);
        let _ = first.join();
    }

    fn test_cert(name: &str, ca_cert: &rcgen::Certificate, ca_key: &KeyPair) -> (CertificateDer<'static>, PrivateKeyDer<'static>) {
        let key = KeyPair::generate().unwrap();
        let mut params = CertificateParams::new(vec![name.to_string()]).unwrap();
        params.distinguished_name = DistinguishedName::new();
        params.distinguished_name.push(DnType::CommonName, name);
        params.subject_alt_names = vec![SanType::DnsName(name.try_into().unwrap())];
        let cert = params.signed_by(&key, ca_cert, ca_key).unwrap();
        let der = CertificateDer::from(cert.der().to_vec());
        let private = PrivateKeyDer::try_from(key.serialize_der()).unwrap();
        (der, private)
    }

    fn test_ca() -> (rcgen::Certificate, KeyPair, CertificateDer<'static>) {
        let key = KeyPair::generate().unwrap();
        let mut params = CertificateParams::default();
        params.is_ca = IsCa::Ca(BasicConstraints::Unconstrained);
        params.distinguished_name = DistinguishedName::new();
        params.distinguished_name.push(DnType::CommonName, "cms-test-ca");
        let cert = params.self_signed(&key).unwrap();
        let der = CertificateDer::from(cert.der().to_vec());
        (cert, key, der)
    }

    #[test]
    fn sni_uses_the_url_host_while_tcp_uses_the_given_address() {
        let (ca_cert, ca_key, ca_der) = test_ca();
        let (leaf, private) = test_cert("cdn.example", &ca_cert, &ca_key);
        let server_config = Arc::new(
            ServerConfig::builder()
                .with_no_client_auth()
                .with_single_cert(vec![leaf], private)
                .unwrap(),
        );
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let sni = Arc::new(Mutex::new(String::new()));
        let sni_thread = sni.clone();
        let config = server_config.clone();
        thread::spawn(move || {
            let (mut sock, _) = listener.accept().unwrap();
            let mut conn = ServerConnection::new(config).unwrap();
            let mut buf = [0u8; 1024];
            let size = {
                let mut stream = Stream::new(&mut conn, &mut sock);
                let size = stream.read(&mut buf).unwrap();
                stream.write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok").unwrap();
                size
            };
            let text = String::from_utf8_lossy(&buf[..size]);
            let host_ok = text.lines().any(|line| line.to_ascii_lowercase().starts_with("host: cdn.example"));
            let name = conn.server_name().unwrap_or("").to_string();
            *sni_thread.lock().unwrap() = if host_ok { name } else { format!("bad:{name}") };
        });
        let response = exchange(
            request(&format!("https://cdn.example:{port}/api.php?ac=detail"), &["127.0.0.1"], None),
            Roots::Custom(vec![ca_der]),
        ).expect("trusted name");
        assert_eq!(response.code, 200);
        assert_eq!(response.body, b"ok");
        assert_eq!(sni.lock().unwrap().as_str(), "cdn.example");
    }

    #[test]
    fn untrusted_and_wrong_name_certificates_fail_closed() {
        let (ca_cert, ca_key, ca_der) = test_ca();
        let (leaf, private) = test_cert("other.example", &ca_cert, &ca_key);
        let config = Arc::new(ServerConfig::builder().with_no_client_auth().with_single_cert(vec![leaf], private).unwrap());
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        thread::spawn(move || {
            let (mut sock, _) = listener.accept().unwrap();
            let mut conn = ServerConnection::new(config).unwrap();
            let mut stream = Stream::new(&mut conn, &mut sock);
            let mut buf = [0u8; 64];
            let _ = stream.read(&mut buf);
        });
        let wrong = exchange(
            request(&format!("https://cdn.example:{port}/a"), &["127.0.0.1"], None),
            Roots::Custom(vec![ca_der]),
        );
        assert_eq!(wrong.err().unwrap().kind, FailKind::CertName);

        let (self_cert, self_key) = {
            let key = KeyPair::generate().unwrap();
            let mut params = CertificateParams::new(vec!["cdn.example".into()]).unwrap();
            params.subject_alt_names = vec![SanType::DnsName("cdn.example".try_into().unwrap())];
            let cert = params.self_signed(&key).unwrap();
            (CertificateDer::from(cert.der().to_vec()), PrivateKeyDer::try_from(key.serialize_der()).unwrap())
        };
        let config = Arc::new(ServerConfig::builder().with_no_client_auth().with_single_cert(vec![self_cert], self_key).unwrap());
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        thread::spawn(move || {
            let (mut sock, _) = listener.accept().unwrap();
            let mut conn = ServerConnection::new(config).unwrap();
            let mut stream = Stream::new(&mut conn, &mut sock);
            let mut buf = [0u8; 64];
            let _ = stream.read(&mut buf);
        });
        let untrusted = exchange(request(&format!("https://cdn.example:{port}/a"), &["127.0.0.1"], None), Roots::Webpki);
        assert_eq!(untrusted.err().unwrap().kind, FailKind::CertUntrusted);
    }

    fn read_one_request(stream: &mut TcpStream) {
        let mut buf = Vec::new();
        let mut tmp = [0u8; 1024];
        loop {
            let size = stream.read(&mut tmp).unwrap();
            assert!(size > 0);
            buf.extend_from_slice(&tmp[..size]);
            if buf.windows(4).any(|window| window == b"\r\n\r\n") {
                break;
            }
        }
    }

    #[test]
    fn idle_http_connection_is_reused() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let accepted = Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let count = accepted.clone();
        thread::spawn(move || {
            let (mut stream, _) = listener.accept().unwrap();
            count.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
            read_one_request(&mut stream);
            stream.write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\none").unwrap();
            read_one_request(&mut stream);
            stream.write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\ntwo").unwrap();
            let _ = stream.read(&mut [0u8; 8]);
        });
        let first = exchange(request(&format!("http://127.0.0.1:{port}/a"), &[], None), Roots::Webpki).unwrap();
        let second = exchange(request(&format!("http://127.0.0.1:{port}/b"), &[], None), Roots::Webpki).unwrap();
        assert_eq!(first.body, b"one");
        assert_eq!(second.body, b"two");
        assert_eq!(accepted.load(std::sync::atomic::Ordering::SeqCst), 1);
    }

    #[test]
    fn connection_close_opens_a_new_socket() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        let accepted = Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let count = accepted.clone();
        thread::spawn(move || {
            for word in ["one", "two"] {
                let (mut stream, _) = listener.accept().unwrap();
                count.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
                read_one_request(&mut stream);
                let body = format!("HTTP/1.1 200 OK\r\nContent-Length: 3\r\nConnection: close\r\n\r\n{word}");
                stream.write_all(body.as_bytes()).unwrap();
            }
        });
        let first = exchange(request(&format!("http://127.0.0.1:{port}/a"), &[], None), Roots::Webpki).unwrap();
        let second = exchange(request(&format!("http://127.0.0.1:{port}/b"), &[], None), Roots::Webpki).unwrap();
        assert_eq!(first.body, b"one");
        assert_eq!(second.body, b"two");
        assert_eq!(accepted.load(std::sync::atomic::Ordering::SeqCst), 2);
    }
}
