//! 统一领域模型与 HolyVideo 目录 JSON 兼容层。
//!
//! 目录 JSON 的真实字段以 Android 端 `CatalogParsers.kt` / `CatalogExport.kt`
//! 与 `XCatalogWriter.kt` 为准：`meta` + `posts[]` + `posts[].videos[]`，视频项
//! 包含 `media_type`、`duration_ms`、`duration`、`preview_image_url`、
//! `best_mp4_url`、`best_mp4_bit_rate`、`variants` 等。解析时接受 Android
//! 端读取的所有别名，序列化时输出规范字段；未知字段通过 `extra` map 保留，
//! 因此未知字段在反序列化再序列化后不会丢失。

mod catalog;
mod error;
mod models;
mod time;

pub use catalog::{
    clean_label, directly_playable, normalize_variants, Catalog, CatalogMeta, ClipBuild, FeedClip,
    Post, SourceVariant, VideoItem,
};
pub use error::AppError;
pub use models::{
    decode_accounts, CatalogRecord, ClipRecord, Favorite, History, PlayableRecord, PluginSource,
    PluginStorageEntry,
};
pub use time::{
    duration_label_to_millis, format_clock, parse_epoch_millis, shanghai_now_seconds,
    shanghai_time, utc_to_shanghai,
};
