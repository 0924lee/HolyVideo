use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

use regex::Regex;
use serde::{Deserialize, Deserializer, Serialize, Serializer};
use serde_json::{Map, Value};

use crate::error::AppError;
use crate::time::{duration_label_to_millis, format_clock, parse_epoch_millis};

/// 视频源变体。字段名与 Android `SourceVariant` 及目录 JSON variants 字段兼容。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, Default)]
pub struct SourceVariant {
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub url: String,
    pub width: i32,
    pub height: i32,
    #[serde(rename = "bitRate", alias = "bit_rate", alias = "bitrate")]
    pub bit_rate: i32,
    #[serde(
        rename = "contentType",
        alias = "content_type",
        alias = "mime_type",
        alias = "mime",
        default,
        skip_serializing_if = "String::is_empty"
    )]
    pub content_type: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub label: String,
    #[serde(alias = "mediaId", default, skip_serializing_if = "Option::is_none")]
    pub media_id: Option<String>,
    #[serde(default, skip_serializing_if = "is_false")]
    pub original: bool,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

impl SourceVariant {
    pub fn http(url: impl Into<String>, width: i32, height: i32, bit_rate: i32) -> Self {
        SourceVariant {
            url: url.into(),
            width,
            height,
            bit_rate,
            content_type: String::new(),
            label: String::new(),
            media_id: None,
            original: false,
            extra: Map::new(),
        }
    }

    pub fn short_side(&self) -> i32 {
        if self.width > 0 && self.height > 0 {
            self.width.min(self.height)
        } else if self.width > 0 {
            self.width
        } else {
            self.height
        }
    }

    pub fn pixel_count(&self) -> i64 {
        if self.width > 0 && self.height > 0 {
            self.width as i64 * self.height as i64
        } else {
            0
        }
    }

    pub fn playlist(&self) -> bool {
        let kind = self.content_type.to_lowercase();
        kind.contains("mpegurl")
            || kind.contains("dash")
            || self.url.to_lowercase().contains(".m3u8")
            || self.url.to_lowercase().contains(".mpd")
    }

    pub fn audio_only(&self) -> bool {
        self.content_type.to_lowercase().starts_with("audio")
    }
}

