use crate::cms_urls::{cms_host, parse_java_uri};
use crate::error::{BizError, BizResult};
use crate::mac_cms::{CmsDetail, CmsItem};
use base64::Engine;
use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

pub const CLEAR_SUFFIX: &str = "\u{0}cenc-clear";
pub const POST_ROUTE: &str = "post";

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct MergeItem {
    #[serde(default)]
    pub vod_id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub kind: String,
}

fn is_blank(text: &str) -> bool {
    text.trim().is_empty()
}

pub fn stable_id(item: &MergeItem) -> String {
    let raw = if is_blank(&item.vod_id) { &item.name } else { &item.vod_id };
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if item.kind == POST_ROUTE {
        format!("post:{}", trimmed)
    } else {
        trimmed.to_string()
    }
}

pub fn grid_key(item: &MergeItem, index: i32) -> String {
    let id = stable_id(item);
    if id.trim().is_empty() {
        format!("row-{}", index)
    } else {
        format!("{}#{}", id, index)
    }
}

pub fn append_indices(existing: &[MergeItem], incoming: &[MergeItem]) -> Vec<usize> {
    let mut seen: HashSet<String> = HashSet::new();
    for item in existing {
        let key = stable_id(item);
        if !key.trim().is_empty() {
            seen.insert(key);
        }
    }
    let mut out = Vec::new();
    for (index, item) in incoming.iter().enumerate() {
        let key = stable_id(item);
        if key.trim().is_empty() {
            out.push(index);
        } else if !seen.contains(&key) {
            seen.insert(key);
            out.push(index);
        }
    }
    out
}

// ---- CmsSeasons ----

pub fn is_video_season(item: &CmsItem) -> bool {
    item.kind != POST_ROUTE
        && item.stream != POST_ROUTE
        && !is_blank(&item.vod_id)
        && !is_blank(&item.name)
}

pub fn same_series(series_id: &str, item: &CmsItem) -> bool {
    let series = series_id.trim();
    !series.is_empty() && is_video_season(item) && item.series_id.trim() == series
}

pub fn season_label(item: &CmsItem) -> String {
    if item.season > 0 {
        format!("第{}季", item.season)
    } else {
        item.name.trim().to_string()
    }
}

fn season_suffix_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^\s*[-–—_:：·.|/]?\s*第\s*[0-9零一二三四五六七八九十百两]+\s*[季部]\s*$").unwrap())
}

fn season_word_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)^season\s*\d{1,3}\s*$").unwrap())
}

fn short_season_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)^s\s*\d{1,2}\s*$").unwrap())
}

pub fn season_query(title: &str) -> String {
    let text = title.trim();
    if text.is_empty() {
        return String::new();
    }
    let mut stripped_prefix: Option<&str> = None;
    for (index, _) in text.char_indices() {
        let tail = &text[index..];
        let before_ok = if index == 0 {
            true
        } else {
            !text[..index]
                .chars()
                .next_back()
                .map(|c| c.is_ascii_alphabetic())
                .unwrap_or(false)
        };
        if season_suffix_re().is_match(tail)
            || (before_ok && (season_word_re().is_match(tail) || short_season_re().is_match(tail)))
        {
            stripped_prefix = Some(&text[..index]);
            break;
        }
    }
    let raw = stripped_prefix.unwrap_or(text);
    let trimmed = raw
        .trim()
        .trim_end_matches(&['：', ':', '-', '–', '—', '·', '.', '_', '/', '|', '（', '(', '【', '[', '「'][..])
        .trim();
    if trimmed.trim().is_empty() {
        text.to_string()
    } else {
        trimmed.to_string()
    }
}

pub fn season_selected_index(vod_ids: &[String], vod_id: &str) -> i32 {
    match vod_ids.iter().position(|id| id == vod_id) {
        Some(index) => index as i32,
        None => 0,
    }
}

pub struct SeasonsOptionsInput {
    pub detail: CmsDetail,
    pub extra: Vec<CmsItem>,
}

