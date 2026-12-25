use crate::error::BizResult;
use crate::json_compat::{
    cmp_utf16, content_or_null, encode_compact, json_int_or_null, kotlin_double_or_null,
    kotlin_int_or_null, utf16_len, JMap,
};
use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::cmp::Ordering;
use std::sync::OnceLock;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct SourceVariant {
    pub url: String,
    #[serde(default)]
    pub width: i32,
    #[serde(default)]
    pub height: i32,
    #[serde(default)]
    pub bit_rate: i32,
    #[serde(default)]
    pub content_type: String,
    #[serde(default)]
    pub label: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct QualityTier {
    pub kind: String,
    #[serde(default)]
    pub value: i32,
}

pub const MAX: &str = "max";
pub const SIDE: &str = "side";
pub const RATE: &str = "rate";

impl QualityTier {
    pub fn highest() -> Self {
        Self { kind: MAX.into(), value: 0 }
    }
    pub fn decode(raw: Option<&str>) -> Self {
        let text = raw.unwrap_or("").trim();
        if text.is_empty() || text == MAX {
            return Self::highest();
        }
        let (kind, rest) = match text.split_once(':') {
            Some((k, v)) => (k, v),
            None => (text, ""),
        };
        let Some(value) = kotlin_int_or_null(rest) else {
            return Self::highest();
        };
        if value <= 0 || (kind != SIDE && kind != RATE) {
            return Self::highest();
        }
        Self { kind: kind.to_string(), value }
    }
    pub fn encode(&self) -> String {
        match self.kind.as_str() {
            SIDE => format!("{}:{}", SIDE, self.value),
            RATE => format!("{}:{}", RATE, self.value),
            _ => MAX.to_string(),
        }
    }
}

impl SourceVariant {
    pub fn short_side(&self) -> i32 {
        if self.width > 0 && self.height > 0 {
            self.width.min(self.height)
        } else if self.width > 0 {
            self.width
        } else {
            self.height
        }
    }
    pub fn pixel_count(&self) -> i64 {
        if self.width > 0 && self.height > 0 {
            self.width as i64 * self.height as i64
        } else {
            0
        }
    }
    pub fn playlist(&self) -> bool {
        let content_type = self.content_type.to_lowercase();
        let url = self.url.to_lowercase();
        content_type.contains("mpegurl")
            || content_type.contains("dash")
            || url.contains(".m3u8")
            || url.contains(".mpd")
    }
    pub fn audio_only(&self) -> bool {
        self.content_type.to_lowercase().starts_with("audio")
    }
}

fn size_in_url() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"/([0-9]{2,5})x([0-9]{2,5})/").unwrap())
}

pub fn clean_label(raw: &str) -> String {
    let text = raw.trim();
    if text.is_empty() || utf16_len(text) > 24 {
        return String::new();
    }
    if text.contains("://") || text.contains('/') {
        return String::new();
    }
    let lower = text.to_lowercase();
    if lower == "video" || lower == "mp4" || lower == "hls" {
        return String::new();
    }
    text.to_string()
}

fn retained(url: &str) -> bool {
    url.starts_with("http://") || url.starts_with("https://") || url.starts_with("holyvideo-pp://")
}

fn enrich(variant: SourceVariant) -> SourceVariant {
    if variant.width > 0 && variant.height > 0 {
        return variant;
    }
    let Some(captures) = size_in_url().captures(&variant.url) else {
        return variant;
    };
    let width = if variant.width > 0 {
        variant.width
    } else {
        captures.get(1).and_then(|m| m.as_str().parse::<i32>().ok()).unwrap_or(0)
    };
    let height = if variant.height > 0 {
        variant.height
    } else {
        captures.get(2).and_then(|m| m.as_str().parse::<i32>().ok()).unwrap_or(0)
    };
    SourceVariant { width, height, ..variant }
}

fn richer(first: SourceVariant, second: SourceVariant) -> SourceVariant {
    SourceVariant {
        url: first.url,
        width: first.width.max(second.width),
        height: first.height.max(second.height),
        bit_rate: first.bit_rate.max(second.bit_rate),
        content_type: if !first.content_type.trim().is_empty() { first.content_type } else { second.content_type },
        label: if !first.label.trim().is_empty() { first.label } else { second.label },
    }
}

fn rank_cmp(a: &SourceVariant, b: &SourceVariant) -> Ordering {
    b.pixel_count()
        .cmp(&a.pixel_count())
        .then_with(|| b.short_side().cmp(&a.short_side()))
        .then_with(|| b.bit_rate.cmp(&a.bit_rate))
        .then_with(|| cmp_utf16(&a.url, &b.url))
}

