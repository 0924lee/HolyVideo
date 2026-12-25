use crate::catalog_export::{CatalogExportInput, ClipEntity};
use crate::catalog_models::directly_playable;
use crate::cms_urls::{blocked_host, cms_host};
use crate::error::{BizError, BizResult};
use crate::refs;
use crate::source_variants::SourceVariant;
use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::collections::{HashSet, VecDeque};

// ---------- Telegram catalog ----------

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct TelegramVideoMessage {
    #[serde(default)]
    pub chat_id: i64,
    #[serde(default)]
    pub message_id: i64,
    #[serde(default)]
    pub date_unix: i64,
    #[serde(default)]
    pub caption: String,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub duration_sec: i32,
    #[serde(default)]
    pub mime: String,
    #[serde(default)]
    pub album_id: i64,
    #[serde(default)]
    pub protected_content: bool,
    #[serde(default)]
    pub username: String,
}

fn is_blank(text: &str) -> bool {
    text.trim().is_empty()
}

fn telegram_shanghai(epoch_seconds: i64) -> String {
    if epoch_seconds <= 0 {
        return String::new();
    }
    match chrono::DateTime::from_timestamp(epoch_seconds, 0) {
        Some(utc) => {
            let offset = chrono::FixedOffset::east_opt(8 * 3600).unwrap();
            utc.with_timezone(&offset).format("%Y-%m-%d %H:%M").to_string()
        }
        None => String::new(),
    }
}

fn telegram_document(
    title: &str,
    username: &str,
    chat_id: i64,
    videos: &[TelegramVideoMessage],
) -> String {
    let account = telegram_refresh_target(username, chat_id);
    let mut posts: Vec<&TelegramVideoMessage> = videos.iter().collect();
    posts.sort_by(|a, b| {
        b.date_unix
            .cmp(&a.date_unix)
            .then_with(|| b.message_id.cmp(&a.message_id))
    });
    let mut meta = Map::new();
    meta.insert(
        "name".into(),
        Value::String(if is_blank(title) { account.clone() } else { title.to_string() }),
    );
    meta.insert("source".into(), Value::String("telegram".into()));
    meta.insert("account".into(), Value::String(account));
    meta.insert("post_count".into(), Value::from(posts.len() as i64));
    meta.insert(
        "note".into(),
        Value::String(
            "换一台设备需要用能看这个频道的 Telegram 账号重新登录。目录里没有登录信息，也没有视频文件。".into(),
        ),
    );
    let post_values: Vec<Value> = posts
        .iter()
        .map(|video| {
            let video_username = if is_blank(&video.username) { username } else { &video.username };
            let post_account = refs::telegram_account_label(video_username, "", video.chat_id);
            let mut post = Map::new();
            post.insert("account".into(), Value::String(post_account));
            post.insert(
                "id".into(),
                Value::String(refs::telegram_post_id(video.chat_id, video.message_id)),
            );
            post.insert(
                "url".into(),
                Value::String(refs::telegram_watch(video_username, video.chat_id, video.message_id)),
            );
            post.insert("caption".into(), Value::String(video.caption.clone()));
            post.insert(
                "created_at_shanghai".into(),
                Value::String(telegram_shanghai(video.date_unix)),
            );
            let mut media = Map::new();
            media.insert("media_type".into(), Value::String("telegram".into()));
            media.insert(
                "media_key".into(),
                Value::String(refs::telegram_media_key(video.chat_id, video.message_id)),
            );
            media.insert(
                "duration_ms".into(),
                Value::from(video.duration_sec.max(0) as i64 * 1000),
            );
            media.insert("width".into(), Value::from(video.width.max(0)));
            media.insert("height".into(), Value::from(video.height.max(0)));
            if !is_blank(&video.mime) {
                media.insert("mime_type".into(), Value::String(video.mime.clone()));
            }
            let mut telegram = Map::new();
            telegram.insert("chat_id".into(), Value::from(video.chat_id));
            telegram.insert("message_id".into(), Value::from(video.message_id));
            if video.album_id != 0 {
                telegram.insert("album_id".into(), Value::from(video.album_id));
            }
            media.insert("telegram".into(), Value::Object(telegram));
            media.insert("variants".into(), Value::Array(Vec::new()));
            post.insert("videos".into(), Value::Array(vec![Value::Object(media)]));
            Value::Object(post)
        })
        .collect();
    let mut root = Map::new();
    root.insert("meta".into(), Value::Object(meta));
    root.insert("posts".into(), Value::Array(post_values));
    format!("{}\n", Value::Object(root))
}

pub fn telegram_refresh_target(username: &str, chat_id: i64) -> String {
    let trimmed = username.trim();
    let name = trimmed.strip_prefix('@').unwrap_or(trimmed);
    if !is_blank(name) {
        format!("@{}", name)
    } else {
        chat_id.to_string()
    }
}

