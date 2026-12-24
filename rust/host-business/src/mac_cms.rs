use crate::cms_urls::{cms_resolve_cover, parse_java_uri};
use crate::error::{BizError, BizResult};
use crate::json_compat::{
    content_or_null, json_bool_or_null, json_int_or_null, json_long_or_null, kotlin_int_or_null,
    scalar, take_utf16, utf16_len, JMap,
};
use regex::{Regex, RegexBuilder};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::sync::OnceLock;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsCategory {
    pub type_id: String,
    pub type_name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsItem {
    #[serde(default)]
    pub vod_id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub pic: String,
    #[serde(default)]
    pub blurb: String,
    #[serde(default)]
    pub type_name: String,
    #[serde(default)]
    pub year: String,
    #[serde(default)]
    pub area: String,
    #[serde(default)]
    pub remarks: String,
    #[serde(default)]
    pub play_from: String,
    #[serde(default)]
    pub play_url: String,
    #[serde(default)]
    pub stream: String,
    #[serde(default)]
    pub pics: Vec<String>,
    #[serde(default)]
    pub score: String,
    #[serde(default)]
    pub hits: String,
    #[serde(default)]
    pub tag: String,
    #[serde(default)]
    pub marks: Vec<String>,
    #[serde(default)]
    pub slug: String,
    #[serde(default)]
    pub duration: String,
    #[serde(default)]
    pub kind: String,
    #[serde(default)]
    pub series_id: String,
    #[serde(default)]
    pub season: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsPage {
    pub items: Vec<CmsItem>,
    pub page: i32,
    pub page_count: i32,
    pub total: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsEpisode {
    pub title: String,
    pub url: String,
    #[serde(default)]
    pub token: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsLine {
    pub name: String,
    pub episodes: Vec<CmsEpisode>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsCounts {
    #[serde(default)]
    pub like: i64,
    #[serde(default)]
    pub collect: i64,
    #[serde(default)]
    pub comment: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsDetail {
    pub item: CmsItem,
    pub lines: Vec<CmsLine>,
    pub line_index: i32,
    #[serde(default)]
    pub tags: Vec<String>,
    #[serde(default)]
    pub related: Vec<CmsItem>,
    #[serde(default)]
    pub body_images: Vec<String>,
    #[serde(default)]
    pub counts: CmsCounts,
    #[serde(default)]
    pub finished: i32,
    #[serde(default)]
    pub total_episodes: i32,
    #[serde(default)]
    pub series_id: String,
    #[serde(default)]
    pub season: i32,
    #[serde(default)]
    pub seasons: Vec<CmsItem>,
}

fn strip_tags_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"<[^>]+>").unwrap())
}

fn ws_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[ \t\n\x0B\f\r]+").unwrap())
}

fn url_space_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"https?://[^ \t\n\x0B\f\r]+").unwrap())
}

fn cover_url_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"https?://[^ \t\n\x0B\f\r,;|#]+").unwrap())
}

fn scalar_opt(value: Option<&Value>) -> String {
    scalar(value)
}

fn cms_scalar(obj: &JMap, key: &str) -> String {
    scalar_opt(obj.get(key))
}

fn strip_html(html: &str) -> String {
    let spaced = strip_tags_re().replace_all(html, " ");
    let spaced = spaced.replace("&nbsp;", " ");
    ws_re().replace_all(&spaced, " ").trim().to_string()
}

fn truth(obj: &JMap, key: &str) -> bool {
    let Some(value) = obj.get(key) else { return false };
    if value.is_object() || value.is_array() {
        return false;
    }
    if json_bool_or_null(Some(value)) == Some(true) {
        return true;
    }
    content_or_null(Some(value)).as_deref() == Some("true") || json_int_or_null(Some(value)) == Some(1)
}

fn cover_pieces(raw: &str) -> Vec<String> {
    let text = raw.trim();
    if text.is_empty() {
        return Vec::new();
    }
    let found: Vec<String> = cover_url_re()
        .find_iter(text)
        .map(|m| m.as_str().to_string())
        .collect();
    if found.len() >= 2 {
        found
    } else {
        vec![text.to_string()]
    }
}

