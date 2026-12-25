use crate::error::{BizError, BizResult};
use crate::json_compat::kotlin_double_or_null;
use base64::Engine;
use regex::Regex;
use std::net::{Ipv4Addr, Ipv6Addr};
use std::str::FromStr;
use std::sync::OnceLock;

#[derive(Debug, Clone)]
pub struct JavaUri {
    pub scheme: Option<String>, // lowercased
    pub user_info: Option<String>,
    pub host: Option<String>, // raw host; IPv6 keeps brackets like java.net.URI.getHost()
    pub port: i32,            // -1 when absent
    pub raw_path: String,
    pub raw_query: Option<String>,
    pub raw_fragment: Option<String>,
}

fn java_uri_illegal(ch: char) -> bool {
    let c = ch as u32;
    c <= 0x20
        || matches!(ch, '"' | '<' | '>' | '\\' | '^' | '`' | '{' | '|' | '}')
        || (c == 0x7f)
}

fn validate_percent_and_chars(text: &str, allow_brackets: bool) -> bool {
    let mut i = 0usize;
    let chars: Vec<char> = text.chars().collect();
    while i < chars.len() {
        let ch = chars[i];
        if ch == '%' {
            if i + 2 >= chars.len() {
                return false;
            }
            if !chars[i + 1].is_ascii_hexdigit() || !chars[i + 2].is_ascii_hexdigit() {
                return false;
            }
            i += 3;
            continue;
        }
        if java_uri_illegal(ch) {
            return false;
        }
        if !allow_brackets && (ch == '[' || ch == ']') {
            return false;
        }
        i += 1;
    }
    true
}

fn valid_ipv6_literal(inside: &str) -> bool {
    if inside.is_empty() {
        return false;
    }
    // Java URI allows an IPv6 literal with a zone? java.net.URI accepts [fe80::1%25eth0];
    // we accept the common numeric/hex forms and let the host be accepted.
    if inside.contains('%') {
        return false;
    }
    for ch in inside.chars() {
        if !(ch.is_ascii_hexdigit() || ch == ':' || ch == '.') {
            return false;
        }
    }
    Ipv6Addr::from_str(inside).is_ok()
}

fn valid_reg_name(host: &str) -> bool {
    if host.is_empty() {
        return false;
    }
    // java.net.URI requires RFC 2396 hostname labels for getHost() to be
    // non-null; an underscore, percent, leading dot or empty inner label turns
    // it into a registry authority with host == null. A single trailing dot is
    // accepted (e.g. "example.com."). For non-4-octet-IPv4 hostnames, the top
    // label must start with an ASCII letter (rejects shorthand IPv4 like 127.1).
    let trimmed = host.strip_suffix('.').unwrap_or(host);
    if trimmed.is_empty() || trimmed.starts_with('.') || trimmed.ends_with('.') {
        return false;
    }
    let labels: Vec<&str> = trimmed.split('.').collect();
    for label in &labels {
        if label.is_empty() {
            return false;
        }
        if label.starts_with('-') || label.ends_with('-') {
            return false;
        }
        if !label.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') {
            return false;
        }
    }
    if labels.len() == 4 && labels.iter().all(|l| !l.is_empty() && l.bytes().all(|b| b.is_ascii_digit())) {
        return Ipv4Addr::from_str(trimmed).is_ok();
    }
    let Some(last) = labels.last() else {
        return false;
    };
    last.as_bytes().first().map(|b| b.is_ascii_alphabetic()).unwrap_or(false)
}