pub fn telegram_cover_media_key(videos: &[TelegramVideoMessage]) -> String {
    let mut newest: Option<&TelegramVideoMessage> = None;
    for video in videos {
        let replace = match newest {
            None => true,
            Some(current) => {
                (video.date_unix, video.message_id) > (current.date_unix, current.message_id)
            }
        };
        if replace {
            newest = Some(video);
        }
    }
    let Some(newest) = newest else { return String::new() };
    if newest.message_id <= 0 || newest.chat_id == 0 {
        return String::new();
    }
    refs::telegram_media_key(newest.chat_id, newest.message_id)
}

pub fn telegram_summarize(title: &str, kept: i64, blocked: i64, complete: bool) -> String {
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
        .filter(|part| !is_blank(part))
        .collect::<Vec<_>>()
        .join("\n")
}

// ---------- Telegram thumb plan ----------

pub fn telegram_ordered(visible: &[String], nearby: &[String]) -> Vec<String> {
    let mut seen: HashSet<&str> = HashSet::new();
    let mut out: Vec<String> = Vec::new();
    for item in visible.iter().chain(nearby.iter()) {
        if !is_blank(item) && seen.insert(item.as_str()) {
            out.push(item.clone());
        }
    }
    out
}

pub fn telegram_still_slots(grid_open: bool, playback_hungry: bool) -> i32 {
    if grid_open && !playback_hungry { 10 } else { 5 }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ThumbBatch {
    pub chat_id: i64,
    pub keys: Vec<String>,
    pub message_ids: Vec<i64>,
}

pub fn telegram_batches(keys: &[String], limit: i32) -> Vec<ThumbBatch> {
    let mut grouped: Vec<(i64, Vec<(String, i64)>)> = Vec::new();
    let mut seen: HashSet<String> = HashSet::new();
    for key in keys {
        if !seen.insert(key.clone()) {
            continue;
        }
        let Some((chat, message)) = refs::telegram_parse_media_key(key) else { continue };
        match grouped.iter_mut().find(|(id, _)| *id == chat) {
            Some((_, pairs)) => pairs.push((key.clone(), message)),
            None => grouped.push((chat, vec![(key.clone(), message)])),
        }
    }
    let size = limit.max(1) as usize;
    let mut out = Vec::new();
    for (chat, pairs) in grouped {
        for chunk in pairs.chunks(size) {
            out.push(ThumbBatch {
                chat_id: chat,
                keys: chunk.iter().map(|(k, _)| k.clone()).collect(),
                message_ids: chunk.iter().map(|(_, m)| *m).collect(),
            });
        }
    }
    out
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ThumbCached {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub bytes: i64,
    #[serde(default)]
    pub touched_at: i64,
}

pub fn telegram_victims(entries: &[ThumbCached], max_bytes: i64, pinned: &HashSet<String>) -> Vec<ThumbCached> {
    let mut total: i64 = entries.iter().map(|entry| entry.bytes.max(0)).sum();
    if max_bytes < 0 || total <= max_bytes {
        return Vec::new();
    }
    let mut ordered: Vec<&ThumbCached> = entries.iter().filter(|entry| !pinned.contains(&entry.name)).collect();
    ordered.sort_by(|a, b| a.touched_at.cmp(&b.touched_at).then_with(|| a.name.cmp(&b.name)));
    let mut drop = Vec::new();
    for entry in ordered {
        if total <= max_bytes {
            break;
        }
        drop.push(entry.clone());
        total -= entry.bytes.max(0);
    }
    drop
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ThumbScheduleResult {
    pub read_requests: i32,
    pub first_screen_tick: i32,
    pub window_tick: i32,
}

pub fn telegram_simulate(
    visible: i32,
    nearby: i32,
    read_parallel: i32,
    still_slots: i32,
    keys_per_read: i32,
    visible_first: bool,
    read_delay: i32,
    still_delay: i32,
) -> ThumbScheduleResult {
    let count = visible + nearby;
    if count <= 0 || read_delay <= 0 || still_delay <= 0 {
        return ThumbScheduleResult { read_requests: 0, first_screen_tick: 0, window_tick: 0 };
    }
    let count = count as usize;
    let visible = visible.max(0) as usize;
    let is_visible: Vec<bool> = (0..count).map(|i| i < visible).collect();
    let mut done: Vec<i32> = vec![-1; count];
    let mut next = 0usize;
    let mut reads = 0i32;
    let mut tick = 0i32;
    let mut reading: Vec<(i32, Vec<usize>)> = Vec::new();
    let mut running: Vec<(i32, usize)> = Vec::new();
    let mut wait_visible: VecDeque<usize> = VecDeque::new();
    let mut wait_nearby: VecDeque<usize> = VecDeque::new();

    let start_reads = |tick: i32, next: &mut usize, reads: &mut i32, reading: &mut Vec<(i32, Vec<usize>)>| {
        let parallel = read_parallel.max(1) as usize;
        let batch = keys_per_read.max(1) as usize;
        while reading.len() < parallel && *next < count {
            let end = (*next + batch).min(count);
            reading.push((tick + read_delay, (*next..end).collect()));
            *next = end;
            *reads += 1;
        }
    };
    let start_stills = |tick: i32,
                        running: &mut Vec<(i32, usize)>,
                        wait_visible: &mut VecDeque<usize>,
                        wait_nearby: &mut VecDeque<usize>| {
        let slots = still_slots.max(1) as usize;
        while running.len() < slots && (!wait_visible.is_empty() || !wait_nearby.is_empty()) {
            let index = if visible_first && !wait_visible.is_empty() {
                wait_visible.pop_front().unwrap()
            } else if visible_first {
                wait_nearby.pop_front().unwrap()
            } else if !wait_visible.is_empty() {
                wait_visible.pop_front().unwrap()
            } else {
                wait_nearby.pop_front().unwrap()
            };
            running.push((tick + still_delay, index));
        }
    };
    start_reads(tick, &mut next, &mut reads, &mut reading);
    start_stills(tick, &mut running, &mut wait_visible, &mut wait_nearby);
    let mut guard = 0i32;
    while done.iter().any(|value| *value < 0) && guard < 100_000 {
        guard += 1;
        let read_next = reading.iter().map(|(finish, _)| *finish).min().unwrap_or(i32::MAX);
        let still_next = running.iter().map(|(finish, _)| *finish).min().unwrap_or(i32::MAX);
        let next_tick = read_next.min(still_next);
        if next_tick == i32::MAX {
            break;
        }
        tick = next_tick;
        let finished_reads: Vec<(i32, Vec<usize>)> = reading
            .iter()
            .filter(|(finish, _)| *finish == tick)
            .cloned()
            .collect();
        reading.retain(|(finish, _)| *finish != tick);
        for (_, indexes) in finished_reads {
            for index in indexes {
                if visible_first && !is_visible[index] {
                    wait_nearby.push_back(index);
                } else {
                    wait_visible.push_back(index);
                }
            }
        }
        let finished_stills: Vec<(i32, usize)> = running
            .iter()
            .filter(|(finish, _)| *finish == tick)
            .cloned()
            .collect();
        running.retain(|(finish, _)| *finish != tick);
        for (_, index) in finished_stills {
            done[index] = tick;
        }
        start_reads(tick, &mut next, &mut reads, &mut reading);
        start_stills(tick, &mut running, &mut wait_visible, &mut wait_nearby);
    }
    let visible_done: Vec<i32> = done.iter().take(visible).copied().filter(|v| *v >= 0).collect();
    let all_done: Vec<i32> = done.iter().copied().filter(|v| *v >= 0).collect();
    ThumbScheduleResult {
        read_requests: reads,
        first_screen_tick: visible_done.into_iter().max().unwrap_or(tick),
        window_tick: all_done.into_iter().max().unwrap_or(tick),
    }
}

// ---------- PikPak catalog & qualities ----------

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PikPakVariantDraft {
    #[serde(default)]
    pub media_id: Option<String>,
    #[serde(default)]
    pub label: String,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub bit_rate: i32,
    #[serde(default)]
    pub original: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PikPakNode {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub folder: bool,
    #[serde(default)]
    pub mime: String,
    #[serde(default)]
    pub extension: String,
    #[serde(default)]
    pub size: i64,
    #[serde(default)]
    pub hash: String,
    #[serde(default)]
    pub thumbnail: String,
    #[serde(default)]
    pub duration_sec: i64,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub variants: Vec<PikPakVariantDraft>,
}

fn pikpak_side_re() -> &'static Regex {
    static RE: std::sync::OnceLock<Regex> = std::sync::OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(\d{3,4})[ \t\n\x0B\f\r]*[pP]").unwrap())
}

fn pikpak_side_from_label(label: &str) -> i32 {
    pikpak_side_re()
        .captures(label)
        .and_then(|caps| caps.get(1))
        .and_then(|group| group.as_str().parse::<i32>().ok())
        .unwrap_or(0)
}

fn pikpak_document_drafts(video: &PikPakNode) -> Vec<PikPakVariantDraft> {
    if !video.variants.is_empty() {
        return video.variants.clone();
    }
    vec![PikPakVariantDraft {
        media_id: None,
        label: "原文件".into(),
        width: video.width,
        height: video.height,
        bit_rate: 0,
        original: true,
    }]
}

fn pikpak_document(
    title: &str,
    account_id: &str,
    folder_id: &str,
    folder_path: &str,
    videos: &[PikPakNode],
) -> String {
    let posts: Vec<&PikPakNode> = videos
        .iter()
        .filter(|video| !is_blank(&video.hash) && !is_blank(&video.id))
        .collect();
    let mut meta = Map::new();
    let fallback = if is_blank(folder_path) { "网盘" } else { folder_path };
    meta.insert(
        "name".into(),
        Value::String(if is_blank(title) { fallback.to_string() } else { title.to_string() }),
    );
    meta.insert("source".into(), Value::String("pikpak".into()));
    meta.insert("account".into(), Value::String(account_id.to_string()));
    meta.insert("folder_id".into(), Value::String(folder_id.to_string()));
    meta.insert("folder_path".into(), Value::String(folder_path.to_string()));
    meta.insert("post_count".into(), Value::from(posts.len() as i64));
    meta.insert(
        "note".into(),
        Value::String("目录保存的是网盘文件编号，不是登录密码，也不是会过期的播放地址。换设备后要用同一个账号重新登录才能播。".into()),
    );
    let post_values: Vec<Value> = posts
        .iter()
        .map(|video| {
            let chosen = video.variants.iter().find(|draft| draft.original).and_then(|draft| draft.media_id.clone());
            let reference = refs::PikPakRef {
                gcid: video.hash.clone(),
                file_id: video.id.clone(),
                media_id: chosen.clone(),
                folder_id: folder_id.to_string(),
            };
            let mut post = Map::new();
            post.insert("account".into(), Value::String(account_id.to_string()));
            post.insert("id".into(), Value::String(video.id.clone()));
            post.insert("caption".into(), Value::String(video.name.clone()));
            let mut media = Map::new();
            media.insert("media_type".into(), Value::String("pikpak".into()));
            media.insert("media_key".into(), Value::String(reference.media_key()));
            media.insert("duration_ms".into(), Value::from(video.duration_sec.max(0) * 1000));
            media.insert("width".into(), Value::from(video.width.max(0)));
            media.insert("height".into(), Value::from(video.height.max(0)));
            if video.thumbnail.starts_with("http://") || video.thumbnail.starts_with("https://") {
                media.insert("preview_image_url".into(), Value::String(video.thumbnail.clone()));
            }
            let mut nested = Map::new();
            nested.insert("gcid".into(), Value::String(video.hash.clone()));
            nested.insert("file_id".into(), Value::String(video.id.clone()));
            nested.insert("folder_id".into(), Value::String(folder_id.to_string()));
            if let Some(media_id) = chosen.as_ref() {
                if !is_blank(media_id) {
                    nested.insert("media_id".into(), Value::String(media_id.clone()));
                }
            }
            media.insert("pikpak".into(), Value::Object(nested));
            let variants: Vec<Value> = pikpak_document_drafts(video)
                .into_iter()
                .map(|draft| {
                    let mut row = Map::new();
                    row.insert("label".into(), Value::String(draft.label));
                    row.insert("media_id".into(), Value::String(draft.media_id.unwrap_or_default()));
                    row.insert("width".into(), Value::from(draft.width));
                    row.insert("height".into(), Value::from(draft.height));
                    row.insert("bit_rate".into(), Value::from(draft.bit_rate));
                    row.insert("original".into(), Value::Bool(draft.original));
                    Value::Object(row)
                })
                .collect();
            media.insert("variants".into(), Value::Array(variants));
            post.insert("videos".into(), Value::Array(vec![Value::Object(media)]));
            Value::Object(post)
        })
        .collect();
    let mut root = Map::new();
    root.insert("meta".into(), Value::Object(meta));
    root.insert("posts".into(), Value::Array(post_values));
    format!("{}\n", Value::Object(root))
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PikPakQuality {
    #[serde(default)]
    pub media_id: Option<String>,
    #[serde(default)]
    pub label: String,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub bit_rate: i32,
    #[serde(default)]
    pub original: bool,
}

impl PikPakQuality {
    pub fn raw_side(&self) -> i32 {
        if self.width > 0 && self.height > 0 {
            self.width.min(self.height)
        } else if self.width > 0 {
            self.width
        } else {
            self.height
        }
    }
    pub fn short_side(&self) -> i32 {
        let raw = self.raw_side();
        if raw > 0 { raw } else { pikpak_side_from_label(&self.label) }
    }
    pub fn pixel_count(&self) -> i64 {
        if self.width > 0 && self.height > 0 { self.width as i64 * self.height as i64 } else { 0 }
    }
}

fn pikpak_rank_cmp(a: &PikPakQuality, b: &PikPakQuality) -> std::cmp::Ordering {
    b.pixel_count()
        .cmp(&a.pixel_count())
        .then_with(|| b.short_side().cmp(&a.short_side()))
        .then_with(|| b.bit_rate.cmp(&a.bit_rate))
        .then_with(|| b.original.cmp(&a.original))
}

pub fn pikpak_from_drafts(drafts: &[PikPakVariantDraft]) -> Vec<PikPakQuality> {
    let mut merged: Vec<(String, PikPakQuality)> = Vec::new();
    for draft in drafts {
        let key = match draft.media_id.as_ref() {
            Some(id) if !is_blank(id) => id.clone(),
            _ => "origin".to_string(),
        };
        if !draft.original && draft.media_id.as_ref().map(|id| is_blank(id)).unwrap_or(true) {
            continue;
        }
        let label = if is_blank(&draft.label) {
            if draft.original { "原文件".to_string() } else { String::new() }
        } else {
            draft.label.clone()
        };
        let option = PikPakQuality {
            media_id: if draft.original { None } else { draft.media_id.clone() },
            label,
            width: draft.width.max(0),
            height: draft.height.max(0),
            bit_rate: draft.bit_rate.max(0),
            original: draft.original,
        };
        match merged.iter_mut().find(|(existing_key, _)| *existing_key == key) {
            Some((_, previous)) => {
                *previous = PikPakQuality {
                    media_id: previous.media_id.clone().or_else(|| option.media_id.clone()),
                    label: if is_blank(&previous.label) { option.label.clone() } else { previous.label.clone() },
                    width: previous.width.max(option.width),
                    height: previous.height.max(option.height),
                    bit_rate: previous.bit_rate.max(option.bit_rate),
                    original: previous.original || option.original,
                };
            }
            None => merged.push((key, option)),
        }
    }
    let mut out: Vec<PikPakQuality> = merged.into_iter().map(|(_, q)| q).collect();
    out.sort_by(pikpak_rank_cmp);
    out
}

pub fn pikpak_select_index(options: &[PikPakQuality], tier_kind: &str, tier_value: i32) -> Option<usize> {
    if options.is_empty() {
        return None;
    }
    let mut ranked: Vec<usize> = (0..options.len()).collect();
    ranked.sort_by(|a, b| pikpak_rank_cmp(&options[*a], &options[*b]));
    if tier_kind == "max" || tier_value <= 0 {
        return ranked.first().copied();
    }
    if tier_kind == "side" {
        let sized: Vec<usize> = ranked.iter().copied().filter(|i| options[*i].short_side() > 0).collect();
        let pool = if sized.is_empty() { ranked } else { sized };
        let mut best: Option<usize> = None;
        for index in pool {
            let candidate = &options[index];
            let better = match best {
                None => true,
                Some(current) => {
                    let a = &options[current];
                    let d1 = (candidate.short_side() - tier_value).abs();
                    let d2 = (a.short_side() - tier_value).abs();
                    d1 < d2
                        || (d1 == d2 && candidate.pixel_count() > a.pixel_count())
                        || (d1 == d2
                            && candidate.pixel_count() == a.pixel_count()
                            && candidate.bit_rate > a.bit_rate)
                }
            };
            if better {
                best = Some(index);
            }
        }
        return best;
    }
    if tier_kind == "rate" {
        let rated: Vec<usize> = ranked.iter().copied().filter(|i| options[*i].bit_rate > 0).collect();
        let pool = if rated.is_empty() { ranked } else { rated };
        let mut best: Option<usize> = None;
        for index in pool {
            let candidate = &options[index];
            let better = match best {
                None => true,
                Some(current) => {
                    let a = &options[current];
                    let d1 = (candidate.bit_rate - tier_value).abs();
                    let d2 = (a.bit_rate - tier_value).abs();
                    d1 < d2 || (d1 == d2 && candidate.pixel_count() > a.pixel_count())
                }
            };
            if better {
                best = Some(index);
            }
        }
        return best;
    }
    ranked.first().copied()
}

pub fn pikpak_shown_index(options: &[PikPakQuality], tier_kind: &str, tier_value: i32, started_url: Option<&str>) -> Option<usize> {
    if let Some(url) = started_url {
        if let Some((_, _, media)) = refs::pikpak_playback_parse(url) {
            if let Some(index) = options.iter().position(|option| option.media_id == media) {
                return Some(index);
            }
        }
    }
    pikpak_select_index(options, tier_kind, tier_value)
}

pub fn pikpak_compact(option: &PikPakQuality) -> String {
    let side = option.short_side();
    if side > 0 && !option.original {
        return format!("{}p", side);
    }
    if option.original && side > 0 {
        return format!("原文件 {}p", side);
    }
    if !is_blank(&option.label) {
        return option.label.clone();
    }
    if option.original { "原文件".to_string() } else { "清晰度".to_string() }
}

fn pikpak_original_res_re() -> &'static Regex {
    static RE: std::sync::OnceLock<Regex> = std::sync::OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^原文件[ \t\n\x0B\f\r]+(\d{3,4}[pP])$").unwrap())
}

pub fn pikpak_strip_original_resolution(label: &str) -> String {
    let trimmed = label.trim();
    if let Some(caps) = pikpak_original_res_re().captures(trimmed) {
        caps.get(1).map(|m| m.as_str().to_string()).unwrap_or_else(|| label.to_string())
    } else {
        label.to_string()
    }
}

pub fn pikpak_variants(gcid: &str, file_id: &str, options: &[PikPakQuality]) -> Vec<SourceVariant> {
    options
        .iter()
        .map(|option| SourceVariant {
            url: refs::pikpak_stream_url(gcid, file_id, option.media_id.as_deref()),
            width: option.width,
            height: option.height,
            bit_rate: option.bit_rate,
            content_type: if option.original { "video/mp4".into() } else { "video/mp2t".into() },
            label: option.label.clone(),
        })
        .collect()
}

// ---------- CatalogRefresh ----------

fn clip_can_play(clip: &ClipEntity) -> bool {
    directly_playable(&clip.media_type, &clip.mp4_url)
}

fn catalog_cover_from_first(clips: &[ClipEntity]) -> String {
    let Some(first) = clips.iter().find(|clip| clip.sort_index == 0) else {
        return String::new();
    };
    if first.media_type.eq_ignore_ascii_case("telegram") {
        let key = first.media_key.trim();
        if !key.is_empty() {
            return format!("tg:{}", key);
        }
    }
    let url = first.preview_image_url.trim();
    let lower = url.to_lowercase();
    if lower.starts_with("https://") || lower.starts_with("http://") {
        url.to_string()
    } else {
        String::new()
    }
}

pub struct RefreshWrite {
    pub clips: Option<Vec<ClipEntity>>,
    pub removed: i32,
}

pub fn refresh_write_for(
    existing: &[ClipEntity],
    incoming: &[ClipEntity],
    complete: bool,
    kind: &str,
) -> RefreshWrite {
    if kind != "Updated" || !complete {
        return RefreshWrite { clips: None, removed: 0 };
    }
    let mut sorted: Vec<ClipEntity> = incoming.to_vec();
    sorted.sort_by(|a, b| {
        b.created_at_epoch_ms
            .cmp(&a.created_at_epoch_ms)
            .then_with(|| a.item_key.cmp(&b.item_key))
    });
    let mut clips = sorted;
    for (index, clip) in clips.iter_mut().enumerate() {
        clip.sort_index = index as i32;
    }
    let incoming_keys: HashSet<&str> = clips.iter().map(|clip| clip.item_key.as_str()).collect();
    let removed = existing.iter().filter(|clip| !incoming_keys.contains(clip.item_key.as_str())).count() as i32;
    RefreshWrite { clips: Some(clips), removed }
}

pub fn refresh_row_after(catalog: &CatalogExportInput, clips: &[ClipEntity], now: i64) -> CatalogExportInput {
    let mut next = catalog.clone();
    next.clip_count = clips.len() as i32;
    next.playable_count = clips.iter().filter(|clip| clip_can_play(clip)).count() as i32;
    next.refreshed_at = now;
    next.cover_url = catalog_cover_from_first(clips);
    next
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct BatchProgress {
    #[serde(default)]
    pub succeeded: i32,
    #[serde(default)]
    pub retained: i32,
    #[serde(default)]
    pub failed: i32,
    #[serde(default)]
    pub skipped: i32,
    #[serde(default)]
    pub stop: Option<String>,
}

pub fn refresh_note(progress: &BatchProgress, kind: &str) -> BizResult<BatchProgress> {
    if progress.stop.is_some() {
        return Ok(progress.clone());
    }
    let mut next = progress.clone();
    match kind {
        "Updated" => next.succeeded += 1,
        "Retained" => next.retained += 1,
        "Failed" => next.failed += 1,
        "Skipped" => next.skipped += 1,
        "Auth" => {
            next.failed += 1;
            next.stop = Some("Auth".into());
        }
        "Cancelled" => next.stop = Some("Cancel".into()),
        _ => return Err(BizError::illegal_argument(format!("未知刷新状态：{}", kind))),
    }
    Ok(next)
}

// ---------- Repository cache/URL policies ----------

pub fn cache_is_fresh(now: i64, fetched_at: i64, ttl: i64, has_value: bool) -> bool {
    has_value && now.saturating_sub(fetched_at) < ttl
}

pub fn overflow_ids(ids: &[String], cap: i32) -> Vec<String> {
    let cap = cap.max(0) as usize;
    if ids.len() <= cap {
        return Vec::new();
    }
    ids[..ids.len() - cap].to_vec()
}

fn param(name: &str, value: String) -> Value {
    let mut map = Map::new();
    map.insert("name".into(), Value::String(name.to_string()));
    map.insert("value".into(), Value::String(value));
    Value::Object(map)
}

pub struct BrowsePlan {
    pub kind: &'static str,
    pub query: String,
    pub params: Vec<Value>,
}

pub fn cms_browse_plan(type_id: Option<&str>, page: i32) -> BrowsePlan {
    let query = match type_id {
        Some(value) if !is_blank(value) => value.to_string(),
        _ => String::new(),
    };
    let kind = if query.is_empty() { "latest" } else { "type" };
    let mut params = vec![
        param("ac", "detail".into()),
        param("pg", page.max(1).to_string()),
    ];
    if !query.is_empty() {
        params.push(param("t", query.clone()));
    }
    BrowsePlan { kind, query, params }
}

pub struct SearchPlan {
    pub word: String,
    pub params: Vec<Value>,
}

pub fn cms_search_plan(word: &str, page: i32) -> BizResult<SearchPlan> {
    let trimmed = word.trim();
    if trimmed.is_empty() {
        return Err(BizError::cms_protocol("空的搜索词不会发出请求。"));
    }
    Ok(SearchPlan {
        word: trimmed.to_string(),
        params: vec![
            param("ac", "detail".into()),
            param("wd", trimmed.to_string()),
            param("pg", page.max(1).to_string()),
        ],
    })
}

fn is_inline_playlist_url(url: &str) -> bool {
    let Ok(uri) = crate::cms_urls::parse_java_uri(url) else {
        return false;
    };
    uri.scheme.as_deref() == Some("https") && uri.raw_path.starts_with("/__holyvideo_inline__/")
}

pub fn accepted_playback_url(url: &str) -> BizResult<String> {
    if is_blank(url) {
        return Err(BizError::plugin_input("没有可播地址。"));
    }
    if !url.starts_with("https://") {
        return Err(BizError::plugin_input("播放地址只接受 HTTPS。"));
    }
    let host = cms_host(url);
    if is_inline_playlist_url(url) && host == "inline.holyvideo.invalid" {
        return Ok(url.to_string());
    }
    if blocked_host(&host) {
        return Err(BizError::plugin_input("播放地址不能指向内网或本机。"));
    }
    Ok(url.to_string())
}

pub fn plugin_cache_query(raw: &str, sort: &str) -> String {
    let order = sort.trim();
    if order.is_empty() { raw.to_string() } else { format!("{}\u{1f}{}", raw, order) }
}

pub fn plugin_cache_vod(vod_id: &str, stream: &str) -> String {
    if stream == "post" { format!("post:{}", vod_id) } else { vod_id.to_string() }
}

pub fn plugin_json_quote(text: &str) -> String {
    let mut out = String::with_capacity(text.len() + 2);
    out.push('"');
    for ch in text.chars() {
        match ch {
            '\\' => out.push_str("\\\\"),
            '"' => out.push_str("\\\""),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            '\x08' => out.push_str("\\b"),
            '\x0C' => out.push_str("\\f"),
            c if (c as u32) < 0x20 => {
                out.push_str(&format!("\\u{:04x}", c as u32));
            }
            other => out.push(other),
        }
    }
    out.push('"');
    out
}

pub fn plugin_split_lines(raw: &str) -> Vec<String> {
    let bytes = raw.as_bytes();
    let mut out = Vec::new();
    let mut start = 0usize;
    let mut i = 0usize;
    let push = |slice: &str, out: &mut Vec<String>| {
        let trimmed = slice.trim();
        if !trimmed.is_empty() {
            out.push(trimmed.to_string());
        }
    };
    while i < bytes.len() {
        match bytes[i] {
            b'\n' => {
                push(&raw[start..i], &mut out);
                i += 1;
                start = i;
            }
            b'\r' => {
                push(&raw[start..i], &mut out);
                if i + 1 < bytes.len() && bytes[i + 1] == b'\n' {
                    i += 2;
                } else {
                    i += 1;
                }
                start = i;
            }
            _ => i += 1,
        }
    }
    push(&raw[start..], &mut out);
    out
}

pub fn library_dedupe(rows: &[ClipEntity]) -> Vec<ClipEntity> {
    let mut ordered: Vec<&ClipEntity> = rows.iter().collect();
    ordered.sort_by(|a, b| {
        clip_can_play(b)
            .cmp(&clip_can_play(a))
            .then_with(|| b.created_at_epoch_ms.cmp(&a.created_at_epoch_ms))
    });
    let mut best: Vec<&ClipEntity> = Vec::new();
    let mut seen: HashSet<&str> = HashSet::new();
    for row in ordered {
        if seen.insert(row.item_key.as_str()) {
            best.push(row);
        }
    }
    best.sort_by(|a, b| {
        b.created_at_epoch_ms
            .cmp(&a.created_at_epoch_ms)
            .then_with(|| a.sort_index.cmp(&b.sort_index))
    });
    best.into_iter().cloned().collect()
}

pub fn library_side_shelf(platform: &str) -> bool {
    platform == "maccms" || platform == "plugin" || platform == "park"
}

#[derive(Debug, Clone, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct CatalogChoice {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub file_name: String,
    #[serde(default)]
    pub bundled: bool,
}

pub fn library_preferred_catalog_id(catalogs: &[CatalogChoice]) -> String {
    if let Some(found) = catalogs.iter().find(|choice| {
        choice.name.contains("奶咪")
            || choice.file_name.to_lowercase().contains("naimi")
            || choice.id.contains("奶咪")
    }) {
        return found.id.clone();
    }
    if let Some(bundled) = catalogs.iter().find(|choice| choice.bundled) {
        return bundled.id.clone();
    }
    "all".to_string()
}

pub fn cms_cache_retriable(cancellation: bool, timeout: bool, network: bool, cms_error: bool, recoverable: bool) -> bool {
    if cancellation {
        return false;
    }
    if timeout || network {
        return true;
    }
    if cms_error {
        return false;
    }
    recoverable
}

// ---------- Payload/result entry points ----------

pub fn telegram_document_payload(payload: &Value) -> BizResult<Value> {
    let videos: Vec<TelegramVideoMessage> = serde_json::from_value(
        payload.get("videos").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("videos payload: {}", e)))?;
    Ok(Value::String(telegram_document(
        payload.get("title").and_then(Value::as_str).unwrap_or(""),
        payload.get("username").and_then(Value::as_str).unwrap_or(""),
        payload.get("chatId").and_then(Value::as_i64).unwrap_or(0),
        &videos,
    )))
}

pub fn telegram_cover_media_key_payload(payload: &Value) -> BizResult<Value> {
    let videos: Vec<TelegramVideoMessage> = serde_json::from_value(
        payload.get("videos").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("videos payload: {}", e)))?;
    Ok(Value::String(telegram_cover_media_key(&videos)))
}

pub fn pikpak_document_payload(payload: &Value) -> BizResult<Value> {
    let videos: Vec<PikPakNode> = serde_json::from_value(
        payload.get("videos").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("videos payload: {}", e)))?;
    Ok(Value::String(pikpak_document(
        payload.get("title").and_then(Value::as_str).unwrap_or(""),
        payload.get("accountId").and_then(Value::as_str).unwrap_or(""),
        payload.get("folderId").and_then(Value::as_str).unwrap_or(""),
        payload.get("folderPath").and_then(Value::as_str).unwrap_or(""),
        &videos,
    )))
}

