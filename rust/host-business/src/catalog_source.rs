use crate::catalog_models::{ResolvedSource, SourceDocument};
use crate::cms_urls::{cms_host, parse_java_uri};
use crate::error::{BizError, BizResult};
use crate::json_compat::{content_or_null, JMap};
use regex::{Regex, RegexBuilder};
use std::sync::OnceLock;

fn handle_pattern() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^[A-Za-z0-9_]{1,15}$").unwrap())
}

fn url_pattern() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(r#"https?://[^ \t\n\x0B\f\r"'<>\\]+"#)
            .case_insensitive(true)
            .build()
            .unwrap()
    })
}

fn x_post_pattern() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(
            r"https?://(?:www\.)?(?:mobile\.)?(?:x|twitter|fxtwitter|vxtwitter)\.com/([A-Za-z0-9_]{1,15})/status/[0-9]+",
        )
        .case_insensitive(true)
        .build()
        .unwrap()
    })
}

fn platform_of(kind: &str) -> &'static str {
    match kind {
        "X" => "x",
        "Telegram" => "telegram",
        "PikPak" => "pikpak",
        "MacCms" => "maccms",
        "Plugin" => "plugin",
        "Park" => "park",
        "Unsupported" => "unsupported",
        _ => "",
    }
}

fn make_source(kind: &str, handles: Vec<String>, message: &str) -> ResolvedSource {
    ResolvedSource {
        kind: kind.to_string(),
        handles,
        message: message.to_string(),
        platform: platform_of(kind).to_string(),
    }
}

fn kotlin_lines(text: &str) -> Vec<String> {
    crate::catalog_parsers::kotlin_lines(text)
}

fn first_nonblank_line(text: &str) -> String {
    kotlin_lines(text)
        .into_iter()
        .map(|line| line.trim().to_string())
        .find(|line| !line.is_empty())
        .unwrap_or_default()
}

pub fn encode_accounts(handles: &[String]) -> String {
    handles.join("\n")
}

pub fn decode_accounts(raw: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    for piece in raw.split(['\n', ',', ' ', '，']) {
        let trimmed = piece.trim();
        let cleaned = trimmed.strip_prefix('@').unwrap_or(trimmed);
        if !handle_pattern().is_match(cleaned) {
            continue;
        }
        let lower = cleaned.to_lowercase();
        if !out.iter().any(|h| h.to_lowercase() == lower) {
            out.push(cleaned.to_string());
        }
    }
    out
}

fn splitter_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[ \t\n\x0B\f\r,，]+").unwrap())
}

fn split_handles(raw: &str) -> Vec<String> {
    let splitter = splitter_re();
    let mut seen: std::collections::HashSet<String> = std::collections::HashSet::new();
    let mut found: Vec<String> = Vec::new();
    for piece in splitter.split(raw) {
        let trimmed = piece.trim();
        let cleaned = trimmed.strip_prefix('@').unwrap_or(trimmed);
        if !handle_pattern().is_match(cleaned) {
            continue;
        }
        let lower = cleaned.to_lowercase();
        if seen.insert(lower) {
            found.push(cleaned.to_string());
        }
    }
    found
}

pub fn configure(raw: &str) -> BizResult<ResolvedSource> {
    let handles = split_handles(raw);
    if handles.is_empty() {
        return Err(BizError::illegal_argument(
            "用户名不符合 X 账号格式。显示名不会被当成用户名。",
        ));
    }
    if handles.len() > 8 {
        return Err(BizError::illegal_argument("一次最多填写 8 个 X 用户名。"));
    }
    Ok(make_source("X", handles, ""))
}

