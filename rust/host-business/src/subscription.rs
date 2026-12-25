use crate::cms_urls::{cms_host, classify_api, ApiClass};
use crate::error::{BizError, BizResult};
use crate::json_compat::{content_or_null, json_int_or_null, JMap};
use serde::{Deserialize, Serialize};
use serde_json::Value;

pub const LIMIT: usize = 200;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SubscriptionSite {
    pub key: String,
    pub name: String,
    pub api: String,
    pub host: String,
    #[serde(default)]
    pub installed: bool,
    pub cleartext: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SubscriptionDraft {
    pub items: Vec<SubscriptionSite>,
    pub http_skipped: i32,
    pub deduped: i32,
    pub rejected: i32,
    pub over_limit: i32,
    pub listed_apis: Vec<String>,
    pub sources: Vec<String>,
}

impl SubscriptionDraft {
    fn empty(sources: Vec<String>) -> Self {
        Self {
            items: Vec::new(),
            http_skipped: 0,
            deduped: 0,
            rejected: 0,
            over_limit: 0,
            listed_apis: Vec::new(),
            sources,
        }
    }
}

fn parse_object(text: &str) -> Result<Option<JMap>, BizError> {
    let body = text.strip_prefix('\u{FEFF}').unwrap_or(text).trim();
    if !body.starts_with('{') {
        return Ok(None);
    }
    match serde_json::from_str::<Value>(body) {
        Ok(Value::Object(map)) => Ok(Some(map)),
        Ok(_) => Ok(None),
        // Kotlin's Json is lenient; let Kotlin handle parser quirks exactly.
        Err(_) => Err(BizError::fallback("subscription json parse")),
    }
}

fn obj_string(obj: &JMap, key: &str) -> String {
    let Some(value) = obj.get(key) else { return String::new() };
    if value.is_object() || value.is_array() {
        return String::new();
    }
    content_or_null(Some(value)).unwrap_or_default().trim().to_string()
}

fn object_name(obj: &JMap, key: &str) -> String {
    let name = obj_string(obj, "name");
    if !name.trim().is_empty() {
        return name;
    }
    let title = obj_string(obj, "title");
    if !title.trim().is_empty() {
        return title;
    }
    key.to_string()
}

fn accept_site(site: &JMap, api: &str) -> bool {
    let type1 = match site.get("type") {
        Some(value) if !value.is_object() && !value.is_array() => {
            json_int_or_null(Some(value)) == Some(1)
                || content_or_null(Some(value)).as_deref() == Some("1")
        }
        _ => false,
    };
    type1 || api.to_lowercase().contains("/provide/vod")
}

fn blank_to(value: &str, fallback: &str) -> String {
    if value.trim().is_empty() {
        fallback.to_string()
    } else {
        value.to_string()
    }
}

#[derive(Debug, Clone)]
struct Pending {
    key: String,
    name: String,
    api: String,
    cleartext: bool,
}

pub fn looks_like(text: &str) -> BizResult<bool> {
    let Some(root) = parse_object(text)? else { return Ok(false) };
    if root.get("api_site").map(|v| v.is_object()).unwrap_or(false) {
        return Ok(true);
    }
    Ok(root.get("sites").map(|v| v.is_array()).unwrap_or(false))
}

pub fn parse(text: &str, allow_http: bool) -> BizResult<SubscriptionDraft> {
    let Some(root) = parse_object(text)? else {
        return Ok(SubscriptionDraft::empty(vec![text.to_string()]));
    };
    let mut found: Vec<(String, Pending)> = Vec::new();
    let mut found_set: std::collections::HashSet<String> = std::collections::HashSet::new();
    let mut listed: Vec<String> = Vec::new();
    let mut listed_set: std::collections::HashSet<String> = std::collections::HashSet::new();
    let mut http_skipped = 0i32;
    let mut deduped = 0i32;
    let mut rejected = 0i32;

    let add = |key: String, name: String, api_raw: String,
                   found: &mut Vec<(String, Pending)>,
                   found_set: &mut std::collections::HashSet<String>,
                   listed: &mut Vec<String>,
                   listed_set: &mut std::collections::HashSet<String>,
                   http_skipped: &mut i32,
                   deduped: &mut i32,
                   rejected: &mut i32| {
        match classify_api(&api_raw) {
            ApiClass::Http(canonical) => {
                if listed_set.insert(canonical.clone()) {
                    listed.push(canonical.clone());
                }
                if !allow_http {
                    *http_skipped += 1;
                    return;
                }
                if !found_set.insert(canonical.clone()) {
                    *deduped += 1;
                    return;
                }
                let label = if !name.trim().is_empty() {
                    name.trim().to_string()
                } else if !key.trim().is_empty() {
                    key.clone()
                } else {
                    cms_host(&canonical)
                };
                let pending_key = blank_to(&key, &label);
                found.push((
                    canonical.clone(),
                    Pending { key: pending_key, name: label, api: canonical, cleartext: true },
                ));
            }
            ApiClass::Rejected(_) => {
                *rejected += 1;
            }
            ApiClass::Https(canonical) => {
                if listed_set.insert(canonical.clone()) {
                    listed.push(canonical.clone());
                }
                if !found_set.insert(canonical.clone()) {
                    *deduped += 1;
                    return;
                }
                let label = if !name.trim().is_empty() {
                    name.trim().to_string()
                } else if !key.trim().is_empty() {
                    key.clone()
                } else {
                    cms_host(&canonical)
                };
                let pending_key = blank_to(&key, &label);
                found.push((
                    canonical.clone(),
                    Pending { key: pending_key, name: label, api: canonical, cleartext: false },
                ));
            }
        }
    };

    if let Some(api_site) = root.get("api_site").and_then(Value::as_object) {
        for (key, value) in api_site.iter() {
            match value {
                Value::Object(obj) => {
                    let name = object_name(obj, key);
                    let api = obj_string(obj, "api");
                    add(
                        key.clone(),
                        name,
                        api,
                        &mut found,
                        &mut found_set,
                        &mut listed,
                        &mut listed_set,
                        &mut http_skipped,
                        &mut deduped,
                        &mut rejected,
                    );
                }
                Value::Array(_) => rejected += 1,
                _ => {
                    let api = content_or_null(Some(value)).unwrap_or_default();
                    add(
                        key.clone(),
                        key.clone(),
                        api,
                        &mut found,
                        &mut found_set,
                        &mut listed,
                        &mut listed_set,
                        &mut http_skipped,
                        &mut deduped,
                        &mut rejected,
                    );
                }
            }
        }
    }

    if let Some(sites) = root.get("sites").and_then(Value::as_array) {
        for element in sites {
            let Some(site) = element.as_object() else { continue };
            let api = obj_string(site, "api");
            if !accept_site(site, &api) {
                continue;
            }
            let mut key = obj_string(site, "key");
            if key.trim().is_empty() {
                key = obj_string(site, "id");
            }
            let name = object_name(site, &key);
            add(
                key,
                name,
                api,
                &mut found,
                &mut found_set,
                &mut listed,
                &mut listed_set,
                &mut http_skipped,
                &mut deduped,
                &mut rejected,
            );
        }
    }

    let over_limit = (found.len() as i32 - LIMIT as i32).max(0);
    let items: Vec<SubscriptionSite> = found
        .into_iter()
        .take(LIMIT)
        .map(|(_, p)| SubscriptionSite {
            key: p.key,
            name: p.name,
            host: cms_host(&p.api),
            api: p.api,
            installed: false,
            cleartext: p.cleartext,
        })
        .collect();
    Ok(SubscriptionDraft {
        items,
        http_skipped,
        deduped,
        rejected,
        over_limit,
        listed_apis: listed,
        sources: vec![text.to_string()],
    })
}

pub fn merge(texts: &[String], allow_http: bool) -> BizResult<SubscriptionDraft> {
    if texts.is_empty() {
        return Ok(SubscriptionDraft::empty(Vec::new()));
    }
    let mut combined = Vec::with_capacity(texts.len());
    for text in texts {
        combined.push(parse(text, allow_http)?);
    }
    let mut seen_keys: std::collections::HashSet<String> = std::collections::HashSet::new();
    let mut seen: Vec<SubscriptionSite> = Vec::new();
    let mut extra_deduped = 0i32;
    for draft in &combined {
        for site in &draft.items {
            if !seen_keys.insert(site.api.clone()) {
                extra_deduped += 1;
            } else {
                seen.push(site.clone());
            }
        }
    }
    let over = (seen.len() as i32 - LIMIT as i32).max(0);
    let items: Vec<SubscriptionSite> = seen.into_iter().take(LIMIT).collect();
    let http_skipped = combined.iter().map(|d| d.http_skipped).sum();
    let deduped = combined.iter().map(|d| d.deduped).sum::<i32>() + extra_deduped;
    let rejected = combined.iter().map(|d| d.rejected).sum();
    let over_limit = combined.iter().map(|d| d.over_limit).sum::<i32>() + over;
    let mut listed_set: std::collections::HashSet<String> = std::collections::HashSet::new();
    let mut listed_apis: Vec<String> = Vec::new();
    for draft in &combined {
        for api in &draft.listed_apis {
            if listed_set.insert(api.clone()) {
                listed_apis.push(api.clone());
            }
        }
    }
    Ok(SubscriptionDraft {
        items,
        http_skipped,
        deduped,
        rejected,
        over_limit,
        listed_apis,
        sources: texts.to_vec(),
    })
}