/// 一个视频资产。对应 Android `VideoAsset` 与目录 JSON `posts[].videos[]`。
#[derive(Debug, Clone, PartialEq, Serialize, Default)]
pub struct VideoItem {
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub media_key: String,
    pub media_type: String,
    pub duration_ms: i64,
    #[serde(rename = "duration", default, skip_serializing_if = "String::is_empty")]
    pub duration_label: String,
    pub width: i32,
    pub height: i32,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub preview_image_url: String,
    #[serde(rename = "best_mp4_url", default, skip_serializing_if = "String::is_empty")]
    pub mp4_url: String,
    #[serde(rename = "best_mp4_bit_rate")]
    pub bit_rate: i32,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub account: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub post_url: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub caption: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub created_at_shanghai: String,
    #[serde(default, skip_serializing_if = "is_false")]
    pub possibly_sensitive: bool,
    #[serde(default)]
    pub variants: Vec<SourceVariant>,
    /// 保留未知字段（pikpak、telegram、mime_type 等）。
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

/// 帖子。对应 Android `PostRecord` 与目录 JSON `posts[]`。
#[derive(Debug, Clone, PartialEq, Serialize, Default)]
pub struct Post {
    pub account: String,
    #[serde(rename = "id")]
    pub post_id: String,
    #[serde(rename = "url")]
    pub post_url: String,
    pub caption: String,
    pub created_at_shanghai: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub duration_label: String,
    #[serde(default, skip_serializing_if = "is_false")]
    pub possibly_sensitive: bool,
    pub videos: Vec<VideoItem>,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

/// 目录 meta。对应 Android `meta` 对象。
#[derive(Debug, Clone, PartialEq, Serialize, Default)]
pub struct CatalogMeta {
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub name: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub account: String,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub accounts: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub post_count: Option<u64>,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub source: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub folder_id: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub folder_path: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub note: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub collected_at_shanghai: String,
    #[serde(flatten)]
    pub extra: Map<String, Value>,
}

/// 统一目录文档（`meta` + `posts`）。
#[derive(Debug, Clone, Default)]
pub struct Catalog {
    pub meta: CatalogMeta,
    pub posts: Vec<Post>,
    pub extra: Map<String, Value>,
    pub warnings: Vec<String>,
}

impl PartialEq for Catalog {
    fn eq(&self, other: &Self) -> bool {
        self.meta == other.meta && self.posts == other.posts && self.extra == other.extra
    }
}

impl Serialize for Catalog {
    fn serialize<S>(&self, serializer: S) -> Result<S::Ok, S::Error>
    where
        S: Serializer,
    {
        use serde::ser::SerializeMap;
        let mut map = serializer.serialize_map(Some(2 + self.extra.len()))?;
        map.serialize_entry("meta", &self.meta)?;
        map.serialize_entry("posts", &self.posts)?;
        for (key, value) in &self.extra {
            map.serialize_entry(key, value)?;
        }
        map.end()
    }
}

impl<'de> Deserialize<'de> for Catalog {
    fn deserialize<D>(deserializer: D) -> Result<Self, D::Error>
    where
        D: Deserializer<'de>,
    {
        let value = Value::deserialize(deserializer)?;
        Catalog::from_value(value).map_err(serde::de::Error::custom)
    }
}

/// `CatalogJoiner` 展开后的条目（对应 Android `FeedClip`）。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, Default)]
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
    pub variants: Vec<SourceVariant>,
    pub sort_index: i32,
}

impl FeedClip {
    pub fn playable(&self) -> bool {
        directly_playable(&self.media_type, &self.mp4_url)
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ClipBuild {
    pub clips: Vec<FeedClip>,
    pub duplicates_skipped: usize,
}

/// 与 Android `directlyPlayable` 一致。
pub fn directly_playable(media_type: &str, url: &str) -> bool {
    url.starts_with("http://")
        || url.starts_with("https://")
        || media_type == "telegram"
        || media_type == "pikpak"
}

fn is_false(value: &bool) -> bool {
    !*value
}

/// 保留 JSON 对象剩余字段的解析辅助器。
struct RawObj {
    map: Map<String, Value>,
}

impl RawObj {
    fn new(value: Value) -> Option<Self> {
        match value {
            Value::Object(map) => Some(RawObj { map }),
            _ => None,
        }
    }

    fn take_text(&mut self, keys: &[&str]) -> String {
        let mut found = String::new();
        for key in keys {
            if let Some(value) = self.map.remove(*key) {
                let text = value_text(&value);
                if found.is_empty() && !text.is_empty() {
                    found = text;
                }
            }
        }
        found
    }

    fn take_bool(&mut self, keys: &[&str]) -> bool {
        let mut result = false;
        for key in keys {
            if let Some(value) = self.map.remove(*key) {
                if value_bool(&value) {
                    result = true;
                }
            }
        }
        result
    }

    fn take_i64(&mut self, keys: &[&str]) -> Option<i64> {
        let mut found = None;
        for key in keys {
            if let Some(value) = self.map.remove(*key) {
                if found.is_none() {
                    found = value_i64(&value);
                }
            }
        }
        found
    }

    fn take_u32(&mut self, keys: &[&str]) -> i32 {
        self.take_i64(keys)
            .map(|value| value.coerce_u32())
            .unwrap_or(0)
    }

    fn take_array(&mut self, keys: &[&str]) -> Option<Vec<Value>> {
        let mut found = None;
        for key in keys {
            if let Some(value) = self.map.remove(*key) {
                if found.is_none() {
                    if let Value::Array(items) = value {
                        found = Some(items);
                    }
                }
            }
        }
        found
    }

    fn take_object(&mut self, keys: &[&str]) -> Option<RawObj> {
        let mut found = None;
        for key in keys {
            if let Some(value) = self.map.remove(*key) {
                if found.is_none() {
                    if let Value::Object(map) = value {
                        found = Some(RawObj { map });
                    }
                }
            }
        }
        found
    }

    fn peek_object(&self, key: &str) -> Option<&Map<String, Value>> {
        self.map.get(key).and_then(|value| value.as_object())
    }

    fn into_extra(self) -> Map<String, Value> {
        self.map
    }
}

trait CoerceI32 {
    fn coerce_u32(self) -> i32;
}

impl CoerceI32 for i64 {
    fn coerce_u32(self) -> i32 {
        if self <= 0 {
            0
        } else if self > i32::MAX as i64 {
            i32::MAX
        } else {
            self as i32
        }
    }
}

fn value_text(value: &Value) -> String {
    match value {
        Value::Null => String::new(),
        Value::String(text) => text.clone(),
        Value::Bool(flag) => flag.to_string(),
        Value::Number(number) => number.to_string(),
        Value::Array(_) | Value::Object(_) => String::new(),
    }
}

fn value_bool(value: &Value) -> bool {
    match value {
        Value::Bool(flag) => *flag,
        Value::String(text) => text == "1" || text.eq_ignore_ascii_case("true"),
        Value::Number(number) => number.as_i64() == Some(1),
        _ => false,
    }
}

fn value_i64(value: &Value) -> Option<i64> {
    match value {
        Value::Number(number) => number
            .as_i64()
            .or_else(|| number.as_u64().map(|v| v as i64))
            .or_else(|| number.as_f64().map(|v| v as i64)),
        Value::String(text) => text
            .trim()
            .parse::<i64>()
            .ok()
            .or_else(|| text.trim().parse::<f64>().ok().map(|v| v as i64)),
        _ => None,
    }
}

fn json_long(map: &Map<String, Value>, keys: &[&str]) -> i64 {
    for key in keys {
        if let Some(value) = map.get(*key) {
            if let Some(number) = value_i64(value) {
                return number;
            }
        }
    }
    0
}


fn json_string(map: &Map<String, Value>, keys: &[&str]) -> String {
    for key in keys {
        if let Some(value) = map.get(*key) {
            let text = value_text(value);
            if !text.is_empty() {
                return text;
            }
        }
    }
    String::new()
}

fn status_regexes() -> &'static (Regex, Regex) {
    static REGEXES: OnceLock<(Regex, Regex)> = OnceLock::new();
    REGEXES.get_or_init(|| {
        let short = Regex::new(
            r"(?i)https?://(?:www\.)?(?:mobile\.)?(?:x|twitter|fxtwitter|vxtwitter)\.com/(?:i/(?:web/)?)?status/(\d+)",
        )
        .expect("status regex");
        let named = Regex::new(
            r"(?i)https?://(?:www\.)?(?:mobile\.)?(?:x|twitter|fxtwitter|vxtwitter)\.com/([^/\s?#)]+)/status/(\d+)",
        )
        .expect("status regex");
        (short, named)
    })
}

/// 与 Android `CatalogParsers.parseStatus` 一致，返回 (用户, 状态 id)。
pub fn parse_status(raw: &str) -> Option<(String, String)> {
    if raw.trim().is_empty() {
        return None;
    }
    let (short, named) = status_regexes();
    if let Some(captures) = short.captures(raw) {
        let id = captures.get(1)?.as_str().to_string();
        if !id.is_empty() {
            return Some((String::new(), id));
        }
    }
    if let Some(captures) = named.captures(raw) {
        let user = captures.get(1)?.as_str().to_string();
        let id = captures.get(2)?.as_str().to_string();
        if !id.is_empty() {
            return Some((user, id));
        }
    }
    None
}

pub fn clean_account(raw: &str) -> String {
    raw.trim().trim_start_matches('@').trim().to_string()
}

fn decode_entities(value: &str) -> String {
    value
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
}

fn clean_caption(raw: &str) -> String {
    let decoded = decode_entities(raw);
    collapse_whitespace(&decoded).trim().to_string()
}

fn collapse_whitespace(text: &str) -> String {
    static RE: OnceLock<Regex> = OnceLock::new();
    let re = RE.get_or_init(|| Regex::new(r"\s+").expect("whitespace regex"));
    re.replace_all(text, " ").into_owned()
}

pub fn canonical_post_url(account: &str, post_id: &str, raw: &str) -> String {
    let status = parse_status(raw);
    let id = status
        .as_ref()
        .map(|(_, id)| id.as_str())
        .filter(|id| !id.is_empty())
        .or_else(|| {
            if !post_id.is_empty() && post_id.chars().all(|c| c.is_ascii_digit()) {
                Some(post_id)
            } else {
                None
            }
        });
    let Some(id) = id else {
        return raw.trim().to_string();
    };
    let user = {
        let cleaned = clean_account(account);
        if cleaned.is_empty() {
            status
                .as_ref()
                .map(|(user, _)| user.clone())
                .unwrap_or_default()
        } else {
            cleaned
        }
    };
    if user.is_empty() {
        format!("https://x.com/i/status/{}", id)
    } else {
        format!("https://x.com/{}/status/{}", user, id)
    }
}

/// 与 Android `SourceVariants.cleanLabel` 一致。
pub fn clean_label(raw: &str) -> String {
    let text = raw.trim();
    if text.is_empty() || text.chars().count() > 24 {
        return String::new();
    }
    if text.contains("://") || text.contains('/') {
        return String::new();
    }
    let lower = text.to_lowercase();
    if matches!(lower.as_str(), "video" | "mp4" | "hls") {
        return String::new();
    }
    text.to_string()
}

fn retained_variant_url(url: &str) -> bool {
    url.starts_with("http://") || url.starts_with("https://") || url.starts_with("holyvideo-pp://")
}

fn enrich_variant(mut variant: SourceVariant) -> SourceVariant {
    if variant.width > 0 && variant.height > 0 {
        return variant;
    }
    static SIZE_RE: OnceLock<Regex> = OnceLock::new();
    let re = SIZE_RE.get_or_init(|| Regex::new(r"/(\d{2,5})x(\d{2,5})/").expect("size regex"));
    if let Some(captures) = re.captures(&variant.url) {
        if variant.width <= 0 {
            variant.width = captures
                .get(1)
                .and_then(|m| m.as_str().parse::<i32>().ok())
                .unwrap_or(0);
        }
        if variant.height <= 0 {
            variant.height = captures
                .get(2)
                .and_then(|m| m.as_str().parse::<i32>().ok())
                .unwrap_or(0);
        }
    }
    variant
}

fn richer_variant(first: &SourceVariant, second: &SourceVariant) -> SourceVariant {
    SourceVariant {
        url: first.url.clone(),
        width: first.width.max(second.width),
        height: first.height.max(second.height),
        bit_rate: first.bit_rate.max(second.bit_rate),
        content_type: if first.content_type.is_empty() {
            second.content_type.clone()
        } else {
            first.content_type.clone()
        },
        label: if first.label.is_empty() {
            second.label.clone()
        } else {
            first.label.clone()
        },
        media_id: first.media_id.clone().or_else(|| second.media_id.clone()),
        original: first.original || second.original,
        extra: first.extra.clone(),
    }
}

/// 与 Android `SourceVariants.normalize` 一致。
pub fn normalize_variants(
    raw: Vec<SourceVariant>,
    best_url: &str,
    width: i32,
    height: i32,
    bit_rate: i32,
) -> Vec<SourceVariant> {
    let mut merged: Vec<SourceVariant> = Vec::new();
    let mut index: HashMap<String, usize> = HashMap::new();

    fn add_variant(
        merged: &mut Vec<SourceVariant>,
        index: &mut HashMap<String, usize>,
        variant: SourceVariant,
    ) {
        if !retained_variant_url(&variant.url) {
            return;
        }
        let enriched = enrich_variant(variant);
        if let Some(&position) = index.get(&enriched.url) {
            merged[position] = richer_variant(&merged[position], &enriched);
        } else {
            index.insert(enriched.url.clone(), merged.len());
            merged.push(enriched);
        }
    }

    for variant in raw {
        add_variant(&mut merged, &mut index, variant);
    }
    if (best_url.starts_with("http://") || best_url.starts_with("https://"))
        && !index.contains_key(best_url)
    {
        add_variant(
            &mut merged,
            &mut index,
            SourceVariant {
                url: best_url.to_string(),
                width,
                height,
                bit_rate,
                content_type: "video/mp4".to_string(),
                ..Default::default()
            },
        );
    }
    if let Some(&position) = index.get(best_url) {
        let current = merged[position].clone();
        merged[position] = current.with_defaults(width, height, bit_rate);
    }

    let progressive: Vec<SourceVariant> = merged
        .iter()
        .filter(|v| !v.playlist() && !v.audio_only())
        .cloned()
        .collect();
    let mut chosen: Vec<SourceVariant> = if !progressive.is_empty() {
        progressive
    } else {
        merged
            .iter()
            .filter(|v| !v.audio_only())
            .cloned()
            .collect()
    };
    chosen.sort_by(|a, b| {
        b.pixel_count()
            .cmp(&a.pixel_count())
            .then_with(|| b.short_side().cmp(&a.short_side()))
            .then_with(|| b.bit_rate.cmp(&a.bit_rate))
            .then_with(|| a.url.cmp(&b.url))
    });
    chosen
}

impl SourceVariant {
    fn with_defaults(mut self, width: i32, height: i32, bit_rate: i32) -> Self {
        if self.width <= 0 {
            self.width = width.max(0);
        }
        if self.height <= 0 {
            self.height = height.max(0);
        }
        if self.bit_rate <= 0 {
            self.bit_rate = bit_rate.max(0);
        }
        if self.content_type.is_empty() {
            self.content_type = "video/mp4".to_string();
        }
        self
    }
}

fn parse_dimension(text: &str, width: &mut i32, height: &mut i32) {
    static RE: OnceLock<Regex> = OnceLock::new();
    let re = RE.get_or_init(|| Regex::new(r"(\d{2,5})\s*[xX×]\s*(\d{2,5})").expect("dim regex"));
    if let Some(captures) = re.captures(text) {
        if *width <= 0 {
            *width = captures
                .get(1)
                .and_then(|m| m.as_str().parse::<i32>().ok())
                .unwrap_or(0);
        }
        if *height <= 0 {
            *height = captures
                .get(2)
                .and_then(|m| m.as_str().parse::<i32>().ok())
                .unwrap_or(0);
        }
    }
}

fn parse_variant(mut obj: RawObj) -> Option<SourceVariant> {
    let url = obj.take_text(&["url", "mp4_url", "src", "playback_url"]);
    if url.is_empty() {
        return None;
    }
    let mut width = obj.take_u32(&["width"]);
    let mut height = obj.take_u32(&["height"]);
    if width == 0 || height == 0 {
        let resolution = obj.take_text(&["resolution", "size", "dimensions"]);
        parse_dimension(&resolution, &mut width, &mut height);
    }
    let raw_type = obj.take_text(&["content_type", "contentType", "mime_type", "mime"]);
    let media_id = {
        let id = obj.take_text(&["media_id", "mediaId"]);
        if id.is_empty() {
            None
        } else {
            Some(id)
        }
    };
    let original = obj.take_bool(&["original"]);
    let label = clean_label(&obj.take_text(&["label", "name", "quality_label"]));
    Some(SourceVariant {
        url,
        width,
        height,
        bit_rate: obj.take_i64(&["bit_rate", "bitrate", "bitRate"]).unwrap_or(0).coerce_u32(),
        content_type: if raw_type.contains('/') { raw_type } else { String::new() },
        label,
        media_id,
        original,
        extra: obj.into_extra(),
    })
}

const UNRESERVED: &percent_encoding::AsciiSet = &percent_encoding::NON_ALPHANUMERIC
    .remove(b'-')
    .remove(b'.')
    .remove(b'_')
    .remove(b'~');

fn encode_component(value: &str) -> String {
    percent_encoding::utf8_percent_encode(value, UNRESERVED).to_string()
}

fn decode_component(value: &str) -> String {
    let replaced = value.replace('+', " ");
    percent_encoding::percent_decode_str(&replaced)
        .decode_utf8_lossy()
        .into_owned()
}

fn pikpak_media_key(pikpak: &Map<String, Value>) -> String {
    let gcid = json_string(pikpak, &["gcid", "hash"]);
    let file_id = json_string(pikpak, &["file_id", "fileId"]);
    if gcid.is_empty() || file_id.is_empty() {
        return String::new();
    }
    let media = json_string(pikpak, &["media_id", "mediaId"]);
    let folder = json_string(pikpak, &["folder_id", "folderId"]);
    let media = if media.is_empty() { "-".to_string() } else { media };
    format!(
        "pp1.{}.{}.{}.{}",
        encode_component(&gcid),
        encode_component(&file_id),
        encode_component(&media),
        encode_component(&folder)
    )
}

fn parse_pikpak_ref(raw: &str) -> Option<(String, String, Option<String>, String)> {
    let parts: Vec<&str> = raw.trim().split('.').collect();
    if parts.len() != 5 || parts[0] != "pp1" {
        return None;
    }
    let gcid = decode_component(parts[1]);
    let file_id = decode_component(parts[2]);
    let media = decode_component(parts[3]);
    let folder = decode_component(parts[4]);
    if gcid.is_empty() || file_id.is_empty() {
        return None;
    }
    let media_id = if media.is_empty() || media == "-" {
        None
    } else {
        Some(media)
    };
    Some((gcid, file_id, media_id, folder))
}

fn pikpak_stream_url(gcid: &str, file_id: &str, media_id: Option<&str>) -> String {
    let media = media_id.filter(|m| !m.is_empty()).unwrap_or("-");
    format!(
        "holyvideo-pp://{}/{}/{}",
        encode_component(gcid),
        encode_component(file_id),
        encode_component(media)
    )
}


fn read_pikpak_variants(
    obj: &mut RawObj,
    ref_key: Option<(&str, &str, Option<&str>, &str)>,
    width: i32,
    height: i32,
) -> Vec<SourceVariant> {
    let Some((gcid, file_id, _, _)) = ref_key else {
        // still consume variants so they don't duplicate into extra
        let _ = obj.take_array(&["variants"]);
        return Vec::new();
    };
    let rows = obj.take_array(&["variants"]).unwrap_or_default();
    let mut built = Vec::new();
    for row in rows {
        let Some(mut row_obj) = RawObj::new(row) else {
            continue;
        };
        let media = row_obj.take_text(&["media_id", "mediaId"]);
        let label_raw = row_obj.take_text(&["label", "name", "quality_label"]);
        let original = row_obj.take_bool(&["original"])
            || (media.is_empty() && label_raw == "原文件");
        let label = {
            let cleaned = clean_label(&label_raw);
            if !cleaned.is_empty() {
                cleaned
            } else if original {
                "原文件".to_string()
            } else {
                label_raw.chars().take(24).collect()
            }
        };
        let media_opt = if media.is_empty() { None } else { Some(media.as_str()) };
        let width = row_obj.take_u32(&["width"]);
        let height = row_obj.take_u32(&["height"]);
        let bit_rate = row_obj
            .take_i64(&["bit_rate", "bitrate", "bitRate"])
            .unwrap_or(0)
            .coerce_u32();
        built.push(SourceVariant {
            url: pikpak_stream_url(gcid, file_id, media_opt),
            width,
            height,
            bit_rate,
            content_type: if original { "video/mp4" } else { "video/mp2t" }.to_string(),
            label,
            media_id: Some(media),
            original,
            extra: row_obj.into_extra(),
        });
    }
    if !built.is_empty() {
        return built;
    }
    // fallback: one original variant
    let (gcid, file_id, media_id, _) = ref_key.unwrap();
    built.push(SourceVariant {
        url: pikpak_stream_url(gcid, file_id, media_id),
        width,
        height,
        bit_rate: 0,
        content_type: String::new(),
        label: "原文件".to_string(),
        media_id: media_id.map(|s| s.to_string()),
        original: true,
        extra: Map::new(),
    });
    built
}

fn parse_video(value: Value) -> Option<VideoItem> {
    let mut obj = RawObj::new(value)?;
    let declared_media = obj.take_text(&["media_type", "type"]);
    let telegram = obj.peek_object("telegram").and_then(|map| {
        let chat = json_long(map, &["chat_id", "chatId"]);
        let message = json_long(map, &["message_id", "messageId"]);
        if message > 0 {
            Some((chat, message))
        } else {
            None
        }
    });
    let pikpak_map = obj.peek_object("pikpak").cloned();
    let telegram_item = telegram.is_some() || declared_media.eq_ignore_ascii_case("telegram");
    let pikpak_item = !telegram_item
        && (pikpak_map.is_some() || declared_media.eq_ignore_ascii_case("pikpak"));

    let mp4 = obj.take_text(&["best_mp4_url", "mp4_url", "url"]);
    let raw_duration_label = obj.take_text(&["duration"]);
    let duration_ms = obj
        .take_i64(&["duration_ms", "durationMs"])
        .filter(|ms| *ms > 0)
        .unwrap_or_else(|| duration_label_to_millis(&raw_duration_label));
    let width = obj.take_u32(&["width"]);
    let height = obj.take_u32(&["height"]);
    let bit_rate = obj
        .take_i64(&["best_mp4_bit_rate", "bitrate", "bit_rate"])
        .unwrap_or(0)
        .coerce_u32();
    let preview = obj.take_text(&["preview_image_url", "preview", "poster", "thumb"]);
    let account = obj.take_text(&["account"]);
    let caption = obj.take_text(&["caption"]);
    let created = obj.take_text(&["created_at_shanghai"]);
    let sensitive = obj.take_bool(&["possibly_sensitive"]);
    let media_key_field = obj.take_text(&["media_key", "key"]);

    let pikpak_ref_str = pikpak_map
        .as_ref()
        .map(pikpak_media_key)
        .filter(|s| !s.is_empty());
    let pikpak_ref = pikpak_ref_str
        .as_deref()
        .or(Some(media_key_field.as_str()))
        .filter(|s| !s.is_empty())
        .and_then(parse_pikpak_ref);

    let pikpak_gcid_fileid: Option<(&str, &str, Option<&str>, &str)> = pikpak_ref
        .as_ref()
        .map(|(gcid, file_id, media, folder)| {
            (gcid.as_str(), file_id.as_str(), media.as_deref(), folder.as_str())
        });

    let mut raw_variants: Vec<SourceVariant> = if pikpak_item {
        read_pikpak_variants(&mut obj, pikpak_gcid_fileid, width, height)
    } else {
        let mut collected = Vec::new();
        let mut arrays = Vec::new();
        if let Some(mut rows) = obj.take_array(&["variants", "mp4_variants", "sources"]) {
            arrays.append(&mut rows);
        }
        if let Some(mut rows) = obj
            .take_object(&["video_info"])
            .and_then(|mut info| info.take_array(&["variants"]))
        {
            arrays.append(&mut rows);
        }
        for row in arrays {
            if let Some(parsed) = RawObj::new(row).and_then(parse_variant) {
                collected.push(parsed);
            }
        }
        collected
    };
    // `video_info` was consumed above; anything else inside is intentionally dropped
    // because its variants are known fields and Android only reads that array.

    let variants = normalize_variants(
        std::mem::take(&mut raw_variants),
        if pikpak_item { "" } else { mp4.as_str() },
        width,
        height,
        bit_rate,
    );

    let media_key = if !media_key_field.is_empty() {
        media_key_field
    } else if let Some((chat, message)) = telegram {
        format!("{}:{}", chat, message)
    } else if let Some((gcid, file_id, media, folder)) = &pikpak_ref {
        format!(
            "pp1.{}.{}.{}.{}",
            encode_component(gcid),
            encode_component(file_id),
            encode_component(media.as_deref().unwrap_or("-")),
            encode_component(folder)
        )
    } else {
        String::new()
    };

    let media_type = if telegram_item {
        "telegram".to_string()
    } else if pikpak_item {
        "pikpak".to_string()
    } else if declared_media.trim().is_empty() {
        "video".to_string()
    } else {
        declared_media
    };

    let playback = if telegram_item || pikpak_item {
        String::new()
    } else if mp4.starts_with("http://") || mp4.starts_with("https://") {
        mp4.clone()
    } else {
        variants.first().map(|v| v.url.clone()).unwrap_or_default()
    };

    let duration_label = {
        let label = if raw_duration_label.trim().is_empty() {
            format_clock(duration_ms)
        } else {
            raw_duration_label.clone()
        };
        if duration_ms > 0 || !raw_duration_label.trim().is_empty() {
            label
        } else {
            String::new()
        }
    };

    Some(VideoItem {
        media_key,
        media_type,
        duration_ms: duration_ms.max(0),
        duration_label,
        width,
        height,
        preview_image_url: preview,
        mp4_url: playback,
        bit_rate,
        account,
        post_url: String::new(),
        caption,
        created_at_shanghai: created,
        possibly_sensitive: sensitive,
        variants,
        extra: obj.into_extra(),
    })
}

fn parse_post(value: Value, warnings: &mut Vec<String>, index: usize) -> Option<Post> {
    let obj = match value {
        Value::Object(map) => RawObj { map },
        _ => {
            warnings.push(format!("第 {} 条不是对象，已跳过。", index + 1));
            return None;
        }
    };
    let mut obj = obj;
    let raw_url = obj.take_text(&["url", "post_url", "link"]);
    let status = parse_status(&raw_url);
    let mut post_id = obj.take_text(&["id", "post_id", "status_id"]);
    if post_id.is_empty() {
        if let Some((_, id)) = &status {
            post_id = id.clone();
        }
    }
    if post_id.is_empty() {
        warnings.push(format!("第 {} 条没有帖子 id，已跳过。", index + 1));
        return None;
    }
    let raw_account = obj.take_text(&["account", "screen_name", "user", "username"]);
    let mut account = clean_account(&raw_account);
    if account.is_empty() {
        if let Some((user, _)) = &status {
            account = clean_account(user);
        }
    }
    let caption = clean_caption(&obj.take_text(&["caption", "text", "title", "full_text"]));
    let created = obj.take_text(&["created_at_shanghai", "created_at", "time"]);
    let sensitive = obj.take_bool(&["possibly_sensitive", "sensitive"]);
    let video_values = obj.take_array(&["videos", "media"]).unwrap_or_default();
    let videos: Vec<VideoItem> = video_values
        .into_iter()
        .filter_map(parse_video)
        .collect();
    let post_url = canonical_post_url(&account, &post_id, &raw_url);
    Some(Post {
        account,
        post_id,
        post_url,
        caption,
        created_at_shanghai: created,
        duration_label: String::new(),
        possibly_sensitive: sensitive,
        videos,
        extra: obj.into_extra(),
    })
}

fn parse_meta(value: Option<Value>) -> CatalogMeta {
    let Some(value) = value else {
        return CatalogMeta::default();
    };
    let Some(mut obj) = RawObj::new(value) else {
        return CatalogMeta::default();
    };
    let name = obj.take_text(&["name", "title", "label"]);
    let account = obj.take_text(&["account"]);
    let accounts = obj
        .take_array(&["accounts"])
        .map(|rows| {
            rows.into_iter()
                .map(|v| value_text(&v))
                .filter(|s| !s.trim().is_empty())
                .collect()
        })
        .unwrap_or_default();
    let post_count = obj.take_i64(&["post_count"]).filter(|n| *n >= 0).map(|n| n as u64);
    let source = obj.take_text(&["source"]);
    let folder_id = obj.take_text(&["folder_id", "folderId"]);
    let folder_path = obj.take_text(&["folder_path", "folderPath"]);
    let note = obj.take_text(&["note"]);
    let collected_at_shanghai = obj.take_text(&["collected_at_shanghai"]);
    CatalogMeta {
        name,
        account,
        accounts,
        post_count,
        source,
        folder_id,
        folder_path,
        note,
        collected_at_shanghai,
        extra: obj.into_extra(),
    }
}

impl Catalog {
    /// 解析目录 JSON（与 Android `CatalogParsers.parseJson` 兼容）。
    pub fn parse_json(text: &str) -> Result<Self, AppError> {
        let value: Value = serde_json::from_str(text)?;
        Self::from_value(value)
    }

