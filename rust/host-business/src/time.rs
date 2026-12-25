use chrono::{DateTime, Datelike, FixedOffset, NaiveDateTime, TimeZone, Timelike, Utc};
use regex::Regex;
use std::sync::OnceLock;

fn offset_suffix_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[+-][0-9]{2}:?[0-9]{2}$").unwrap())
}

fn shanghai_offset() -> FixedOffset {
    FixedOffset::east_opt(8 * 3600).unwrap()
}

/// Parses an ISO offset date-time like java.time.OffsetDateTime.parse (ISO_OFFSET_DATE_TIME).
pub fn parse_iso_offset_datetime(text: &str) -> Option<DateTime<Utc>> {
    let t_pos = text.find('T')?;
    if t_pos != 10 {
        return None;
    }
    if let Ok(dt) = DateTime::parse_from_rfc3339(text) {
        if dt.offset().local_minus_utc().abs() > 18 * 3600 {
            return None;
        }
        return Some(dt.with_timezone(&Utc));
    }
    let date_part = &text[..t_pos];
    let rest = &text[t_pos + 1..];
    let (time_part, offset_part) = if let Some(stripped) = rest.strip_suffix('Z') {
        (stripped, "Z")
    } else if let Some(pos) = rest.rfind(|c| c == '+' || c == '-') {
        if pos == 0 {
            return None;
        }
        (&rest[..pos], &rest[pos..])
    } else {
        return None;
    };
    let offset_seconds = if offset_part == "Z" {
        0
    } else {
        let sign = if offset_part.starts_with('+') { 1 } else { -1 };
        let body = &offset_part[1..];
        if !body.is_ascii() {
            return None;
        }
        let (h, m, s) = if let Some((a, b)) = body.split_once(':') {
            match b.split_once(':') {
                Some((mm, ss)) => (a, mm, ss),
                None => (a, b, "0"),
            }
        } else if body.len() == 2 {
            (body, "00", "0")
        } else if body.len() == 4 {
            (&body[..2], &body[2..], "0")
        } else if body.len() == 6 {
            (&body[..2], &body[2..4], &body[4..])
        } else {
            return None;
        };
        if !h.bytes().all(|b| b.is_ascii_digit())
            || !m.bytes().all(|b| b.is_ascii_digit())
            || !s.bytes().all(|b| b.is_ascii_digit())
        {
            return None;
        }
        let hours: i32 = h.parse().ok()?;
        let minutes: i32 = m.parse().ok()?;
        let seconds: i32 = s.parse().ok()?;
        if hours > 18 || minutes > 59 || seconds > 59 {
            return None;
        }
        let total = hours * 3600 + minutes * 60 + seconds;
        if total > 18 * 3600 {
            return None;
        }
        sign * total
    };
    let mut normalized_time = time_part.to_string();
    if normalized_time.matches(':').count() == 1 {
        normalized_time.push_str(":00");
    }
    let naive = NaiveDateTime::parse_from_str(
        &format!("{}T{}", date_part, normalized_time),
        "%Y-%m-%dT%H:%M:%S%.f",
    )
    .ok()?;
    let utc_naive = naive - chrono::Duration::seconds(offset_seconds as i64);
    Some(Utc.from_utc_datetime(&utc_naive))
}

fn exact_pattern_len_ok(text: &str, pattern: &str) -> bool {
    let expected_len = match pattern {
        "%Y-%m-%d %H:%M:%S" | "%Y/%m/%d %H:%M:%S" | "%Y.%m.%d %H:%M:%S" | "%Y-%m-%dT%H:%M:%S" => 19,
        "%Y-%m-%d %H:%M" | "%Y/%m/%d %H:%M" | "%Y.%m.%d %H:%M" => 16,
        "%Y-%m-%dT%H:%M:%S%.3f" => 23,
        _ => return true,
    };
    text.len() == expected_len && text.is_ascii()
}

/// ShanghaiTime.parseEpochMillis in catalog/ShanghaiTime.kt.
pub fn parse_epoch_millis(raw: &str) -> i64 {
    let text = raw.trim();
    if text.is_empty() {
        return 0;
    }
    if text.ends_with('Z') || offset_suffix_re().is_match(text) {
        if let Some(dt) = parse_iso_offset_datetime(text) {
            return dt.timestamp_millis();
        }
    }
    let patterns = [
        "%Y-%m-%d %H:%M:%S",
        "%Y-%m-%d %H:%M",
        "%Y/%m/%d %H:%M:%S",
        "%Y/%m/%d %H:%M",
        "%Y.%m.%d %H:%M:%S",
        "%Y.%m.%d %H:%M",
        "%Y-%m-%dT%H:%M:%S",
        "%Y-%m-%dT%H:%M:%S%.3f",
    ];
    for pattern in patterns {
        if !exact_pattern_len_ok(text, pattern) {
            continue;
        }
        if let Ok(naive) = NaiveDateTime::parse_from_str(text, pattern) {
            let local = shanghai_offset().from_local_datetime(&naive);
            if let Some(dt) = local.single() {
                return dt.timestamp_millis();
            }
            if let Some(dt) = local.earliest() {
                return dt.timestamp_millis();
            }
        }
    }
    0
}

pub fn duration_label_to_millis(label: &str) -> i64 {
    let parts: Vec<&str> = label.trim().split(':').collect();
    if parts.len() < 2 || parts.len() > 3 {
        return 0;
    }
    let mut numbers = Vec::with_capacity(parts.len());
    for part in parts {
        let Some(n) = crate::json_compat::kotlin_long_or_null(part) else {
            return 0;
        };
        numbers.push(n);
    }
    let seconds = if numbers.len() == 2 {
        numbers[0].wrapping_mul(60).wrapping_add(numbers[1])
    } else {
        numbers[0]
            .wrapping_mul(3600)
            .wrapping_add(numbers[1].wrapping_mul(60))
            .wrapping_add(numbers[2])
    };
    seconds.wrapping_mul(1000)
}

pub fn format_clock(ms: i64) -> String {
    if ms <= 0 {
        return "0:00".into();
    }
    let total = ms / 1000;
    let hours = total / 3600;
    let minutes = (total % 3600) / 60;
    let seconds = total % 60;
    if hours > 0 {
        format!("{}:{:02}:{:02}", hours, minutes, seconds)
    } else {
        format!("{}:{:02}", minutes, seconds)
    }
}

pub fn format_shanghai(dt: &DateTime<Utc>) -> String {
    let local = dt.with_timezone(&shanghai_offset());
    format!(
        "{:04}-{:02}-{:02} {:02}:{:02}:{:02}",
        local.year(),
        local.month(),
        local.day(),
        local.hour(),
        local.minute(),
        local.second()
    )
}

pub fn format_utc(dt: &DateTime<Utc>) -> String {
    let utc = dt.with_timezone(&Utc);
    format!(
        "{:04}-{:02}-{:02}T{:02}:{:02}:{:02}Z",
        utc.year(),
        utc.month(),
        utc.day(),
        utc.hour(),
        utc.minute(),
        utc.second()
    )
}

pub fn shanghai_year(dt: &DateTime<Utc>) -> String {
    let local = dt.with_timezone(&shanghai_offset());
    format!("{:04}", local.year())
}

pub fn instant_from_epoch_millis(ms: i64) -> Option<DateTime<Utc>> {
    Utc.timestamp_millis_opt(ms).single()
}
