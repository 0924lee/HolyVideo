use std::collections::HashMap;

use hv_model::SourceVariant;
use serde_json::{json, Map, Value};

use crate::refs::PikPakPlayback;
use crate::refs::PikPakRef;

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakVariantDraft {
    pub media_id: Option<String>,
    pub label: String,
    pub width: i32,
    pub height: i32,
    pub bit_rate: i32,
    pub original: bool,
}

impl PikPakVariantDraft {
    pub fn original(label: impl Into<String>, width: i32, height: i32) -> Self {
        Self {
            media_id: None,
            label: label.into(),
            width,
            height,
            bit_rate: 0,
            original: true,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakNode {
    pub id: String,
    pub name: String,
    pub folder: bool,
    pub mime: String,
    pub extension: String,
    pub size: i64,
    pub hash: String,
    pub thumbnail: String,
    pub duration_sec: i64,
    pub width: i32,
    pub height: i32,
    pub variants: Vec<PikPakVariantDraft>,
}

/// 质量档位选择。与 Android `QualityTier` 的语义一致。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PikPakTier {
    Max,
    Side(i32),
    Rate(i32),
}

impl PikPakTier {
    pub fn decode(raw: &str) -> Self {
        let text = raw.trim();
        if text.is_empty() || text == "max" {
            return PikPakTier::Max;
        }
        let Some((kind, value)) = text.split_once(':') else {
            return PikPakTier::Max;
        };
        let Ok(value) = value.trim().parse::<i32>() else {
            return PikPakTier::Max;
        };
        if value <= 0 {
            return PikPakTier::Max;
        }
        match kind.trim() {
            "side" => PikPakTier::Side(value),
            "rate" => PikPakTier::Rate(value),
            _ => PikPakTier::Max,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PikPakQuality {
    pub media_id: Option<String>,
    pub label: String,
    pub width: i32,
    pub height: i32,
    pub bit_rate: i32,
    pub original: bool,
}

impl PikPakQuality {
    pub fn short_side(&self) -> i32 {
        let side = if self.width > 0 && self.height > 0 {
            self.width.min(self.height)
        } else if self.width > 0 {
            self.width
        } else {
            self.height
        };
        if side > 0 {
            side
        } else {
            side_from_label(&self.label)
        }
    }

    pub fn pixel_count(&self) -> i64 {
        if self.width > 0 && self.height > 0 {
            self.width as i64 * self.height as i64
        } else {
            0
        }
    }

    pub fn variant(&self, gcid: &str, file_id: &str) -> SourceVariant {
        SourceVariant {
            url: PikPakPlayback::stream_url(gcid, file_id, self.media_id.as_deref()),
            width: self.width,
            height: self.height,
            bit_rate: self.bit_rate,
            content_type: if self.original {
                "video/mp4".to_string()
            } else {
                "video/mp2t".to_string()
            },
            label: self.label.clone(),
            media_id: self.media_id.clone(),
            original: self.original,
            extra: Map::new(),
        }
    }
}

fn side_from_label(label: &str) -> i32 {
    let re = regex::Regex::new(r"(\d{3,4})\s*[pP]").expect("pikpak label regex");
    re.captures(label)
        .and_then(|captures| captures.get(1))
        .and_then(|m| m.as_str().parse::<i32>().ok())
        .unwrap_or(0)
}

fn rank_quality(a: &PikPakQuality, b: &PikPakQuality) -> std::cmp::Ordering {
    b.pixel_count()
        .cmp(&a.pixel_count())
        .then_with(|| b.short_side().cmp(&a.short_side()))
        .then_with(|| b.bit_rate.cmp(&a.bit_rate))
        .then_with(|| b.original.cmp(&a.original))
}

pub struct PikPakQualities;

impl PikPakQualities {
    pub fn select(options: &[PikPakQuality], tier: PikPakTier) -> Option<PikPakQuality> {
        if options.is_empty() {
            return None;
        }
        let mut ranked = options.to_vec();
        ranked.sort_by(rank_quality);
        match tier {
            PikPakTier::Max => ranked.first().cloned(),
            PikPakTier::Side(target) if target > 0 => {
                let sized: Vec<PikPakQuality> =
                    ranked.iter().filter(|q| q.short_side() > 0).cloned().collect();
                let pool = if sized.is_empty() { ranked } else { sized };
                pool.into_iter().min_by(|a, b| {
                    (a.short_side() - target)
                        .abs()
                        .cmp(&(b.short_side() - target).abs())
                        .then_with(|| b.pixel_count().cmp(&a.pixel_count()))
                        .then_with(|| b.bit_rate.cmp(&a.bit_rate))
                })
            }
            PikPakTier::Rate(target) if target > 0 => {
                let rated: Vec<PikPakQuality> =
                    ranked.iter().filter(|q| q.bit_rate > 0).cloned().collect();
                let pool = if rated.is_empty() { ranked } else { rated };
                pool.into_iter().min_by(|a, b| {
                    (a.bit_rate - target)
                        .abs()
                        .cmp(&(b.bit_rate - target).abs())
                        .then_with(|| b.pixel_count().cmp(&a.pixel_count()))
                })
            }
            _ => ranked.first().cloned(),
        }
    }

    pub fn shown(
        options: &[PikPakQuality],
        tier: PikPakTier,
        started_url: Option<&str>,
    ) -> Option<PikPakQuality> {
        if let Some(started) = started_url.and_then(PikPakPlayback::parse) {
            if let Some(found) = options
                .iter()
                .find(|option| option.media_id == started.2)
            {
                return Some(found.clone());
            }
        }
        Self::select(options, tier)
    }

    pub fn as_variants(gcid: &str, file_id: &str, options: &[PikPakQuality]) -> Vec<SourceVariant> {
        options
            .iter()
            .map(|option| option.variant(gcid, file_id))
            .collect()
    }

    pub fn compact(option: &PikPakQuality) -> String {
        if option.short_side() > 0 && !option.original {
            return format!("{}p", option.short_side());
        }
        if option.original && option.short_side() > 0 {
            return format!("原文件 {}p", option.short_side());
        }
        if !option.label.trim().is_empty() {
            return option.label.clone();
        }
        if option.original {
            "原文件".to_string()
        } else {
            "清晰度".to_string()
        }
    }

    pub fn playing_label(option: &PikPakQuality) -> String {
        Self::strip_original_resolution(&Self::compact(option))
    }

    pub fn strip_original_resolution(label: &str) -> String {
        let re = regex::Regex::new(r"^原文件\s+(\d{3,4}[pP])$").expect("strip regex");
        let trimmed = label.trim();
        re.captures(trimmed)
            .and_then(|captures| captures.get(1))
            .map(|m| m.as_str().to_string())
            .unwrap_or_else(|| label.to_string())
    }

    /// 只保留 API 实际返回的档位；不会编造缺失的 720p/1080p。
    pub fn from_drafts(drafts: &[PikPakVariantDraft]) -> Vec<PikPakQuality> {
        let mut merged: Vec<PikPakQuality> = Vec::new();
        let mut index: HashMap<String, usize> = HashMap::new();
        for draft in drafts {
            let key = draft
                .media_id
                .as_deref()
                .filter(|id| !id.trim().is_empty())
                .map(|id| id.to_string())
                .unwrap_or_else(|| "origin".to_string());
            if !draft.original
                && draft
                    .media_id
                    .as_deref()
                    .map(|id| id.trim().is_empty())
                    .unwrap_or(true)
            {
                continue;
            }
            let option = PikPakQuality {
                media_id: if draft.original {
                    None
                } else {
                    draft.media_id.clone()
                },
                label: if draft.label.trim().is_empty() {
                    if draft.original {
                        "原文件".to_string()
                    } else {
                        String::new()
                    }
                } else {
                    draft.label.clone()
                },
                width: draft.width.max(0),
                height: draft.height.max(0),
                bit_rate: draft.bit_rate.max(0),
                original: draft.original,
            };
            if let Some(&position) = index.get(&key) {
                merged[position] = richer(&merged[position], &option);
            } else {
                index.insert(key, merged.len());
                merged.push(option);
            }
        }
        merged.sort_by(rank_quality);
        merged
    }
}

fn richer(first: &PikPakQuality, second: &PikPakQuality) -> PikPakQuality {
    PikPakQuality {
        media_id: first.media_id.clone().or_else(|| second.media_id.clone()),
        label: if first.label.is_empty() {
            second.label.clone()
        } else {
            first.label.clone()
        },
        width: first.width.max(second.width),
        height: first.height.max(second.height),
        bit_rate: first.bit_rate.max(second.bit_rate),
        original: first.original || second.original,
    }
}

/// 目录 JSON 写出器，字段与 Android `PikPakCatalog.document` 对齐。
pub struct PikPakCatalog;

impl PikPakCatalog {
    pub const NOTE: &'static str = "目录保存的是网盘文件编号，不是登录密码，也不是会过期的播放地址。换设备后要用同一个账号重新登录才能播。";

    pub fn document(
        title: &str,
        account_id: &str,
        folder_id: &str,
        folder_path: &str,
        videos: &[PikPakNode],
    ) -> String {
        let posts: Vec<&PikPakNode> = videos
            .iter()
            .filter(|video| !video.hash.is_empty() && !video.id.is_empty())
            .collect();
        let name = if !title.trim().is_empty() {
            title
        } else if !folder_path.trim().is_empty() {
            folder_path
        } else {
            "网盘"
        };
        let mut meta = Map::new();
        meta.insert("name".to_string(), json!(name));
        meta.insert("source".to_string(), json!("pikpak"));
        meta.insert("account".to_string(), json!(account_id));
        meta.insert("folder_id".to_string(), json!(folder_id));
        meta.insert("folder_path".to_string(), json!(folder_path));
        meta.insert("post_count".to_string(), json!(posts.len()));
        meta.insert("note".to_string(), json!(Self::NOTE));
        let post_values: Vec<Value> = posts
            .iter()
            .map(|video| post_json(video, account_id, folder_id))
            .collect();
        let root = json!({
            "meta": Value::Object(meta),
            "posts": Value::Array(post_values),
        });
        format!("{}\n", root)
    }

    /// 解析目录 JSON 为节点（供刷新/测试使用）。
    pub fn parse_document(text: &str) -> Result<Vec<PikPakNode>, crate::errors::PikPakError> {
        let value: Value = serde_json::from_str(text)
            .map_err(|error| crate::errors::PikPakError::validation(error.to_string()))?;
        let Some(posts) = value.get("posts").and_then(Value::as_array) else {
            return Ok(Vec::new());
        };
        let folder_id = value
            .get("meta")
            .and_then(|meta| meta.get("folder_id"))
            .and_then(Value::as_str)
            .unwrap_or("")
            .to_string();
        let mut out = Vec::new();
        for post in posts {
            let Some(post_obj) = post.as_object() else {
                continue;
            };
            let Some(video) = post_obj
                .get("videos")
                .and_then(Value::as_array)
                .and_then(|videos| videos.first())
                .and_then(Value::as_object)
            else {
                continue;
            };
            let pikpak = video.get("pikpak").and_then(Value::as_object);
            let gcid = pikpak
                .and_then(|p| p.get("gcid"))
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_string();
            let file_id = post_obj
                .get("id")
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_string();
            let variants: Vec<PikPakVariantDraft> = video
                .get("variants")
                .and_then(Value::as_array)
                .map(|rows| {
                    rows.iter()
                        .filter_map(|row| row.as_object())
                        .map(|row| {
                            let media_id = row
                                .get("media_id")
                                .and_then(Value::as_str)
                                .unwrap_or("")
                                .to_string();
                            let original = row
                                .get("original")
                                .and_then(Value::as_bool)
                                .unwrap_or(false);
                            PikPakVariantDraft {
                                media_id: if media_id.is_empty() {
                                    None
                                } else {
                                    Some(media_id)
                                },
                                label: row
                                    .get("label")
                                    .and_then(Value::as_str)
                                    .unwrap_or("")
                                    .to_string(),
                                width: row.get("width").and_then(Value::as_i64).unwrap_or(0) as i32,
                                height: row.get("height").and_then(Value::as_i64).unwrap_or(0) as i32,
                                bit_rate: row
                                    .get("bit_rate")
                                    .or_else(|| row.get("bitRate"))
                                    .and_then(Value::as_i64)
                                    .unwrap_or(0) as i32,
                                original,
                            }
                        })
                        .collect()
                })
                .unwrap_or_default();
            out.push(PikPakNode {
                id: file_id,
                name: post_obj
                    .get("caption")
                    .and_then(Value::as_str)
                    .unwrap_or("")
                    .to_string(),
                folder: false,
                mime: String::new(),
                extension: String::new(),
                size: 0,
                hash: gcid,
                thumbnail: video
                    .get("preview_image_url")
                    .and_then(Value::as_str)
                    .unwrap_or("")
                    .to_string(),
                duration_sec: video
                    .get("duration_ms")
                    .and_then(Value::as_i64)
                    .unwrap_or(0)
                    / 1000,
                width: video.get("width").and_then(Value::as_i64).unwrap_or(0) as i32,
                height: video.get("height").and_then(Value::as_i64).unwrap_or(0) as i32,
                variants,
            });
        }
        let _ = folder_id;
        Ok(out)
    }
}

fn post_json(video: &PikPakNode, account_id: &str, folder_id: &str) -> Value {
    let chosen = video
        .variants
        .iter()
        .find(|variant| variant.original)
        .and_then(|variant| variant.media_id.clone());
    let reference = PikPakRef::new(
        video.hash.clone(),
        video.id.clone(),
        chosen.clone(),
        folder_id.to_string(),
    );
    let mut video_json = Map::new();
    video_json.insert("media_type".to_string(), json!("pikpak"));
    video_json.insert("media_key".to_string(), json!(reference.media_key()));
    video_json.insert(
        "duration_ms".to_string(),
        json!(video.duration_sec.max(0) * 1000),
    );
    video_json.insert("width".to_string(), json!(video.width.max(0)));
    video_json.insert("height".to_string(), json!(video.height.max(0)));
    if video.thumbnail.starts_with("http://") || video.thumbnail.starts_with("https://") {
        video_json.insert("preview_image_url".to_string(), json!(video.thumbnail));
    }
    let mut pikpak = Map::new();
    pikpak.insert("gcid".to_string(), json!(video.hash));
    pikpak.insert("file_id".to_string(), json!(video.id));
    pikpak.insert("folder_id".to_string(), json!(folder_id));
    if let Some(media_id) = &chosen {
        if !media_id.is_empty() {
            pikpak.insert("media_id".to_string(), json!(media_id));
        }
    }
    video_json.insert("pikpak".to_string(), Value::Object(pikpak));
    let drafts: Vec<&PikPakVariantDraft> = if video.variants.is_empty() {
        Vec::new()
    } else {
        video.variants.iter().collect()
    };
    let variant_values: Vec<Value> = if drafts.is_empty() {
        vec![json!({
            "label": "原文件",
            "media_id": "",
            "width": video.width.max(0),
            "height": video.height.max(0),
            "bit_rate": 0,
            "original": true,
        })]
    } else {
        drafts
            .into_iter()
            .map(|variant| {
                json!({
                    "label": variant.label,
                    "media_id": variant.media_id.clone().unwrap_or_default(),
                    "width": variant.width,
                    "height": variant.height,
                    "bit_rate": variant.bit_rate,
                    "original": variant.original,
                })
            })
            .collect()
    };
    video_json.insert("variants".to_string(), Value::Array(variant_values));

    json!({
        "account": account_id,
        "id": video.id,
        "caption": video.name,
        "videos": [Value::Object(video_json)],
    })
}
