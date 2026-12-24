use serde_json::{Map, Value};
use std::cmp::Ordering;

pub type JMap = Map<String, Value>;

/// kotlinx JsonPrimitive.contentOrNull: JsonNull -> None, object/array -> None,
/// primitive content otherwise (numbers keep their lexical form).
pub fn content_or_null(value: Option<&Value>) -> Option<String> {
    match value {
        None | Some(Value::Null) => None,
        Some(Value::String(s)) => Some(s.clone()),
        Some(Value::Number(n)) => Some(n.to_string()),
        Some(Value::Bool(b)) => Some(if *b { "true".into() } else { "false".into() }),
        Some(_) => None,
    }
}

pub fn content(value: &Value) -> String {
    content_or_null(Some(value)).unwrap_or_default()
}

pub fn as_text(value: Option<&Value>) -> String {
    content_or_null(value).unwrap_or_default()
}

pub fn scalar(value: Option<&Value>) -> String {
    content_or_null(value).unwrap_or_default().trim().to_string()
}

pub fn primitive_is_blank(value: Option<&Value>) -> bool {
    content_or_null(value).map(|s| s.trim().is_empty()).unwrap_or(true)
}

pub fn obj<'a>(value: &'a Value, key: &str) -> Option<&'a JMap> {
    value.as_object().and_then(|m| m.get(key)).and_then(Value::as_object)
}

pub fn arr<'a>(value: &'a Value, key: &str) -> Option<&'a Vec<Value>> {
    value.as_object().and_then(|m| m.get(key)).and_then(Value::as_array)
}

/// StringJsonLexer.consumeNumericLiteralFully on a JsonPrimitive content.
/// Accepts a plain JSON integer literal (no whitespace, no fraction/exponent)
/// and checks the Long range before returning an Int range checked value.
pub fn json_long_or_null(value: Option<&Value>) -> Option<i64> {
    let text = content_or_null(value)?;
    parse_json_integer_literal(&text)
}

fn parse_json_integer_literal(text: &str) -> Option<i64> {
    if text.is_empty() {
        return None;
    }
    let bytes = text.as_bytes();
    let mut index = 0usize;
    if bytes[0] == b'-' {
        index = 1;
        if index == bytes.len() {
            return None;
        }
    }
    // JSON integer: 0 or [1-9][0-9]*
    if bytes[index] == b'0' {
        if index + 1 != bytes.len() {
            return None;
        }
    } else if bytes[index].is_ascii_digit() {
        let mut i = index;
        while i < bytes.len() {
            if !bytes[i].is_ascii_digit() {
                return None;
            }
            i += 1;
        }
    } else {
        return None;
    }
    text.parse::<i64>().ok()
}

pub fn json_int_or_null(value: Option<&Value>) -> Option<i32> {
    let n = json_long_or_null(value)?;
    if (-2_147_483_648..=2_147_483_647).contains(&n) {
        Some(n as i32)
    } else {
        None
    }
}

/// kotlinx JsonPrimitive.booleanOrNull: content equals "true"/"false" ignoring case.
pub fn json_bool_or_null(value: Option<&Value>) -> Option<bool> {
    let text = content_or_null(value)?;
    if text.eq_ignore_ascii_case("true") {
        Some(true)
    } else if text.eq_ignore_ascii_case("false") {
        Some(false)
    } else {
        None
    }
}

/// Kotlin String.toLongOrNull() (leading + sign and leading zeros accepted, no trim).
pub fn kotlin_long_or_null(text: &str) -> Option<i64> {
    if text.is_empty() {
        return None;
    }
    let bytes = text.as_bytes();
    let (negative, digits) = match bytes[0] {
        b'-' => (true, &bytes[1..]),
        b'+' => (false, &bytes[1..]),
        _ => (false, bytes),
    };
    if digits.is_empty() || !digits.iter().all(|b| b.is_ascii_digit()) {
        return None;
    }
    let mut acc: i128 = 0;
    for b in digits {
        acc = acc * 10 + (b - b'0') as i128;
        if acc > (i64::MAX as i128) + 1 {
            return None;
        }
    }
    let signed = if negative { -acc } else { acc };
    if signed < i64::MIN as i128 || signed > i64::MAX as i128 {
        return None;
    }
    Some(signed as i64)
}

/// Kotlin String.toIntOrNull().
pub fn kotlin_int_or_null(text: &str) -> Option<i32> {
    let n = kotlin_long_or_null(text)?;
    if (-2_147_483_648..=2_147_483_647).contains(&n) {
        Some(n as i32)
    } else {
        None
    }
}

pub fn kotlin_double_or_null(text: &str) -> Option<f64> {
    if text.is_empty() {
        return None;
    }
    // Kotlin uses java.lang.Double.parseDouble semantics; Rust's f64 parser
    // accepts standard decimal/scientific forms and infinity/nan spellings.
    let trimmed = text;
    if trimmed.eq_ignore_ascii_case("nan") {
        return Some(f64::NAN);
    }
    if trimmed.eq_ignore_ascii_case("infinity") || trimmed == "+Infinity" {
        return Some(f64::INFINITY);
    }
    if trimmed == "-Infinity" {
        return Some(f64::NEG_INFINITY);
    }
    trimmed.parse::<f64>().ok()
}

