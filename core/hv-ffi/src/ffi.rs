use std::cell::RefCell;
use std::ffi::{CStr, CString};
use std::os::raw::c_char;
use std::panic::{catch_unwind, AssertUnwindSafe};

use serde_json::{json, Value};

use crate::api::{
    call_session, cancel_task, create_session, destroy_session, poll_task, session_info,
    submit_task, FfiError, API_VERSION, CORE_VERSION,
};

thread_local! {
    static LAST_ERROR: RefCell<Option<String>> = const { RefCell::new(None) };
}

fn record_error(error: &FfiError) {
    let text = error.to_json().to_string();
    LAST_ERROR.with(|slot| {
        *slot.borrow_mut() = Some(text);
    });
}

fn clear_error() {
    LAST_ERROR.with(|slot| {
        *slot.borrow_mut() = None;
    });
}

fn c_string(raw: *const c_char, label: &str) -> Result<String, FfiError> {
    if raw.is_null() {
        return Err(FfiError::invalid(format!("{} 不能为空指针。", label)));
    }
    let text = unsafe { CStr::from_ptr(raw) };
    text.to_str()
        .map(str::to_string)
        .map_err(|_| FfiError::invalid(format!("{} 不是合法的 UTF-8。", label)))
}

fn c_json(raw: *const c_char, label: &str) -> Result<Value, FfiError> {
    if raw.is_null() {
        return Ok(json!({}));
    }
    let text = unsafe { CStr::from_ptr(raw) }
        .to_str()
        .map_err(|_| FfiError::invalid(format!("{} 不是合法的 UTF-8。", label)))?
        .trim();
    if text.is_empty() {
        return Ok(json!({}));
    }
    serde_json::from_str(text)
        .map_err(|error| FfiError::new("JSON", format!("{} JSON 无效：{}", label, error)))
}

fn to_c_string(text: String) -> *mut c_char {
    let cleaned = text.replace('\0', "\\u0000");
    match CString::new(cleaned) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn ok_envelope(value: Value) -> String {
    json!({"ok": true, "apiVersion": API_VERSION, "value": value}).to_string()
}

fn error_envelope(error: FfiError) -> String {
    json!({"ok": false, "apiVersion": API_VERSION, "error": error.to_json()}).to_string()
}

fn finish(result: Result<Value, FfiError>) -> *mut c_char {
    match result {
        Ok(value) => {
            clear_error();
            to_c_string(ok_envelope(value))
        }
        Err(error) => {
            record_error(&error);
            to_c_string(error_envelope(error))
        }
    }
}

/// v1 API 版本号。原生壳在加载库后先校验该值。
#[no_mangle]
pub extern "C" fn hv_api_version() -> u32 {
    API_VERSION
}

/// 返回版本与能力信息的 JSON 字符串（调用方用 `hv_string_free` 释放）。
#[no_mangle]
pub extern "C" fn hv_version_json() -> *mut c_char {
    let text = json!({
        "apiVersion": API_VERSION,
        "coreVersion": CORE_VERSION,
        "crates": [
            "hv-model", "hv-storage", "hv-xcollect", "hv-pikpak",
            "hv-plugin", "hv-proxy", "hv-telegram", "hv-ffi"
        ],
    })
    .to_string();
    to_c_string(text)
}

/// 释放本库返回的任何 JSON/字符串指针；传 NULL 安全。
#[no_mangle]
pub extern "C" fn hv_string_free(pointer: *mut c_char) {
    if pointer.is_null() {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| unsafe {
        drop(CString::from_raw(pointer));
    }));
}

/// 线程最近一次失败的错误 JSON（没有错误时返回空字符串）。
#[no_mangle]
pub extern "C" fn hv_last_error() -> *mut c_char {
    let text = LAST_ERROR.with(|slot| slot.borrow().clone().unwrap_or_default());
    to_c_string(text)
}

