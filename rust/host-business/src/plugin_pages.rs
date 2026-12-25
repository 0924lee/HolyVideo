use crate::cms_directory::{
    CmsAuthor, CmsAuthorDirectory, CmsTagChip, CmsTagDirectory, CmsTagGroup,
};
use crate::cms_urls::{blocked_host, cms_host, is_valid_uri_reference, parse_java_uri};
use crate::error::{BizError, BizResult};
use crate::json_compat::{
    content_or_null, json_int_or_null, kotlin_int_or_null, kotlin_long_or_null, scalar, truth,
    utf16_len, JMap,
};
use crate::mac_cms::{
    parse_play_lines, CmsCategory, CmsCounts, CmsDetail, CmsEpisode, CmsItem, CmsLine, CmsPage,
};
use regex::{Regex, RegexBuilder};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::sync::OnceLock;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PostBody {
    pub text: String,
    pub images: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PluginHotSearch {
    #[serde(default)]
    pub video_id: String,
    pub title: String,
    #[serde(default)]
    pub plays: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct MirrorEntry {
    pub name: String,
    pub url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsComment {
    pub id: String,
    pub nickname: String,
    #[serde(default)]
    pub avatar: String,
    pub text: String,
    #[serde(default)]
    pub time: String,
    #[serde(default)]
    pub like_count: i64,
    #[serde(default)]
    pub pinned: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsCommentPage {
    pub ep: i32,
    pub items: Vec<CmsComment>,
    pub page: i32,
    pub pages: i32,
    pub total: i32,
}

fn strip_script_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(r"(?is)<script\b[^>]*>.*?</script>")
            .case_insensitive(true)
            .build()
            .unwrap()
    })
}

fn strip_style_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(r"(?is)<style\b[^>]*>.*?</style>")
            .case_insensitive(true)
            .build()
            .unwrap()
    })
}

fn html_comment_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?s)<!--.*?-->").unwrap())
}

fn img_tag_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| RegexBuilder::new(r"(?is)<img\b[^>]*>").build().unwrap())
}

fn br_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(r"(?i)<br[ \t\n\x0B\f\r]*/?>")
            .build()
            .unwrap()
    })
}

fn p_close_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| RegexBuilder::new(r"(?i)</p>").build().unwrap())
}

fn div_close_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| RegexBuilder::new(r"(?i)</div>").build().unwrap())
}

fn li_close_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| RegexBuilder::new(r"(?i)</li>").build().unwrap())
}

fn tag_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"<[^>]+>").unwrap())
}

fn html_space_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[ \t\x0B\x0C\r]+").unwrap())
}

fn line_space_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r" *\n *").unwrap())
}

fn multi_newline_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"\n{3,}").unwrap())
}

fn ws_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[ \t\n\x0B\f\r]+").unwrap())
}

fn numeric_entity_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"&#(x?[0-9a-fA-F]+);").unwrap())
}

fn img_attr_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(
            r#"(?i)\b(data-src|data-original|data-lazy-src|src)[ \t\n\x0B\f\r]*=[ \t\n\x0B\f\r]*(?:"([^"]*)"|'([^']*)'|([^ \t\n\x0B\f\r>]+))"#,
        )
        .case_insensitive(true)
        .build()
        .unwrap()
    })
}

fn object_of(text: &str) -> BizResult<JMap> {
    let body = text.trim();
    if body.is_empty() {
        return Ok(JMap::new());
    }
    match serde_json::from_str::<Value>(body) {
        Ok(Value::Object(map)) => Ok(map),
        Ok(Value::Array(items)) => {
            let mut map = JMap::new();
            map.insert("items".into(), Value::Array(items));
            Ok(map)
        }
        Ok(_) => Ok(JMap::new()),
        Err(_) => Err(BizError::fallback("plugin pages json parse")),
    }
}

fn payload(text: &str) -> BizResult<JMap> {
    let root = object_of(text)?;
    if let Some(data) = root.get("data").and_then(Value::as_object) {
        Ok(data.clone())
    } else {
        Ok(root)
    }
}

fn present(obj: &JMap, keys: &[&str]) -> Option<String> {
    for key in keys {
        let text = scalar(obj.get(*key));
        if !text.trim().is_empty() {
            return Some(text);
        }
    }
    None
}

fn present_string(obj: &JMap, keys: &[&str]) -> String {
    present(obj, keys).unwrap_or_default()
}

fn p_array(obj: &JMap, keys: &[&str]) -> Option<Vec<Value>> {
    for key in keys {
        if let Some(value) = obj.get(*key) {
            if let Some(array) = value.as_array() {
                return Some(array.clone());
            }
        }
    }
    None
}

fn array_or_empty(obj: &JMap, keys: &[&str]) -> Vec<Value> {
    p_array(obj, keys).unwrap_or_default()
}

/// PluginPages.number: JsonPrimitive.intOrNull ?: contentOrNull.toIntOrNull() ?: 0
fn page_number(obj: &JMap, keys: &[&str]) -> i32 {
    for key in keys {
        let Some(value) = obj.get(*key) else { continue };
        if value.is_object() || value.is_array() {
            continue;
        }
        if let Some(n) = json_int_or_null(Some(value)) {
            return n;
        }
        if let Some(content) = content_or_null(Some(value)) {
            if let Some(n) = kotlin_int_or_null(&content) {
                return n;
            }
        }
    }
    0
}

fn strings_of(obj: &JMap, keys: &[&str]) -> Vec<String> {
    let Some(array) = p_array(obj, keys) else { return Vec::new() };
    let mut out = Vec::new();
    for element in array {
        match element {
            Value::Object(row) => {
                let mut name = scalar(row.get("name"));
                if name.trim().is_empty() {
                    name = scalar(row.get("label"));
                }
                if !name.trim().is_empty() {
                    out.push(name);
                }
            }
            Value::Array(_) => {}
            other => {
                if let Some(content) = content_or_null(Some(&other)) {
                    let trimmed = content.trim().to_string();
                    if !trimmed.is_empty() {
                        out.push(trimmed);
                    }
                }
            }
        }
    }
    out
}

fn parse_cn_count(raw: &str) -> i64 {
    let text = raw.trim();
    if text.is_empty() {
        return 0;
    }
    if let Some(prefix) = text.strip_suffix('亿') {
        let value = crate::json_compat::kotlin_double_or_null(prefix).unwrap_or(0.0);
        return (value * 100_000_000.0) as i64;
    }
    if let Some(prefix) = text.strip_suffix('万') {
        let value = crate::json_compat::kotlin_double_or_null(prefix).unwrap_or(0.0);
        return (value * 10_000.0) as i64;
    }
    let digits: String = text.chars().filter(|c| c.is_numeric()).collect();
    kotlin_long_or_null(&digits).unwrap_or(0)
}

fn long_count(obj: &JMap, keys: &[&str]) -> i64 {
    for key in keys {
        let Some(raw) = present(obj, &[key]) else { continue };
        let digits = raw.replace(',', "").trim().to_string();
        if let Some(value) = kotlin_long_or_null(&digits) {
            if value >= 0 {
                return value;
            }
        }
        let cn = parse_cn_count(&digits);
        if cn > 0 {
            return cn;
        }
    }
    0
}

