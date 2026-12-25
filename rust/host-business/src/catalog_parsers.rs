use crate::catalog_models::{ParsedFile, PostRecord, VideoAsset};
use crate::error::{BizError, BizResult};
use crate::json_compat::{
    as_text, content_or_null, json_bool_or_null, json_long_or_null, kotlin_double_or_null,
    kotlin_long_or_null, take_utf16, JMap,
};
use crate::source_variants::{clean_label, normalize as normalize_variants, SourceVariant};
use crate::time::{duration_label_to_millis, format_clock};
use regex::{Regex, RegexBuilder};
use std::sync::OnceLock;

fn markdown_link_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"\[([^]]*)]\(([^) \t\n\x0B\f\r]+)\)").unwrap())
}

fn bare_url_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(r"https?://[^ \t\n\x0B\f\r<>)\]]+")
            .case_insensitive(true)
            .build()
            .unwrap()
    })
}

fn status_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(
            r"https?://(?:www\.)?(?:mobile\.)?(?:x|twitter|fxtwitter|vxtwitter)\.com/(?:i/(?:web/)?)?status/([0-9]+)|https?://(?:www\.)?(?:mobile\.)?(?:x|twitter|fxtwitter|vxtwitter)\.com/([^/ \t\n\x0B\f\r?#)]+)/status/([0-9]+)",
        )
        .case_insensitive(true)
        .build()
        .unwrap()
    })
}

fn resolution_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"([0-9]{2,5})[ \t\n\x0B\f\r]*[xX×][ \t\n\x0B\f\r]*([0-9]{2,5})").unwrap()
    })
}

fn separator_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^:?-+:?$").unwrap())
}

fn whitespace_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[ \t\n\x0B\f\r]+").unwrap())
}

pub fn strip_bom(text: &str) -> &str {
    text.strip_prefix('\u{FEFF}').unwrap_or(text)
}

pub fn suggest_name(file_name: &str, posts: &[PostRecord], meta_name: &str) -> String {
    let meta = meta_name.trim();
    let grouped = group_name(posts);
    let base_raw = match file_name.rfind('.') {
        Some(pos) => &file_name[..pos],
        None => file_name,
    };
    let base = if base_raw.trim().is_empty() { file_name } else { base_raw }.trim().to_string();
    let lower = base.to_lowercase();
    if lower == "videos"
        || lower == "video"
        || lower == "naimi"
        || lower == "fxhmrw"
        || base.starts_with("attached-")
    {
        if !grouped.is_empty() {
            return grouped;
        }
        if !meta.is_empty() {
            return meta.to_string();
        }
        return base;
    }
    if !meta.is_empty() && meta.to_lowercase() != base.to_lowercase() && grouped.is_empty() {
        return meta.to_string();
    }
    if !base.is_empty() {
        return base;
    }
    if !grouped.is_empty() {
        return grouped;
    }
    "未命名目录".into()
}

pub fn group_name(posts: &[PostRecord]) -> String {
    let mut accounts: Vec<String> = Vec::new();
    for post in posts {
        let acc = post.account.to_lowercase();
        if !acc.trim().is_empty() && !accounts.contains(&acc) {
            accounts.push(acc);
        }
    }
    if accounts.is_empty() {
        return String::new();
    }
    if accounts
        .iter()
        .all(|a| a.starts_with("anaimiya") || a.contains("奶咪") || a == "naimi")
    {
        return "奶咪".into();
    }
    if accounts.iter().all(|a| a == "fxhmrw") {
        return "FXHMRW".into();
    }
    String::new()
}

pub fn parse_status(raw: &str) -> Option<(String, String)> {
    if raw.trim().is_empty() {
        return None;
    }
    let captures = status_re().captures(raw)?;
    let short_id = captures.get(1).map(|m| m.as_str()).unwrap_or("");
    if !short_id.is_empty() {
        return Some((String::new(), short_id.to_string()));
    }
    let user = captures.get(2).map(|m| m.as_str()).unwrap_or("").to_string();
    let id = captures.get(3).map(|m| m.as_str()).unwrap_or("").to_string();
    if id.is_empty() {
        return None;
    }
    Some((user, id))
}

