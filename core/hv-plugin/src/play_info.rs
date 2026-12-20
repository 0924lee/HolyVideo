use std::collections::BTreeMap;

use serde_json::Value;

/// QuickJS 插件 `playback` 返回值的解析结果（对照 Android `PluginPlayResult.kt`）。
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PluginPlayQuality {
    pub id: String,
    pub label: String,
    pub url: String,
    pub is_default: bool,
    pub is_auto: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PluginPlayResult {
    pub url: String,
    pub headers: BTreeMap<String, String>,
    pub qualities: Vec<PluginPlayQuality>,
    pub hevc_url: String,
}

pub struct PluginPlayInfo;

impl PluginPlayInfo {
    pub fn parse(text: &str, _source_id: &str) -> PluginPlayResult {
        let root: Value = serde_json::from_str(text).unwrap_or_else(|_| Value::Object(Default::default()));
        let empty = serde_json::Map::new();
        let object = root.as_object().unwrap_or(&empty);
        let data = object
            .get("data")
            .and_then(Value::as_object)
            .unwrap_or(object);
        let streams = data.get("streams").and_then(Value::as_object);
        let mut main = streams
            .and_then(|streams| streams.get("main"))
            .and_then(scalar)
            .unwrap_or_default();
        if main.is_empty() {
            main = data.get("video_url").and_then(scalar)
                .filter(|text| !text.is_empty())
                .unwrap_or_default();
        }
        if main.is_empty() {
            main = data.get("url").and_then(scalar)
                .filter(|text| !text.is_empty())
                .unwrap_or_default();
        }
        let mut hevc = streams
            .and_then(|streams| streams.get("hevc"))
            .and_then(scalar)
            .unwrap_or_default();
        if hevc.is_empty() {
            hevc = data.get("video_url_hevc").and_then(scalar)
                .filter(|text| !text.is_empty())
                .unwrap_or_default();
        }
        let qualities = data
            .get("qualities")
            .and_then(Value::as_array)
            .map(|array| Self::parse_qualities(array))
            .unwrap_or_default();
        if main.is_empty() {
            main = Self::pick_quality_url(&qualities);
        }
        let headers = data
            .get("headers")
            .and_then(Value::as_object)
            .map(sanitize_headers)
            .unwrap_or_default();
        let mut hevc_url = hevc;
        if main.is_empty() {
            main = hevc_url.clone();
        }
        if hevc_url == main {
            hevc_url.clear();
        }
        PluginPlayResult {
            url: main,
            headers,
            qualities,
            hevc_url,
        }
    }

    pub fn parse_qualities(array: &[Value]) -> Vec<PluginPlayQuality> {
        let mut out = Vec::new();
        for element in array.iter().take(16) {
            let Some(obj) = element.as_object() else {
                continue;
            };
            let id = obj.get("id").and_then(scalar)
                .filter(|s| !s.is_empty())
                .or_else(|| obj.get("key").and_then(scalar).filter(|s| !s.is_empty()))
                .or_else(|| obj.get("name").and_then(scalar).filter(|s| !s.is_empty()))
                .unwrap_or_default();
            let label = obj.get("label").and_then(scalar)
                .filter(|s| !s.is_empty())
                .or_else(|| obj.get("name").and_then(scalar).filter(|s| !s.is_empty()))
                .unwrap_or_else(|| {
                    if id.is_empty() {
                        "画质".to_string()
                    } else {
                        id.clone()
                    }
                });
            let mut url = obj.get("url").and_then(scalar).unwrap_or_default();
            if url.is_empty() {
                url = obj.get("video_url").and_then(scalar).unwrap_or_default();
            }
            if url.is_empty() {
                if let Some(streams) = obj.get("streams").and_then(Value::as_object) {
                    url = streams.get("main").and_then(scalar)
                        .filter(|s| !s.is_empty())
                        .or_else(|| streams.get("hevc").and_then(scalar))
                        .unwrap_or_default();
                }
            }
            let is_default = flag(obj.get("default")) || flag(obj.get("isDefault"));
            let is_auto = flag(obj.get("auto"))
                || flag(obj.get("isAuto"))
                || label.eq_ignore_ascii_case("auto")
                || id.eq_ignore_ascii_case("auto");
            let playlist = obj.get("playlist").and_then(scalar).unwrap_or_default();
            let final_url = if url.starts_with("https://") {
                url
            } else if !playlist.is_empty() {
                String::new()
            } else {
                url
            };
            if id.is_empty() && final_url.is_empty() && playlist.is_empty() {
                continue;
            }
            out.push(PluginPlayQuality {
                id: if id.is_empty() {
                    format!("q{}", out.len())
                } else {
                    id
                },
                label,
                url: final_url,
                is_default,
                is_auto,
            });
        }
        out
    }

    pub fn pick_quality_url(qualities: &[PluginPlayQuality]) -> String {
        if qualities.is_empty() {
            return String::new();
        }
        for predicate in [
            |q: &PluginPlayQuality| q.is_default && q.url.starts_with("https://"),
            |q: &PluginPlayQuality| q.is_auto && q.url.starts_with("https://"),
            |q: &PluginPlayQuality| q.url.starts_with("https://"),
            |q: &PluginPlayQuality| !q.url.is_empty(),
        ] {
            if let Some(found) = qualities.iter().find(|quality| predicate(quality)) {
                return found.url.clone();
            }
        }
        String::new()
    }

    pub fn headers(obj: &serde_json::Map<String, Value>) -> BTreeMap<String, String> {
        sanitize_headers(obj)
    }
}

fn scalar(value: &Value) -> Option<String> {
    match value {
        Value::String(text) => Some(text.trim().to_string()),
        Value::Number(number) => Some(number.to_string()),
        _ => None,
    }
}

fn flag(value: Option<&Value>) -> bool {
    match value {
        Some(Value::Bool(flag)) => *flag,
        Some(Value::String(text)) => text.eq_ignore_ascii_case("true") || text == "1",
        Some(Value::Number(number)) => number.as_i64() == Some(1),
        _ => false,
    }
}

fn forbidden(value: &str) -> bool {
    let lower = value.to_lowercase();
    lower.contains("x.com") || lower.contains("twitter.com")
}

fn sanitize_headers(map: &serde_json::Map<String, Value>) -> BTreeMap<String, String> {
    let mut out = BTreeMap::new();
    for canonical in ["Referer", "User-Agent", "Origin"] {
        let value = map.get(canonical).and_then(scalar)
            .filter(|s| !s.is_empty())
            .or_else(|| {
                map.iter()
                    .find(|(key, _)| key.eq_ignore_ascii_case(canonical))
                    .and_then(|(_, value)| scalar(value))
                    .filter(|s| !s.is_empty())
            })
            .map(|s| s.trim().to_string());
        let Some(value) = value else { continue };
        if canonical == "Referer" || canonical == "Origin" {
            if forbidden(&value) {
                continue;
            }
            if !value.starts_with("https://") && !value.starts_with("http://") {
                continue;
            }
        }
        if canonical == "User-Agent" {
            if value.len() > 256 || value.chars().any(|c| c < ' ' || c > '~') {
                continue;
            }
        }
        out.insert(canonical.to_string(), value);
    }
    out
}
