use std::collections::HashMap;
use std::io::Read;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use jni::objects::{JByteArray, JClass, JObjectArray, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;

use crate::engine::{self, Fail, Proxy, Request, Roots};

struct Session {
    reader: engine::Live,
}

fn sessions() -> &'static Mutex<HashMap<i64, Arc<Mutex<Session>>>> {
    static SESSIONS: OnceLock<Mutex<HashMap<i64, Arc<Mutex<Session>>>>> = OnceLock::new();
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn next_id() -> i64 {
    static IDS: AtomicI64 = AtomicI64::new(1);
    IDS.fetch_add(1, Ordering::Relaxed)
}

fn java_string(env: &mut JNIEnv, value: &JString) -> String {
    env.get_string(value).map(|text| text.into()).unwrap_or_default()
}

fn java_strings(env: &mut JNIEnv, values: &JObjectArray) -> Vec<String> {
    let Ok(len) = env.get_array_length(values) else { return Vec::new() };
    let mut out = Vec::with_capacity(len as usize);
    for index in 0..len {
        let Ok(item) = env.get_object_array_element(values, index) else { continue };
        let text = env.get_string(&JString::from(item)).map(|value| value.into()).unwrap_or_default();
        out.push(text);
    }
    out
}

fn return_string(env: &mut JNIEnv, text: String) -> jstring {
    env.new_string(text).map(|value| value.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_holyvideo_app_cms_CmsRustls_nativeOpen<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    url: JString<'local>,
    method: JString<'local>,
    headers: JObjectArray<'local>,
    addresses: JObjectArray<'local>,
    proxy_kind: JString<'local>,
    proxy_host: JString<'local>,
    proxy_port: jint,
    connect_ms: jint,
    read_ms: jint,
    max_body: jint,
) -> jstring {
    let outcome = catch_unwind(AssertUnwindSafe(|| {
        open_session(
            &mut env,
            &url,
            &method,
            &headers,
            &addresses,
            &proxy_kind,
            &proxy_host,
            proxy_port,
            connect_ms,
            read_ms,
            max_body,
            Vec::new(),
        )
    }));
    let text = match outcome {
        Ok(Ok(value)) => value,
        Ok(Err(fail)) => format!("ERR\t{}\t{}", fail.code(), fail.proto_label()),
        Err(_) => "ERR\thandshake\t".to_string(),
    };
    return_string(&mut env, text)
}

fn open_session(
    env: &mut JNIEnv,
    url: &JString,
    method: &JString,
    headers: &JObjectArray,
    addresses: &JObjectArray,
    proxy_kind: &JString,
    proxy_host: &JString,
    proxy_port: jint,
    connect_ms: jint,
    read_ms: jint,
    max_body: jint,
    body: Vec<u8>,
) -> Result<String, Fail> {
    let pairs = java_strings(env, headers);
    let mut header_pairs = Vec::new();
    let mut index = 0;
    while index + 1 < pairs.len() {
        header_pairs.push((pairs[index].clone(), pairs[index + 1].clone()));
        index += 2;
    }
    let proxy = match java_string(env, proxy_kind).as_str() {
        "socks" => Some(Proxy::Socks5 {
            host: java_string(env, proxy_host),
            port: proxy_port.max(0) as u16,
        }),
        "http" => Some(Proxy::Http {
            host: java_string(env, proxy_host),
            port: proxy_port.max(0) as u16,
        }),
        _ => None,
    };
    let request = Request {
        url: java_string(env, url),
        method: java_string(env, method),
        headers: header_pairs,
        addresses: java_strings(env, addresses),
        proxy,
        connect_timeout: Duration::from_millis(connect_ms.max(1) as u64),
        read_timeout: Duration::from_millis(read_ms.max(1) as u64),
        max_body: max_body.max(1) as usize,
        body,
    };
    let opened = engine::open_for_jni(request, Roots::Webpki)?;
    let id = next_id();
    let mut encoded = format!("OK\t{id}\t{}\t{}\t", opened.code, opened.proto);
    for (name, value) in &opened.headers {
        let clean = value.replace(['\t', '\u{0001}', '\u{0002}'], " ");
        encoded.push_str(name);
        encoded.push('\u{0001}');
        encoded.push_str(&clean);
        encoded.push('\u{0002}');
    }
    sessions().lock().map_err(|_| Fail::new(engine::FailKind::Connect))?.insert(
        id,
        Arc::new(Mutex::new(Session { reader: opened })),
    );
    Ok(encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_holyvideo_app_cms_CmsRustls_nativeOpenBody<'local>(
    mut env: JNIEnv<'local>,
    class: JClass<'local>,
    url: JString<'local>,
    method: JString<'local>,
    headers: JObjectArray<'local>,
    addresses: JObjectArray<'local>,
    proxy_kind: JString<'local>,
    proxy_host: JString<'local>,
    proxy_port: jint,
    connect_ms: jint,
    read_ms: jint,
    max_body: jint,
    body: JByteArray<'local>,
) -> jstring {
    let bytes = env.convert_byte_array(&body).unwrap_or_default();
    let outcome = catch_unwind(AssertUnwindSafe(|| {
        open_session(
            &mut env,
            &url,
            &method,
            &headers,
            &addresses,
            &proxy_kind,
            &proxy_host,
            proxy_port,
            connect_ms,
            read_ms,
            max_body,
            bytes,
        )
    }));
    let text = match outcome {
        Ok(Ok(value)) => value,
        Ok(Err(fail)) => format!("ERR\t{}\t{}", fail.code(), fail.proto_label()),
        Err(_) => "ERR\thandshake\t".to_string(),
    };
    let _ = class;
    return_string(&mut env, text)
}

#[no_mangle]
pub extern "system" fn Java_com_holyvideo_app_cms_CmsRustls_nativeRead<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    buffer: JByteArray<'local>,
    offset: jint,
    length: jint,
) -> jint {
    if length <= 0 {
        return 0;
    }
    let Some(session) = sessions().lock().ok().and_then(|map| map.get(&handle).cloned()) else {
        return -1;
    };
    let mut locked = match session.lock() {
        Ok(value) => value,
        Err(_) => return -1,
    };
    let mut tmp = vec![0u8; length as usize];
    match locked.reader.read(&mut tmp) {
        Ok(0) => -1,
        Ok(size) => {
            let bytes = tmp[..size].iter().map(|byte| *byte as i8).collect::<Vec<_>>();
            if env.set_byte_array_region(&buffer, offset, &bytes).is_err() {
                let _ = env.throw_new("java/io/IOException", "read");
                return -1;
            }
            size as jint
        }
        Err(_) => {
            let _ = env.throw_new("java/io/IOException", "reset");
            -1
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_holyvideo_app_cms_CmsRustls_nativeClose<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    if let Ok(mut map) = sessions().lock() {
        map.remove(&handle);
    }
}