pub fn clean_account(raw: &str) -> String {
    let trimmed = raw.trim();
    let without = trimmed.strip_prefix('@').unwrap_or(trimmed);
    without.trim().to_string()
}

pub fn decode_entities(value: &str) -> String {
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
    whitespace_re().replace_all(&decoded, " ").trim().to_string()
}

pub fn canonical_post_url(account: &str, post_id: &str, raw: &str) -> String {
    let status = parse_status(raw);
    let status_id = status
        .as_ref()
        .map(|(_, id)| id.clone())
        .filter(|id| !id.trim().is_empty());
    let raw_id = if !post_id.trim().is_empty() && post_id.chars().all(|c| c.is_ascii_digit()) {
        Some(post_id.to_string())
    } else {
        None
    };
    let id = match status_id.or(raw_id) {
        Some(id) if !id.trim().is_empty() => id,
        _ => return raw.trim().to_string(),
    };
    let account_clean = clean_account(account);
    let user = if account_clean.trim().is_empty() {
        status.map(|(u, _)| u).unwrap_or_default()
    } else {
        account_clean
    };
    if user.trim().is_empty() {
        format!("https://x.com/i/status/{}", id)
    } else {
        format!("https://x.com/{}/status/{}", user, id)
    }
}

fn obj_string(obj: &JMap, keys: &[&str]) -> Option<String> {
    for key in keys {
        if let Some(value) = obj.get(*key) {
            let text = as_text(Some(value));
            if !text.trim().is_empty() {
                return Some(text);
            }
        }
    }
    None
}

fn obj_bool(obj: &JMap, keys: &[&str]) -> bool {
    for key in keys {
        let Some(value) = obj.get(*key) else { continue };
        if value.is_object() || value.is_array() {
            continue;
        }
        if let Some(b) = json_bool_or_null(Some(value)) {
            return b;
        }
        if let Some(content) = content_or_null(Some(value)) {
            if content == "1" || content.eq_ignore_ascii_case("true") {
                return true;
            }
        }
    }
    false
}

fn obj_long(obj: &JMap, keys: &[&str]) -> i64 {
    for key in keys {
        let Some(value) = obj.get(*key) else { continue };
        if value.is_object() || value.is_array() {
            continue;
        }
        if let Some(n) = json_long_or_null(Some(value)) {
            return n;
        }
        if let Some(content) = content_or_null(Some(value)) {
            if let Some(n) = kotlin_long_or_null(&content) {
                return n;
            }
            if let Some(d) = kotlin_double_or_null(&content) {
                return d as i64;
            }
        }
    }
    0
}

fn obj_array<'a>(obj: &'a JMap, key: &str) -> Option<&'a Vec<serde_json::Value>> {
    obj.get(key).and_then(serde_json::Value::as_array)
}

fn obj_object<'a>(obj: &'a JMap, key: &str) -> Option<&'a JMap> {
    obj.get(key).and_then(serde_json::Value::as_object)
}

fn url_encoder_encode(value: &str) -> String {
    let mut out = String::new();
    for b in value.as_bytes() {
        let c = *b as char;
        if c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '*' | '_') {
            out.push(c);
        } else if c == ' ' {
            out.push_str("%20");
        } else {
            out.push_str(&format!("%{:02X}", b));
        }
    }
    out
}

fn url_decoder_decode(value: &str) -> Result<String, ()> {
    let bytes = value.as_bytes();
    let mut out: Vec<u8> = Vec::with_capacity(bytes.len());
    let mut i = 0usize;
    while i < bytes.len() {
        match bytes[i] {
            b'+' => {
                out.push(b' ');
                i += 1;
            }
            b'%' => {
                if i + 2 >= bytes.len() {
                    return Err(());
                }
                let h1 = bytes[i + 1] as char;
                let h2 = bytes[i + 2] as char;
                let (Some(a), Some(b)) = (h1.to_digit(16), h2.to_digit(16)) else {
                    return Err(());
                };
                out.push(((a << 4) | b) as u8);
                i += 3;
            }
            b => {
                out.push(b);
                i += 1;
            }
        }
    }
    Ok(String::from_utf8_lossy(&out).to_string())
}

