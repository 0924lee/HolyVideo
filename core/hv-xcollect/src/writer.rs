use std::collections::BTreeMap;

use chrono::{DateTime, Datelike, FixedOffset, NaiveDateTime, TimeZone, Utc};
use hv_model::{
    clean_label, format_clock, normalize_variants, Catalog, CatalogMeta, Post, SourceVariant,
    VideoItem,
};
use regex::Regex;
use serde_json::{Map, Value};

use crate::safety::XSafety;
use crate::timeline::{XRawPost, XRawVideo};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct XCatalogDraft {
    pub json: String,
    pub markdown: String,
    pub kept: usize,
    pub skipped_retweets: usize,
    pub skipped_replies: usize,
    pub skipped_no_video: usize,
    pub skipped_foreign: usize,
    pub skipped_safety: usize,
    pub safety_ids: Vec<String>,
}

struct BuiltPost {
    id: String,
    caption: String,
    instant: DateTime<Utc>,
    sensitive: bool,
    videos: Vec<BuiltVideo>,
}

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

/// 对照 Android `XCatalogWriter`。
pub struct XCatalogWriter;

impl XCatalogWriter {
    pub fn build(
        raw_posts: &[XRawPost],
        account: &str,
        owner_id: &str,
        collected_at: DateTime<Utc>,
        include_retweets: bool,
        skip_replies: bool,
        keep_foreign_videos: bool,
        split_after: usize,
    ) -> XCatalogDraft {
        let mut skipped_retweets = 0;
        let mut skipped_replies = 0;
        let mut skipped_no_video = 0;
        let mut skipped_foreign = 0;
        let mut skipped_safety = 0;
        let mut safety_ids = Vec::new();
        let mut posts: Vec<BuiltPost> = Vec::new();
        let mut seen = std::collections::HashSet::new();

        for raw in raw_posts {
            if raw.id.is_empty() || seen.contains(&raw.id) {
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
            let caption = collapse_whitespace(&raw.caption).trim().to_string();
            let tags = raw
                .hashtags
                .iter()
                .map(|tag| format!("#{}", tag))
                .collect::<Vec<_>>()
                .join(" ");
            if XSafety::disallowed([caption.as_str(), tags.as_str()]) {
                skipped_safety += 1;
                safety_ids.push(raw.id.clone());
                continue;
            }
            let videos = match select_videos(raw, owner_id, keep_foreign_videos) {
                None => {
                    skipped_foreign += 1;
                    continue;
                }
                Some(videos) => videos,
            };
            if videos.is_empty() {
                skipped_no_video += 1;
                continue;
            }
            seen.insert(raw.id.clone());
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
        let json = document(account, collected_at, &posts);
        let markdown = markdown(account, collected_at, &posts, split_after);
        XCatalogDraft {
            json,
            markdown,
            kept: posts.len(),
            skipped_retweets,
            skipped_replies,
            skipped_no_video,
            skipped_foreign,
            skipped_safety,
            safety_ids,
        }
    }

    /// 单独导出 JSON（供测试/FFI 复用）。
    pub fn to_json(posts: &[(String, String, DateTime<Utc>, bool, Vec<XRawVideo>)], account: &str, collected_at: DateTime<Utc>) -> String {
        let built: Vec<BuiltPost> = posts
            .iter()
            .filter_map(|(id, caption, instant, sensitive, videos)| {
                let videos: Vec<BuiltVideo> = videos.iter().filter_map(|v| rank(v, id)).collect();
                if videos.is_empty() {
                    None
                } else {
                    Some(BuiltPost {
                        id: id.clone(),
                        caption: caption.clone(),
                        instant: *instant,
                        sensitive: *sensitive,
                        videos,
                    })
                }
            })
            .collect();
        document(account, collected_at, &built)
    }
}

fn select_videos(raw: &XRawPost, owner_id: &str, keep_foreign_videos: bool) -> Option<Vec<BuiltVideo>> {
    let mut videos = Vec::new();
    let mut foreign = false;
    for item in &raw.videos {
        if !keep_foreign_videos
            && !raw.is_retweet
            && !item.source_user_id.is_empty()
            && !owner_id.is_empty()
            && item.source_user_id != owner_id
        {
            foreign = true;
            continue;
        }
        if let Some(ranked) = rank(item, &raw.id) {
            videos.push(ranked);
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

fn rank(raw: &XRawVideo, post_id: &str) -> Option<BuiltVideo> {
    let mut ranked = normalize_variants(raw.variants.clone(), "", 0, 0, 0);
    if ranked.is_empty() {
        return None;
    }
    let best = &ranked[0];
    if (best.width <= 0 || best.height <= 0) && raw.width > 0 && raw.height > 0 {
        ranked[0].width = raw.width;
        ranked[0].height = raw.height;
    }
    let mut labeled = Vec::with_capacity(ranked.len());
    for variant in ranked {
        let label = if variant.width > 0 && variant.height > 0 {
            clean_label(&format!("{}p", variant.width.min(variant.height)))
        } else {
            String::new()
        };
        // 清理来自 X 原始 variant 的非法 label（例如 URL 冒充 label）
        let mut cleaned = variant;
        cleaned.label = label;
        labeled.push(cleaned);
    }
    let chosen = labeled.first()?.clone();
    let _ = post_id;
    Some(BuiltVideo {
        media_type: if raw.media_type.trim().is_empty() {
            "video".to_string()
        } else {
            raw.media_type.clone()
        },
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

fn document(account: &str, collected_at: DateTime<Utc>, posts: &[BuiltPost]) -> String {
    let shanghai = shanghai_offset();
    let collected = collected_at
        .with_timezone(&shanghai)
        .format("%Y-%m-%d %H:%M:%S")
        .to_string();
    let meta = CatalogMeta {
        name: account.to_string(),
        account: account.to_string(),
        post_count: Some(posts.len() as u64),
        collected_at_shanghai: collected,
        ..Default::default()
    };
    let mut model_posts = Vec::with_capacity(posts.len());
    for post in posts {
        let local = post.instant.with_timezone(&shanghai);
        let mut extra = Map::new();
        extra.insert(
            "created_at_utc".to_string(),
            Value::String(
                post.instant
                    .format("%Y-%m-%dT%H:%M:%SZ")
                    .to_string(),
            ),
        );
        let videos = post
            .videos
            .iter()
            .map(|video| {
                let duration_label = format_clock(video.duration_ms);
                let preview = if video.preview.starts_with("http://")
                    || video.preview.starts_with("https://")
                {
                    video.preview.clone()
                } else {
                    String::new()
                };
                let mut variants = Vec::new();
                for variant in &video.variants {
                    let mut extra = Map::new();
                    // XCatalogWriter 不写 variant 的额外字段，但保留合法 content type。
                    let _ = &mut extra;
                    variants.push(SourceVariant {
                        url: variant.url.clone(),
                        width: variant.width,
                        height: variant.height,
                        bit_rate: variant.bit_rate,
                        content_type: variant.content_type.clone(),
                        label: variant.label.clone(),
                        media_id: None,
                        original: false,
                        extra,
                    });
                }
                VideoItem {
                    media_key: video.media_key.clone(),
                    media_type: video.media_type.clone(),
                    duration_ms: video.duration_ms,
                    duration_label,
                    width: video.width,
                    height: video.height,
                    preview_image_url: preview,
                    mp4_url: video.best_url.clone(),
                    bit_rate: video.bit_rate,
                    account: String::new(),
                    post_url: String::new(),
                    caption: String::new(),
                    created_at_shanghai: String::new(),
                    possibly_sensitive: false,
                    variants,
                    extra: Map::new(),
                }
            })
            .collect();
        model_posts.push(Post {
            account: account.to_string(),
            post_id: post.id.clone(),
            post_url: format!("https://x.com/{}/status/{}", account, post.id),
            caption: post.caption.clone(),
            created_at_shanghai: local.format("%Y-%m-%d %H:%M:%S").to_string(),
            duration_label: String::new(),
            possibly_sensitive: post.sensitive,
            videos,
            extra,
        });
    }
    let catalog = Catalog {
        meta,
        posts: model_posts,
        extra: Map::new(),
        warnings: Vec::new(),
    };
    let mut text = serde_json::to_string_pretty(&catalog).expect("serialize catalog");
    text.push('\n');
    text
}

fn markdown(account: &str, collected_at: DateTime<Utc>, posts: &[BuiltPost], split_after: usize) -> String {
    let shanghai = shanghai_offset();
    let collected = collected_at
        .with_timezone(&shanghai)
        .format("%Y-%m-%d %H:%M:%S")
        .to_string();
    if posts.len() > split_after {
        let mut by_year: BTreeMap<String, Vec<&BuiltPost>> = BTreeMap::new();
        for post in posts {
            let year = post
                .instant
                .with_timezone(&shanghai)
                .format("%Y")
                .to_string();
            by_year.entry(year).or_default().push(post);
        }
        let mut years: Vec<String> = by_year.keys().cloned().collect();
        years.sort_by(|a, b| b.cmp(a));
        let mut index = String::new();
        index.push_str(&format!("# {} 目录\n\n", account));
        index.push_str(&format!("账号：@{}\n", account));
        index.push_str(&format!("收集时间（上海）：{}\n", collected));
        index.push_str(&format!("帖子数：{}\n\n", posts.len()));
        index.push_str("帖子较多，按年份拆开。播放请用 JSON。这里的链接只是原帖。\n\n");
        for year in &years {
            index.push_str(&format!("- {} 见同一次导出的 Markdown。\n", year));
        }
        index.push('\n');
        let tables: Vec<String> = years
            .iter()
            .map(|year| {
                table(
                    account,
                    &collected,
                    &format!("{} {}", account, year),
                    by_year.get(year).map(|v| v.as_slice()).unwrap_or(&[]),
                    &shanghai,
                )
            })
            .collect();
        return format!("{}{}", index, tables.join("\n"));
    }
    let refs: Vec<&BuiltPost> = posts.iter().collect();
    table(account, &collected, account, &refs, &shanghai)
}

fn table(
    account: &str,
    collected: &str,
    title: &str,
    posts: &[&BuiltPost],
    shanghai: &FixedOffset,
) -> String {
    let mut out = String::new();
    out.push_str(&format!("# {} 目录\n\n", title));
    out.push_str(&format!("账号：@{}\n", account));
    out.push_str(&format!("收集时间（上海）：{}\n", collected));
    out.push_str(&format!("帖子数：{}\n\n", posts.len()));
    out.push_str("这是观看目录。可播放的地址在 JSON 的 posts[].videos[] 里，直链会过期。下面的链接是原帖。\n\n");
    out.push_str("| 账号 | 发帖时间（上海时区） | 时长 | 帖子 |\n");
    out.push_str("| --- | --- | --- | --- |\n");
    for post in posts {
        let duration = post
            .videos
            .first()
            .map(|video| format_clock(video.duration_ms))
            .unwrap_or_default();
        let mut caption: String = post.caption.replace('|', " ");
        if caption.trim().is_empty() {
            caption = "原帖".to_string();
        }
        let caption: String = caption.chars().take(80).collect();
        let time = post
            .instant
            .with_timezone(shanghai)
            .format("%Y-%m-%d %H:%M:%S")
            .to_string();
        out.push_str(&format!(
            "| {} | {} | {} | [{}](https://x.com/{}/status/{}) |\n",
            account, time, duration, caption, account, post.id
        ));
    }
    out.push('\n');
    out
}

fn collapse_whitespace(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut last_space = false;
    for ch in text.chars() {
        if ch.is_whitespace() {
            if !last_space {
                out.push(' ');
            }
            last_space = true;
        } else {
            out.push(ch);
            last_space = false;
        }
    }
    out
}

fn shanghai_offset() -> FixedOffset {
    FixedOffset::east_opt(8 * 3600).expect("valid Shanghai offset")
}

fn twitter_time_re() -> &'static Regex {
    static RE: std::sync::OnceLock<Regex> = std::sync::OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"^[A-Za-z]{3} [A-Za-z]{3} \d{1,2} \d{2}:\d{2}:\d{2} [+-]\d{4} \d{4}$")
            .expect("twitter time regex")
    })
}

fn instant_of(raw: &str, id: &str) -> DateTime<Utc> {
    let text = raw.trim();
    if !text.is_empty() {
        let spaced = text.replace(' ', "T");
        if let Ok(dt) = DateTime::parse_from_rfc3339(&spaced) {
            return dt.with_timezone(&Utc);
        }
        if text.ends_with('Z') {
            if let Ok(dt) = DateTime::parse_from_rfc3339(text) {
                return dt.with_timezone(&Utc);
            }
        }
        if twitter_time_re().is_match(text) {
            if let Ok(dt) = DateTime::parse_from_str(text, "%a %b %d %H:%M:%S %z %Y") {
                return dt.with_timezone(&Utc);
            }
        }
        if let Ok(naive) = NaiveDateTime::parse_from_str(text, "%Y-%m-%d %H:%M:%S") {
            if let Some(dt) = shanghai_offset().from_local_datetime(&naive).single() {
                return dt.with_timezone(&Utc);
            }
        }
        if let Ok(naive) = NaiveDateTime::parse_from_str(text, "%Y-%m-%dT%H:%M:%S") {
            if let Some(dt) = shanghai_offset().from_local_datetime(&naive).single() {
                return dt.with_timezone(&Utc);
            }
        }
        if let Ok(dt) = DateTime::parse_from_str(text, "%Y-%m-%d %H:%M:%S %z") {
            return dt.with_timezone(&Utc);
        }
    }
    if let Ok(snowflake_id) = id.parse::<u64>() {
        let millis = (snowflake_id >> 22) as i64 + 1_288_834_974_657_i64;
        if millis > 0 {
            if let Some(dt) = Utc.timestamp_millis_opt(millis).single() {
                return dt;
            }
        }
    }
    Utc.timestamp_opt(0, 0).single().unwrap_or_else(Utc::now)
}


#[allow(dead_code)]
fn year_of(instant: DateTime<Utc>) -> i32 {
    instant.with_timezone(&shanghai_offset()).year()
}
