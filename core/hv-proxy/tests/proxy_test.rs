use std::collections::BTreeMap;
use std::io::{Read, Write};
use std::net::{SocketAddr, TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

use hv_proxy::{ProxyConfig, ProxyHeaderPolicy, ProxyServer};

struct TestUpstream {
    addr: SocketAddr,
    captured: Arc<Mutex<Vec<BTreeMap<String, String>>>>,
    shutdown: Arc<AtomicBool>,
    thread: Option<JoinHandle<()>>,
}

impl TestUpstream {
    fn start(body: Vec<u8>, split_delay: Option<Duration>) -> Self {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        listener.set_nonblocking(true).unwrap();
        let captured = Arc::new(Mutex::new(Vec::new()));
        let shutdown = Arc::new(AtomicBool::new(false));
        let captured_loop = captured.clone();
        let shutdown_loop = shutdown.clone();
        let thread = std::thread::spawn(move || {
            while !shutdown_loop.load(Ordering::Relaxed) {
                match listener.accept() {
                    Ok((mut stream, _)) => {
                        // 测试用监听 socket 同样是非阻塞的；Windows 上 accept 的连接会继承
                        // 该模式，处理函数需要阻塞读写，因此显式切回阻塞。
                        stream.set_nonblocking(false).unwrap();
                        let captured = captured_loop.clone();
                        let body = body.clone();
                        std::thread::spawn(move || {
                            let _ = serve_upstream(&mut stream, &captured, &body, split_delay);
                        });
                    }
                    Err(error) if error.kind() == std::io::ErrorKind::WouldBlock => {
                        std::thread::sleep(Duration::from_millis(5));
                    }
                    Err(_) => break,
                }
            }
        });
        Self {
            addr,
            captured,
            shutdown,
            thread: Some(thread),
        }
    }

    fn url(&self, path: &str) -> String {
        format!("http://{}{}", self.addr, path)
    }

    fn last_request(&self) -> BTreeMap<String, String> {
        let guard = self.captured.lock().unwrap();
        guard.last().cloned().expect("no upstream request recorded")
    }
}

impl Drop for TestUpstream {
    fn drop(&mut self) {
        self.shutdown.store(true, Ordering::SeqCst);
        if let Some(thread) = self.thread.take() {
            let _ = thread.join();
        }
    }
}

fn serve_upstream(
    stream: &mut TcpStream,
    captured: &Arc<Mutex<Vec<BTreeMap<String, String>>>>,
    body: &[u8],
    split_delay: Option<Duration>,
) -> std::io::Result<()> {
    stream.set_read_timeout(Some(Duration::from_secs(5)))?;
    let mut buffer = Vec::new();
    let mut chunk = [0u8; 1024];
    loop {
        let read = stream.read(&mut chunk)?;
        if read == 0 {
            return Ok(());
        }
        buffer.extend_from_slice(&chunk[..read]);
        if buffer.windows(4).any(|w| w == b"\r\n\r\n") {
            break;
        }
    }
    let text = String::from_utf8_lossy(&buffer);
    let head = text.split("\r\n\r\n").next().unwrap_or("");
    let mut lines = head.split("\r\n");
    let request_line = lines.next().unwrap_or("");
    let parts: Vec<&str> = request_line.split_whitespace().collect();
    let method = parts.first().copied().unwrap_or("GET");
    let mut headers = BTreeMap::new();
    for line in lines {
        if let Some((name, value)) = line.split_once(':') {
            headers.insert(name.trim().to_lowercase(), value.trim().to_string());
        }
    }
    captured.lock().unwrap().push(headers.clone());

    let full_len = body.len();
    let (status, slice, content_range) = match headers.get("range") {
        Some(range) if range.starts_with("bytes=") => {
            let spec = &range[6..];
            let (start_text, end_text) = spec.split_once('-').unwrap_or((spec, ""));
            let start: usize = start_text.trim().parse().unwrap_or(0);
            let end: usize = if end_text.trim().is_empty() {
                full_len.saturating_sub(1)
            } else {
                end_text.trim().parse::<usize>().unwrap_or(full_len.saturating_sub(1))
            };
            if start >= full_len || start > end {
                (416, Vec::new(), format!("bytes */{}", full_len))
            } else {
                let end = end.min(full_len.saturating_sub(1));
                (
                    206,
                    body[start..=end].to_vec(),
                    format!("bytes {}-{}/{}", start, end, full_len),
                )
            }
        }
        _ => (200, body.to_vec(), String::new()),
    };
    let reason = if status == 206 { "Partial Content" } else { "OK" };
    let mut response_head = format!(
        "HTTP/1.1 {} {}\r\nContent-Type: video/mp4\r\nContent-Length: {}\r\nAccept-Ranges: bytes\r\n",
        status,
        reason,
        slice.len()
    );
    if !content_range.is_empty() {
        response_head.push_str(&format!("Content-Range: {}\r\n", content_range));
    }
    response_head.push_str("Connection: close\r\n\r\n");
    stream.write_all(response_head.as_bytes())?;
    if method == "HEAD" {
        stream.flush()?;
        return Ok(());
    }
    if let Some(delay) = split_delay {
        if slice.len() > 32 {
            stream.write_all(&slice[..32])?;
            stream.flush()?;
            std::thread::sleep(delay);
            stream.write_all(&slice[32..])?;
            stream.flush()?;
            return Ok(());
        }
    }
    stream.write_all(&slice)?;
    stream.flush()
}

fn http_get(
    addr: SocketAddr,
    path: &str,
    extra_headers: &[(&str, &str)],
) -> (u16, BTreeMap<String, String>, Vec<u8>) {
    let mut stream = TcpStream::connect(addr).unwrap();
    stream
        .set_read_timeout(Some(Duration::from_secs(10)))
        .unwrap();
    let mut request = format!(
        "GET {} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n",
        path, addr
    );
    for (name, value) in extra_headers {
        request.push_str(&format!("{}: {}\r\n", name, value));
    }
    request.push_str("\r\n");
    stream.write_all(request.as_bytes()).unwrap();
    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).unwrap();
    let split = raw
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .expect("response head");
    let head = String::from_utf8_lossy(&raw[..split]);
    let body = raw[split + 4..].to_vec();
    let mut lines = head.split("\r\n");
    let status_line = lines.next().unwrap_or("");
    let status: u16 = status_line
        .split_whitespace()
        .nth(1)
        .and_then(|s| s.parse().ok())
        .unwrap_or(0);
    let mut headers = BTreeMap::new();
    for line in lines {
        if let Some((name, value)) = line.split_once(':') {
            headers.insert(name.trim().to_lowercase(), value.trim().to_string());
        }
    }
    (status, headers, body)
}