    /// 从已解析的 JSON 值构建目录。
    pub fn from_value(value: Value) -> Result<Self, AppError> {
        let mut warnings = Vec::new();
        let (meta, posts_value, extra) = match value {
            Value::Array(items) => (CatalogMeta::default(), Some(items), Map::new()),
            Value::Object(map) => {
                let mut root = RawObj { map };
                let meta_value = root.map.remove("meta").and_then(|meta| {
                    if meta.is_object() {
                        Some(meta)
                    } else {
                        None
                    }
                });
                let meta = parse_meta(meta_value);
                let posts = root.take_array(&["posts", "items", "data"]);
                (meta, posts, root.into_extra())
            }
            _ => {
                return Err(AppError::Json(
                    "目录 JSON 顶层必须是对象或数组。".to_string(),
                ))
            }
        };
        let posts_value = posts_value.unwrap_or_default();
        if posts_value.is_empty() {
            warnings.push("JSON 里没有 posts。".to_string());
        }
        let mut posts = Vec::new();
        for (index, item) in posts_value.into_iter().enumerate() {
            if let Some(post) = parse_post(item, &mut warnings, index) {
                posts.push(post);
            }
        }
        // 保留根的 meta 之外未知字段，以及 meta 未知字段。
        let mut catalog = Catalog {
            meta,
            posts,
            extra,
            warnings,
        };
        // post_count 保留 meta 原值；若缺失则不补，以支持未知字段往返。
        let _ = &mut catalog;
        Ok(catalog)
    }

