use crate::error::{BizError, BizResult};
use crate::json_compat::{
    content_or_null, json_bool_or_null, json_long_or_null, kotlin_int_or_null, JMap,
};
use crate::source_variants::SourceVariant;
use regex::{Regex, RegexBuilder};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::sync::OnceLock;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct XRawVideo {
    #[serde(default)]
    pub media_type: String,
    #[serde(default)]
    pub media_key: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub preview: String,
    #[serde(default)]
    pub source_user_id: String,
    #[serde(default)]
    pub variants: Vec<SourceVariant>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct XRawPost {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub caption: String,
    #[serde(default)]
    pub created_at: String,
    #[serde(default)]
    pub is_retweet: bool,
    #[serde(default)]
    pub is_reply: bool,
    #[serde(default)]
    pub possibly_sensitive: bool,
    #[serde(default)]
    pub hashtags: Vec<String>,
    #[serde(default)]
    pub videos: Vec<XRawVideo>,
    #[serde(default)]
    pub link_status_ids: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct XLinkedTweet {
    pub videos: Vec<XRawVideo>,
    pub caption: String,
    pub hashtags: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct XUserProfile {
    pub id: String,
    pub screen_name: String,
    pub protected_account: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct XTimelinePage {
    pub posts: Vec<XRawPost>,
    pub cursor: Option<String>,
}

fn status_url_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(
            r"(?:https?://)?(?:www\.|mobile\.)?(?:x\.com|twitter\.com)/(?:[A-Za-z0-9_]{1,15}|i/web)/status(?:es)?/([0-9]+)",
        )
        .case_insensitive(true)
        .build()
        .unwrap()
    })
}

fn is_non_primitive(value: &Value) -> bool {
    value.is_object() || value.is_array()
}

fn str_field(obj: &JMap, key: &str) -> BizResult<String> {
    match obj.get(key) {
        None | Some(Value::Null) => Ok(String::new()),
        Some(value) if is_non_primitive(value) => {
            Err(BizError::fallback("x timeline str on non-primitive"))
        }
        Some(value) => Ok(content_or_null(Some(value)).unwrap_or_default()),
    }
}

fn opt_str(obj: Option<&JMap>, key: &str) -> BizResult<String> {
    match obj {
        Some(o) => str_field(o, key),
        None => Ok(String::new()),
    }
}

fn bool_field(obj: &JMap, key: &str) -> BizResult<bool> {
    match obj.get(key) {
        None | Some(Value::Null) => Ok(false),
        Some(value) if is_non_primitive(value) => {
            Err(BizError::fallback("x timeline bool on non-primitive"))
        }
        Some(value) => {
            if let Some(b) = json_bool_or_null(Some(value)) {
                Ok(b)
            } else {
                Ok(content_or_null(Some(value)).as_deref() == Some("true"))
            }
        }
    }
}

fn long_number(obj: &JMap, key: &str) -> BizResult<i32> {
    match obj.get(key) {
        None | Some(Value::Null) => Ok(0),
        Some(value) if is_non_primitive(value) => {
            Err(BizError::fallback("x timeline number on non-primitive"))
        }
        Some(value) => {
            if let Some(n) = json_long_or_null(Some(value)) {
                return Ok(n as i32);
            }
            let content = content_or_null(Some(value)).unwrap_or_default();
            if let Some(n) = kotlin_int_or_null(&content) {
                Ok(n)
            } else {
                Ok(0)
            }
        }
    }
}

fn is_blank(text: &str) -> bool {
    text.trim().is_empty()
}

fn if_blank(primary: String, fallback: impl FnOnce() -> BizResult<String>) -> BizResult<String> {
    if is_blank(&primary) {
        fallback()
    } else {
        Ok(primary)
    }
}

fn opt_obj<'a>(obj: &'a JMap, key: &str) -> Option<&'a JMap> {
    obj.get(key).and_then(Value::as_object)
}

