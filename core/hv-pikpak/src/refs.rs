use percent_encoding::{percent_decode_str, utf8_percent_encode, AsciiSet, NON_ALPHANUMERIC};
use url::Url;

use crate::errors::PikPakError;

const UNRESERVED: &AsciiSet = &NON_ALPHANUMERIC
    .remove(b'-')
    .remove(b'_')
    .remove(b'.')
    .remove(b'*');

/// 分享链接解析结果。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PikPakShareLink {
    pub share_id: String,
    pub pass_code: Option<String>,
}

impl PikPakShareLink {
    /// 解析 PikPak 分享链接，例如 `https://mypikpak.com/s/<share_id>?pass_code=xxxx`
    /// 以及 `https://www.pikpak.com/s/<share_id>` 等变体。
    pub fn parse(raw: &str) -> Result<Self, PikPakError> {
        let text = raw.trim();
        if text.is_empty() {
            return Err(PikPakError::validation("请填写 PikPak 分享链接。"));
        }
        let with_scheme = if text.contains("://") {
            text.to_string()
        } else {
            format!("https://{}", text)
        };
        let url = Url::parse(&with_scheme)
            .map_err(|_| PikPakError::validation("这不是 PikPak 分享链接。"))?;
        let scheme = url.scheme().to_lowercase();
        if scheme != "http" && scheme != "https" {
            return Err(PikPakError::validation("这不是 PikPak 分享链接。"));
        }
        if !url.username().is_empty() || url.password().is_some() {
            return Err(PikPakError::validation("这不是 PikPak 分享链接。"));
        }
        let host = url.host_str().unwrap_or("").to_lowercase();
        let allowed = [
            "mypikpak.com",
            "www.mypikpak.com",
            "pikpak.com",
            "www.pikpak.com",
        ];
        if !allowed.contains(&host.as_str()) {
            return Err(PikPakError::validation("这不是 PikPak 分享链接。"));
        }
        if let Some(port) = url.port() {
            if port != 80 && port != 443 {
                return Err(PikPakError::validation("这不是 PikPak 分享链接。"));
            }
        }
        let segments: Vec<&str> = url
            .path()
            .split('/')
            .filter(|segment| !segment.is_empty())
            .collect();
        if segments.len() != 2 || segments[0] != "s" {
            return Err(PikPakError::validation("这不是 PikPak 分享链接。"));
        }
        let share_id = segments[1];
        if !share_id
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-')
            || !(4..=128).contains(&share_id.len())
        {
            return Err(PikPakError::validation("分享编号无效。"));
        }
        let mut pass_code: Option<String> = None;
        for (key, value) in url.query_pairs() {
            if key.eq_ignore_ascii_case("pass_code") || key.eq_ignore_ascii_case("passcode") {
                let cleaned = value.trim().to_string();
                if !cleaned.is_empty() {
                    if cleaned.len() > 32
                        || !cleaned
                            .chars()
                            .all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-')
                    {
                        return Err(PikPakError::validation("提取码无效。"));
                    }
                    pass_code = Some(cleaned);
                }
            }
        }
        Ok(Self {
            share_id: share_id.to_string(),
            pass_code,
        })
    }

    pub fn canonical_url(&self) -> String {
        match &self.pass_code {
            Some(code) => format!("https://mypikpak.com/s/{}?pass_code={}", self.share_id, code),
            None => format!("https://mypikpak.com/s/{}", self.share_id),
        }
    }
}

/// 单个 PikPak 视频的身份。不包含会过期的 CDN 签名地址。
#[derive(Debug, Clone, PartialEq, Eq, Hash)]
pub struct PikPakRef {
    pub gcid: String,
    pub file_id: String,
    pub media_id: Option<String>,
    pub folder_id: String,
}

impl PikPakRef {
    pub const VERSION: &'static str = "pp1";
    pub const ORIGIN: &'static str = "-";