fn parse_authority(authority: &str) -> Result<(Option<String>, Option<String>, i32), ()> {
    let (user_info, host_port) = match authority.rfind('@') {
        Some(pos) => (Some(authority[..pos].to_string()), &authority[pos + 1..]),
        None => (None, authority),
    };
    if host_port.is_empty() {
        return Ok((user_info, None, -1));
    }
    if let Some(rest) = host_port.strip_prefix('[') {
        let Some(close) = rest.find(']') else {
            return Err(());
        };
        let inside = &rest[..close];
        if !valid_ipv6_literal(inside) {
            return Err(());
        }
        let after = &rest[close + 1..];
        let mut port = -1i32;
        if !after.is_empty() {
            let Some(port_text) = after.strip_prefix(':') else {
                return Err(());
            };
            if !port_text.is_empty() {
                if !port_text.chars().all(|c| c.is_ascii_digit()) {
                    return Err(());
                }
                let parsed = port_text.parse::<i64>().map_err(|_| ())?;
                if parsed > i32::MAX as i64 {
                    return Err(());
                }
                port = parsed as i32;
            }
        }
        return Ok((user_info, Some(format!("[{}]", inside.to_ascii_lowercase())), port));
    }
    // If the port-looking suffix is malformed, java.net.URI either rejects the
    // whole URI (for a valid hostname prefix) or uses a registry authority.
    let mut host_text = host_port;
    let mut port = -1i32;
    let mut malformed_port = false;
    if let Some(colon) = host_port.rfind(':') {
        if !host_port.contains(']') {
            let before = &host_port[..colon];
            let after = &host_port[colon + 1..];
            if before.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '.' || c == '_') {
                if after.is_empty() {
                    host_text = before;
                } else if after.chars().all(|c| c.is_ascii_digit()) {
                    let parsed = after.parse::<i64>().map_err(|_| ())?;
                    if parsed > i32::MAX as i64 {
                        return Err(());
                    }
                    port = parsed as i32;
                    host_text = before;
                } else {
                    // Malformed port for a hostname-looking authority throws in Java URI.
                    malformed_port = true;
                }
            }
        }
    }
    if malformed_port {
        return Err(());
    }
    let host = if valid_reg_name(host_text) {
        Some(host_text.to_string())
    } else {
        None
    };
    Ok((user_info, host, port))
}

pub(crate) fn is_valid_uri_reference(text: &str) -> bool {
    !text.is_empty()
        && text.matches('#').count() <= 1
        && validate_percent_and_chars(text, false)
}

pub fn parse_java_uri(text: &str) -> Result<JavaUri, ()> {
    if text.is_empty() {
        return Err(());
    }
    if !validate_percent_and_chars(text, true) {
        return Err(());
    }
    // Count '#' - Java URI rejects more than one fragment delimiter.
    if text.matches('#').count() > 1 {
        return Err(());
    }
    let mut rest = text;
    let mut scheme = None;
    if let Some(colon) = rest.find(':') {
        let before = &rest[..colon];
        let has_delimiter_before = before.contains('/') || before.contains('?') || before.contains('#');
        if !has_delimiter_before {
            if before.is_empty() {
                // ":foo" is an opaque relative path error in Java; treat as invalid.
                return Err(());
            }
            let mut chars = before.chars();
            let first = chars.next().unwrap();
            if first.is_ascii_alphabetic()
                && chars.all(|c| c.is_ascii_alphanumeric() || matches!(c, '+' | '-' | '.'))
            {
                scheme = Some(before.to_ascii_lowercase());
                rest = &rest[colon + 1..];
            } else if rest[colon + 1..].starts_with("//") {
                return Err(());
            }
        }
    }
    let mut host = None;
    let mut user_info = None;
    let mut port = -1i32;
    let mut path_and_more = rest;
    if let Some(after_slashes) = rest.strip_prefix("//") {
        let end = after_slashes
            .find(|c| c == '/' || c == '?' || c == '#')
            .unwrap_or(after_slashes.len());
        let authority = &after_slashes[..end];
        let (ui, h, p) = parse_authority(authority)?;
        user_info = ui;
        host = h;
        port = p;
        path_and_more = &after_slashes[end..];
    }
    let (before_fragment, fragment) = match path_and_more.find('#') {
        Some(pos) => (&path_and_more[..pos], Some(path_and_more[pos + 1..].to_string())),
        None => (path_and_more, None),
    };
    let (path, query) = match before_fragment.find('?') {
        Some(pos) => (
            &before_fragment[..pos],
            Some(before_fragment[pos + 1..].to_string()),
        ),
        None => (before_fragment, None),
    };
    if path.contains('[') || path.contains(']') {
        return Err(());
    }
    Ok(JavaUri {
        scheme,
        user_info,
        host,
        port,
        raw_path: path.to_string(),
        raw_query: query,
        raw_fragment: fragment,
    })
}

pub fn split_url_host(raw: &str) -> String {
    let parsed = parse_java_uri(raw).ok();
    let from_uri = parsed
        .and_then(|u| u.host)
        .map(|h| h.trim().to_string())
        .unwrap_or_default();
    if !from_uri.is_empty() {
        return from_uri.to_lowercase();
    }
    raw.split('/').next().unwrap_or("")
        .split('?').next().unwrap_or("")
        .split('#').next().unwrap_or("")
        .to_lowercase()
}