#[test]
fn forwards_custom_headers_range_and_streams_body() {
    let body: Vec<u8> = (0..=255u8).collect();
    let upstream = TestUpstream::start(body.clone(), None);
    let proxy = ProxyServer::start(ProxyConfig::default()).unwrap();
    assert_eq!(proxy.local_addr().ip().to_string(), "127.0.0.1");
    let url = proxy
        .add_route(
            &upstream.url("/media/clip.mp4"),
            vec![
                ("Referer", "https://site.example/watch/1"),
                ("Cookie", "sid=abc123; theme=dark"),
                ("User-Agent", "CustomMediaAgent/2.0"),
            ],
        )
        .unwrap();
    assert!(url.starts_with("http://127.0.0.1:"));
    let token_path = format!("/{}", url.rsplit('/').next().unwrap());
    let (status, headers, response_body) =
        http_get(proxy.local_addr(), &token_path, &[("Range", "bytes=10-19")]);
    assert_eq!(status, 206);
    assert_eq!(response_body, body[10..=19]);
    assert_eq!(headers.get("content-range").map(String::as_str), Some("bytes 10-19/256"));
    assert_eq!(headers.get("accept-ranges").map(String::as_str), Some("bytes"));
    assert_eq!(headers.get("content-type").map(String::as_str), Some("video/mp4"));
    assert_eq!(headers.get("connection").map(String::as_str), Some("close"));

    let received = upstream.last_request();
    assert_eq!(received.get("range").map(String::as_str), Some("bytes=10-19"));
    assert_eq!(
        received.get("referer").map(String::as_str),
        Some("https://site.example/watch/1")
    );
    assert_eq!(
        received.get("cookie").map(String::as_str),
        Some("sid=abc123; theme=dark")
    );
    assert_eq!(
        received.get("user-agent").map(String::as_str),
        Some("CustomMediaAgent/2.0")
    );
    assert_eq!(received.get("accept-encoding").map(String::as_str), Some("identity"));
}

