use std::sync::OnceLock;

use chrono::{FixedOffset, TimeZone};
use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TelegramVideoMessage {
    pub chat_id: i64,
    pub message_id: i64,
    pub date_unix: i64,
    pub caption: String,
    pub width: i32,
    pub height: i32,
    pub duration_sec: i32,
    pub mime: String,
    pub album_id: i64,
    pub protected_content: bool,
    pub username: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct TelegramTarget {
    pub username: String,
    pub invite: String,
    pub chat_id: i64,
}

impl TelegramTarget {
    pub fn needs_explicit_join(&self) -> bool {
        !self.invite.is_empty()
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct TelegramChatChoice {
    pub chat_id: i64,
    pub title: String,
    pub username: String,
}

fn regex(pattern: &'static str) -> &'static Regex {
    static PATTERNS: OnceLock<std::sync::Mutex<std::collections::HashMap<&'static str, &'static Regex>>> =
        OnceLock::new();
    let mutex = PATTERNS.get_or_init(|| std::sync::Mutex::new(std::collections::HashMap::new()));
    let mut guard = mutex.lock().expect("regex cache");
    if let Some(found) = guard.get(pattern) {
        return found;
    }
    let compiled = Box::leak(Box::new(Regex::new(pattern).expect("builtin regex")));
    guard.insert(pattern, compiled);
    compiled
}

pub struct TelegramLinks;

impl TelegramLinks {
    pub fn parse_target(raw: &str) -> Option<TelegramTarget> {
        let text = raw.trim();
        if text.is_empty() {
            return None;
        }
        if let Ok(id) = text.parse::<i64>() {
            if id != 0 {
                return Some(TelegramTarget {
                    chat_id: id,
                    ..Default::default()
                });
            }
        }
        if let Some(captures) = regex(r"(?i)(?:https?://)?t\.me/(?:\+|joinchat/)([A-Za-z0-9_-]+)")
            .captures(text)
        {
            return Some(TelegramTarget {
                invite: captures.get(1)?.as_str().to_string(),
                ..Default::default()
            });
        }
        if let Some(captures) =
            regex(r"(?i)(?:https?://)?t\.me/c/(\d+)/(\d+)").captures(text)
        {
            let internal = captures.get(1)?.as_str().parse::<i64>().ok()?;
            return Some(TelegramTarget {
                chat_id: -(1_000_000_000_000_i64 + internal),
                ..Default::default()
            });
        }
        if let Some(captures) =
            regex(r"(?i)(?:https?://)?t\.me/([A-Za-z0-9_]{4,})/(\d+)").captures(text)
        {
            return Some(TelegramTarget {
                username: captures.get(1)?.as_str().to_string(),
                ..Default::default()
            });
        }
        if let Some(captures) =
            regex(r"(?i)(?:https?://)?(?:t\.me|telegram\.me)/([A-Za-z0-9_]{4,})/?$")
                .captures(text)
        {
            return Some(TelegramTarget {
                username: captures.get(1)?.as_str().to_string(),
                ..Default::default()
            });
        }
        let at = text.strip_prefix('@').unwrap_or(text).trim();
        if regex(r"^[A-Za-z0-9_]{4,}$").is_match(at) {
            return Some(TelegramTarget {
                username: at.to_string(),
                ..Default::default()
            });
        }
        None
    }

    pub fn watch(username: &str, chat_id: i64, message_id: i64) -> String {
        let name = username.trim().trim_start_matches('@');
        if !name.is_empty() && !name.chars().all(|c| c.is_ascii_digit()) {
            return format!("https://t.me/{}/{}", name, message_id);
        }
        let internal = if chat_id <= -1_000_000_000_000 {
            (-chat_id - 1_000_000_000_000).to_string()
        } else if chat_id < 0 {
            (-chat_id).to_string()
        } else {
            chat_id.to_string()
        };
        format!("https://t.me/c/{}/{}", internal, message_id)
    }

    pub fn account_label(username: &str, title: &str, chat_id: i64) -> String {
        let name = username.trim().trim_start_matches('@');
        if !name.is_empty() {
            return format!("@{}", name);
        }
        if !title.is_empty() {
            return title.to_string();
        }
        chat_id.to_string()
    }
}

pub struct TelegramRef;

impl TelegramRef {
    pub fn media_key(chat_id: i64, message_id: i64) -> String {
        format!("{}:{}", chat_id, message_id)
    }

    pub fn post_id(chat_id: i64, message_id: i64) -> String {
        format!("{}_{}", chat_id, message_id)
    }

    pub fn parse_media_key(raw: &str) -> Option<(i64, i64)> {
        let parts: Vec<&str> = raw.split(':').collect();
        if parts.len() != 2 {
            return None;
        }
        let chat = parts[0].parse::<i64>().ok()?;
        let message = parts[1].parse::<i64>().ok()?;
        if message <= 0 {
            return None;
        }
        Some((chat, message))
    }
}

pub struct TelegramTime;

impl TelegramTime {
    pub fn shanghai(epoch_seconds: i64) -> String {
        if epoch_seconds <= 0 {
            return String::new();
        }
        let offset = FixedOffset::east_opt(8 * 3600).expect("UTC+8");
        match offset.timestamp_opt(epoch_seconds, 0).single() {
            Some(dt) => dt.format("%Y-%m-%d %H:%M").to_string(),
            None => String::new(),
        }
    }
}

pub struct TelegramFlood;

impl TelegramFlood {
    pub fn seconds(code: i32, message: &str) -> Option<i32> {
        let text = message.trim();
        let flood = code == 429
            || code == 420
            || text.to_lowercase().contains("flood_wait")
            || text.to_lowercase().contains("retry after");
        if !flood {
            return None;
        }
        regex(r"(\d+)")
            .find_iter(text)
            .last()
            .and_then(|m| m.as_str().parse::<i32>().ok())
    }

    pub fn can_wait(seconds: i32) -> bool {
        (1..=20).contains(&seconds)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum TelegramPhase {
    NeedCredentials,
    Connecting,
    ParametersFailed,
    NeedPhone,
    NeedCode,
    NeedEmail,
    NeedEmailCode,
    NeedPassword,
    NeedOtherDevice,
    NeedRegistration,
    NeedPremium,
    Ready,
    LoggingOut,
    Closed,
    Unsupported,
}

pub struct TelegramAuth;

impl TelegramAuth {
    pub fn phase(update_name: &str) -> Option<TelegramPhase> {
        Some(match update_name {
            "authorizationStateWaitTdlibParameters" => TelegramPhase::Connecting,
            "authorizationStateWaitPhoneNumber" => TelegramPhase::NeedPhone,
            "authorizationStateWaitCode" => TelegramPhase::NeedCode,
            "authorizationStateWaitEmailAddress" => TelegramPhase::NeedEmail,
            "authorizationStateWaitEmailCode" => TelegramPhase::NeedEmailCode,
            "authorizationStateWaitPassword" => TelegramPhase::NeedPassword,
            "authorizationStateWaitOtherDeviceConfirmation" => TelegramPhase::NeedOtherDevice,
            "authorizationStateWaitRegistration" => TelegramPhase::NeedRegistration,
            "authorizationStateWaitPremiumPurchase" => TelegramPhase::NeedPremium,
            "authorizationStateReady" => TelegramPhase::Ready,
            "authorizationStateLoggingOut" | "authorizationStateClosing" => {
                TelegramPhase::LoggingOut
            }
            "authorizationStateClosed" => TelegramPhase::Closed,
            _ => return None,
        })
    }
}

pub struct TelegramHistory;

impl TelegramHistory {
    pub fn next_from(previous_from: i64, oldest_id: i64, raw_count: usize) -> Option<i64> {
        if raw_count == 0 {
            return None;
        }
        if oldest_id == 0 || oldest_id == previous_from {
            return None;
        }
        Some(oldest_id)
    }

    pub fn accept(
        existing: &[TelegramVideoMessage],
        page: &[TelegramVideoMessage],
    ) -> (Vec<TelegramVideoMessage>, usize) {
        let mut seen: std::collections::HashSet<(i64, i64)> = existing
            .iter()
            .map(|item| (item.chat_id, item.message_id))
            .collect();
        let mut kept = existing.to_vec();
        let mut blocked = 0usize;
        for item in page {
            if item.protected_content {
                blocked += 1;
                continue;
            }
            if item.message_id <= 0 {
                continue;
            }
            if seen.insert((item.chat_id, item.message_id)) {
                kept.push(item.clone());
            }
        }
        (kept, blocked)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TelegramSlot {
    Current,
    Next,
    Previous,
    Ahead,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct TelegramFileSnapshot {
    pub file_id: i32,
    pub path: String,
    pub download_offset: i64,
    pub prefix: i64,
    pub expected: i64,
    pub complete: bool,
}

pub struct TelegramPlayback;

impl TelegramPlayback {
    pub const START_PREFIX: i64 = 256 * 1024;
    pub const PLAY_AHEAD: i64 = 8 * 1024 * 1024;
    pub const NEIGHBOR_READY: i64 = 1 * 1024 * 1024;
    pub const NEIGHBOR_PREFIX: i64 = 8 * 1024 * 1024;
    pub const NEIGHBOR_BEHIND_PREFIX: i64 = 8 * 1024 * 1024;
    pub const PRIORITY_CURRENT: i32 = 32;
    pub const PRIORITY_YIELD: i32 = 12;
    pub const THROTTLED_NEIGHBOR_PRIORITY: i32 = 3;
    pub const GRID_SIDE_PRIORITY: i32 = 8;
    const SCHEME: &'static str = "holyvideo-tg";

    pub fn stream_url(file_id: i32) -> String {
        format!("{}://{}", Self::SCHEME, file_id)
    }

    pub fn file_id_of_stream(url: &str) -> Option<i32> {
        let text = url.trim();
        let body = text.strip_prefix("holyvideo-tg://")?;
        body.split('/')
            .next()
            .and_then(|value| value.parse::<i32>().ok())
            .filter(|value| *value > 0)
    }

    pub fn is_stream_url(url: &str) -> bool {
        Self::file_id_of_stream(url).is_some()
    }

    pub fn local_playback_url(path: &str) -> Option<String> {
        let file = path.trim();
        if file.starts_with('/') || file.starts_with("file://") {
            Some(file.to_string())
        } else {
            None
        }
    }

    pub fn priority(slot: TelegramSlot, yielding: bool) -> i32 {
        match slot {
            TelegramSlot::Current => {
                if yielding {
                    Self::PRIORITY_YIELD
                } else {
                    Self::PRIORITY_CURRENT
                }
            }
            TelegramSlot::Next => {
                if yielding {
                    Self::PRIORITY_CURRENT
                } else {
                    30
                }
            }
            TelegramSlot::Previous => {
                if yielding {
                    29
                } else {
                    27
                }
            }
            TelegramSlot::Ahead => {
                if yielding {
                    28
                } else {
                    26
                }
            }
        }
    }

    pub fn slot_priority(slot: TelegramSlot, yielding: bool, grid_open: bool) -> i32 {
        if grid_open && slot != TelegramSlot::Current {
            return Self::GRID_SIDE_PRIORITY;
        }
        Self::priority(slot, yielding)
    }

    pub fn grid_hold_limit(prefix: i64, expected: i64, holding: bool) -> i64 {
        if !holding {
            return 0;
        }
        if expected > 0 && prefix >= expected {
            return 0;
        }
        if prefix < Self::PLAY_AHEAD {
            return 0;
        }
        let cap = prefix + 2 * 1024 * 1024;
        if (1..=cap).contains(&expected) {
            return 0;
        }
        cap
    }

    pub fn should_yield(prefix: i64, expected: i64, next_ready: bool) -> bool {
        if next_ready {
            return false;
        }
        if expected >= 1 && prefix >= expected {
            return false;
        }
        let ahead = if expected > 0 {
            Self::PLAY_AHEAD.min(expected)
        } else {
            Self::PLAY_AHEAD
        };
        prefix >= ahead
    }

    pub fn neighbor_warmed(prefix: i64, expected: i64, complete: bool) -> bool {
        if complete {
            return true;
        }
        let need = if expected > 0 {
            Self::NEIGHBOR_READY.min(expected)
        } else {
            Self::NEIGHBOR_READY
        };
        prefix >= need
    }

    pub fn keep_current_playback(
        same_clip: bool,
        player_started: bool,
        resolving: bool,
        restore_seek: bool,
    ) -> bool {
        if restore_seek || !same_clip {
            return false;
        }
        player_started || resolving
    }

    pub fn download_limit(slot: TelegramSlot, expected: i64) -> i64 {
        match slot {
            TelegramSlot::Current => 0,
            TelegramSlot::Next => Self::neighbor_limit(expected),
            TelegramSlot::Previous | TelegramSlot::Ahead => Self::behind_limit(expected),
        }
    }

    pub fn neighbor_limit(expected: i64) -> i64 {
        if expected <= 0 {
            Self::NEIGHBOR_PREFIX
        } else {
            Self::NEIGHBOR_PREFIX.min(expected)
        }
    }

    pub fn behind_limit(expected: i64) -> i64 {
        if expected <= 0 {
            Self::NEIGHBOR_BEHIND_PREFIX
        } else {
            Self::NEIGHBOR_BEHIND_PREFIX.min(expected)
        }
    }

    pub fn start_prefix(expected: i64) -> i64 {
        if expected <= 0 {
            Self::START_PREFIX
        } else {
            Self::START_PREFIX.min(expected)
        }
    }

    pub fn can_start(snapshot: &TelegramFileSnapshot, allow_partial: bool) -> bool {
        Self::can_start_with_local_parts(snapshot, allow_partial, 0)
    }

    pub fn can_start_with_local_parts(
        snapshot: &TelegramFileSnapshot,
        allow_partial: bool,
        local_parts_bytes: i64,
    ) -> bool {
        if snapshot.path.is_empty() && !snapshot.complete {
            return false;
        }
        if snapshot.complete && (!snapshot.path.is_empty() || snapshot.file_id > 0) {
            return true;
        }
        if !allow_partial {
            return false;
        }
        let from_cursor = if snapshot.download_offset == 0 {
            snapshot.prefix
        } else {
            0
        };
        let from_parts = if snapshot.file_id > 0 {
            local_parts_bytes.max(0)
        } else {
            0
        };
        let at_zero = from_cursor.max(from_parts);
        if snapshot.expected > 0 && at_zero >= snapshot.expected {
            return true;
        }
        at_zero >= Self::start_prefix(snapshot.expected) && at_zero > 0
    }

    pub fn known_length(snapshot: &TelegramFileSnapshot) -> i64 {
        if snapshot.expected > 0 {
            return snapshot.expected;
        }
        if snapshot.complete {
            return snapshot.download_offset + snapshot.prefix;
        }
        -1
    }

    pub fn readable_bytes(snapshot: &TelegramFileSnapshot, position: i64) -> i64 {
        if position < snapshot.download_offset {
            return 0;
        }
        let end = if snapshot.complete {
            snapshot.download_offset + snapshot.prefix
        } else if snapshot.expected > 0 && snapshot.prefix >= snapshot.expected {
            Self::known_length(snapshot)
        } else {
            snapshot.download_offset + snapshot.prefix
        };
        (end - position).max(0)
    }

    pub fn is_exhausted(snapshot: &TelegramFileSnapshot, position: i64) -> bool {
        if snapshot.prefix <= 0 {
            return false;
        }
        let real_end = snapshot.download_offset + snapshot.prefix;
        if snapshot.complete && position >= real_end {
            return true;
        }
        if snapshot.expected > 0 && snapshot.prefix >= snapshot.expected && position >= snapshot.expected {
            return true;
        }
        false
    }

    pub fn buffer_label(prefix: i64, expected: i64, strict: bool) -> String {
        let pct = if expected > 0 {
            Some(((prefix * 100 / expected) as i32).clamp(0, 99))
        } else {
            None
        };
        let head = if strict {
            "正在缓冲完再播"
        } else {
            "正在缓冲"
        };
        match pct {
            None => head.to_string(),
            Some(pct) => format!("{} {}%", head, pct),
        }
    }

    pub fn neighbor_indexes(count: usize, current: usize) -> Vec<usize> {
        if count == 0 || current >= count {
            return Vec::new();
        }
        [current.wrapping_sub(1), current + 1, current + 2]
            .into_iter()
            .filter(|index| *index < count)
            .collect()
    }

    pub fn preview_rows(count: usize, first_visible: usize, last_visible: usize, extra: usize) -> Vec<usize> {
        if count == 0 {
            return Vec::new();
        }
        let first = first_visible.min(count - 1);
        let last = last_visible.max(first).min(count - 1);
        let start = first.saturating_sub(extra);
        let end = (last + extra).min(count - 1);
        (start..=end).collect()
    }

    pub fn preview_source(catalog_url: &str, cached_path: Option<&str>) -> Option<String> {
        if catalog_url.starts_with("http://") || catalog_url.starts_with("https://") {
            return Some(catalog_url.to_string());
        }
        cached_path
            .filter(|path| !path.trim().is_empty())
            .map(str::to_string)
    }

    pub fn seek_after_buffer(seek_ms: i64) -> i64 {
        seek_ms.max(0)
    }
}

pub struct TelegramCatalog;

impl TelegramCatalog {
    pub fn document(
        title: &str,
        username: &str,
        chat_id: i64,
        videos: &[TelegramVideoMessage],
    ) -> String {
        let account = Self::refresh_target(username, chat_id);
        let mut posts = videos.to_vec();
        posts.sort_by(|a, b| {
            b.date_unix
                .cmp(&a.date_unix)
                .then_with(|| b.message_id.cmp(&a.message_id))
        });
        let name = if title.trim().is_empty() {
            account.clone()
        } else {
            title.to_string()
        };
        let post_values: Vec<Value> = posts
            .iter()
            .map(|video| post_json(video, username))
            .collect();
        let root = json!({
            "meta": {
                "name": name,
                "source": "telegram",
                "account": account,
                "post_count": posts.len(),
                "note": "换一台设备需要用能看这个频道的 Telegram 账号重新登录。目录里没有登录信息，也没有视频文件。"
            },
            "posts": post_values
        });
        format!("{}\n", root)
    }

    pub fn cover_media_key(videos: &[TelegramVideoMessage]) -> String {
        let Some(newest) = videos.iter().max_by(|a, b| {
            a.date_unix
                .cmp(&b.date_unix)
                .then_with(|| a.message_id.cmp(&b.message_id))
        }) else {
            return String::new();
        };
        if newest.message_id <= 0 || newest.chat_id == 0 {
            return String::new();
        }
        TelegramRef::media_key(newest.chat_id, newest.message_id)
    }

    pub fn refresh_target(username: &str, chat_id: i64) -> String {
        let name = username.trim().trim_start_matches('@');
        if !name.is_empty() {
            format!("@{}", name)
        } else {
            chat_id.to_string()
        }
    }

    pub fn summarize(title: &str, kept: usize, blocked: usize, complete: bool) -> String {
        let head = if complete {
            format!("已读完 {} 条。", kept)
        } else {
            format!("没有读完，停在 {} 条。这次不会写入目录。", kept)
        };
        let extra = if blocked > 0 {
            format!("另有 {} 条开了内容保护，没有收入。", blocked)
        } else {
            String::new()
        };
        [format!("「{}」", title), head, extra]
            .into_iter()
            .filter(|line| !line.is_empty())
            .collect::<Vec<_>>()
            .join("\n")
    }
}

fn post_json(video: &TelegramVideoMessage, username: &str) -> Value {
    let account = TelegramLinks::account_label(
        if video.username.is_empty() {
            username
        } else {
            &video.username
        },
        "",
        video.chat_id,
    );
    let mut video_json = Map::new();
    video_json.insert("media_type".to_string(), json!("telegram"));
    video_json.insert(
        "media_key".to_string(),
        json!(TelegramRef::media_key(video.chat_id, video.message_id)),
    );
    video_json.insert(
        "duration_ms".to_string(),
        json!(video.duration_sec.max(0) * 1000),
    );
    video_json.insert("width".to_string(), json!(video.width.max(0)));
    video_json.insert("height".to_string(), json!(video.height.max(0)));
    if !video.mime.is_empty() {
        video_json.insert("mime_type".to_string(), json!(video.mime));
    }
    let mut telegram = Map::new();
    telegram.insert("chat_id".to_string(), json!(video.chat_id));
    telegram.insert("message_id".to_string(), json!(video.message_id));
    if video.album_id != 0 {
        telegram.insert("album_id".to_string(), json!(video.album_id));
    }
    video_json.insert("telegram".to_string(), Value::Object(telegram));
    video_json.insert("variants".to_string(), json!([]));
    json!({
        "account": account,
        "id": TelegramRef::post_id(video.chat_id, video.message_id),
        "url": TelegramLinks::watch(
            if video.username.is_empty() { username } else { &video.username },
            video.chat_id,
            video.message_id
        ),
        "caption": video.caption,
        "created_at_shanghai": TelegramTime::shanghai(video.date_unix),
        "videos": [Value::Object(video_json)],
    })
}

pub struct TelegramExportGuard;

impl TelegramExportGuard {
    const FORBIDDEN_KEYS: [&'static str; 8] = [
        "\"api_hash\"",
        "\"api_id\"",
        "\"phone_number\"",
        "\"password\"",
        "\"remote_file_id\"",
        "\"database_encryption_key\"",
        "/data/",
        "auth_key",
    ];

    pub fn leaks(json: &str) -> Vec<String> {
        Self::FORBIDDEN_KEYS
            .iter()
            .filter(|token| json.contains(**token))
            .map(|token| token.to_string())
            .collect()
    }

    pub fn keeps_reference(json: &str, chat_id: i64, message_id: i64) -> bool {
        json.contains(&format!("\"chat_id\":{}", chat_id))
            && json.contains(&format!("\"message_id\":{}", message_id))
            && !json.contains("best_mp4_url")
    }
}

pub struct TelegramImport;

impl TelegramImport {
    pub const PAGE_LIMIT: usize = 100;
    pub const OPEN_TIMEOUT_MS: u64 = 20_000;
    pub const PAGE_TIMEOUT_MS: u64 = 30_000;
    pub const FLOOD_BUDGET_SEC: i32 = 60;

    pub fn next_cursor(previous: i64, next_from_message_id: i64) -> Option<i64> {
        if next_from_message_id <= 0 || next_from_message_id == previous {
            return None;
        }
        Some(next_from_message_id)
    }

    pub fn allow_flood(seconds: i32, spent_sec: i32) -> bool {
        if !TelegramFlood::can_wait(seconds) {
            return false;
        }
        spent_sec + seconds <= Self::FLOOD_BUDGET_SEC
    }

    pub fn history_fallback(video_messages: usize) -> bool {
        video_messages == 0
    }

    pub fn reading(kept: usize) -> String {
        if kept == 0 {
            "正在读取".to_string()
        } else {
            format!("正在读取，已有 {} 条", kept)
        }
    }

    pub fn counted(kept: usize) -> String {
        format!("已有 {} 条", kept)
    }

    pub fn flood(seconds: i32) -> String {
        format!("Telegram 要求等待 {} 秒", seconds)
    }

    pub fn open_timeout() -> String {
        "打开频道超时。可以再试。没有改目录。".to_string()
    }

    pub fn page_timeout(kept: usize) -> String {
        format!("读取停住了，已有 {} 条。可以再试。没有改目录。", kept)
    }

    pub fn flood_stop(kept: usize) -> String {
        format!("Telegram 要求等待更久，停在 {} 条。可以再试。没有改目录。", kept)
    }
}

pub struct TelegramRead;

impl TelegramRead {
    pub const UNREADABLE: &'static str =
        "这条在当前登录里读不到。换设备需要用能看这个频道的账号登录。没有改目录。";

    pub fn requests_allowed(_persisted_ready: bool, authorization_ready: bool) -> bool {
        authorization_ready
    }

    pub fn missing_message(code: i32, message: &str) -> bool {
        if code == 404 {
            return true;
        }
        let text = message.to_uppercase();
        text.contains("MESSAGE_NOT_FOUND") || text.contains("MESSAGE NOT FOUND")
    }

    pub fn session_not_ready(code: i32, message: &str) -> bool {
        if code == 401 {
            return true;
        }
        let text = message.to_uppercase();
        text.contains("UNAUTHORIZED") || text.contains("AUTHORIZATION")
    }
}

