use crate::error::{BizError, BizResult};
use chrono::DateTime;
use serde_json::Value;
use std::collections::HashMap;

#[derive(Debug, Clone)]
struct Piece {
    value: String,
    expires_at_millis: Option<i64>,
}

#[derive(Debug, Clone)]
pub struct ParsedLogin {
    pub auth_token: String,
    pub ct0: String,
    pub expires_at_millis: Option<i64>,
}

fn kept(name: &str) -> bool {
    name == "auth_token" || name == "ct0"
}

fn is_header_unsafe(text: &str) -> bool {
    text.chars().any(|c| c < ' ' || c == '\x7f' || c == ';')
}

fn validate_session(auth_token: &str, ct0: &str) -> BizResult<()> {
    if auth_token.trim().is_empty() || ct0.trim().is_empty() {
        return Err(BizError::x_collect("需要 auth_token 和 ct0。应用不会读取浏览器。"));
    }
    if is_header_unsafe(auth_token) || is_header_unsafe(ct0) {
        return Err(BizError::x_collect("cookie 里不能包含换行、控制字符或分号。"));
    }
    Ok(())
}

fn decode(value: &str) -> String {
    let trimmed = value.trim();
    if !trimmed.contains('%') {
        return trimmed.to_string();
    }
    let replaced = trimmed.replace('+', "%2B");
    let decoded = crate::refs::url_decode(&replaced);
    match decoded {
        Some(text) => text.trim().to_string(),
        None => trimmed.to_string(),
    }
}

fn unquote(value: &str) -> String {
    let trimmed = value.trim();
    let chars: Vec<char> = trimmed.chars().collect();
    if chars.len() >= 2 && chars[0] == chars[chars.len() - 1] && (chars[0] == '"' || chars[0] == '\'') {
        return chars[1..chars.len() - 1].iter().collect();
    }
    trimmed.to_string()
}

fn parse_lines(text: &str) -> HashMap<String, Piece> {
    let mut found: HashMap<String, Piece> = HashMap::new();
    for raw in text.split(|c| c == '\n' || c == '\r') {
        let mut line = raw.trim().to_string();
        if line.is_empty() {
            continue;
        }
        if let Some(rest) = line.strip_prefix("#HttpOnly_") {
            line = rest.to_string();
        } else if line.starts_with('#') {
            continue;
        }
        if line.contains('\t') {
            let parts: Vec<&str> = line.split('\t').collect();
            if parts.len() >= 7 && !parts[5].trim().is_empty() && kept(parts[5]) {
                let expiry = crate::json_compat::kotlin_long_or_null(parts[4])
                    .filter(|v| *v > 0)
                    .and_then(|v| v.checked_mul(1000));
                found.insert(
                    parts[5].to_string(),
                    Piece { value: decode(parts[6]), expires_at_millis: expiry },
                );
            }
            continue;
        }
        for piece in line.split(';') {
            let trimmed = piece.trim();
            let Some(eq) = trimmed.find('=') else { continue };
            if eq == 0 {
                continue;
            }
            let name = trimmed[..eq].trim();
            if !kept(name) {
                continue;
            }
            found.insert(
                name.to_string(),
                Piece { value: decode(&unquote(&trimmed[eq + 1..])), expires_at_millis: None },
            );
        }
    }
    found
}

fn is_json_bool_primitive(value: &Value) -> bool {
    match value {
        Value::Bool(_) => true,
        Value::String(s) => s.eq_ignore_ascii_case("true") || s.eq_ignore_ascii_case("false"),
        _ => false,
    }
}

fn primitive_text(element: Option<&Value>) -> String {
    match element {
        Some(Value::Bool(_)) => String::new(),
        Some(Value::Null) => "null".to_string(),
        Some(Value::String(text)) => {
            if text.eq_ignore_ascii_case("true") || text.eq_ignore_ascii_case("false") {
                String::new()
            } else {
                text.clone()
            }
        }
        Some(Value::Number(number)) => number.to_string(),
        _ => String::new(),
    }
}