fn opt_arr<'a>(obj: &'a JMap, key: &str) -> Option<&'a Vec<Value>> {
    obj.get(key).and_then(Value::as_array)
}

fn is_digit_char(c: char) -> bool {
    c.is_ascii_digit()
}

fn note_result(tweet: &JMap) -> Option<&JMap> {
    opt_obj(tweet, "note_tweet")
        .and_then(|n| opt_obj(n, "note_tweet_results"))
        .and_then(|n| opt_obj(n, "result"))
}

fn note_text(tweet: &JMap) -> BizResult<String> {
    match note_result(tweet) {
        Some(result) => str_field(result, "text"),
        None => Ok(String::new()),
    }
}

fn unwrap_tweet<'a>(raw: &'a JMap) -> BizResult<Option<&'a JMap>> {
    let kind = str_field(raw, "__typename")?;
    if kind == "TweetWithVisibilityResults" {
        match opt_obj(raw, "tweet") {
            Some(nested) => unwrap_tweet(nested),
            None => Ok(None),
        }
    } else {
        Ok(Some(raw))
    }
}

fn is_unavailable(tweet: &JMap) -> BizResult<bool> {
    let kind = str_field(tweet, "__typename")?;
    Ok(kind == "TweetTombstone" || kind == "TweetUnavailable")
}

fn result_object(value: Option<&JMap>) -> Option<&JMap> {
    let value = value?;
    match opt_obj(value, "result") {
        Some(result) => Some(result),
        None => Some(value),
    }
}

fn hashtags_of(entities: Option<&JMap>) -> BizResult<Vec<String>> {
    let Some(entities) = entities else { return Ok(Vec::new()) };
    let Some(array) = opt_arr(entities, "hashtags") else { return Ok(Vec::new()) };
    let mut out = Vec::new();
    for element in array {
        let Some(obj) = element.as_object() else { continue };
        let text = str_field(obj, "text")?;
        if !is_blank(&text) {
            out.push(text);
        }
    }
    Ok(out)
}

fn video_info_media<'a>(source: &'a JMap, legacy: Option<&'a JMap>) -> Option<&'a Vec<Value>> {
    if let Some(legacy) = legacy {
        if let Some(media) = opt_obj(legacy, "extended_entities").and_then(|e| opt_arr(e, "media")) {
            return Some(media);
        }
    }
    if let Some(media) = opt_obj(source, "extended_entities").and_then(|e| opt_arr(e, "media")) {
        return Some(media);
    }
    legacy.and_then(|l| opt_obj(l, "entities")).and_then(|e| opt_arr(e, "media"))
}

fn videos_of(tweet: &JMap) -> BizResult<Vec<XRawVideo>> {
    let kind = str_field(tweet, "__typename")?;
    let source = if kind == "TweetWithVisibilityResults" {
        opt_obj(tweet, "tweet").unwrap_or(tweet)
    } else {
        tweet
    };
    let legacy = opt_obj(source, "legacy");
    let Some(media) = video_info_media(source, legacy) else { return Ok(Vec::new()) };
    let mut out = Vec::new();
    for element in media {
        let Some(item) = element.as_object() else { continue };
        let media_type = str_field(item, "type")?;
        if media_type != "video" && media_type != "animated_gif" {
            continue;
        }
        let Some(info) = opt_obj(item, "video_info") else { continue };
        let variants_array = opt_arr(info, "variants").cloned().unwrap_or_default();
        let mut variants = Vec::new();
        for variant_element in variants_array {
            let Some(variant) = variant_element.as_object() else { continue };
            let url = str_field(variant, "url")?;
            if !url.starts_with("http://") && !url.starts_with("https://") {
                continue;
            }
            variants.push(SourceVariant {
                url,
                width: 0,
                height: 0,
                bit_rate: long_number(variant, "bitrate")?,
                content_type: str_field(variant, "content_type")?,
                label: String::new(),
            });
        }
        if variants.is_empty() {
            continue;
        }
        let original = opt_obj(item, "original_info");
        let width = match original {
            Some(o) => long_number(o, "width")?,
            None => 0,
        };
        let height = match original {
            Some(o) => long_number(o, "height")?,
            None => 0,
        };
        let mut source_user_id = str_field(item, "source_user_id_str")?;
        if is_blank(&source_user_id) {
            source_user_id = opt_obj(item, "additional_media_info")
                .and_then(|m| opt_obj(m, "source_user"))
                .and_then(|m| opt_obj(m, "user_results"))
                .and_then(|m| opt_obj(m, "result"))
                .map(|r| str_field(r, "rest_id"))
                .transpose()?
                .unwrap_or_default();
        }
        let duration_ms = long_number(info, "duration_millis")? as i64;
        out.push(XRawVideo {
            media_type,
            media_key: str_field(item, "id_str")?,
            duration_ms,
            width,
            height,
            preview: str_field(item, "media_url_https")?,
            source_user_id,
            variants,
        });
    }
    Ok(out)
}

