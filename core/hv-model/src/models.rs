use serde::{Deserialize, Serialize};

/// Android `CatalogEntity` 的跨端等价记录（camelCase JSON 与 Room 列同名）。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct CatalogRecord {
    pub id: String,
    pub name: String,
    pub source_kind: String,
    pub file_name: String,
    pub stored_path: String,
    pub imported_at: i64,
    pub clip_count: i32,
    pub playable_count: i32,
    #[serde(default)]
    pub custom_name: String,
    #[serde(default)]
    pub source_platform: String,
    #[serde(default)]
    pub source_accounts: String,
    #[serde(default)]
    pub refreshed_at: i64,
    #[serde(default)]
    pub cover_url: String,
    #[serde(default)]
    pub list_order: i32,
}

impl CatalogRecord {
    pub fn display_title(&self) -> String {
        let custom = self.custom_name.trim();
        if custom.is_empty() {
            self.name.clone()
        } else {
            custom.to_string()
        }
    }

    pub fn source_handles(&self) -> Vec<String> {
        decode_accounts(&self.source_accounts)
    }
}

/// 与 Android `decodeAccounts` 一致：按换行/逗号/空格拆分，去掉 @，去重（忽略大小写）。
pub fn decode_accounts(raw: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for part in raw.split(|c: char| c == '\n' || c == ',' || c == ' ' || c == '\u{ff0c}') {
        let cleaned = part.trim().trim_start_matches('@');
        if cleaned.is_empty() || cleaned.len() > 15 {
            continue;
        }
        if !cleaned
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '_')
        {
            continue;
        }
        let key = cleaned.to_lowercase();
        if seen.insert(key) {
            out.push(cleaned.to_string());
        }
    }
    out
}

/// Android `ClipEntity` 的跨端等价记录。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ClipRecord {
    pub catalog_id: String,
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
    pub sort_index: i32,
    #[serde(default)]
    pub variants_json: String,
}

/// Android `PlayableEntity` 的跨端等价记录。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PlayableRecord {
    pub post_id: String,
    pub media_key: String,
    pub account: String,
    pub post_url: String,
    pub caption: String,
    pub created_at_shanghai: String,
    pub possibly_sensitive: bool,
    pub media_type: String,
    pub duration_ms: i64,
    pub duration_label: String,
    pub width: i32,
    pub height: i32,
    pub preview_image_url: String,
    pub mp4_url: String,
    pub bit_rate: i32,
    pub updated_at: i64,
    #[serde(default)]
    pub variants_json: String,
}

/// Android `FavoriteEntity` 的跨端等价记录。只保存在本地，不回写站点。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct Favorite {
    pub site_key: String,
    pub drama_id: String,
    pub title: String,
    pub cover_url: String,
    pub rating: String,
    pub category_tag: String,
    pub total_episodes: i32,
    #[serde(default = "minus_one")]
    pub finished: i32,
    #[serde(default)]
    pub stream: String,
    pub created_at: i64,
}

fn minus_one() -> i32 {
    -1
}

/// Android `WatchHistoryEntity` 的跨端等价记录。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct History {
    pub site_key: String,
    pub drama_id: String,
    pub title: String,
    pub cover_url: String,
    pub episode_index: i32,
    pub episode_title: String,
    pub line_index: i32,
    pub line_name: String,
    pub total_episodes: i32,
    pub position_ms: i64,
    pub duration_ms: i64,
    pub last_watched_at: i64,
    #[serde(default)]
    pub stream: String,
    #[serde(default)]
    pub score: String,
    #[serde(default)]
    pub category_tag: String,
    #[serde(default = "minus_one")]
    pub finished: i32,
}

/// Android `PluginSourceEntity` 的跨端等价记录。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PluginSource {
    pub catalog_id: String,
    pub manifest_id: String,
    pub version: String,
    pub api_version: String,
    pub capabilities: String,
    pub origins: String,
    pub media_origins: String,
    pub publish_origins: String,
    pub update_urls: String,
    pub installed_at: i64,
    pub source_url: String,
    pub previous_version: String,
    pub active_origin: String,
    pub cover_algorithm: String,
    pub cover_key: String,
    pub cover_iv: String,
}

/// Android `PluginStorageEntity` 的跨端等价记录。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PluginStorageEntry {
    pub plugin_id: String,
    pub key: String,
    pub value: String,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn account_decoding_matches_android() {
        assert_eq!(
            decode_accounts("@alice\nbob, alice\nalice_2\nbad!name\n@"),
            vec!["alice", "bob", "alice_2"]
        );
        assert!(decode_accounts("  ").is_empty());
        assert_eq!(decode_accounts("a b"), vec!["a", "b"]);
    }

    #[test]
    fn record_json_uses_room_field_names() {
        let record = PluginSource {
            catalog_id: "plugin.x".into(),
            manifest_id: "com.example.x".into(),
            media_origins: "https://cdn.example".into(),
            ..Default::default()
        };
        let value = serde_json::to_value(&record).unwrap();
        assert_eq!(value["catalogId"], "plugin.x");
        assert_eq!(value["manifestId"], "com.example.x");
        assert_eq!(value["mediaOrigins"], "https://cdn.example");
        let back: PluginSource = serde_json::from_value(value).unwrap();
        assert_eq!(back, record);
    }
}