pub fn cms_host(raw: &str) -> String {
    let text = raw.trim();
    if text.is_empty() {
        return String::new();
    }
    let with_scheme = if let Some(rest) = text.strip_prefix("//") {
        format!("https://{}", rest)
    } else if text.contains("://") {
        text.to_string()
    } else {
        text.to_string()
    };
    let parsed = parse_java_uri(&with_scheme).ok();
    let from_uri = parsed
        .and_then(|u| u.host)
        .map(|h| h.trim().to_string())
        .unwrap_or_default();
    if !from_uri.is_empty() {
        return from_uri.to_lowercase();
    }
    text.split('/').next().unwrap_or("")
        .split('?').next().unwrap_or("")
        .split('#').next().unwrap_or("")
        .to_lowercase()
}

fn default_port(scheme: &str) -> i32 {
    if scheme == "https" {
        443
    } else {
        80
    }
}

pub fn cms_origin(api: &str) -> String {
    let Ok(uri) = parse_java_uri(api.trim()) else {
        return String::new();
    };
    let scheme = uri.scheme.unwrap_or_default();
    let host = uri.host.unwrap_or_default().to_lowercase();
    if scheme.is_empty() || host.is_empty() {
        return String::new();
    }
    let port = if uri.port > 0 && uri.port != default_port(&scheme) {
        format!(":{}", uri.port)
    } else {
        String::new()
    };
    format!("{}://{}{}", scheme, host, port)
}

pub fn cms_resolve_cover(api: &str, raw: &str) -> String {
    let pic = raw.trim();
    if pic.is_empty() {
        return String::new();
    }
    if pic.starts_with("//") {
        return format!("https:{}", pic);
    }
    let lower = pic.to_lowercase();
    if lower.starts_with("https://") || lower.starts_with("http://") {
        return pic.to_string();
    }
    let origin = cms_origin(api);
    if origin.is_empty() {
        return String::new();
    }
    if pic.starts_with('/') {
        format!("{}{}", origin, pic)
    } else {
        format!("{}/{}", origin, pic)
    }
}

fn ipv4_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^[0-9]{1,3}(?:\.[0-9]{1,3}){3}$").unwrap())
}

pub fn blocked_host(host: &str) -> bool {
    let trimmed = host.trim().to_lowercase();
    let unbracketed = if trimmed.starts_with('[') && trimmed.ends_with(']') && trimmed.len() >= 2 {
        &trimmed[1..trimmed.len() - 1]
    } else {
        trimmed.trim_start_matches('[').trim_end_matches(']')
    };
    let bare = unbracketed.trim_end_matches('.');
    if bare.is_empty() {
        return true;
    }
    if bare == "localhost" || bare.ends_with(".localhost") || bare.ends_with(".local") {
        return true;
    }
    if bare.contains(':') {
        let Ok(addr) = Ipv6Addr::from_str(bare) else {
            return true;
        };
        if addr.is_unspecified() || addr.is_loopback() || addr.is_multicast() {
            return true;
        }
        let segments = addr.segments();
        // link-local fe80::/10, site-local fec0::/10
        if (segments[0] & 0xffc0) == 0xfe80 || (segments[0] & 0xffc0) == 0xfec0 {
            return true;
        }
        // Unique local fc00::/7
        let first_byte = (segments[0] >> 8) as u8;
        if first_byte == 0xfc || first_byte == 0xfd {
            return true;
        }
        if let Some(v4) = addr.to_ipv4_mapped() {
            return blocked_ipv4(v4);
        }
        return false;
    }
    // Reject non-canonical numeric IPv4 literals (decimal integer, hex, octal, shorthand like 127.1).
    if ipv4_regex().is_match(bare) {
        let Ok(addr) = Ipv4Addr::from_str(bare) else {
            return true;
        };
        return blocked_ipv4(addr);
    }
    if is_non_canonical_ipv4_literal(bare) {
        return true;
    }
    false
}

fn is_non_canonical_ipv4_literal(host: &str) -> bool {
    let labels: Vec<&str> = host.split('.').collect();
    if labels.is_empty() || labels.len() > 4 {
        return false;
    }
    // If all labels are decimal digits or hex literals (0x...), treat as an IPv4 obfuscation attempt.
    labels.iter().all(|label| {
        if label.is_empty() {
            return false;
        }
        if let Some(hex) = label.strip_prefix("0x") {
            !hex.is_empty() && hex.bytes().all(|b| b.is_ascii_hexdigit())
        } else {
            label.bytes().all(|b| b.is_ascii_digit())
        }
    })
}