fn pictures(obj: &JMap) -> Vec<String> {
    let mut ordered: Vec<String> = Vec::new();
    let mut add = |raw: String| {
        for piece in cover_pieces(&raw) {
            if !piece.trim().is_empty() && !ordered.contains(&piece) {
                ordered.push(piece);
            }
        }
    };
    for key in ["vod_pic", "vod_pic_thumb", "vod_pic_slide", "vod_pic_screenshot"] {
        add(cms_scalar(obj, key));
    }
    add(cms_scalar(obj, "pic"));
    if let Some(items) = obj.get("pics").and_then(Value::as_array) {
        for element in items {
            add(scalar_opt(Some(element)));
        }
    }
    ordered
}

fn corner_marks(obj: &JMap) -> Vec<String> {
    let mut found: Vec<String> = Vec::new();
    let mut add = |raw: String| {
        let text = raw.trim().to_string();
        if !text.is_empty() && utf16_len(&text) <= 8 && !found.contains(&text) {
            found.push(text);
        }
    };
    for key in ["vod_badge", "badge", "mark", "corner"] {
        add(cms_scalar(obj, key));
    }
    for key in ["badges", "marks"] {
        if let Some(items) = obj.get(key).and_then(Value::as_array) {
            for element in items {
                add(scalar_opt(Some(element)));
            }
        }
    }
    if truth(obj, "isNew") || truth(obj, "new") {
        add("新片".into());
    }
    if truth(obj, "original") {
        add("原创".into());
    }
    if truth(obj, "hot") {
        add("热播".into());
    }
    found
}

fn cms_item(obj: &JMap, api: &str) -> CmsItem {
    let mut blurb = cms_scalar(obj, "vod_blurb");
    if blurb.trim().is_empty() {
        blurb = strip_html(&cms_scalar(obj, "vod_content"));
    }
    let pics: Vec<String> = pictures(obj)
        .into_iter()
        .map(|raw| cms_resolve_cover(api, &raw))
        .filter(|pic| !pic.trim().is_empty())
        .fold(Vec::new(), |mut acc, pic| {
            if !acc.contains(&pic) {
                acc.push(pic);
            }
            acc
        });
    let mut name = cms_scalar(obj, "vod_name");
    if name.trim().is_empty() {
        name = "未命名".into();
    }
    let mut score = cms_scalar(obj, "vod_score");
    if score.trim().is_empty() {
        score = cms_scalar(obj, "score");
    }
    let mut hits = cms_scalar(obj, "vod_hits");
    if hits.trim().is_empty() {
        hits = cms_scalar(obj, "hits");
    }
    let mut tag = cms_scalar(obj, "vod_tag");
    if tag.trim().is_empty() {
        tag = cms_scalar(obj, "tag");
    }
    CmsItem {
        vod_id: cms_scalar(obj, "vod_id"),
        name,
        pic: pics.first().cloned().unwrap_or_default(),
        blurb,
        type_name: cms_scalar(obj, "type_name"),
        year: cms_scalar(obj, "vod_year"),
        area: cms_scalar(obj, "vod_area"),
        remarks: cms_scalar(obj, "vod_remarks"),
        play_from: cms_scalar(obj, "vod_play_from"),
        play_url: cms_scalar(obj, "vod_play_url"),
        stream: String::new(),
        pics,
        score,
        hits,
        tag,
        marks: corner_marks(obj),
        slug: String::new(),
        duration: String::new(),
        kind: String::new(),
        series_id: String::new(),
        season: 0,
    }
}