pub fn pikpak_qualities_payload(payload: &Value) -> BizResult<Vec<PikPakQuality>> {
    serde_json::from_value(payload.get("options").cloned().unwrap_or(Value::Array(Vec::new())))
        .map_err(|e| BizError::native(format!("options payload: {}", e)))
}

pub fn pikpak_drafts_payload(payload: &Value) -> BizResult<Vec<PikPakVariantDraft>> {
    serde_json::from_value(payload.get("drafts").cloned().unwrap_or(Value::Array(Vec::new())))
        .map_err(|e| BizError::native(format!("drafts payload: {}", e)))
}

pub fn refresh_write_payload(payload: &Value) -> BizResult<Value> {
    let existing: Vec<ClipEntity> = serde_json::from_value(
        payload.get("existing").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("existing payload: {}", e)))?;
    let incoming: Vec<ClipEntity> = serde_json::from_value(
        payload.get("incoming").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("incoming payload: {}", e)))?;
    let complete = payload.get("complete").and_then(Value::as_bool).unwrap_or(false);
    let kind = payload.get("kind").and_then(Value::as_str).unwrap_or("");
    let write = refresh_write_for(&existing, &incoming, complete, kind);
    let mut map = Map::new();
    map.insert(
        "clips".into(),
        match write.clips {
            Some(clips) => serde_json::to_value(clips).map_err(|e| BizError::native(e.to_string()))?,
            None => Value::Null,
        },
    );
    map.insert("removed".into(), Value::from(write.removed));
    Ok(Value::Object(map))
}