    pub fn to_value(&self) -> Result<Value, AppError> {
        Ok(serde_json::to_value(self)?)
    }

    pub fn to_json_pretty(&self) -> Result<String, AppError> {
        let mut text = serde_json::to_string_pretty(self)?;
        text.push('\n');
        Ok(text)
    }

    pub fn to_json_compact(&self) -> Result<String, AppError> {
        Ok(serde_json::to_string(self)?)
    }

    pub fn from_json(text: &str) -> Result<Self, AppError> {
        Self::parse_json(text)
    }

    /// 严格校验：对应 Android 导入/播放要求的有效目录结构。
    pub fn validate(&self) -> Result<(), AppError> {
        let mut seen = HashSet::new();
        for (index, post) in self.posts.iter().enumerate() {
            if post.post_id.trim().is_empty() {
                return Err(AppError::validation(format!(
                    "第 {} 条缺少帖子 id。",
                    index + 1
                )));
            }
            if !seen.insert(post.post_id.as_str()) {
                return Err(AppError::validation(format!(
                    "帖子 id 重复：{}",
                    post.post_id
                )));
            }
            for (video_index, video) in post.videos.iter().enumerate() {
                if video.media_type.trim().is_empty() {
                    return Err(AppError::validation(format!(
                        "帖子 {} 第 {} 个视频缺少 media_type。",
                        post.post_id,
                        video_index + 1
                    )));
                }
                if video.duration_ms < 0
                    || video.width < 0
                    || video.height < 0
                    || video.bit_rate < 0
                {
                    return Err(AppError::validation(format!(
                        "帖子 {} 第 {} 个视频字段为负数。",
                        post.post_id,
                        video_index + 1
                    )));
                }
                if !video.mp4_url.is_empty() && !valid_media_url(&video.mp4_url) {
                    return Err(AppError::validation(format!(
                        "帖子 {} 第 {} 个视频 best_mp4_url 协议不受支持：{}",
                        post.post_id,
                        video_index + 1,
                        video.mp4_url
                    )));
                }
                for (variant_index, variant) in video.variants.iter().enumerate() {
                    if variant.width < 0 || variant.height < 0 || variant.bit_rate < 0 {
                        return Err(AppError::validation(format!(
                            "帖子 {} 第 {} 个视频第 {} 个 variants 字段为负数。",
                            post.post_id,
                            video_index + 1,
                            variant_index + 1
                        )));
                    }
                    if variant.url.is_empty() && variant.media_id.as_deref().unwrap_or("").is_empty() {
                        return Err(AppError::validation(format!(
                            "帖子 {} 第 {} 个视频第 {} 个 variants 缺少地址。",
                            post.post_id,
                            video_index + 1,
                            variant_index + 1
                        )));
                    }
                    if !variant.url.is_empty() && !valid_media_url(&variant.url) {
                        return Err(AppError::validation(format!(
                            "帖子 {} 第 {} 个视频第 {} 个 variants 协议不受支持：{}",
                            post.post_id,
                            video_index + 1,
                            variant_index + 1,
                            variant.url
                        )));
                    }
                }
            }
        }
        Ok(())
    }

