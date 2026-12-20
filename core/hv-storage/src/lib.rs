//! 持久化与平台安全存储抽象。
//!
//! `schema` 中的表结构与迁移步骤对照 HolyVideo Android 端 Room 数据库
//! （`HolyVideoDatabase.kt`，version 10）；跨端额外增加 `settings` 表用于
//! 原先保存在 DataStore 的偏好设置。`secrets` 提供三端系统钥匙串实现的
//! 统一 trait（Windows Credential Locker / iOS Keychain / 鸿蒙 HUKS）以及
//! 测试用内存实现。

mod database;
pub mod schema;
pub mod secrets;

pub use database::Database;
pub use secrets::{MemorySecretStore, SecretStore};
