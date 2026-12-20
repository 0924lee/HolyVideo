use std::collections::{BTreeMap, HashMap};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use base64::{engine::general_purpose::STANDARD as BASE64, Engine as _};
use hv_model::{
    AppError, Catalog, CatalogRecord, ClipRecord, Favorite, History,
};
use hv_pikpak::{
    self, PikPakCatalog, PikPakConfig, PikPakFileDetail, PikPakFileList, PikPakNode, PikPakShareInfo,
    PikPakVariantDraft,
};
use hv_plugin::{parse_video_list, PluginError};
use hv_proxy::{ProxyConfig, ProxyServer};
use hv_storage::{Database, SecretStore};
use hv_xcollect::{
    XCollectRequest, XCollector, XHttpResult, XSession, XTimeline, XTransport,
};
use serde_json::{json, Value};

use crate::http::{UreqHostHttp, UreqPikPakHttp, UreqXTransport};
use crate::plugin_worker::PluginWorker;

pub const API_VERSION: u32 = 1;
pub const CORE_VERSION: &str = env!("CARGO_PKG_VERSION");

#[derive(Debug, Clone)]
pub struct FfiError {
    pub code: String,
    pub message: String,
    pub status: Option<i32>,
    pub diagnostics: BTreeMap<String, String>,
}

impl FfiError {
    pub fn new(code: impl Into<String>, message: impl Into<String>) -> Self {
        Self {
            code: code.into(),
            message: message.into(),
            status: None,
            diagnostics: BTreeMap::new(),
        }
    }

    pub fn invalid(message: impl Into<String>) -> Self {
        Self::new("INVALID_INPUT", message)
    }

    pub fn to_json(&self) -> Value {
        let mut obj = serde_json::Map::new();
        obj.insert("code".to_string(), json!(self.code));
        obj.insert("message".to_string(), json!(self.message));
        if let Some(status) = self.status {
            obj.insert("status".to_string(), json!(status));
        }
        if !self.diagnostics.is_empty() {
            let mut diagnostics = serde_json::Map::new();
            for (key, value) in &self.diagnostics {
                diagnostics.insert(key.clone(), json!(value));
            }
            obj.insert("diagnostics".to_string(), Value::Object(diagnostics));
        }
        Value::Object(obj)
    }
}

impl From<AppError> for FfiError {
    fn from(value: AppError) -> Self {
        Self {
            code: value.code().to_string(),
            message: value.message(),
            status: None,
            diagnostics: BTreeMap::new(),
        }
    }
}

impl From<PluginError> for FfiError {
    fn from(value: PluginError) -> Self {
        let message = value.formatted_message();
        Self {
            code: value.code,
            message,
            status: value.status,
            diagnostics: value.diagnostics,
        }
    }
}

impl From<hv_xcollect::XCollectError> for FfiError {
    fn from(value: hv_xcollect::XCollectError) -> Self {
        let code = if value.cancelled {
            "CANCELLED"
        } else if value.invalidates_login {
            "LOGIN_INVALID"
        } else if value.message.contains("限流") {
            "RATE_LIMITED"
        } else if value.message.contains("cookie") || value.message.contains("登录") {
            "LOGIN_REQUIRED"
        } else {
            "NETWORK"
        };
        Self::new(code, value.message)
    }
}

impl From<hv_pikpak::PikPakError> for FfiError {
    fn from(value: hv_pikpak::PikPakError) -> Self {
        let app: AppError = value.into();
        app.into()
    }
}

impl From<hv_proxy::ProxyError> for FfiError {
    fn from(value: hv_proxy::ProxyError) -> Self {
        let app: AppError = value.into();
        app.into()
    }
}

impl From<serde_json::Error> for FfiError {
    fn from(value: serde_json::Error) -> Self {
        Self::new("JSON", value.to_string())
    }
}

pub struct Session {
    db: Database,
    secrets: hv_storage::MemorySecretStore,
    proxy: Option<ProxyServer>,
    plugins: HashMap<String, PluginWorker>,
}

fn require_str(payload: &Value, key: &str) -> Result<String, FfiError> {
    payload
        .get(key)
        .and_then(Value::as_str)
        .map(str::to_string)
        .ok_or_else(|| FfiError::invalid(format!("缺少字段 {}。", key)))
}

fn optional_str(payload: &Value, keys: &[&str]) -> Option<String> {
    for key in keys {
        if let Some(value) = payload.get(*key).and_then(Value::as_str) {
            if !value.is_empty() {
                return Some(value.to_string());
            }
        }
    }
    None
}

fn bool_field(payload: &Value, key: &str, default: bool) -> bool {
    payload.get(key).and_then(Value::as_bool).unwrap_or(default)
}

