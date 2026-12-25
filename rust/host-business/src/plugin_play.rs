use crate::cms_urls::{cms_host, parse_java_uri};
use crate::error::{BizError, BizResult};
use crate::json_compat::{
    content_or_null, json_bool_or_null, scalar, utf16_len, JMap,
};
use crate::plugin_pages::java_uri_resolve;
use base64::Engine;
use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::sync::OnceLock;

pub const PATH_MARK: &str = "/__holyvideo_inline__/";
pub const MAX_MAIN_BYTES: usize = 1024 * 1024;
pub const MAX_CHILD_BYTES: usize = 512 * 1024;
pub const MAX_CHILDREN: usize = 16;
pub const MAX_TOTAL_BYTES: usize = 2 * 1024 * 1024;
pub const DETACHED_ORIGIN: &str = "https://inline.holyvideo.invalid";
pub const DEFAULT_CONTENT_TYPE: &str = "application/vnd.apple.mpegurl";

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct InlineEntry {
    pub url: String,
    pub body: String,
    #[serde(default)]
    pub content_type: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct InlineRegistration {
    pub url: String,
    pub entries: Vec<InlineEntry>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PlayQuality {
    pub id: String,
    pub label: String,
    pub url: String,
    pub is_default: bool,
    pub is_auto: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PlayDecrypt {
    pub kind: String,
    pub key: Vec<u8>,
    pub kid: Option<Vec<u8>>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct HeaderEntry {
    pub name: String,
    pub value: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PluginPlayResult {
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    pub decrypt: Option<PlayDecrypt>,
    pub qualities: Vec<PlayQuality>,
    pub hevc_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PlayParseOutput {
    pub result: PluginPlayResult,
    pub entries: Vec<InlineEntry>,
}

fn origin_of(url: &str) -> Option<String> {
    let uri = parse_java_uri(url.trim()).ok()?;
    let host = uri.host.clone().unwrap_or_default().trim().to_string();
    if host.is_empty() {
        return None;
    }
    let scheme = uri.scheme.clone().unwrap_or_default().to_lowercase();
    if scheme != "https" && scheme != "http" {
        return None;
    }
    let default_port = if scheme == "https" { 443 } else { 80 };
    if uri.port > 0 && uri.port != default_port {
        Some(format!("{}://{}:{}", scheme, host, uri.port))
    } else {
        Some(format!("{}://{}", scheme, host))
    }
}

fn kotlin_split_lines(playlist: &str) -> Vec<String> {
    let mut out = Vec::new();
    let mut current = String::new();
    for ch in playlist.chars() {
        if ch == '\n' || ch == '\r' {
            out.push(std::mem::take(&mut current));
        } else {
            current.push(ch);
        }
    }
    out.push(current);
    out
}

fn uri_attr_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r#"URI="([^"]+)""#).unwrap())
}

fn inline_key_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^[A-Za-z0-9._-]{1,64}$").unwrap())
}

fn rewrite_playlist(
    playlist: &str,
    base_url: Option<&str>,
    child_urls: &[(String, String)],
) -> String {
    let cleaned = playlist.replace('\u{FEFF}', "");
    let lines = kotlin_split_lines(&cleaned);
    let uri_re = uri_attr_re();
    let mut out: Vec<String> = Vec::with_capacity(lines.len());
    for raw in lines {
        let line = raw.trim_end().to_string();
        let trimmed = line.trim();
        if trimmed.is_empty() {
            out.push(line);
            continue;
        }
        if !child_urls.is_empty() {
            if let Some((_, url)) = child_urls.iter().find(|(key, _)| key == trimmed) {
                out.push(url.clone());
                continue;
            }
        }
        if trimmed.starts_with('#') && trimmed.contains("URI=\"") {
            let mut next = line.clone();
            for (key, url) in child_urls {
                next = next.replace(&format!("URI=\"{}\"", key), &format!("URI=\"{}\"", url));
            }
            if let Some(base) = base_url {
                let targets: Vec<String> = uri_re
                    .captures_iter(&next)
                    .filter_map(|captures| captures.get(1).map(|m| m.as_str().to_string()))
                    .collect();
                let mut seen: Vec<String> = Vec::new();
                for target in targets {
                    if seen.contains(&target) {
                        continue;
                    }
                    seen.push(target.clone());
                    let is_child_value = child_urls.iter().any(|(_, url)| url == &target);
                    if !is_child_value
                        && !target.starts_with("https://")
                        && !target.starts_with("http://")
                        && !target.starts_with("data:")
                    {
                        if let Some(abs) = java_uri_resolve(base, &target) {
                            next = next.replace(&format!("URI=\"{}\"", target), &format!("URI=\"{}\"", abs));
                        }
                    }
                }
            }
            out.push(next);
            continue;
        }
        if !trimmed.starts_with('#') {
            if trimmed.starts_with("https://")
                || trimmed.starts_with("http://")
                || trimmed.starts_with("data:")
            {
                out.push(trimmed.to_string());
            } else {
                let resolved = base_url.and_then(|base| java_uri_resolve(base, trimmed));
                out.push(resolved.unwrap_or_else(|| trimmed.to_string()));
            }
            continue;
        }
        out.push(line);
    }
    out.join("\n")
}

pub fn register_inline(
    playlist: &str,
    base_url: Option<&str>,
    children: &[(String, String)],
    scope: &str,
) -> BizResult<InlineRegistration> {
    let base = base_url
        .map(|b| b.trim().to_string())
        .filter(|b| b.starts_with("https://"));
    let origin = base
        .as_deref()
        .and_then(origin_of)
        .filter(|o| o.starts_with("https://"))
        .unwrap_or_else(|| DETACHED_ORIGIN.to_string());
    let resolve_base: Option<&str> = if origin == DETACHED_ORIGIN {
        None
    } else {
        base.as_deref()
    };
    let main = playlist.trim();
    if !main.starts_with("#EXTM3U") {
        return Err(BizError::plugin_input("内联播放列表必须以 #EXTM3U 开头。"));
    }
    let main_bytes = main.as_bytes();
    if main_bytes.len() > MAX_MAIN_BYTES {
        return Err(BizError::plugin_input("内联播放列表太大。"));
    }
    if children.len() > MAX_CHILDREN {
        return Err(BizError::plugin_input("内联子清单太多。"));
    }
    let mut total = main_bytes.len();
    let key_re = inline_key_re();
    let mut child_urls: Vec<(String, String)> = Vec::new();
    let mut entries: Vec<InlineEntry> = Vec::new();
    for (raw_key, raw_value) in children {
        let clean_key = raw_key.trim().to_string();
        if !key_re.is_match(&clean_key) {
            return Err(BizError::plugin_input("内联子清单键无效。"));
        }
        let body = raw_value.trim();
        if !body.starts_with("#EXTM3U") {
            return Err(BizError::plugin_input("内联子清单必须以 #EXTM3U 开头。"));
        }
        let bytes = body.as_bytes();
        if bytes.len() > MAX_CHILD_BYTES {
            return Err(BizError::plugin_input("内联子清单太大。"));
        }
        total += bytes.len();
        if total > MAX_TOTAL_BYTES {
            return Err(BizError::plugin_input("内联播放列表合计太大。"));
        }
        let child_url = format!("{}{}{}/{}.m3u8", origin, PATH_MARK, scope, clean_key);
        if let Some((_, existing_url)) = child_urls.iter_mut().find(|(k, _)| *k == clean_key) {
            *existing_url = child_url.clone();
        } else {
            child_urls.push((clean_key.clone(), child_url.clone()));
        }
        let rewritten = rewrite_playlist(body, resolve_base, &[]);
        if let Some(existing) = entries.iter_mut().find(|e| e.url == child_url) {
            existing.body = rewritten;
        } else {
            entries.push(InlineEntry {
                url: child_url,
                body: rewritten,
                content_type: DEFAULT_CONTENT_TYPE.into(),
            });
        }
    }
    let rewritten_main = rewrite_playlist(main, resolve_base, &child_urls);
    let url = format!("{}{}{}/index.m3u8", origin, PATH_MARK, scope);
    if let Some(existing) = entries.iter_mut().find(|e| e.url == url) {
        existing.body = rewritten_main;
    } else {
        entries.push(InlineEntry {
            url: url.clone(),
            body: rewritten_main,
            content_type: DEFAULT_CONTENT_TYPE.into(),
        });
    }
    Ok(InlineRegistration { url, entries })
}

fn object_of(text: &str) -> BizResult<JMap> {
    let body = text.trim();
    if body.is_empty() {
        return Ok(JMap::new());
    }
    match serde_json::from_str::<Value>(body) {
        Ok(Value::Object(map)) => Ok(map),
        Ok(_) => Ok(JMap::new()),
        Err(_) => Err(BizError::fallback("plugin play json parse")),
    }
}

fn play_flag(value: Option<&Value>) -> bool {
    let Some(value) = value else { return false };
    if value.is_object() || value.is_array() {
        return false;
    }
    json_bool_or_null(Some(value)) == Some(true)
        || content_or_null(Some(value))
            .map(|s| s.eq_ignore_ascii_case("true") || s == "1")
            .unwrap_or(false)
}

fn hex_decode(text: &str) -> Option<Vec<u8>> {
    let clean = text.trim().to_lowercase();
    if clean.len() < 2 || clean.len() % 2 != 0 {
        return None;
    }
    if !clean.chars().all(|c| c.is_ascii_hexdigit()) {
        return None;
    }
    let bytes = clean.as_bytes();
    let mut out = Vec::with_capacity(clean.len() / 2);
    let mut i = 0usize;
    while i < bytes.len() {
        let h1 = (bytes[i] as char).to_digit(16)?;
        let h2 = (bytes[i + 1] as char).to_digit(16)?;
        out.push(((h1 << 4) | h2) as u8);
        i += 2;
    }
    Some(out)
}

fn java_b64_decode(text: &str, url_safe: bool) -> Option<Vec<u8>> {
    if text.is_empty() {
        return Some(Vec::new());
    }
    // Java's basic decoders reject whitespace and malformed padding but accept
    // missing final padding when only one pad is optional (length % 4 == 2/3).
    if text.chars().any(|c| c.is_whitespace()) {
        return None;
    }
    let rem = text.len() % 4;
    if rem == 1 {
        return None;
    }
    let mut padded = text.to_string();
    if rem == 2 {
        if text.contains('=') {
            return None;
        }
        padded.push_str("==");
    } else if rem == 3 {
        if text.contains('=') {
            return None;
        }
        padded.push('=');
    }
    let engine = if url_safe {
        &base64::engine::general_purpose::URL_SAFE
    } else {
        &base64::engine::general_purpose::STANDARD
    };
    engine.decode(padded).ok()
}

fn b64_url_decode(text: &str) -> Option<Vec<u8>> {
    if text.trim().is_empty() {
        return None;
    }
    java_b64_decode(text, true)
}

fn decode_bytes(raw: &str, encoding: &str) -> Option<Vec<u8>> {
    let text = raw.trim();
    if text.is_empty() {
        return None;
    }
    let enc = encoding.trim().to_lowercase();
    match enc.as_str() {
        "" | "hex" => hex_decode(text),
        "base64" | "b64" => java_b64_decode(text, false).or_else(|| b64_url_decode(text)),
        "base64url" | "b64url" => b64_url_decode(text),
        "utf8" | "ascii" => {
            let bytes = text.as_bytes();
            if bytes.len() == 16 { Some(bytes.to_vec()) } else { None }
        }
        _ => hex_decode(text)
            .or_else(|| java_b64_decode(text, false))
            .or_else(|| b64_url_decode(text)),
    }
}

fn parse_decrypt(raw: Option<&Value>) -> Option<PlayDecrypt> {
    let items: Vec<&JMap> = match raw {
        Some(Value::Object(obj)) => vec![obj],
        Some(Value::Array(array)) => array
            .iter()
            .filter_map(Value::as_object)
            .take(8)
            .collect(),
        _ => return None,
    };
    for obj in items {
        let kind = scalar(obj.get("kind"));
        if !kind.eq_ignore_ascii_case("mp4-cenc") {
            continue;
        }
        let mut encoding = scalar(obj.get("encoding"));
        if encoding.trim().is_empty() {
            encoding = "hex".into();
        }
        let Some(key) = decode_bytes(&scalar(obj.get("key")), &encoding) else { continue };
        if key.len() != 16 {
            continue;
        }
        let kid_raw = scalar(obj.get("kid"));
        let kid = if kid_raw.trim().is_empty() {
            None
        } else {
            decode_bytes(&kid_raw, &encoding).or_else(|| decode_bytes(&kid_raw, "hex"))
        }
        .filter(|k| k.len() == 16);
        return Some(PlayDecrypt {
            kind: "mp4-cenc".into(),
            key,
            kid,
        });
    }
    None
}

fn header_forbidden(value: &str) -> bool {
    let host_raw = cms_host(value);
    let host = if host_raw.trim().is_empty() {
        value.trim().to_lowercase()
    } else {
        host_raw
    };
    if host == "x.com" || host == "twitter.com" {
        return true;
    }
    if host.ends_with(".x.com") || host.ends_with(".twitter.com") {
        return true;
    }
    let lower = value.to_lowercase();
    lower.contains("://x.com")
        || lower.contains("://twitter.com")
        || lower.contains("://mobile.x.com")
}

fn parse_headers(obj: Option<&JMap>) -> Vec<HeaderEntry> {
    let Some(obj) = obj else { return Vec::new() };
    if obj.is_empty() {
        return Vec::new();
    }
    let mut out: Vec<HeaderEntry> = Vec::new();
    let put = |out: &mut Vec<HeaderEntry>, name: &str| {
        let exact = scalar(obj.get(name));
        let mut value = exact;
        if value.trim().is_empty() {
            if let Some((_, found)) = obj.iter().find(|(key, _)| key.eq_ignore_ascii_case(name)) {
                value = scalar(Some(found));
            } else {
                value = String::new();
            }
        }
        let value = value.trim().to_string();
        if value.is_empty() {
            return;
        }
        if name.eq_ignore_ascii_case("Referer") || name.eq_ignore_ascii_case("Origin") {
            if header_forbidden(&value) {
                return;
            }
            if value.chars().any(|c| c < ' ' || c == '\x7f') {
                return;
            }
            if !value.starts_with("https://") && !value.starts_with("http://") {
                return;
            }
        }
        if name.eq_ignore_ascii_case("User-Agent") {
            if utf16_len(&value) > 256 || value.chars().any(|c| c < ' ' || c > '~') {
                return;
            }
        }
        out.push(HeaderEntry { name: name.to_string(), value });
    };
    put(&mut out, "Referer");
    put(&mut out, "User-Agent");
    put(&mut out, "Origin");
    out
}

fn pick_quality_url(qualities: &[PlayQuality]) -> String {
    if qualities.is_empty() {
        return String::new();
    }
    if let Some(q) = qualities.iter().find(|q| q.is_default && q.url.starts_with("https://")) {
        return q.url.clone();
    }
    if let Some(q) = qualities.iter().find(|q| q.is_auto && q.url.starts_with("https://")) {
        return q.url.clone();
    }
    if let Some(q) = qualities.iter().find(|q| q.url.starts_with("https://")) {
        return q.url.clone();
    }
    qualities
        .iter()
        .find(|q| !q.url.trim().is_empty())
        .map(|q| q.url.clone())
        .unwrap_or_default()
}

struct InlineRegistry {
    children: Vec<(String, String)>,
    seed: u64,
    next_index: u64,
    cache: Vec<(String, String)>,
    entries: Vec<InlineEntry>,
}

impl InlineRegistry {
    fn new(children: Vec<(String, String)>, seed_text: &str) -> Self {
        let seed = if seed_text.len() == 16 && seed_text.chars().all(|c| c.is_ascii_hexdigit()) {
            u64::from_str_radix(seed_text, 16).unwrap_or(0)
        } else {
            let mut hash: u64 = 0;
            for b in seed_text.bytes() {
                hash = hash.wrapping_mul(1099511628211).wrapping_add(b as u64);
            }
            hash & 0xffff_ffff_ffff_ffff
        };
        Self {
            children,
            seed,
            next_index: 0,
            cache: Vec::new(),
            entries: Vec::new(),
        }
    }

    fn host(&mut self, text: &str, base: Option<&str>) -> Option<String> {
        if text.trim().is_empty() {
            return None;
        }
        let clean_base = base.map(|b| b.trim().to_string()).unwrap_or_default();
        let key = format!("{}\u{0000}{}", clean_base, text);
        if let Some((_, url)) = self.cache.iter().find(|(k, _)| *k == key) {
            return Some(url.clone());
        }
        let base_arg = if clean_base.is_empty() {
            None
        } else {
            Some(clean_base.as_str())
        };
        let scope_value = self.seed.wrapping_add(self.next_index);
        let scope = format!("{:016x}", scope_value);
        let registration = match register_inline(text, base_arg, &self.children, &scope) {
            Ok(reg) => reg,
            Err(_) => return None,
        };
        self.next_index = self.next_index.wrapping_add(1);
        self.cache.push((key, registration.url.clone()));
        for entry in registration.entries {
            if !self.entries.iter().any(|e| e.url == entry.url) {
                self.entries.push(entry);
            }
        }
        Some(registration.url)
    }
}

fn parse_qualities(
    array: Option<&Vec<Value>>,
    registry: &mut InlineRegistry,
    base_hint: Option<&str>,
) -> Vec<PlayQuality> {
    let Some(array) = array else { return Vec::new() };
    if array.is_empty() {
        return Vec::new();
    }
    let mut out: Vec<PlayQuality> = Vec::new();
    for element in array {
        if out.len() >= 16 {
            break;
        }
        let Some(obj) = element.as_object() else { continue };
        let mut id = scalar(obj.get("id"));
        if id.trim().is_empty() {
            id = scalar(obj.get("key"));
        }
        if id.trim().is_empty() {
            id = scalar(obj.get("name"));
        }
        let mut label = scalar(obj.get("label"));
        if label.trim().is_empty() {
            label = scalar(obj.get("name"));
        }
        if label.trim().is_empty() {
            label = id.clone();
        }
        if label.trim().is_empty() {
            label = "画质".into();
        }
        let streams = obj.get("streams").and_then(Value::as_object);
        let mut url = scalar(obj.get("url"));
        if url.trim().is_empty() {
            url = scalar(obj.get("video_url"));
        }
        if url.trim().is_empty() {
            let mut nested = scalar(streams.and_then(|s| s.get("main")));
            if nested.trim().is_empty() {
                nested = scalar(streams.and_then(|s| s.get("hevc")));
            }
            url = nested;
        }
        let is_default = play_flag(obj.get("default")) || play_flag(obj.get("isDefault"));
        let is_auto = play_flag(obj.get("auto"))
            || play_flag(obj.get("isAuto"))
            || label.eq_ignore_ascii_case("auto")
            || id.eq_ignore_ascii_case("auto");
        let playlist = scalar(obj.get("playlist"));
        let mut playlist_base = scalar(obj.get("playlistBaseUrl"));
        if playlist_base.trim().is_empty() {
            playlist_base = if url.starts_with("https://") { url.clone() } else { String::new() };
        }
        if playlist_base.trim().is_empty() {
            playlist_base = base_hint.unwrap_or("").to_string();
        }
        let playlist_base_opt = if playlist_base.trim().is_empty() {
            None
        } else {
            Some(playlist_base.as_str())
        };
        let playlist_base_arg = playlist_base_opt.map(|b| b.to_string());
        let inline_url = if !playlist.trim().is_empty() {
            registry.host(&playlist, playlist_base_arg.as_deref())
        } else {
            None
        };
        let final_url = if let Some(inline) = inline_url {
            inline
        } else if !url.trim().is_empty() {
            url.clone()
        } else {
            String::new()
        };
        if id.trim().is_empty() && final_url.trim().is_empty() && playlist.trim().is_empty() {
            continue;
        }
        let final_id = if id.trim().is_empty() {
            format!("q{}", out.len())
        } else {
            id
        };
        out.push(PlayQuality {
            id: final_id,
            label,
            url: final_url,
            is_default,
            is_auto,
        });
    }
    out
}

fn inline_children(obj: Option<&JMap>) -> Vec<(String, String)> {
    let Some(obj) = obj else { return Vec::new() };
    if obj.is_empty() {
        return Vec::new();
    }
    let mut out: Vec<(String, String)> = Vec::new();
    for (key, value) in obj {
        if out.len() >= MAX_CHILDREN {
            continue;
        }
        if value.is_object() || value.is_array() {
            continue;
        }
        if let Some(text) = content_or_null(Some(value)) {
            out.push((key.clone(), text));
        }
    }
    out
}

pub fn parse_play_info(text: &str, source_id: &str, scope_seed: &str) -> BizResult<PlayParseOutput> {
    let root = object_of(text)?;
    let data = root.get("data").and_then(Value::as_object).unwrap_or(&root);
    let streams = data.get("streams").and_then(Value::as_object);
    let mut main = scalar(streams.and_then(|s| s.get("main")));
    if main.trim().is_empty() {
        main = scalar(data.get("video_url"));
    }
    if main.trim().is_empty() {
        main = scalar(data.get("url"));
    }
    let mut hevc = scalar(streams.and_then(|s| s.get("hevc")));
    if hevc.trim().is_empty() {
        hevc = scalar(data.get("video_url_hevc"));
    }
    let explicit_base = scalar(data.get("playlistBaseUrl"));
    let raw_qualities = data.get("qualities").and_then(Value::as_array);
    let mut quality_base = explicit_base.clone();
    if quality_base.trim().is_empty() {
        quality_base = main.clone();
    }
    if quality_base.trim().is_empty() {
        quality_base = hevc.clone();
    }
    if quality_base.trim().is_empty() {
        if let Some(array) = raw_qualities {
            for element in array {
                let Some(obj) = element.as_object() else { continue };
                let mut u = scalar(obj.get("url"));
                if u.trim().is_empty() {
                    u = scalar(obj.get("video_url"));
                }
                if u.trim().is_empty() {
                    let q_streams = obj.get("streams").and_then(Value::as_object);
                    u = scalar(q_streams.and_then(|s| s.get("main")));
                    if u.trim().is_empty() {
                        u = scalar(q_streams.and_then(|s| s.get("hevc")));
                    }
                }
                if !u.trim().is_empty() {
                    quality_base = u;
                    break;
                }
            }
        }
    }
    let quality_base = if quality_base.starts_with("https://") {
        Some(quality_base)
    } else {
        None
    };
    let headers = parse_headers(data.get("headers").and_then(Value::as_object));
    let decrypt = parse_decrypt(data.get("decrypt"));
    let children = inline_children(data.get("inlinePlaylists").and_then(Value::as_object));
    let playlist = scalar(data.get("playlist"));
    let playlist_hevc = scalar(data.get("playlistHevc"));
    let _owner = if source_id.trim().is_empty() { "play" } else { source_id };
    let mut registry = InlineRegistry::new(children, scope_seed);
    let qualities = parse_qualities(raw_qualities, &mut registry, quality_base.as_deref());
    if main.trim().is_empty() {
        main = pick_quality_url(&qualities);
    }
    let mut base_hint = explicit_base.clone();
    if base_hint.trim().is_empty() {
        base_hint = main.clone();
    }
    if base_hint.trim().is_empty() {
        base_hint = hevc.clone();
    }
    let base_hint_opt = if base_hint.starts_with("https://") {
        Some(base_hint)
    } else {
        None
    };
    let mut url = registry
        .host(&playlist, base_hint_opt.as_deref())
        .unwrap_or_else(|| main.clone());
    let mut hevc_url = registry
        .host(&playlist_hevc, base_hint_opt.as_deref())
        .unwrap_or_else(|| hevc.clone());
    if url.trim().is_empty() {
        url = hevc_url.clone();
    }
    if url.trim().is_empty() && !qualities.is_empty() {
        url = pick_quality_url(&qualities);
    }
    if hevc_url == url {
        hevc_url = String::new();
    }
    Ok(PlayParseOutput {
        result: PluginPlayResult {
            url,
            headers,
            decrypt,
            qualities,
            hevc_url,
        },
        entries: registry.entries,
    })
}

pub fn register_from_payload(payload: &Value) -> BizResult<InlineRegistration> {
    let playlist = payload.get("playlist").and_then(Value::as_str).unwrap_or("");
    let base = payload.get("baseUrl").and_then(Value::as_str);
    let scope = payload.get("scope").and_then(Value::as_str).unwrap_or("0000000000000000");
    let mut children: Vec<(String, String)> = Vec::new();
    if let Some(array) = payload.get("children").and_then(Value::as_array) {
        for entry in array {
            if let Some(pair) = entry.as_array() {
                if pair.len() >= 2 {
                    let key = pair[0].as_str().unwrap_or("").to_string();
                    let value = pair[1].as_str().unwrap_or("").to_string();
                    children.push((key, value));
                }
            } else if let Some(obj) = entry.as_object() {
                let key = obj.get("key").and_then(Value::as_str).unwrap_or("").to_string();
                let value = obj.get("value").and_then(Value::as_str).unwrap_or("").to_string();
                children.push((key, value));
            }
        }
    }
    register_inline(playlist, base, &children, scope)
}

pub fn parse_from_payload(payload: &Value) -> BizResult<PlayParseOutput> {
    let text = payload.get("text").and_then(Value::as_str).unwrap_or("");
    let source_id = payload.get("sourceId").and_then(Value::as_str).unwrap_or("");
    let scope_seed = payload.get("scopeSeed").and_then(Value::as_str).unwrap_or("0000000000000000");
    parse_play_info(text, source_id, scope_seed)
}
