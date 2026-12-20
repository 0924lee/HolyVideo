use std::collections::BTreeMap;

use crate::error::XCollectError;
use crate::session::XSession;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ParsedLogin {
    pub session: XSession,
    pub expires_at_millis: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct LoginChoice {
    pub session: XSession,
    pub save: bool,
    pub expires_at_millis: Option<i64>,
}

/// 对照 Android `XCookiePaste`：从粘贴的 cookie 中提取 auth_token 与 ct0。
pub struct XCookiePaste;

#[derive(Debug, Clone)]
struct Piece {
    value: String,
    expires_at_millis: Option<i64>,
}

const KEPT: [&str; 2] = ["auth_token", "ct0"];

impl XCookiePaste {
    pub fn parse(text: &str, now_millis: i64) -> Result<ParsedLogin, XCollectError> {
        let stripped = text.trim();
        let stripped = stripped.strip_prefix("Cookie:").unwrap_or(stripped);
        let stripped = stripped.strip_prefix("cookie:").unwrap_or(stripped).trim();
        if stripped.is_empty() {
            return Err(XCollectError::new(
                "请贴上 cookie。应用不会读取浏览器。",
            ));
        }
        let pieces = if stripped.starts_with('{') || stripped.starts_with('[') {
            parse_json(stripped)?
        } else {
            parse_lines(stripped)
        };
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
            return Err(XCollectError::new(format!(
                "cookie 里缺少 {}。请贴完整的登录 cookie。",
                missing.join(" 和 ")
            )));
        }
        let expires = [token.and_then(|p| p.expires_at_millis), csrf.and_then(|p| p.expires_at_millis)]
            .into_iter()
            .flatten()
            .min();
        if let Some(expires) = expires {
            if now_millis >= expires {
                return Err(XCollectError::new(
                    "这段 cookie 里的登录已经过期。请再贴一次新的。",
                ));
            }
        }
        let session = XSession::new(token.unwrap().value.clone(), csrf.unwrap().value.clone());
        session.validate()?;
        Ok(ParsedLogin {
            session,
            expires_at_millis: expires,
        })
    }

    pub fn choose(
        paste: &str,
        auth_token: &str,
        ct0: &str,
        saved: Option<&XSession>,
        remember: bool,
        now_millis: i64,
    ) -> Result<LoginChoice, XCollectError> {
        let blob = {
            let pasted = paste.trim();
            if !pasted.is_empty() {
                pasted.to_string()
            } else {
                let token_field = auth_token.trim();
                let csrf_field = ct0.trim();
                if looks_like_blob(token_field) {
                    token_field.to_string()
                } else if looks_like_blob(csrf_field) {
                    csrf_field.to_string()
                } else {
                    String::new()
                }
            }
        };
        if !blob.is_empty() {
            let parsed = Self::parse(&blob, now_millis)?;
            return Ok(LoginChoice {
                session: parsed.session,
                save: remember,
                expires_at_millis: parsed.expires_at_millis,
            });
        }
        let token = auth_token.trim();
        let csrf = ct0.trim();
        if token.is_empty() && csrf.is_empty() {
            let session = saved
                .cloned()
                .ok_or_else(|| {
                    XCollectError::new(
                        "需要登录 cookie。留空会使用已保存的登录状态；现在还没有。应用不会读取浏览器。",
                    )
                })?;
            return Ok(LoginChoice {
                session,
                save: false,
                expires_at_millis: None,
            });
        }
        if token.is_empty() || csrf.is_empty() {
            return Err(XCollectError::new(
                "cookie 里需要同时有 auth_token 和 ct0。可以贴整段，也可以两个都填。",
            ));
        }
        let session = XSession::new(token, csrf);
        session.validate()?;
        Ok(LoginChoice {
            session,
            save: remember,
            expires_at_millis: None,
        })
    }
}