pub fn truth(obj: &JMap, key: &str) -> bool {
    let Some(value) = obj.get(key) else { return false };
    if value.is_object() || value.is_array() {
        return false;
    }
    if json_bool_or_null(Some(value)) == Some(true) {
        return true;
    }
    if content_or_null(Some(value)).as_deref() == Some("true") {
        return true;
    }
    json_int_or_null(Some(value)) == Some(1)
}

pub fn flag(obj: Option<&JMap>, key: &str) -> bool {
    let Some(value) = obj.and_then(|m| m.get(key)) else { return false };
    if value.is_object() || value.is_array() {
        return false;
    }
    if json_bool_or_null(Some(value)) == Some(true) {
        return true;
    }
    if content_or_null(Some(value)).as_deref() == Some("true") {
        return true;
    }
    json_int_or_null(Some(value)) == Some(1)
}

pub fn utf16_len(s: &str) -> usize {
    s.encode_utf16().count()
}

pub fn take_utf16(s: &str, limit: usize) -> String {
    let mut out = String::new();
    let mut used = 0usize;
    for ch in s.chars() {
        let width = ch.len_utf16();
        if used + width > limit {
            break;
        }
        out.push(ch);
        used += width;
    }
    out
}

pub fn cmp_utf16(a: &str, b: &str) -> Ordering {
    a.encode_utf16().cmp(b.encode_utf16())
}

/// kotlinx.serialization.json.internal.PrettyPrint / printQuoted escaping.
pub fn json_escape_into(out: &mut String, value: &str) {
    out.push('"');
    for ch in value.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\t' => out.push_str("\\t"),
            '\u{0008}' => out.push_str("\\b"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\u{000C}' => out.push_str("\\f"),
            c if (c as u32) < 0x20 => {
                out.push_str(&format!("\\u{:04x}", c as u32));
            }
            c => out.push(c),
        }
    }
    out.push('"');
}

pub fn json_quoted(value: &str) -> String {
    let mut out = String::with_capacity(value.len() + 2);
    json_escape_into(&mut out, value);
    out
}

/// Compact kotlinx JsonElement string for the limited shapes used here
/// (objects built with insertion order, arrays, primitives).
pub fn encode_compact(value: &Value) -> String {
    match value {
        Value::Null => "null".into(),
        Value::Bool(b) => b.to_string(),
        Value::Number(n) => n.to_string(),
        Value::String(s) => json_quoted(s),
        Value::Array(items) => {
            let mut out = String::from("[");
            for (i, item) in items.iter().enumerate() {
                if i > 0 {
                    out.push(',');
                }
                out.push_str(&encode_compact(item));
            }
            out.push(']');
            out
        }
        Value::Object(map) => {
            let mut out = String::from("{");
            for (i, (k, v)) in map.iter().enumerate() {
                if i > 0 {
                    out.push(',');
                }
                json_escape_into(&mut out, k);
                out.push(':');
                out.push_str(&encode_compact(v));
            }
            out.push('}');
            out
        }
    }
}

/// kotlinx prettyPrint (4 spaces). Arrays/objects each item on its own line,
/// empty containers rendered as [] / {} on one line. Matches Json { prettyPrint = true }.
pub fn encode_pretty(value: &Value, indent: usize) -> String {
    match value {
        Value::Array(items) => {
            if items.is_empty() {
                return "[]".into();
            }
            let mut out = String::from("[\n");
            let pad = " ".repeat(indent + 4);
            for (i, item) in items.iter().enumerate() {
                if i > 0 {
                    out.push_str(",\n");
                }
                out.push_str(&pad);
                out.push_str(&encode_pretty(item, indent + 4));
            }
            out.push('\n');
            out.push_str(&" ".repeat(indent));
            out.push(']');
            out
        }
        Value::Object(map) => {
            if map.is_empty() {
                return "{}".into();
            }
            let mut out = String::from("{\n");
            let pad = " ".repeat(indent + 4);
            for (i, (k, v)) in map.iter().enumerate() {
                if i > 0 {
                    out.push_str(",\n");
                }
                out.push_str(&pad);
                json_escape_into(&mut out, k);
                out.push_str(": ");
                out.push_str(&encode_pretty(v, indent + 4));
            }
            out.push('\n');
            out.push_str(&" ".repeat(indent));
            out.push('}');
            out
        }
        other => encode_compact(other),
    }
}

pub fn str_field(map: &JMap, key: &str) -> String {
    content_or_null(map.get(key)).unwrap_or_default()
}

pub fn string_opt(map: &JMap, keys: &[&str]) -> Option<String> {
    for key in keys {
        if let Some(value) = map.get(*key) {
            let text = as_text(Some(value));
            if !text.trim().is_empty() {
                return Some(text);
            }
        }
    }
    None
}

pub fn first_nonblank<'a>(values: impl IntoIterator<Item = &'a str>) -> String {
    values
        .into_iter()
        .find(|v| !v.trim().is_empty())
        .unwrap_or("")
        .to_string()
}

pub fn blank_to(s: &str, fallback: &str) -> String {
    if s.trim().is_empty() {
        fallback.to_string()
    } else {
        s.to_string()
    }
}
