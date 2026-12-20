use std::ffi::{CStr, CString};
use std::os::raw::c_char;
use std::path::Path;

use crate::client::TelegramError;

/// TDLib tdjson C-ABI 函数指针抽象。测试与无动态库环境可注入自己的实现。
pub trait TdJsonApi: Send + Sync {
    fn create_client_id(&self) -> Result<i32, TelegramError>;
    fn send(&self, client_id: i32, request: &str) -> Result<(), TelegramError>;
    fn receive(&self, timeout_seconds: f64) -> Result<Option<String>, TelegramError>;
    fn execute(&self, request: &str) -> Result<Option<String>, TelegramError>;
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TdJsonStatus {
    pub loaded: bool,
    pub path: Option<String>,
    pub error: Option<String>,
}

type CreateFn = unsafe extern "C" fn() -> i32;
type SendFn = unsafe extern "C" fn(i32, *const c_char);
type ReceiveFn = unsafe extern "C" fn(f64) -> *const c_char;
type ExecuteFn = unsafe extern "C" fn(*const c_char) -> *const c_char;

/// 通过 `libloading` 动态加载 TDLib（`td_create_client_id` / `td_send` /
/// `td_receive` / `td_execute`）。未安装 TDLib 时只返回错误，不阻止程序链接。
///
/// 注意：`td_receive` 返回的字符串归 TDLib 所有，须在下次调用前复制；
/// `td_execute` 返回的字符串同样立即复制为 Rust `String`。
pub struct DynamicTdJson {
    _library: libloading::Library,
    create: CreateFn,
    send: SendFn,
    receive: ReceiveFn,
    execute: ExecuteFn,
    path: String,
}

// `Library` 与函数指针只读使用；跨线程调用由 TDLib 自身按 client_id 保证。
unsafe impl Send for DynamicTdJson {}
unsafe impl Sync for DynamicTdJson {}

impl DynamicTdJson {
    pub fn load(path: impl AsRef<Path>) -> Result<Self, TelegramError> {
        let path_ref = path.as_ref();
        let path_text = path_ref.display().to_string();
        let library = unsafe { libloading::Library::new(path_ref) }.map_err(|error| {
            TelegramError::Runtime(format!("无法加载 TDLib 动态库 {}：{}", path_text, error))
        })?;
        unsafe {
            let create = *library
                .get::<CreateFn>(b"td_create_client_id\0")
                .map_err(|error| symbol_error(&path_text, "td_create_client_id", error))?;
            let send = *library
                .get::<SendFn>(b"td_send\0")
                .map_err(|error| symbol_error(&path_text, "td_send", error))?;
            let receive = *library
                .get::<ReceiveFn>(b"td_receive\0")
                .map_err(|error| symbol_error(&path_text, "td_receive", error))?;
            let execute = *library
                .get::<ExecuteFn>(b"td_execute\0")
                .map_err(|error| symbol_error(&path_text, "td_execute", error))?;
            Ok(Self {
                _library: library,
                create,
                send,
                receive,
                execute,
                path: path_text,
            })
        }
    }

    /// 尝试常见动态库文件名；可用 `HV_TDJSON_PATH` 指定绝对路径。
    pub fn load_default() -> Result<Self, TelegramError> {
        #[cfg(target_os = "ios")]
        {
            Err(TelegramError::Runtime(
                "iOS 禁止应用动态加载未签名的 tdjson 动态库；请在宿主 Xcode 工程中静态集成 TDLib，并由平台壳持有 TdClientSession。".to_string(),
            ))
        }
        #[cfg(target_env = "ohos")]
        {
            Err(TelegramError::Runtime(
                "HarmonyOS NEXT 应用沙盒不允许动态加载未签名的 tdjson 动态库；请在宿主 HarmonyOS 工程中静态集成 TDLib，并由平台壳持有 TdClientSession。".to_string(),
            ))
        }
        #[cfg(not(any(target_os = "ios", target_env = "ohos")))]
        {
            if let Ok(path) = std::env::var("HV_TDJSON_PATH") {
                if !path.trim().is_empty() {
                    return Self::load(path);
                }
            }
            #[cfg(target_os = "windows")]
            let names = ["tdjson.dll", "tdjson"];
            #[cfg(target_os = "macos")]
            let names = ["libtdjson.dylib", "libtdjson.dylib.1.8.0", "tdjson"];
            #[cfg(all(unix, not(target_os = "macos")))]
            let names = ["libtdjson.so", "libtdjson.so.1.8.0", "libtdjson"];
            #[cfg(not(any(unix, target_os = "windows")))]
            let names = ["tdjson"];

            let mut last_error = String::from("未尝试加载 TDLib。");
            for name in names {
                match Self::load(name) {
                    Ok(library) => return Ok(library),
                    Err(error) => last_error = error.to_string(),
                }
            }
            Err(TelegramError::Runtime(last_error))
        }
    }

    pub fn detect() -> TdJsonStatus {
        match Self::load_default() {
            Ok(library) => TdJsonStatus {
                loaded: true,
                path: Some(library.path.clone()),
                error: None,
            },
            Err(error) => TdJsonStatus {
                loaded: false,
                path: None,
                error: Some(error.to_string()),
            },
        }
    }

    pub fn path(&self) -> &str {
        &self.path
    }
}

fn symbol_error(path: &str, symbol: &str, error: libloading::Error) -> TelegramError {
    TelegramError::Runtime(format!(
        "TDLib 动态库 {} 缺少符号 {}：{}",
        path, symbol, error
    ))
}

impl TdJsonApi for DynamicTdJson {
    fn create_client_id(&self) -> Result<i32, TelegramError> {
        let id = unsafe { (self.create)() };
        if id < 0 {
            return Err(TelegramError::Runtime(format!(
                "TDLib 创建客户端失败（client_id={}）。",
                id
            )));
        }
        Ok(id)
    }

    fn send(&self, client_id: i32, request: &str) -> Result<(), TelegramError> {
        let text = CString::new(request)
            .map_err(|_| TelegramError::Runtime("TDLib 请求包含 NUL 字符。".to_string()))?;
        unsafe { (self.send)(client_id, text.as_ptr()) };
        Ok(())
    }

    fn receive(&self, timeout_seconds: f64) -> Result<Option<String>, TelegramError> {
        let pointer = unsafe { (self.receive)(timeout_seconds) };
        if pointer.is_null() {
            return Ok(None);
        }
        let text = unsafe { CStr::from_ptr(pointer) }
            .to_string_lossy()
            .into_owned();
        Ok(Some(text))
    }

    fn execute(&self, request: &str) -> Result<Option<String>, TelegramError> {
        let text = CString::new(request)
            .map_err(|_| TelegramError::Runtime("TDLib 请求包含 NUL 字符。".to_string()))?;
        let pointer = unsafe { (self.execute)(text.as_ptr()) };
        if pointer.is_null() {
            return Ok(None);
        }
        let value = unsafe { CStr::from_ptr(pointer) }
            .to_string_lossy()
            .into_owned();
        Ok(Some(value))
    }
}
