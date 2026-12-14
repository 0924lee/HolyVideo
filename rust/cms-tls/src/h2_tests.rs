//! HTTP/2 tests for cms-tls: a local h2 server behind rustls, optionally reached
//! through an HTTP CONNECT proxy, plus opt-in live checks against YouTube.

use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

use bytes::Bytes;
use rcgen::{BasicConstraints, CertificateParams, DistinguishedName, DnType, IsCa, KeyPair, SanType};
use rustls::pki_types::{CertificateDer, PrivateKeyDer};
use rustls::ServerConfig;

use crate::engine::{exchange, open_for_jni, Proxy, Request, Roots, PROTO_H1, PROTO_H2};

fn ca() -> (rcgen::Certificate, KeyPair, CertificateDer<'static>) {
    let key = KeyPair::generate().unwrap();
    let mut params = CertificateParams::default();
    params.is_ca = IsCa::Ca(BasicConstraints::Unconstrained);
    params.distinguished_name = DistinguishedName::new();
    params.distinguished_name.push(DnType::CommonName, "cms-h2-test-ca");
    let cert = params.self_signed(&key).unwrap();
    let der = CertificateDer::from(cert.der().to_vec());
    (cert, key, der)
}

fn server_config(name: &str, alpn: &[&[u8]]) -> (Arc<ServerConfig>, CertificateDer<'static>) {
    let (ca_cert, ca_key, ca_der) = ca();
    let key = KeyPair::generate().unwrap();
    let mut params = CertificateParams::new(vec![name.to_string()]).unwrap();
    params.distinguished_name = DistinguishedName::new();
    params.distinguished_name.push(DnType::CommonName, name);
    params.subject_alt_names = vec![SanType::DnsName(name.try_into().unwrap())];
    let leaf = params.signed_by(&key, &ca_cert, &ca_key).unwrap();
    let mut config = ServerConfig::builder()
        .with_no_client_auth()
        .with_single_cert(
            vec![CertificateDer::from(leaf.der().to_vec())],
            PrivateKeyDer::try_from(key.serialize_der()).unwrap(),
        )
        .unwrap();
    config.alpn_protocols = alpn.iter().map(|item| item.to_vec()).collect();
    (Arc::new(config), ca_der)
}

fn request(url: &str, method: &str, headers: &[(&str, &str)], body: &[u8], proxy: Option<Proxy>) -> Request {
    Request {
        url: url.to_string(),
        method: method.to_string(),
        headers: headers.iter().map(|(k, v)| (k.to_string(), v.to_string())).collect(),
        addresses: vec!["127.0.0.1".to_string()],
        proxy,
        connect_timeout: Duration::from_secs(5),
        read_timeout: Duration::from_secs(5),
        max_body: 16 * 1024 * 1024,
        body: body.to_vec(),
    }
}

#[derive(Default)]
struct Seen {
    lines: Vec<String>,
}

const BIG: usize = 3 * 1024 * 1024 + 17;