#[derive(Debug, Clone)]
struct PikPakRef {
    gcid: String,
    file_id: String,
    media_id: Option<String>,
    folder_id: String,
}

impl PikPakRef {
    fn media_key(&self) -> String {
        format!(
            "pp1.{}.{}.{}.{}",
            url_encoder_encode(&self.gcid),
            url_encoder_encode(&self.file_id),
            url_encoder_encode(self.media_id.as_deref().unwrap_or("-")),
            url_encoder_encode(&self.folder_id)
        )
    }
    fn parse(raw: &str) -> BizResult<Option<Self>> {
        let parts: Vec<&str> = raw.trim().split('.').collect();
        if parts.len() != 5 || parts[0] != "pp1" {
            return Ok(None);
        }
        let decode = |part: &str| -> BizResult<String> {
            url_decoder_decode(part).map_err(|_| BizError::fallback("pikpak malformed percent"))
        };
        let gcid = decode(parts[1])?;
        let file_id = decode(parts[2])?;
        let media = decode(parts[3])?;
        let folder = decode(parts[4])?;
        if gcid.trim().is_empty() || file_id.trim().is_empty() {
            return Ok(None);
        }
        Ok(Some(PikPakRef {
            gcid,
            file_id,
            media_id: if media.trim().is_empty() || media == "-" { None } else { Some(media) },
            folder_id: folder,
        }))
    }
}

fn pikpak_stream_url(gcid: &str, file_id: &str, media_id: Option<&str>) -> String {
    format!(
        "holyvideo-pp://{}/{}/{}",
        url_encoder_encode(gcid),
        url_encoder_encode(file_id),
        url_encoder_encode(media_id.unwrap_or("-"))
    )
}

fn pikpak_media_key(pikpak: Option<&JMap>) -> String {
    let Some(pikpak) = pikpak else { return String::new() };
    let gcid = obj_string(pikpak, &["gcid", "hash"]).unwrap_or_default();
    let file_id = obj_string(pikpak, &["file_id", "fileId"]).unwrap_or_default();
    if gcid.trim().is_empty() || file_id.trim().is_empty() {
        return String::new();
    }
    let media = obj_string(pikpak, &["media_id", "mediaId"]).unwrap_or_default();
    let folder = obj_string(pikpak, &["folder_id", "folderId"]).unwrap_or_default();
    PikPakRef {
        gcid,
        file_id,
        media_id: if media.trim().is_empty() { None } else { Some(media) },
        folder_id: folder,
    }
    .media_key()
}

fn telegram_ref(node: Option<&JMap>) -> Option<(i64, i64)> {
    let node = node?;
    let chat = obj_long(node, &["chat_id", "chatId"]);
    let message = obj_long(node, &["message_id", "messageId"]);
    if message <= 0 {
        return None;
    }
    Some((chat, message))
}

fn read_pikpak_variants(video: &JMap, pikpak: Option<&JMap>) -> BizResult<Vec<SourceVariant>> {
    let raw_key = obj_string(video, &["media_key", "key"]).unwrap_or_default();
    let parsed = match PikPakRef::parse(&raw_key)? {
        Some(r) => Some(r),
        None => PikPakRef::parse(&pikpak_media_key(pikpak))?,
    };
    let Some(reference) = parsed else { return Ok(Vec::new()) };
    let rows = obj_array(video, "variants").cloned().unwrap_or_default();
    let mut built = Vec::new();
    for element in rows {
        let Some(row) = element.as_object() else { continue };
        let media = obj_string(row, &["media_id", "mediaId"]).unwrap_or_default();
        let original = obj_bool(row, &["original"])
            || (media.trim().is_empty()
                && obj_string(row, &["label", "name"]).unwrap_or_default() == "原文件");
        let mut label = obj_string(row, &["label", "name", "quality_label"]).unwrap_or_default();
        if label.trim().is_empty() {
            label = if original { "原文件".into() } else { String::new() };
        }
        let width = (obj_long(row, &["width"]) as i32).max(0);
        let height = (obj_long(row, &["height"]) as i32).max(0);
        let bit_rate = (obj_long(row, &["bit_rate", "bitrate", "bitRate"]) as i32).max(0);
        let cleaned = clean_label(&label);
        let label_final = if cleaned.trim().is_empty() {
            take_utf16(&label, 24)
        } else {
            cleaned
        };
        built.push(SourceVariant {
            url: pikpak_stream_url(
                &reference.gcid,
                &reference.file_id,
                if media.trim().is_empty() { None } else { Some(&media) },
            ),
            width,
            height,
            bit_rate,
            content_type: if original { "video/mp4".into() } else { "video/mp2t".into() },
            label: label_final,
        });
    }
    if !built.is_empty() {
        return Ok(built);
    }
    Ok(vec![SourceVariant {
        url: pikpak_stream_url(&reference.gcid, &reference.file_id, reference.media_id.as_deref()),
        width: (obj_long(video, &["width"]) as i32).max(0),
        height: (obj_long(video, &["height"]) as i32).max(0),
        bit_rate: 0,
        content_type: String::new(),
        label: "原文件".into(),
    }])
}

