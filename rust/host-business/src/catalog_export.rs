use crate::catalog_models::{PostRecord, VideoAsset};
use crate::catalog_source;
use crate::error::{BizError, BizResult};
use crate::refs;
use crate::source_variants::{self, SourceVariant};
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::collections::{HashMap, HashSet};

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct CatalogExportInput {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub source_kind: String,
    #[serde(default)]
    pub file_name: String,
    #[serde(default)]
    pub stored_path: String,
    #[serde(default)]
    pub imported_at: i64,
    #[serde(default)]
    pub clip_count: i32,
    #[serde(default)]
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

impl CatalogExportInput {
    pub fn display_title(&self) -> String {
        let custom = self.custom_name.trim();
        if custom.is_empty() {
            self.name.clone()
        } else {
            custom.to_string()
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ClipEntity {
    #[serde(default)]
    pub catalog_id: String,
    #[serde(default)]
    pub item_key: String,
    #[serde(default)]
    pub post_id: String,
    #[serde(default)]
    pub media_key: String,
    #[serde(default)]
    pub account: String,
    #[serde(default)]
    pub post_url: String,
    #[serde(default)]
    pub caption: String,
    #[serde(default)]
    pub created_at_shanghai: String,
    #[serde(default)]
    pub created_at_epoch_ms: i64,
    #[serde(default)]
    pub possibly_sensitive: bool,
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
    pub sort_index: i32,
    #[serde(default)]
    pub variants_json: String,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ListedCatalogInput {
    #[serde(default)]
    pub catalog: Option<CatalogExportInput>,
    #[serde(default)]
    pub clips: Vec<ClipEntity>,
}

fn video_of(clip: &ClipEntity) -> VideoAsset {
    let raw = if clip.variants_json.is_empty() { None } else { Some(clip.variants_json.as_str()) };
    let stored = source_variants::decode(raw);
    let variants = if !stored.is_empty() {
        stored
    } else if clip.mp4_url.starts_with("http://") || clip.mp4_url.starts_with("https://") {
        vec![SourceVariant {
            url: clip.mp4_url.clone(),
            width: clip.width,
            height: clip.height,
            bit_rate: clip.bit_rate,
            ..Default::default()
        }]
    } else {
        Vec::new()
    };
    VideoAsset {
        media_key: clip.media_key.clone(),
        media_type: if clip.media_type.trim().is_empty() {
            "video".to_string()
        } else {
            clip.media_type.clone()
        },
        duration_ms: clip.duration_ms,
        duration_label: clip.duration_label.clone(),
        width: clip.width,
        height: clip.height,
        preview_image_url: clip.preview_image_url.clone(),
        mp4_url: clip.mp4_url.clone(),
        bit_rate: clip.bit_rate,
        account: clip.account.clone(),
        post_url: clip.post_url.clone(),
        caption: clip.caption.clone(),
        created_at_shanghai: clip.created_at_shanghai.clone(),
        possibly_sensitive: clip.possibly_sensitive,
        variants,
    }
}

pub fn posts_of(clips: &[ClipEntity]) -> Vec<PostRecord> {
    let mut sorted: Vec<&ClipEntity> = clips.iter().collect();
    sorted.sort_by(|a, b| {
        b.created_at_epoch_ms
            .cmp(&a.created_at_epoch_ms)
            .then(a.sort_index.cmp(&b.sort_index))
    });
    let mut order: Vec<String> = Vec::new();
    let mut groups: HashMap<String, Vec<&ClipEntity>> = HashMap::new();
    for clip in sorted {
        if !groups.contains_key(&clip.post_id) {
            order.push(clip.post_id.clone());
        }
        groups.entry(clip.post_id.clone()).or_default().push(clip);
    }
    order
        .into_iter()
        .map(|post_id| {
            let rows = groups.remove(&post_id).unwrap_or_default();
            let head = rows[0];
            let mut ordered_rows = rows.clone();
            ordered_rows.sort_by_key(|clip| clip.sort_index);
            let videos = ordered_rows.into_iter().map(video_of).collect();
            PostRecord {
                account: head.account.clone(),
                post_id,
                post_url: head.post_url.clone(),
                caption: head.caption.clone(),
                created_at_shanghai: head.created_at_shanghai.clone(),
                duration_label: head.duration_label.clone(),
                possibly_sensitive: head.possibly_sensitive,
                videos,
            }
        })
        .collect()
}

fn java_lines(text: &str) -> Vec<&str> {
    let mut out = Vec::new();
    let bytes = text.as_bytes();
    let mut start = 0usize;
    let mut i = 0usize;
    while i < bytes.len() {
        match bytes[i] {
            b'\n' => {
                out.push(&text[start..i]);
                i += 1;
                start = i;
            }
            b'\r' => {
                out.push(&text[start..i]);
                if i + 1 < bytes.len() && bytes[i + 1] == b'\n' {
                    i += 2;
                } else {
                    i += 1;
                }
                start = i;
            }
            _ => i += 1,
        }
    }
    out.push(&text[start..]);
    out
}

fn map_string(map: &mut Map<String, Value>, key: &str, value: String) {
    map.insert(key.to_string(), Value::String(value));
}

fn map_int(map: &mut Map<String, Value>, key: &str, value: i32) {
    map.insert(key.to_string(), Value::from(value));
}

fn map_i64(map: &mut Map<String, Value>, key: &str, value: i64) {
    map.insert(key.to_string(), Value::from(value));
}

fn map_bool(map: &mut Map<String, Value>, key: &str, value: bool) {
    map.insert(key.to_string(), Value::Bool(value));
}

fn video_json(video: &VideoAsset) -> Value {
    let mut obj = Map::new();
    if !video.media_key.trim().is_empty() {
        map_string(&mut obj, "media_key", video.media_key.clone());
    }
    map_string(
        &mut obj,
        "media_type",
        if video.media_type.trim().is_empty() {
            "video".to_string()
        } else {
            video.media_type.clone()
        },
    );
    map_i64(&mut obj, "duration_ms", video.duration_ms);
    if !video.duration_label.trim().is_empty() {
        map_string(&mut obj, "duration", video.duration_label.clone());
    }
    map_int(&mut obj, "width", video.width);
    map_int(&mut obj, "height", video.height);
    if video.preview_image_url.starts_with("http://") || video.preview_image_url.starts_with("https://") {
        map_string(&mut obj, "preview_image_url", video.preview_image_url.clone());
    }
    if video.media_type == "pikpak" {
        if let Some(reference) = refs::PikPakRef::parse(&video.media_key) {
            let mut nested = Map::new();
            map_string(&mut nested, "gcid", reference.gcid);
            map_string(&mut nested, "file_id", reference.file_id);
            map_string(&mut nested, "folder_id", reference.folder_id);
            if let Some(media_id) = reference.media_id {
                if !media_id.trim().is_empty() {
                    map_string(&mut nested, "media_id", media_id);
                }
            }
            obj.insert("pikpak".to_string(), Value::Object(nested));
        }
    } else if video.media_type == "telegram" {
        if let Some((chat_id, message_id)) = refs::telegram_parse_media_key(&video.media_key) {
            let mut nested = Map::new();
            map_i64(&mut nested, "chat_id", chat_id);
            map_i64(&mut nested, "message_id", message_id);
            obj.insert("telegram".to_string(), Value::Object(nested));
        }
    } else if video.mp4_url.starts_with("http://") || video.mp4_url.starts_with("https://") {
        map_string(&mut obj, "best_mp4_url", video.mp4_url.clone());
    }
    map_int(&mut obj, "best_mp4_bit_rate", video.bit_rate);
    let mut variants = Vec::new();
    for variant in &video.variants {
        let http = variant.url.starts_with("http://") || variant.url.starts_with("https://");
        let pikpak = video.media_type == "pikpak" && variant.url.starts_with("holyvideo-pp://");
        if !http && !pikpak {
            continue;
        }
        let mut row = Map::new();
        if http {
            map_string(&mut row, "url", variant.url.clone());
        }
        if pikpak {
            let media = refs::pikpak_playback_parse(&variant.url)
                .and_then(|(_, _, media)| media)
                .unwrap_or_default();
            map_string(&mut row, "media_id", media.clone());
            map_bool(&mut row, "original", media.trim().is_empty());
        }
        map_int(&mut row, "width", variant.width);
        map_int(&mut row, "height", variant.height);
        map_int(&mut row, "bitRate", variant.bit_rate);
        if !variant.content_type.trim().is_empty() {
            map_string(&mut row, "contentType", variant.content_type.clone());
        }
        if !variant.label.trim().is_empty() {
            map_string(&mut row, "label", variant.label.clone());
        }
        variants.push(Value::Object(row));
    }
    obj.insert("variants".to_string(), Value::Array(variants));
    Value::Object(obj)
}

pub fn document(catalog: &CatalogExportInput, posts: &[PostRecord]) -> String {
    let handles = if catalog.source_platform == "x" {
        catalog_source::decode_accounts(&catalog.source_accounts)
    } else {
        Vec::new()
    };
    let telegram_account = if catalog.source_platform == "telegram" {
        java_lines(&catalog.source_accounts)
            .into_iter()
            .find(|line| !line.trim().is_empty())
            .unwrap_or("")
            .to_string()
    } else {
        String::new()
    };
    let mut meta = Map::new();
    map_string(&mut meta, "name", catalog.display_title());
    map_i64(&mut meta, "post_count", posts.len() as i64);
    if handles.len() == 1 {
        map_string(&mut meta, "account", handles[0].clone());
    }
    if !telegram_account.trim().is_empty() {
        map_string(&mut meta, "account", telegram_account);
    }
    if !handles.is_empty() {
        meta.insert(
            "accounts".to_string(),
            Value::Array(handles.iter().cloned().map(Value::String).collect()),
        );
    }
    if !catalog.source_platform.trim().is_empty() {
        map_string(&mut meta, "source", catalog.source_platform.clone());
    }
    if catalog.source_platform == "telegram" {
        map_string(
            &mut meta,
            "note",
            "换一台设备需要用能看这个频道的 Telegram 账号重新登录。".to_string(),
        );
    }
    let mut post_values = Vec::new();
    for post in posts {
        let mut row = Map::new();
        map_string(&mut row, "account", post.account.clone());
        map_string(&mut row, "id", post.post_id.clone());
        map_string(&mut row, "url", post.post_url.clone());
        map_string(&mut row, "caption", post.caption.clone());
        map_string(&mut row, "created_at_shanghai", post.created_at_shanghai.clone());
        if post.possibly_sensitive {
            map_bool(&mut row, "possibly_sensitive", true);
        }
        row.insert(
            "videos".to_string(),
            Value::Array(post.videos.iter().map(video_json).collect()),
        );
        post_values.push(Value::Object(row));
    }
    let mut root = Map::new();
    root.insert("meta".to_string(), Value::Object(meta));
    root.insert("posts".to_string(), Value::Array(post_values));
    format!("{}\n", Value::Object(root))
}

fn sanitize_name(raw: &str) -> String {
    let mut out = String::new();
    let mut last_underscore = false;
    for ch in raw.chars() {
        let keep = ch.is_ascii_alphanumeric()
            || ch == '_'
            || ch == '.'
            || ch == '-'
            || ('\u{4e00}'..='\u{9fff}').contains(&ch);
        if keep {
            out.push(ch);
            last_underscore = false;
        } else if !last_underscore {
            out.push('_');
            last_underscore = true;
        }
    }
    let trimmed = out.trim_matches('_');
    trimmed.chars().take(40).collect()
}

pub fn entry_name(title: &str, file_name: &str, used: &[String]) -> String {
    let from_title = sanitize_name(title);
    let before_dot = match file_name.rfind('.') {
        Some(index) => &file_name[..index],
        None => file_name,
    };
    let file_source = if before_dot.trim().is_empty() { "catalog" } else { before_dot };
    let from_file = sanitize_name(file_source);
    let mut base = from_title;
    if base.trim().is_empty() {
        base = from_file;
    }
    if base.trim().is_empty() {
        base = "catalog".to_string();
    }
    let taken: HashSet<&str> = used.iter().map(|s| s.as_str()).collect();
    let first = format!("{}.json", base);
    if !taken.contains(first.as_str()) {
        return first;
    }
    let mut suffix = 2i32;
    loop {
        let candidate = format!("{}-{}.json", base, suffix);
        if !taken.contains(candidate.as_str()) {
            return candidate;
        }
        suffix += 1;
    }
}

fn crc32(bytes: &[u8]) -> u32 {
    let mut hasher = flate2::Crc::new();
    hasher.update(bytes);
    hasher.sum()
}

fn deflate_bytes(bytes: &[u8]) -> BizResult<Vec<u8>> {
    use std::io::Write;
    let mut encoder = flate2::write::DeflateEncoder::new(Vec::new(), flate2::Compression::default());
    encoder
        .write_all(bytes)
        .map_err(|_| BizError::native("目录压缩失败。"))?;
    encoder.finish().map_err(|_| BizError::native("目录压缩失败。"))
}

fn push_u16(out: &mut Vec<u8>, value: u16) {
    out.extend_from_slice(&value.to_le_bytes());
}

fn push_u32(out: &mut Vec<u8>, value: u32) {
    out.extend_from_slice(&value.to_le_bytes());
}

pub fn zip_bytes(listed: &[ListedCatalogInput]) -> BizResult<Vec<u8>> {
    if listed.is_empty() {
        return Err(BizError::illegal_argument("还没有可导出的目录。"));
    }
    if listed.len() > u16::MAX as usize {
        return Err(BizError::illegal_argument("导出目录数量超过 ZIP 上限。"));
    }
    let mut used: Vec<String> = Vec::new();
    let mut entries: Vec<(String, Vec<u8>)> = Vec::new();
    for item in listed {
        let catalog = item
            .catalog
            .as_ref()
            .ok_or_else(|| BizError::illegal_argument("缺少目录信息。"))?;
        let title = catalog.display_title();
        let name = entry_name(&title, &catalog.file_name, &used);
        used.push(name.clone());
        let posts = posts_of(&item.clips);
        let json = document(catalog, &posts);
        entries.push((name, json.into_bytes()));
    }
    let mut out: Vec<u8> = Vec::new();
    let mut central: Vec<u8> = Vec::new();
    let mut offset = 0u32;
    const FLAGS: u16 = 0x0800;
    const METHOD_DEFLATE: u16 = 8;
    const DATE: u16 = 0x0021;
    for (name, data) in &entries {
        let name_bytes = name.as_bytes();
        let name_len = u16::try_from(name_bytes.len())
            .map_err(|_| BizError::illegal_argument("导出文件名过长。"))?;
        let crc = crc32(data);
        let uncompressed_size = u32::try_from(data.len())
            .map_err(|_| BizError::illegal_argument("单个导出文件超过 ZIP32 上限。"))?;
        let compressed = deflate_bytes(data)?;
        let compressed_size = u32::try_from(compressed.len())
            .map_err(|_| BizError::illegal_argument("压缩后文件超过 ZIP32 上限。"))?;
        let local_offset = offset;
        push_u32(&mut out, 0x0403_4b50);
        push_u16(&mut out, 20);
        push_u16(&mut out, FLAGS);
        push_u16(&mut out, METHOD_DEFLATE);
        push_u16(&mut out, 0);
        push_u16(&mut out, DATE);
        push_u32(&mut out, crc);
        push_u32(&mut out, compressed_size);
        push_u32(&mut out, uncompressed_size);
        push_u16(&mut out, name_len);
        push_u16(&mut out, 0);
        out.extend_from_slice(name_bytes);
        out.extend_from_slice(&compressed);
        offset = u32::try_from(out.len())
            .map_err(|_| BizError::illegal_argument("导出包超过 ZIP32 上限。"))?;

        push_u32(&mut central, 0x0201_4b50);
        push_u16(&mut central, 20);
        push_u16(&mut central, 20);
        push_u16(&mut central, FLAGS);
        push_u16(&mut central, METHOD_DEFLATE);
        push_u16(&mut central, 0);
        push_u16(&mut central, DATE);
        push_u32(&mut central, crc);
        push_u32(&mut central, compressed_size);
        push_u32(&mut central, uncompressed_size);
        push_u16(&mut central, name_len);
        push_u16(&mut central, 0);
        push_u16(&mut central, 0);
        push_u16(&mut central, 0);
        push_u16(&mut central, 0);
        push_u32(&mut central, 0);
        push_u32(&mut central, local_offset);
        central.extend_from_slice(name_bytes);
    }
    let central_offset = u32::try_from(out.len())
        .map_err(|_| BizError::illegal_argument("导出包超过 ZIP32 上限。"))?;
    let central_size = u32::try_from(central.len())
        .map_err(|_| BizError::illegal_argument("导出目录索引超过 ZIP32 上限。"))?;
    let entry_count = u16::try_from(entries.len())
        .map_err(|_| BizError::illegal_argument("导出目录数量超过 ZIP 上限。"))?;
    out.extend_from_slice(&central);
    push_u32(&mut out, 0x0605_4b50);
    push_u16(&mut out, 0);
    push_u16(&mut out, 0);
    push_u16(&mut out, entry_count);
    push_u16(&mut out, entry_count);
    push_u32(&mut out, central_size);
    push_u32(&mut out, central_offset);
    push_u16(&mut out, 0);
    Ok(out)
}

pub fn zip_payload(listed: &[ListedCatalogInput]) -> BizResult<String> {
    let bytes = zip_bytes(listed)?;
    Ok(base64::engine::general_purpose::STANDARD.encode(bytes))
}
