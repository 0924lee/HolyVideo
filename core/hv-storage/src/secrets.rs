use std::collections::HashMap;
use std::sync::Mutex;

use hv_model::AppError;

/// 三端系统钥匙串统一抽象。
///
/// 平台壳实现提示：
/// - Windows（WinUI 3）：Windows Credential Locker `CredWriteW/CredReadW/CredDeleteW`，
///   targetName 使用 `{service}:{account}`，`CRED_TYPE_GENERIC`，持久化范围 `CRED_PERSIST_LOCAL_MACHINE` 或用户级。
/// - iOS（SwiftUI）：Security.framework Keychain，`kSecClassGenericPassword`，
///   `kSecAttrService = service`、`kSecAttrAccount = account`，写入 `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`。
/// - 鸿蒙（ArkUI / ohos-rs）：HUKS 生成/派生设备密钥后加密保存到 Preferences/RelationalStore，
///   或使用 Asset Store（若目标 API 可用）；别名使用 `{service}/{account}`。
///
/// 密钥字节由调用方按需加解密（或由平台实现透明保护）；禁止明文落盘。
pub trait SecretStore: Send + Sync {
    fn set(&self, service: &str, account: &str, secret: &[u8]) -> Result<(), AppError>;
    fn get(&self, service: &str, account: &str) -> Result<Option<Vec<u8>>, AppError>;
    fn delete(&self, service: &str, account: &str) -> Result<bool, AppError>;
}

/// 内置服务名常量（与 Android 加密文件/键的用途一一对应）。
pub const SERVICE_X_COOKIES: &str = "holyvideo.x.cookies";
pub const SERVICE_PIKPAK: &str = "holyvideo.pikpak";
pub const SERVICE_TELEGRAM: &str = "holyvideo.telegram";
pub const SERVICE_PARK_SESSION: &str = "holyvideo.park.session";

pub(crate) fn validate_key(service: &str, account: &str) -> Result<(), AppError> {
    if service.trim().is_empty() {
        return Err(AppError::InvalidInput("服务名不能为空。".to_string()));
    }
    if account.trim().is_empty() {
        return Err(AppError::InvalidInput("账号名不能为空。".to_string()));
    }
    if service.len() > 256 || account.len() > 256 {
        return Err(AppError::InvalidInput("服务名或账号名过长。".to_string()));
    }
    if service.contains('\0') || account.contains('\0') {
        return Err(AppError::InvalidInput("密钥名称包含非法字符。".to_string()));
    }
    Ok(())
}

/// 测试与无系统钥匙串环境使用的内存实现；真实语义与平台实现一致（覆盖、删除、隔离）。
#[derive(Debug, Default)]
pub struct MemorySecretStore {
    values: Mutex<HashMap<(String, String), Vec<u8>>>,
}

impl MemorySecretStore {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn len(&self) -> usize {
        self.values.lock().map(|guard| guard.len()).unwrap_or(0)
    }

    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
}

impl SecretStore for MemorySecretStore {
    fn set(&self, service: &str, account: &str, secret: &[u8]) -> Result<(), AppError> {
        validate_key(service, account)?;
        let mut guard = self
            .values
            .lock()
            .map_err(|_| AppError::Storage("安全存储锁已损坏。".to_string()))?;
        guard.insert((service.to_string(), account.to_string()), secret.to_vec());
        Ok(())
    }

    fn get(&self, service: &str, account: &str) -> Result<Option<Vec<u8>>, AppError> {
        validate_key(service, account)?;
        let guard = self
            .values
            .lock()
            .map_err(|_| AppError::Storage("安全存储锁已损坏。".to_string()))?;
        Ok(guard
            .get(&(service.to_string(), account.to_string()))
            .cloned())
    }

    fn delete(&self, service: &str, account: &str) -> Result<bool, AppError> {
        validate_key(service, account)?;
        let mut guard = self
            .values
            .lock()
            .map_err(|_| AppError::Storage("安全存储锁已损坏。".to_string()))?;
        Ok(guard
            .remove(&(service.to_string(), account.to_string()))
            .is_some())
    }
}