fn link_ids_of(tweet: &JMap, legacy: Option<&JMap>) -> BizResult<Vec<String>> {
    let mut ids: Vec<String> = Vec::new();
    let entity_urls: Vec<Option<&Vec<Value>>> = vec![
        legacy.and_then(|l| opt_obj(l, "entities")).and_then(|e| opt_arr(e, "urls")),
        opt_obj(tweet, "entities").and_then(|e| opt_arr(e, "urls")),
        note_result(tweet)
            .and_then(|r| opt_obj(r, "entity_set"))
            .and_then(|e| opt_arr(e, "urls")),
    ];
    for urls in entity_urls {
        let Some(urls) = urls else { continue };
        for element in urls {
            let Some(obj) = element.as_object() else { continue };
            let expanded = str_field(obj, "expanded_url")?;
            if !is_blank(&expanded) {
                for captures in status_url_re().captures_iter(&expanded) {
                    if let Some(m) = captures.get(1) {
                        let id = m.as_str().to_string();
                        if !ids.contains(&id) {
                            ids.push(id);
                        }
                    }
                }
            }
        }
    }
    if ids.is_empty() {
        let texts = vec![
            opt_str(legacy, "full_text")?,
            str_field(tweet, "full_text")?,
            note_text(tweet)?,
        ];
        for text in texts {
            for captures in status_url_re().captures_iter(&text) {
                if let Some(m) = captures.get(1) {
                    let id = m.as_str().to_string();
                    if !ids.contains(&id) {
                        ids.push(id);
                    }
                }
            }
        }
    }
    Ok(ids)
}

fn videos_from_result(
    result: Option<&JMap>,
    include_quoted: bool,
    depth: i32,
) -> BizResult<Vec<XRawVideo>> {
    let Some(result) = result else { return Ok(Vec::new()) };
    if depth > 4 {
        return Ok(Vec::new());
    }
    let Some(tweet) = unwrap_tweet(result)? else { return Ok(Vec::new()) };
    if is_unavailable(tweet)? {
        return Ok(Vec::new());
    }
    let own = videos_of(tweet)?;
    if !own.is_empty() {
        return Ok(own);
    }
    let legacy = opt_obj(tweet, "legacy");
    let retweeted_raw = opt_obj(tweet, "retweeted_status_result")
        .or_else(|| legacy.and_then(|l| opt_obj(l, "retweeted_status_result")));
    let retweeted = result_object(retweeted_raw);
    if let Some(r) = retweeted {
        let nested = videos_from_result(Some(r), include_quoted, depth + 1)?;
        if !nested.is_empty() {
            return Ok(nested);
        }
    }
    if include_quoted {
        let quoted_raw = opt_obj(tweet, "quoted_status_result")
            .or_else(|| legacy.and_then(|l| opt_obj(l, "quoted_status_result")))
            .or_else(|| opt_obj(tweet, "quoted_status"));
        let quoted = result_object(quoted_raw);
        if let Some(q) = quoted {
            let nested = videos_from_result(Some(q), include_quoted, depth + 1)?;
            if !nested.is_empty() {
                return Ok(nested);
            }
        }
    }
    Ok(Vec::new())
}

