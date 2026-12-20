use std::collections::BTreeMap;
use std::sync::OnceLock;

use chrono::{DateTime, Utc};
use regex::Regex;
use serde_json::{Map, Value};

use crate::endpoints::{merged_features, XEndpoints, FEATURES, USER_FEATURES};
use crate::error::XCollectError;
use crate::handles::XHandles;
use crate::session::{XSession, XTransport};
use crate::timeline::{long_number, str_of, XRawPost, XTimeline};
use crate::writer::{XCatalogDraft, XCatalogWriter};

pub const MAX_PAGES: usize = 80;

#[derive(Debug, Clone)]
pub struct XCollectRequest {
    pub handle: String,
    pub user_id: String,
    pub session: XSession,
    pub include_retweets: bool,
    pub skip_replies: bool,
    pub limit: usize,
    pub keep_foreign_videos: bool,
}

impl XCollectRequest {
    pub fn new(handle: impl Into<String>, session: XSession) -> Self {
        Self {
            handle: handle.into(),
            user_id: String::new(),
            session,
            include_retweets: false,
            skip_replies: false,
            limit: 0,
            keep_foreign_videos: false,
        }
    }
}

#[derive(Debug, Clone)]
pub struct XCollectOutcome {
    pub account: String,
    pub owner_id: String,
    pub json: String,
    pub markdown: String,
    pub kept: usize,
    pub skipped_retweets: usize,
    pub skipped_replies: usize,
    pub skipped_no_video: usize,
    pub skipped_foreign: usize,
    pub skipped_safety: usize,
    pub safety_ids: Vec<String>,
    pub warnings: Vec<String>,
    pub complete: bool,
}