pub fn refresh_row_after_payload(payload: &Value) -> BizResult<Value> {
    let catalog: CatalogExportInput = serde_json::from_value(
        payload.get("catalog").cloned().unwrap_or(Value::Null),
    )
    .map_err(|e| BizError::native(format!("catalog payload: {}", e)))?;
    let clips: Vec<ClipEntity> = serde_json::from_value(
        payload.get("clips").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("clips payload: {}", e)))?;
    let now = payload.get("now").and_then(Value::as_i64).unwrap_or(0);
    let next = refresh_row_after(&catalog, &clips, now);
    serde_json::to_value(next).map_err(|e| BizError::native(e.to_string()))
}

pub fn refresh_note_payload(payload: &Value) -> BizResult<Value> {
    let progress: BatchProgress = serde_json::from_value(
        payload.get("progress").cloned().unwrap_or(Value::Null),
    )
    .map_err(|e| BizError::native(format!("progress payload: {}", e)))?;
    let kind = payload.get("kind").and_then(Value::as_str).unwrap_or("");
    let next = refresh_note(&progress, kind)?;
    serde_json::to_value(next).map_err(|e| BizError::native(e.to_string()))
}

pub fn library_dedupe_payload(payload: &Value) -> BizResult<Value> {
    let rows: Vec<ClipEntity> = serde_json::from_value(
        payload.get("rows").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("rows payload: {}", e)))?;
    serde_json::to_value(library_dedupe(&rows)).map_err(|e| BizError::native(e.to_string()))
}