pub fn normalize(
    raw: Vec<SourceVariant>,
    best_url: &str,
    width: i32,
    height: i32,
    bit_rate: i32,
) -> Vec<SourceVariant> {
    fn add_variant(merged: &mut Vec<(String, SourceVariant)>, variant: SourceVariant) {
        let enriched = enrich(variant);
        if !retained(&enriched.url) {
            return;
        }
        if let Some((_, previous)) = merged.iter_mut().find(|(url, _)| url == &enriched.url) {
            *previous = richer(previous.clone(), enriched);
        } else {
            merged.push((enriched.url.clone(), enriched));
        }
    }
    let mut merged: Vec<(String, SourceVariant)> = Vec::new();
    for variant in raw {
        add_variant(&mut merged, variant);
    }
    if (best_url.starts_with("http://") || best_url.starts_with("https://"))
        && !merged.iter().any(|(url, _)| url == best_url)
    {
        add_variant(
            &mut merged,
            SourceVariant {
                url: best_url.to_string(),
                width,
                height,
                bit_rate,
                content_type: "video/mp4".into(),
                label: String::new(),
            },
        );
    }
    if let Some((_, current)) = merged.iter_mut().find(|(url, _)| url == best_url) {
        current.width = if current.width > 0 { current.width } else { width.max(0) };
        current.height = if current.height > 0 { current.height } else { height.max(0) };
        current.bit_rate = if current.bit_rate > 0 { current.bit_rate } else { bit_rate.max(0) };
        if current.content_type.trim().is_empty() {
            current.content_type = "video/mp4".into();
        }
    }
    let values: Vec<SourceVariant> = merged.into_iter().map(|(_, v)| v).collect();
    let progressive: Vec<SourceVariant> = values
        .iter()
        .filter(|v| !v.playlist() && !v.audio_only())
        .cloned()
        .collect();
    let mut chosen = if !progressive.is_empty() {
        progressive
    } else {
        values.into_iter().filter(|v| !v.audio_only()).collect()
    };
    chosen.sort_by(rank_cmp);
    chosen
}

fn playable_reference(url: &str) -> bool {
    if url.starts_with("http://") || url.starts_with("https://") {
        return true;
    }
    if url.starts_with("holyvideo-pp://") {
        return true;
    }
    let Some(rest) = url.strip_prefix("holyvideo-tg://") else {
        return false;
    };
    let first = rest.split('/').next().unwrap_or("");
    kotlin_int_or_null(first).map(|v| v > 0).unwrap_or(false)
}

pub fn select(variants: &[SourceVariant], tier: &QualityTier) -> Option<SourceVariant> {
    let filtered: Vec<SourceVariant> = variants
        .iter()
        .filter(|v| v.url.starts_with("http://") || v.url.starts_with("https://"))
        .cloned()
        .collect();
    choose(&filtered, tier)
}

pub fn choose(variants: &[SourceVariant], tier: &QualityTier) -> Option<SourceVariant> {
    let mut ranked: Vec<SourceVariant> = variants
        .iter()
        .filter(|v| playable_reference(&v.url))
        .cloned()
        .collect();
    ranked.sort_by(rank_cmp);
    if ranked.is_empty() {
        return None;
    }
    if tier.kind == MAX || tier.value <= 0 {
        return ranked.first().cloned();
    }
    if tier.kind == SIDE {
        let sized: Vec<SourceVariant> = ranked.iter().filter(|v| v.short_side() > 0).cloned().collect();
        let pool = if sized.is_empty() { ranked } else { sized };
        let mut best: Option<SourceVariant> = None;
        for candidate in pool {
            let replace = match &best {
                None => true,
                Some(current) => {
                    let cand_diff = (candidate.short_side() as i64 - tier.value as i64).abs();
                    let curr_diff = (current.short_side() as i64 - tier.value as i64).abs();
                    let c1 = cand_diff.cmp(&curr_diff);
                    let ord = c1
                        .then_with(|| current.pixel_count().cmp(&candidate.pixel_count()))
                        .then_with(|| current.bit_rate.cmp(&candidate.bit_rate));
                    ord == Ordering::Less
                }
            };
            if replace {
                best = Some(candidate);
            }
        }
        return best;
    }
    if tier.kind == RATE {
        let rated: Vec<SourceVariant> = ranked.iter().filter(|v| v.bit_rate > 0).cloned().collect();
        let pool = if rated.is_empty() { ranked } else { rated };
        let mut best: Option<SourceVariant> = None;
        for candidate in pool {
            let replace = match &best {
                None => true,
                Some(current) => {
                    let cand_diff = (candidate.bit_rate as i64 - tier.value as i64).abs();
                    let curr_diff = (current.bit_rate as i64 - tier.value as i64).abs();
                    let c1 = cand_diff.cmp(&curr_diff);
                    let ord = c1.then_with(|| current.pixel_count().cmp(&candidate.pixel_count()));
                    ord == Ordering::Less
                }
            };
            if replace {
                best = Some(candidate);
            }
        }
        return best;
    }
    ranked.first().cloned()
}