fn nested_videos(tweet: &JMap) -> BizResult<Vec<XRawVideo>> {
    let legacy = opt_obj(tweet, "legacy");
    let retweeted_raw = opt_obj(tweet, "retweeted_status_result")
        .or_else(|| legacy.and_then(|l| opt_obj(l, "retweeted_status_result")));
    let retweeted = result_object(retweeted_raw);
    if let Some(r) = retweeted {
        let videos = videos_from_result(Some(r), true, 1)?;
        if !videos.is_empty() {
            return Ok(videos);
        }
    }
    let quoted_raw = opt_obj(tweet, "quoted_status_result")
        .or_else(|| legacy.and_then(|l| opt_obj(l, "quoted_status_result")))
        .or_else(|| opt_obj(tweet, "quoted_status"));
    let quoted = result_object(quoted_raw);
    match quoted {
        None => Ok(Vec::new()),
        Some(q) => videos_from_result(Some(q), true, 1),
    }
}

pub fn user(root: &JMap) -> BizResult<Option<XUserProfile>> {
    let Some(result) = opt_obj(root, "data")
        .and_then(|d| opt_obj(d, "user"))
        .and_then(|u| opt_obj(u, "result"))
    else {
        return Ok(None);
    };
    if str_field(result, "__typename")? == "UserUnavailable" {
        return Ok(None);
    }
    let legacy = opt_obj(result, "legacy");
    let mut id = str_field(result, "rest_id")?;
    if is_blank(&id) {
        id = opt_str(legacy, "id_str")?;
    }
    let mut core_name = String::new();
    if let Some(core) = opt_obj(result, "core") {
        core_name = str_field(core, "screen_name")?;
    }
    let mut name = core_name;
    if is_blank(&name) {
        name = opt_str(legacy, "screen_name")?;
    }
    if is_blank(&id) || is_blank(&name) {
        return Ok(None);
    }
    let nested_privacy = opt_obj(result, "privacy");
    let locked = match nested_privacy {
        Some(privacy) => bool_field(privacy, "protected")?,
        None => match legacy {
            Some(l) => bool_field(l, "protected")?,
            None => false,
        },
    };
    let screen_name = name.strip_prefix('@').unwrap_or(&name).to_string();
    Ok(Some(XUserProfile {
        id,
        screen_name,
        protected_account: locked,
    }))
}

fn looks_like_tweet(obj: &JMap) -> BizResult<bool> {
    let kind = str_field(obj, "__typename")?;
    if kind == "User" {
        return Ok(false);
    }
    if kind == "TweetWithVisibilityResults" {
        return Ok(opt_obj(obj, "tweet").is_some());
    }
    let id = str_field(obj, "rest_id")?;
    if is_blank(&id) || id.chars().any(|c| !is_digit_char(c)) {
        return Ok(false);
    }
    if kind == "Tweet" {
        return Ok(true);
    }
    let legacy = opt_obj(obj, "legacy");
    let mut text = str_field(obj, "full_text")?;
    if is_blank(&text) {
        text = opt_str(legacy, "full_text")?;
    }
    let media = opt_obj(obj, "extended_entities").is_some()
        || legacy
            .and_then(|l| l.get("extended_entities"))
            .map(|v| v.is_object())
            .unwrap_or(false);
    Ok(!is_blank(&text) || media)
}