fn parse_json_field(payload: &Value, keys: &[&str]) -> Result<Value, FfiError> {
    for key in keys {
        if let Some(value) = payload.get(*key) {
            if let Some(text) = value.as_str() {
                return serde_json::from_str(text).map_err(FfiError::from);
            }
            return Ok(value.clone());
        }
    }
    Err(FfiError::invalid(format!(
        "缺少字段 {}。",
        keys.join("/")
    )))
}

fn parse_catalog(payload: &Value) -> Result<Catalog, FfiError> {
    let value = parse_json_field(payload, &["json", "text", "catalog"])?;
    if let Value::String(text) = value {
        Ok(Catalog::parse_json(&text)?)
    } else {
        Ok(Catalog::from_value(value)?)
    }
}

impl Session {
    pub fn open(config: &Value) -> Result<Self, FfiError> {
        let path = optional_str(config, &["databasePath", "storagePath", "path"]);
        let db = match path.as_deref() {
            None | Some("") | Some(":memory:") => Database::open_in_memory()?,
            Some(path) => Database::open(path)?,
        };
        Ok(Self {
            db,
            secrets: hv_storage::MemorySecretStore::new(),
            proxy: None,
            plugins: HashMap::new(),
        })
    }

    pub fn dispatch(&mut self, method: &str, payload: Value) -> Result<Value, FfiError> {
        let payload = if payload.is_null() {
            json!({})
        } else {
            payload
        };
        match method {
            "ping" => Ok(json!({"pong": true, "apiVersion": API_VERSION, "coreVersion": CORE_VERSION})),
            "version" => Ok(json!({
                "apiVersion": API_VERSION,
                "coreVersion": CORE_VERSION,
                "crates": [
                    "hv-model", "hv-storage", "hv-xcollect", "hv-pikpak",
                    "hv-plugin", "hv-proxy", "hv-telegram", "hv-ffi"
                ],
            })),
            "capabilities" => Ok(json!({
                "apiVersion": API_VERSION,
                "features": [
                    "catalog-json-compatibility", "sqlite-storage", "secret-store",
                    "xcollect", "pikpak", "park-plugin-rquickjs", "loopback-proxy",
                    "telegram-tdjson-c-abi", "async-tasks"
                ],
                "sync": true,
                "asyncTasks": true,
            })),
            "catalog.parse" => {
                let catalog = parse_catalog(&payload)?;
                if bool_field(&payload, "validate", true) {
                    catalog.validate()?;
                }
                let post_count = catalog.posts.len();
                let video_count: usize = catalog.posts.iter().map(|post| post.videos.len()).sum();
                let clips = catalog.build_clips();
                Ok(json!({
                    "catalog": catalog.to_value()?,
                    "canonicalJson": catalog.to_json_pretty()?,
                    "warnings": catalog.warnings,
                    "postCount": post_count,
                    "videoCount": video_count,
                    "clipCount": clips.clips.len(),
                    "playableCount": clips.clips.iter().filter(|clip| clip.playable()).count(),
                }))
            }
            "catalog.validate" => {
                let catalog = parse_catalog(&payload)?;
                catalog.validate()?;
                Ok(json!({"valid": true}))
            }
            "catalog.build_clips" => {
                let catalog = parse_catalog(&payload)?;
                let built = catalog.build_clips();
                Ok(serde_json::to_value(built)?)
            }
            "storage.set_setting" => {
                let key = require_str(&payload, "key")?;
                let value = require_str(&payload, "value")?;
                self.db.set_setting(&key, &value)?;
                Ok(json!(true))
            }
            "storage.get_setting" => {
                let key = require_str(&payload, "key")?;
                Ok(json!({"value": self.db.get_setting(&key)?}))
            }
            "storage.delete_setting" => {
                let key = require_str(&payload, "key")?;
                Ok(json!({"deleted": self.db.delete_setting(&key)?}))
            }
            "storage.all_settings" => Ok(serde_json::to_value(self.db.all_settings()?)?),
            "storage.upsert_catalog" => {
                let record: CatalogRecord = serde_json::from_value(
                    payload.get("catalog").cloned().unwrap_or_else(|| payload.clone()),
                )?;
                self.db.upsert_catalog(&record)?;
                Ok(json!(true))
            }
            "storage.catalogs" => Ok(serde_json::to_value(self.db.catalogs()?)?),
            "storage.catalog" => {
                let id = require_str(&payload, "id")?;
                Ok(json!({"catalog": self.db.catalog(&id)?}))
            }
            "storage.delete_catalog" => {
                let id = require_str(&payload, "id")?;
                let deleted = self.db.delete_catalog(&id)?;
                self.db.delete_clips_for_catalog(&id)?;
                Ok(json!({"deleted": deleted}))
            }
            "storage.upsert_clips" => {
                let value = payload.get("clips").cloned().ok_or_else(|| FfiError::invalid("缺少 clips。"))?;
                let clips: Vec<ClipRecord> = serde_json::from_value(value)?;
                let count = self.db.upsert_clips(&clips)?;
                Ok(json!({"count": count}))
            }
            "storage.clips_for_catalog" => {
                let catalog_id = require_str(&payload, "catalogId")?;
                Ok(serde_json::to_value(self.db.clips_for_catalog(&catalog_id)?)?)
            }
            "storage.upsert_favorite" => {
                let favorite: Favorite = serde_json::from_value(
                    payload.get("favorite").cloned().unwrap_or_else(|| payload.clone()),
                )?;
                self.db.upsert_favorite(&favorite)?;
                Ok(json!(true))
            }
            "storage.favorites" => Ok(serde_json::to_value(self.db.favorites()?)?),
            "storage.delete_favorite" => {
                let site = require_str(&payload, "siteKey")?;
                let drama = require_str(&payload, "dramaId")?;
                Ok(json!({"deleted": self.db.delete_favorite(&site, &drama)?}))
            }
            "storage.upsert_history" => {
                let history: History = serde_json::from_value(
                    payload.get("history").cloned().unwrap_or_else(|| payload.clone()),
                )?;
                self.db.upsert_history(&history)?;
                Ok(json!(true))
            }
            "storage.history" => Ok(serde_json::to_value(self.db.history()?)?),
            "storage.delete_history" => {
                let site = require_str(&payload, "siteKey")?;
                let drama = require_str(&payload, "dramaId")?;
                Ok(json!({"deleted": self.db.delete_history(&site, &drama)?}))
            }
            "storage.upsert_plugin_source" => {
                let source: hv_model::PluginSource = serde_json::from_value(
                    payload.get("source").cloned().unwrap_or_else(|| payload.clone()),
                )?;
                self.db.upsert_plugin_source(&source)?;
                Ok(json!(true))
            }
            "storage.plugin_sources" => Ok(serde_json::to_value(self.db.plugin_sources()?)?),
            "storage.delete_plugin_source" => {
                let id = require_str(&payload, "catalogId")?;
                Ok(json!({"deleted": self.db.delete_plugin_source(&id)?}))
            }
            "secrets.set" => {
                let service = require_str(&payload, "service")?;
                let account = require_str(&payload, "account")?;
                let secret = match payload.get("secretBase64").and_then(Value::as_str) {
                    Some(encoded) => BASE64
                        .decode(encoded.as_bytes())
                        .map_err(|_| FfiError::invalid("secretBase64 无效。"))?,
                    None => require_str(&payload, "secret")?.into_bytes(),
                };
                self.secrets.set(&service, &account, &secret)?;
                Ok(json!(true))
            }
            "secrets.get" => {
                let service = require_str(&payload, "service")?;
                let account = require_str(&payload, "account")?;
                match self.secrets.get(&service, &account)? {
                    Some(secret) => Ok(json!({
                        "found": true,
                        "secretBase64": BASE64.encode(&secret),
                    })),
                    None => Ok(json!({"found": false})),
                }
            }
            "secrets.delete" => {
                let service = require_str(&payload, "service")?;
                let account = require_str(&payload, "account")?;
                Ok(json!({"deleted": self.secrets.delete(&service, &account)?}))
            }
            "x.parse_user" => {
                let value = parse_json_field(&payload, &["json", "text"])?;
                let parsed = if let Value::String(text) = value {
                    serde_json::from_str::<Value>(&text)?
                } else {
                    value
                };
                match XTimeline::user(&parsed) {
                    Some(profile) => Ok(json!({
                        "id": profile.id,
                        "screenName": profile.screen_name,
                        "protected": profile.protected_account,
                    })),
                    None => Ok(Value::Null),
                }
            }
            "x.parse_timeline" => {
                let value = parse_json_field(&payload, &["json", "text"])?;
                let parsed = if let Value::String(text) = value {
                    serde_json::from_str::<Value>(&text)?
                } else {
                    value
                };
                let page = XTimeline::page(&parsed);
                Ok(json!({
                    "cursor": page.cursor,
                    "posts": page.posts.iter().map(x_post_json).collect::<Vec<_>>(),
                }))
            }
            "x.parse_tweet" => {
                let value = parse_json_field(&payload, &["json", "text"])?;
                let parsed = if let Value::String(text) = value {
                    serde_json::from_str::<Value>(&text)?
                } else {
                    value
                };
                match XTimeline::tweet_by_rest_id(&parsed) {
                    Some(post) => Ok(x_post_json(&post)),
                    None => Ok(Value::Null),
                }
            }
            "x.collect" => {
                let handle = require_str(&payload, "handle")?;
                let auth_token = require_str(&payload, "authToken")?;
                let ct0 = require_str(&payload, "ct0")?;
                let mut request = XCollectRequest::new(handle, XSession::new(auth_token, ct0));
                request.user_id = optional_str(&payload, &["userId"]).unwrap_or_default();
                request.include_retweets = bool_field(&payload, "includeRetweets", false);
                request.skip_replies = bool_field(&payload, "skipReplies", false);
                request.keep_foreign_videos = bool_field(&payload, "keepForeignVideos", false);
                request.limit = payload
                    .get("limit")
                    .and_then(Value::as_u64)
                    .unwrap_or(0) as usize;
                let transport: Arc<dyn SendSyncXTransport> = Arc::new(UreqXTransport);
                let transport = SharedXTransport(transport);
                let outcome = XCollector::new(transport).collect(&request)?;
                Ok(json!({
                    "account": outcome.account,
                    "ownerId": outcome.owner_id,
                    "json": outcome.json,
                    "markdown": outcome.markdown,
                    "kept": outcome.kept,
                    "skippedRetweets": outcome.skipped_retweets,
                    "skippedReplies": outcome.skipped_replies,
                    "skippedNoVideo": outcome.skipped_no_video,
                    "skippedForeign": outcome.skipped_foreign,
                    "skippedSafety": outcome.skipped_safety,
                    "safetyIds": outcome.safety_ids,
                    "warnings": outcome.warnings,
                    "complete": outcome.complete,
                }))
            }
            "pikpak.parse_share_link" => {
                let text = require_str(&payload, "text")?;
                let link = hv_pikpak::PikPakShareLink::parse(&text)?;
                Ok(json!({
                    "shareId": link.share_id,
                    "passCode": link.pass_code,
                    "canonicalUrl": link.canonical_url(),
                }))
            }
            "pikpak.parse_files" => {
                let value = parse_json_field(&payload, &["json", "text"])?;
                let parsed = if let Value::String(text) = value {
                    serde_json::from_str::<Value>(&text)?
                } else {
                    value
                };
                let list = hv_pikpak::parse_file_list(&parsed)?;
                Ok(pikpak_file_list_json(&list))
            }
            "pikpak.parse_detail" => {
                let value = parse_json_field(&payload, &["json", "text"])?;
                let parsed = if let Value::String(text) = value {
                    serde_json::from_str::<Value>(&text)?
                } else {
                    value
                };
                let detail = hv_pikpak::parse_file_detail(&parsed)?;
                Ok(pikpak_detail_json(&detail))
            }
            "pikpak.parse_share_info" => {
                let value = parse_json_field(&payload, &["json", "text"])?;
                let parsed = if let Value::String(text) = value {
                    serde_json::from_str::<Value>(&text)?
                } else {
                    value
                };
                let info = hv_pikpak::parse_share_info(&parsed)?;
                Ok(pikpak_share_info_json(&info))
            }
            "pikpak.catalog_document" => {
                let title = optional_str(&payload, &["title"]).unwrap_or_default();
                let account = optional_str(&payload, &["accountId"]).unwrap_or_default();
                let folder_id = optional_str(&payload, &["folderId"]).unwrap_or_default();
                let folder_path = optional_str(&payload, &["folderPath"]).unwrap_or_default();
                let videos_value = payload
                    .get("videos")
                    .and_then(Value::as_array)
                    .cloned()
                    .ok_or_else(|| FfiError::invalid("缺少 videos 数组。"))?;
                let mut videos = Vec::new();
                for value in videos_value {
                    videos.push(pikpak_node_from_json(&value)?);
                }
                let document = PikPakCatalog::document(
                    &title,
                    &account,
                    &folder_id,
                    &folder_path,
                    &videos,
                );
                Ok(json!({"json": document}))
            }
            "pikpak.sign_in" => {
                let client_id = require_str(&payload, "clientId")?;
                let client_secret = require_str(&payload, "clientSecret")?;
                let device_id = optional_str(&payload, &["deviceId"]).unwrap_or_default();
                let mut config = PikPakConfig::new(client_id, client_secret, device_id);
                let user_base = optional_str(&payload, &["userBase"]);
                let drive_base = optional_str(&payload, &["driveBase"]);
                if user_base.is_some() || drive_base.is_some() {
                    config = config.with_bases(
                        user_base.unwrap_or_else(|| PikPakConfig::DEFAULT_USER_BASE.to_string()),
                        drive_base.unwrap_or_else(|| PikPakConfig::DEFAULT_DRIVE_BASE.to_string()),
                    );
                }
                let client = hv_pikpak::PikPakClient::new(Box::new(UreqPikPakHttp), config);
                let username = require_str(&payload, "username")?;
                let password = require_str(&payload, "password")?;
                let captcha = optional_str(&payload, &["captchaToken"]);
                let session = client.sign_in(&username, &password, captcha.as_deref())?;
                Ok(serde_json::to_value(session)?)
            }
            "telegram.links" => {
                let input = require_str(&payload, "input")?;
                match hv_telegram::TelegramLinks::parse_target(&input) {
                    Some(target) => Ok(json!({
                        "username": target.username,
                        "invite": target.invite,
                        "chatId": target.chat_id,
                        "needsExplicitJoin": target.needs_explicit_join(),
                    })),
                    None => Ok(Value::Null),
                }
            }
            "telegram.catalog_document" => {
                let title = optional_str(&payload, &["title"]).unwrap_or_default();
                let username = optional_str(&payload, &["username"]).unwrap_or_default();
                let chat_id = payload.get("chatId").and_then(Value::as_i64).unwrap_or(0);
                let videos_value = payload
                    .get("videos")
                    .cloned()
                    .unwrap_or_else(|| json!([]));
                let videos: Vec<hv_telegram::TelegramVideoMessage> =
                    serde_json::from_value(videos_value)?;
                let document =
                    hv_telegram::TelegramCatalog::document(&title, &username, chat_id, &videos);
                Ok(json!({"json": document}))
            }
            "telegram.auth_phase" => {
                let name = require_str(&payload, "name")?;
                Ok(serde_json::to_value(hv_telegram::TelegramAuth::phase(&name))?)
            }
            "telegram.tdjson_status" => {
                let status = hv_telegram::DynamicTdJson::detect();
                Ok(json!({"loaded": status.loaded, "path": status.path, "error": status.error}))
            }
            "plugin.load" => {
                let key = require_str(&payload, "key")?;
                let script = require_str(&payload, "script")?;
                let worker = PluginWorker::spawn(&key, script, Arc::new(UreqHostHttp))?;
                let manifest = worker.manifest().clone();
                self.plugins.insert(key, worker);
                Ok(json!({"manifest": manifest}))
            }
            "plugin.unload" => {
                let key = require_str(&payload, "key")?;
                Ok(json!({"unloaded": self.plugins.remove(&key).is_some()}))
            }
            "plugin.manifest" => {
                let key = require_str(&payload, "key")?;
                let worker = self
                    .plugins
                    .get(&key)
                    .ok_or_else(|| FfiError::new("NOT_FOUND", "插件未加载。"))?;
                Ok(worker.manifest().clone())
            }
            "plugin.invoke" => {
                let key = require_str(&payload, "key")?;
                let path = require_str(&payload, "path")?;
                let args = payload.get("args").cloned().unwrap_or_else(|| json!([]));
                let worker = self
                    .plugins
                    .get(&key)
                    .ok_or_else(|| FfiError::new("NOT_FOUND", "插件未加载。"))?;
                Ok(worker.invoke(&path, args)?)
            }
            "plugin.feed" => {
                let key = require_str(&payload, "key")?;
                let feed = optional_str(&payload, &["feed", "feedKey"]).unwrap_or_else(|| "home".to_string());
                let request = payload.get("request").cloned().unwrap_or_else(|| json!({"page": 1}));
                let worker = self
                    .plugins
                    .get(&key)
                    .ok_or_else(|| FfiError::new("NOT_FOUND", "插件未加载。"))?;
                Ok(worker.invoke("feed", json!([feed, request]))?)
            }
            "plugin.search" => {
                let key = require_str(&payload, "key")?;
                let request = payload.get("request").cloned().unwrap_or_else(|| json!({"page": 1}));
                let worker = self
                    .plugins
                    .get(&key)
                    .ok_or_else(|| FfiError::new("NOT_FOUND", "插件未加载。"))?;
                Ok(worker.invoke("search", json!([request]))?)
            }
            "plugin.detail" => {
                let key = require_str(&payload, "key")?;
                let id = require_str(&payload, "id")?;
                let worker = self
                    .plugins
                    .get(&key)
                    .ok_or_else(|| FfiError::new("NOT_FOUND", "插件未加载。"))?;
                Ok(worker.invoke("detail", json!([id]))?)
            }
            "plugin.videos" => {
                let key = require_str(&payload, "key")?;
                let id = require_str(&payload, "id")?;
                let episode = optional_str(&payload, &["episodeId", "episode"]).unwrap_or_else(|| "_".to_string());
                let worker = self
                    .plugins
                    .get(&key)
                    .ok_or_else(|| FfiError::new("NOT_FOUND", "插件未加载。"))?;
                let value = worker.invoke("videos", json!([id, episode]))?;
                let videos = parse_video_list(&value);
                Ok(serde_json::to_value(videos)?)
            }
            "proxy.start" => {
                if self.proxy.is_none() {
                    let port = payload.get("port").and_then(Value::as_u64).unwrap_or(0) as u16;
                    self.proxy = Some(ProxyServer::start(ProxyConfig { port })?);
                }
                let proxy = self.proxy.as_ref().expect("proxy started");
                Ok(json!({
                    "address": proxy.local_addr().to_string(),
                    "port": proxy.local_addr().port(),
                    "baseUrl": proxy.base_url(),
                }))
            }
            "proxy.add_route" => {
                let upstream = require_str(&payload, "url")?;
                let mut headers: Vec<(String, String)> = Vec::new();
                if let Some(Value::Object(map)) = payload.get("headers") {
                    for (key, value) in map {
                        if let Some(text) = value.as_str() {
                            headers.push((key.clone(), text.to_string()));
                        } else if let Some(number) = value.as_i64() {
                            headers.push((key.clone(), number.to_string()));
                        }
                    }
                }
                if self.proxy.is_none() {
                    self.proxy = Some(ProxyServer::start(ProxyConfig::default())?);
                }
                let proxy = self.proxy.as_ref().expect("proxy started");
                let local_url = proxy.add_route(&upstream, headers)?;
                Ok(json!({"localUrl": local_url}))
            }
            "proxy.status" => match &self.proxy {
                Some(proxy) => Ok(json!({
                    "running": true,
                    "address": proxy.local_addr().to_string(),
                    "routes": proxy.route_count(),
                })),
                None => Ok(json!({"running": false})),
            },
            "proxy.stop" => {
                let stopped = self.proxy.take().is_some();
                Ok(json!({"stopped": stopped}))
            }
            other => Err(FfiError::new(
                "UNSUPPORTED",
                format!("未知方法：{}", other),
            )),
        }
    }
}

