use crate::cms_urls::{blocked_host, parse_java_uri};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct HlsTargets {
    #[serde(default)]
    pub variant_url: Option<String>,
    #[serde(default)]
    pub asset_urls: Vec<String>,
    #[serde(default)]
    pub segment_urls: Vec<String>,
    #[serde(default)]
    pub rendition_urls: Vec<String>,
}

fn authority_of(url: &str) -> Option<&str> {
    let marker = url.find("://")?;
    let rest = &url[marker + 3..];
    let end = rest.find(|c| c == '/' || c == '?' || c == '#').unwrap_or(rest.len());
    Some(&rest[..end])
}

fn has_uri_scheme(text: &str) -> Option<&str> {
    let colon = text.find(':')?;
    let before = &text[..colon];
    if before.is_empty() || before.contains('/') || before.contains('?') || before.contains('#') {
        return None;
    }
    let mut chars = before.chars();
    let first = chars.next()?;
    if first.is_ascii_alphabetic()
        && chars.all(|c| c.is_ascii_alphanumeric() || matches!(c, '+' | '-' | '.'))
    {
        Some(before)
    } else {
        None
    }
}

fn normalize_path(path: &str) -> String {
    let leading = path.starts_with('/');
    let trailing = path.ends_with('/') || path.ends_with("/.") || path.ends_with("/..");
    let mut parts: Vec<&str> = Vec::new();
    for segment in path.split('/') {
        match segment {
            "" => {
                // Keep empty inner segments (matching java.net.URI.resolve)
                if !parts.is_empty() {
                    parts.push("");
                }
            }
            "." => {}
            ".." => {
                if matches!(parts.last(), Some(last) if *last != "..") {
                    parts.pop();
                } else {
                    parts.push("..");
                }
            }
            other => parts.push(other),
        }
    }
    while parts.last() == Some(&"") {
        parts.pop();
    }
    let body = parts.join("/");
    let mut out = if leading {
        format!("/{}", body)
    } else {
        body
    };
    if trailing && !out.ends_with('/') {
        out.push('/');
    }
    out
}

fn resolve_url(base: &str, reference: &str) -> Option<String> {
    let trimmed = reference.trim();
    if trimmed.is_empty() {
        return None;
    }
    if !crate::cms_urls::is_valid_uri_reference(trimmed) && parse_java_uri(trimmed).is_err() {
        return None;
    }
    if let Some(scheme) = has_uri_scheme(trimmed) {
        if !scheme.eq_ignore_ascii_case("http") && !scheme.eq_ignore_ascii_case("https") {
            return None;
        }
        if parse_java_uri(trimmed).is_err() {
            return None;
        }
        if blocked_host(&crate::cms_urls::cms_host(trimmed)) {
            return None;
        }
        return Some(trimmed.to_string());
    }
    let base_uri = parse_java_uri(base).ok()?;
    let scheme = base_uri.scheme.clone()?;
    let authority = authority_of(base)?.to_string();
    let joined = if let Some(rest) = trimmed.strip_prefix("//") {
        format!("{}://{}", scheme, rest)
    } else if trimmed.starts_with('/') {
        let (ref_path, ref_suffix) = match trimmed.find(|c| c == '?' || c == '#') {
            Some(index) => (&trimmed[..index], &trimmed[index..]),
            None => (trimmed, ""),
        };
        let normalized = normalize_path(ref_path);
        format!("{}://{}{}{}", scheme, authority, normalized, ref_suffix)
    } else if trimmed.starts_with('?') {
        let path = if base_uri.raw_path.is_empty() { "/".to_string() } else { base_uri.raw_path.clone() };
        format!("{}://{}{}{}", scheme, authority, path, trimmed)
    } else if trimmed.starts_with('#') {
        let without_fragment = base.split('#').next().unwrap_or(base);
        format!("{}{}", without_fragment, trimmed)
    } else {
        let (ref_path, ref_suffix) = match trimmed.find(|c| c == '?' || c == '#') {
            Some(index) => (&trimmed[..index], &trimmed[index..]),
            None => (trimmed, ""),
        };
        let base_path = if base_uri.raw_path.is_empty() { "/" } else { base_uri.raw_path.as_str() };
        let directory = match base_path.rfind('/') {
            Some(index) => &base_path[..=index],
            None => "/",
        };
        let combined = normalize_path(&format!("{}{}", directory, ref_path));
        format!("{}://{}{}{}", scheme, authority, combined, ref_suffix)
    };
    let joined_lower = joined.to_ascii_lowercase();
    if !joined_lower.starts_with("http://") && !joined_lower.starts_with("https://") {
        return None;
    }
    if blocked_host(&crate::cms_urls::cms_host(&joined)) {
        return None;
    }
    Some(joined)
}

