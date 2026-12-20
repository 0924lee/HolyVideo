use std::collections::BTreeMap;
use std::sync::Arc;

use rquickjs::{Ctx, Function, Object, Runtime, Value as JsValue};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use thiserror::Error;

use crate::host::{
    new_state, HostDispatch, HostHttpClient, HostStateHandle, LogEntry,
};

pub const PARK_RUNTIME_JS: &str = include_str!("../assets/park_runtime.js");
pub const PARK_POLYFILL_JS: &str = include_str!("../assets/park_polyfill.js");

#[derive(Debug, Clone, PartialEq, Eq, Error)]
#[error("{message}")]
pub struct PluginError {
    pub code: String,
    pub message: String,
    pub status: Option<i32>,
    pub diagnostics: BTreeMap<String, String>,
    pub params: BTreeMap<String, String>,
}

impl PluginError {
    pub fn new(code: impl Into<String>, message: impl Into<String>) -> Self {
        Self {
            code: code.into(),
            message: message.into(),
            status: None,
            diagnostics: BTreeMap::new(),
            params: BTreeMap::new(),
        }
    }

    pub fn config(message: impl Into<String>) -> Self {
        Self::new("CONFIG", message)
    }

    pub fn unsupported(message: impl Into<String>) -> Self {
        Self::new("UNSUPPORTED", message)
    }

    pub fn script(message: impl Into<String>) -> Self {
        Self::new("SCRIPT", message)
    }

    pub fn from_park_error(error: &Value) -> Self {
        let code = error
            .get("code")
            .and_then(Value::as_str)
            .unwrap_or("PARSE")
            .to_string();
        let message = error
            .get("message")
            .and_then(Value::as_str)
            .unwrap_or("加载失败")
            .to_string();
        let status = error.get("status").and_then(Value::as_i64).map(|v| v as i32);
        let mut diagnostics = BTreeMap::new();
        if let Some(Value::Object(map)) = error.get("diagnostics") {
            for (key, value) in map {
                if let Some(text) = value.as_str() {
                    diagnostics.insert(key.clone(), text.to_string());
                }
            }
        }
        if let Some(body) = error.get("body").and_then(Value::as_str) {
            diagnostics.insert("body".to_string(), body.chars().take(300).collect());
        }
        let mut params = BTreeMap::new();
        if let Some(Value::Object(map)) = error.get("params") {
            for (key, value) in map {
                if let Some(text) = value.as_str() {
                    params.insert(key.clone(), text.to_string());
                }
            }
        }
        Self {
            code,
            message,
            status,
            diagnostics,
            params,
        }
    }

    pub fn formatted_message(&self) -> String {
        self.format_template(&self.message, self.status)
    }

    fn format_template(&self, template: &str, status: Option<i32>) -> String {
        if !template.contains('{') {
            return template.to_string();
        }
        let mut values = self.params.clone();
        if let Some(status) = status {
            values.insert("status".to_string(), status.to_string());
            if template.contains("{value0}") {
                values.insert("value0".to_string(), status.to_string());
            }
        }
        let mut out = String::new();
        let mut rest = template;
        while let Some(start) = rest.find('{') {
            out.push_str(&rest[..start]);
            let after = &rest[start + 1..];
            let Some(end) = after.find('}') else {
                out.push('{');
                out.push_str(after);
                return out;
            };
            let key = &after[..end];
            if key
                .chars()
                .next()
                .map(|c| c.is_ascii_alphabetic() || c == '_')
                .unwrap_or(false)
                && key.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')
            {
                if let Some(value) = values.get(key) {
                    out.push_str(value);
                } else {
                    out.push('{');
                    out.push_str(key);
                    out.push('}');
                }
            } else {
                out.push('{');
                out.push_str(key);
                out.push('}');
            }
            rest = &after[end + 1..];
        }
        out.push_str(rest);
        out
    }
}

impl From<PluginError> for hv_model::AppError {
    fn from(value: PluginError) -> Self {
        match value.code.as_str() {
            "LOGIN_REQUIRED" | "AUTH" => hv_model::AppError::LoginRequired(value.formatted_message()),
            "NOT_FOUND" => hv_model::AppError::NotFound(value.formatted_message()),
            "NETWORK" | "TIMEOUT" => hv_model::AppError::Network(value.formatted_message()),
            "CONFIG" => hv_model::AppError::Config(value.formatted_message()),
            "UNSUPPORTED" => hv_model::AppError::Unsupported(value.formatted_message()),
            _ => hv_model::AppError::Script(value.formatted_message()),
        }
    }
}