fn read_variant(video: &JMap) -> Option<SourceVariant> {
    let url = obj_string(video, &["url", "mp4_url", "src", "playback_url"]).unwrap_or_default();
    if url.trim().is_empty() {
        return None;
    }
    let mut width = (obj_long(video, &["width"]) as i32).max(0);
    let mut height = (obj_long(video, &["height"]) as i32).max(0);
    if width == 0 || height == 0 {
        let resolution =
            obj_string(video, &["resolution", "size", "dimensions"]).unwrap_or_default();
        if let Some(captures) = resolution_re().captures(&resolution) {
            if width == 0 {
                width = captures.get(1).and_then(|m| m.as_str().parse::<i32>().ok()).unwrap_or(0);
            }
            if height == 0 {
                height = captures.get(2).and_then(|m| m.as_str().parse::<i32>().ok()).unwrap_or(0);
            }
        }
    }
    let raw_type =
        obj_string(video, &["content_type", "contentType", "mime_type", "mime"]).unwrap_or_default();
    let content_type = if raw_type.contains('/') { raw_type } else { String::new() };
    let label = clean_label(&obj_string(video, &["label", "name", "quality_label"]).unwrap_or_default());
    let bit_rate = (obj_long(video, &["bit_rate", "bitrate", "bitRate"]) as i32).max(0);
    Some(SourceVariant { url, width, height, bit_rate, content_type, label })
}

fn variant_arrays(video: &JMap) -> Vec<Vec<serde_json::Value>> {
    let mut arrays = Vec::new();
    for key in ["variants", "mp4_variants", "sources"] {
        if let Some(a) = obj_array(video, key) {
            arrays.push(a.clone());
        }
    }
    if let Some(info) = obj_object(video, "video_info") {
        if let Some(a) = obj_array(info, "variants") {
            arrays.push(a.clone());
        }
    }
    arrays
}