struct SharedXTransport(Arc<dyn SendSyncXTransport>);
trait SendSyncXTransport: Send + Sync {
    fn send_get(&self, url: &str, headers: &HashMap<String, String>) -> Result<XHttpResult, hv_xcollect::XCollectError>;
}
impl<T: XTransport + Send + Sync> SendSyncXTransport for T {
    fn send_get(&self, url: &str, headers: &HashMap<String, String>) -> Result<XHttpResult, hv_xcollect::XCollectError> {
        self.get(url, headers)
    }
}
impl XTransport for SharedXTransport {
    fn get(&self, url: &str, headers: &HashMap<String, String>) -> Result<XHttpResult, hv_xcollect::XCollectError> {
        self.0.send_get(url, headers)
    }
}

fn x_video_json(video: &hv_xcollect::XRawVideo) -> Value {
    json!({
        "mediaType": video.media_type,
        "mediaKey": video.media_key,
        "durationMs": video.duration_ms,
        "width": video.width,
        "height": video.height,
        "preview": video.preview,
        "sourceUserId": video.source_user_id,
        "variants": video.variants.iter().map(|variant| json!({
            "url": variant.url,
            "width": variant.width,
            "height": variant.height,
            "bitRate": variant.bit_rate,
            "contentType": variant.content_type,
            "label": variant.label,
        })).collect::<Vec<_>>(),
    })
}

