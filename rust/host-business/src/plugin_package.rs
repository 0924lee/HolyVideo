use crate::cms_urls::{blocked_host, classify_api, ApiClass};
use crate::error::{BizError, BizResult};
use crate::json_compat::{content_or_null, flag, json_int_or_null, utf16_len, JMap};
use regex::RegexBuilder;
use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PluginSort {
    pub key: String,
    pub name: String,
    #[serde(rename = "default")]
    pub is_default: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PluginChip {
    pub id: String,
    pub label: String,
    #[serde(default)]
    pub sorts: Vec<PluginSort>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PluginChannel {
    pub id: String,
    pub label: String,
    #[serde(default)]
    pub sorts: Vec<PluginSort>,
    #[serde(default)]
    pub kind: String,
    #[serde(default)]
    pub route: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PluginAccountField {
    pub name: String,
    #[serde(rename = "type")]
    pub field_type: String,
    pub label: String,
    #[serde(default)]
    pub placeholder: String,
    #[serde(default = "default_true")]
    pub required: bool,
    #[serde(default)]
    pub min_length: i32,
    #[serde(default)]
    pub max_length: i32,
}

fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PluginAccountLogin {
    pub enabled: bool,
    pub fields: Vec<PluginAccountField>,
    #[serde(default)]
    pub submit_label: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PluginCapabilities {
    pub home: bool,
    pub search: bool,
    pub categories: bool,
    pub tags: bool,
    pub episodes: bool,
    pub related: bool,
    pub hls: bool,
    pub mp4: bool,
    pub lines: bool,
    #[serde(default)]
    pub topics: bool,
    #[serde(default)]
    pub authors: bool,
    #[serde(default)]
    pub rankings: bool,
    #[serde(default)]
    pub posts: bool,
    #[serde(default)]
    pub topics_declared: bool,
    #[serde(default)]
    pub comments: bool,
    #[serde(default)]
    pub account: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CoverSpec {
    pub algorithm: String,
    pub key: String,
    pub iv: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PluginDocument {
    pub raw_json: String,
    pub id: String,
    pub name: String,
    pub version: String,
    pub api_version: String,
    pub code: String,
    pub update_urls: Vec<String>,
    pub origins: Vec<String>,
    pub media_origins: Vec<String>,
    pub publish_origins: Vec<String>,
    pub capabilities: PluginCapabilities,
    pub shortcuts: Vec<PluginChip>,
    pub channels: Vec<PluginChannel>,
    pub cover: Option<CoverSpec>,
    #[serde(default)]
    pub poster: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub author: String,
    pub signature_present: bool,
    pub account_login: Option<PluginAccountLogin>,
    #[serde(default)]
    pub catalog_sorts: Vec<PluginSort>,
}

fn strip_bom_trim(text: &str) -> String {
    text.strip_prefix('\u{FEFF}').unwrap_or(text).trim().to_string()
}

pub fn parse_object(text: &str) -> Option<JMap> {
    match parse_object_strict(text) {
        Ok(value) => value,
        Err(_) => None,
    }
}

/// Distinguishes valid non-object / malformed starts from a lenient-JSON parse
/// failure so callers can fall back to Kotlin's Json { isLenient = true }.
fn parse_object_strict(text: &str) -> Result<Option<JMap>, BizError> {
    let body = strip_bom_trim(text);
    if !body.starts_with('{') {
        return Ok(None);
    }
    match serde_json::from_str::<Value>(&body) {
        Ok(Value::Object(map)) => Ok(Some(map)),
        Ok(_) => Ok(None),
        Err(_) => Err(BizError::fallback("plugin package lenient json")),
    }
}

fn primitive(value: Option<&Value>) -> String {
    content_or_null(value).unwrap_or_default().trim().to_string()
}

fn has_package_keys(root: &JMap) -> bool {
    root.contains_key("schemaVersion") && root.contains_key("manifest") && root.contains_key("code")
}

fn schema_one(value: Option<&Value>) -> bool {
    let Some(value) = value else { return false };
    if value.is_object() || value.is_array() || value.is_null() {
        return false;
    }
    json_int_or_null(Some(value)) == Some(1) || content_or_null(Some(value)).as_deref() == Some("1")
}

pub fn looks_like_package(text: &str) -> BizResult<bool> {
    let Some(root) = parse_object_strict(text)? else { return Ok(false) };
    Ok(has_package_keys(&root))
}

pub fn looks_like_bundle(text: &str) -> BizResult<bool> {
    let Some(root) = parse_object_strict(text)? else { return Ok(false) };
    Ok(root.contains_key("bundleVersion") && root.get("sources").map(|v| v.is_array()).unwrap_or(false))
}

fn require_https(raw: &str, label: &str) -> BizResult<()> {
    match classify_api(raw) {
        ApiClass::Https(_) => Ok(()),
        ApiClass::Http(_) => Err(BizError::plugin_input(format!("{} 只接受 HTTPS。", label))),
        ApiClass::Rejected(reason) => Err(BizError::plugin_input(format!("{}{}。", label, reason))),
    }
}

fn wildcard_prefix() -> &'static regex::Regex {
    static RE: std::sync::OnceLock<regex::Regex> = std::sync::OnceLock::new();
    RE.get_or_init(|| {
        RegexBuilder::new(r"^(https)://(\*\.)([^/?#]+)$")
            .case_insensitive(true)
            .build()
            .unwrap()
    })
}

fn normalize_origin(raw: &str, label: &str) -> BizResult<String> {
    let text = raw.trim();
    if text.is_empty() {
        return Err(BizError::plugin_input(format!("{} 是空的。", label)));
    }
    let candidate = if let Some(captures) = wildcard_prefix().captures(text) {
        let host = captures.get(3).map(|m| m.as_str()).unwrap_or("").trim().to_lowercase();
        if host.is_empty() || host.contains('*') || host.starts_with('.') {
            return Err(BizError::plugin_input(format!("{} 主机名无效。", label)));
        }
        format!("https://{}", host)
    } else {
        if text.contains('*') {
            return Err(BizError::plugin_input(format!(
                "{} 只接受主机名开头的 *. 通配。",
                label
            )));
        }
        text.to_string()
    };
    match classify_api(&candidate) {
        ApiClass::Https(canonical) => Ok(canonical),
        ApiClass::Http(_) => Err(BizError::plugin_input(format!("{} 只接受 HTTPS。", label))),
        ApiClass::Rejected(reason) => {
            Err(BizError::plugin_input(format!("{}{}。", label, reason)))
        }
    }
}

fn string_list(array: Option<&Vec<Value>>) -> Vec<String> {
    let Some(array) = array else { return Vec::new() };
    array
        .iter()
        .filter_map(|element| {
            let text = primitive(Some(element)).trim().to_string();
            if text.is_empty() {
                None
            } else {
                Some(text)
            }
        })
        .collect()
}

fn capabilities(obj0: Option<&JMap>) -> PluginCapabilities {
    let catalog = obj0.and_then(|m| m.get("catalog")).and_then(Value::as_object);
    let detail = obj0.and_then(|m| m.get("detail")).and_then(Value::as_object);
    let playback = obj0.and_then(|m| m.get("playback")).and_then(Value::as_object);
    PluginCapabilities {
        home: flag(obj0, "home"),
        search: flag(obj0, "search"),
        categories: flag(catalog, "categories"),
        tags: flag(catalog, "tags"),
        episodes: flag(detail, "episodes"),
        related: flag(detail, "related"),
        hls: flag(playback, "hls"),
        mp4: flag(playback, "mp4"),
        lines: flag(obj0, "lines"),
        topics: flag(catalog, "topics") || flag(obj0, "topics"),
        authors: flag(catalog, "authors") || flag(obj0, "authors"),
        rankings: flag(catalog, "rankings") || flag(obj0, "rankings"),
        posts: flag(catalog, "posts") || flag(obj0, "posts"),
        topics_declared: catalog.map(|m| m.contains_key("topics")).unwrap_or(false)
            || obj0.map(|m| m.contains_key("topics")).unwrap_or(false),
        comments: flag(detail, "comments"),
        account: flag(obj0, "account"),
    }
}

fn sorts(value: Option<&Value>) -> Vec<PluginSort> {
    let Some(Value::Array(array)) = value else {
        return Vec::new();
    };
    let mut parsed: Vec<PluginSort> = Vec::new();
    for (index, element) in array.iter().enumerate() {
        match element {
            Value::Object(obj) => {
                let key = primitive(obj.get("key"));
                let key = if key.trim().is_empty() { primitive(obj.get("id")) } else { key };
                if key.trim().is_empty() {
                    continue;
                }
                let mut name = primitive(obj.get("name"));
                if name.trim().is_empty() {
                    name = primitive(obj.get("label"));
                }
                if name.trim().is_empty() {
                    name = key.clone();
                }
                parsed.push(PluginSort {
                    key,
                    name,
                    is_default: flag(Some(obj), "default"),
                });
            }
            Value::Array(_) => {}
            _ => {
                let key = content_or_null(Some(element)).unwrap_or_default().trim().to_string();
                if !key.is_empty() {
                    parsed.push(PluginSort {
                        key: key.clone(),
                        name: key,
                        is_default: index == 0,
                    });
                }
            }
        }
    }
    if parsed.iter().all(|s| !s.is_default) && !parsed.is_empty() {
        parsed[0].is_default = true;
    }
    parsed
}

fn chips(array: Option<&Vec<Value>>) -> Vec<PluginChip> {
    let Some(array) = array else { return Vec::new() };
    let mut out = Vec::new();
    for element in array {
        let Some(obj) = element.as_object() else { continue };
        let mut id = primitive(obj.get("id"));
        if id.trim().is_empty() {
            id = primitive(obj.get("key"));
        }
        let mut label = primitive(obj.get("label"));
        if label.trim().is_empty() {
            label = primitive(obj.get("name"));
        }
        if label.trim().is_empty() {
            label = id.clone();
        }
        if id.trim().is_empty() {
            continue;
        }
        out.push(PluginChip {
            id,
            label,
            sorts: sorts(obj.get("sorts")),
        });
    }
    out
}

fn channels(array: Option<&Vec<Value>>) -> Vec<PluginChannel> {
    let Some(array) = array else { return Vec::new() };
    let mut out = Vec::new();
    for element in array {
        let Some(obj) = element.as_object() else { continue };
        let mut id = primitive(obj.get("id"));
        if id.trim().is_empty() {
            id = primitive(obj.get("key"));
        }
        let preview = obj.get("preview").and_then(Value::as_object);
        let mut label = primitive(obj.get("label"));
        if label.trim().is_empty() {
            label = primitive(obj.get("name"));
        }
        if label.trim().is_empty() {
            label = preview.and_then(|p| p.get("moreLabel")).map(|v| primitive(Some(v))).unwrap_or_default();
        }
        if label.trim().is_empty() {
            label = primitive(obj.get("moreLabel"));
        }
        if label.trim().is_empty() {
            label = id.clone();
        }
        if id.trim().is_empty() {
            continue;
        }
        let mut kind = primitive(obj.get("kind"));
        if kind.trim().is_empty() {
            kind = preview.and_then(|p| p.get("moreKind")).map(|v| primitive(Some(v))).unwrap_or_default();
        }
        if kind.trim().is_empty() {
            kind = primitive(obj.get("moreKind"));
        }
        let mut route = preview.and_then(|p| p.get("cate")).map(|v| primitive(Some(v))).unwrap_or_default();
        if route.trim().is_empty() {
            route = primitive(obj.get("moreCate"));
        }
        if route.trim().is_empty() {
            route = preview.and_then(|p| p.get("moreCate")).map(|v| primitive(Some(v))).unwrap_or_default();
        }
        out.push(PluginChannel {
            id,
            label,
            sorts: sorts(obj.get("sorts")),
            kind,
            route,
        });
    }
    out
}

fn account_login(obj0: Option<&JMap>, account_capability: bool) -> Option<PluginAccountLogin> {
    if !account_capability {
        return None;
    }
    let login = obj0.and_then(|m| m.get("login")).and_then(Value::as_object);
    let enabled = match login {
        None => true,
        Some(login) => {
            if login.contains_key("enabled") {
                flag(Some(login), "enabled")
            } else {
                true
            }
        }
    };
    if !enabled {
        return None;
    }
    let allowed = ["text", "email", "phone", "password"];
    let mut parsed: Vec<PluginAccountField> = Vec::new();
    if let Some(fields) = login.and_then(|l| l.get("fields")).and_then(Value::as_array) {
        for element in fields {
            let Some(field) = element.as_object() else { continue };
            let name = primitive(field.get("name"));
            if name.trim().is_empty() {
                continue;
            }
            let mut field_type = primitive(field.get("type"));
            if field_type.trim().is_empty() {
                field_type = "text".into();
            }
            let field_type = field_type.to_lowercase();
            if !allowed.contains(&field_type.as_str()) {
                continue;
            }
            let mut label = primitive(field.get("label"));
            if label.trim().is_empty() {
                label = name.clone();
            }
            let placeholder = primitive(field.get("placeholder"));
            let required = if field.contains_key("required") {
                flag(Some(field), "required")
            } else {
                true
            };
            let min_length = field
                .get("minLength")
                .and_then(|v| {
                    if v.is_object() || v.is_array() {
                        None
                    } else {
                        json_int_or_null(Some(v))
                    }
                })
                .unwrap_or(0);
            let max_length = field
                .get("maxLength")
                .and_then(|v| {
                    if v.is_object() || v.is_array() {
                        None
                    } else {
                        json_int_or_null(Some(v))
                    }
                })
                .unwrap_or(0);
            parsed.push(PluginAccountField {
                name,
                field_type,
                label,
                placeholder,
                required,
                min_length,
                max_length,
            });
        }
    }
    let fields = if !parsed.is_empty() {
        parsed
    } else {
        vec![
            PluginAccountField {
                name: "username".into(),
                field_type: "text".into(),
                label: "账号".into(),
                placeholder: String::new(),
                required: true,
                min_length: 0,
                max_length: 0,
            },
            PluginAccountField {
                name: "password".into(),
                field_type: "password".into(),
                label: "密码".into(),
                placeholder: String::new(),
                required: true,
                min_length: 0,
                max_length: 0,
            },
        ]
    };
    let mut submit = primitive(login.and_then(|l| l.get("submitLabel")));
    if submit.trim().is_empty() {
        submit = "登录".into();
    }
    Some(PluginAccountLogin {
        enabled: true,
        fields,
        submit_label: submit,
    })
}

fn cover(manifest: &JMap) -> BizResult<Option<CoverSpec>> {
    let media = manifest.get("media").and_then(Value::as_object);
    let Some(obj) = manifest
        .get("cover")
        .and_then(Value::as_object)
        .or_else(|| manifest.get("images").and_then(Value::as_object))
        .or_else(|| media.and_then(|m| m.get("imageDecrypt")).and_then(Value::as_object))
    else {
        return Ok(None);
    };
    let mut algorithm = primitive(obj.get("algorithm"));
    if algorithm.trim().is_empty() {
        algorithm = primitive(obj.get("decrypt"));
    }
    if algorithm.trim().is_empty() && primitive(obj.get("key")).trim().is_empty() {
        return Ok(None);
    }
    if !algorithm.eq_ignore_ascii_case("aes-128-cbc") {
        return Err(BizError::plugin_input("不认识这种封面加密。"));
    }
    let key = primitive(obj.get("key"));
    let iv = primitive(obj.get("iv"));
    if key.trim().is_empty() || iv.trim().is_empty() {
        return Err(BizError::plugin_input("封面密钥不完整。"));
    }
    Ok(Some(CoverSpec {
        algorithm: algorithm.to_lowercase(),
        key,
        iv,
    }))
}

fn poster_allowed(url: &str) -> bool {
    let text = url.trim();
    if !text.starts_with("https://") {
        return false;
    }
    !blocked_host(&crate::cms_urls::cms_host(text))
}

fn poster(manifest: &JMap) -> String {
    let cover = manifest.get("cover").and_then(Value::as_object);
    let images = manifest.get("images").and_then(Value::as_object);
    let media = manifest.get("media").and_then(Value::as_object);
    let mut raw = String::new();
    let candidates: Vec<Option<&Value>> = vec![
        cover.and_then(|m| m.get("url")),
        cover.and_then(|m| m.get("poster")),
        cover.and_then(|m| m.get("image")),
        images.and_then(|m| m.get("url")),
        images.and_then(|m| m.get("poster")),
        media.and_then(|m| m.get("poster")),
        media.and_then(|m| m.get("image")),
        manifest.get("poster"),
        manifest.get("image"),
    ];
    for candidate in candidates {
        let text = primitive(candidate);
        if !text.trim().is_empty() {
            raw = text;
            break;
        }
    }
    if poster_allowed(&raw) {
        raw
    } else {
        String::new()
    }
}

fn uses_packaged_code(entry: &str) -> bool {
    if entry.is_empty() || entry.eq_ignore_ascii_case("inline") {
        return true;
    }
    if entry.contains("://") || entry.contains('\\') || entry.contains("..") {
        return false;
    }
    if entry.starts_with('/') {
        return false;
    }
    let chars: Vec<char> = entry.chars().collect();
    if chars.len() >= 2 && chars[0].is_alphabetic() && chars[1] == ':' {
        return false;
    }
    true
}

fn is_iso_control(ch: char) -> bool {
    let c = ch as u32;
    c <= 0x1f || (0x7f..=0x9f).contains(&c)
}

pub fn parse_document(text: &str) -> BizResult<PluginDocument> {
    let body = strip_bom_trim(text);
    let root = parse_object_strict(&body)?
        .ok_or_else(|| BizError::plugin_input("插件包不是 JSON。"))?;
    if !has_package_keys(&root) {
        return Err(BizError::plugin_input("这不是插件包。"));
    }
    if !schema_one(root.get("schemaVersion")) {
        return Err(BizError::plugin_input("只接受插件包版本 1。"));
    }
    let manifest = root
        .get("manifest")
        .and_then(Value::as_object)
        .ok_or_else(|| BizError::plugin_input("插件清单缺失。"))?;
    let manifest_schema_ok = match manifest.get("schemaVersion") {
        Some(value) => schema_one(Some(value)),
        None => true,
    };
    if !manifest_schema_ok {
        return Err(BizError::plugin_input("只接受插件包版本 1。"));
    }
    let code = primitive(root.get("code"));
    if code.trim().is_empty() {
        return Err(BizError::plugin_input("插件没有脚本。"));
    }
    let update_urls = string_list(root.get("updateUrls").and_then(Value::as_array));
    for url in &update_urls {
        if !url.trim().is_empty() {
            require_https(url, "更新地址")?;
        }
    }
    let runtime = manifest
        .get("runtime")
        .and_then(Value::as_object)
        .ok_or_else(|| BizError::plugin_input("插件没有运行时。"))?;
    let kind = primitive(runtime.get("kind"));
    if !kind.eq_ignore_ascii_case("quickjs") {
        return Err(BizError::plugin_input("不认识这个运行时。"));
    }
    let entry = primitive(runtime.get("entry"));
    if !uses_packaged_code(&entry) {
        return Err(BizError::plugin_input("插件入口必须是内联脚本。"));
    }
    let mut api = primitive(manifest.get("apiVersion"));
    if api.trim().is_empty() {
        api = "0".into();
    }
    if api != "1" {
        return Err(BizError::plugin_input("只接受接口版本 1。"));
    }
    let id = primitive(manifest.get("id"));
    if id.trim().is_empty()
        || utf16_len(&id) > 120
        || id.chars().any(is_iso_control)
    {
        return Err(BizError::plugin_input("插件编号无效。"));
    }
    let mut name = primitive(manifest.get("name"));
    if name.trim().is_empty() {
        name = id.clone();
    }
    let mut version = primitive(manifest.get("version"));
    if version.trim().is_empty() {
        version = "0".into();
    }
    let description = primitive(manifest.get("description"));
    let mut author = primitive(manifest.get("author"));
    if author.trim().is_empty() {
        author = primitive(manifest.get("publisher"));
    }
    if author.trim().is_empty() {
        author = primitive(manifest.get("owner"));
    }
    let network = manifest.get("network").and_then(Value::as_object);
    let origins = string_list(network.and_then(|n| n.get("origins")).and_then(Value::as_array))
        .iter()
        .map(|s| normalize_origin(s, "来源"))
        .collect::<BizResult<Vec<_>>>()?;
    let media_origins =
        string_list(network.and_then(|n| n.get("mediaOrigins")).and_then(Value::as_array))
            .iter()
            .map(|s| normalize_origin(s, "来源"))
            .collect::<BizResult<Vec<_>>>()?;
    let publish_origins =
        string_list(network.and_then(|n| n.get("publishOrigins")).and_then(Value::as_array))
            .iter()
            .map(|s| normalize_origin(s, "来源"))
            .collect::<BizResult<Vec<_>>>()?;
    let cap = capabilities(manifest.get("capabilities").and_then(Value::as_object));
    let catalog = manifest.get("catalog").and_then(Value::as_object);
    let shortcuts = chips(catalog.and_then(|c| c.get("shortcuts")).and_then(Value::as_array));
    let channel_list = channels(catalog.and_then(|c| c.get("channels")).and_then(Value::as_array));
    let catalog_sorts = sorts(catalog.and_then(|c| c.get("sorts")));
    let cover_spec = cover(manifest)?;
    let poster_url = poster(manifest);
    let signature = root.contains_key("signature")
        || root.contains_key("signatures")
        || manifest.contains_key("signature")
        || manifest.contains_key("signatures");
    let account = account_login(manifest.get("account").and_then(Value::as_object), cap.account);
    Ok(PluginDocument {
        raw_json: body,
        id,
        name,
        version,
        api_version: api,
        code,
        update_urls,
        origins,
        media_origins,
        publish_origins,
        capabilities: cap,
        shortcuts,
        channels: channel_list,
        cover: cover_spec,
        poster: poster_url,
        description,
        author,
        signature_present: signature,
        account_login: account,
        catalog_sorts,
    })
}

fn bundle_source_label(obj: &JMap, index: usize) -> String {
    let manifest = obj.get("manifest").and_then(Value::as_object);
    let mut name = primitive(manifest.and_then(|m| m.get("name")));
    if name.trim().is_empty() {
        name = primitive(manifest.and_then(|m| m.get("id")));
    }
    if name.trim().is_empty() {
        format!("第 {} 个源", index + 1)
    } else {
        name
    }
}

pub fn parse_bundle(text: &str) -> BizResult<(Vec<PluginDocument>, Vec<String>)> {
    let body = strip_bom_trim(text);
    let root = parse_object_strict(&body)?
        .ok_or_else(|| BizError::plugin_input("合集不是 JSON。"))?;
    if !looks_like_bundle(&body)? {
        return Err(BizError::plugin_input("这不是插件合集。"));
    }
    if !schema_one(root.get("bundleVersion")) {
        return Err(BizError::plugin_input("只接受合集版本 1。"));
    }
    let sources = root
        .get("sources")
        .and_then(Value::as_array)
        .ok_or_else(|| BizError::plugin_input("合集里没有源。"))?;
    if sources.is_empty() {
        return Err(BizError::plugin_input("合集里没有源。"));
    }
    let mut documents = Vec::new();
    let mut skipped = Vec::new();
    for (index, element) in sources.iter().enumerate() {
        let Some(obj) = element.as_object() else {
            skipped.push(format!("第 {} 个源不是对象", index + 1));
            continue;
        };
        let label = bundle_source_label(obj, index);
        let serialized = crate::json_compat::encode_compact(element);
        match parse_document(&serialized) {
            Ok(doc) => documents.push(doc),
            Err(err) => skipped.push(format!("{}：{}", label, err.message)),
        }
    }
    if documents.is_empty() {
        let detail = if skipped.is_empty() {
            String::new()
        } else {
            format!(" {}", skipped.join("；"))
        };
        return Err(BizError::plugin_input(
            format!("合集里没有可用的源。{}", detail).trim().to_string(),
        ));
    }
    Ok((documents, skipped))
}
