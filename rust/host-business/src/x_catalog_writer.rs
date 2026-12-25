use crate::error::{BizError, BizResult};
use crate::json_compat::{encode_pretty, json_quoted};
use crate::source_variants::{clean_label, normalize as normalize_variants, SourceVariant};
use crate::time::{format_clock, format_shanghai, format_utc, parse_iso_offset_datetime};
use crate::x_safety::disallowed;
use crate::x_timeline::{XRawPost, XRawVideo};
use chrono::{DateTime, FixedOffset, NaiveDateTime, TimeZone, Utc};
use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::sync::OnceLock;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct XCatalogDraft {
    pub json: String,
    pub markdown: String,
    pub kept: i32,
    pub skipped_retweets: i32,
    pub skipped_replies: i32,
    pub skipped_no_video: i32,
    pub skipped_foreign: i32,
    pub skipped_safety: i32,
    pub safety_ids: Vec<String>,
}

#[derive(Debug, Clone)]
struct BuiltPost {
    id: String,
    caption: String,
    instant: DateTime<Utc>,
    sensitive: bool,
    videos: Vec<BuiltVideo>,
}

#[derive(Debug, Clone)]
struct BuiltVideo {
    media_type: String,
    media_key: String,
    duration_ms: i64,
    width: i32,
    height: i32,
    preview: String,
    best_url: String,
    bit_rate: i32,
    variants: Vec<SourceVariant>,
}

fn whitespace_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[ \t\n\x0B\f\r]+").unwrap())
}

fn shanghai_offset() -> FixedOffset {
    FixedOffset::east_opt(8 * 3600).unwrap()
}

fn rank(raw: &XRawVideo) -> Option<BuiltVideo> {
    let mut ranked = normalize_variants(raw.variants.clone(), "", 0, 0, 0);
    if ranked.is_empty() {
        return None;
    }
    if (ranked[0].width <= 0 || ranked[0].height <= 0) && raw.width > 0 && raw.height > 0 {
        ranked[0].width = raw.width;
        ranked[0].height = raw.height;
    }
    let labeled: Vec<SourceVariant> = ranked
        .into_iter()
        .map(|variant| {
            let label = if variant.width > 0 && variant.height > 0 {
                clean_label(&format!("{}p", variant.width.min(variant.height)))
            } else {
                String::new()
            };
            SourceVariant { label, ..variant }
        })
        .collect();
    let chosen = labeled[0].clone();
    let media_type = if raw.media_type.trim().is_empty() {
        "video".into()
    } else {
        raw.media_type.clone()
    };
    Some(BuiltVideo {
        media_type,
        media_key: raw.media_key.clone(),
        duration_ms: raw.duration_ms.max(0),
        width: chosen.width,
        height: chosen.height,
        preview: raw.preview.clone(),
        best_url: chosen.url.clone(),
        bit_rate: chosen.bit_rate,
        variants: labeled,
    })
}

fn select_videos(
    raw: &XRawPost,
    owner_id: &str,
    keep_foreign_videos: bool,
) -> Option<Vec<BuiltVideo>> {
    let mut videos = Vec::new();
    let mut foreign = false;
    for item in &raw.videos {
        if !keep_foreign_videos
            && !raw.is_retweet
            && !item.source_user_id.trim().is_empty()
            && !owner_id.trim().is_empty()
            && item.source_user_id != owner_id
        {
            foreign = true;
            continue;
        }
        match rank(item) {
            Some(video) => videos.push(video),
            None => continue,
        }
    }
    if !videos.is_empty() {
        return Some(videos);
    }
    if foreign {
        None
    } else {
        Some(Vec::new())
    }
}

fn parse_twitter_time(text: &str) -> Option<DateTime<Utc>> {
    // Twitter's created_at, e.g. "Mon Dec 01 00:00:00 +0000 2025".
    for fmt in ["%a %b %d %H:%M:%S %z %Y", "%a %b %d %H:%M:%S %Z %Y"] {
        if let Ok(dt) = DateTime::parse_from_str(text, fmt) {
            return Some(dt.with_timezone(&Utc));
        }
    }
    None
}