fn x_post_json(post: &hv_xcollect::XRawPost) -> Value {
    json!({
        "id": post.id,
        "caption": post.caption,
        "createdAt": post.created_at,
        "isRetweet": post.is_retweet,
        "isReply": post.is_reply,
        "possiblySensitive": post.possibly_sensitive,
        "hashtags": post.hashtags,
        "externalUrls": post.external_urls,
        "videos": post.videos.iter().map(x_video_json).collect::<Vec<_>>(),
    })
}

fn node_json(node: &PikPakNode) -> Value {
    json!({
        "id": node.id,
        "name": node.name,
        "folder": node.folder,
        "mime": node.mime,
        "extension": node.extension,
        "size": node.size,
        "hash": node.hash,
        "thumbnail": node.thumbnail,
        "durationSec": node.duration_sec,
        "width": node.width,
        "height": node.height,
        "variants": node.variants.iter().map(|variant| json!({
            "mediaId": variant.media_id,
            "label": variant.label,
            "width": variant.width,
            "height": variant.height,
            "bitRate": variant.bit_rate,
            "original": variant.original,
        })).collect::<Vec<_>>(),
    })
}

fn pikpak_file_list_json(list: &PikPakFileList) -> Value {
    json!({
        "files": list.files.iter().map(node_json).collect::<Vec<_>>(),
        "nextPageToken": list.next_page_token,
        "syncTime": list.sync_time,
        "version": list.version,
        "versionOutdated": list.version_outdated,
    })
}