fn blocked_ipv4(addr: Ipv4Addr) -> bool {
    let octets = addr.octets();
    let is_cgnat = octets[0] == 100 && (64..=127).contains(&octets[1]);
    let is_multicast_or_reserved = octets[0] >= 224;
    addr.is_unspecified()
        || addr.is_loopback()
        || addr.is_link_local()
        || addr.is_private()
        || octets[0] == 0
        || is_cgnat
        || is_multicast_or_reserved
}

pub fn canonical_uri(uri: &JavaUri) -> String {
    let scheme = uri.scheme.clone().unwrap_or_default().to_lowercase();
    let host = uri.host.clone().unwrap_or_default().to_lowercase();
    let mut path = uri.raw_path.clone();
    if path == "/" {
        path.clear();
    }
    while path.ends_with('/') && path.len() > 1 {
        path.pop();
    }
    let port_text = if uri.port > 0 && uri.port != default_port(&scheme) {
        format!(":{}", uri.port)
    } else {
        String::new()
    };
    let query = match &uri.raw_query {
        Some(q) if !q.is_empty() => format!("?{}", q),
        _ => String::new(),
    };
    format!("{}://{}{}{}{}", scheme, host, port_text, path, query)
}

fn has_empty_authority(text: &str) -> bool {
    if let Some(pos) = text.find("://") {
        let rest = &text[pos + 3..];
        let end = rest.find(|c| c == '/' || c == '?' || c == '#').unwrap_or(rest.len());
        return rest[..end].is_empty();
    }
    false
}