fn instant_of(raw: &str, id: &str) -> DateTime<Utc> {
    let text = raw.trim();
    if !text.is_empty() {
        // OffsetDateTime.parse(text.replace(" ", "T"))
        let replaced = text.replace(' ', "T");
        if let Some(dt) = parse_iso_offset_datetime(&replaced) {
            return dt;
        }
        if text.ends_with('Z') {
            if let Some(dt) = parse_iso_offset_datetime(text) {
                return dt;
            }
        }
        if let Some(dt) = parse_twitter_time(text) {
            return dt;
        }
        if let Ok(naive) = NaiveDateTime::parse_from_str(text, "%Y-%m-%d %H:%M:%S") {
            let local = shanghai_offset().from_local_datetime(&naive);
            if let Some(dt) = local.single() {
                return dt.with_timezone(&Utc);
            }
            if let Some(dt) = local.earliest() {
                return dt.with_timezone(&Utc);
            }
        }
    }
    let snowflake = crate::json_compat::kotlin_long_or_null(id)
        .map(|value| value.wrapping_shr(22).wrapping_add(1_288_834_974_657i64));
    match snowflake {
        Some(ms) if ms > 0 => Utc
            .timestamp_millis_opt(ms)
            .single()
            .unwrap_or_else(|| Utc.timestamp_opt(0, 0).single().unwrap()),
        _ => Utc.timestamp_opt(0, 0).single().unwrap(),
    }
}

fn document(account: &str, collected_at: &DateTime<Utc>, posts: &[BuiltPost]) -> String {
    let mut root: Map<String, Value> = Map::new();
    let mut meta: Map<String, Value> = Map::new();
    meta.insert("name".into(), Value::String(account.to_string()));
    meta.insert("account".into(), Value::String(account.to_string()));
    meta.insert("post_count".into(), Value::from(posts.len() as i64));
    meta.insert(
        "collected_at_shanghai".into(),
        Value::String(format_shanghai(collected_at)),
    );
    root.insert("meta".into(), Value::Object(meta));
    let mut post_values: Vec<Value> = Vec::new();
    for post in posts {
        let mut obj: Map<String, Value> = Map::new();
        obj.insert("account".into(), Value::String(account.to_string()));
        obj.insert("id".into(), Value::String(post.id.clone()));
        obj.insert(
            "url".into(),
            Value::String(format!("https://x.com/{}/status/{}", account, post.id)),
        );
        obj.insert("caption".into(), Value::String(post.caption.clone()));
        obj.insert(
            "created_at_utc".into(),
            Value::String(format_utc(&post.instant)),
        );
        obj.insert(
            "created_at_shanghai".into(),
            Value::String(format_shanghai(&post.instant)),
        );
        if post.sensitive {
            obj.insert("possibly_sensitive".into(), Value::Bool(true));
        }
        let mut videos: Vec<Value> = Vec::new();
        for video in &post.videos {
            let mut vobj: Map<String, Value> = Map::new();
            vobj.insert("media_type".into(), Value::String(video.media_type.clone()));
            if !video.media_key.trim().is_empty() {
                vobj.insert("media_key".into(), Value::String(video.media_key.clone()));
            }
            vobj.insert("duration_ms".into(), Value::from(video.duration_ms));
            vobj.insert(
                "duration".into(),
                Value::String(format_clock(video.duration_ms)),
            );
            vobj.insert("width".into(), Value::from(video.width));
            vobj.insert("height".into(), Value::from(video.height));
            if video.preview.starts_with("http://") || video.preview.starts_with("https://") {
                vobj.insert("preview_image_url".into(), Value::String(video.preview.clone()));
            }
            vobj.insert("best_mp4_url".into(), Value::String(video.best_url.clone()));
            vobj.insert("best_mp4_bit_rate".into(), Value::from(video.bit_rate));
            let mut variants: Vec<Value> = Vec::new();
            for variant in &video.variants {
                let mut qobj: Map<String, Value> = Map::new();
                qobj.insert("url".into(), Value::String(variant.url.clone()));
                qobj.insert("width".into(), Value::from(variant.width));
                qobj.insert("height".into(), Value::from(variant.height));
                qobj.insert("bitRate".into(), Value::from(variant.bit_rate));
                if !variant.content_type.trim().is_empty() {
                    qobj.insert("contentType".into(), Value::String(variant.content_type.clone()));
                }
                if !variant.label.trim().is_empty() {
                    qobj.insert("label".into(), Value::String(variant.label.clone()));
                }
                variants.push(Value::Object(qobj));
            }
            vobj.insert("variants".into(), Value::Array(variants));
            videos.push(Value::Object(vobj));
        }
        obj.insert("videos".into(), Value::Array(videos));
        post_values.push(Value::Object(obj));
    }
    root.insert("posts".into(), Value::Array(post_values));
    let mut out = encode_pretty(&Value::Object(root), 0);
    out.push('\n');
    out
}