fn pikpak_detail_json(detail: &PikPakFileDetail) -> Value {
    json!({
        "node": node_json(&detail.node),
        "webContentLink": detail.web_content_link,
        "downloadUrl": detail.download_url(),
        "links": detail.links.iter().map(|(key, link)| (key.clone(), json!({
            "url": link.url,
            "token": link.token,
            "expire": link.expire,
        }))).collect::<BTreeMap<String, Value>>(),
        "medias": detail.medias.iter().map(|media| json!({
            "mediaId": media.media_id,
            "mediaName": media.media_name,
            "resolutionName": media.resolution_name,
            "isOrigin": media.is_origin,
            "isDefault": media.is_default,
            "url": media.link.as_ref().map(|link| link.url.clone()),
            "video": media.video.as_ref().map(|video| json!({
                "width": video.width,
                "height": video.height,
                "duration": video.duration,
                "bitRate": video.bit_rate,
                "frameRate": video.frame_rate,
                "videoCodec": video.video_codec,
                "audioCodec": video.audio_codec,
            })),
        })).collect::<Vec<_>>(),
    })
}

fn pikpak_share_info_json(info: &PikPakShareInfo) -> Value {
    json!({
        "shareStatus": info.share_status,
        "shareStatusText": info.share_status_text,
        "passCodeToken": info.pass_code_token,
        "title": info.title,
        "fileNum": info.file_num,
        "expirationAt": info.expiration_at,
        "ownerId": info.owner_id,
        "files": info.files.iter().map(node_json).collect::<Vec<_>>(),
        "nextPageToken": info.next_page_token,
        "forbidFollow": info.forbid_follow,
    })
}

