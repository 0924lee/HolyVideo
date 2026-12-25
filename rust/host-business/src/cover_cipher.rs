use crate::error::{BizError, BizResult};
use aes::Aes128;
use base64::Engine;
use cbc::Decryptor;
use cipher::block_padding::Pkcs7;
use cipher::{BlockDecryptMut, KeyIvInit};

fn java_b64_decode(text: &str, url_safe: bool) -> Option<Vec<u8>> {
    if text.is_empty() {
        return Some(Vec::new());
    }
    let rem = text.len() % 4;
    if rem == 1 {
        return None;
    }
    let mut padded = text.to_string();
    if rem == 2 {
        padded.push_str("==");
    } else if rem == 3 {
        padded.push('=');
    }
    if url_safe {
        base64::engine::general_purpose::URL_SAFE.decode(padded).ok()
    } else {
        base64::engine::general_purpose::STANDARD.decode(padded).ok()
    }
}

fn hex_decode(text: &str) -> Option<Vec<u8>> {
    if text.len() % 2 != 0 {
        return None;
    }
    let bytes = text.as_bytes();
    let mut out = Vec::with_capacity(text.len() / 2);
    let mut i = 0usize;
    while i < bytes.len() {
        let h1 = (bytes[i] as char).to_digit(16)?;
        let h2 = (bytes[i + 1] as char).to_digit(16)?;
        out.push(((h1 << 4) | h2) as u8);
        i += 2;
    }
    Some(out)
}

pub fn material(raw: &str) -> BizResult<Vec<u8>> {
    let text = raw.trim();
    if text.len() == 32 && text.chars().all(|c| c.is_ascii_hexdigit()) {
        if let Some(bytes) = hex_decode(text) {
            return Ok(bytes);
        }
    }
    let mut decoded = java_b64_decode(text, false);
    if decoded.is_none() {
        decoded = java_b64_decode(text, true);
    }
    if let Some(bytes) = decoded {
        if bytes.len() == 16 {
            return Ok(bytes);
        }
    }
    let utf8 = text.as_bytes();
    if utf8.len() == 16 {
        return Ok(utf8.to_vec());
    }
    Err(BizError::plugin_input("封面密钥无法识别。"))
}

pub fn decrypt(bytes: &[u8], algorithm: &str, key_raw: &str, iv_raw: &str) -> BizResult<Vec<u8>> {
    if !algorithm.eq_ignore_ascii_case("aes-128-cbc") {
        return Err(BizError::plugin_input("不认识这种封面加密。"));
    }
    let key = material(key_raw)?;
    let iv = material(iv_raw)?;
    if key.len() != 16 || iv.len() != 16 {
        return Err(BizError::plugin_input("封面密钥长度不对。"));
    }
    // javax.crypto Cipher.doFinal(empty) succeeds with an empty result.
    if bytes.is_empty() {
        return Ok(Vec::new());
    }
    let decryptor = match Decryptor::<Aes128>::new_from_slices(&key, &iv) {
        Ok(d) => d,
        Err(_) => return Err(BizError::plugin_input("封面密钥长度不对。")),
    };
    match decryptor.decrypt_padded_vec_mut::<Pkcs7>(bytes) {
        Ok(plain) => Ok(plain),
        Err(_) => Err(BizError::plugin_input("封面没有解开。")),
    }
}