pub fn normalize_list_url(raw: &str) -> BizResult<String> {
    let mut text = raw.trim().to_string();
    if text.is_empty() {
        return Err(BizError::cms_rejected("请输入订阅清单地址。"));
    }
    if text.starts_with("//") {
        text = format!("https:{}", text);
    }
    if !text.contains("://") {
        text = format!("https://{}", text);
    }
    if has_empty_authority(&text) {
        return Err(BizError::cms_rejected("地址无法解析。"));
    }
    let uri = parse_java_uri(&text).map_err(|_| BizError::cms_rejected("地址无法解析。"))?;
    if let Some(user_info) = &uri.user_info {
        if !user_info.trim().is_empty() {
            return Err(BizError::cms_rejected("地址里不能带用户名或密码。"));
        }
    }
    match uri.scheme.clone().unwrap_or_default().to_lowercase().as_str() {
        "http" => return Err(BizError::cms_rejected("只接受 HTTPS 清单地址，不会改成明文 HTTP。")),
        "https" => {}
        _ => return Err(BizError::cms_rejected("只接受 HTTPS 清单地址。")),
    }
    let host = uri.host.clone().unwrap_or_default().trim().to_string();
    if host.is_empty() {
        return Err(BizError::cms_rejected("地址没有主机名。"));
    }
    if blocked_host(&host) {
        return Err(BizError::cms_rejected("不能拉取内网或本机地址。"));
    }
    Ok(canonical_uri(&uri))
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ApiClass {
    Https(String),
    Http(String),
    Rejected(String),
}

pub fn classify_api(raw: &str) -> ApiClass {
    let text = raw.trim();
    if text.is_empty() {
        return ApiClass::Rejected("地址是空的".into());
    }
    if has_empty_authority(text) {
        return ApiClass::Rejected("地址无法解析".into());
    }
    let uri = match parse_java_uri(text) {
        Ok(uri) => uri,
        Err(_) => return ApiClass::Rejected("地址无法解析".into()),
    };
    if let Some(ui) = &uri.user_info {
        if !ui.trim().is_empty() {
            return ApiClass::Rejected("地址带用户名或密码".into());
        }
    }
    let scheme = uri.scheme.clone().unwrap_or_default().to_lowercase();
    if scheme != "http" && scheme != "https" {
        return ApiClass::Rejected("不是 HTTPS".into());
    }
    let host = uri.host.clone().unwrap_or_default().trim().to_string();
    if host.is_empty() {
        return ApiClass::Rejected("没有主机名".into());
    }
    if blocked_host(&host) {
        return ApiClass::Rejected("内网或本机地址".into());
    }
    let canonical = canonical_uri(&uri);
    if scheme == "http" {
        ApiClass::Http(canonical)
    } else {
        ApiClass::Https(canonical)
    }
}

pub mod payload {
    use super::*;
    use std::collections::HashMap;

    const ALPHABET: &[u8] = b"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";

    pub fn strip_bom(text: &str) -> &str {
        text.strip_prefix('\u{FEFF}').unwrap_or(text)
    }

    pub fn reveal(text: &str) -> String {
        let body = strip_bom(text).trim().to_string();
        if body.starts_with('{') {
            return body;
        }
        if let Some(decoded) = decode_base58(&body) {
            let json = String::from_utf8_lossy(&decoded).trim().to_string();
            if json.starts_with('{') {
                return json;
            }
        }
        if let Some(decoded) = decode_base64(&body) {
            let json = String::from_utf8_lossy(&decoded).trim().to_string();
            if json.starts_with('{') {
                return json;
            }
        }
        body
    }

    fn base58_map() -> &'static HashMap<u8, u32> {
        static MAP: OnceLock<HashMap<u8, u32>> = OnceLock::new();
        MAP.get_or_init(|| {
            ALPHABET
                .iter()
                .enumerate()
                .map(|(i, b)| (*b, i as u32))
                .collect()
        })
    }

    pub fn decode_base58(input: &str) -> Option<Vec<u8>> {
        if input.is_empty() {
            return None;
        }
        let map = base58_map();
        let mut digits = Vec::with_capacity(input.len());
        for b in input.bytes() {
            let digit = *map.get(&b)?;
            digits.push(digit);
        }
        // Exact port of CmsPayload.decodeBase58 (base conversion into a byte array).
        let zeros = digits.iter().take_while(|d| **d == 0).count();
        let mut decoded = vec![0u8; input.len()];
        let mut output_start = decoded.len();
        let mut input_start = zeros;
        let mut number = digits.clone();
        while input_start < number.len() {
            let mut remainder: u64 = 0;
            for i in input_start..number.len() {
                let temp = remainder * 58 + number[i] as u64;
                number[i] = (temp / 256) as u32;
                remainder = temp % 256;
            }
            if output_start == 0 {
                // The Kotlin implementation uses input.length bytes; for valid
                // Base58 of length n, log_58(256) < 1 so the output fits.
                return None;
            }
            output_start -= 1;
            decoded[output_start] = remainder as u8;
            if number[input_start] == 0 {
                input_start += 1;
            }
        }
        while output_start < decoded.len() && decoded[output_start] == 0 {
            output_start += 1;
        }
        let start = output_start.saturating_sub(zeros);
        Some(decoded[start..].to_vec())
    }

    pub fn encode_base58(data: &[u8]) -> String {
        if data.is_empty() {
            return String::new();
        }
        let zeros = data.iter().take_while(|b| **b == 0).count();
        let mut digits = data.to_vec();
        let mut encoded = vec![0u8; data.len() * 2];
        let mut output_start = encoded.len();
        let mut input_start = zeros;
        while input_start < digits.len() {
            let mut remainder: u64 = 0;
            for i in input_start..digits.len() {
                let temp = remainder * 256 + digits[i] as u64;
                digits[i] = (temp / 58) as u8;
                remainder = temp % 58;
            }
            if output_start == 0 {
                encoded.insert(0, remainder as u8);
                output_start = 0;
            } else {
                output_start -= 1;
                encoded[output_start] = remainder as u8;
            }
            if digits[input_start] == 0 {
                input_start += 1;
            }
        }
        while output_start < encoded.len() && encoded[output_start] == 0 {
            output_start += 1;
        }
        let mut out = String::new();
        for _ in 0..zeros {
            out.push('1');
        }
        for b in &encoded[output_start..] {
            out.push(ALPHABET[*b as usize] as char);
        }
        out
    }

    pub fn decode_base64(input: &str) -> Option<Vec<u8>> {
        let compact: String = input.chars().filter(|c| !c.is_whitespace()).collect();
        if compact.chars().count() < 2 {
            return None;
        }
        let url = compact.contains('-') || compact.contains('_');
        let standard = compact.contains('+') || compact.contains('/');
        if url && standard {
            return None;
        }
        let padded = match compact.len() % 4 {
            0 => compact,
            2 if !compact.contains('=') => format!("{}==", compact),
            3 if !compact.contains('=') => format!("{}=", compact),
            _ => return None,
        };
        let engine = if url {
            &base64::engine::general_purpose::URL_SAFE
        } else {
            &base64::engine::general_purpose::STANDARD
        };
        engine.decode(padded).ok()
    }
}

// keep helper referenced to avoid dead code warning if unused later
#[allow(dead_code)]
fn _double_parse(s: &str) -> Option<f64> {
    kotlin_double_or_null(s)
}
