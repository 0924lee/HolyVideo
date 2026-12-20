use chrono::{DateTime, FixedOffset, NaiveDateTime, TimeZone, Utc};

/// 上海时区固定 UTC+8（1991 年后无夏令时，与 Android Asia/Shanghai 一致）。
pub fn shanghai_offset() -> FixedOffset {
    FixedOffset::east_opt(8 * 3600).expect("valid UTC+8 offset")
}

pub fn utc_to_shanghai(utc: DateTime<Utc>) -> DateTime<FixedOffset> {
    utc.with_timezone(&shanghai_offset())
}

pub fn shanghai_time(utc: DateTime<Utc>) -> String {
    utc_to_shanghai(utc).format("%Y-%m-%d %H:%M:%S").to_string()
}

pub fn shanghai_now_seconds() -> String {
    utc_to_shanghai(Utc::now()).format("%Y-%m-%d %H:%M:%S").to_string()
}

/// 与 Android `ShanghaiTime.parseEpochMillis` 保持一致：
/// 支持 RFC3339/带时区、常见上海本地时间格式，解析失败返回 0。
pub fn parse_epoch_millis(raw: &str) -> i64 {
    let text = raw.trim();
    if text.is_empty() {
        return 0;
    }
    if text.ends_with('Z') || looks_like_offset(text) {
        if let Ok(dt) = DateTime::parse_from_rfc3339(text) {
            return dt.timestamp_millis();
        }
        if let Ok(dt) = DateTime::parse_from_str(text, "%Y-%m-%d %H:%M:%S %z") {
            return dt.timestamp_millis();
        }
        if let Ok(dt) = DateTime::parse_from_str(text, "%Y-%m-%d %H:%M:%S%.f%z") {
            return dt.timestamp_millis();
        }
        for format in ["%Y-%m-%dT%H:%M:%S%z", "%Y-%m-%d %H:%M%z"] {
            if let Ok(dt) = DateTime::parse_from_str(text, format) {
                return dt.timestamp_millis();
            }
        }
    }
    for format in [
        "%Y-%m-%d %H:%M:%S",
        "%Y-%m-%d %H:%M",
        "%Y/%m/%d %H:%M:%S",
        "%Y/%m/%d %H:%M",
        "%Y.%m.%d %H:%M:%S",
        "%Y.%m.%d %H:%M",
        "%Y-%m-%dT%H:%M:%S",
        "%Y-%m-%dT%H:%M:%S%.f",
    ] {
        if let Ok(naive) = NaiveDateTime::parse_from_str(text, format) {
            if let Some(dt) = shanghai_offset().from_local_datetime(&naive).single() {
                return dt.timestamp_millis();
            }
        }
    }
    0
}

fn looks_like_offset(text: &str) -> bool {
    let bytes = text.as_bytes();
    if bytes.len() < 5 {
        return false;
    }
    let tail = &bytes[bytes.len() - 5..];
    (tail[0] == b'+' || tail[0] == b'-')
        && tail[1].is_ascii_digit()
        && tail[2].is_ascii_digit()
        && tail[3].is_ascii_digit()
        && tail[4].is_ascii_digit()
}

/// 与 Android `durationLabelToMillis` 一致：支持 `m:ss` 和 `h:mm:ss`。
pub fn duration_label_to_millis(label: &str) -> i64 {
    let parts: Vec<&str> = label.trim().split(':').collect();
    if parts.len() < 2 || parts.len() > 3 {
        return 0;
    }
    let mut numbers = Vec::with_capacity(parts.len());
    for part in parts {
        match part.trim().parse::<i64>() {
            Ok(value) => numbers.push(value),
            Err(_) => return 0,
        }
    }
    let seconds = if numbers.len() == 2 {
        numbers[0] * 60 + numbers[1]
    } else {
        numbers[0] * 3600 + numbers[1] * 60 + numbers[2]
    };
    seconds * 1000
}

/// 与 Android `formatClock` 一致：`0:15`、`1:02:03`。ms<=0 返回 `0:00`。
pub fn format_clock(ms: i64) -> String {
    if ms <= 0 {
        return "0:00".to_string();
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


#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_shanghai_local_and_utc() {
        let utc = Utc.with_ymd_and_hms(2026, 2, 1, 4, 0, 0).unwrap();
        assert_eq!(shanghai_time(utc), "2026-02-01 12:00:00");
        assert_eq!(parse_epoch_millis("2026-02-01 12:00:00"), utc.timestamp_millis());
        assert_eq!(
            parse_epoch_millis("2026-02-01T04:00:00Z"),
            utc.timestamp_millis()
        );
        assert_eq!(parse_epoch_millis("bad"), 0);
        assert_eq!(parse_epoch_millis(""), 0);
    }

    #[test]
    fn clock_and_duration_match_android() {
        assert_eq!(format_clock(0), "0:00");
        assert_eq!(format_clock(-5), "0:00");
        assert_eq!(format_clock(15_000), "0:15");
        assert_eq!(format_clock(90_000), "1:30");
        assert_eq!(format_clock(3_661_000), "1:01:01");
        assert_eq!(duration_label_to_millis("0:15"), 15_000);
        assert_eq!(duration_label_to_millis("1:02:03"), 3_723_000);
        assert_eq!(duration_label_to_millis(""), 0);
        assert_eq!(duration_label_to_millis("1:xx"), 0);
    }
}