pub fn season_options(input: &SeasonsOptionsInput) -> Vec<CmsItem> {
    let current = &input.detail.item;
    if !is_video_season(current) {
        return Vec::new();
    }
    let series_raw = if is_blank(&input.detail.series_id) {
        current.series_id.clone()
    } else {
        input.detail.series_id.clone()
    };
    let series = series_raw.trim().to_string();
    let explicit: Vec<&CmsItem> = input.detail.seasons.iter().filter(|item| is_video_season(item)).collect();
    let current_season = if input.detail.season > 0 { input.detail.season } else { current.season };
    if series.is_empty() && explicit.is_empty() && current_season <= 0 {
        return Vec::new();
    }
    let mut merged: Vec<(String, CmsItem)> = Vec::new();
    let mut index_by_id: HashMap<String, usize> = HashMap::new();
    let mut add = |item: CmsItem| {
        if !is_video_season(&item) {
            return;
        }
        let id = item.vod_id.trim().to_string();
        if id.is_empty() || index_by_id.contains_key(&id) {
            return;
        }
        index_by_id.insert(id.clone(), merged.len());
        merged.push((id, item));
    };
    for item in explicit {
        add(item.clone());
    }
    if current.season > 0 {
        add(current.clone());
    } else {
        let mut copy = current.clone();
        copy.season = current_season;
        add(copy);
    }
    if !series.is_empty() {
        for item in &input.detail.related {
            if same_series(&series, item) {
                add(item.clone());
            }
        }
        for item in &input.extra {
            if same_series(&series, item) {
                add(item.clone());
            }
        }
    }
    if merged.len() < 2 {
        return Vec::new();
    }
    let mut ordered: Vec<(usize, CmsItem)> = merged.into_iter().enumerate().map(|(i, (_, item))| (i, item)).collect();
    ordered.sort_by_key(|(order, item)| {
        (
            if item.season > 0 { item.season } else { i32::MAX },
            *order,
        )
    });
    ordered.into_iter().map(|(_, item)| item).collect()
}

// ---- CmsPlayCacheKey ----

fn volatile_query() -> &'static HashSet<&'static str> {
    static SET: OnceLock<HashSet<&'static str>> = OnceLock::new();
    SET.get_or_init(|| {
        [
            "sign", "signature", "sig", "expires", "expire", "exp", "e",
            "token", "auth_key", "auth", "authorization",
            "t", "ts", "timestamp", "time", "nonce", "n",
            "ossaccesskeyid", "security-token", "ohash",
            "x-expires", "x-signature", "x-amz-signature", "x-amz-credential",
            "x-amz-date", "x-amz-security-token", "x-amz-algorithm",
            "x-amz-signedheaders", "x-amz-expires",
            "wssecret", "wstime", "txsecret", "txtime",
            "us", "uf", "key", "k", "vkey", "pkey",
        ]
        .into_iter()
        .collect()
    })
}

pub fn strip_clear(url: &str) -> String {
    match url.find(CLEAR_SUFFIX) {
        Some(index) => url[..index].to_string(),
        None => url.to_string(),
    }
}

fn raw_scheme(url: &str) -> Option<&str> {
    let colon = url.find(':')?;
    let before = &url[..colon];
    if before.is_empty() || before.contains('/') || before.contains('?') || before.contains('#') {
        return None;
    }
    let mut chars = before.chars();
    let first = chars.next()?;
    if first.is_ascii_alphabetic()
        && chars.all(|c| c.is_ascii_alphanumeric() || matches!(c, '+' | '-' | '.'))
    {
        Some(before)
    } else {
        None
    }
}

fn raw_authority(url: &str) -> Option<&str> {
    let marker = url.find("://")?;
    let rest = &url[marker + 3..];
    let end = rest.find(|c| c == '/' || c == '?' || c == '#').unwrap_or(rest.len());
    Some(&rest[..end])
}

pub fn strip_volatile_query(url: &str) -> String {
    if is_blank(url) || !url.contains('?') {
        return url.to_string();
    }
    let Ok(uri) = parse_java_uri(url) else { return url.to_string() };
    let Some(raw_query) = uri.raw_query.clone() else { return url.to_string() };
    let scheme = match raw_scheme(url) {
        Some(value) => value.to_string(),
        None => "null".to_string(),
    };
    let authority = raw_authority(url).unwrap_or("null");
    let kept: Vec<&str> = raw_query
        .split('&')
        .filter(|part| !part.is_empty())
        .filter(|part| {
            let name = part.split('=').next().unwrap_or(part).to_lowercase();
            !volatile_query().contains(name.as_str())
        })
        .collect();
    let mut base = format!("{}://{}{}", scheme, authority, uri.raw_path);
    if !kept.is_empty() {
        base.push('?');
        base.push_str(&kept.join("&"));
    }
    if let Some(fragment) = uri.raw_fragment.as_deref() {
        if !fragment.is_empty() {
            base.push('#');
            base.push_str(fragment);
        }
    }
    base
}