/// Starts an h2-only TLS server. Returns its port, the accepted-connection
/// counter and the request log.
fn h2_server(config: Arc<ServerConfig>) -> (u16, Arc<AtomicUsize>, Arc<Mutex<Seen>>) {
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    listener.set_nonblocking(true).unwrap();
    let accepted = Arc::new(AtomicUsize::new(0));
    let seen = Arc::new(Mutex::new(Seen::default()));
    let accepted_thread = accepted.clone();
    let seen_thread = seen.clone();
    thread::spawn(move || {
        let rt = tokio::runtime::Builder::new_multi_thread().worker_threads(2).enable_all().build().unwrap();
        rt.block_on(async move {
            let listener = tokio::net::TcpListener::from_std(listener).unwrap();
            let acceptor = tokio_rustls::TlsAcceptor::from(config);
            loop {
                let Ok((sock, _)) = listener.accept().await else { return };
                accepted_thread.fetch_add(1, Ordering::SeqCst);
                let acceptor = acceptor.clone();
                let seen = seen_thread.clone();
                tokio::spawn(async move {
                    let Ok(tls) = acceptor.accept(sock).await else { return };
                    let Ok(mut conn) = h2::server::handshake(tls).await else { return };
                    while let Some(Ok((req, mut respond))) = conn.accept().await {
                        let seen = seen.clone();
                        tokio::spawn(async move {
                            let (parts, mut body) = req.into_parts();
                            let mut got = Vec::new();
                            while let Some(Ok(chunk)) = body.data().await {
                                let _ = body.flow_control().release_capacity(chunk.len());
                                got.extend_from_slice(&chunk);
                            }
                            let header = |name: &str| {
                                parts.headers.get(name).map(|v| v.to_str().unwrap_or("").to_string()).unwrap_or_default()
                            };
                            seen.lock().unwrap().lines.push(format!(
                                "{} {} {} ua={} x={} body={}",
                                parts.method,
                                parts.uri.authority().map(|a| a.as_str()).unwrap_or(""),
                                parts.uri.path(),
                                header("user-agent"),
                                header("x-test"),
                                String::from_utf8_lossy(&got)
                            ));
                            let path = parts.uri.path().to_string();
                            let (builder, payload): (http::response::Builder, Vec<u8>) = match path.as_str() {
                                "/gz" => {
                                    let mut encoded = Vec::new();
                                    {
                                        let mut enc = flate2::write::GzEncoder::new(&mut encoded, flate2::Compression::fast());
                                        enc.write_all(b"hello-h2").unwrap();
                                        enc.finish().unwrap();
                                    }
                                    (http::Response::builder().status(200).header("content-encoding", "gzip"), encoded)
                                }
                                "/big" => (
                                    http::Response::builder().status(200).header("content-length", BIG.to_string()),
                                    (0..BIG).map(|i| (i % 251) as u8).collect(),
                                ),
                                "/redirect" => (
                                    http::Response::builder().status(302).header("location", "https://cdn.example/next"),
                                    Vec::new(),
                                ),
                                _ => (
                                    http::Response::builder().status(200).header("content-type", "application/json"),
                                    format!("{{\"len\":{}}}", got.len()).into_bytes(),
                                ),
                            };
                            let response = builder.body(()).unwrap();
                            let end = payload.is_empty();
                            let Ok(mut send) = respond.send_response(response, end) else { return };
                            let mut rest = Bytes::from(payload);
                            while !rest.is_empty() {
                                send.reserve_capacity(rest.len().min(64 * 1024));
                                let cap = match std::future::poll_fn(|cx| send.poll_capacity(cx)).await {
                                    Some(Ok(cap)) => cap,
                                    _ => return,
                                };
                                if cap == 0 {
                                    continue;
                                }
                                let chunk = rest.split_to(cap.min(rest.len()));
                                let last = rest.is_empty();
                                if send.send_data(chunk, last).is_err() {
                                    return;
                                }
                            }
                        });
                    }
                });
            }
        });
    });
    (port, accepted, seen)
}

fn read_all(live: &mut crate::engine::Live) -> Vec<u8> {
    let mut out = Vec::new();
    live.read_to_end(&mut out).unwrap();
    out
}

#[test]
fn h2_is_negotiated_and_used_for_get_post_gzip_and_redirect_heads() {
    let (config, ca) = server_config("h2.example", &[b"h2"]);
    let (port, accepted, seen) = h2_server(config);
    let base = format!("https://h2.example:{port}");

    let mut live = open_for_jni(
        request(&format!("{base}/gz?x=1"), "GET", &[("User-Agent", "ua-h2"), ("Connection", "keep-alive"), ("Host", "bad")], b"", None),
        Roots::Custom(vec![ca.clone()]),
    )
    .unwrap();
    assert_eq!(live.proto, PROTO_H2);
    assert_eq!(live.code, 200);
    assert_eq!(read_all(&mut live), b"hello-h2");
    drop(live);

    let post = exchange(
        request(&format!("{base}/youtubei/v1/browse"), "POST", &[("X-Test", "abc"), ("Content-Type", "application/json")], b"{\"a\":1}", None),
        Roots::Custom(vec![ca.clone()]),
    )
    .unwrap();
    assert_eq!(post.code, 200);
    assert_eq!(post.body, b"{\"len\":7}");

    let redirect = exchange(request(&format!("{base}/redirect"), "GET", &[], b"", None), Roots::Custom(vec![ca.clone()])).unwrap();
    assert_eq!(redirect.code, 302);
    assert_eq!(redirect.headers.iter().find(|(k, _)| k == "location").unwrap().1, "https://cdn.example/next");

    // All three requests share one multiplexed connection.
    assert_eq!(accepted.load(Ordering::SeqCst), 1);
    let lines = seen.lock().unwrap().lines.clone();
    assert!(lines[0].starts_with(&format!("GET h2.example:{port} /gz ua=ua-h2")), "{lines:?}");
    assert!(lines[1].contains("POST") && lines[1].contains("x=abc") && lines[1].ends_with("body={\"a\":1}"), "{lines:?}");
    assert!(lines[2].contains("ua=Mozilla/5.0"), "{lines:?}");
}

