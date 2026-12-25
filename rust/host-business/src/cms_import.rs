use crate::error::{BizError, BizResult};
use sha2::{Digest, Sha256};

use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::collections::HashSet;
use std::sync::OnceLock;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CmsCardSeed {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub api: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub custom_name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SubscriptionSite {
    #[serde(default)]
    pub key: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub api: String,
    #[serde(default)]
    pub host: String,
    #[serde(default)]
    pub installed: bool,
    #[serde(default)]
    pub cleartext: bool,
}

fn safe_host_re() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"[^a-z0-9.-]").unwrap())
}

pub fn short_hash(api: &str) -> String {
    let digest = Sha256::digest(api.as_bytes());
    digest.iter().take(4).map(|byte| format!("{:02x}", byte)).collect()
}

pub fn new_id(host: &str, api: &str, taken: &mut HashSet<String>) -> String {
    let lowered = host.to_lowercase();
    let replaced = safe_host_re().replace_all(&lowered, "-").to_string();
    let trimmed = replaced.trim_matches('-');
    let safe_host = if trimmed.trim().is_empty() { "site" } else { trimmed };
    let base = format!("maccms.{}", safe_host);
    if taken.insert(base.clone()) {
        return base;
    }
    let hashed = format!("{}.{}", base, short_hash(api));
    if taken.insert(hashed.clone()) {
        return hashed;
    }
    let mut suffix = 2i32;
    loop {
        let candidate = format!("{}.{}", hashed, suffix);
        if taken.insert(candidate.clone()) {
            return candidate;
        }
        suffix += 1;
    }
}

pub fn plan_payload(payload: &Value) -> BizResult<Value> {
    let existing: Vec<CmsCardSeed> = serde_json::from_value(
        payload.get("existing").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("existing payload: {}", e)))?;
    let sites: Vec<SubscriptionSite> = serde_json::from_value(
        payload.get("sites").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("sites payload: {}", e)))?;
    let taken_ids: Vec<String> = payload
        .get("takenIds")
        .and_then(Value::as_array)
        .map(|items| items.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
        .unwrap_or_default();
    let mut by_api = std::collections::HashMap::new();
    for seed in existing {
        by_api.insert(seed.api.clone(), seed);
    }
    let mut taken: HashSet<String> = taken_ids.into_iter().collect();
    let mut out = Vec::new();
    for site in sites {
        let mut row = Map::new();
        if let Some(seed) = by_api.get(&site.api) {
            row.insert("kind".into(), Value::String("Update".into()));
            row.insert("id".into(), Value::String(seed.id.clone()));
            row.insert(
                "keepName".into(),
                Value::Bool(!seed.custom_name.trim().is_empty()),
            );
            row.insert("previousName".into(), Value::String(seed.name.clone()));
        } else {
            let id = new_id(&site.host, &site.api, &mut taken);
            row.insert("kind".into(), Value::String("Insert".into()));
            row.insert("id".into(), Value::String(id));
        }
        row.insert(
            "site".into(),
            serde_json::to_value(&site).map_err(|e| BizError::native(e.to_string()))?,
        );
        out.push(Value::Object(row));
    }
    Ok(Value::Array(out))
}

pub fn missing_payload(payload: &Value) -> BizResult<Value> {
    let existing: Vec<CmsCardSeed> = serde_json::from_value(
        payload.get("existing").cloned().unwrap_or(Value::Array(Vec::new())),
    )
    .map_err(|e| BizError::native(format!("existing payload: {}", e)))?;
    let listed: HashSet<String> = payload
        .get("listedApis")
        .and_then(Value::as_array)
        .map(|items| items.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect())
        .unwrap_or_default();
    let out: Vec<CmsCardSeed> = existing
        .into_iter()
        .filter(|seed| !seed.api.trim().is_empty() && !listed.contains(&seed.api))
        .collect();
    serde_json::to_value(out).map_err(|e| BizError::native(e.to_string()))
}
