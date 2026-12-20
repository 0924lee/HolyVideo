use std::sync::OnceLock;

use regex::Regex;
use url::Url;

use crate::error::XCollectError;

/// 对照 Android `XHandles`：把「从 X 生成」的输入变成单个 screen name。
pub struct XHandles;

impl XHandles {
    pub fn normalize(raw: &str) -> Result<String, XCollectError> {
        let text = raw.trim();
        if text.is_empty() {
            return Err(XCollectError::new("请填写用户名或主页链接。"));
        }
        if !looks_like_link(text) {
            return screen_name(text);
        }
        profile_name(text)
    }

    /// 用户 id 可以为空；否则必须全是数字。
    pub fn user_id(raw: &str) -> Result<String, XCollectError> {
        let text = raw.trim();
        if text.is_empty() {
            return Ok(String::new());
        }
        if !text.chars().all(|c| c.is_ascii_digit()) {
            return Err(XCollectError::new("用户 id 必须是数字。"));
        }
        Ok(text.to_string())
    }
}

fn screen_name_pattern() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^[A-Za-z0-9_]{1,15}$").expect("screen name regex"))
}

fn screen_name(raw: &str) -> Result<String, XCollectError> {
    let handle = raw.strip_prefix('@').unwrap_or(raw);
    if handle.starts_with('@') || !screen_name_pattern().is_match(handle) {
        return Err(XCollectError::new("用户名不符合 X 账号格式。"));
    }
    Ok(handle.to_string())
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

const HOSTS: &[&str] = &[
    "x.com",
    "www.x.com",
    "mobile.x.com",
    "twitter.com",
    "www.twitter.com",
    "mobile.twitter.com",
];

const RESERVED: &[&str] = &[
    "about",
    "accessibility",
    "account",
    "ads",
    "announcements",
    "api",
    "articles",
    "blog",
    "bookmarks",
    "brand",
    "branding",
    "business",
    "careers",
    "communities",
    "compose",
    "cookies",
    "creator",
    "creators",
    "display",
    "download",
    "embed",
    "explore",
    "favicon",
    "favicon.ico",
    "flow",
    "followers",
    "following",
    "forms",
    "graphql",
    "hashtag",
    "help",
    "home",
    "i",
    "intent",
    "jobs",
    "keyboard_shortcuts",
    "legal",
    "lists",
    "live",
    "login",
    "logout",
    "manifest",
    "media",
    "messages",
    "moments",
    "more",
    "notifications",
    "oauth",
    "oembed",
    "onboarding",
    "photo",
    "photos",
    "premium",
    "privacy",
    "professionals",
    "robots",
    "rules",
    "safety",
    "search",
    "serviceworker",
    "session",
    "settings",
    "share",
    "signin",
    "signout",
    "signup",
    "spaces",
    "start",
    "status",
    "subscribe",
    "subscriptions",
    "sw",
    "tools",
    "topics",
    "tos",
    "verified",
    "video",
    "videos",
    "welcome",
    "who_to_follow",
    "widget",
    "widgets",
];

const NOT_PROFILE: &str = "这不是 X 主页链接。可以填用户名、@用户名，或 x.com/用户名。";

fn profile_name(raw: &str) -> Result<String, XCollectError> {
    let with_scheme = if raw.contains("://") {
        raw.to_string()
    } else {
        format!("https://{}", raw)
    };
    let uri = Url::parse(&with_scheme).map_err(|_| XCollectError::new(NOT_PROFILE))?;
    let scheme = uri.scheme().to_lowercase();
    if scheme != "http" && scheme != "https" {
        return Err(XCollectError::new(NOT_PROFILE));
    }
    if !uri.username().is_empty() || uri.password().is_some() {
        return Err(XCollectError::new(NOT_PROFILE));
    }
    let host = uri.host_str().map(|h| h.to_lowercase()).unwrap_or_default();
    if !HOSTS.contains(&host.as_str()) {
        return Err(XCollectError::new(NOT_PROFILE));
    }
    if let Some(port) = uri.port() {
        if port != 80 && port != 443 {
            return Err(XCollectError::new(NOT_PROFILE));
        }
    }
    let segments: Vec<&str> = uri
        .path()
        .split('/')
        .filter(|segment| !segment.is_empty())
        .collect();
    if segments.is_empty() {
        return Err(XCollectError::new(
            "这不是博主主页。请带上用户名，例如 x.com/用户名。",
        ));
    }
    if segments.len() != 1 {
        return Err(XCollectError::new(
            "这是帖子或其它页面，不是博主主页。请填主页链接或用户名。",
        ));
    }
    let name = segments[0];
    if RESERVED.contains(&name.to_lowercase().as_str()) {
        return Err(XCollectError::new("这是 X 的功能页，不是博主主页。"));
    }
    if !screen_name_pattern().is_match(name) {
        return Err(XCollectError::new("用户名不符合 X 账号格式。"));
    }
    Ok(name.to_string())
}