#[test]
fn h2_streams_a_body_larger_than_the_flow_control_window_and_cancels_on_drop() {
    let (config, ca) = server_config("big.example", &[b"h2"]);
    let (port, accepted, _) = h2_server(config);
    let url = format!("https://big.example:{port}/big");
    let mut live = open_for_jni(request(&url, "GET", &[], b"", None), Roots::Custom(vec![ca.clone()])).unwrap();
    assert_eq!(live.proto, PROTO_H2);
    let body = read_all(&mut live);
    assert_eq!(body.len(), BIG);
    assert!(body.iter().enumerate().all(|(i, b)| *b == (i % 251) as u8));
    drop(live);

    // Read a little, then drop (JNI close): the stream is reset, the connection lives on.
    let mut partial = open_for_jni(request(&url, "GET", &[], b"", None), Roots::Custom(vec![ca.clone()])).unwrap();
    let mut buf = [0u8; 1024];
    let size = partial.read(&mut buf).unwrap();
    assert!(size > 0);
    drop(partial);
    let again = exchange(request(&format!("https://big.example:{port}/ok"), "GET", &[], b"", None), Roots::Custom(vec![ca])).unwrap();
    assert_eq!(again.code, 200);
    assert_eq!(accepted.load(Ordering::SeqCst), 1);
}

#[test]
fn h2_works_inside_an_http_connect_tunnel_with_the_hostname() {
    let (config, ca) = server_config("tunnel.example", &[b"h2"]);
    let (port, _, seen) = h2_server(config);
    let proxy = TcpListener::bind("127.0.0.1:0").unwrap();
    let proxy_port = proxy.local_addr().unwrap().port();
    let targets = Arc::new(Mutex::new(Vec::<String>::new()));
    let targets_thread = targets.clone();
    thread::spawn(move || {
        let (mut client, _) = proxy.accept().unwrap();
        let mut head = Vec::new();
        let mut one = [0u8; 1];
        while !head.ends_with(b"\r\n\r\n") {
            client.read_exact(&mut one).unwrap();
            head.push(one[0]);
        }
        let text = String::from_utf8_lossy(&head).to_string();
        let target = text.split_whitespace().nth(1).unwrap_or("").to_string();
        targets_thread.lock().unwrap().push(target.clone());
        let port: u16 = target.rsplit(':').next().unwrap().parse().unwrap();
        let mut origin = TcpStream::connect(("127.0.0.1", port)).unwrap();
        client.write_all(b"HTTP/1.1 200 Connection established\r\n\r\n").unwrap();
        let mut a = client.try_clone().unwrap();
        let mut b = origin.try_clone().unwrap();
        thread::spawn(move || {
            let _ = std::io::copy(&mut a, &mut b);
        });
        let _ = std::io::copy(&mut origin, &mut client);
    });
    let mut req = request(
        &format!("https://tunnel.example:{port}/youtubei/v1/browse"),
        "POST",
        &[("Content-Type", "application/json")],
        b"{}",
        Some(Proxy::Http { host: "127.0.0.1".into(), port: proxy_port }),
    );
    req.addresses.clear();
    let mut live = open_for_jni(req, Roots::Custom(vec![ca])).unwrap();
    assert_eq!(live.proto, PROTO_H2);
    assert_eq!(read_all(&mut live), b"{\"len\":2}");
    assert_eq!(targets.lock().unwrap().as_slice(), [format!("tunnel.example:{port}")]);
    assert!(seen.lock().unwrap().lines[0].starts_with("POST"));
}