pub fn login_still_valid(expires_at_millis: Option<i64>, now_millis: i64) -> bool {
    match expires_at_millis {
        None => true,
        Some(expires) if expires <= 0 => true,
        Some(expires) => now_millis < expires,
    }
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

fn parse_lines(text: &str) -> BTreeMap<String, Piece> {
    let mut found = BTreeMap::new();
    for raw in text.split(|c| c == '\n' || c == '\r') {
        let mut line = raw.trim();
        if line.is_empty() {
            continue;
        }
        if let Some(rest) = line.strip_prefix("#HttpOnly_") {
            line = rest;
        } else if line.starts_with('#') {
            continue;
        }
        if line.contains('\t') {
            let parts: Vec<&str> = line.split('\t').collect();
            if parts.len() >= 7 && !parts[5].is_empty() && KEPT.contains(&parts[5]) {
                let expiry = parts[4]
                    .trim()
                    .parse::<i64>()
                    .ok()
                    .filter(|v| *v > 0)
                    .map(|v| v * 1000);
                found.insert(
                    parts[5].to_string(),
                    Piece {
                        value: decode(parts[6]),
                        expires_at_millis: expiry,
                    },
                );
            }
            continue;
        }
        for piece in line.split(';') {
            let trimmed = piece.trim();
            let Some(eq) = trimmed.find('=') else {
                continue;
            };
            if eq == 0 {
                continue;
            }
            let name = trimmed[..eq].trim();
            if !KEPT.contains(&name) {
                continue;
            }
            found.insert(
                name.to_string(),
                Piece {
                    value: decode(&unquote(&trimmed[eq + 1..])),
                    expires_at_millis: None,
                },
            );
        }
    }
    found
}

fn parse_json(text: &str) -> Result<BTreeMap<String, Piece>, XCollectError> {
    let value: serde_json::Value = serde_json::from_str(text)
        .map_err(|_| XCollectError::new("cookie JSON 无法解析。"))?;
    let mut found = BTreeMap::new();
    collect_json(&value, &mut found);
    Ok(found)
}

fn collect_json(value: &serde_json::Value, found: &mut BTreeMap<String, Piece>) {
    match value {
        serde_json::Value::Array(items) => {
            for item in items {
                collect_json(item, found);
            }
        }
        serde_json::Value::Object(map) => {
            let mut name = String::new();
            for key in ["name", "Name"] {
                if let Some(text) = map.get(key).and_then(primitive_text) {
                    if !text.trim().is_empty() {
                        name = text.trim().to_string();
                        break;
                    }
                }
            }
            if !name.is_empty() {
                if KEPT.contains(&name.as_str()) {
                    let raw = map.get("value").or_else(|| map.get("Value"));
                    found.insert(
                        name,
                        Piece {
                            value: decode(&raw.and_then(primitive_text).unwrap_or_default()),
                            expires_at_millis: expiry_millis(map),
                        },
                    );
                }
                return;
            }
            for key in ["cookies", "Cookies"] {
                if let Some(serde_json::Value::Array(items)) = map.get(key) {
                    collect_json(&serde_json::Value::Array(items.clone()), found);
                    return;
                }
            }
            for (key, value) in map {
                if !KEPT.contains(&key.as_str()) {
                    continue;
                }
                if let serde_json::Value::String(text) = value {
                    found.insert(
                        key.clone(),
                        Piece {
                            value: decode(text),
                            expires_at_millis: None,
                        },
                    );
                } else if let serde_json::Value::Number(number) = value {
                    found.insert(
                        key.clone(),
                        Piece {
                            value: number.to_string(),
                            expires_at_millis: None,
                        },
                    );
                }
            }
        }
        _ => {}
    }
}

fn primitive_text(value: &serde_json::Value) -> Option<String> {
    match value {
        serde_json::Value::String(text) => Some(text.clone()),
        serde_json::Value::Number(number) => Some(number.to_string()),
        _ => None,
    }
}

fn expiry_millis(map: &serde_json::Map<String, serde_json::Value>) -> Option<i64> {
    for key in ["expirationDate", "expires", "expiry", "expiration"] {
        let Some(value) = map.get(key) else {
            continue;
        };
        match value {
            serde_json::Value::Number(number) => {
                let raw = number.as_f64()?;
                if raw <= 0.0 {
                    continue;
                }
                let millis = if raw < 10_000_000_000.0 {
                    raw * 1000.0
                } else {
                    raw
                };
                return Some(millis as i64);
            }
            serde_json::Value::String(text) => {
                let text = text.trim();
                if text.is_empty() {
                    continue;
                }
                if let Ok(dt) = chrono::DateTime::parse_from_rfc3339(text) {
                    return Some(dt.timestamp_millis());
                }
            }
            _ => {}
        }
    }
    None
}

fn unquote(value: &str) -> String {
    let trimmed = value.trim();
    let chars: Vec<char> = trimmed.chars().collect();
    if chars.len() >= 2
        && chars[0] == chars[chars.len() - 1]
        && (chars[0] == '"' || chars[0] == '\'')
    {
        return chars[1..chars.len() - 1].iter().collect();
    }
    trimmed.to_string()
}

fn decode(value: &str) -> String {
    let trimmed = value.trim();
    if !trimmed.contains('%') {
        return trimmed.to_string();
    }
    let prepared = trimmed.replace('+', "%2B");
    percent_encoding::percent_decode_str(&prepared)
        .decode_utf8_lossy()
        .trim()
        .to_string()
}