pub fn label(platform: &str, handles: &[String]) -> String {
    if platform == "park" {
        return "来源 网站".into();
    }
    if platform == "plugin" {
        return "来源 插件".into();
    }
    if platform == "maccms" {
        let host = cms_host(handles.first().map(|s| s.as_str()).unwrap_or(""));
        return if host.trim().is_empty() {
            "来源 订阅".into()
        } else {
            format!("来源 订阅 {}", host)
        };
    }
    if platform == "unsupported" {
        return "不是 X 目录，无法更新".into();
    }
    if platform == "telegram" && !handles.is_empty() {
        return format!("来源 Telegram {}", handles[0]);
    }
    if platform == "pikpak" && !handles.is_empty() {
        return format!("来源 PikPak {}", handles[0]);
    }
    if platform == "pikpak" {
        return "来源 PikPak".into();
    }
    if platform == "x" && !handles.is_empty() {
        let shown = handles
            .iter()
            .take(3)
            .map(|h| format!("@{}", h))
            .collect::<Vec<_>>()
            .join(" ");
        let extra = if handles.len() > 3 {
            format!(" 等{}个", handles.len())
        } else {
            String::new()
        };
        return format!("来源 {}{}", shown, extra);
    }
    "未识别来源".into()
}

fn meta_object(raw_text: &str) -> Option<JMap> {
    if raw_text.trim().is_empty() || !raw_text.trim_start().starts_with('{') {
        return None;
    }
    let root = match serde_json::from_str::<serde_json::Value>(raw_text) {
        Ok(serde_json::Value::Object(map)) => map,
        _ => return None,
    };
    root.get("meta").and_then(serde_json::Value::as_object).cloned()
}

fn meta_field(raw_text: &str, key: &str) -> String {
    let Some(meta) = meta_object(raw_text) else { return String::new() };
    content_or_null(meta.get(key)).unwrap_or_default()
}

fn meta_handles(raw_text: &str) -> Vec<String> {
    let Some(meta) = meta_object(raw_text) else { return Vec::new() };
    let mut found = Vec::new();
    if let Some(value) = meta.get("account") {
        if !value.is_object() && !value.is_array() {
            if let Some(content) = content_or_null(Some(value)) {
                found.push(content);
            }
        }
    }
    match meta.get("accounts") {
        Some(serde_json::Value::Array(items)) => {
            for element in items {
                match element {
                    serde_json::Value::Object(obj) => {
                        if let Some(v) = obj.get("username") {
                            if !v.is_object() && !v.is_array() {
                                if let Some(content) = content_or_null(Some(v)) {
                                    found.push(content);
                                }
                            }
                        }
                    }
                    serde_json::Value::Array(_) => {}
                    _ => {
                        if let Some(content) = content_or_null(Some(element)) {
                            found.push(content);
                        }
                    }
                }
            }
        }
        Some(serde_json::Value::Object(obj)) => {
            for (key, value) in obj {
                found.push(key.clone());
                if let Some(user) = value.as_object().and_then(|m| m.get("username")) {
                    if !user.is_object() && !user.is_array() {
                        if let Some(content) = content_or_null(Some(user)) {
                            found.push(content);
                        }
                    }
                }
            }
        }
        _ => {}
    }
    found
}

fn strip_host_prefix(host: &str) -> String {
    let a = host.strip_prefix("www.").unwrap_or(host);
    a.strip_prefix("mobile.").unwrap_or(a).to_string()
}

enum UrlKind {
    XPost,
    XMedia,
    OtherMedia,
    OtherPage,
    Neutral,
}

fn classify_url(url: &str) -> UrlKind {
    let host = parse_java_uri(url)
        .ok()
        .and_then(|u| u.host)
        .map(|h| h.to_lowercase())
        .unwrap_or_default();
    if host.trim().is_empty() {
        return UrlKind::Neutral;
    }
    let bare = strip_host_prefix(&host);
    if bare == "t.co" {
        return UrlKind::Neutral;
    }
    if bare == "video.twimg.com" || bare == "pbs.twimg.com" {
        return UrlKind::XMedia;
    }
    if bare == "x.com" || bare == "twitter.com" || bare == "fxtwitter.com" || bare == "vxtwitter.com" {
        if x_post_pattern().is_match(url) {
            return UrlKind::XPost;
        }
        return UrlKind::Neutral;
    }
    if bare.ends_with("bilivideo.com") || bare.ends_with("hdslb.com") {
        return UrlKind::OtherMedia;
    }
    UrlKind::OtherPage
}