    /// 展开为可播放条目，排序与去重规则与 Android `CatalogJoiner` 一致。
    pub fn build_clips(&self) -> ClipBuild {
        let mut expanded: Vec<FeedClip> = Vec::new();
        for post in &self.posts {
            if post.post_id.is_empty() {
                continue;
            }
            let direct = post.videos.iter().any(|v| !v.mp4_url.is_empty());
            let assets: Vec<Option<&VideoItem>> = if direct {
                post.videos.iter().map(Some).collect()
            } else if !post.videos.is_empty() {
                post.videos.iter().map(Some).collect()
            } else {
                vec![None]
            };
            for (index, asset) in assets.into_iter().enumerate() {
                expanded.push(make_clip(post, asset, index));
            }
        }
        let mut deduped: Vec<FeedClip> = Vec::new();
        let mut positions: HashMap<String, usize> = HashMap::new();
        let mut duplicates = 0usize;
        for clip in expanded {
            if let Some(&position) = positions.get(&clip.item_key) {
                let previous = &deduped[position];
                if !previous.playable() && clip.playable() {
                    deduped[position] = clip;
                } else {
                    duplicates += 1;
                }
            } else {
                positions.insert(clip.item_key.clone(), deduped.len());
                deduped.push(clip);
            }
        }
        let mut newest: Vec<(usize, FeedClip)> = deduped.into_iter().enumerate().collect();
        newest.sort_by(|a, b| {
            b.1.created_at_epoch_ms
                .cmp(&a.1.created_at_epoch_ms)
                .then_with(|| a.0.cmp(&b.0))
        });
        let clips = newest
            .into_iter()
            .enumerate()
            .map(|(sort_index, (_, mut clip))| {
                clip.sort_index = sort_index as i32;
                clip
            })
            .collect();
        ClipBuild {
            clips,
            duplicates_skipped: duplicates,
        }
    }
}

fn valid_media_url(url: &str) -> bool {
    url.starts_with("http://")
        || url.starts_with("https://")
        || url.starts_with("holyvideo-pp://")
        || url.starts_with("holyvideo-tg://")
}

fn make_clip(post: &Post, asset: Option<&VideoItem>, index: usize) -> FeedClip {
    let media_key = match asset {
        Some(video) if !video.media_key.is_empty() => video.media_key.clone(),
        Some(_) => format!("v{}", index),
        None => String::new(),
    };
    let key_part = if asset.is_some() {
        media_key.clone()
    } else {
        "link".to_string()
    };
    let account = if post.account.is_empty() {
        asset.map(|v| v.account.clone()).unwrap_or_default()
    } else {
        post.account.clone()
    };
    let caption = if post.caption.is_empty() {
        asset.map(|v| v.caption.clone()).unwrap_or_default()
    } else {
        post.caption.clone()
    };
    let created = if post.created_at_shanghai.is_empty() {
        asset
            .map(|v| v.created_at_shanghai.clone())
            .unwrap_or_default()
    } else {
        post.created_at_shanghai.clone()
    };
    let post_url = if post.post_url.is_empty() {
        asset.map(|v| v.post_url.clone()).unwrap_or_default()
    } else {
        post.post_url.clone()
    };
    let mut duration_ms = asset.map(|v| v.duration_ms).unwrap_or(0);
    if duration_ms <= 0 {
        let label = asset
            .map(|v| v.duration_label.clone())
            .filter(|l| !l.is_empty())
            .unwrap_or_else(|| post.duration_label.clone());
        duration_ms = duration_label_to_millis(&label);
    }
    let duration_label = {
        let from_asset = asset
            .map(|v| v.duration_label.clone())
            .unwrap_or_default();
        let label = if from_asset.is_empty() {
            post.duration_label.clone()
        } else {
            from_asset
        };
        if !label.is_empty() {
            label
        } else if duration_ms > 0 {
            format_clock(duration_ms)
        } else {
            String::new()
        }
    };
    let variants = asset
        .map(|video| {
            normalize_variants(
                video.variants.clone(),
                &video.mp4_url,
                video.width,
                video.height,
                video.bit_rate,
            )
        })
        .unwrap_or_default();
    FeedClip {
        item_key: format!("{}#{}", post.post_id, key_part),
        post_id: post.post_id.clone(),
        media_key: if asset.is_some() {
            media_key
        } else {
            String::new()
        },
        account,
        post_url,
        caption,
        created_at_shanghai: created.clone(),
        created_at_epoch_ms: parse_epoch_millis(&created),
        possibly_sensitive: post.possibly_sensitive
            || asset.map(|v| v.possibly_sensitive).unwrap_or(false),
        media_type: asset.map(|v| v.media_type.clone()).unwrap_or_default(),
        duration_ms,
        duration_label,
        width: asset.map(|v| v.width).unwrap_or(0),
        height: asset.map(|v| v.height).unwrap_or(0),
        preview_image_url: asset
            .map(|v| v.preview_image_url.clone())
            .unwrap_or_default(),
        mp4_url: asset.map(|v| v.mp4_url.clone()).unwrap_or_default(),
        bit_rate: asset.map(|v| v.bit_rate).unwrap_or(0),
        variants,
        sort_index: 0,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn roundtrip_keeps_unknown_fields_everywhere() {
        let input = json!({
            "meta": {
                "name": "DemoUser",
                "account": "DemoUser",
                "post_count": 1,
                "custom_meta": {"keep": true}
            },
            "root_unknown": [1, 2, 3],
            "posts": [
                {
                    "account": "DemoUser",
                    "id": "100",
                    "url": "https://x.com/DemoUser/status/100",
                    "caption": "caption &amp;  more",
                    "created_at_shanghai": "2026-02-01 12:00:00",
                    "possibly_sensitive": true,
                    "public_metrics": {"like_count": 3},
                    "x_unknown": "kept",
                    "videos": [
                        {
                            "media_key": "7_1",
                            "media_type": "video",
                            "duration_ms": 15000,
                            "duration": "0:15",
                            "width": 1280,
                            "height": 720,
                            "preview_image_url": "https://pbs.twimg.com/a.jpg",
                            "best_mp4_url": "https://video.twimg.com/a.mp4",
                            "best_mp4_bit_rate": 1200000,
                            "custom_video": "kept",
                            "variants": [
                                {
                                    "url": "https://video.twimg.com/a.mp4",
                                    "width": 1280,
                                    "height": 720,
                                    "bitRate": 1200000,
                                    "contentType": "video/mp4",
                                    "label": "720p",
                                    "variant_unknown": 9
                                }
                            ]
                        }
                    ]
                }
            ]
        });
        let catalog = Catalog::from_value(input.clone()).unwrap();
        assert_eq!(catalog.meta.name, "DemoUser");
        assert_eq!(catalog.posts.len(), 1);
        assert_eq!(catalog.posts[0].caption, "caption & more");
        catalog.validate().unwrap();
        let output = catalog.to_value().unwrap();
        assert_eq!(output["meta"], input["meta"]);
        assert_eq!(output["root_unknown"], input["root_unknown"]);
        assert_eq!(output["posts"][0]["public_metrics"], json!({"like_count": 3}));
        assert_eq!(output["posts"][0]["x_unknown"], "kept");
        assert_eq!(output["posts"][0]["videos"][0]["custom_video"], "kept");
        assert_eq!(
            output["posts"][0]["videos"][0]["variants"][0]["variant_unknown"],
            9
        );
        let again = Catalog::parse_json(&catalog.to_json_pretty().unwrap()).unwrap();
        assert_eq!(again, catalog);
    }

    #[test]
    fn parsing_accepts_android_aliases_and_skips_broken_posts() {
        let text = r#"{
          "meta": {"title": "别名", "label": "ignored"},
          "items": [
            {"id": 77, "text": "hello", "time": "2026-01-01 00:00:00", "media": [
              {"type": "video", "best_mp4_url": "https://video.example/a.mp4", "duration": "0:05",
               "variants": [
                 {"url": "https://video.example/b.mp4", "resolution": "640x360"}
               ]}
            ]},
            {"caption": "missing id"},
            "not object"
          ]
        }"#;
        let catalog = Catalog::parse_json(text).unwrap();
        assert_eq!(catalog.meta.name, "别名");
        assert_eq!(catalog.posts.len(), 1);
        let post = &catalog.posts[0];
        assert_eq!(post.post_id, "77");
        assert_eq!(post.caption, "hello");
        let video = &post.videos[0];
        assert_eq!(video.duration_ms, 5000);
        assert_eq!(video.duration_label, "0:05");
        assert_eq!(video.mp4_url, "https://video.example/a.mp4");
        let sized = video
            .variants
            .iter()
            .find(|variant| variant.url == "https://video.example/b.mp4")
            .unwrap();
        assert_eq!(sized.width, 640);
        assert_eq!(sized.height, 360);
        assert_eq!(catalog.warnings.len(), 2);
    }

    #[test]
    fn pikpak_and_telegram_catalogs_parse_like_android() {
        let text = r#"{
          "meta": {"name": "片子", "source": "pikpak", "account": "user-sub", "folder_id": "folder-1"},
          "posts": [{
            "account": "user-sub",
            "id": "file-1",
            "caption": "clip.mkv",
            "videos": [{
              "media_key": "pp1.ABCDEF.file-1.-.folder-1",
              "media_type": "pikpak",
              "duration_ms": 12000,
              "width": 1920,
              "height": 1080,
              "pikpak": {"gcid": "ABCDEF", "file_id": "file-1", "folder_id": "folder-1"},
              "variants": [
                {"media_id": "", "label": "原文件", "width": 1920, "height": 1080, "original": true},
                {"media_id": "media-1080", "label": "1080P", "width": 1920, "height": 1080, "original": false}
              ]
            }]
          }]
        }"#;
        let catalog = Catalog::parse_json(text).unwrap();
        let video = &catalog.posts[0].videos[0];
        assert_eq!(video.media_type, "pikpak");
        assert_eq!(video.mp4_url, "");
        assert_eq!(video.variants.len(), 2);
        assert!(video.variants.iter().all(|v| v.url.starts_with("holyvideo-pp://")));
        assert!(video.extra.contains_key("pikpak"));
        let clips = catalog.build_clips().clips;
        assert_eq!(clips.len(), 1);
        assert!(clips[0].playable());

        let telegram = r#"{
          "meta": {"name": "频道", "source": "telegram", "account": "@chan"},
          "posts": [{
            "account": "@chan", "id": "100_5", "caption": "hi",
            "created_at_shanghai": "2026-01-01 00:00:00",
            "videos": [{
              "media_type": "telegram", "media_key": "100:5",
              "duration_ms": 3000, "mime_type": "video/mp4",
              "telegram": {"chat_id": 100, "message_id": 5},
              "variants": []
            }]
          }]
        }"#;
        let catalog = Catalog::parse_json(telegram).unwrap();
        let video = &catalog.posts[0].videos[0];
        assert_eq!(video.media_type, "telegram");
        assert_eq!(video.media_key, "100:5");
        assert_eq!(video.mp4_url, "");
        assert!(video.extra.contains_key("telegram"));
        assert!(catalog.build_clips().clips[0].playable());
    }

