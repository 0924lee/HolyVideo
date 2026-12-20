use hv_model::SourceVariant;
use serde_json::{Map, Value};

/// X 原始视频条目（对应 Android `XRawVideo`）。
#[derive(Debug, Clone, PartialEq)]
pub struct XRawVideo {
    pub media_type: String,
    pub media_key: String,
    pub duration_ms: i64,
    pub width: i32,
    pub height: i32,
    pub preview: String,
    pub source_user_id: String,
    pub variants: Vec<SourceVariant>,
}

/// X 原始帖子（对应 Android `XRawPost`）。
#[derive(Debug, Clone, PartialEq)]
pub struct XRawPost {
    pub id: String,
    pub caption: String,
    pub created_at: String,
    pub is_retweet: bool,
    pub is_reply: bool,
    pub possibly_sensitive: bool,
    pub hashtags: Vec<String>,
    pub videos: Vec<XRawVideo>,
    /// 外链推文里 `entities.urls` / `card` 指向的外部地址。不会用来回读原帖视频。
    pub external_urls: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct XUserProfile {
    pub id: String,
    pub screen_name: String,
    pub protected_account: bool,
}

#[derive(Debug, Clone, PartialEq)]
pub struct XTimelinePage {
    pub posts: Vec<XRawPost>,
    pub cursor: Option<String>,
}

/// 对照 Android `XTimeline`：解析 UserMedia / UserTweets / TweetResultByRestId 响应。
pub struct XTimeline;

impl XTimeline {
    pub fn user(root: &Value) -> Option<XUserProfile> {
        let result = root
            .get("data")?
            .get("user")?
            .get("result")?
            .as_object()?;
        if str_of(result, "__typename") == "UserUnavailable" {
            return None;
        }
        let legacy = result.get("legacy").and_then(Value::as_object);
        let id = {
            let direct = str_of(result, "rest_id");
            if direct.is_empty() {
                legacy.map(|l| str_of(l, "id_str")).unwrap_or_default()
            } else {
                direct
            }
        };
        let name = {
            let core_name = result
                .get("core")
                .and_then(Value::as_object)
                .map(|core| str_of(core, "screen_name"))
                .unwrap_or_default();
            if core_name.is_empty() {
                legacy.map(|l| str_of(l, "screen_name")).unwrap_or_default()
            } else {
                core_name
            }
        };
        if id.is_empty() || name.is_empty() {
            return None;
        }
        let locked = result
            .get("privacy")
            .and_then(Value::as_object)
            .map(|privacy| bool_of(privacy, "protected"))
            .or_else(|| legacy.map(|l| bool_of(l, "protected")))
            .unwrap_or(false);
        Some(XUserProfile {
            id,
            screen_name: name.trim_start_matches('@').to_string(),
            protected_account: locked,
        })
    }

    /// 解析 UserMedia / UserTweets 时间线分页（两者指令结构一致）。
    pub fn page(root: &Value) -> XTimelinePage {
        let mut posts = Vec::new();
        let mut cursor: Option<String> = None;
        walk(root, false, &mut posts, &mut cursor);
        let mut seen = std::collections::HashSet::new();
        let mut unique = Vec::new();
        for post in posts {
            if seen.insert(post.id.clone()) {
                unique.push(post);
            }
        }
        XTimelinePage {
            posts: unique,
            cursor,
        }
    }