pub fn parse_json(file_name: &str, text: &str) -> BizResult<ParsedFile> {
    let root: serde_json::Value = match serde_json::from_str(text) {
        Ok(value) => value,
        // Kotlin's Json is lenient and throws SerializationException; let Kotlin
        // preserve the exact exception/warning text for unparseable JSON.
        Err(_) => return Err(BizError::fallback("catalog json parse")),
    };
    let mut warnings: Vec<String> = Vec::new();
    let posts_element: Vec<serde_json::Value> = match &root {
        serde_json::Value::Array(items) => items.clone(),
        serde_json::Value::Object(obj) => {
            let mut found = Vec::new();
            for key in ["posts", "items", "data"] {
                if let Some(items) = obj.get(key).and_then(serde_json::Value::as_array) {
                    found = items.clone();
                    break;
                }
            }
            found
        }
        _ => Vec::new(),
    };
    if posts_element.is_empty() {
        warnings.push("JSON 里没有 posts。".into());
    }
    let meta_name = root
        .as_object()
        .and_then(|obj| obj.get("meta"))
        .and_then(serde_json::Value::as_object)
        .and_then(|meta| {
            obj_string(meta, &["name"])
                .or_else(|| obj_string(meta, &["title"]))
                .or_else(|| obj_string(meta, &["label"]))
        })
        .unwrap_or_default();
    let mut posts: Vec<PostRecord> = Vec::new();
    for (index, element) in posts_element.iter().enumerate() {
        let Some(obj) = element.as_object() else {
            warnings.push(format!("第 {} 条不是对象，已跳过。", index + 1));
            continue;
        };
        let url = obj_string(obj, &["url", "post_url", "link"]).unwrap_or_default();
        let status = parse_status(&url);
        let raw_id = obj_string(obj, &["id", "post_id", "status_id"]).unwrap_or_default();
        let post_id = if raw_id.trim().is_empty() {
            status.as_ref().map(|(_, id)| id.clone()).unwrap_or_default()
        } else {
            raw_id
        };
        if post_id.trim().is_empty() {
            warnings.push(format!("第 {} 条没有帖子 id，已跳过。", index + 1));
            continue;
        }
        let mut account = obj_string(obj, &["account", "screen_name", "user", "username"])
            .unwrap_or_default();
        if account.trim().is_empty() {
            account = status.as_ref().map(|(u, _)| u.clone()).unwrap_or_default();
        }
        let account = clean_account(&account);
        let caption = clean_caption(
            &obj_string(obj, &["caption", "text", "title", "full_text"]).unwrap_or_default(),
        );
        let created = obj_string(obj, &["created_at_shanghai", "created_at", "time"])
            .unwrap_or_default();
        let sensitive = obj_bool(obj, &["possibly_sensitive", "sensitive"]);
        let raw_videos = obj_array(obj, "videos")
            .or_else(|| obj_array(obj, "media"))
            .cloned()
            .unwrap_or_default();
        let mut videos = Vec::new();
        for video_element in raw_videos {
            let Some(video) = video_element.as_object() else { continue };
            let mp4 = obj_string(video, &["best_mp4_url", "mp4_url", "url"]).unwrap_or_default();
            let duration_label = obj_string(video, &["duration"]).unwrap_or_default();
            let duration_ms = {
                let raw = obj_long(video, &["duration_ms", "durationMs"]);
                if raw > 0 {
                    raw
                } else {
                    duration_label_to_millis(&duration_label)
                }
            };
            let width = (obj_long(video, &["width"]) as i32).max(0);
            let height = (obj_long(video, &["height"]) as i32).max(0);
            let bit_rate = (obj_long(video, &["best_mp4_bit_rate", "bitrate", "bit_rate"]) as i32).max(0);
            let telegram = telegram_ref(obj_object(video, "telegram"));
            let pikpak = obj_object(video, "pikpak");
            let declared = obj_string(video, &["media_type", "type"]).unwrap_or_default();
            let telegram_item = telegram.is_some() || declared.eq_ignore_ascii_case("telegram");
            let pikpak_item =
                !telegram_item && (pikpak.is_some() || declared.eq_ignore_ascii_case("pikpak"));
            let raw_variants = if pikpak_item {
                read_pikpak_variants(video, pikpak)?
            } else {
                let mut out = Vec::new();
                for array in variant_arrays(video) {
                    for element in array {
                        if let Some(obj) = element.as_object() {
                            if let Some(v) = read_variant(obj) {
                                out.push(v);
                            }
                        }
                    }
                }
                out
            };
            let best_url = if pikpak_item { "" } else { &mp4 };
            let variants = normalize_variants(raw_variants, best_url, width, height, bit_rate);
            let playback = if telegram_item || pikpak_item {
                String::new()
            } else if mp4.starts_with("http://") || mp4.starts_with("https://") {
                mp4.clone()
            } else {
                variants.first().map(|v| v.url.clone()).unwrap_or_default()
            };
            let mut media_key = obj_string(video, &["media_key", "key"]).unwrap_or_default();
            if media_key.trim().is_empty() {
                media_key = if let Some((chat, message)) = telegram {
                    format!("{}:{}", chat, message)
                } else if pikpak_item {
                    pikpak_media_key(pikpak)
                } else {
                    String::new()
                };
            }
            let media_type = if telegram_item {
                "telegram".into()
            } else if pikpak_item {
                "pikpak".into()
            } else if declared.trim().is_empty() {
                "video".into()
            } else {
                declared.clone()
            };
            let computed_duration_label = if duration_label.trim().is_empty() {
                format_clock(duration_ms)
            } else {
                duration_label.clone()
            };
            let out_duration_label = if duration_ms > 0 || !duration_label.trim().is_empty() {
                computed_duration_label
            } else {
                String::new()
            };
            let preview = obj_string(video, &["preview_image_url", "preview", "poster", "thumb"])
                .unwrap_or_default();
            videos.push(VideoAsset {
                media_key,
                media_type,
                duration_ms,
                duration_label: out_duration_label,
                width,
                height,
                preview_image_url: preview,
                mp4_url: playback,
                bit_rate,
                account: account.clone(),
                post_url: canonical_post_url(&account, &post_id, &url),
                caption: caption.clone(),
                created_at_shanghai: created.clone(),
                possibly_sensitive: sensitive,
                variants,
            });
        }
        let post_url = canonical_post_url(&account, &post_id, &url);
        posts.push(PostRecord {
            account,
            post_id,
            post_url,
            caption,
            created_at_shanghai: created,
            duration_label: String::new(),
            possibly_sensitive: sensitive,
            videos,
        });
    }
    Ok(ParsedFile {
        suggested_name: suggest_name(file_name, &posts, &meta_name),
        format: "json".into(),
        posts,
        warnings,
    })
}