// ---------- Proxy decision ----------

pub struct ProxyDecision {
    pub kind: &'static str,
    pub host: String,
    pub port: i32,
}

pub fn proxy_decide(
    https: bool,
    socks_host: &str,
    socks_port: i32,
    http_host: &str,
    http_port: i32,
    https_host: &str,
    https_port: i32,
    selected: &[(String, bool, String, i32)],
) -> ProxyDecision {
    if !is_blank(socks_host) && (1..=65535).contains(&socks_port) {
        return ProxyDecision { kind: "socks", host: socks_host.trim().to_string(), port: socks_port };
    }
    for (kind, has_address, host, port) in selected {
        if kind == "socks" && *has_address {
            let trimmed = host.trim();
            if !trimmed.is_empty() {
                let chosen = if (1..=65535).contains(port) { *port } else { 1080 };
                return ProxyDecision { kind: "socks", host: trimmed.to_string(), port: chosen };
            }
        }
    }
    for (kind, has_address, host, port) in selected {
        if kind == "http" && *has_address {
            let trimmed = host.trim();
            if !trimmed.is_empty() {
                let chosen = if (1..=65535).contains(port) { *port } else { 80 };
                return ProxyDecision { kind: "http", host: trimmed.to_string(), port: chosen };
            }
        }
    }
    let property_host = if https && !is_blank(https_host) { https_host } else { http_host };
    let property_port = if https && !is_blank(https_host) { https_port } else { http_port };
    if !is_blank(property_host) && (1..=65535).contains(&property_port) {
        return ProxyDecision {
            kind: "http",
            host: property_host.trim().to_string(),
            port: property_port,
        };
    }
    ProxyDecision { kind: "none", host: String::new(), port: 0 }
}