/// 创建会话句柄。`config_json` 支持 `{"databasePath": "..."}`
/// （空、":memory:" 或 NULL 时使用内存 SQLite）。失败返回 0。
#[no_mangle]
pub extern "C" fn hv_session_create(config_json: *const c_char) -> u64 {
    let outcome = catch_unwind(AssertUnwindSafe(|| -> Result<u64, FfiError> {
        let config = if config_json.is_null() {
            json!({})
        } else {
            c_json(config_json, "config")?
        };
        if !config.is_object() && !config.is_null() {
            return Err(FfiError::invalid("config 必须是 JSON 对象。"));
        }
        create_session(&config)
    }));
    match outcome {
        Ok(Ok(handle)) => {
            clear_error();
            handle
        }
        Ok(Err(error)) => {
            record_error(&error);
            0
        }
        Err(_) => {
            let error = FfiError::new("PANIC", "hv_session_create 内部异常。");
            record_error(&error);
            0
        }
    }
}

/// 销毁会话句柄。成功返回 1，否则返回 0。
#[no_mangle]
pub extern "C" fn hv_session_destroy(handle: u64) -> i32 {
    match catch_unwind(AssertUnwindSafe(|| destroy_session(handle))) {
        Ok(true) => 1,
        _ => 0,
    }
}

/// 查询会话版本信息。
#[no_mangle]
pub extern "C" fn hv_session_info(handle: u64) -> *mut c_char {
    let outcome = catch_unwind(AssertUnwindSafe(|| session_info(handle)));
    let result = match outcome {
        Ok(result) => result,
        Err(_) => Err(FfiError::new("PANIC", "hv_session_info 内部异常。")),
    };
    finish(result)
}

/// 同步调用会话方法：请求与响应都是 JSON 字符串，返回统一信封
/// `{"ok":true,"apiVersion":1,"value":...}` 或 `{"ok":false,"apiVersion":1,"error":{...}}`。
#[no_mangle]
pub extern "C" fn hv_session_call(
    handle: u64,
    method: *const c_char,
    payload_json: *const c_char,
) -> *mut c_char {
    let outcome = catch_unwind(AssertUnwindSafe(|| -> Result<Value, FfiError> {
        let method = c_string(method, "method")?;
        let payload = c_json(payload_json, "payload")?;
        call_session(handle, &method, payload)
    }));
    let result = match outcome {
        Ok(result) => result,
        Err(_) => Err(FfiError::new("PANIC", "hv_session_call 内部异常。")),
    };
    finish(result)
}

/// 提交异步任务到工作线程，返回任务句柄（失败返回 0）。
#[no_mangle]
pub extern "C" fn hv_task_submit(
    handle: u64,
    method: *const c_char,
    payload_json: *const c_char,
) -> u64 {
    let outcome = catch_unwind(AssertUnwindSafe(|| -> Result<u64, FfiError> {
        let method = c_string(method, "method")?;
        let payload = c_json(payload_json, "payload")?;
        submit_task(handle, method, payload)
    }));
    match outcome {
        Ok(Ok(task)) => task,
        Ok(Err(error)) => {
            record_error(&error);
            0
        }
        Err(_) => {
            let error = FfiError::new("PANIC", "hv_task_submit 内部异常。");
            record_error(&error);
            0
        }
    }
}

/// 轮询异步任务：返回 `{"apiVersion":1,"state":"pending|running|done|failed|cancelled",...}`。
/// 任务不存在时返回统一错误信封。
#[no_mangle]
pub extern "C" fn hv_task_poll(task_handle: u64) -> *mut c_char {
    let outcome = catch_unwind(AssertUnwindSafe(|| poll_task(task_handle)));
    match outcome {
        Ok(Ok(value)) => to_c_string(value.to_string()),
        Ok(Err(error)) => {
            record_error(&error);
            to_c_string(error_envelope(error))
        }
        Err(_) => {
            let error = FfiError::new("PANIC", "hv_task_poll 内部异常。");
            record_error(&error);
            to_c_string(error_envelope(error))
        }
    }
}

/// 取消异步任务：成功标记返回 1，否则返回 0。
#[no_mangle]
pub extern "C" fn hv_task_cancel(task_handle: u64) -> i32 {
    match catch_unwind(AssertUnwindSafe(|| cancel_task(task_handle))) {
        Ok(Ok(true)) => 1,
        _ => 0,
    }
}