fn table(account: &str, collected: &str, title: &str, posts: &[BuiltPost]) -> String {
    let mut out = String::new();
    out.push_str(&format!("# {} 目录\n", title));
    out.push('\n');
    out.push_str(&format!("账号：@{}\n", account));
    out.push_str(&format!("收集时间（上海）：{}\n", collected));
    out.push_str(&format!("帖子数：{}\n", posts.len()));
    out.push('\n');
    out.push_str(
        "这是观看目录。可播放的地址在 JSON 的 posts[].videos[] 里，直链会过期。下面的链接是原帖。\n",
    );
    out.push('\n');
    out.push_str("| 账号 | 发帖时间（上海时区） | 时长 | 帖子 |\n");
    out.push_str("| --- | --- | --- | --- |\n");
    for post in posts {
        let duration = post
            .videos
            .first()
            .map(|v| format_clock(v.duration_ms))
            .unwrap_or_default();
        let replaced = post.caption.replace('|', " ");
        let base = if replaced.trim().is_empty() { "原帖".to_string() } else { replaced };
        let caption = crate::json_compat::take_utf16(&base, 80);
        let time = format_shanghai(&post.instant);
        out.push_str(&format!(
            "| {} | {} | {} | [{}](https://x.com/{}/status/{}) |\n",
            account, time, duration, caption, account, post.id
        ));
    }
    out.push('\n');
    out
}

fn markdown(account: &str, collected_at: &DateTime<Utc>, posts: &[BuiltPost], split_after: i32) -> String {
    let collected = format_shanghai(collected_at);
    if posts.len() as i32 > split_after {
        let mut groups: Vec<(String, Vec<BuiltPost>)> = Vec::new();
        for post in posts {
            let year = format_shanghai(&post.instant).chars().take(4).collect::<String>();
            if let Some((_, group)) = groups.iter_mut().find(|(y, _)| y == &year) {
                group.push(post.clone());
            } else {
                groups.push((year, vec![post.clone()]));
            }
        }
        let mut years: Vec<String> = groups.iter().map(|(y, _)| y.clone()).collect();
        years.sort_by(|a, b| b.chars().cmp(a.chars()));
        let mut index = String::new();
        index.push_str(&format!("# {} 目录\n", account));
        index.push('\n');
        index.push_str(&format!("账号：@{}\n", account));
        index.push_str(&format!("收集时间（上海）：{}\n", collected));
        index.push_str(&format!("帖子数：{}\n", posts.len()));
        index.push('\n');
        index.push_str("帖子较多，按年份拆开。播放请用 JSON。这里的链接只是原帖。\n");
        index.push('\n');
        for year in &years {
            index.push_str(&format!("- {} 见同一次导出的 Markdown。\n", year));
        }
        let tables: Vec<String> = years
            .iter()
            .map(|year| {
                let group = groups.iter().find(|(y, _)| y == year).map(|(_, p)| p.as_slice()).unwrap_or(&[]);
                table(account, &collected, &format!("{} {}", account, year), group)
            })
            .collect();
        return index + "\n" + &tables.join("\n");
    }
    table(account, &collected, account, posts)
}