fn parse_tweet(raw: &JMap, include_nested_reposts: bool) -> BizResult<Option<XRawPost>> {
    let kind = str_field(raw, "__typename")?;
    let tweet = if kind == "TweetWithVisibilityResults" {
        match opt_obj(raw, "tweet") {
            Some(tweet) => tweet,
            None => return Ok(None),
        }
    } else {
        raw
    };
    let legacy = opt_obj(tweet, "legacy");
    let mut id = str_field(tweet, "rest_id")?;
    if is_blank(&id) {
        id = opt_str(legacy, "id_str")?;
    }
    if is_blank(&id) {
        return Ok(None);
    }
    let note = note_text(tweet)?;
    let caption = if_blank(note, || {
        let legacy_text = opt_str(legacy, "full_text")?;
        if_blank(legacy_text, || str_field(tweet, "full_text"))
    })?;
    let mut created = opt_str(legacy, "created_at")?;
    if is_blank(&created) {
        created = str_field(tweet, "created_at")?;
    }
    let mut retweet_id = opt_str(legacy, "retweeted_status_id_str")?;
    if is_blank(&retweet_id) {
        retweet_id = str_field(tweet, "retweeted_status_id_str")?;
    }
    let retweet_result = opt_obj(tweet, "retweeted_status_result")
        .or_else(|| legacy.and_then(|l| opt_obj(l, "retweeted_status_result")));
    let quoted_result = opt_obj(tweet, "quoted_status_result")
        .or_else(|| legacy.and_then(|l| opt_obj(l, "quoted_status_result")));
    let mut quoted_id = opt_str(legacy, "quoted_status_id_str")?;
    if is_blank(&quoted_id) {
        quoted_id = str_field(tweet, "quoted_status_id_str")?;
    }
    let classic_retweet = !is_blank(&retweet_id) || retweet_result.is_some();
    let quote = quoted_result.is_some() || !is_blank(&quoted_id);
    let mut reply_id = opt_str(legacy, "in_reply_to_status_id_str")?;
    if is_blank(&reply_id) {
        reply_id = str_field(tweet, "in_reply_to_status_id_str")?;
    }
    let mut hashtags = hashtags_of(legacy.and_then(|l| opt_obj(l, "entities")))?;
    hashtags.extend(hashtags_of(opt_obj(tweet, "entities"))?);
    let own = videos_of(tweet)?;
    let videos = if !own.is_empty() {
        own
    } else if include_nested_reposts {
        nested_videos(tweet)?
    } else if !is_blank(&retweet_id) {
        let inner = opt_obj(tweet, "retweeted_status_result")
            .and_then(|r| opt_obj(r, "result"))
            .or_else(|| {
                legacy
                    .and_then(|l| opt_obj(l, "retweeted_status_result"))
                    .and_then(|r| opt_obj(r, "result"))
            });
        match inner {
            Some(inner) => videos_of(inner)?,
            None => Vec::new(),
        }
    } else {
        Vec::new()
    };
    let sensitive = match legacy {
        Some(l) => bool_field(l, "possibly_sensitive")?,
        None => bool_field(tweet, "possibly_sensitive")?,
    };
    let mut distinct_hashtags: Vec<String> = Vec::new();
    for tag in hashtags {
        if !distinct_hashtags.contains(&tag) {
            distinct_hashtags.push(tag);
        }
    }
    let link_status_ids = link_ids_of(tweet, legacy)?;
    Ok(Some(XRawPost {
        id,
        caption,
        created_at: created,
        is_retweet: classic_retweet || (include_nested_reposts && quote),
        is_reply: !is_blank(&reply_id),
        possibly_sensitive: sensitive,
        hashtags: distinct_hashtags,
        videos,
        link_status_ids,
    }))
}

fn cursor_value(element: &JMap) -> BizResult<Option<String>> {
    let content = opt_obj(element, "content");
    let candidates: Vec<Option<&JMap>> = vec![
        Some(element),
        content,
        content.and_then(|c| opt_obj(c, "itemContent")),
    ];
    for candidate in candidates {
        if let Some(candidate) = candidate {
            let value = str_field(candidate, "value")?;
            if !is_blank(&value) {
                return Ok(Some(value));
            }
        }
    }
    Ok(None)
}