fn br_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| RegexBuilder::new(r"<br>").case_insensitive(true).build().unwrap())
}

fn extract_link(cell: &str) -> (String, String) {
    let cleaned = br_re().replace_all(cell, " ").trim().to_string();
    if let Some(captures) = markdown_link_re().captures(&cleaned) {
        let caption = captures.get(1).map(|m| m.as_str()).unwrap_or("");
        let url = captures.get(2).map(|m| m.as_str()).unwrap_or("").trim();
        return (clean_caption(caption), url.to_string());
    }
    let url = bare_url_re()
        .find(&cleaned)
        .map(|m| m.as_str().trim_end_matches(&['.', ',', '，', '。', ')'][..]).to_string())
        .unwrap_or_default();
    let caption_raw = if url.is_empty() {
        cleaned.clone()
    } else {
        cleaned.replace(&url, " ")
    };
    (clean_caption(&caption_raw), url)
}

fn clean_header(header: &str) -> String {
    let trimmed = header.trim().trim_matches(|c| c == '*' || c == ' ');
    trimmed.replace(' ', "").replace('\u{3000}', "").to_lowercase()
}

fn column_role(header: &str) -> Option<&'static str> {
    let text = clean_header(header);
    if text.contains("账号") || text == "account" || text == "user" || text.contains("作者") {
        Some("account")
    } else if text.contains("时间") || text.contains("created") {
        Some("time")
    } else if text.contains("时长") || text == "duration" {
        Some("duration")
    } else if text.contains("原帖")
        || text == "url"
        || text == "link"
        || (text.contains("链接") && !text.contains("标题"))
    {
        Some("url")
    } else if text.contains("标题")
        || text.contains("caption")
        || text.contains("文案")
        || text.contains("内容")
    {
        Some("title")
    } else if text.contains("帖子") || text == "post" {
        Some("post")
    } else {
        None
    }
}

fn split_pipes(body: &str) -> Vec<String> {
    let mut cells = Vec::new();
    let mut current = String::new();
    let mut escaped = false;
    for ch in body.chars() {
        if escaped {
            current.push(ch);
            escaped = false;
        } else if ch == '\\' {
            escaped = true;
        } else if ch == '|' {
            cells.push(std::mem::take(&mut current));
        } else {
            current.push(ch);
        }
    }
    cells.push(current);
    cells
}

fn split_markdown_row(line: &str) -> Vec<String> {
    let trimmed = line.trim();
    if !trimmed.starts_with('|') {
        return Vec::new();
    }
    let without_start = trimmed.strip_prefix('|').unwrap_or(trimmed);
    let body = without_start.strip_suffix('|').unwrap_or(without_start);
    split_pipes(body)
        .iter()
        .map(|cell| decode_entities(cell).trim().to_string())
        .collect()
}