fn quoted_uri(line: &str) -> Option<String> {
    const MARKER: &[u8] = b"uri=\"";
    let bytes = line.as_bytes();
    if bytes.len() < MARKER.len() {
        return None;
    }
    let start = bytes
        .windows(MARKER.len())
        .position(|window| window.eq_ignore_ascii_case(MARKER))?;
    let from = start + MARKER.len();
    let end = line.get(from..)?.find('"').map(|offset| from + offset)?;
    if end <= from {
        return None;
    }
    let value = line[from..end].trim();
    if value.is_empty() {
        None
    } else {
        Some(value.to_string())
    }
}

pub fn extract_targets(playlist_text: &str, playlist_url: &str, initial_segments: i32) -> HlsTargets {
    let text = playlist_text.replace('\u{FEFF}', "");
    let lines: Vec<&str> = text
        .split(|c| c == '\n' || c == '\r')
        .map(|line| line.trim())
        .filter(|line| !line.is_empty())
        .collect();
    if lines.is_empty() || !lines[0].starts_with("#EXTM3U") {
        return HlsTargets::default();
    }
    let mut pending_stream = false;
    let mut variants: Vec<String> = Vec::new();
    let mut renditions: Vec<String> = Vec::new();
    for line in &lines {
        let lower = line.to_lowercase();
        if lower.starts_with("#ext-x-media:") {
            if let Some(uri) = quoted_uri(line) {
                if let Some(abs) = resolve_url(playlist_url, &uri) {
                    if !renditions.contains(&abs) {
                        renditions.push(abs);
                    }
                }
            }
            continue;
        }
        if lower.starts_with("#ext-x-stream-inf:") {
            pending_stream = true;
            continue;
        }
        if pending_stream && !line.starts_with('#') {
            if let Some(abs) = resolve_url(playlist_url, line) {
                variants.push(abs);
            }
            pending_stream = false;
        }
    }
    if !variants.is_empty() {
        return HlsTargets {
            variant_url: Some(variants.remove(0)),
            asset_urls: Vec::new(),
            segment_urls: Vec::new(),
            rendition_urls: renditions,
        };
    }
    let mut assets: Vec<String> = Vec::new();
    let mut segments: Vec<String> = Vec::new();
    let mut got_key = false;
    let mut got_map = false;
    let mut segment_count = 0i32;
    for line in &lines {
        let lower = line.to_lowercase();
        if lower.starts_with("#ext-x-key:") {
            if !got_key && !lower.contains("method=none") {
                if let Some(uri) = quoted_uri(line) {
                    if let Some(abs) = resolve_url(playlist_url, &uri) {
                        assets.push(abs);
                    }
                }
                got_key = true;
            }
            continue;
        }
        if lower.starts_with("#ext-x-map:") {
            if !got_map {
                if let Some(uri) = quoted_uri(line) {
                    if let Some(abs) = resolve_url(playlist_url, &uri) {
                        assets.push(abs);
                    }
                }
                got_map = true;
            }
            continue;
        }
        if !line.starts_with('#') {
            let Some(abs) = resolve_url(playlist_url, line) else { continue };
            segments.push(abs.clone());
            if segment_count < initial_segments {
                if !assets.contains(&abs) {
                    assets.push(abs);
                }
                segment_count += 1;
            }
        }
    }
    HlsTargets {
        variant_url: None,
        asset_urls: assets,
        segment_urls: segments,
        rendition_urls: Vec::new(),
    }
}

pub fn guess_type(url: &str, is_playlist: bool) -> String {
    if is_playlist {
        return "application/vnd.apple.mpegurl".to_string();
    }
    let lower = url.to_lowercase();
    if lower.contains(".m3u8") {
        "application/vnd.apple.mpegurl".to_string()
    } else if lower.contains(".mp4") || lower.contains(".m4s") || lower.contains("init") {
        "video/mp4".to_string()
    } else if lower.contains(".ts") {
        "video/mp2t".to_string()
    } else if lower.contains(".key") {
        "application/octet-stream".to_string()
    } else {
        "video/mp2t".to_string()
    }
}