fn parse_triple(obj: &JMap) -> CmsCounts {
    let nested = obj.get("counts").and_then(Value::as_object);
    let like = {
        let direct = long_count(obj, &["like_count", "like"]);
        if direct > 0 {
            direct
        } else if let Some(nested) = nested {
            long_count(nested, &["like", "like_count"])
        } else {
            0
        }
    };
    let collect = {
        let direct = long_count(obj, &["collect_count", "collect", "favorite_count"]);
        if direct > 0 {
            direct
        } else if let Some(nested) = nested {
            long_count(nested, &["collect", "collect_count", "favorite"])
        } else {
            0
        }
    };
    let comment = {
        let direct = long_count(obj, &["comment_count", "comment", "comments"]);
        if direct > 0 {
            direct
        } else if let Some(nested) = nested {
            long_count(nested, &["comment", "comment_count", "comments"])
        } else {
            0
        }
    };
    CmsCounts { like, collect, comment }
}

fn finished_flag(obj: &JMap) -> i32 {
    if obj.contains_key("is_finished") {
        if truth(obj, "is_finished") { 1 } else { 0 }
    } else if obj.contains_key("finished") {
        if truth(obj, "finished") { 1 } else { 0 }
    } else {
        -1
    }
}

pub fn hits_text(raw: &str) -> Option<String> {
    let text = raw.trim();
    if text.is_empty() {
        return None;
    }
    let Some(number) = kotlin_long_or_null(text) else {
        return Some(text.to_string());
    };
    if number <= 0 {
        return None;
    }
    if number < 10_000 {
        return Some(number.to_string());
    }
    let wan = number as f64 / 10_000.0;
    let shown = if wan >= 100.0 || (wan % 1.0) == 0.0 {
        (wan as i64).to_string()
    } else {
        format_java_one_decimal(wan)
    };
    Some(format!("{}万", shown))
}

fn format_java_one_decimal(value: f64) -> String {
    // java.util.Formatter with Locale.US "%.1f" rounds BigDecimal.valueOf
    // half-up on the shortest decimal representation.
    let text = format!("{}", value);
    let (int_part, frac_part) = match text.split_once('.') {
        Some((a, b)) => (a, b),
        None => (text.as_str(), ""),
    };
    let mut digits: Vec<char> = frac_part.chars().collect();
    if digits.is_empty() {
        return format!("{}.0", int_part);
    }
    let round_up = digits.get(1).map(|c| *c >= '5').unwrap_or(false);
    let first = digits[0].to_digit(10).unwrap_or(0) as i32 + if round_up { 1 } else { 0 };
    if first >= 10 {
        let int_val: i128 = int_part.parse().unwrap_or(0) + 1;
        let _ = &mut digits;
        return format!("{}.0", int_val);
    }
    format!("{}.{}", int_part, first)
}

fn count_text(raw: &str) -> Option<String> {
    hits_text(raw).or_else(|| {
        let trimmed = raw.trim();
        if trimmed.is_empty() { None } else { Some(trimmed.to_string()) }
    })
}

fn truth_page(obj: &JMap, key: &str) -> bool {
    truth(obj, key)
}

fn corner_marks(obj: &JMap) -> Vec<String> {
    let mut found: Vec<String> = Vec::new();
    let mut add = |raw: String| {
        let text = raw.trim().to_string();
        if !text.is_empty() && utf16_len(&text) <= 8 && !found.contains(&text) {
            found.push(text);
        }
    };
    for key in ["badge", "vod_badge", "mark", "corner"] {
        add(scalar(obj.get(key)));
    }
    for key in ["badges", "marks"] {
        if let Some(items) = obj.get(key).and_then(Value::as_array) {
            for element in items {
                match element {
                    Value::Object(row) => {
                        let mut name = scalar(row.get("name"));
                        if name.trim().is_empty() {
                            name = scalar(row.get("label"));
                        }
                        add(name);
                    }
                    Value::Array(_) => {}
                    other => add(scalar(Some(other))),
                }
            }
        }
    }
    if truth_page(obj, "isNew") || truth_page(obj, "new") {
        add("新片".into());
    }
    if truth_page(obj, "original") || truth_page(obj, "is_original") {
        add("原创".into());
    }
    if truth_page(obj, "hot") || truth_page(obj, "is_hot") {
        add("热播".into());
    }
    found
}

fn heat(obj: &JMap) -> String {
    let hot = obj.get("hot").and_then(|v| {
        if v.is_object() || v.is_array() {
            None
        } else {
            content_or_null(Some(v)).and_then(|s| kotlin_long_or_null(&s))
        }
    });
    if let Some(hot) = hot {
        if hot > 1 {
            return hot.to_string();
        }
    }
    let mut value = String::new();
    if let Some(metrics) = obj.get("metrics").and_then(Value::as_object) {
        value = scalar(metrics.get("play"));
    }
    if value.trim().is_empty() {
        value = scalar(obj.get("plays"));
    }
    value
}

fn episode_count(obj: &JMap) -> String {
    let total = page_number(obj, &["total_episodes", "totalEpisodes"]);
    let current = page_number(obj, &["episode_count", "episodeCount"]);
    let mut flag: Option<&str> = None;
    for key in ["is_finished", "finished"] {
        if obj.contains_key(key) {
            flag = Some(key);
            break;
        }
    }
    if let Some(flag) = flag {
        if !truth_page(obj, flag) {
            return if current > 0 { format!("更新至 {} 集", current) } else { String::new() };
        }
    }
    if total > 0 {
        format!("全 {} 集", total)
    } else if current > 0 {
        format!("{} 集", current)
    } else {
        String::new()
    }
}

fn album_count(obj: &JMap) -> String {
    if !scalar(obj.get("playUrl")).trim().is_empty()
        || !scalar(obj.get("vod_play_url")).trim().is_empty()
    {
        return String::new();
    }
    let Some(raw) = present(obj, &["works", "partCount", "parts", "video_count", "videoCount"]) else {
        return String::new();
    };
    let digits: String = raw.chars().filter(|c| c.is_numeric()).collect();
    let Some(count) = kotlin_long_or_null(&digits) else {
        return String::new();
    };
    if count <= 0 {
        return String::new();
    }
    format!("{} 部", count)
}

const FAN_COUNTS: [&str; 7] = [
    "fans",
    "followers",
    "followerCount",
    "fansCount",
    "follower_count",
    "followers_count",
    "fans_count",
];

fn fans_of(obj: &JMap) -> Option<String> {
    if let Some(raw) = present(obj, &FAN_COUNTS) {
        return count_text(&raw);
    }
    let Some(counts) = obj.get("counts").and_then(Value::as_object) else {
        return None;
    };
    if let Some(raw) = present(counts, &FAN_COUNTS) {
        return count_text(&raw);
    }
    let nested = counts.iter().find(|(key, _)| {
        let token = key.to_lowercase();
        token.contains("fan") || token.contains("follower")
    }).map(|(_, value)| value);
    nested.and_then(|value| count_text(&scalar(Some(value))))
}

fn cover_pieces(raw: &str) -> Vec<String> {
    static RE: OnceLock<Regex> = OnceLock::new();
    let re = RE.get_or_init(|| Regex::new(r"https?://[^ \t\n\x0B\f\r,;|#]+").unwrap());
    let text = raw.trim();
    if text.is_empty() {
        return Vec::new();
    }
    let found: Vec<String> = re.find_iter(text).map(|m| m.as_str().to_string()).collect();
    if found.len() >= 2 {
        found
    } else {
        vec![text.to_string()]
    }
}