/// `videos` 方法返回的单条播放地址。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub struct ParkVideo {
    pub url: String,
    pub label: String,
    pub quality: Option<i32>,
    pub format: String,
    pub preferred: bool,
    pub headers: BTreeMap<String, String>,
}

pub fn parse_video_list(value: &Value) -> Vec<ParkVideo> {
    let rows = match value {
        Value::Array(items) => items.as_slice(),
        Value::Object(map) => map
            .get("videos")
            .and_then(Value::as_array)
            .map(Vec::as_slice)
            .unwrap_or(&[]),
        _ => return Vec::new(),
    };
    let mut out = Vec::new();
    for row in rows {
        let Some(obj) = row.as_object() else {
            continue;
        };
        let url = obj
            .get("url")
            .and_then(Value::as_str)
            .unwrap_or("")
            .trim()
            .to_string();
        if !url.starts_with("http://") && !url.starts_with("https://") {
            continue;
        }
        let quality = obj.get("quality").and_then(Value::as_i64).map(|v| v as i32);
        let label = obj
            .get("label")
            .and_then(Value::as_str)
            .filter(|text| !text.trim().is_empty())
            .map(str::to_string)
            .unwrap_or_else(|| {
                quality
                    .map(|value| format!("{}P", value))
                    .unwrap_or_default()
            });
        let format = obj
            .get("format")
            .and_then(Value::as_str)
            .unwrap_or("")
            .to_string();
        let preferred = obj
            .get("preferred")
            .and_then(Value::as_bool)
            .unwrap_or(false);
        let mut headers = BTreeMap::new();
        if let Some(Value::Object(map)) = obj.get("headers") {
            for (key, value) in map {
                if let Some(text) = value.as_str() {
                    if !text.is_empty() {
                        headers.insert(key.clone(), text.to_string());
                    }
                }
            }
        }
        out.push(ParkVideo {
            url,
            label,
            quality,
            format,
            preferred,
            headers,
        });
    }
    out
}

/// 一个 Park 源码脚本的真实 rquickjs 运行时（每个源独立 context）。
pub struct ParkEngine {
    // 字段声明顺序保证 Context 先于 Runtime 释放。
    ctx: CtxHolder,
    _rt: Runtime,
    key: String,
    host: HostStateHandle,
    initialized: bool,
    manifest: Value,
    invocation: u64,
}

struct CtxHolder(rquickjs::Context);

impl ParkEngine {
    pub fn new(
        key: impl Into<String>,
        script: &str,
        http: Arc<dyn HostHttpClient>,
    ) -> Result<Self, PluginError> {
        let key = key.into();
        if key.trim().is_empty() {
            return Err(PluginError::config("插件 key 不能为空。"));
        }
        let rt = Runtime::new().map_err(|error| PluginError::script(error.to_string()))?;
        let ctx = rquickjs::Context::full(&rt)
            .map_err(|error| PluginError::script(error.to_string()))?;
        let host = new_state(http);
        {
            let host_fn = host.clone();
            ctx.with(|ctx| -> Result<(), PluginError> {
                let function = Function::new(
                    ctx.clone(),
                    move |op: String, payload: String| -> String {
                        HostDispatch::call(&host_fn, &op, &payload)
                    },
                )
                .map_err(|error| PluginError::script(error.to_string()))?;
                ctx.globals()
                    .set("__hvHost", function)
                    .map_err(|error| PluginError::script(error.to_string()))?;
                eval_statement(&ctx, PARK_POLYFILL_JS)?;
                eval_statement(&ctx, PARK_RUNTIME_JS)?;
                eval_statement(&ctx, script)?;
                Ok(())
            })?;
        }
        Ok(Self {
            ctx: CtxHolder(ctx),
            _rt: rt,
            key,
            host,
            initialized: false,
            manifest: Value::Null,
            invocation: 0,
        })
    }

    pub fn key(&self) -> &str {
        &self.key
    }

    pub fn manifest(&self) -> &Value {
        &self.manifest
    }

    pub fn logs(&self) -> Vec<LogEntry> {
        HostDispatch::logs(&self.host)
    }

    pub fn seed_store(&self, data: Value) {
        HostDispatch::seed_store(&self.host, &self.key, data);
    }

    pub fn stored_data(&self) -> Value {
        HostDispatch::store_data(&self.host, &self.key)
    }