fn is_separator(cells: &[String]) -> bool {
    if cells.is_empty() {
        return false;
    }
    cells.iter().all(|cell| {
        let text = cell.trim();
        text.is_empty() || separator_re().is_match(text)
    })
}

fn row_to_post(
    row: &[String],
    roles: &[Option<&'static str>],
    warnings: &mut Vec<String>,
    line_no: usize,
) -> Option<PostRecord> {
    let values = |role: &str| -> Vec<String> {
        row.iter()
            .enumerate()
            .filter_map(|(index, cell)| {
                if roles.get(index).copied().flatten() == Some(role) {
                    Some(cell.clone())
                } else {
                    None
                }
            })
            .collect()
    };
    let account = clean_account(&values("account").first().cloned().unwrap_or_default());
    let time = values("time").first().cloned().unwrap_or_default().trim().to_string();
    let duration = values("duration").first().cloned().unwrap_or_default().trim().to_string();
    let title_cell = values("title").join(" ").trim().to_string();
    let post_cell = values("post").join(" ").trim().to_string();
    let url_cell = values("url").join(" ").trim().to_string();
    let from_post = extract_link(&if post_cell.trim().is_empty() { &title_cell } else { &post_cell });
    let from_url = extract_link(&url_cell);
    let raw_url = if !from_url.1.trim().is_empty() { from_url.1.clone() } else { from_post.1.clone() };
    let Some((url_user, post_id)) = parse_status(&raw_url) else {
        if row.iter().any(|cell| !cell.trim().is_empty()) {
            warnings.push(format!("第 {} 行没有 x.com / twitter.com 帖子链接，已跳过。", line_no));
        }
        return None;
    };
    let title_without_link = extract_link(&title_cell).0;
    let caption = [from_url.0, title_without_link, from_post.0]
        .into_iter()
        .find(|c| !c.trim().is_empty())
        .unwrap_or_default();
    let caption = clean_caption(&caption);
    let account_final = if account.trim().is_empty() {
        clean_account(&url_user)
    } else {
        account.clone()
    };
    let canonical_account = if account.trim().is_empty() { url_user.clone() } else { account.clone() };
    Some(PostRecord {
        account: account_final,
        post_id: post_id.clone(),
        post_url: canonical_post_url(&canonical_account, &post_id, &raw_url),
        caption,
        created_at_shanghai: time,
        duration_label: duration,
        possibly_sensitive: false,
        videos: Vec::new(),
    })
}

pub fn kotlin_lines(text: &str) -> Vec<String> {
    let mut lines = Vec::new();
    let mut current = String::new();
    let chars: Vec<char> = text.chars().collect();
    let mut i = 0usize;
    while i < chars.len() {
        let ch = chars[i];
        if ch == '\r' {
            lines.push(std::mem::take(&mut current));
            if i + 1 < chars.len() && chars[i + 1] == '\n' {
                i += 2;
            } else {
                i += 1;
            }
        } else if ch == '\n' {
            lines.push(std::mem::take(&mut current));
            i += 1;
        } else {
            current.push(ch);
            i += 1;
        }
    }
    lines.push(current);
    lines
}

pub fn parse_markdown(file_name: &str, text: &str) -> ParsedFile {
    let mut warnings = Vec::new();
    let mut posts: Vec<PostRecord> = Vec::new();
    let lines = kotlin_lines(text);
    let mut index = 0usize;
    let mut tables = 0usize;
    while index < lines.len() {
        let cells = split_markdown_row(&lines[index]);
        let roles: Vec<Option<&'static str>> = cells.iter().map(|c| column_role(c)).collect();
        let header = roles.iter().any(|r| *r == Some("account"))
            && roles
                .iter()
                .any(|r| matches!(*r, Some("post") | Some("title") | Some("url")));
        if !header {
            index += 1;
            continue;
        }
        tables += 1;
        index += 1;
        if index < lines.len() && is_separator(&split_markdown_row(&lines[index])) {
            index += 1;
        }
        while index < lines.len() {
            let row = split_markdown_row(&lines[index]);
            if row.is_empty() {
                break;
            }
            if is_separator(&row) {
                index += 1;
                continue;
            }
            let line_no = posts.len() + 1;
            if let Some(record) = row_to_post(&row, &roles, &mut warnings, line_no) {
                posts.push(record);
            }
            index += 1;
        }
    }
    if tables == 0 {
        warnings.push("没有找到目录表格。".into());
    }
    ParsedFile {
        suggested_name: suggest_name(file_name, &posts, ""),
        format: "markdown".into(),
        posts,
        warnings,
    }
}

fn looks_like_csv(text: &str) -> bool {
    let first = text
        .split(['\n', '\r'])
        .find(|line| !line.trim().is_empty())
        .map(|s| s.trim().to_string())
        .unwrap_or_default();
    let trimmed_start = first.trim_start();
    first.contains(',')
        && !trimmed_start.starts_with('|')
        && (first.contains("账号") || first.contains("原帖") || first.contains("标题"))
}

pub fn parse_csv_rows(text: &str) -> Vec<Vec<String>> {
    let source = strip_bom(text);
    let mut rows: Vec<Vec<String>> = Vec::new();
    let mut row: Vec<String> = Vec::new();
    let mut cell = String::new();
    let mut quoted = false;
    let chars: Vec<char> = source.chars().collect();
    let mut index = 0usize;
    while index < chars.len() {
        let ch = chars[index];
        if quoted {
            if ch == '"' {
                if index + 1 < chars.len() && chars[index + 1] == '"' {
                    cell.push('"');
                    index += 2;
                    continue;
                }
                quoted = false;
            } else {
                cell.push(ch);
            }
        } else {
            match ch {
                '"' => quoted = true,
                ',' => {
                    row.push(std::mem::take(&mut cell));
                }
                '\n' => {
                    row.push(std::mem::take(&mut cell));
                    rows.push(std::mem::take(&mut row));
                }
                '\r' => {}
                other => cell.push(other),
            }
        }
        index += 1;
    }
    if !cell.is_empty() || !row.is_empty() {
        row.push(cell);
        rows.push(row);
    }
    rows.into_iter()
        .filter(|r| !r.iter().all(|c| c.trim().is_empty()))
        .collect()
}

pub fn parse_csv(file_name: &str, text: &str) -> ParsedFile {
    let mut warnings = Vec::new();
    let rows = parse_csv_rows(text);
    if rows.is_empty() {
        return ParsedFile {
            suggested_name: suggest_name(file_name, &[], ""),
            format: "csv".into(),
            posts: Vec::new(),
            warnings: vec!["CSV 是空的。".into()],
        };
    }
    let roles: Vec<Option<&'static str>> = rows[0].iter().map(|c| column_role(c)).collect();
    if !roles.iter().any(|r| *r == Some("account"))
        || !roles
            .iter()
            .any(|r| matches!(*r, Some("post") | Some("title") | Some("url")))
    {
        warnings.push("CSV 表头里没有账号和帖子链接列。".into());
    }
    let mut posts: Vec<PostRecord> = Vec::new();
    for (index, row) in rows.iter().skip(1).enumerate() {
        if row.iter().all(|c| c.trim().is_empty()) {
            continue;
        }
        let line_no = index + 2;
        if let Some(record) = row_to_post(row, &roles, &mut warnings, line_no) {
            posts.push(record);
        }
    }
    ParsedFile {
        suggested_name: suggest_name(file_name, &posts, ""),
        format: "csv".into(),
        posts,
        warnings,
    }
}

pub fn parse_file(file_name: &str, text: &str) -> BizResult<ParsedFile> {
    let stripped = strip_bom(text);
    let body = stripped.replace("\r\n", "\n").replace('\r', "\n");
    let trimmed = body.trim().to_string();
    let ext = match file_name.rfind('.') {
        Some(pos) => file_name[pos + 1..].to_lowercase(),
        None => String::new(),
    };
    if ext == "json" || trimmed.starts_with('{') || trimmed.starts_with('[') {
        parse_json(file_name, &trimmed)
    } else if ext == "csv" || looks_like_csv(&trimmed) {
        Ok(parse_csv(file_name, &body))
    } else {
        Ok(parse_markdown(file_name, &body))
    }
}