pub fn encode(variants: &[SourceVariant]) -> String {
    if variants.is_empty() {
        return String::new();
    }
    let array: Vec<Value> = variants
        .iter()
        .map(|variant| {
            let mut map: JMap = JMap::new();
            map.insert("url".into(), Value::String(variant.url.clone()));
            map.insert("width".into(), Value::from(variant.width));
            map.insert("height".into(), Value::from(variant.height));
            map.insert("bitRate".into(), Value::from(variant.bit_rate));
            map.insert("contentType".into(), Value::String(variant.content_type.clone()));
            map.insert("label".into(), Value::String(variant.label.clone()));
            Value::Object(map)
        })
        .collect();
    encode_compact(&Value::Array(array))
}

fn variant_primitive(obj: &JMap, key: &str) -> String {
    match obj.get(key) {
        Some(v) if !v.is_object() && !v.is_array() => content_or_null(Some(v)).unwrap_or_default(),
        _ => String::new(),
    }
}

fn variant_int(obj: &JMap, key: &str) -> i32 {
    let Some(value) = obj.get(key) else { return 0 };
    if value.is_object() || value.is_array() {
        return 0;
    }
    if let Some(v) = json_int_or_null(Some(value)) {
        return v;
    }
    let primitive = content_or_null(Some(value)).unwrap_or_default();
    if let Some(v) = kotlin_int_or_null(&primitive) {
        return v;
    }
    if let Some(d) = kotlin_double_or_null(&primitive) {
        return d as i32;
    }
    0
}

pub fn decode_strict(raw: Option<&str>) -> BizResult<Vec<SourceVariant>> {
    let text = raw.unwrap_or("").trim();
    if text.is_empty() || text == "[]" {
        return Ok(Vec::new());
    }
    let Value::Array(items) = serde_json::from_str::<Value>(text)
        .map_err(|_| crate::error::BizError::fallback("lenient source variants json"))?
    else {
        return Ok(Vec::new());
    };
    Ok(decode_items(items))
}

pub fn decode(raw: Option<&str>) -> Vec<SourceVariant> {
    let text = raw.unwrap_or("").trim();
    if text.is_empty() || text == "[]" {
        return Vec::new();
    }
    let Ok(Value::Array(items)) = serde_json::from_str::<Value>(text) else {
        return Vec::new();
    };
    decode_items(items)
}

fn decode_items(items: Vec<Value>) -> Vec<SourceVariant> {
    let mut out = Vec::new();
    for item in items {
        let Some(obj) = item.as_object() else { continue };
        let url = variant_primitive(obj, "url");
        if url.trim().is_empty() {
            continue;
        }
        out.push(SourceVariant {
            url,
            width: variant_int(obj, "width"),
            height: variant_int(obj, "height"),
            bit_rate: variant_int(obj, "bitRate"),
            content_type: variant_primitive(obj, "contentType"),
            label: clean_label(&variant_primitive(obj, "label")),
        });
    }
    out
}

pub fn normalize_json(payload: &Value) -> BizResult<Value> {
    let raw: Vec<SourceVariant> = serde_json::from_value(payload.get("raw").cloned().unwrap_or(Value::Array(Vec::new())))
        .map_err(|e| crate::error::BizError::native(format!("source variants payload: {}", e)))?;
    let best_url = payload.get("bestUrl").and_then(Value::as_str).unwrap_or("");
    let width = payload.get("width").and_then(Value::as_i64).unwrap_or(0) as i32;
    let height = payload.get("height").and_then(Value::as_i64).unwrap_or(0) as i32;
    let bit_rate = payload.get("bitRate").and_then(Value::as_i64).unwrap_or(0) as i32;
    let out = normalize(raw, best_url, width, height, bit_rate);
    serde_json::to_value(out).map_err(|e| crate::error::BizError::native(e.to_string()))
}