#[test]
fn forbidden_headers_are_dropped_and_default_ua_is_used() {
    let body = b"full-body".to_vec();
    let upstream = TestUpstream::start(body.clone(), None);
    let proxy = ProxyServer::start(ProxyConfig::default()).unwrap();
    let url = proxy
        .add_route(
            &upstream.url("/file"),
            vec![
                ("Referer", "https://x.com/someone"),
                ("Origin", "https://twitter.com"),
                ("Cookie", "ok=1"),
                ("X-Forwarded-Test", "https://x.com/leak"),
            ],
        )
        .unwrap();
    let path = format!("/{}", url.rsplit('/').next().unwrap());
    let (status, _, response_body) = http_get(proxy.local_addr(), &path, &[]);
    assert_eq!(status, 200);
    assert_eq!(response_body, body);
    let received = upstream.last_request();
    assert!(!received.contains_key("referer"));
    assert!(!received.contains_key("origin"));
    assert!(!received.contains_key("x-forwarded-test"));
    assert_eq!(received.get("cookie").map(String::as_str), Some("ok=1"));
    assert_eq!(
        received.get("user-agent").map(String::as_str),
        Some(ProxyHeaderPolicy::DEFAULT_USER_AGENT)
    );
}

#[test]
fn streams_first_chunk_before_upstream_finishes() {
    let body: Vec<u8> = (0..64u8).map(|i| i.wrapping_mul(3)).collect();
    let delay = Duration::from_millis(900);
    let upstream = TestUpstream::start(body.clone(), Some(delay));
    let proxy = ProxyServer::start(ProxyConfig::default()).unwrap();
    let url = proxy.add_route(&upstream.url("/slow"), Vec::<(&str, &str)>::new()).unwrap();
    let path = format!("/{}", url.rsplit('/').next().unwrap());
    let mut stream = TcpStream::connect(proxy.local_addr()).unwrap();
    stream
        .set_read_timeout(Some(Duration::from_secs(5)))
        .unwrap();
    stream
        .write_all(
            format!(
                "GET {} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n\r\n",
                path,
                proxy.local_addr()
            )
            .as_bytes(),
        )
        .unwrap();
    let mut head = Vec::new();
    let mut byte = [0u8; 1];
    while !head.windows(4).any(|w| w == b"\r\n\r\n") {
        let read = stream.read(&mut byte).unwrap();
        assert!(read > 0);
        head.push(byte[0]);
    }
    let start = Instant::now();
    let mut first = vec![0u8; 32];
    stream.read_exact(&mut first).unwrap();
    let elapsed = start.elapsed();
    assert!(elapsed < delay / 2, "first chunk was buffered: {:?}", elapsed);
    assert_eq!(first, body[..32]);
    let mut rest = vec![0u8; 32];
    stream.read_exact(&mut rest).unwrap();
    assert_eq!(rest, body[32..]);
}