fn normalize_epoch_millis(millis: i64) -> Option<i64> {
    if millis <= 0 {
        return None;
    }
    if millis < 10_000_000_000 {
        millis.checked_mul(1000)
    } else {
        Some(millis)
    }
}

fn expiry_primitive(value: &Value) -> Option<i64> {
    if is_json_bool_primitive(value) {
        return None;
    }
    match value {
        Value::Number(number) => {
            let millis = if let Some(long) = number.as_i64() {
                long
            } else if let Some(double) = number.as_f64() {
                if !double.is_finite() {
                    return None;
                }
                double as i64
            } else {
                return None;
            };
            normalize_epoch_millis(millis)
        }
        Value::String(text) => {
            let trimmed = text.trim();
            if trimmed.is_empty() {
                return None;
            }
            if let Some(long) = crate::json_compat::kotlin_long_or_null(trimmed) {
                return normalize_epoch_millis(long);
            }
            if let Some(double) = crate::json_compat::kotlin_double_or_null(trimmed) {
                if double.is_finite() {
                    return normalize_epoch_millis(double as i64);
                }
            }
            if let Ok(parsed) = DateTime::parse_from_rfc3339(trimmed) {
                return Some(parsed.timestamp_millis());
            }
            crate::time::parse_iso_offset_datetime(trimmed).map(|dt| dt.timestamp_millis())
        }
        _ => None,
    }
}

fn expiry_millis(obj: &serde_json::Map<String, Value>) -> Option<i64> {
    for key in ["expirationDate", "expires", "expiry", "expiration"] {
        if let Some(value) = obj.get(key) {
            if let Some(millis) = expiry_primitive(value) {
                return Some(millis);
            }
        }
    }
    None
}

const MAX_COLLECT_DEPTH: usize = 32;

fn collect(element: &Value, found: &mut HashMap<String, Piece>, depth: usize) {
    if depth > MAX_COLLECT_DEPTH {
        return;
    }
    match element {
        Value::Array(items) => {
            for item in items {
                collect(item, found, depth + 1);
            }
        }
        Value::Object(obj) => {
            let mut name = primitive_text(obj.get("name")).trim().to_string();
            if name.is_empty() {
                name = primitive_text(obj.get("Name")).trim().to_string();
            }
            if !name.is_empty() {
                if kept(&name) {
                    let raw = obj.get("value").or_else(|| obj.get("Value"));
                    found.insert(
                        name,
                        Piece {
                            value: decode(&primitive_text(raw)),
                            expires_at_millis: expiry_millis(obj),
                        },
                    );
                }
                return;
            }
            let nested = obj.get("cookies").or_else(|| obj.get("Cookies"));
            if let Some(Value::Array(items)) = nested {
                for item in items {
                    collect(item, found, depth + 1);
                }
                return;
            }
            for (key, value) in obj {
                if kept(key) {
                    if is_json_bool_primitive(value) {
                        continue;
                    }
                    if !matches!(value, Value::Object(_) | Value::Array(_)) {
                        found.insert(
                            key.clone(),
                            Piece { value: decode(&primitive_text(Some(value))), expires_at_millis: None },
                        );
                    }
                }
            }
        }
        _ => {}
    }
}

fn parse_pieces(text: &str) -> BizResult<HashMap<String, Piece>> {
    let stripped = {
        let trimmed = text.trim();
        let a = trimmed.strip_prefix("Cookie:").unwrap_or(trimmed);
        let b = a.strip_prefix("cookie:").unwrap_or(a);
        b.trim().to_string()
    };
    if stripped.is_empty() {
        return Err(BizError::x_collect("请贴上 cookie。应用不会读取浏览器。"));
    }
    if stripped.starts_with('{') || stripped.starts_with('[') {
        let element: Value = serde_json::from_str(&stripped)
            .map_err(|_| BizError::x_collect("cookie JSON 无法解析。"))?;
        let mut found = HashMap::new();
        collect(&element, &mut found, 0);
        Ok(found)
    } else {
        Ok(parse_lines(&stripped))
    }
}