fn int_code(root: &JMap) -> Option<i32> {
    for key in ["code", "status", "errcode", "error_code"] {
        let Some(value) = root.get(key) else { continue };
        if value.is_object() || value.is_array() {
            continue;
        }
        if json_bool_or_null(Some(value)).is_some() {
            continue;
        }
        if let Some(n) = json_int_or_null(Some(value)) {
            return Some(n);
        }
        if let Some(n) = json_long_or_null(Some(value)) {
            return Some(n as i32);
        }
        if let Some(content) = content_or_null(Some(value)) {
            if let Some(n) = kotlin_int_or_null(content.trim()) {
                return Some(n);
            }
        }
    }
    None
}

fn clean_reason(raw: &str) -> String {
    let mut text = strip_tags_re().replace_all(raw, " ").to_string();
    text = text
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"");
    text = url_space_re().replace_all(&text, " ").to_string();
    text = ws_re().replace_all(&text, " ").trim().to_string();
    take_utf16(&text, 40)
}

fn reject(root: &JMap, has_rows: bool) -> BizResult<()> {
    if has_rows {
        return Ok(());
    }
    let code = int_code(root);
    let failed = json_bool_or_null(root.get("ok")) == Some(false)
        || json_bool_or_null(root.get("success")) == Some(false)
        || code.map(|c| c != 1 && c != 200).unwrap_or(false);
    if !failed {
        return Ok(());
    }
    let mut msg: Option<String> = None;
    for key in ["msg", "message", "error"] {
        let reason = clean_reason(&cms_scalar(root, key));
        if !reason.trim().is_empty() {
            msg = Some(reason);
            break;
        }
    }
    let text = match msg {
        Some(msg) => msg,
        None => match code {
            Some(code) => format!("站点拒绝了这次请求（{}）。", code),
            None => "站点拒绝了这次请求。".into(),
        },
    };
    Err(BizError::cms_protocol(text))
}

fn html_title_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(r"(?is)<title[^>]*>(.*?)</title>")
            .build()
            .unwrap()
    })
}

fn html_h1_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(r"(?is)<h1[^>]*>(.*?)</h1>")
            .build()
            .unwrap()
    })
}

fn looks_like_page(body: &str) -> bool {
    let trimmed_start = body.trim_start();
    let start80 = take_utf16(trimmed_start, 80).to_lowercase();
    if start80.starts_with("<!doctype html")
        || start80.starts_with("<html")
        || start80.starts_with("<head")
        || start80.starts_with("<body")
    {
        return true;
    }
    if !trimmed_start.starts_with('<') {
        return false;
    }
    let head = take_utf16(trimmed_start, 800).to_lowercase();
    head.contains("<html")
        || head.contains("<head")
        || head.contains("<title")
        || head.contains("<body")
        || head.contains("<!doctype")
}

fn page_message(body: &str) -> String {
    let title = html_title_re()
        .captures(body)
        .and_then(|c| c.get(1))
        .map(|m| m.as_str().to_string())
        .unwrap_or_default();
    let heading = html_h1_re()
        .captures(body)
        .and_then(|c| c.get(1))
        .map(|m| m.as_str().to_string())
        .unwrap_or_default();
    let source = if title.trim().is_empty() { heading } else { title };
    let reason = clean_reason(&source);
    if reason.trim().is_empty() {
        "站点返回了网页，不是节目数据。".into()
    } else {
        format!("站点返回了网页：{}", reason)
    }
}

fn object_or_throw(text: &str) -> BizResult<JMap> {
    let body = text.strip_prefix('\u{FEFF}').unwrap_or(text).trim().to_string();
    if body.is_empty() {
        return Err(BizError::cms_not_json("响应是空的。"));
    }
    if looks_like_page(&body) {
        return Err(BizError::cms_html(page_message(&body)));
    }
    match serde_json::from_str::<Value>(&body) {
        Ok(Value::Object(map)) => Ok(map),
        Ok(_) => Err(BizError::cms_not_json("响应不是 JSON。")),
        Err(_) => Err(BizError::fallback("cms json parse (lenient Kotlin handles)")),
    }
}

