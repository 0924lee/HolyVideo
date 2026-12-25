//! Shared parsing helpers for PikPak and Telegram media references.

pub fn url_decode(value: &str) -> Option<String> {
    let bytes = value.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        match bytes[i] {
            b'%' => {
                if i + 2 >= bytes.len() {
                    return None;
                }
                let hi = char::from(bytes[i + 1]).to_digit(16)?;
                let lo = char::from(bytes[i + 2]).to_digit(16)?;
                out.push((hi * 16 + lo) as u8);
                i += 3;
            }
            b'+' => {
                out.push(b' ');
                i += 1;
            }
            other => {
                out.push(other);
                i += 1;
            }
        }
    }
    Some(String::from_utf8_lossy(&out).into_owned())
}

fn is_url_safe(byte: u8) -> bool {
    byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'_' | b'.' | b'*')
}

/// Matches Java URLEncoder.encode(value, UTF-8).replace("+", "%20").
pub fn url_encode(value: &str) -> String {
    let mut out = String::new();
    for &byte in value.as_bytes() {
        if is_url_safe(byte) {
            out.push(byte as char);
        } else if byte == b' ' {
            out.push_str("%20");
        } else {
            out.push_str(&format!("%{:02X}", byte));
        }
    }
    out
}

pub const PIKPAK_VERSION: &str = "pp1";
pub const PIKPAK_ORIGIN: &str = "-";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PikPakRef {
    pub gcid: String,
    pub file_id: String,
    pub media_id: Option<String>,
    pub folder_id: String,
}

impl PikPakRef {
    pub fn parse(raw: &str) -> Option<Self> {
        let text = raw.trim();
        let parts: Vec<&str> = text.split('.').collect();
        if parts.len() != 5 || parts[0] != PIKPAK_VERSION {
            return None;
        }
        let gcid = url_decode(parts[1])?;
        let file_id = url_decode(parts[2])?;
        let media = url_decode(parts[3])?;
        let folder = url_decode(parts[4])?;
        if gcid.trim().is_empty() || file_id.trim().is_empty() {
            return None;
        }
        let media_id = if media.trim().is_empty() || media == PIKPAK_ORIGIN {
            None
        } else {
            Some(media)
        };
        Some(Self { gcid, file_id, media_id, folder_id: folder })
    }

    pub fn media_key(&self) -> String {
        let media = self.media_id.as_deref().unwrap_or(PIKPAK_ORIGIN);
        [
            PIKPAK_VERSION.to_string(),
            url_encode(&self.gcid),
            url_encode(&self.file_id),
            url_encode(media),
            url_encode(&self.folder_id),
        ]
        .join(".")
    }
}

pub const PIKPAK_SCHEME: &str = "holyvideo-pp";

/// Returns (gcid, fileId, mediaId?) for one PikPak player address.
pub fn pikpak_playback_parse(url: &str) -> Option<(String, String, Option<String>)> {
    let text = url.trim();
    let prefix = format!("{}://", PIKPAK_SCHEME);
    let body = text.strip_prefix(&prefix)?;
    let parts: Vec<&str> = body.split('/').collect();
    if parts.len() != 3 {
        return None;
    }
    let gcid = url_decode(parts[0])?;
    let file_id = url_decode(parts[1])?;
    let media = url_decode(parts[2])?;
    if gcid.trim().is_empty() || file_id.trim().is_empty() {
        return None;
    }
    let media_id = if media.trim().is_empty() || media == PIKPAK_ORIGIN {
        None
    } else {
        Some(media)
    };
    Some((gcid, file_id, media_id))
}

pub fn pikpak_stream_url(gcid: &str, file_id: &str, media_id: Option<&str>) -> String {
    format!(
        "{}://{}/{}/{}",
        PIKPAK_SCHEME,
        url_encode(gcid),
        url_encode(file_id),
        url_encode(media_id.unwrap_or(PIKPAK_ORIGIN))
    )
}

pub fn telegram_media_key(chat_id: i64, message_id: i64) -> String {
    format!("{}:{}", chat_id, message_id)
}

pub fn telegram_post_id(chat_id: i64, message_id: i64) -> String {
    format!("{}_{}", chat_id, message_id)
}

pub fn telegram_parse_media_key(raw: &str) -> Option<(i64, i64)> {
    let parts: Vec<&str> = raw.split(':').collect();
    if parts.len() != 2 {
        return None;
    }
    let chat = parts[0].parse::<i64>().ok()?;
    let message = parts[1].parse::<i64>().ok()?;
    if message <= 0 {
        return None;
    }
    Some((chat, message))
}

pub fn telegram_watch(username: &str, chat_id: i64, message_id: i64) -> String {
    let name = username.trim().strip_prefix('@').unwrap_or(username.trim());
    if !name.trim().is_empty() && !name.chars().all(|c| c.is_ascii_digit()) {
        return format!("https://t.me/{}/{}", name, message_id);
    }
    let internal = if chat_id <= -1_000_000_000_000 {
        (chat_id.unsigned_abs() - 1_000_000_000_000).to_string()
    } else if chat_id < 0 {
        chat_id.unsigned_abs().to_string()
    } else {
        chat_id.to_string()
    };
    format!("https://t.me/c/{}/{}", internal, message_id)
}

pub fn telegram_account_label(username: &str, title: &str, chat_id: i64) -> String {
    let name = username.trim().strip_prefix('@').unwrap_or(username.trim());
    if !name.trim().is_empty() {
        return format!("@{}", name);
    }
    if !title.trim().is_empty() {
        return title.to_string();
    }
    chat_id.to_string()
}