#[test]
fn delayed_client_request_is_served_after_accept() {
    let body = b"delayed-response-body".to_vec();
    let upstream = TestUpstream::start(body.clone(), None);
    let proxy = ProxyServer::start(ProxyConfig::default()).unwrap();
    let url = proxy
        .add_route(&upstream.url("/delayed"), Vec::<(&str, &str)>::new())
        .unwrap();
    let path = format!("/{}", url.rsplit('/').next().unwrap());

    let mut stream = TcpStream::connect(proxy.local_addr()).unwrap();
    stream
        .set_read_timeout(Some(Duration::from_secs(10)))
        .unwrap();

    // 建立连接后先不发送任何请求字节：若 Windows 上 accept 得到的连接继承了监听
    // socket 的非阻塞模式，代理会立刻在 read 上 WouldBlock 并关闭连接，后续读写就会
    // 失败或收到 RST（WSAECONNABORTED）。
    std::thread::sleep(Duration::from_millis(300));
    stream
        .write_all(
            format!(
                "GET {} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n\r\n",
                path,
                proxy.local_addr()
            )
            .as_bytes(),
        )
        .unwrap();

    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).unwrap();
    let split = raw
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .expect("complete response head");
    let head = String::from_utf8_lossy(&raw[..split]);
    assert!(head.starts_with("HTTP/1.1 200 OK"), "unexpected response: {}", head);
    assert_eq!(&raw[split + 4..], body.as_slice());
    assert_eq!(
        upstream.last_request().get("accept-encoding").map(String::as_str),
        Some("identity")
    );
}

#[test]
fn routing_errors_and_url_validation() {
    let body = b"ok".to_vec();
    let upstream = TestUpstream::start(body, None);
    let proxy = ProxyServer::start(ProxyConfig::default()).unwrap();
    assert_eq!(proxy.local_addr().ip().to_string(), "127.0.0.1");
    assert_eq!(
        proxy.add_route("ftp://example.com/a", Vec::<(&str, &str)>::new()).unwrap_err().to_string(),
        "上游地址无效：只支持 http/https 上游地址。"
    );
    assert!(proxy.add_route("not a url", Vec::<(&str, &str)>::new()).is_err());
    let url = proxy.add_route(&upstream.url("/x"), Vec::<(&str, &str)>::new()).unwrap();
    assert_eq!(proxy.route_count(), 1);
    let path = format!("/{}", url.rsplit('/').next().unwrap());
    let (status, _, _) = http_get(proxy.local_addr(), "/unknown", &[]);
    assert_eq!(status, 404);

    let mut stream = TcpStream::connect(proxy.local_addr()).unwrap();
    stream
        .write_all(
            format!(
                "POST {} HTTP/1.1\r\nHost: {}\r\nContent-Length: 0\r\n\r\n",
                path,
                proxy.local_addr()
            )
            .as_bytes(),
        )
        .unwrap();
    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).unwrap();
    let head = String::from_utf8_lossy(&raw);
    assert!(head.starts_with("HTTP/1.1 405"), "{}", head);

    // HEAD 不返回响应体
    let mut stream = TcpStream::connect(proxy.local_addr()).unwrap();
    stream
        .write_all(
            format!(
                "HEAD {} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n\r\n",
                path,
                proxy.local_addr()
            )
            .as_bytes(),
        )
        .unwrap();
    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).unwrap();
    let text = String::from_utf8_lossy(&raw);
    assert!(text.starts_with("HTTP/1.1 200"), "{}", text);
    assert!(text.ends_with("\r\n\r\n"), "HEAD returned body");
    assert!(proxy.remove_route(&url));
    assert!(!proxy.remove_route(&url));
    assert_eq!(proxy.route_count(), 0);
}

#[test]
fn upstream_error_is_returned_as_502() {
    // 先拿一个必然没有监听的端口（绑定后立刻释放）。
    let port = {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        listener.local_addr().unwrap().port()
    };
    let proxy = ProxyServer::start(ProxyConfig::default()).unwrap();
    let url = proxy
        .add_route(&format!("http://127.0.0.1:{}/gone", port), Vec::<(&str, &str)>::new())
        .unwrap();
    let path = format!("/{}", url.rsplit('/').next().unwrap());
    let (status, headers, body) = http_get(proxy.local_addr(), &path, &[]);
    assert_eq!(status, 502);
    assert!(headers.get("content-type").map(|v| v.starts_with("text/plain")).unwrap_or(false));
    assert!(String::from_utf8_lossy(&body).contains("upstream error"));
}