impl XCollectOutcome {
    pub fn summary(&self) -> String {
        let parts = [
            format!("保留 {} 条", self.kept),
            format!("跳过转帖 {}", self.skipped_retweets),
            format!("回复 {}", self.skipped_replies),
            format!("无视频 {}", self.skipped_no_video),
            format!("非原创 {}", self.skipped_foreign),
            format!("安全过滤 {}", self.skipped_safety),
        ];
        let head = format!("{}。", parts.join("，"));
        let ids = if self.safety_ids.is_empty() {
            String::new()
        } else {
            let shown: Vec<&str> = self
                .safety_ids
                .iter()
                .take(20)
                .map(String::as_str)
                .collect();
            let extra = if self.safety_ids.len() > 20 { " …" } else { "" };
            format!(
                "\n安全过滤的帖子 id（不含正文）：{}{}",
                shown.join(", "),
                extra
            )
        };
        let notes = self.warnings.join("\n");
        [format!("{}{}", head, ids), notes]
            .into_iter()
            .filter(|line| !line.trim().is_empty())
            .collect::<Vec<_>>()
            .join("\n")
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum TimelineStop {
    TimelineEnded,
    RequestLimit,
    RateLimited,
    PageCap,
}

/// 对照 Android `XCollector`：通过 cookie 读取公开 X 账号的媒体时间线。
pub struct XCollector<T: XTransport> {
    transport: T,
    now: Box<dyn Fn() -> DateTime<Utc>>,
}

impl<T: XTransport> XCollector<T> {
    pub fn new(transport: T) -> Self {
        Self {
            transport,
            now: Box::new(Utc::now),
        }
    }

    pub fn with_clock(
        transport: T,
        now: impl Fn() -> DateTime<Utc> + 'static,
    ) -> Self {
        Self {
            transport,
            now: Box::new(now),
        }
    }

    pub fn collect(&self, request: &XCollectRequest) -> Result<XCollectOutcome, XCollectError> {
        self.collect_with(request, &|| true, &|_| {})
    }

    pub fn collect_with(
        &self,
        request: &XCollectRequest,
        should_continue: &dyn Fn() -> bool,
        on_progress: &dyn Fn(&str),
    ) -> Result<XCollectOutcome, XCollectError> {
        if !should_continue() {
            return Err(XCollectError::cancelled());
        }
        let handle = XHandles::normalize(&request.handle)?;
        let user_id = XHandles::user_id(&request.user_id)?;
        request.session.validate()?;
        on_progress("正在确认账号");
        let profile = if !user_id.is_empty() {
            self.lookup_by_id(&request.session, &user_id)?
        } else {
            self.lookup_by_handle(&request.session, &handle)?
        };
        if profile.protected_account {
            return Err(XCollectError::new(format!(
                "@{} 不是公开账号，不采集。",
                profile.screen_name
            )));
        }
        if !handle.is_empty() && !profile.screen_name.eq_ignore_ascii_case(&handle) {
            return Err(XCollectError::new(format!(
                "用户 id 对应的是 @{}，和输入的 @{} 不一致。",
                profile.screen_name, handle
            )));
        }
        let account = profile.screen_name.clone();
        let mut warnings = Vec::new();
        let mut raw: Vec<XRawPost> = Vec::new();
        let mut cursor: Option<String> = None;
        let mut previous_cursor: Option<String> = None;
        let mut empty_pages = 0usize;
        let mut page_number = 0usize;
        let mut stop = TimelineStop::PageCap;

        while page_number < MAX_PAGES {
            if !should_continue() {
                return Err(XCollectError::cancelled());
            }
            if request.limit > 0
                && raw.iter().filter(|post| !post.videos.is_empty()).count() >= request.limit
            {
                stop = TimelineStop::RequestLimit;
                break;
            }
            page_number += 1;
            on_progress(&format!("正在读取第 {} 页", page_number));
            let body = match self.fetch(&request.session, &|extras| {
                let variables = media_variables(&profile.id, cursor.as_deref());
                let features = merged_features(extras, &[FEATURES]);
                let mut toggles = Map::new();
                toggles.insert("withArticlePlainText".to_string(), Value::Bool(false));
                XEndpoints::url(
                    XEndpoints::USER_MEDIA,
                    &Value::Object(variables),
                    &features,
                    Some(&Value::Object(toggles)),
                )
            }) {
                Ok(body) => body,
                Err(error) => {
                    if !raw.is_empty() && error.message.contains("限流") {
                        warnings.push(error.message.clone());
                        stop = TimelineStop::RateLimited;
                        break;
                    }
                    return Err(error);
                }
            };
            let page = XTimeline::page(&body);
            if page.posts.is_empty() {
                empty_pages += 1;
                if page.cursor.as_deref().map(str::is_empty).unwrap_or(true) || empty_pages >= 3 {
                    stop = TimelineStop::TimelineEnded;
                    break;
                }
            } else {
                empty_pages = 0;
                raw.extend(page.posts);
            }
            let next = page.cursor.clone();
            if next.as_deref().map(str::is_empty).unwrap_or(true)
                || next == previous_cursor
                || next == cursor
            {
                stop = TimelineStop::TimelineEnded;
                break;
            }
            previous_cursor = cursor;
            cursor = next;
        }
        if stop == TimelineStop::PageCap {
            warnings.push(
                "已到本机读取上限。X 的时间线还会分页，部分接口大约到 3200 条就停。".to_string(),
            );
        }
        let limited = limit_posts(raw, request.limit);
        let draft = XCatalogWriter::build(
            &limited,
            &account,
            &profile.id,
            (self.now)(),
            request.include_retweets,
            request.skip_replies,
            request.keep_foreign_videos,
            400,
        );
        warnings.push(
            "video.twimg.com / pbs.twimg.com 直链会过期或返回 403，需要时再生成一次。x.com 帖子链接可以长期打开。"
                .to_string(),
        );
        Ok(outcome_from_draft(account, profile.id, draft, warnings, stop))
    }

    fn lookup_by_handle(
        &self,
        session: &XSession,
        handle: &str,
    ) -> Result<crate::timeline::XUserProfile, XCollectError> {
        let body = self.fetch(session, &|extras| {
            let mut variables = Map::new();
            variables.insert("screen_name".to_string(), Value::String(handle.to_string()));
            variables.insert(
                "withSafetyModeUserFields".to_string(),
                Value::Bool(true),
            );
            let features = merged_features(extras, &[FEATURES, USER_FEATURES]);
            XEndpoints::url(
                XEndpoints::USER_BY_SCREEN_NAME,
                &Value::Object(variables),
                &features,
                None,
            )
        })?;
        XTimeline::user(&body).ok_or_else(|| {
            XCollectError::new("找不到这个账号。cookie 可能无效，或账号不存在。")
        })
    }

    fn lookup_by_id(
        &self,
        session: &XSession,
        user_id: &str,
    ) -> Result<crate::timeline::XUserProfile, XCollectError> {
        let body = self.fetch(session, &|extras| {
            let mut variables = Map::new();
            variables.insert("userId".to_string(), Value::String(user_id.to_string()));
            variables.insert(
                "withSafetyModeUserFields".to_string(),
                Value::Bool(true),
            );
            let features = merged_features(extras, &[FEATURES, USER_FEATURES]);
            XEndpoints::url(
                XEndpoints::USER_BY_REST_ID,
                &Value::Object(variables),
                &features,
                None,
            )
        })?;
        XTimeline::user(&body).ok_or_else(|| {
            XCollectError::new("找不到这个账号。cookie 可能无效，或账号不存在。")
        })
    }

    fn fetch(
        &self,
        session: &XSession,
        url_for: &dyn Fn(&BTreeMap<String, bool>) -> String,
    ) -> Result<Value, XCollectError> {
        let mut extras: BTreeMap<String, bool> = BTreeMap::new();
        let mut healed = false;
        loop {
            let result = self.transport.get(&url_for(&extras), &headers(session))?;
            let code = result.code;
            if code == 429 {
                return Err(XCollectError::new(
                    "X 限流了。已拿到的帖子会保存。过一会儿可以再生成一次。",
                ));
            }
            if code == 401 || code == 403 || (300..400).contains(&code) {
                return Err(XCollectError::login_invalid(
                    "登录已失效。请再贴一次新的 cookie。",
                ));
            }
            if code == 404 {
                return Err(XCollectError::new(
                    "X 的时间线接口变了，这一版读不到。可以改用电脑上的 tools/x-catalog。",
                ));
            }
            if !(200..300).contains(&code) {
                return Err(XCollectError::new(format!("X 返回 {}。", code)));
            }
            let body = parse_body(&result.body)?;
            let missing = missing_features(&body);
            if !healed && !missing.is_empty() && body.get("data").map(Value::is_null).unwrap_or(true)
            {
                healed = true;
                for feature in missing {
                    extras.insert(feature, true);
                }
                continue;
            }
            let codes = error_codes(&body);
            let error_text = error_text(&body);
            let no_data = match body.get("data") {
                None | Some(Value::Null) => true,
                Some(_) => false,
            };
            if no_data && (!codes.is_empty() || !error_text.is_empty()) {
                if codes.contains(&88) || codes.contains(&429) {
                    return Err(XCollectError::new(
                        "X 限流了。已拿到的帖子会保存。过一会儿可以再生成一次。",
                    ));
                }
                if codes
                    .iter()
                    .any(|code| matches!(code, 32 | 63 | 215 | 401))
                {
                    return Err(XCollectError::login_invalid(
                        "登录已失效。请再贴一次新的 cookie。",
                    ));
                }
                return Err(XCollectError::new(
                    "X 没有返回时间线。可以稍后重试，或改用电脑上的 tools/x-catalog。",
                ));
            }
            return Ok(body);
        }
    }
}

fn outcome_from_draft(
    account: String,
    owner_id: String,
    draft: XCatalogDraft,
    warnings: Vec<String>,
    stop: TimelineStop,
) -> XCollectOutcome {
    XCollectOutcome {
        account,
        owner_id,
        json: draft.json,
        markdown: draft.markdown,
        kept: draft.kept,
        skipped_retweets: draft.skipped_retweets,
        skipped_replies: draft.skipped_replies,
        skipped_no_video: draft.skipped_no_video,
        skipped_foreign: draft.skipped_foreign,
        skipped_safety: draft.skipped_safety,
        safety_ids: draft.safety_ids,
        warnings,
        complete: matches!(stop, TimelineStop::TimelineEnded | TimelineStop::RequestLimit),
    }
}

fn media_variables(user_id: &str, cursor: Option<&str>) -> Map<String, Value> {
    let mut variables = Map::new();
    variables.insert("userId".to_string(), Value::String(user_id.to_string()));
    variables.insert("count".to_string(), Value::from(40));
    variables.insert(
        "includePromotedContent".to_string(),
        Value::Bool(false),
    );
    variables.insert(
        "withClientEventToken".to_string(),
        Value::Bool(false),
    );
    variables.insert("withBirdwatchNotes".to_string(), Value::Bool(false));
    variables.insert("withVoice".to_string(), Value::Bool(true));
    variables.insert("withV2Timeline".to_string(), Value::Bool(true));
    if let Some(cursor) = cursor {
        if !cursor.is_empty() {
            variables.insert("cursor".to_string(), Value::String(cursor.to_string()));
        }
    }
    variables
}

fn headers(session: &XSession) -> std::collections::HashMap<String, String> {
    let mut headers = std::collections::HashMap::new();
    headers.insert("authorization".to_string(), XEndpoints::BEARER.to_string());
    headers.insert("x-csrf-token".to_string(), session.ct0.clone());
    headers.insert("x-twitter-auth-type".to_string(), "OAuth2Session".to_string());
    headers.insert("x-twitter-active-user".to_string(), "yes".to_string());
    headers.insert("x-twitter-client-language".to_string(), "zh-cn".to_string());
    headers.insert("accept".to_string(), "application/json".to_string());
    headers.insert("user-agent".to_string(), XEndpoints::USER_AGENT.to_string());
    headers.insert("referer".to_string(), "https://x.com/".to_string());
    headers.insert("cookie".to_string(), session.cookie_header());
    headers
}

fn limit_posts(raw: Vec<XRawPost>, limit: usize) -> Vec<XRawPost> {
    if limit == 0 {
        return raw;
    }
    let mut kept = Vec::new();
    let mut videos = 0usize;
    for post in raw {
        let count_video = !post.videos.is_empty();
        kept.push(post);
        if count_video {
            videos += 1;
        }
        if videos >= limit {
            break;
        }
    }
    kept
}

fn parse_body(text: &str) -> Result<Value, XCollectError> {
    if text.trim().is_empty() {
        return Err(XCollectError::new("X 返回了空内容。"));
    }
    let value: Value = serde_json::from_str(text)
        .map_err(|_| XCollectError::new("X 返回的内容无法解析。"))?;
    if !value.is_object() {
        return Err(XCollectError::new("X 返回的内容无法解析。"));
    }
    Ok(value)
}

fn missing_feature_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r#"features cannot be null: ([^"]+)"#).expect("missing feature regex")
    })
}

fn missing_features(body: &Value) -> Vec<String> {
    let text = error_text(body);
    let Some(captures) = missing_feature_regex().captures(&text) else {
        return Vec::new();
    };
    captures
        .get(1)
        .map(|m| {
            m.as_str()
                .split(',')
                .map(|part| part.trim().to_string())
                .filter(|part| !part.is_empty())
                .collect()
        })
        .unwrap_or_default()
}

fn error_codes(body: &Value) -> Vec<i64> {
    let Some(errors) = body.get("errors").and_then(Value::as_array) else {
        return Vec::new();
    };
    let mut codes = Vec::new();
    for error in errors {
        if let Some(obj) = error.as_object() {
            let code = long_number(obj, "code");
            if code != 0 {
                codes.push(code);
            }
        }
    }
    codes
}

fn error_text(body: &Value) -> String {
    let Some(errors) = body.get("errors").and_then(Value::as_array) else {
        return String::new();
    };
    let parts: Vec<String> = errors
        .iter()
        .filter_map(Value::as_object)
        .map(|obj| str_of(obj, "message"))
        .filter(|text| !text.is_empty())
        .collect();
    parts.join(" ")
}