pub fn cover_absolute(raw: &str, origin: &str) -> String {
    let text = raw.trim();
    if text.is_empty() {
        return String::new();
    }
    let upgraded = if text.starts_with("https://") {
        text.to_string()
    } else if let Some(rest) = text.strip_prefix("http://") {
        format!("https://{}", rest)
    } else if let Some(rest) = text.strip_prefix("//") {
        format!("https://{}", rest)
    } else {
        text.to_string()
    };
    let resolved = if upgraded.starts_with("https://") {
        upgraded
    } else if origin.trim().is_empty() {
        String::new()
    } else {
        let base = format!("{}/", origin.trim_end_matches('/'));
        match java_uri_resolve(&base, &upgraded) {
            Some(value) => value,
            None => String::new(),
        }
    };
    if resolved_allowed(&resolved) {
        resolved
    } else {
        String::new()
    }
}

fn resolved_allowed(url: &str) -> bool {
    let text = url.trim();
    if !text.starts_with("https://") {
        return false;
    }
    !blocked_host(&cms_host(text))
}

pub(crate) fn java_uri_resolve(base: &str, child: &str) -> Option<String> {
    if !is_valid_uri_reference(child) {
        return None;
    }
    let base_uri = parse_java_uri(base).ok()?;
    let scheme_end = base.find("://")?;
    let authority_start = scheme_end + 3;
    let authority_end = base[authority_start..]
        .find(|c| c == '/' || c == '?' || c == '#')
        .map(|pos| authority_start + pos)
        .unwrap_or(base.len());
    let authority = base[..authority_end].to_string();
    // If child is an absolute URI with a scheme, java.net.URI.resolve returns it.
    if let Some(colon) = child.find(':') {
        let prefix = &child[..colon];
        let mut chars = prefix.chars();
        if let Some(first) = chars.next() {
            if first.is_ascii_alphabetic()
                && chars.all(|c| c.is_ascii_alphanumeric() || matches!(c, '+' | '-' | '.'))
            {
                return Some(child.to_string());
            }
        }
    }
    if child.is_empty() {
        return Some(base.to_string());
    }
    // Split child into path/query/fragment.
    let (before_frag, frag) = match child.find('#') {
        Some(pos) => (&child[..pos], Some(&child[pos + 1..])),
        None => (child, None),
    };
    let (path_part, query) = match before_frag.find('?') {
        Some(pos) => (&before_frag[..pos], Some(&before_frag[pos + 1..])),
        None => (before_frag, None),
    };
    let resolved_path = if path_part.is_empty() {
        base_uri.raw_path.clone()
    } else if path_part.starts_with('/') {
        normalize_uri_path(path_part)
    } else {
        let base_path = base_uri.raw_path.as_str();
        let dir = match base_path.rfind('/') {
            Some(pos) => &base_path[..=pos],
            None => "/",
        };
        normalize_uri_path(&format!("{}{}", dir, path_part))
    };
    let mut out = format!("{}{}", authority, resolved_path);
    if let Some(q) = query {
        out.push('?');
        out.push_str(q);
    }
    if let Some(f) = frag {
        out.push('#');
        out.push_str(f);
    }
    Some(out)
}

fn normalize_uri_path(path: &str) -> String {
    let absolute = path.starts_with('/');
    let mut segments: Vec<&str> = Vec::new();
    for segment in path.split('/') {
        match segment {
            "" | "." => {}
            ".." => {
                if let Some(last) = segments.last() {
                    if *last != ".." {
                        segments.pop();
                    } else {
                        segments.push("..");
                    }
                } else {
                    segments.push("..");
                }
            }
            other => segments.push(other),
        }
    }
    let mut out = String::new();
    if absolute {
        out.push('/');
    }
    out.push_str(&segments.join("/"));
    if path.ends_with('/') && !out.ends_with('/') {
        out.push('/');
    }
    if out.is_empty() {
        "/".to_string()
    } else {
        out
    }
}

fn pictures(obj: &JMap) -> Vec<String> {
    let mut ordered: Vec<String> = Vec::new();
    let add = |ordered: &mut Vec<String>, raw: String| {
        for piece in cover_pieces(&raw) {
            if !piece.trim().is_empty() && !ordered.contains(&piece) {
                ordered.push(piece);
            }
        }
    };
    fn add_element(ordered: &mut Vec<String>, element: Option<&Value>) {
        let Some(element) = element else { return };
        match element {
            Value::Object(row) => {
                for key in ["url", "src", "pic", "image", "cover", "poster", "thumb"] {
                    add_value(ordered, scalar(row.get(key)));
                }
            }
            Value::Array(items) => {
                for item in items {
                    add_element(ordered, Some(item));
                }
            }
            other => add_value(ordered, scalar(Some(other))),
        }
    }
    fn add_value(ordered: &mut Vec<String>, raw: String) {
        for piece in cover_pieces(&raw) {
            if !piece.trim().is_empty() && !ordered.contains(&piece) {
                ordered.push(piece);
            }
        }
    }
    let media = obj.get("media").and_then(Value::as_object);
    let images = obj.get("images").and_then(Value::as_object);
    for key in [
        "pic", "cover", "vod_pic", "image", "poster", "thumb", "thumbnail", "vod_pic_thumb",
        "vod_pic_slide", "vod_pic_screenshot", "pic_thumb", "pic_slide", "pic_screenshot",
        "cover_thumb", "backdrop",
    ] {
        add(&mut ordered, scalar(obj.get(key)));
    }
    for key in ["image", "poster", "thumb", "cover", "url"] {
        add(&mut ordered, scalar(media.and_then(|m| m.get(key))));
        add(&mut ordered, scalar(images.and_then(|m| m.get(key))));
    }
    for key in [
        "pics", "covers", "cover_fallbacks", "posters", "thumbs", "thumbnails", "screenshots",
        "pic_list",
    ] {
        add_element(&mut ordered, obj.get(key));
    }
    add_element(&mut ordered, media.and_then(|m| m.get("images")));
    if let Some(Value::Array(items)) = obj.get("images") {
        for item in items {
            add_element(&mut ordered, Some(item));
        }
    }
    ordered
}