fn unsupported(sample: &str) -> ResolvedSource {
    let lower = sample.to_lowercase();
    let bili = lower.contains("bilibili")
        || lower.contains("bilivideo")
        || lower.contains("hdslb")
        || lower.contains("b23.tv");
    let message = if bili {
        "这份目录的地址来自哔哩哔哩，不是 X 账号。显示名不会被当成用户名，也不能用 X 更新。"
    } else {
        "这份目录的地址不是 X，不能用 X 更新。显示名不会被当成用户名。"
    };
    make_source("Unsupported", Vec::new(), message)
}

fn pikpak_source(document: &SourceDocument) -> Option<ResolvedSource> {
    let declared = meta_field(&document.raw_text, "source");
    let pikpak_posts = document.posts.iter().any(|post| {
        post.videos
            .iter()
            .any(|video| video.media_type.eq_ignore_ascii_case("pikpak"))
    });
    if declared != "pikpak" && !pikpak_posts {
        return None;
    }
    let mut account = meta_field(&document.raw_text, "account");
    if account.trim().is_empty() {
        account = document
            .posts
            .iter()
            .find(|p| !p.account.trim().is_empty())
            .map(|p| p.account.clone())
            .unwrap_or_default();
    }
    if account.trim().is_empty() {
        account = "pikpak".into();
    }
    Some(make_source("PikPak", vec![account], ""))
}

fn telegram_source(document: &SourceDocument) -> Option<ResolvedSource> {
    let declared = meta_field(&document.raw_text, "source");
    let telegram_posts = document.posts.iter().any(|post| {
        post.videos
            .iter()
            .any(|video| video.media_type.eq_ignore_ascii_case("telegram"))
    });
    if declared != "telegram" && !telegram_posts {
        return None;
    }
    let mut account = meta_field(&document.raw_text, "account");
    if account.trim().is_empty() {
        account = document
            .posts
            .iter()
            .find(|p| !p.account.trim().is_empty())
            .map(|p| p.account.clone())
            .unwrap_or_default();
    }
    if account.trim().is_empty() {
        account = "telegram".into();
    }
    Some(make_source("Telegram", vec![account], ""))
}

fn infer(document: &SourceDocument) -> ResolvedSource {
    if let Some(found) = pikpak_source(document) {
        return found;
    }
    if let Some(found) = telegram_source(document) {
        return found;
    }
    fn add_url(urls: &mut Vec<String>, url: &str) {
        if !url.is_empty() && !urls.iter().any(|u| u == url) {
            urls.push(url.to_string());
        }
    }
    let mut urls: Vec<String> = Vec::new();
    for mat in url_pattern().find_iter(&document.raw_text) {
        let value = mat.as_str().trim_end_matches(&['.', ',', ';'][..]).to_string();
        add_url(&mut urls, &value);
    }
    for post in &document.posts {
        if !post.post_url.trim().is_empty() {
            add_url(&mut urls, &post.post_url);
        }
        for video in &post.videos {
            if !video.mp4_url.trim().is_empty() {
                add_url(&mut urls, &video.mp4_url);
            }
            if !video.preview_image_url.trim().is_empty() {
                add_url(&mut urls, &video.preview_image_url);
            }
        }
    }
    let mut other_page = false;
    let mut other_media = false;
    let mut x_media = false;
    fn add_handle(handles: &mut Vec<(String, String)>, handle: &str) {
        let trimmed = handle.trim();
        let cleaned = trimmed.strip_prefix('@').unwrap_or(trimmed);
        if !handle_pattern().is_match(cleaned) {
            return;
        }
        let lower = cleaned.to_lowercase();
        if !handles.iter().any(|(k, _)| k == &lower) {
            handles.push((lower, cleaned.to_string()));
        }
    }
    let mut handles: Vec<(String, String)> = Vec::new();
    for url in &urls {
        match classify_url(url) {
            UrlKind::OtherPage => other_page = true,
            UrlKind::OtherMedia => other_media = true,
            UrlKind::XMedia => x_media = true,
            UrlKind::XPost => {
                if let Some(captures) = x_post_pattern().captures(url) {
                    if let Some(m) = captures.get(1) {
                        add_handle(&mut handles, m.as_str());
                    }
                }
            }
            UrlKind::Neutral => {}
        }
    }
    let sample = urls.join(" ");
    if other_media && !x_media {
        return unsupported(&sample);
    }
    if (other_media || other_page) && !x_media && handles.is_empty() {
        return unsupported(&sample);
    }
    if other_media || other_page {
        return make_source(
            "NeedsConfig",
            Vec::new(),
            "这份目录里既有 X 又有其它网站的地址，不能猜账号。显示名不会被当成用户名。",
        );
    }
    for handle in meta_handles(&document.raw_text) {
        add_handle(&mut handles, &handle);
    }
    if handles.is_empty() {
        for post in &document.posts {
            add_handle(&mut handles, &post.account);
        }
    }
    if handles.is_empty() {
        return make_source(
            "NeedsConfig",
            Vec::new(),
            "看不出这份目录对应哪个 X 账号。显示名不会被当成用户名。如果它来自 X，请填写用户名。",
        );
    }
    make_source(
        "X",
        handles.into_iter().map(|(_, original)| original).collect(),
        "",
    )
}