pub struct NormalizedUrl {
    pub clear: bool,
    pub base: String,
    pub stripped: String,
}

pub fn normalize_url(url: &str) -> NormalizedUrl {
    let clear = url.ends_with(CLEAR_SUFFIX) || url.contains(CLEAR_SUFFIX);
    let base = strip_clear(url);
    let stripped = strip_volatile_query(&base);
    NormalizedUrl { clear, base, stripped }
}

fn content_sniffer_is_playlist(bytes: &[u8]) -> bool {
    let mut slice = &bytes[..bytes.len().min(256)];
    if slice.starts_with(&[0xEF, 0xBB, 0xBF]) {
        slice = &slice[3..];
    }
    while let Some(&first) = slice.first() {
        if matches!(first, 0 | b' ' | b'\n' | b'\r' | b'\t') {
            slice = &slice[1..];
        } else {
            break;
        }
    }
    slice.starts_with(b"#EXTM3U")
}

pub fn should_persist_to_disk(url: &str, content_type: &str, bytes: &[u8]) -> bool {
    if is_blank(url) || bytes.is_empty() {
        return false;
    }
    let lower_type = content_type.to_lowercase();
    let looks_playlist = lower_type.contains("mpegurl") || lower_type.contains("m3u8") || content_sniffer_is_playlist(bytes);
    if !looks_playlist {
        return true;
    }
    let text = String::from_utf8_lossy(bytes).to_lowercase();
    text.contains("#ext-x-endlist")
}

pub fn disk_entry_id(stable_key: &str, start: i64) -> String {
    let digest = Sha256::digest(format!("{}|{}", stable_key, start).as_bytes());
    digest.iter().map(|byte| format!("{:02x}", byte)).collect()
}

// ---- CmsMediaHeadCache strategy ----

pub struct HeadSlicePlan {
    pub use_head: bool,
    pub from: i32,
    pub want: i32,
    pub range_limit: i32,
}

pub fn head_take_plan(
    position: i64,
    length: i64,
    has_head: bool,
    head_size: usize,
    warm_head_bytes: i64,
    range_max_slice: i32,
) -> HeadSlicePlan {
    if has_head && position >= 0 && position < head_size as i64 {
        let available = head_size as i64 - position;
        let want = if length > 0 {
            (length as i32).min(available as i32)
        } else {
            available.min(warm_head_bytes as i64) as i32
        };
        if want > 0 {
            return HeadSlicePlan { use_head: true, from: position as i32, want, range_limit: 0 };
        }
    }
    let limit = if length > 0 {
        (length as i32).min(range_max_slice)
    } else {
        warm_head_bytes as i32
    };
    HeadSlicePlan { use_head: false, from: position as i32, want: 0, range_limit: limit }
}

// ---- CmsPlayPreheat strategy ----

pub struct ParsedCacheKey {
    pub catalog_id: String,
    pub vod_id: String,
    pub line_index: i32,
    pub episode_index: i32,
}

pub fn parse_cache_key(key: &str) -> Option<ParsedCacheKey> {
    let parts: Vec<&str> = key.split('\u{0}').collect();
    if parts.len() < 5 {
        return None;
    }
    let line_index = parts[2].parse::<i32>().ok()?;
    let episode_index = parts[3].parse::<i32>().ok()?;
    Some(ParsedCacheKey {
        catalog_id: parts[0].to_string(),
        vod_id: parts[1].to_string(),
        line_index,
        episode_index,
    })
}

fn header_forbidden(value: &str) -> bool {
    let host_raw = cms_host(value);
    let host = if host_raw.trim().is_empty() {
        value.trim().to_lowercase()
    } else {
        host_raw.trim().to_lowercase()
    };
    if host == "x.com" || host == "twitter.com" {
        return true;
    }
    if host.ends_with(".x.com") || host.ends_with(".twitter.com") {
        return true;
    }
    let lower = value.to_lowercase();
    lower.contains("://x.com") || lower.contains("://twitter.com") || lower.contains("://mobile.x.com")
}