fn item_from(obj: &JMap, albums: bool) -> CmsItem {
    let pics = pictures(obj);
    let mut remarks = scalar(obj.get("remarks"));
    if remarks.trim().is_empty() {
        remarks = scalar(obj.get("vod_remarks"));
    }
    if remarks.trim().is_empty() {
        remarks = scalar(obj.get("episode"));
    }
    if remarks.trim().is_empty() {
        remarks = if albums { album_count(obj) } else { episode_count(obj) };
    }
    let raw_kind = scalar(obj.get("kind")).trim().to_lowercase();
    let kind = if raw_kind == "post" { "post".to_string() } else { raw_kind };
    let mut series_id = scalar(obj.get("series_id"));
    if series_id.trim().is_empty() {
        series_id = scalar(obj.get("seriesId"));
    }
    let season = {
        let n = page_number(obj, &["season"]);
        if n > 0 { n } else { 0 }
    };
    let mut vod_id = scalar(obj.get("id"));
    if vod_id.trim().is_empty() {
        vod_id = scalar(obj.get("vod_id"));
    }
    if vod_id.trim().is_empty() {
        vod_id = scalar(obj.get("video_id"));
    }
    let mut name = scalar(obj.get("name"));
    if name.trim().is_empty() {
        name = scalar(obj.get("title"));
    }
    if name.trim().is_empty() {
        name = scalar(obj.get("vod_name"));
    }
    let mut blurb = scalar(obj.get("blurb"));
    if blurb.trim().is_empty() {
        blurb = scalar(obj.get("vod_blurb"));
    }
    if blurb.trim().is_empty() {
        blurb = scalar(obj.get("desc"));
    }
    if blurb.trim().is_empty() {
        blurb = scalar(obj.get("description"));
    }
    let mut type_name = scalar(obj.get("type"));
    if type_name.trim().is_empty() {
        type_name = scalar(obj.get("type_name"));
    }
    if type_name.trim().is_empty() {
        type_name = scalar(obj.get("vod_type"));
    }
    if type_name.trim().is_empty() {
        type_name = scalar(obj.get("cate_name"));
    }
    let mut year = scalar(obj.get("year"));
    if year.trim().is_empty() {
        year = scalar(obj.get("vod_year"));
    }
    let mut area = scalar(obj.get("area"));
    if area.trim().is_empty() {
        area = scalar(obj.get("vod_area"));
    }
    let stream = if kind == "post" { "post".to_string() } else { String::new() };
    let mut score = scalar(obj.get("score"));
    if score.trim().is_empty() {
        score = scalar(obj.get("vod_score"));
    }
    if score.trim().is_empty() {
        score = scalar(obj.get("rating"));
    }
    let mut hits = scalar(obj.get("hits"));
    if hits.trim().is_empty() {
        hits = scalar(obj.get("vod_hits"));
    }
    if hits.trim().is_empty() {
        hits = scalar(obj.get("views"));
    }
    if hits.trim().is_empty() {
        hits = scalar(obj.get("playCount"));
    }
    if hits.trim().is_empty() {
        hits = heat(obj);
    }
    let mut tag = scalar(obj.get("vod_tag"));
    if tag.trim().is_empty() {
        tag = scalar(obj.get("tag"));
    }
    if tag.trim().is_empty() {
        tag = strings_of(obj, &["tags"]).join(",");
    }
    let marks = corner_marks(obj);
    let slug = scalar(obj.get("slug"));
    let duration = present_string(obj, &["duration", "vod_duration"]);
    CmsItem {
        vod_id,
        name,
        pic: pics.first().cloned().unwrap_or_default(),
        blurb,
        type_name,
        year,
        area,
        remarks,
        play_from: String::new(),
        play_url: String::new(),
        stream,
        pics,
        score,
        hits,
        tag,
        marks,
        slug,
        duration,
        kind,
        series_id,
        season,
    }
}