    #[test]
    fn validation_rejects_bad_catalogs() {
        let mut catalog = Catalog::parse_json(
            r#"{"meta":{"name":"x"},"posts":[{"account":"a","id":"1","videos":[{"media_type":"video","best_mp4_url":"https://ok.example/a.mp4"}]}]}"#,
        )
        .unwrap();
        catalog.validate().unwrap();
        catalog.posts[0].videos[0].mp4_url = "ftp://bad".to_string();
        assert!(catalog.validate().is_err());
        catalog.posts[0].videos[0].mp4_url.clear();
        catalog.posts[0].videos[0].variants =
            vec![SourceVariant::http("https://ok.example/a.mp4", 0, 0, 0)];
        catalog.validate().unwrap();
        catalog.posts[0].post_id.clear();
        assert!(catalog.validate().is_err());
    }

    #[test]
    fn clips_join_dedupes_and_sorts_newest_first() {
        let text = r#"{
          "meta": {"name": "x"},
          "posts": [
            {"account": "A", "id": "1", "url": "https://x.com/A/status/1", "created_at_shanghai": "2026-01-01 00:00:00",
             "videos": [{"media_key": "m1", "media_type": "video", "duration_ms": 2000,
               "best_mp4_url": "https://v.example/1.mp4"}]},
            {"account": "A", "id": "2", "url": "https://x.com/A/status/2", "created_at_shanghai": "2026-02-01 00:00:00",
             "videos": [{"media_key": "m2", "media_type": "video", "duration_ms": 0, "duration": "0:05",
               "best_mp4_url": "https://v.example/2.mp4"}]}
          ]
        }"#;
        let catalog = Catalog::parse_json(text).unwrap();
        let built = catalog.build_clips();
        assert_eq!(built.clips.len(), 2);
        assert_eq!(built.clips[0].item_key, "2#m2");
        assert_eq!(built.clips[0].duration_ms, 5000);
        assert_eq!(built.clips[0].sort_index, 0);
        assert!(built.clips.iter().all(|c| c.playable()));
    }
}