    pub fn new(
        gcid: impl Into<String>,
        file_id: impl Into<String>,
        media_id: Option<String>,
        folder_id: impl Into<String>,
    ) -> Self {
        Self {
            gcid: gcid.into(),
            file_id: file_id.into(),
            media_id: media_id.filter(|id| !id.trim().is_empty()),
            folder_id: folder_id.into(),
        }
    }

    pub fn media_key(&self) -> String {
        format!(
            "{}.{}.{}.{}.{}",
            Self::VERSION,
            encode_component(&self.gcid),
            encode_component(&self.file_id),
            encode_component(self.media_id.as_deref().unwrap_or(Self::ORIGIN)),
            encode_component(&self.folder_id)
        )
    }

    pub fn parse(raw: &str) -> Option<Self> {
        let parts: Vec<&str> = raw.trim().split('.').collect();
        if parts.len() != 5 || parts[0] != Self::VERSION {
            return None;
        }
        let gcid = decode_component(parts[1]);
        let file_id = decode_component(parts[2]);
        let media = decode_component(parts[3]);
        let folder = decode_component(parts[4]);
        if gcid.is_empty() || file_id.is_empty() {
            return None;
        }
        Some(Self {
            gcid,
            file_id,
            media_id: if media.is_empty() || media == Self::ORIGIN {
                None
            } else {
                Some(media)
            },
            folder_id: folder,
        })
    }
}

fn encode_component(value: &str) -> String {
    utf8_percent_encode(value, UNRESERVED).to_string()
}

fn decode_component(value: &str) -> String {
    let prepared = value.replace('+', " ");
    percent_decode_str(&prepared)
        .decode_utf8_lossy()
        .into_owned()
}

/// 播放器地址：只含引用，不带 CDN 签名。
pub struct PikPakPlayback;

impl PikPakPlayback {
    pub const SCHEME: &'static str = "holyvideo-pp";

    pub fn stream_url(gcid: &str, file_id: &str, media_id: Option<&str>) -> String {
        let media = media_id
            .filter(|value| !value.trim().is_empty())
            .unwrap_or(PikPakRef::ORIGIN);
        format!(
            "{}://{}/{}/{}",
            Self::SCHEME,
            encode_component(gcid),
            encode_component(file_id),
            encode_component(media)
        )
    }

    pub fn parse(url: &str) -> Option<(String, String, Option<String>)> {
        let text = url.trim();
        let body = text.strip_prefix("holyvideo-pp://")?;
        let parts: Vec<&str> = body.split('/').collect();
        if parts.len() != 3 {
            return None;
        }
        let gcid = decode_component(parts[0]);
        let file_id = decode_component(parts[1]);
        let media = decode_component(parts[2]);
        if gcid.is_empty() || file_id.is_empty() {
            return None;
        }
        Some((
            gcid,
            file_id,
            if media.is_empty() || media == PikPakRef::ORIGIN {
                None
            } else {
                Some(media)
            },
        ))
    }

    pub fn is_stream_url(url: &str) -> bool {
        Self::parse(url).is_some()
    }

    pub fn keep(
        same_clip: bool,
        player_started: bool,
        resolving: bool,
        restore_seek: bool,
    ) -> bool {
        if restore_seek || !same_clip {
            return false;
        }
        player_started || resolving
    }
}

/// 缩略图/签名 URL 过期判断。
pub struct PikPakLinks;

impl PikPakLinks {
    pub fn expired(url: &str, now_epoch_sec: i64) -> bool {
        let text = url.trim();
        if text.is_empty() {
            return true;
        }
        let Some((_, query)) = text.split_once('?') else {
            return false;
        };
        for pair in query.split('&') {
            let (name, value) = match pair.split_once('=') {
                Some((name, value)) => (name.to_lowercase(), value),
                None => (pair.to_lowercase(), ""),
            };
            if name == "expire" || name == "expires" || name == "e" {
                let Ok(epoch) = value.parse::<i64>() else {
                    return false;
                };
                let seconds = if epoch > 10_000_000_000 {
                    epoch / 1000
                } else {
                    epoch
                };
                return seconds <= now_epoch_sec;
            }
        }
        false
    }
}