fn cms_number(value: Option<&Value>) -> i32 {
    let Some(value) = value else { return 0 };
    if value.is_object() || value.is_array() {
        return 0;
    }
    if let Some(n) = json_int_or_null(Some(value)) {
        return n;
    }
    if let Some(n) = json_long_or_null(Some(value)) {
        return n as i32;
    }
    if let Some(content) = content_or_null(Some(value)) {
        if let Some(n) = kotlin_int_or_null(&content) {
            return n;
        }
    }
    0
}

fn number_field(root: &JMap, key: &str) -> i32 {
    cms_number(root.get(key))
}

pub fn categories(text: &str) -> BizResult<Vec<CmsCategory>> {
    let root = object_or_throw(text)?;
    let array = root.get("class").and_then(Value::as_array);
    reject(&root, array.map(|a| !a.is_empty()).unwrap_or(false))?;
    let Some(array) = array else { return Ok(Vec::new()) };
    let mut out = Vec::new();
    for (index, element) in array.iter().enumerate() {
        let Some(obj) = element.as_object() else { continue };
        let id = cms_scalar(obj, "type_id");
        if id.trim().is_empty() {
            continue;
        }
        let mut name = cms_scalar(obj, "type_name");
        if name.trim().is_empty() {
            name = format!("分类{}", index + 1);
        }
        out.push(CmsCategory { type_id: id, type_name: name });
    }
    Ok(out)
}

pub fn page(text: &str, api: &str) -> BizResult<CmsPage> {
    let root = object_or_throw(text)?;
    let list = root.get("list").and_then(Value::as_array);
    reject(&root, list.map(|a| !a.is_empty()).unwrap_or(false))?;
    let Some(list) = list else {
        return Err(BizError::cms_protocol("响应里没有 list。"));
    };
    let mut items = Vec::new();
    for element in list {
        if let Some(obj) = element.as_object() {
            if items.len() >= 20 {
                break;
            }
            items.push(cms_item(obj, api));
        }
    }
    Ok(CmsPage {
        items,
        page: number_field(&root, "page").max(1),
        page_count: number_field(&root, "pagecount").max(1),
        total: number_field(&root, "total"),
    })
}

pub fn detail(text: &str, api: &str, vod_id: &str) -> BizResult<CmsDetail> {
    let root = object_or_throw(text)?;
    let list = root.get("list").and_then(Value::as_array);
    reject(&root, list.map(|a| !a.is_empty()).unwrap_or(false))?;
    let Some(list) = list else {
        return Err(BizError::cms_protocol("响应里没有 list。"));
    };
    let mut matched: Option<&JMap> = None;
    for element in list {
        let Some(obj) = element.as_object() else { continue };
        if vod_id.trim().is_empty() || cms_scalar(obj, "vod_id") == vod_id {
            matched = Some(obj);
            break;
        }
    }
    let Some(matched) = matched else {
        return Err(BizError::cms_protocol("没有这部片子的详情。"));
    };
    let parsed = cms_item(matched, api);
    let lines = parse_play_lines(&parsed.play_from, &parsed.play_url);
    if lines.is_empty() {
        return Err(BizError::cms_no_playable(
            "没有可播地址。有的站只在单独的 detail 接口给地址，这里不会去解。",
        ));
    }
    let line_index = preferred_line(&lines).max(0);
    Ok(CmsDetail {
        item: parsed,
        lines,
        line_index,
        tags: Vec::new(),
        related: Vec::new(),
        body_images: Vec::new(),
        counts: CmsCounts::default(),
        finished: -1,
        total_episodes: 0,
        series_id: String::new(),
        season: 0,
        seasons: Vec::new(),
    })
}

// ---- PlayUrlParser + CmsContentSniffer pure parsing ----

fn snippet_path_and_query(url: &str) -> String {
    let trimmed = url.trim();
    let no_fragment = trimmed.split('#').next().unwrap_or("");
    let start = if let Some(scheme) = no_fragment.find("://") {
        match no_fragment[scheme + 3..].find('/') {
            Some(pos) => scheme + 3 + pos,
            None => no_fragment.len(),
        }
    } else {
        0
    };
    no_fragment[start..].to_string()
}