fn stored_source(platform: &str, accounts: &str) -> Option<ResolvedSource> {
    let handles = decode_accounts(accounts);
    if platform == "park" {
        let key = first_nonblank_line(accounts);
        if key.is_empty() {
            return None;
        }
        return Some(make_source("Park", vec![key], "网站源随应用更新，打开站点即可。"));
    }
    if platform == "plugin" {
        let id = first_nonblank_line(accounts);
        if id.is_empty() {
            return None;
        }
        return Some(make_source("Plugin", vec![id], "插件请在卡片上检查更新"));
    }
    if platform == "maccms" {
        let api = first_nonblank_line(accounts);
        if api.is_empty() {
            return None;
        }
        return Some(make_source(
            "MacCms",
            vec![api],
            "订阅源请在卡内刷新分类，或重新导入清单",
        ));
    }
    if platform == "x" && !handles.is_empty() {
        return Some(make_source("X", handles, ""));
    }
    if platform == "telegram" && !accounts.trim().is_empty() {
        return Some(make_source("Telegram", vec![accounts.trim().to_string()], ""));
    }
    if platform == "pikpak" && !accounts.trim().is_empty() {
        let account = first_nonblank_line(accounts);
        if account.is_empty() {
            return None;
        }
        return Some(make_source("PikPak", vec![account], ""));
    }
    None
}

pub fn resolve(document: &SourceDocument, prefer_stored: bool) -> ResolvedSource {
    let stored = stored_source(&document.stored_platform, &document.stored_accounts);
    if prefer_stored {
        if let Some(stored) = &stored {
            return stored.clone();
        }
    }
    let inferred = infer(document);
    if !prefer_stored && inferred.kind != "NeedsConfig" {
        return inferred;
    }
    if let Some(stored) = stored {
        if matches!(stored.kind.as_str(), "X" | "Telegram" | "PikPak" | "MacCms" | "Plugin" | "Park") {
            return stored;
        }
    }
    if prefer_stored && document.stored_platform == "unsupported" {
        return unsupported(&document.raw_text);
    }
    inferred
}

pub fn resolve_from_payload(payload: &serde_json::Value) -> BizResult<ResolvedSource> {
    let document: SourceDocument =
        serde_json::from_value(payload.get("document").cloned().unwrap_or(serde_json::Value::Null))
            .map_err(|e| BizError::native(format!("source document payload: {}", e)))?;
    let prefer_stored = payload
        .get("preferStored")
        .and_then(serde_json::Value::as_bool)
        .unwrap_or(false);
    Ok(resolve(&document, prefer_stored))
}