fn pikpak_node_from_json(value: &Value) -> Result<PikPakNode, FfiError> {
    let obj = value
        .as_object()
        .ok_or_else(|| FfiError::invalid("PikPak 节点必须是对象。"))?;
    let text = |keys: &[&str]| -> String {
        keys.iter()
            .find_map(|key| obj.get(*key))
            .and_then(Value::as_str)
            .unwrap_or("")
            .to_string()
    };
    let int = |keys: &[&str]| -> i64 {
        keys.iter()
            .find_map(|key| obj.get(*key))
            .and_then(Value::as_i64)
            .unwrap_or(0)
    };
    let variants = obj
        .get("variants")
        .and_then(Value::as_array)
        .map(|rows| {
            rows.iter()
                .filter_map(|row| row.as_object())
                .map(|row| {
                    let media_id = row
                        .get("mediaId")
                        .or_else(|| row.get("media_id"))
                        .and_then(Value::as_str)
                        .map(str::to_string);
                    PikPakVariantDraft {
                        media_id: media_id.filter(|id| !id.is_empty()),
                        label: row
                            .get("label")
                            .and_then(Value::as_str)
                            .unwrap_or("")
                            .to_string(),
                        width: row.get("width").and_then(Value::as_i64).unwrap_or(0) as i32,
                        height: row.get("height").and_then(Value::as_i64).unwrap_or(0) as i32,
                        bit_rate: row
                            .get("bitRate")
                            .or_else(|| row.get("bit_rate"))
                            .and_then(Value::as_i64)
                            .unwrap_or(0) as i32,
                        original: row.get("original").and_then(Value::as_bool).unwrap_or(false),
                    }
                })
                .collect()
        })
        .unwrap_or_default();
    Ok(PikPakNode {
        id: text(&["id"]),
        name: text(&["name"]),
        folder: obj.get("folder").and_then(Value::as_bool).unwrap_or(false),
        mime: text(&["mime"]),
        extension: text(&["extension"]),
        size: int(&["size"]),
        hash: text(&["hash"]),
        thumbnail: text(&["thumbnail"]),
        duration_sec: int(&["durationSec", "duration_sec"]),
        width: int(&["width"]) as i32,
        height: int(&["height"]) as i32,
        variants,
    })
}

