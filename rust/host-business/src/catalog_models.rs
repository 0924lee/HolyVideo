use crate::source_variants::SourceVariant;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct VideoAsset {
    #[serde(default)]
    pub media_key: String,
    #[serde(default)]
    pub media_type: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub duration_label: String,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub preview_image_url: String,
    #[serde(default)]
    pub mp4_url: String,
    #[serde(default)]
    pub bit_rate: i32,
    #[serde(default)]
    pub account: String,
    #[serde(default)]
    pub post_url: String,
    #[serde(default)]
    pub caption: String,
    #[serde(default)]
    pub created_at_shanghai: String,
    #[serde(default)]
    pub possibly_sensitive: bool,
    #[serde(default)]
    pub variants: Vec<SourceVariant>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PostRecord {
    #[serde(default)]
    pub account: String,
    #[serde(default)]
    pub post_id: String,
    #[serde(default)]
    pub post_url: String,
    #[serde(default)]
    pub caption: String,
    #[serde(default)]
    pub created_at_shanghai: String,
    #[serde(default)]
    pub duration_label: String,
    #[serde(default)]
    pub possibly_sensitive: bool,
    #[serde(default)]
    pub videos: Vec<VideoAsset>,
}

pub fn directly_playable(media_type: &str, url: &str) -> bool {
    url.starts_with("http://")
        || url.starts_with("https://")
        || media_type == "telegram"
        || media_type == "pikpak"
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct FeedClip {
    pub item_key: String,
    pub post_id: String,
    pub media_key: String,
    pub account: String,
    pub post_url: String,
    pub caption: String,
    pub created_at_shanghai: String,
    pub created_at_epoch_ms: i64,
    pub possibly_sensitive: bool,
    pub media_type: String,
    pub duration_ms: i64,
    pub duration_label: String,
    pub width: i32,
    pub height: i32,
    pub preview_image_url: String,
    pub mp4_url: String,
    pub bit_rate: i32,
    #[serde(default)]
    pub variants: Vec<SourceVariant>,
    #[serde(default)]
    pub sort_index: i32,
}

impl FeedClip {
    pub fn playable(&self) -> bool {
        directly_playable(&self.media_type, &self.mp4_url)
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct ParsedFile {
    pub suggested_name: String,
    pub format: String,
    pub posts: Vec<PostRecord>,
    pub warnings: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct ClipBuild {
    pub clips: Vec<FeedClip>,
    pub duplicates_skipped: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct SourceDocument {
    #[serde(default)]
    pub raw_text: String,
    #[serde(default)]
    pub posts: Vec<PostRecord>,
    #[serde(default)]
    pub display_title: String,
    #[serde(default)]
    pub catalog_name: String,
    #[serde(default)]
    pub stored_platform: String,
    #[serde(default)]
    pub stored_accounts: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ResolvedSource {
    pub kind: String,
    pub handles: Vec<String>,
    pub message: String,
    pub platform: String,
}