pub struct MergedHeader {
    pub name: String,
    pub value: String,
}

pub fn merge_warm_headers(extra: &[(String, String)], play: &[(String, String)]) -> Vec<MergedHeader> {
    let mut order: Vec<String> = Vec::new();
    let mut values: HashMap<String, String> = HashMap::new();
    for (key, value) in extra.iter().chain(play.iter()) {
        if key.eq_ignore_ascii_case("Range") || key.eq_ignore_ascii_case("Host") {
            continue;
        }
        if is_blank(value) {
            continue;
        }
        if !values.contains_key(key) {
            order.push(key.clone());
        }
        values.insert(key.clone(), value.clone());
    }
    order
        .into_iter()
        .map(|name| MergedHeader { value: values.remove(&name).unwrap_or_default(), name })
        .collect()
}

fn classify_media_url(url: &str) -> &'static str {
    let trimmed = url.trim();
    let no_fragment = trimmed.split('#').next().unwrap_or(trimmed);
    let start = if let Some(scheme) = no_fragment.find("://") {
        match no_fragment[scheme + 3..].find('/') {
            Some(offset) => scheme + 3 + offset,
            None => no_fragment.len(),
        }
    } else {
        0
    };
    let sample = no_fragment[start..].to_lowercase();
    let path = sample.split('?').next().unwrap_or(&sample);
    let query = sample.split_once('?').map(|(_, q)| q).unwrap_or("");
    let marker = |value: &str, token: &str| -> bool {
        !value.trim().is_empty()
            && (value.contains(&format!(".{}", token))
                || value.ends_with(token)
                || value.contains(&format!("={}", token))
                || value.contains(&format!("{}&", token)))
    };
    if marker(path, "m3u8") {
        return "hls";
    }
    if marker(path, "mp4") {
        return "progressive";
    }
    if marker(query, "m3u8") {
        return "hls";
    }
    if marker(query, "mp4") {
        return "progressive";
    }
    "unknown"
}

pub struct WarmPlan {
    pub headers: Vec<MergedHeader>,
    pub use_browser: bool,
    pub mode: &'static str,
}

pub fn plan_warm(
    url: &str,
    decrypt_kind: Option<&str>,
    decrypt_key_size: usize,
    api_origin: &str,
    attach_site: bool,
    extra: &[(String, String)],
    play: &[(String, String)],
) -> WarmPlan {
    let headers = merge_warm_headers(extra, play);
    let use_browser = attach_site && api_origin.starts_with("https://") && !header_forbidden(api_origin);
    let is_cenc = decrypt_kind.map(|k| k.eq_ignore_ascii_case("mp4-cenc")).unwrap_or(false)
        && decrypt_key_size == 16;
    let http = url.starts_with("http://") || url.starts_with("https://");
    let mode = if is_cenc {
        "cenc"
    } else {
        match classify_media_url(url) {
            "hls" => if http { "hls" } else { "skip" },
            "unknown" => if http { "hlsAndHead" } else { "skip" },
            "progressive" => if http { "head" } else { "skip" },
            _ => "skip",
        }
    };
    WarmPlan { headers, use_browser, mode }
}

pub fn parse_headers_payload(payload: &Value, key: &str) -> BizResult<Vec<(String, String)>> {
    let items = payload.get(key).and_then(Value::as_array).cloned().unwrap_or_default();
    let mut out = Vec::new();
    for item in items {
        let obj = item.as_object().ok_or_else(|| BizError::native("headers payload must be an array of objects"))?;
        let name = obj.get("name").and_then(Value::as_str).unwrap_or("").to_string();
        let value = obj.get("value").and_then(Value::as_str).unwrap_or("").to_string();
        out.push((name, value));
    }
    Ok(out)
}

pub fn decode_bytes_base64(payload: &Value, key: &str) -> BizResult<Vec<u8>> {
    let text = payload.get(key).and_then(Value::as_str).unwrap_or("");
    base64::engine::general_purpose::STANDARD
        .decode(text)
        .map_err(|e| BizError::native(format!("bytes base64: {}", e)))
}