// ── 句柄注册表与异步任务 ────────────────────────────────

type SessionCell = Arc<Mutex<Session>>;

fn sessions() -> &'static Mutex<HashMap<u64, SessionCell>> {
    static REGISTRY: OnceLock<Mutex<HashMap<u64, SessionCell>>> = OnceLock::new();
    REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

static NEXT_SESSION: AtomicU64 = AtomicU64::new(1);

pub fn create_session(config: &Value) -> Result<u64, FfiError> {
    let session = Session::open(config)?;
    let id = NEXT_SESSION.fetch_add(1, Ordering::Relaxed);
    sessions()
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "会话表锁已损坏。"))?
        .insert(id, Arc::new(Mutex::new(session)));
    Ok(id)
}

pub fn destroy_session(handle: u64) -> bool {
    sessions()
        .lock()
        .map(|mut map| map.remove(&handle).is_some())
        .unwrap_or(false)
}

pub fn session_info(handle: u64) -> Result<Value, FfiError> {
    let cell = sessions()
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "会话表锁已损坏。"))?
        .get(&handle)
        .cloned()
        .ok_or_else(|| FfiError::new("NOT_FOUND", "会话句柄无效。"))?;
    let mut session = cell
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "会话已损坏。"))?;
    session.dispatch("version", json!({}))
}