#[test]
fn http11_alpn_keeps_the_http11_path() {
    let (config, ca) = server_config("one.example", &[b"http/1.1"]);
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    thread::spawn(move || {
        let (mut sock, _) = listener.accept().unwrap();
        let mut conn = rustls::ServerConnection::new(config).unwrap();
        let mut stream = rustls::Stream::new(&mut conn, &mut sock);
        let mut buf = [0u8; 2048];
        let size = stream.read(&mut buf).unwrap();
        let text = String::from_utf8_lossy(&buf[..size]).to_string();
        let reply = if text.starts_with("GET /one HTTP/1.1\r\n") { "ok" } else { "no" };
        let out = format!("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{reply}");
        stream.write_all(out.as_bytes()).unwrap();
        stream.flush().unwrap();
    });
    let mut live = open_for_jni(request(&format!("https://one.example:{port}/one"), "GET", &[], b"", None), Roots::Custom(vec![ca])).unwrap();
    assert_eq!(live.proto, PROTO_H1);
    assert_eq!(read_all(&mut live), b"ok");
}

#[test]
fn failure_after_h2_negotiation_reports_h2() {
    let (config, ca) = server_config("gone.example", &[b"h2"]);
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    listener.set_nonblocking(true).unwrap();
    thread::spawn(move || {
        let rt = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
        rt.block_on(async move {
            let listener = tokio::net::TcpListener::from_std(listener).unwrap();
            let (sock, _) = listener.accept().await.unwrap();
            let tls = tokio_rustls::TlsAcceptor::from(config).accept(sock).await.unwrap();
            // Accept TLS with ALPN h2 and then hang up without an HTTP/2 preface.
            tokio::time::sleep(Duration::from_millis(50)).await;
            drop(tls);
        });
    });
    let fail = open_for_jni(request(&format!("https://gone.example:{port}/x"), "GET", &[], b"", None), Roots::Custom(vec![ca]))
        .err()
        .expect("must fail");
    assert_eq!(fail.proto, Some(PROTO_H2));
}

/// Live network checks. Run with: cargo test -- --ignored live_ --nocapture
fn live_request(url: &str, method: &str, body: &[u8], headers: &[(&str, &str)]) -> Request {
    let mut req = request(url, method, headers, body, None);
    req.addresses.clear();
    req.connect_timeout = Duration::from_secs(15);
    req.read_timeout = Duration::from_secs(20);
    req
}

#[test]
#[ignore]
fn live_youtube_browse_post_over_h2() {
    let body = br#"{"context":{"client":{"clientName":"WEB","clientVersion":"2.20241126.01.00","hl":"en","gl":"US"}},"browseId":"FEwhat_to_watch"}"#;
    let mut live = open_for_jni(
        live_request(
            "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false",
            "POST",
            body,
            &[("Content-Type", "application/json"), ("Accept-Encoding", "gzip"), ("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")],
        ),
        Roots::Webpki,
    )
    .expect("open");
    let proto = live.proto;
    let code = live.code;
    let encoding = live.headers.iter().find(|(k, _)| k == "content-encoding").map(|(_, v)| v.clone()).unwrap_or_default();
    let data = read_all(&mut live);
    let text = String::from_utf8_lossy(&data);
    println!("LIVE youtube browse: proto={proto} status={code} encoding={encoding} bytes={} has_contents={}", data.len(), text.contains("\"contents\""));
    assert_eq!(proto, PROTO_H2);
    assert_eq!(code, 200);
    assert!(text.contains("\"contents\"") || text.contains("responseContext"));
}

#[test]
#[ignore]
fn live_ytimg_get_over_h2() {
    let mut live = open_for_jni(live_request("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", "GET", b"", &[]), Roots::Webpki).expect("open");
    let proto = live.proto;
    let code = live.code;
    let data = read_all(&mut live);
    println!("LIVE ytimg: proto={proto} status={code} bytes={} jpeg={}", data.len(), data.starts_with(&[0xff, 0xd8]));
    assert_eq!(proto, PROTO_H2);
    assert_eq!(code, 200);
    assert!(data.starts_with(&[0xff, 0xd8]));
}

#[test]
#[ignore]
fn live_url_from_env() {
    // CMS_TLS_LIVE_URL=https://...googlevideo.com/... (e.g. from the plugin's playback) with optional Range.
    let Ok(url) = std::env::var("CMS_TLS_LIVE_URL") else { return };
    let range = std::env::var("CMS_TLS_LIVE_RANGE").unwrap_or_else(|_| "bytes=0-65535".into());
    let mut live = open_for_jni(live_request(&url, "GET", b"", &[("Range", range.as_str())]), Roots::Webpki).expect("open");
    let proto = live.proto;
    let code = live.code;
    let data = read_all(&mut live);
    println!("LIVE env url: proto={proto} status={code} bytes={}", data.len());
    assert!(code == 200 || code == 206, "status {code}");
}