fn walk_page(
    element: &Value,
    inside_quote: bool,
    include_nested_reposts: bool,
    posts: &mut Vec<XRawPost>,
    cursor: &mut Option<String>,
) -> BizResult<()> {
    match element {
        Value::Array(items) => {
            for item in items {
                walk_page(item, inside_quote, include_nested_reposts, posts, cursor)?;
            }
        }
        Value::Object(obj) => {
            let cursor_type = str_field(obj, "cursorType")?;
            let entry_id = str_field(obj, "entryId")?;
            if cursor_type.eq_ignore_ascii_case("Bottom") || entry_id.starts_with("cursor-bottom") {
                if let Some(value) = cursor_value(obj)? {
                    *cursor = Some(value);
                }
            }
            if !inside_quote && looks_like_tweet(obj)? {
                if let Some(post) = parse_tweet(obj, include_nested_reposts)? {
                    posts.push(post);
                }
                return Ok(());
            }
            for (key, child) in obj.iter() {
                let quoted = inside_quote
                    || key == "quoted_status_result"
                    || key == "quoted_status";
                walk_page(child, quoted, include_nested_reposts, posts, cursor)?;
            }
        }
        _ => {}
    }
    Ok(())
}

pub fn page(root: &Value, include_nested_reposts: bool) -> BizResult<XTimelinePage> {
    let mut posts = Vec::new();
    let mut cursor = None;
    walk_page(root, false, include_nested_reposts, &mut posts, &mut cursor)?;
    let mut distinct: Vec<XRawPost> = Vec::new();
    let mut seen: std::collections::HashSet<String> = std::collections::HashSet::new();
    for post in posts {
        if seen.insert(post.id.clone()) {
            distinct.push(post);
        }
    }
    Ok(XTimelinePage { posts: distinct, cursor })
}

pub fn linked_tweet(root: &JMap) -> BizResult<Option<XLinkedTweet>> {
    let Some(result) = opt_obj(root, "data")
        .and_then(|d| opt_obj(d, "tweetResult"))
        .and_then(|t| opt_obj(t, "result"))
    else {
        return Ok(None);
    };
    let Some(tweet) = unwrap_tweet(result)? else { return Ok(None) };
    if is_unavailable(tweet)? {
        return Ok(None);
    }
    let legacy = opt_obj(tweet, "legacy");
    let mut id = str_field(tweet, "rest_id")?;
    if is_blank(&id) {
        id = opt_str(legacy, "id_str")?;
    }
    if is_blank(&id) {
        return Ok(None);
    }
    let note = note_text(tweet)?;
    let caption = if_blank(note, || {
        let legacy_text = opt_str(legacy, "full_text")?;
        if_blank(legacy_text, || str_field(tweet, "full_text"))
    })?;
    let mut hashtags = hashtags_of(legacy.and_then(|l| opt_obj(l, "entities")))?;
    hashtags.extend(hashtags_of(opt_obj(tweet, "entities"))?);
    let mut distinct = Vec::new();
    for tag in hashtags {
        if !distinct.contains(&tag) {
            distinct.push(tag);
        }
    }
    let videos = videos_from_result(Some(tweet), true, 0)?;
    Ok(Some(XLinkedTweet { videos, caption, hashtags: distinct }))
}

pub fn parse_root_object(payload: &Value) -> BizResult<JMap> {
    let root = payload.get("root").cloned().unwrap_or(Value::Null);
    match root {
        Value::Object(map) => Ok(map),
        Value::String(text) => match serde_json::from_str::<Value>(&text) {
            Ok(Value::Object(map)) => Ok(map),
            Ok(_) => Err(BizError::fallback("x timeline root not object")),
            Err(_) => Err(BizError::fallback("x timeline root parse")),
        },
        _ => Ok(JMap::new()),
    }
}

pub fn parse_root_element(payload: &Value) -> BizResult<Value> {
    let root = payload.get("root").cloned().unwrap_or(Value::Null);
    match root {
        Value::String(text) => match serde_json::from_str::<Value>(&text) {
            Ok(value) => Ok(value),
            Err(_) => Err(BizError::fallback("x timeline root parse")),
        },
        other => Ok(other),
    }
}