pub fn call_session(handle: u64, method: &str, payload: Value) -> Result<Value, FfiError> {
    let cell = sessions()
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "会话表锁已损坏。"))?
        .get(&handle)
        .cloned()
        .ok_or_else(|| FfiError::new("NOT_FOUND", "会话句柄无效。"))?;
    let mut session = cell
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "会话已损坏。"))?;
    session.dispatch(method, payload)
}

#[derive(Debug, Clone)]
enum TaskStatus {
    Pending,
    Running,
    Done(Value),
    Failed(Value),
    Cancelled,
}

#[derive(Debug)]
struct TaskEntry {
    status: Mutex<TaskStatus>,
    cancelled: Arc<AtomicBool>,
}

fn tasks() -> &'static Mutex<HashMap<u64, Arc<TaskEntry>>> {
    static REGISTRY: OnceLock<Mutex<HashMap<u64, Arc<TaskEntry>>>> = OnceLock::new();
    REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

static NEXT_TASK: AtomicU64 = AtomicU64::new(1);

pub fn submit_task(handle: u64, method: String, payload: Value) -> Result<u64, FfiError> {
    let cell = sessions()
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "会话表锁已损坏。"))?
        .get(&handle)
        .cloned()
        .ok_or_else(|| FfiError::new("NOT_FOUND", "会话句柄无效。"))?;
    let task_id = NEXT_TASK.fetch_add(1, Ordering::Relaxed);
    let entry = Arc::new(TaskEntry {
        status: Mutex::new(TaskStatus::Pending),
        cancelled: Arc::new(AtomicBool::new(false)),
    });
    tasks()
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "任务表锁已损坏。"))?
        .insert(task_id, entry.clone());
    let worker_entry = entry.clone();
    std::thread::Builder::new()
        .name(format!("hv-task-{}", task_id))
        .spawn(move || {
            if worker_entry.cancelled.load(Ordering::SeqCst) {
                if let Ok(mut status) = worker_entry.status.lock() {
                    *status = TaskStatus::Cancelled;
                }
                return;
            }
            if let Ok(mut status) = worker_entry.status.lock() {
                *status = TaskStatus::Running;
            }
            let result = match cell.lock() {
                Ok(mut session) => session.dispatch(&method, payload),
                Err(_) => Err(FfiError::new("INTERNAL", "会话已损坏。")),
            };
            if worker_entry.cancelled.load(Ordering::SeqCst) {
                if let Ok(mut status) = worker_entry.status.lock() {
                    *status = TaskStatus::Cancelled;
                }
                return;
            }
            if let Ok(mut status) = worker_entry.status.lock() {
                *status = match result {
                    Ok(value) => TaskStatus::Done(value),
                    Err(error) => TaskStatus::Failed(error.to_json()),
                };
            }
        })
        .map_err(|error| FfiError::new("INTERNAL", format!("无法启动异步任务：{}", error)))?;
    Ok(task_id)
}

pub fn poll_task(task_id: u64) -> Result<Value, FfiError> {
    let entry = tasks()
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "任务表锁已损坏。"))?
        .get(&task_id)
        .cloned()
        .ok_or_else(|| FfiError::new("NOT_FOUND", "任务句柄无效。"))?;
    let status = entry
        .status
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "任务已损坏。"))?
        .clone();
    Ok(match status {
        TaskStatus::Pending => json!({"apiVersion": API_VERSION, "state": "pending"}),
        TaskStatus::Running => json!({"apiVersion": API_VERSION, "state": "running"}),
        TaskStatus::Done(value) => json!({
            "apiVersion": API_VERSION,
            "state": "done",
            "ok": true,
            "value": value,
        }),
        TaskStatus::Failed(error) => json!({
            "apiVersion": API_VERSION,
            "state": "failed",
            "ok": false,
            "error": error,
        }),
        TaskStatus::Cancelled => json!({"apiVersion": API_VERSION, "state": "cancelled", "ok": false}),
    })
}

pub fn cancel_task(task_id: u64) -> Result<bool, FfiError> {
    let entry = tasks()
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "任务表锁已损坏。"))?
        .get(&task_id)
        .cloned()
        .ok_or_else(|| FfiError::new("NOT_FOUND", "任务句柄无效。"))?;
    let mut status = entry
        .status
        .lock()
        .map_err(|_| FfiError::new("INTERNAL", "任务已损坏。"))?;
    match &*status {
        TaskStatus::Pending | TaskStatus::Running => {
            entry.cancelled.store(true, Ordering::SeqCst);
            *status = TaskStatus::Cancelled;
            Ok(true)
        }
        _ => Ok(false),
    }
}