    pub fn forget(&self) {
        HostDispatch::forget(&self.host, &self.key);
    }

    pub fn setup(&mut self) -> Result<Value, PluginError> {
        let data = HostDispatch::store_data(&self.host, &self.key);
        let state = json!({"settings": {}, "data": data});
        let expression = format!(
            "(async () => JSON.stringify(await Park.setup({}, {}, {{ waitForInit: true }})))()",
            js_string(&self.key),
            state
        );
        let raw = self.eval_async_string(&expression)?;
        let value: Value = serde_json::from_str(&raw)
            .map_err(|error| PluginError::new("PARSE", error.to_string()))?;
        self.manifest = value.clone();
        self.initialized = true;
        Ok(value)
    }

    fn ensure_setup(&mut self) -> Result<(), PluginError> {
        if !self.initialized {
            self.setup()?;
        }
        Ok(())
    }

    pub fn invoke(&mut self, path: &str, args: &Value) -> Result<Value, PluginError> {
        self.ensure_setup()?;
        if !args.is_array() {
            return Err(PluginError::config("invoke 参数必须是 JSON 数组。"));
        }
        self.invocation += 1;
        let invocation = format!("inv-{}", self.invocation);
        let expression = format!(
            "(async () => JSON.stringify(await Park.invoke({}, {}, {}, {})))()",
            js_string(&self.key),
            js_string(path),
            args,
            js_string(&invocation)
        );
        let raw = self.eval_async_string(&expression)?;
        let value: Value = serde_json::from_str(&raw)
            .map_err(|error| PluginError::new("PARSE", error.to_string()))?;
        let ok = value.get("ok").and_then(Value::as_bool).unwrap_or(false);
        if !ok {
            let error = value.get("error").cloned().unwrap_or_else(|| json!({}));
            return Err(PluginError::from_park_error(&error));
        }
        Ok(value.get("value").cloned().unwrap_or(Value::Null))
    }

    pub fn feed(&mut self, feed_key: &str, request: &Value) -> Result<Value, PluginError> {
        self.invoke("feed", &json!([feed_key, request]))
    }

    pub fn search(&mut self, request: &Value) -> Result<Value, PluginError> {
        self.invoke("search", &json!([request]))
    }

    pub fn detail(&mut self, id: &str) -> Result<Value, PluginError> {
        self.invoke("detail", &json!([id]))
    }

    pub fn videos(&mut self, id: &str, episode_id: &str) -> Result<Vec<ParkVideo>, PluginError> {
        let value = self.invoke("videos", &json!([id, episode_id]))?;
        Ok(parse_video_list(&value))
    }

    fn eval_async_string(&self, expression: &str) -> Result<String, PluginError> {
        let ctx = &self.ctx.0;
        ctx.with(|ctx| {
            let result: Result<String, rquickjs::Error> = (|| {
                let value: JsValue = ctx.eval(expression.as_bytes())?;
                let promise = value
                    .into_promise()
                    .ok_or_else(|| rquickjs::Error::Unknown)?;
                promise.finish::<std::string::String>()
            })();
            match result {
                Ok(text) => Ok(text),
                Err(error) => Err(js_exception(&ctx, error)),
            }
        })
    }
}

fn js_string(value: &str) -> String {
    serde_json::to_string(value).unwrap_or_else(|_| "\"\"".to_string())
}

fn eval_statement(ctx: &Ctx<'_>, source: &str) -> Result<(), PluginError> {
    match ctx.eval::<JsValue, _>(source.as_bytes()) {
        Ok(_) => Ok(()),
        Err(error) => Err(js_exception(ctx, error)),
    }
}

fn js_exception(ctx: &Ctx<'_>, error: rquickjs::Error) -> PluginError {
    if matches!(error, rquickjs::Error::Exception) {
        let exception = ctx.catch();
        if let Ok(object) = exception.get::<Object>() {
            if let Ok(message) = object.get::<_, std::string::String>("message") {
                if !message.trim().is_empty() {
                    let mut error = PluginError::script(message);
                    if let Ok(stack) = object.get::<_, std::string::String>("stack") {
                        if !stack.trim().is_empty() {
                            error.diagnostics.insert("stack".to_string(), stack);
                        }
                    }
                    return error;
                }
            }
        }
        if let Ok(text) = exception.get::<std::string::String>() {
            if !text.trim().is_empty() {
                return PluginError::script(text);
            }
        }
        return PluginError::script("脚本运行失败。");
    }
    PluginError::script(error.to_string())
}
