use crate::cms_urls::parse_java_uri;
use crate::error::{BizError, BizResult};
use regex::Regex;
use std::sync::OnceLock;

const NOT_PROFILE: &str = "这不是 X 主页链接。可以填用户名、@用户名，或 x.com/用户名。";

fn screen_name_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^[A-Za-z0-9_]{1,15}$").unwrap())
}

fn reserved() -> &'static [&'static str] {
    &[
        "about", "accessibility", "account", "ads", "announcements", "api", "articles", "blog",
        "bookmarks", "brand", "branding", "business", "careers", "communities", "compose",
        "cookies", "creator", "creators", "display", "download", "embed", "explore", "favicon",
        "favicon.ico", "flow", "followers", "following", "forms", "graphql", "hashtag", "help",
        "home", "i", "intent", "jobs", "keyboard_shortcuts", "legal", "lists", "live", "login",
        "logout", "manifest", "media", "messages", "moments", "more", "notifications", "oauth",
        "oembed", "onboarding", "photo", "photos", "premium", "privacy", "professionals",
        "robots", "rules", "safety", "search", "serviceworker", "session", "settings", "share",
        "signin", "signout", "signup", "spaces", "start", "status", "subscribe", "subscriptions",
        "sw", "tools", "topics", "tos", "verified", "video", "videos", "welcome", "who_to_follow",
        "widget", "widgets",
    ]
}

fn looks_like_link(text: &str) -> bool {
    let lower = text.to_lowercase();
    if lower.contains("://") || lower.starts_with("www.") {
        return true;
    }
    lower.starts_with("x.com/")
        || lower.starts_with("twitter.com/")
        || lower.starts_with("mobile.x.com/")
        || lower.starts_with("mobile.twitter.com/")
}

fn screen_name(raw: &str) -> BizResult<String> {
    let handle = raw.strip_prefix('@').unwrap_or(raw);
    if handle.starts_with('@') || !screen_name_re().is_match(handle) {
        return Err(BizError::x_collect("用户名不符合 X 账号格式。"));
    }
    Ok(handle.to_string())
}

fn profile_name(raw: &str) -> BizResult<String> {
    let with_scheme = if raw.contains("://") {
        raw.to_string()
    } else {
        format!("https://{}", raw)
    };
    let uri = parse_java_uri(&with_scheme).map_err(|_| BizError::x_collect(NOT_PROFILE))?;
    let scheme = uri.scheme.clone().unwrap_or_default().to_lowercase();
    if scheme != "http" && scheme != "https" {
        return Err(BizError::x_collect(NOT_PROFILE));
    }
    if let Some(ui) = &uri.user_info {
        if !ui.trim().is_empty() {
            return Err(BizError::x_collect(NOT_PROFILE));
        }
    }
    let host = uri.host.clone().map(|h| h.to_lowercase()).ok_or_else(|| BizError::x_collect(NOT_PROFILE))?;
    let hosts = [
        "x.com",
        "www.x.com",
        "mobile.x.com",
        "twitter.com",
        "www.twitter.com",
        "mobile.twitter.com",
    ];
    if !hosts.contains(&host.as_str()) {
        return Err(BizError::x_collect(NOT_PROFILE));
    }
    if uri.port != -1 && uri.port != 80 && uri.port != 443 {
        return Err(BizError::x_collect(NOT_PROFILE));
    }
    let segments: Vec<&str> = uri.raw_path.split('/').filter(|s| !s.is_empty()).collect();
    if segments.is_empty() {
        return Err(BizError::x_collect(
            "这不是博主主页。请带上用户名，例如 x.com/用户名。",
        ));
    }
    if segments.len() != 1 {
        return Err(BizError::x_collect(
            "这是帖子或其它页面，不是博主主页。请填主页链接或用户名。",
        ));
    }
    let name = segments[0];
    if reserved().contains(&name.to_lowercase().as_str()) {
        return Err(BizError::x_collect("这是 X 的功能页，不是博主主页。"));
    }
    if !screen_name_re().is_match(name) {
        return Err(BizError::x_collect("用户名不符合 X 账号格式。"));
    }
    Ok(name.to_string())
}

pub fn normalize(raw: &str) -> BizResult<String> {
    let text = raw.trim();
    if text.is_empty() {
        return Err(BizError::x_collect("请填写用户名或主页链接。"));
    }
    if !looks_like_link(text) {
        return screen_name(text);
    }
    profile_name(text)
}

pub fn user_id(raw: &str) -> BizResult<String> {
    let text = raw.trim();
    if text.is_empty() {
        return Ok(String::new());
    }
    if text.chars().any(|c| !c.is_ascii_digit()) {
        return Err(BizError::x_collect("用户 id 必须是数字。"));
    }
    Ok(text.to_string())
}
