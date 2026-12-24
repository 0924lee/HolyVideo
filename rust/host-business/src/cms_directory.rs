use crate::error::{BizError, BizResult};
use crate::json_compat::{content_or_null, encode_compact, json_bool_or_null, json_int_or_null};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsTagChip {
    pub name: String,
    #[serde(default)]
    pub heat: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsTagGroup {
    pub title: String,
    #[serde(default)]
    pub tags: Vec<CmsTagChip>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsTagDirectory {
    #[serde(default)]
    pub groups: Vec<CmsTagGroup>,
    #[serde(default)]
    pub total: Option<i32>,
    #[serde(default)]
    pub group_count: Option<i32>,
    #[serde(default)]
    pub missing: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsAuthor {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub fans: Option<String>,
    #[serde(default)]
    pub group: Option<String>,
    #[serde(default)]
    pub username: String,
    #[serde(default)]
    pub avatar: String,
    #[serde(default)]
    pub works: Option<String>,
    #[serde(default)]
    pub bio: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct CmsAuthorDirectory {
    #[serde(default)]
    pub people: Vec<CmsAuthor>,
    #[serde(default)]
    pub total: Option<i32>,
    #[serde(default)]
    pub missing: bool,
    #[serde(default)]
    pub pages: i32,
}

fn text(row: &Map<String, Value>, key: &str) -> String {
    match row.get(key) {
        Some(value) if !value.is_object() && !value.is_array() => {
            content_or_null(Some(value)).unwrap_or_default()
        }
        _ => String::new(),
    }
}

fn number(row: &Map<String, Value>, key: &str) -> Option<i32> {
    match row.get(key) {
        Some(value) if !value.is_object() && !value.is_array() => {
            json_int_or_null(Some(value)).filter(|n| *n >= 0)
        }
        _ => None,
    }
}

fn bool_true(row: &Map<String, Value>, key: &str) -> bool {
    match row.get(key) {
        Some(value) if !value.is_object() && !value.is_array() => {
            json_bool_or_null(Some(value)) == Some(true)
        }
        _ => false,
    }
}

pub fn write_tags(directory: &CmsTagDirectory) -> String {
    let mut root = Map::new();
    root.insert("total".into(), Value::from(directory.total.unwrap_or(-1)));
    root.insert(
        "groupCount".into(),
        Value::from(directory.group_count.unwrap_or(-1)),
    );
    root.insert("missing".into(), Value::Bool(directory.missing));
    let groups: Vec<Value> = directory
        .groups
        .iter()
        .map(|group| {
            let mut g = Map::new();
            g.insert("title".into(), Value::String(group.title.clone()));
            let tags: Vec<Value> = group
                .tags
                .iter()
                .map(|chip| {
                    let mut t = Map::new();
                    t.insert("name".into(), Value::String(chip.name.clone()));
                    t.insert(
                        "heat".into(),
                        Value::String(chip.heat.clone().unwrap_or_default()),
                    );
                    Value::Object(t)
                })
                .collect();
            g.insert("tags".into(), Value::Array(tags));
            Value::Object(g)
        })
        .collect();
    root.insert("groups".into(), Value::Array(groups));
    encode_compact(&Value::Object(root))
}

pub fn read_tags(payload: &str) -> BizResult<Option<CmsTagDirectory>> {
    let root: Value = match serde_json::from_str(payload) {
        Ok(value) => value,
        Err(_) => return Err(BizError::fallback("cms directory tags json")),
    };
    let Some(root) = root.as_object() else {
        return Ok(None);
    };
    let mut groups = Vec::new();
    if let Some(items) = root.get("groups").and_then(Value::as_array) {
        for element in items {
            let Some(group) = element.as_object() else { continue };
            let title = text(group, "title");
            let mut tags = Vec::new();
            if let Some(chips) = group.get("tags").and_then(Value::as_array) {
                for chip in chips {
                    let Some(row) = chip.as_object() else { continue };
                    let name = text(row, "name");
                    if name.trim().is_empty() {
                        continue;
                    }
                    let heat = text(row, "heat");
                    tags.push(CmsTagChip {
                        name,
                        heat: if heat.trim().is_empty() { None } else { Some(heat) },
                    });
                }
            }
            groups.push(CmsTagGroup { title, tags });
        }
    }
    Ok(Some(CmsTagDirectory {
        groups,
        total: number(root, "total"),
        group_count: number(root, "groupCount"),
        missing: bool_true(root, "missing"),
    }))
}

pub fn write_authors(directory: &CmsAuthorDirectory) -> String {
    let mut root = Map::new();
    root.insert("total".into(), Value::from(directory.total.unwrap_or(-1)));
    root.insert("missing".into(), Value::Bool(directory.missing));
    root.insert("pages".into(), Value::from(directory.pages));
    let people: Vec<Value> = directory
        .people
        .iter()
        .map(|person| {
            let mut p = Map::new();
            p.insert("id".into(), Value::String(person.id.clone()));
            p.insert("name".into(), Value::String(person.name.clone()));
            p.insert(
                "fans".into(),
                Value::String(person.fans.clone().unwrap_or_default()),
            );
            p.insert(
                "group".into(),
                Value::String(person.group.clone().unwrap_or_default()),
            );
            p.insert("username".into(), Value::String(person.username.clone()));
            p.insert("avatar".into(), Value::String(person.avatar.clone()));
            p.insert(
                "works".into(),
                Value::String(person.works.clone().unwrap_or_default()),
            );
            p.insert("bio".into(), Value::String(person.bio.clone()));
            Value::Object(p)
        })
        .collect();
    root.insert("people".into(), Value::Array(people));
    encode_compact(&Value::Object(root))
}

pub fn read_authors(payload: &str) -> BizResult<Option<CmsAuthorDirectory>> {
    let root: Value = match serde_json::from_str(payload) {
        Ok(value) => value,
        Err(_) => return Err(BizError::fallback("cms directory authors json")),
    };
    let Some(root) = root.as_object() else {
        return Ok(None);
    };
    let mut people = Vec::new();
    if let Some(items) = root.get("people").and_then(Value::as_array) {
        for element in items {
            let Some(row) = element.as_object() else { continue };
            let name = text(row, "name");
            let id_text = text(row, "id");
            if name.trim().is_empty() && id_text.trim().is_empty() {
                continue;
            }
            let id = if id_text.trim().is_empty() { name.clone() } else { id_text };
            let final_name = if name.trim().is_empty() { id.clone() } else { name };
            let fans_text = text(row, "fans");
            let group_text = text(row, "group");
            let works_text = text(row, "works");
            people.push(CmsAuthor {
                id,
                name: final_name,
                fans: if fans_text.trim().is_empty() { None } else { Some(fans_text) },
                group: if group_text.trim().is_empty() { None } else { Some(group_text) },
                username: text(row, "username"),
                avatar: text(row, "avatar"),
                works: if works_text.trim().is_empty() { None } else { Some(works_text) },
                bio: text(row, "bio"),
            });
        }
    }
    let pages = number(root, "pages").map(|p| p.max(1)).unwrap_or(1);
    Ok(Some(CmsAuthorDirectory {
        people,
        total: number(root, "total"),
        missing: bool_true(root, "missing"),
        pages,
    }))
}