pub fn build(
    raw_posts: &[XRawPost],
    account: &str,
    owner_id: &str,
    collected_at: DateTime<Utc>,
    include_retweets: bool,
    skip_replies: bool,
    keep_foreign_videos: bool,
    split_after: i32,
) -> XCatalogDraft {
    let mut skipped_retweets = 0i32;
    let mut skipped_replies = 0i32;
    let mut skipped_no_video = 0i32;
    let mut skipped_foreign = 0i32;
    let mut skipped_safety = 0i32;
    let mut safety_ids: Vec<String> = Vec::new();
    let mut posts: Vec<BuiltPost> = Vec::new();
    let mut seen: std::collections::HashSet<&str> = std::collections::HashSet::new();
    for raw in raw_posts {
        if raw.id.trim().is_empty() || seen.contains(raw.id.as_str()) {
            continue;
        }
        if raw.is_retweet && !include_retweets && !keep_foreign_videos {
            skipped_retweets += 1;
            continue;
        }
        if raw.is_reply && skip_replies {
            skipped_replies += 1;
            continue;
        }
        let caption = whitespace_re().replace_all(&raw.caption, " ").trim().to_string();
        let tags = raw
            .hashtags
            .iter()
            .map(|tag| format!("#{}", tag))
            .collect::<Vec<_>>()
            .join(" ");
        if disallowed(&[&caption, &tags]) {
            skipped_safety += 1;
            safety_ids.push(raw.id.clone());
            continue;
        }
        let videos = match select_videos(raw, owner_id, keep_foreign_videos) {
            Some(videos) => videos,
            None => {
                skipped_foreign += 1;
                continue;
            }
        };
        if videos.is_empty() {
            skipped_no_video += 1;
            continue;
        }
        seen.insert(raw.id.as_str());
        let instant = instant_of(&raw.created_at, &raw.id);
        posts.push(BuiltPost {
            id: raw.id.clone(),
            caption,
            instant,
            sensitive: raw.possibly_sensitive,
            videos,
        });
    }
    posts.sort_by(|a, b| b.instant.cmp(&a.instant));
    let json = document(account, &collected_at, &posts);
    let markdown_text = markdown(account, &collected_at, &posts, split_after);
    XCatalogDraft {
        json,
        markdown: markdown_text,
        kept: posts.len() as i32,
        skipped_retweets,
        skipped_replies,
        skipped_no_video,
        skipped_foreign,
        skipped_safety,
        safety_ids,
    }
}

pub fn build_from_payload(payload: &Value) -> BizResult<XCatalogDraft> {
    let raw_posts: Vec<XRawPost> = serde_json::from_value(
        payload.get("rawPosts").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("x posts payload: {}", e)))?;
    let account = payload.get("account").and_then(Value::as_str).unwrap_or("");
    let owner_id = payload.get("ownerId").and_then(Value::as_str).unwrap_or("");
    let collected_ms = payload.get("collectedAtEpochMs").and_then(Value::as_i64).unwrap_or(0);
    let collected = Utc
        .timestamp_millis_opt(collected_ms)
        .single()
        .unwrap_or_else(|| Utc.timestamp_opt(0, 0).single().unwrap());
    let include_retweets = payload.get("includeRetweets").and_then(Value::as_bool).unwrap_or(false);
    let skip_replies = payload.get("skipReplies").and_then(Value::as_bool).unwrap_or(false);
    let keep_foreign = payload.get("keepForeignVideos").and_then(Value::as_bool).unwrap_or(false);
    let split_after = payload.get("splitAfter").and_then(Value::as_i64).unwrap_or(400) as i32;
    Ok(build(
        &raw_posts,
        account,
        owner_id,
        collected,
        include_retweets,
        skip_replies,
        keep_foreign,
        split_after,
    ))
}

#[allow(dead_code)]
fn _unused_quote(s: &str) -> String {
    json_quoted(s)
}
