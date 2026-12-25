use crate::cms_urls::{classify_api, payload, ApiClass};
use crate::error::{BizError, BizResult};
use crate::json_compat::content_or_null;
use crate::plugin_package::{self, PluginDocument};
use crate::share_code;
use crate::subscription;
use serde::Serialize;
use serde_json::Value;

#[derive(Debug, Clone, Serialize)]
#[serde(tag = "kind")]
pub enum ImportDecision {
    Plugin { document: PluginDocument },
    Plugins { documents: Vec<PluginDocument>, skipped: Vec<String> },
    Fetch { url: String },
    MacCms { json: String },
    Playlist { text: String },
    Failed { message: String },
    Plain { text: String },
}

fn strip_bom(text: &str) -> &str {
    text.strip_prefix('\u{FEFF}').unwrap_or(text)
}

fn percent_decode(text: &str, plus_as_space: bool) -> String {
    let bytes = text.as_bytes();
    let mut out: Vec<u8> = Vec::with_capacity(bytes.len());
    let mut i = 0usize;
    while i < bytes.len() {
        let b = bytes[i];
        if b == b'%' && i + 2 < bytes.len() {
            let h1 = bytes[i + 1] as char;
            let h2 = bytes[i + 2] as char;
            if let (Some(a), Some(c)) = (h1.to_digit(16), h2.to_digit(16)) {
                out.push(((a << 4) | c) as u8);
                i += 3;
                continue;
            }
        }
        if plus_as_space && b == b'+' {
            out.push(b' ');
        } else {
            out.push(b);
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

fn url_decode_lenient(text: &str) -> String {
    // URLDecoder.decode adds '+' -> space and throws on malformed percent;
    // runCatching returns the original text on failure, then trim().
    let bytes = text.as_bytes();
    let mut out: Vec<u8> = Vec::with_capacity(bytes.len());
    let mut i = 0usize;
    while i < bytes.len() {
        let b = bytes[i];
        if b == b'%' {
            if i + 2 >= bytes.len() {
                return text.trim().to_string();
            }
            let h1 = bytes[i + 1] as char;
            let h2 = bytes[i + 2] as char;
            let (Some(a), Some(c)) = (h1.to_digit(16), h2.to_digit(16)) else {
                return text.trim().to_string();
            };
            out.push(((a << 4) | c) as u8);
            i += 3;
            continue;
        }
        if b == b'+' {
            out.push(b' ');
        } else {
            out.push(b);
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).trim().to_string()
}

fn parse_query(raw: Option<&str>) -> Vec<(String, String)> {
    let Some(raw) = raw else { return Vec::new() };
    if raw.trim().is_empty() {
        return Vec::new();
    }
    let mut out: Vec<(String, String)> = Vec::new();
    for pair in raw.split('&') {
        if pair.trim().is_empty() {
            continue;
        }
        let key_raw = pair.split_once('=').map(|(k, _)| k).unwrap_or(pair);
        let value_raw = pair.split_once('=').map(|(_, v)| v).unwrap_or("");
        let key = url_decode_lenient(key_raw);
        let value = url_decode_lenient(value_raw);
        if !key.trim().is_empty() && !out.iter().any(|(k, _)| k == &key) {
            out.push((key, value));
        }
    }
    out
}

fn query_get(query: &[(String, String)], key: &str) -> Option<String> {
    query.iter().find(|(k, _)| k == key).map(|(_, v)| v.clone())
}

fn https_address(value: &str) -> ImportDecision {
    match classify_api(value) {
        ApiClass::Https(canonical) => ImportDecision::Fetch { url: canonical },
        ApiClass::Http(_) | ApiClass::Rejected(_) => {
            ImportDecision::Failed { message: "只接受 HTTPS 插件包地址。".into() }
        }
    }
}

fn share_decision(text: &str) -> BizResult<ImportDecision> {
    match share_code::decode(text) {
        Ok(json) => plugin_or_fail(&json),
        Err(error) => {
            if error.kind == crate::error::ErrorKind::Fallback {
                return Err(error);
            }
            Ok(ImportDecision::Failed {
                message: if error.message.is_empty() {
                    "分享码无法解码。".into()
                } else {
                    error.message
                },
            })
        }
    }
}

fn plugin_or_fail(text: &str) -> BizResult<ImportDecision> {
    match plugin_package::parse_document(text) {
        Ok(document) => Ok(ImportDecision::Plugin { document }),
        Err(error) if error.kind == crate::error::ErrorKind::Fallback => Err(error),
        Err(error) => Ok(ImportDecision::Failed {
            message: if error.message.is_empty() {
                "这不是可用的插件包。".into()
            } else {
                error.message
            },
        }),
    }
}

fn bundle_or_fail(text: &str) -> BizResult<ImportDecision> {
    match plugin_package::parse_bundle(text) {
        Ok((documents, skipped)) => {
            if documents.len() == 1 && skipped.is_empty() {
                Ok(ImportDecision::Plugin { document: documents.into_iter().next().unwrap() })
            } else {
                Ok(ImportDecision::Plugins { documents, skipped })
            }
        }
        Err(error) if error.kind == crate::error::ErrorKind::Fallback => Err(error),
        Err(error) => Ok(ImportDecision::Failed {
            message: if error.message.is_empty() {
                "这不是可用的合集。".into()
            } else {
                error.message
            },
        }),
    }
}

fn deep_link(text: &str) -> BizResult<ImportDecision> {
    let uri = match crate::cms_urls::parse_java_uri(text) {
        Ok(uri) => uri,
        Err(_) => return Ok(ImportDecision::Failed { message: "这个链接无法解析。".into() }),
    };
    if uri.scheme.as_deref() != Some("hghubx") {
        return Ok(ImportDecision::Failed { message: "这个链接不是导入。".into() });
    }
    let host = uri.host.clone().unwrap_or_default();
    let path_raw = percent_decode(&uri.raw_path, false);
    let path = path_raw.trim_matches('/').to_string();
    let import = host.eq_ignore_ascii_case("import") || path.eq_ignore_ascii_case("import");
    if !import {
        return Ok(ImportDecision::Failed { message: "这个链接不是导入。".into() });
    }
    let query = parse_query(uri.raw_query.as_deref());
    let mut picked = None;
    for key in ["url", "src", "code"] {
        if let Some(value) = query_get(&query, key) {
            if !value.trim().is_empty() {
                picked = Some((key, value));
                break;
            }
        }
    }
    let Some((key, value_raw)) = picked else {
        return Ok(ImportDecision::Failed { message: "链接里没有地址或分享码。".into() });
    };
    let value = value_raw.trim().to_string();
    if key == "code" {
        share_decision(&value)
    } else {
        Ok(https_address(&value))
    }
}

fn plain_https_url(text: &str) -> bool {
    if text.chars().any(|c| c.is_whitespace()) {
        return false;
    }
    if text.starts_with('{') || text.starts_with('[') {
        return false;
    }
    let lower = text.to_lowercase();
    let candidate = if lower.starts_with("https://") || lower.starts_with("http://") {
        text.to_string()
    } else {
        let Some(slash) = text.find('/') else { return false };
        if slash == 0 {
            return false;
        }
        let host = &text[..slash];
        if !host.contains('.') || host.contains(':') {
            return false;
        }
        format!("https://{}", text)
    };
    matches!(classify_api(&candidate), ApiClass::Https(_))
}

fn expand_import_url(text: &str) -> String {
    let lower = text.to_lowercase();
    if lower.starts_with("https://") || lower.starts_with("http://") {
        text.to_string()
    } else {
        format!("https://{}", text)
    }
}

fn has_posts(text: &str) -> bool {
    let body = text.trim();
    if !body.starts_with('{') {
        return false;
    }
    match serde_json::from_str::<Value>(body) {
        Ok(Value::Object(root)) => root.get("posts").map(|v| v.is_array()).unwrap_or(false),
        _ => false,
    }
}

pub fn route(raw: &str) -> BizResult<ImportDecision> {
    let cleaned = strip_bom(raw);
    let text = cleaned.trim().to_string();
    if text.is_empty() {
        return Ok(ImportDecision::Failed { message: "请输入内容。".into() });
    }
    if text.starts_with("hghubx://") {
        return deep_link(&text);
    }
    let starts_json = text.starts_with('{') || text.starts_with('[');
    if starts_json && serde_json::from_str::<Value>(&text).is_err() {
        // Kotlin's Json is lenient; let Kotlin route this input exactly.
        return Err(BizError::fallback("lenient json in import route"));
    }
    if share_code::matches(&text) {
        return share_decision(&text);
    }
    if plugin_package::looks_like_package(&text)? {
        return plugin_or_fail(&text);
    }
    if plugin_package::looks_like_bundle(&text)? {
        return bundle_or_fail(&text);
    }
    let revealed = payload::reveal(&text);
    if revealed != text {
        if (revealed.starts_with('{') || revealed.starts_with('['))
            && serde_json::from_str::<Value>(&revealed).is_err()
        {
            return Err(BizError::fallback("lenient json revealed"));
        }
        if plugin_package::looks_like_package(&revealed)? {
            return plugin_or_fail(&revealed);
        }
        if plugin_package::looks_like_bundle(&revealed)? {
            return bundle_or_fail(&revealed);
        }
        if share_code::matches(&revealed) {
            return share_decision(&revealed);
        }
    }
    match subscription::looks_like(&revealed)? {
        true => return Ok(ImportDecision::MacCms { json: revealed }),
        false => {}
    }
    if has_posts(&revealed) {
        return Ok(ImportDecision::Playlist { text: revealed });
    }
    if plain_https_url(&text) {
        return Ok(https_address(&expand_import_url(&text)));
    }
    Ok(ImportDecision::Plain { text })
}

// keep content_or_null link used by tests/imports without warnings
#[allow(dead_code)]
fn _unused(value: Option<&Value>) -> Option<String> {
    content_or_null(value)
}