    /// 解析 TweetResultByRestId 的单条推文响应。
    pub fn tweet_by_rest_id(root: &Value) -> Option<XRawPost> {
        let result = root
            .get("data")?
            .get("tweetResult")?
            .get("result")
            .or_else(|| {
                root.get("data")?
                    .get("tweet_result")?
                    .get("result")
            })?;
        parse_tweet_value(result)
    }
}

/// 显式入口：解析 UserMedia 响应。
pub fn parse_user_media(root: &Value) -> XTimelinePage {
    XTimeline::page(root)
}

/// 显式入口：解析 UserTweets 响应。
pub fn parse_user_tweets(root: &Value) -> XTimelinePage {
    XTimeline::page(root)
}

/// 显式入口：解析 TweetResultByRestId 响应。
pub fn parse_tweet_result_by_rest_id(root: &Value) -> Option<XRawPost> {
    XTimeline::tweet_by_rest_id(root)
}

fn walk(
    element: &Value,
    inside_quote: bool,
    posts: &mut Vec<XRawPost>,
    cursor: &mut Option<String>,
) {
    match element {
        Value::Array(items) => {
            for item in items {
                walk(item, inside_quote, posts, cursor);
            }
        }
        Value::Object(obj) => {
            let cursor_type = str_of(obj, "cursorType");
            let entry_id = str_of(obj, "entryId");
            if cursor_type.eq_ignore_ascii_case("bottom")
                || entry_id.to_lowercase().starts_with("cursor-bottom")
            {
                let value = str_of(obj, "value");
                if !value.is_empty() {
                    *cursor = Some(value);
                }
            }
            if !inside_quote && looks_like_tweet(obj) {
                if let Some(post) = parse_tweet(obj) {
                    posts.push(post);
                }
                return;
            }
            for (key, child) in obj {
                let quoted = inside_quote
                    || key == "quoted_status_result"
                    || key == "quoted_status";
                walk(child, quoted, posts, cursor);
            }
        }
        _ => {}
    }
}

fn looks_like_tweet(obj: &Map<String, Value>) -> bool {
    let kind = str_of(obj, "__typename");
    if kind == "User" {
        return false;
    }
    if kind == "TweetWithVisibilityResults" {
        return obj.get("tweet").map(Value::is_object).unwrap_or(false);
    }
    let id = str_of(obj, "rest_id");
    if id.is_empty() || !id.chars().all(|c| c.is_ascii_digit()) {
        return false;
    }
    if kind == "Tweet" {
        return true;
    }
    let legacy = obj.get("legacy").and_then(Value::as_object);
    let text = {
        let t = str_of(obj, "full_text");
        if t.is_empty() {
            legacy.map(|l| str_of(l, "full_text")).unwrap_or_default()
        } else {
            t
        }
    };
    let media = obj.get("extended_entities").map(Value::is_object).unwrap_or(false)
        || legacy
            .map(|l| {
                l.get("extended_entities")
                    .map(Value::is_object)
                    .unwrap_or(false)
            })
            .unwrap_or(false);
    !text.is_empty() || media
}

fn parse_tweet_value(raw: &Value) -> Option<XRawPost> {
    let obj = raw.as_object()?;
    parse_tweet(obj)
}

fn parse_tweet(raw: &Map<String, Value>) -> Option<XRawPost> {
    let tweet = if str_of(raw, "__typename") == "TweetWithVisibilityResults" {
        raw.get("tweet")?.as_object()?
    } else {
        raw
    };
    let legacy = tweet.get("legacy").and_then(Value::as_object);
    let id = {
        let direct = str_of(tweet, "rest_id");
        if direct.is_empty() {
            legacy.map(|l| str_of(l, "id_str")).unwrap_or_default()
        } else {
            direct
        }
    };
    if id.is_empty() {
        return None;
    }
    let note = tweet
        .get("note_tweet")
        .and_then(|v| v.get("note_tweet_results"))
        .and_then(|v| v.get("result"))
        .and_then(|v| v.get("text"))
        .and_then(Value::as_str)
        .unwrap_or("");
    let caption = if !note.is_empty() {
        note.to_string()
    } else {
        let legacy_text = legacy.map(|l| str_of(l, "full_text")).unwrap_or_default();
        if !legacy_text.is_empty() {
            legacy_text
        } else {
            str_of(tweet, "full_text")
        }
    };
    let created = {
        let legacy_created = legacy.map(|l| str_of(l, "created_at")).unwrap_or_default();
        if !legacy_created.is_empty() {
            legacy_created
        } else {
            str_of(tweet, "created_at")
        }
    };
    let retweet_id = {
        let legacy_id = legacy
            .map(|l| str_of(l, "retweeted_status_id_str"))
            .unwrap_or_default();
        if !legacy_id.is_empty() {
            legacy_id
        } else {
            str_of(tweet, "retweeted_status_id_str")
        }
    };
    let reply_id = {
        let legacy_id = legacy
            .map(|l| str_of(l, "in_reply_to_status_id_str"))
            .unwrap_or_default();
        if !legacy_id.is_empty() {
            legacy_id
        } else {
            str_of(tweet, "in_reply_to_status_id_str")
        }
    };
    let mut hashtags = Vec::new();
    for entities in [
        legacy.and_then(|l| l.get("entities")),
        tweet.get("entities"),
    ]
    .into_iter()
    .flatten()
    {
        if let Some(list) = entities.get("hashtags").and_then(Value::as_array) {
            for entry in list {
                if let Some(obj) = entry.as_object() {
                    let text = str_of(obj, "text");
                    if !text.is_empty() {
                        hashtags.push(text);
                    }
                }
            }
        }
    }
    hashtags.sort();
    hashtags.dedup();
    let own = videos_of(tweet);
    let videos = if !own.is_empty() {
        own
    } else if !retweet_id.is_empty() {
        let inner = tweet
            .get("retweeted_status_result")
            .and_then(|v| v.get("result"))
            .or_else(|| {
                legacy
                    .and_then(|l| l.get("retweeted_status_result"))
                    .and_then(|v| v.get("result"))
            });
        match inner {
            Some(inner) => videos_of_value(inner),
            None => Vec::new(),
        }
    } else {
        Vec::new()
    };
    let possibly_sensitive = legacy
        .map(|l| bool_of(l, "possibly_sensitive"))
        .unwrap_or(false)
        || bool_of(tweet, "possibly_sensitive");
    let external_urls = external_urls(tweet, legacy);
    Some(XRawPost {
        id,
        caption,
        created_at: created,
        is_retweet: !retweet_id.is_empty()
            || tweet
                .get("retweeted_status_result")
                .map(Value::is_object)
                .unwrap_or(false),
        is_reply: !reply_id.is_empty(),
        possibly_sensitive,
        hashtags,
        videos,
        external_urls,
    })
}

fn external_urls(tweet: &Map<String, Value>, legacy: Option<&Map<String, Value>>) -> Vec<String> {
    let mut out = Vec::new();
    let entities = [legacy.and_then(|l| l.get("entities")), tweet.get("entities")];
    for entity in entities.into_iter().flatten() {
        if let Some(urls) = entity.get("urls").and_then(Value::as_array) {
            for url in urls {
                if let Some(obj) = url.as_object() {
                    let expanded = str_of(obj, "expanded_url");
                    let raw = str_of(obj, "url");
                    let candidate = if !expanded.is_empty() { expanded } else { raw };
                    let trimmed = candidate.trim().to_string();
                    if !trimmed.is_empty() && !out.contains(&trimmed) {
                        out.push(trimmed);
                    }
                }
            }
        }
    }
    if let Some(card) = tweet.get("card").and_then(Value::as_object) {
        if let Some(values) = card.get("binding_values").and_then(Value::as_object) {
            for key in ["card_url", "url", "domain"] {
                let _ = key;
            }
            for (key, value) in values {
                if key.starts_with("card_url") || key == "url" {
                    let url = value
                        .get("string_value")
                        .and_then(Value::as_str)
                        .unwrap_or("");
                    if url.starts_with("http://") || url.starts_with("https://") {
                        let url = url.to_string();
                        if !out.contains(&url) {
                            out.push(url);
                        }
                    }
                }
            }
        }
        if let Some(url) = card.get("url").and_then(Value::as_str) {
            let url = url.trim().to_string();
            if (url.starts_with("http://") || url.starts_with("https://")) && !out.contains(&url) {
                out.push(url);
            }
        }
    }
    out
}

fn videos_of_value(value: &Value) -> Vec<XRawVideo> {
    match value.as_object() {
        Some(obj) => videos_of(obj),
        None => Vec::new(),
    }
}

fn videos_of(tweet: &Map<String, Value>) -> Vec<XRawVideo> {
    let source = if str_of(tweet, "__typename") == "TweetWithVisibilityResults" {
        tweet
            .get("tweet")
            .and_then(Value::as_object)
            .unwrap_or(tweet)
    } else {
        tweet
    };
    let legacy = source.get("legacy").and_then(Value::as_object);
    let media = legacy
        .and_then(|l| l.get("extended_entities"))
        .and_then(|v| v.get("media"))
        .and_then(Value::as_array)
        .or_else(|| {
            source
                .get("extended_entities")
                .and_then(|v| v.get("media"))
                .and_then(Value::as_array)
        })
        .or_else(|| {
            legacy
                .and_then(|l| l.get("entities"))
                .and_then(|v| v.get("media"))
                .and_then(Value::as_array)
        });
    let Some(media) = media else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for element in media {
        let Some(item) = element.as_object() else {
            continue;
        };
        let kind = str_of(item, "type");
        if kind != "video" && kind != "animated_gif" {
            continue;
        }
        let Some(info) = item.get("video_info").and_then(Value::as_object) else {
            continue;
        };
        let mut variants = Vec::new();
        if let Some(list) = info.get("variants").and_then(Value::as_array) {
            for variant_element in list {
                let Some(variant) = variant_element.as_object() else {
                    continue;
                };
                let url = str_of(variant, "url");
                if !url.starts_with("http://") && !url.starts_with("https://") {
                    continue;
                }
                variants.push(SourceVariant {
                    url,
                    width: 0,
                    height: 0,
                    bit_rate: long_number(variant, "bitrate") as i32,
                    content_type: str_of(variant, "content_type"),
                    label: String::new(),
                    media_id: None,
                    original: false,
                    extra: Map::new(),
                });
            }
        }
        if variants.is_empty() {
            continue;
        }
        let original = item.get("original_info").and_then(Value::as_object);
        out.push(XRawVideo {
            media_type: kind,
            media_key: str_of(item, "id_str"),
            duration_ms: long_number(info, "duration_millis"),
            width: original.map(|o| long_number(o, "width") as i32).unwrap_or(0),
            height: original.map(|o| long_number(o, "height") as i32).unwrap_or(0),
            preview: str_of(item, "media_url_https"),
            source_user_id: str_of(item, "source_user_id_str"),
            variants,
        });
    }
    out
}

pub(crate) fn str_of(obj: &Map<String, Value>, key: &str) -> String {
    match obj.get(key) {
        Some(Value::String(text)) => text.clone(),
        Some(Value::Number(number)) => number.to_string(),
        Some(Value::Bool(flag)) => flag.to_string(),
        _ => String::new(),
    }
}

pub(crate) fn bool_of(obj: &Map<String, Value>, key: &str) -> bool {
    match obj.get(key) {
        Some(Value::Bool(flag)) => *flag,
        Some(Value::String(text)) => text.eq_ignore_ascii_case("true"),
        _ => false,
    }
}

pub(crate) fn long_number(obj: &Map<String, Value>, key: &str) -> i64 {
    match obj.get(key) {
        Some(Value::Number(number)) => number
            .as_i64()
            .or_else(|| number.as_f64().map(|v| v as i64))
            .unwrap_or(0),
        Some(Value::String(text)) => text.trim().parse::<i64>().unwrap_or(0),
        _ => 0,
    }
}