fn is_m3u8_url(url: &str) -> bool {
    let sample = snippet_path_and_query(url).to_lowercase();
    let path = sample.split('?').next().unwrap_or("");
    let marker = |value: &str, token: &str| -> bool {
        if value.trim().is_empty() {
            return false;
        }
        value.contains(&format!(".{}", token))
            || value.ends_with(token)
            || value.contains(&format!("={}", token))
            || value.contains(&format!("{}&", token))
    };
    if marker(path, "m3u8") {
        return true;
    }
    if marker(path, "mp4") {
        return false;
    }
    let query = sample.split_once('?').map(|(_, q)| q).unwrap_or("");
    marker(query, "m3u8")
}

fn playable_url(url: &str) -> bool {
    let lower = url.trim().to_lowercase();
    lower.starts_with("https://") || lower.starts_with("http://")
}

fn split_groups(raw: &str) -> Vec<String> {
    if raw.trim().is_empty() {
        return Vec::new();
    }
    raw.split("$$$").map(|s| s.to_string()).collect()
}

fn parse_play_episodes(group: &str) -> Vec<CmsEpisode> {
    if group.trim().is_empty() {
        return Vec::new();
    }
    let mut out = Vec::new();
    for (index, piece) in group.split('#').enumerate() {
        let raw = piece.trim();
        if raw.is_empty() {
            continue;
        }
        let (title, url) = match raw.find('$') {
            Some(dollar) => {
                let title_raw = raw[..dollar].trim();
                let title = if title_raw.trim().is_empty() {
                    format!("第{}集", index + 1)
                } else {
                    title_raw.to_string()
                };
                (title, raw[dollar + 1..].trim().to_string())
            }
            None => (format!("第{}集", index + 1), raw.to_string()),
        };
        if !playable_url(&url) {
            continue;
        }
        out.push(CmsEpisode { title, url, token: String::new() });
    }
    out
}

pub fn parse_play_lines(from: &str, urls: &str) -> Vec<CmsLine> {
    let names = split_groups(from);
    let groups = split_groups(urls);
    let count = names.len().max(groups.len());
    if count == 0 {
        return Vec::new();
    }
    let mut out = Vec::new();
    for index in 0..count {
        let group = groups.get(index).map(|s| s.as_str()).unwrap_or("");
        let episodes = parse_play_episodes(group);
        if episodes.is_empty() {
            continue;
        }
        let mut name = names
            .get(index)
            .map(|s| s.trim().to_string())
            .unwrap_or_default();
        if name.trim().is_empty() {
            name = format!("线路{}", index + 1);
        }
        out.push(CmsLine { name, episodes });
    }
    out
}

pub fn score_line(line: &CmsLine) -> i32 {
    let playable: Vec<&CmsEpisode> = line
        .episodes
        .iter()
        .filter(|e| playable_url(&e.url))
        .collect();
    if playable.is_empty() {
        return 0;
    }
    let mut score = 1;
    if playable.iter().any(|e| is_m3u8_url(&e.url) && e.url.trim().to_lowercase().starts_with("https://")) {
        score += 100;
    } else if playable.iter().any(|e| is_m3u8_url(&e.url)) {
        score += 80;
    }
    if playable.iter().any(|e| {
        e.url.trim().to_lowercase().starts_with("https://") && !is_m3u8_url(&e.url)
    }) {
        score += 10;
    }
    score
}

pub fn preferred_line(lines: &[CmsLine]) -> i32 {
    if lines.is_empty() {
        return -1;
    }
    let mut best_index = 0usize;
    let mut best_score = score_line(&lines[0]);
    for (index, line) in lines.iter().enumerate().skip(1) {
        let score = score_line(line);
        if score > best_score {
            best_score = score;
            best_index = index;
        }
    }
    best_index as i32
}

// keep parse_java_uri linked for future reuse without warnings
#[allow(dead_code)]
fn _keep_uri(raw: &str) -> bool {
    parse_java_uri(raw).is_ok()
}
