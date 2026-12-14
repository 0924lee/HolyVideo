//! HTTP/2 transport for cms-tls, used only when the server picks "h2" in ALPN.
//!
//! The rest of cms-tls is blocking (JNI threads read with nativeRead), so this
//! module owns one small multi-thread tokio runtime that drives h2 connections.
//! Callers block on individual steps (send, read the next DATA frame) with the
//! same connect/read timeouts as the HTTP/1.1 path. Connections are pooled per
//! scheme/host/port/proxy and multiplexed; dropping a body resets its stream,
//! which is how JNI close() cancels an in-flight read.

use std::io::{self, Read};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use bytes::{Buf, Bytes};
use h2::client::SendRequest;
use h2::{RecvStream, SendStream};
use tokio::runtime::Runtime;

use crate::engine::{map_io, Fail, FailKind, PoolKey, POOL_CAP, POOL_IDLE, PROTO_H2};

/// Larger than the 64 KiB HTTP/2 default so a single video segment stream is
/// not throttled by WINDOW_UPDATE round trips.
const STREAM_WINDOW: u32 = 4 * 1024 * 1024;
const CONNECTION_WINDOW: u32 = 8 * 1024 * 1024;

pub(crate) fn runtime() -> &'static Runtime {
    static RUNTIME: OnceLock<Runtime> = OnceLock::new();
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("cms-tls-h2")
            .enable_io()
            .enable_time()
            .build()
            .expect("cms-tls runtime")
    })
}

struct Slot {
    key: PoolKey,
    send: SendRequest<Bytes>,
    at: Instant,
}

fn slots() -> std::sync::MutexGuard<'static, Vec<Slot>> {
    static SLOTS: OnceLock<Mutex<Vec<Slot>>> = OnceLock::new();
    SLOTS
        .get_or_init(|| Mutex::new(Vec::new()))
        .lock()
        .unwrap_or_else(|poison| poison.into_inner())
}

/// A live h2 connection for [key], shared (HTTP/2 multiplexes streams).
pub(crate) fn pooled(key: &PoolKey) -> Option<SendRequest<Bytes>> {
    let mut slots = slots();
    let now = Instant::now();
    slots.retain(|slot| now.saturating_duration_since(slot.at) < POOL_IDLE);
    let slot = slots.iter_mut().rev().find(|slot| &slot.key == key)?;
    slot.at = now;
    Some(slot.send.clone())
}

pub(crate) fn park(key: PoolKey, send: SendRequest<Bytes>) {
    let mut slots = slots();
    let now = Instant::now();
    slots.retain(|slot| now.saturating_duration_since(slot.at) < POOL_IDLE);
    if slots.len() >= POOL_CAP {
        slots.remove(0);
    }
    slots.push(Slot { key, send, at: now });
}

pub(crate) fn forget(key: &PoolKey) {
    slots().retain(|slot| &slot.key != key);
}

pub(crate) fn h2_fail(err: h2::Error) -> Fail {
    let fail = if err.is_io() {
        match err.into_io() {
            Some(io) => map_io(io, false),
            None => Fail::new(FailKind::Reset),
        }
    } else if err.is_go_away() || err.is_reset() || err.is_remote() {
        Fail::new(FailKind::Reset)
    } else {
        Fail::new(FailKind::Connect)
    };
    fail.on(PROTO_H2)
}

fn timed_out() -> Fail {
    Fail::new(FailKind::Timeout).on(PROTO_H2)
}

/// Runs the HTTP/2 connection preface on an ALPN-h2 TLS stream and spawns the
/// connection driver on the runtime.
pub(crate) fn handshake<T>(io: T, timeout: Duration) -> Result<SendRequest<Bytes>, Fail>
where
    T: tokio::io::AsyncRead + tokio::io::AsyncWrite + Unpin + Send + 'static,
{
    let rt = runtime();
    let (send, connection) = rt
        .block_on(async move {
            tokio::time::timeout(
                timeout,
                h2::client::Builder::new()
                    .initial_window_size(STREAM_WINDOW)
                    .initial_connection_window_size(CONNECTION_WINDOW)
                    .handshake::<_, Bytes>(io),
            )
            .await
        })
        .map_err(|_| timed_out())?
        .map_err(h2_fail)?;
    rt.spawn(async move {
        let _ = connection.await;
    });
    Ok(send)
}

pub(crate) struct Opened {
    pub code: u16,
    pub headers: Vec<(String, String)>,
    pub body: H2Body,
}

/// Sends one request (optionally with a body) and waits for the response head.
pub(crate) fn send(
    send: SendRequest<Bytes>,
    head: http::Request<()>,
    body: Vec<u8>,
    timeout: Duration,
) -> Result<Opened, Fail> {
    runtime().block_on(async move {
        let mut ready = tokio::time::timeout(timeout, send.ready())
            .await
            .map_err(|_| timed_out())?
            .map_err(h2_fail)?;
        let end = body.is_empty();
        let (response, mut stream) = ready.send_request(head, end).map_err(h2_fail)?;
        if !end {
            stream.send_data(Bytes::from(body), true).map_err(h2_fail)?;
        }
        let response = tokio::time::timeout(timeout, response)
            .await
            .map_err(|_| timed_out())?
            .map_err(h2_fail)?;
        let (parts, recv) = response.into_parts();
        let mut headers: Vec<(String, String)> = Vec::new();
        for (name, value) in parts.headers.iter() {
            let key = name.as_str().to_ascii_lowercase();
            if headers.iter().any(|(have, _)| have == &key) {
                continue;
            }
            let text = String::from_utf8_lossy(value.as_bytes()).trim().to_string();
            headers.push((key, text));
        }
        Ok(Opened {
            code: parts.status.as_u16(),
            headers,
            body: H2Body {
                recv,
                sending: Some(stream),
                buf: Bytes::new(),
                timeout,
                done: false,
            },
        })
    })
}

/// Blocking reader over one HTTP/2 response stream.
pub struct H2Body {
    recv: RecvStream,
    /// Held until the response ends so a POST body still queued in h2 is not cut.
    sending: Option<SendStream<Bytes>>,
    buf: Bytes,
    timeout: Duration,
    done: bool,
}

impl Read for H2Body {
    fn read(&mut self, out: &mut [u8]) -> io::Result<usize> {
        if out.is_empty() {
            return Ok(0);
        }
        loop {
            if self.buf.has_remaining() {
                let size = out.len().min(self.buf.remaining());
                self.buf.copy_to_slice(&mut out[..size]);
                return Ok(size);
            }
            if self.done {
                return Ok(0);
            }
            let timeout = self.timeout;
            let recv = &mut self.recv;
            let next = runtime().block_on(async { tokio::time::timeout(timeout, recv.data()).await });
            match next {
                Err(_) => return Err(io::Error::new(io::ErrorKind::TimedOut, "h2 read timed out")),
                Ok(None) => {
                    self.done = true;
                    self.sending = None;
                    return Ok(0);
                }
                Ok(Some(Ok(chunk))) => {
                    let _ = self.recv.flow_control().release_capacity(chunk.len());
                    self.buf = chunk;
                }
                Ok(Some(Err(err))) => {
                    return Err(if err.is_io() {
                        err.into_io().unwrap_or_else(|| io::Error::new(io::ErrorKind::ConnectionReset, "h2"))
                    } else {
                        io::Error::new(io::ErrorKind::ConnectionReset, err)
                    });
                }
            }
        }
    }
}
