use crate::cms_urls::payload;
use crate::error::{BizError, BizResult};
use crate::json_compat::utf16_len;
use base64::Engine;
use flate2::write::GzEncoder;
use flate2::Compression;
use std::io::{Read, Write};

pub const PREFIX: &str = "hghubx-src://";
pub const MAX_BODY_CHARS: usize = 512 * 1024;
pub const MAX_UNZIPPED: usize = 2 * 1024 * 1024;

pub fn matches(text: &str) -> bool {
    text.trim().starts_with(PREFIX)
}

pub fn encode(json: &str) -> BizResult<String> {
    let mut encoder = GzEncoder::new(Vec::new(), Compression::default());
    encoder
        .write_all(json.as_bytes())
        .map_err(|_| BizError::plugin_input("分享码无法编码。"))?;
    let gzipped = encoder
        .finish()
        .map_err(|_| BizError::plugin_input("分享码无法编码。"))?;
    let body = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(gzipped);
    Ok(format!("{}{}", PREFIX, body))
}

pub fn decode(text: &str) -> BizResult<String> {
    let trimmed = text.trim();
    let body = if let Some(rest) = trimmed.strip_prefix(PREFIX) {
        rest.trim().to_string()
    } else {
        trimmed.to_string()
    };
    decode_body(&body)
}

pub fn decode_body(body: &str) -> BizResult<String> {
    let compact: String = body.chars().filter(|c| !c.is_whitespace()).collect();
    if compact.is_empty() {
        return Err(BizError::plugin_input("分享码是空的。"));
    }
    if utf16_len(&compact) > MAX_BODY_CHARS {
        return Err(BizError::plugin_input("分享码太长。"));
    }
    let bytes = payload::decode_base64(&compact)
        .ok_or_else(|| BizError::plugin_input("分享码无法解码。"))?;
    let json = ungzip(&bytes)?;
    let text = String::from_utf8_lossy(&json);
    let text = text.strip_prefix('\u{FEFF}').unwrap_or(&text).trim().to_string();
    if !text.starts_with('{') {
        return Err(BizError::plugin_input("分享码里不是插件包。"));
    }
    Ok(text)
}

fn ungzip(bytes: &[u8]) -> BizResult<Vec<u8>> {
    use flate2::read::GzDecoder;
    use std::io::Cursor;

    let mut out = Vec::new();
    let mut buffer = [0u8; 8192];
    let mut pos = 0usize;
    let mut members = 0usize;
    while pos < bytes.len() {
        let mut cursor = Cursor::new(&bytes[pos..]);
        let mut decoder = GzDecoder::new(&mut cursor);
        let mut member_ok = true;
        loop {
            match decoder.read(&mut buffer) {
                Ok(0) => break,
                Ok(read) => {
                    if out.len() + read > MAX_UNZIPPED {
                        return Err(BizError::plugin_input("分享码解开后太大。"));
                    }
                    out.extend_from_slice(&buffer[..read]);
                }
                Err(_) => {
                    member_ok = false;
                    break;
                }
            }
        }
        if !member_ok {
            // Match Java GZIPInputStream: trailing non-gzip garbage after a valid member is ignored.
            if members > 0 {
                break;
            }
            return Err(BizError::plugin_input("分享码无法解压。"));
        }
        let consumed = decoder.into_inner().position() as usize;
        if consumed == 0 {
            if members > 0 {
                break;
            }
            return Err(BizError::plugin_input("分享码无法解压。"));
        }
        members += 1;
        pos += consumed;
    }
    Ok(out)
}