fn directory_items<'a, T, F>(root: &'a JMap, keys: &[&str], mut parse: F) -> (&'a JMap, Vec<T>)
where
    F: FnMut(&'a JMap) -> Option<T>,
{
    let nested = root.get("data").and_then(Value::as_object);
    let scopes: Vec<&'a JMap> = [Some(root), nested].into_iter().flatten().collect();
    for scope in &scopes {
        for key in keys {
            let Some(array) = scope.get(*key).and_then(Value::as_array) else {
                continue;
            };
            let mut items = Vec::new();
            for element in array {
                if let Some(obj) = element.as_object() {
                    if let Some(parsed) = parse(obj) {
                        items.push(parsed);
                    }
                }
            }
            if !items.is_empty() {
                return (scope, items);
            }
        }
    }
    (nested.unwrap_or(root), Vec::new())
}

fn listing(text: &str, fallback_page: i32, albums: bool, require_id: bool, limit: Option<usize>) -> BizResult<CmsPage> {
    let top = object_of(text)?;
    let root = top
        .get("videos")
        .and_then(Value::as_object)
        .or_else(|| {
            top.get("data")
                .and_then(Value::as_object)
                .and_then(|d| d.get("videos"))
                .and_then(Value::as_object)
        })
        .unwrap_or(&top);
    let (scope, parsed) = directory_items(root, &["items", "list", "videos"], |obj| {
        let item = item_from(obj, albums);
        if item.name.trim().is_empty() || (require_id && item.vod_id.trim().is_empty()) {
            None
        } else {
            Some(item)
        }
    });
    let items = match limit {
        None => parsed,
        Some(limit) => parsed.into_iter().take(limit).collect(),
    };
    let pagination = scope.get("pagination").and_then(Value::as_object);
    let page = {
        let direct = page_number(scope, &["page", "pg"]);
        if direct > 0 {
            direct
        } else {
            let nested_page = pagination
                .map(|p| page_number(p, &["page", "current"]))
                .filter(|n| *n > 0);
            nested_page.unwrap_or_else(|| fallback_page.max(1))
        }
    };
    let page_count = {
        let direct = page_number(scope, &["pagecount", "pageCount", "pages"]);
        if direct > 0 {
            direct
        } else {
            pagination
                .map(|p| page_number(p, &["pageCount", "pages", "pagecount"]))
                .filter(|n| *n > 0)
                .unwrap_or(1)
        }
    };
    let total = {
        let direct = page_number(scope, &["total"]);
        if direct > 0 {
            direct
        } else {
            pagination
                .map(|p| page_number(p, &["total"]))
                .filter(|n| *n > 0)
                .unwrap_or(0)
        }
    };
    Ok(CmsPage { items, page, page_count, total })
}

pub fn page(text: &str, fallback_page: i32, albums: bool) -> BizResult<CmsPage> {
    listing(text, fallback_page, albums, false, Some(20))
}

pub fn works(text: &str, fallback_page: i32) -> BizResult<CmsPage> {
    listing(text, fallback_page, false, true, None)
}

fn post_body(html: &str) -> PostBody {
    if html.trim().is_empty() {
        return PostBody::default();
    }
    let source = strip_script_re().replace_all(html, " ").to_string();
    let source = strip_style_re().replace_all(&source, " ").to_string();
    let source = html_comment_re().replace_all(&source, " ").to_string();
    let mut images: Vec<String> = Vec::new();
    for captures in img_tag_re().find_iter(&source) {
        let chosen = image_source(captures.as_str());
        if !chosen.trim().is_empty() {
            images.push(chosen);
        }
    }
    let text = br_re().replace_all(&source, "\n").to_string();
    let text = p_close_re().replace_all(&text, "\n").to_string();
    let text = div_close_re().replace_all(&text, "\n").to_string();
    let text = li_close_re().replace_all(&text, "\n").to_string();
    let text = tag_re().replace_all(&text, " ").to_string();
    let mut plain = decode_basic(&text).replace('\u{00A0}', " ");
    plain = html_space_re().replace_all(&plain, " ").to_string();
    plain = line_space_re().replace_all(&plain, "\n").to_string();
    plain = multi_newline_re().replace_all(&plain, "\n\n").to_string();
    let plain = plain.trim().to_string();
    let mut distinct = Vec::new();
    for image in images {
        if !distinct.contains(&image) {
            distinct.push(image);
        }
    }
    PostBody { text: plain, images: distinct }
}

pub fn body(html: &str) -> PostBody {
    post_body(html)
}

fn image_source(tag: &str) -> String {
    let mut attrs: Vec<(String, String)> = Vec::new();
    for captures in img_attr_re().captures_iter(tag) {
        let key = captures.get(1).map(|m| m.as_str().to_lowercase()).unwrap_or_default();
        let raw = captures
            .get(2)
            .or_else(|| captures.get(3))
            .or_else(|| captures.get(4))
            .map(|m| m.as_str())
            .unwrap_or("");
        let value = decode_basic(raw).trim().to_string();
        if !value.is_empty() && !attrs.iter().any(|(k, _)| *k == key) {
            attrs.push((key, value));
        }
    }
    for key in ["data-src", "data-original", "data-lazy-src", "src"] {
        if let Some((_, value)) = attrs.iter().find(|(k, _)| k == key) {
            return value.clone();
        }
    }
    String::new()
}

fn decode_basic(text: &str) -> String {
    let numeric = numeric_entity_re().replace_all(text, |caps: &regex::Captures| {
        let raw = caps.get(1).map(|m| m.as_str()).unwrap_or("");
        let code = if raw.starts_with('x') {
            i32::from_str_radix(&raw[1..], 16).ok()
        } else {
            raw.parse::<i32>().ok()
        };
        match code {
            Some(code) if (1..=0x10FFFF).contains(&code) => {
                match char::from_u32(code as u32) {
                    Some(ch) => ch.to_string(),
                    None => caps.get(0).map(|m| m.as_str().to_string()).unwrap_or_default(),
                }
            }
            _ => caps.get(0).map(|m| m.as_str().to_string()).unwrap_or_default(),
        }
    });
    numeric
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}

pub fn prose(blurb: &str, body: &str) -> String {
    let intro = blurb.trim();
    let article = body.trim();
    if intro.is_empty() {
        return article.to_string();
    }
    if article.is_empty() {
        return intro.to_string();
    }
    let left = ws_re().replace_all(intro, " ").to_string();
    let right = ws_re().replace_all(article, " ").to_string();
    if left == right || right.contains(&left) {
        article.to_string()
    } else if left.contains(&right) {
        intro.to_string()
    } else {
        format!("{}\n\n{}", intro, article)
    }
}

fn lines_of(data: &JMap) -> Vec<CmsLine> {
    let from = scalar(data.get("vod_play_from"));
    let urls = scalar(data.get("vod_play_url"));
    if !from.trim().is_empty() || !urls.trim().is_empty() {
        let parsed = parse_play_lines(&from, &urls);
        if !parsed.is_empty() {
            return parsed;
        }
    }
    let raw = array_or_empty(data, &["lines", "playLines"]);
    if raw.is_empty() {
        let episodes = list_episodes(data.get("episodes"));
        return if episodes.is_empty() {
            Vec::new()
        } else {
            vec![CmsLine { name: "播放".into(), episodes }]
        };
    }
    let mut out = Vec::new();
    for (index, element) in raw.iter().enumerate() {
        let Some(obj) = element.as_object() else { continue };
        let mut name = scalar(obj.get("name"));
        if name.trim().is_empty() {
            name = scalar(obj.get("label"));
        }
        if name.trim().is_empty() {
            name = format!("线路{}", index + 1);
        }
        let episodes = list_episodes(obj.get("episodes").or_else(|| obj.get("items")));
        if !episodes.is_empty() {
            out.push(CmsLine { name, episodes });
        }
    }
    out
}

fn list_episodes(value: Option<&Value>) -> Vec<CmsEpisode> {
    let Some(Value::Array(items)) = value else { return Vec::new() };
    let mut out = Vec::new();
    for (index, element) in items.iter().enumerate() {
        match element {
            Value::Array(_) => {}
            Value::Object(obj) => {
                let mut title = scalar(obj.get("name"));
                if title.trim().is_empty() {
                    title = scalar(obj.get("title"));
                }
                if title.trim().is_empty() {
                    title = format!("第{}集", index + 1);
                }
                let mut token = scalar(obj.get("ep"));
                if token.trim().is_empty() {
                    token = scalar(obj.get("ep_num"));
                }
                if token.trim().is_empty() {
                    token = scalar(obj.get("id"));
                }
                if token.trim().is_empty() {
                    token = (index + 1).to_string();
                }
                let mut url = scalar(obj.get("url"));
                if url.trim().is_empty() {
                    url = scalar(obj.get("video_url"));
                }
                out.push(CmsEpisode { title, url, token });
            }
            other => {
                let raw = content_or_null(Some(other)).unwrap_or_default();
                let trimmed = raw.trim();
                let title = if trimmed.is_empty() {
                    format!("第{}集", index + 1)
                } else {
                    trimmed.to_string()
                };
                out.push(CmsEpisode { title: title.clone(), url: String::new(), token: title });
            }
        }
    }
    out
}

pub fn detail(text: &str, vod_id: &str) -> BizResult<CmsDetail> {
    let root = object_of(text)?;
    let data = root.get("data").and_then(Value::as_object).unwrap_or(&root);
    let mut parsed = item_from(data, false);
    if parsed.vod_id.trim().is_empty() {
        parsed.vod_id = vod_id.to_string();
    }
    let lines = lines_of(data);
    let tags = strings_of(data, &["tags", "tag"]);
    let mut related = Vec::new();
    for element in array_or_empty(data, &["related", "recommends"]) {
        if let Some(obj) = element.as_object() {
            related.push(item_from(obj, false));
        }
    }
    let line_index = lines
        .iter()
        .position(|line| !line.name.trim().is_empty())
        .unwrap_or(0) as i32;
    let mut content = scalar(data.get("content"));
    if content.trim().is_empty() {
        content = scalar(data.get("vod_content"));
    }
    let body = post_body(&content);
    parsed.blurb = prose(&parsed.blurb, &body.text);
    let counts = parse_triple(data);
    let finished = finished_flag(data);
    let mut total_episodes = page_number(data, &["total_episodes", "totalEpisodes"]);
    if total_episodes <= 0 {
        let max_lines = lines.iter().map(|l| l.episodes.len() as i32).max().unwrap_or(0);
        total_episodes = if max_lines > 0 { max_lines } else { 0 };
    }
    let music_lines = if lines.is_empty() {
        vec![CmsLine {
            name: "播放".into(),
            episodes: vec![CmsEpisode {
                title: "播放".into(),
                url: String::new(),
                token: vod_id.to_string(),
            }],
        }]
    } else {
        lines
    };
    let mut seasons = Vec::new();
    for element in array_or_empty(data, &["seasons"]) {
        if let Some(obj) = element.as_object() {
            let season = item_from(obj, false);
            if !season.vod_id.trim().is_empty()
                && !season.name.trim().is_empty()
                && season.kind != "post"
            {
                seasons.push(season);
            }
        }
    }
    let series_id = parsed.series_id.clone();
    let season = parsed.season;
    Ok(CmsDetail {
        item: parsed,
        lines: music_lines,
        line_index,
        tags,
        related,
        body_images: body.images,
        counts,
        finished,
        total_episodes,
        series_id,
        season,
        seasons,
    })
}

fn comment_item(obj: &JMap) -> Option<CmsComment> {
    let mut text = scalar(obj.get("text"));
    if text.trim().is_empty() {
        text = scalar(obj.get("content"));
    }
    if text.trim().is_empty() {
        text = scalar(obj.get("body"));
    }
    if text.trim().is_empty() {
        return None;
    }
    let mut id = scalar(obj.get("id"));
    if id.trim().is_empty() {
        id = scalar(obj.get("comment_id"));
    }
    if id.trim().is_empty() {
        id = java_string_hash(&text).to_string();
    }
    let mut nickname = scalar(obj.get("nickname"));
    if nickname.trim().is_empty() {
        nickname = scalar(obj.get("user"));
    }
    if nickname.trim().is_empty() {
        nickname = scalar(obj.get("author"));
    }
    if nickname.trim().is_empty() {
        nickname = scalar(obj.get("user_name"));
    }
    if nickname.trim().is_empty() {
        nickname = "观众".into();
    }
    let mut avatar = scalar(obj.get("avatar"));
    if avatar.trim().is_empty() {
        avatar = scalar(obj.get("user_avatar"));
    }
    let mut time = scalar(obj.get("time"));
    if time.trim().is_empty() {
        time = scalar(obj.get("created_at"));
    }
    if time.trim().is_empty() {
        time = scalar(obj.get("date"));
    }
    let like = long_count(obj, &["like_count", "like", "digg_count"]);
    let pinned = truth_page(obj, "is_pinned") || truth_page(obj, "pinned");
    Some(CmsComment {
        id,
        nickname,
        avatar,
        text,
        time,
        like_count: like,
        pinned,
    })
}

fn java_string_hash(text: &str) -> i32 {
    let mut h: i32 = 0;
    for unit in text.encode_utf16() {
        h = h.wrapping_mul(31).wrapping_add(unit as i32);
    }
    h
}

pub fn comments(text: &str, episode: i32) -> BizResult<CmsCommentPage> {
    let root = object_of(text)?;
    let data = root.get("data").and_then(Value::as_object).unwrap_or(&root);
    let ep = {
        let n = page_number(data, &["ep", "episode"]);
        if n > 0 { n } else { episode.max(1) }
    };
    let pagination = data.get("pagination").and_then(Value::as_object);
    let page = {
        let direct = page_number(data, &["page"]);
        if direct > 0 {
            direct
        } else {
            pagination
                .map(|p| page_number(p, &["page"]))
                .filter(|n| *n > 0)
                .unwrap_or(1)
        }
    };
    let pages = {
        let direct = page_number(data, &["pages", "pageCount", "pagecount"]);
        if direct > 0 {
            direct
        } else {
            pagination
                .map(|p| page_number(p, &["pages", "pageCount", "pagecount"]))
                .filter(|n| *n > 0)
                .unwrap_or(1)
        }
    };
    let total = {
        let direct = page_number(data, &["total"]);
        if direct >= 0 {
            direct
        } else {
            pagination
                .map(|p| page_number(p, &["total"]))
                .filter(|n| *n >= 0)
                .unwrap_or(0)
        }
    };
    let mut items = Vec::new();
    for element in array_or_empty(data, &["items", "comments", "list"]) {
        if let Some(obj) = element.as_object() {
            if let Some(comment) = comment_item(obj) {
                items.push(comment);
            }
        }
    }
    Ok(CmsCommentPage { ep, items, page, pages, total })
}

fn segments_of(text: &str) -> BizResult<Vec<CmsEpisode>> {
    let data = payload(text)?;
    let raw = array_or_empty(&data, &["videos", "video_list", "segments"]);
    let mut out: Vec<CmsEpisode> = Vec::new();
    for (position, element) in raw.iter().enumerate() {
        match element {
            Value::Array(_) => {}
            Value::Object(obj) => {
                let mut url = scalar(obj.get("url"));
                if url.trim().is_empty() {
                    url = scalar(obj.get("video_url"));
                }
                if url.trim().is_empty() {
                    url = scalar(obj.get("src"));
                }
                if url.trim().is_empty() {
                    url = scalar(obj.get("play_url"));
                }
                if url.trim().is_empty() {
                    url = scalar(obj.get("playUrl"));
                }
                if url.trim().is_empty() {
                    continue;
                }
                let index = {
                    let n = page_number(obj, &["index", "idx"]);
                    if n > 0 { n } else { (position + 1) as i32 }
                };
                let mut title = scalar(obj.get("name"));
                if title.trim().is_empty() {
                    title = scalar(obj.get("title"));
                }
                if title.trim().is_empty() {
                    title = format!("第{}集", index);
                }
                out.push(CmsEpisode {
                    title,
                    url,
                    token: index.to_string(),
                });
            }
            other => {
                let url = scalar(Some(other));
                if url.trim().is_empty() {
                    continue;
                }
                let token = (position + 1).to_string();
                out.push(CmsEpisode {
                    title: format!("第{}集", position + 1),
                    url,
                    token,
                });
            }
        }
    }
    out.sort_by_key(|episode| {
        kotlin_int_or_null(&episode.token).unwrap_or(i32::MAX)
    });
    Ok(out)
}

pub fn segments(text: &str) -> BizResult<Vec<CmsEpisode>> {
    segments_of(text)
}

pub fn playback_url(text: &str) -> BizResult<String> {
    let root = object_of(text)?;
    let data = root.get("data").and_then(Value::as_object).unwrap_or(&root);
    let streams = data.get("streams").and_then(Value::as_object);
    let mut main = scalar(streams.and_then(|s| s.get("main")));
    if main.trim().is_empty() {
        main = scalar(data.get("video_url"));
    }
    if main.trim().is_empty() {
        main = scalar(data.get("url"));
    }
    let mut hevc = scalar(streams.and_then(|s| s.get("hevc")));
    if hevc.trim().is_empty() {
        hevc = scalar(data.get("video_url_hevc"));
    }
    Ok(if main.trim().is_empty() { hevc } else { main })
}

pub fn attach_playback(
    detail: &CmsDetail,
    post_payload: &str,
    playback_payload: &str,
    origin: &str,
) -> BizResult<CmsDetail> {
    let mut episodes = Vec::new();
    for episode in segments_of(playback_payload)? {
        let url = cover_absolute(&episode.url, origin);
        if !url.trim().is_empty() {
            episodes.push(CmsEpisode { url, ..episode });
        }
    }
    if !episodes.is_empty() {
        let mut out = detail.clone();
        out.lines = vec![CmsLine { name: "播放".into(), episodes }];
        out.line_index = 0;
        return Ok(out);
    }
    let mut direct: Option<String> = None;
    for payload in [playback_payload, post_payload] {
        if payload.trim().is_empty() {
            continue;
        }
        let url = playback_url(payload)?;
        let resolved = cover_absolute(&url, origin);
        if !resolved.trim().is_empty() {
            direct = Some(resolved);
            break;
        }
    }
    if let Some(direct) = direct {
        let mut title = detail
            .lines
            .first()
            .and_then(|line| line.episodes.first())
            .map(|ep| ep.title.clone())
            .filter(|t| !t.trim().is_empty())
            .unwrap_or_else(|| "播放".into());
        if title.trim().is_empty() {
            title = "播放".into();
        }
        let token = if detail.item.vod_id.trim().is_empty() {
            "1".into()
        } else {
            detail.item.vod_id.clone()
        };
        let mut out = detail.clone();
        out.lines = vec![CmsLine {
            name: "播放".into(),
            episodes: vec![CmsEpisode { title, url: direct, token }],
        }];
        out.line_index = 0;
        return Ok(out);
    }
    let mut kept = Vec::new();
    for line in &detail.lines {
        let mut new_eps = Vec::new();
        for episode in &line.episodes {
            let url = cover_absolute(&episode.url, origin);
            if !url.trim().is_empty() {
                new_eps.push(CmsEpisode { url, ..episode.clone() });
            }
        }
        if !new_eps.is_empty() {
            kept.push(CmsLine { name: line.name.clone(), episodes: new_eps });
        }
    }
    let mut out = detail.clone();
    if !kept.is_empty() {
        out.lines = kept;
        out.line_index = 0;
    }
    Ok(out)
}

pub fn runtime_categories(text: &str) -> BizResult<Vec<CmsCategory>> {
    let root = object_of(text)?;
    if root.is_empty() {
        return Ok(Vec::new());
    }
    let items = root
        .get("items")
        .and_then(Value::as_array)
        .or_else(|| root.get("categories").and_then(Value::as_array))
        .or_else(|| root.get("list").and_then(Value::as_array));
    let Some(items) = items else { return Ok(Vec::new()) };
    let mut out = Vec::new();
    for element in items {
        let Some(obj) = element.as_object() else { continue };
        let mut id = scalar(obj.get("id"));
        if id.trim().is_empty() {
            id = scalar(obj.get("type_id"));
        }
        if id.trim().is_empty() {
            id = scalar(obj.get("cate"));
        }
        let mut name = scalar(obj.get("name"));
        if name.trim().is_empty() {
            name = scalar(obj.get("type_name"));
        }
        if name.trim().is_empty() {
            name = scalar(obj.get("label"));
        }
        if name.trim().is_empty() {
            name = id.clone();
        }
        if id.trim().is_empty() || name.trim().is_empty() {
            continue;
        }
        out.push(CmsCategory { type_id: id, type_name: name });
    }
    Ok(out)
}

pub fn tags(text: &str) -> BizResult<Vec<String>> {
    let root = object_of(text)?;
    if root.is_empty() {
        return Ok(Vec::new());
    }
    Ok(strings_of(&root, &["items", "tags"]))
}

pub fn search_hot(text: &str) -> BizResult<Vec<PluginHotSearch>> {
    let root = object_of(text)?;
    if root.is_empty() {
        return Ok(Vec::new());
    }
    let items = array_or_empty(&root, &["items", "list", "rankList"]);
    if items.is_empty() {
        return Ok(Vec::new());
    }
    let mut out = Vec::new();
    for element in items {
        let Some(obj) = element.as_object() else { continue };
        let mut title = scalar(obj.get("title"));
        if title.trim().is_empty() {
            title = scalar(obj.get("name"));
        }
        if title.trim().is_empty() {
            title = scalar(obj.get("keyword"));
        }
        if title.trim().is_empty() {
            continue;
        }
        let mut id = scalar(obj.get("video_id"));
        if id.trim().is_empty() {
            id = scalar(obj.get("vod_id"));
        }
        if id.trim().is_empty() {
            id = scalar(obj.get("id"));
        }
        let mut plays = scalar(obj.get("plays"));
        if plays.trim().is_empty() {
            plays = scalar(obj.get("heat"));
        }
        if plays.trim().is_empty() {
            plays = scalar(obj.get("hot"));
        }
        out.push(PluginHotSearch { video_id: id, title, plays });
    }
    Ok(out)
}

const WORK_COUNTS: [&str; 6] = [
    "video_count",
    "videoCount",
    "videos",
    "works",
    "works_count",
    "workCount",
];

const AUTHOR_PORTRAITS: [&str; 28] = [
    "avatar",
    "avatarUrl",
    "avatar_url",
    "avatarURL",
    "head",
    "headimg",
    "headImg",
    "head_img",
    "headimgurl",
    "headImgUrl",
    "head_url",
    "face",
    "faceUrl",
    "face_url",
    "photo",
    "photoUrl",
    "photo_url",
    "logo",
    "logoUrl",
    "logo_url",
    "icon",
    "iconUrl",
    "icon_url",
    "user_pic",
    "userPic",
    "user_avatar",
    "userAvatar",
    "profileImage",
];

fn portrait(obj: &JMap, keys: &[&str]) -> Option<String> {
    for key in keys {
        let raw = match obj.get(*key) {
            Some(Value::Object(row)) => present_string(row, &["url", "src", "path"]),
            Some(Value::Array(_)) | None => String::new(),
            Some(other) => scalar(Some(other)),
        };
        if looks_like_picture(&raw) {
            return Some(raw);
        }
    }
    None
}

fn looks_like_picture(raw: &str) -> bool {
    let text = raw.trim();
    if text.is_empty() {
        return false;
    }
    if text.starts_with("https://")
        || text.starts_with("http://")
        || text.starts_with("//")
        || text.starts_with('/')
    {
        return true;
    }
    text.contains('.') && !text.contains(' ') && !text.contains(':')
}

fn author_from(obj: &JMap) -> Option<CmsAuthor> {
    let username = scalar(obj.get("username"));
    let name = present(obj, &["name", "nickname", "username", "title", "author"])?;
    let fans = fans_of(obj);
    let group = present(obj, &["group", "groupName", "letter"]);
    let playback = present(
        obj,
        &["video_id", "vod_id", "playUrl", "vod_play_url", "vod_play_from"],
    )
    .is_some();
    let person = !username.trim().is_empty() || fans.is_some() || group.is_some();
    let mut avatar = portrait(obj, &AUTHOR_PORTRAITS).unwrap_or_default();
    if avatar.is_empty() && person && !playback {
        avatar = portrait(obj, &["pic", "cover", "image"]).unwrap_or_default();
    }
    let video = !pictures(obj).is_empty() || playback;
    if video && username.trim().is_empty() && avatar.trim().is_empty() && fans.is_none() && group.is_none() {
        return None;
    }
    let id = present(obj, &["id", "user_id", "uid", "authorId", "username"])
        .unwrap_or_else(|| name.clone());
    let counts = obj.get("counts").and_then(Value::as_object);
    let works_raw = present(obj, &WORK_COUNTS)
        .or_else(|| counts.and_then(|c| present(c, &WORK_COUNTS)));
    let works = works_raw
        .and_then(|raw| count_text(&raw))
        .filter(|text| text != "0");
    let bio = present_string(obj, &["sign", "desc", "intro", "bio"]);
    Some(CmsAuthor {
        id,
        name,
        fans,
        group,
        username,
        avatar,
        works,
        bio,
    })
}

pub fn author_directory(text: &str) -> BizResult<CmsAuthorDirectory> {
    let root = object_of(text)?;
    let (scope, people) = directory_items(&root, &["authors", "items", "list"], |obj| author_from(obj));
    let pagination = scope.get("pagination").and_then(Value::as_object);
    let total = {
        let direct = page_number(scope, &["total", "count"]);
        if direct > 0 {
            Some(direct)
        } else {
            pagination
                .map(|p| page_number(p, &["total", "count"]))
                .filter(|n| *n > 0)
        }
    };
    let pages = {
        let direct = page_number(scope, &["pagecount", "pageCount", "pages"]);
        if direct > 0 {
            direct
        } else {
            pagination
                .map(|p| page_number(p, &["pages", "pageCount", "pagecount", "total_pages", "page_count", "last_page"]))
                .filter(|n| *n > 0)
                .unwrap_or(1)
        }
    };
    Ok(CmsAuthorDirectory {
        people,
        total,
        missing: false,
        pages,
    })
}

#[derive(Clone)]
struct LooseTag {
    chip: CmsTagChip,
    group: Option<String>,
}

fn tag_chips(value: Option<&Value>) -> Vec<LooseTag> {
    let Some(Value::Array(items)) = value else { return Vec::new() };
    let mut out = Vec::new();
    for element in items {
        match element {
            Value::Object(obj) => {
                let mut name = scalar(obj.get("name"));
                if name.trim().is_empty() {
                    name = scalar(obj.get("label"));
                }
                if name.trim().is_empty() {
                    name = scalar(obj.get("tag"));
                }
                if name.trim().is_empty() {
                    name = scalar(obj.get("slug"));
                }
                if name.trim().is_empty() {
                    continue;
                }
                let heat = present(obj, &["heat", "hot", "count", "value", "hot_score", "video_count"])
                    .and_then(|raw| count_text(&raw));
                let group = present(obj, &["group", "groupName"]);
                out.push(LooseTag { chip: CmsTagChip { name, heat }, group });
            }
            Value::Array(_) => {}
            other => {
                let mut name = content_or_null(Some(other)).unwrap_or_default();
                name = name.trim().to_string();
                if name.is_empty() {
                    continue;
                }
                out.push(LooseTag { chip: CmsTagChip { name, heat: None }, group: None });
            }
        }
    }
    out
}

pub fn tag_directory(text: &str) -> BizResult<CmsTagDirectory> {
    let root = payload(text)?;
    let explicit = root
        .get("groups")
        .and_then(Value::as_array)
        .or_else(|| root.get("categories").and_then(Value::as_array));
    if let Some(explicit) = explicit {
        let mut groups = Vec::new();
        for element in explicit {
            let Some(obj) = element.as_object() else { continue };
            let mut title = scalar(obj.get("name"));
            if title.trim().is_empty() {
                title = scalar(obj.get("title"));
            }
            if title.trim().is_empty() {
                title = scalar(obj.get("group"));
            }
            if title.trim().is_empty() {
                title = scalar(obj.get("cate_name"));
            }
            let tags_value = match obj.get("tags") {
                Some(v) => Some(v),
                None => obj.get("items"),
            };
            let tags: Vec<CmsTagChip> = tag_chips(tags_value).into_iter().map(|t| t.chip).collect();
            if title.trim().is_empty() || tags.is_empty() {
                continue;
            }
            groups.push(CmsTagGroup { title, tags });
        }
        let total = {
            let n = page_number(&root, &["total", "count"]);
            if n > 0 { Some(n) } else { None }
        };
        let group_count = {
            let n = page_number(&root, &["groupCount", "groupsCount"]);
            if n > 0 {
                Some(n)
            } else if !groups.is_empty() {
                Some(groups.len() as i32)
            } else {
                None
            }
        };
        return Ok(CmsTagDirectory {
            groups,
            total,
            group_count,
            missing: false,
        });
    }
    let loose_value = match root.get("items") {
        Some(v) => Some(v),
        None => match root.get("tags") {
            Some(v) => Some(v),
            None => root.get("list"),
        },
    };
    let loose = tag_chips(loose_value);
    let total = {
        let n = page_number(&root, &["total", "count"]);
        if n > 0 { Some(n) } else { None }
    };
    if loose.is_empty() {
        return Ok(CmsTagDirectory { groups: Vec::new(), total, group_count: None, missing: false });
    }
    let titled = loose.iter().filter(|t| t.group.as_deref().map(|g| !g.trim().is_empty()).unwrap_or(false)).count();
    let all_titled = titled == loose.len();
    let groups = if all_titled {
        let mut grouped: Vec<(String, Vec<CmsTagChip>)> = Vec::new();
        for tag in loose {
            let title = tag.group.clone().unwrap_or_default();
            if let Some((_, chips)) = grouped.iter_mut().find(|(t, _)| t == &title) {
                chips.push(tag.chip);
            } else {
                grouped.push((title, vec![tag.chip]));
            }
        }
        grouped.into_iter().map(|(title, tags)| CmsTagGroup { title, tags }).collect::<Vec<_>>()
    } else {
        vec![CmsTagGroup {
            title: String::new(),
            tags: loose.into_iter().map(|t| t.chip).collect(),
        }]
    };
    let group_count = if all_titled {
        Some(groups.len() as i32)
    } else {
        None
    };
    Ok(CmsTagDirectory {
        groups,
        total,
        group_count,
        missing: false,
    })
}

pub fn related(text: &str) -> BizResult<Vec<CmsItem>> {
    let root = object_of(text)?;
    let mut out = Vec::new();
    for element in array_or_empty(&root, &["items", "related"]) {
        if let Some(obj) = element.as_object() {
            out.push(item_from(obj, false));
        }
    }
    Ok(out)
}

pub fn mirrors(text: &str) -> BizResult<Vec<MirrorEntry>> {
    let root = object_of(text)?;
    let mut out = Vec::new();
    for element in array_or_empty(&root, &["items", "mirrors"]) {
        let Some(obj) = element.as_object() else { continue };
        let mut url = scalar(obj.get("url"));
        if url.trim().is_empty() {
            url = scalar(obj.get("baseUrl"));
        }
        if url.trim().is_empty() {
            continue;
        }
        let mut name = scalar(obj.get("name"));
        if name.trim().is_empty() {
            name = url.clone();
        }
        out.push(MirrorEntry { name, url });
    }
    Ok(out)
}

pub fn with_covers_page(page: &CmsPage, origin: &str) -> CmsPage {
    CmsPage {
        items: page.items.iter().map(|item| with_cover_item(item, origin)).collect(),
        ..page.clone()
    }
}

pub fn with_covers_detail(detail: &CmsDetail, origin: &str) -> CmsDetail {
    let mut out = detail.clone();
    out.item = with_cover_item(&detail.item, origin);
    out.related = detail.related.iter().map(|item| with_cover_item(item, origin)).collect();
    out.seasons = detail.seasons.iter().map(|item| with_cover_item(item, origin)).collect();
    let mut images: Vec<String> = Vec::new();
    for image in &detail.body_images {
        let absolute = cover_absolute(image, origin);
        if !absolute.trim().is_empty() && !images.contains(&absolute) {
            images.push(absolute);
        }
    }
    out.body_images = images;
    out
}

pub fn with_covers_items(items: &[CmsItem], origin: &str) -> Vec<CmsItem> {
    items.iter().map(|item| with_cover_item(item, origin)).collect()
}

fn with_cover_item(item: &CmsItem, origin: &str) -> CmsItem {
    let mut source: Vec<String> = vec![item.pic.clone()];
    source.extend(item.pics.iter().cloned());
    let mut pics: Vec<String> = Vec::new();
    for raw in source {
        for piece in cover_pieces(&raw) {
            let absolute = cover_absolute(&piece, origin);
            if !absolute.trim().is_empty() && !pics.contains(&absolute) {
                pics.push(absolute);
            }
        }
    }
    let pic = pics.first().cloned().unwrap_or_default();
    if pic == item.pic && pics == item.pics {
        item.clone()
    } else {
        let mut out = item.clone();
        out.pic = pic;
        out.pics = pics;
        out
    }
}

pub fn with_covers_page_payload(payload: &Value) -> BizResult<CmsPage> {
    let page: CmsPage = serde_json::from_value(payload.get("page").cloned().unwrap_or(Value::Null))
        .map_err(|e| BizError::native(format!("cms page payload: {}", e)))?;
    let origin = payload.get("origin").and_then(Value::as_str).unwrap_or("");
    Ok(with_covers_page(&page, origin))
}

pub fn with_covers_detail_payload(payload: &Value) -> BizResult<CmsDetail> {
    let detail: CmsDetail = serde_json::from_value(payload.get("detail").cloned().unwrap_or(Value::Null))
        .map_err(|e| BizError::native(format!("cms detail payload: {}", e)))?;
    let origin = payload.get("origin").and_then(Value::as_str).unwrap_or("");
    Ok(with_covers_detail(&detail, origin))
}

pub fn with_covers_items_payload(payload: &Value) -> BizResult<Vec<CmsItem>> {
    let items: Vec<CmsItem> = serde_json::from_value(payload.get("items").cloned().unwrap_or(Value::Array(Vec::new())))
        .map_err(|e| BizError::native(format!("cms items payload: {}", e)))?;
    let origin = payload.get("origin").and_then(Value::as_str).unwrap_or("");
    Ok(with_covers_items(&items, origin))
}