fn finish_parse(pieces: &HashMap<String, Piece>, now_epoch_ms: i64) -> BizResult<ParsedLogin> {
    let token = pieces.get("auth_token");
    let csrf = pieces.get("ct0");
    let mut missing = Vec::new();
    if token.map(|p| p.value.trim().is_empty()).unwrap_or(true) {
        missing.push("auth_token");
    }
    if csrf.map(|p| p.value.trim().is_empty()).unwrap_or(true) {
        missing.push("ct0");
    }
    if !missing.is_empty() {
        return Err(BizError::x_collect(format!(
            "cookie 里缺少 {}。请贴完整的登录 cookie。",
            missing.join(" 和 ")
        )));
    }
    let token = token.unwrap();
    let csrf = csrf.unwrap();
    let expires = [token.expires_at_millis, csrf.expires_at_millis]
        .into_iter()
        .flatten()
        .min();
    if let Some(expires) = expires {
        if now_epoch_ms >= expires {
            return Err(BizError::x_collect("这段 cookie 里的登录已经过期。请再贴一次新的。"));
        }
    }
    validate_session(&token.value, &csrf.value)?;
    Ok(ParsedLogin {
        auth_token: token.value.clone(),
        ct0: csrf.value.clone(),
        expires_at_millis: expires,
    })
}

pub fn parse(text: &str, now_epoch_ms: i64) -> BizResult<ParsedLogin> {
    let pieces = parse_pieces(text)?;
    finish_parse(&pieces, now_epoch_ms)
}

fn looks_like_blob(text: &str) -> bool {
    if text.is_empty() {
        return false;
    }
    text.starts_with('{')
        || text.starts_with('[')
        || text.contains(';')
        || text.contains('\t')
        || text.contains("auth_token")
        || text.contains("ct0=")
}

pub struct LoginChoice {
    pub auth_token: String,
    pub ct0: String,
    pub save: bool,
    pub expires_at_millis: Option<i64>,
}

pub fn choose(
    paste: &str,
    auth_token: &str,
    ct0: &str,
    saved: Option<(&str, &str)>,
    remember: bool,
    now_epoch_ms: i64,
) -> BizResult<LoginChoice> {
    let pasted = paste.trim();
    let mut blob = String::from(pasted);
    if blob.is_empty() {
        let token_field = auth_token.trim();
        let csrf_field = ct0.trim();
        if looks_like_blob(token_field) {
            blob = token_field.to_string();
        } else if looks_like_blob(csrf_field) {
            blob = csrf_field.to_string();
        }
    }
    if !blob.is_empty() {
        let parsed = parse(&blob, now_epoch_ms)?;
        return Ok(LoginChoice {
            auth_token: parsed.auth_token,
            ct0: parsed.ct0,
            save: remember,
            expires_at_millis: parsed.expires_at_millis,
        });
    }
    let token = auth_token.trim();
    let csrf = ct0.trim();
    if token.is_empty() && csrf.is_empty() {
        let (saved_token, saved_ct0) = saved.ok_or_else(|| {
            BizError::x_collect("需要登录 cookie。留空会使用已保存的登录状态；现在还没有。应用不会读取浏览器。")
        })?;
        return Ok(LoginChoice {
            auth_token: saved_token.to_string(),
            ct0: saved_ct0.to_string(),
            save: false,
            expires_at_millis: None,
        });
    }
    if token.is_empty() || csrf.is_empty() {
        return Err(BizError::x_collect(
            "cookie 里需要同时有 auth_token 和 ct0。可以贴整段，也可以两个都填。",
        ));
    }
    validate_session(token, csrf)?;
    Ok(LoginChoice {
        auth_token: token.to_string(),
        ct0: csrf.to_string(),
        save: remember,
        expires_at_millis: None,
    })
}
