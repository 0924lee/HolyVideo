use serde::{Deserialize, Serialize};

pub const FLOOR_BYTES: i64 = 768 * 1024;
pub const AHEAD_CAP_BYTES: i64 = 8 * 1024 * 1024;
pub const BEHIND_CAP_BYTES: i64 = 3 * 1024 * 1024;
pub const AHEAD_MS: i64 = 4000;
pub const BEHIND_MS: i64 = 1500;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct NeighborTarget {
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub bit_rate: i32,
    #[serde(default)]
    pub ahead: bool,
}

pub fn startup_bytes(bit_rate: i32, ahead: bool) -> i64 {
    let cap = if ahead { AHEAD_CAP_BYTES } else { BEHIND_CAP_BYTES };
    if bit_rate <= 0 {
        return FLOOR_BYTES.min(cap);
    }
    let window_ms = if ahead { AHEAD_MS } else { BEHIND_MS };
    let estimated = bit_rate as i64 * window_ms / 8000;
    estimated.clamp(FLOOR_BYTES, cap)
}

pub fn startup_hole(cached_bytes: i64, wanted: i64) -> i64 {
    (wanted - cached_bytes.max(0)).max(0)
}

fn is_http(url: &str) -> bool {
    url.starts_with("http://") || url.starts_with("https://")
}

fn distinct_by_url(items: &[NeighborTarget]) -> Vec<NeighborTarget> {
    let mut seen: Vec<&str> = Vec::new();
    let mut out = Vec::new();
    for item in items {
        if seen.contains(&item.url.as_str()) {
            continue;
        }
        seen.push(item.url.as_str());
        out.push(item.clone());
    }
    out
}

pub fn http_only(neighbors: &[NeighborTarget]) -> Vec<NeighborTarget> {
    let http: Vec<NeighborTarget> = neighbors.iter().filter(|item| is_http(&item.url)).cloned().collect();
    let ahead = distinct_by_url(&http.iter().filter(|item| item.ahead).cloned().collect::<Vec<_>>());
    let ahead_urls: Vec<&str> = ahead.iter().map(|item| item.url.as_str()).collect();
    let behind: Vec<NeighborTarget> = distinct_by_url(&http.iter().filter(|item| !item.ahead).cloned().collect::<Vec<_>>())
        .into_iter()
        .filter(|item| !ahead_urls.contains(&item.url.as_str()))
        .collect();
    let mut out = ahead;
    out.extend(behind);
    out
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PreloadTarget {
    pub url: String,
    pub bit_rate: i32,
    pub ahead: bool,
    pub length: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct HeaderEntry {
    pub name: String,
    pub value: String,
}

pub struct PreloadPlan {
    pub ordered: Vec<PreloadTarget>,
    pub agent: String,
    pub request_headers: Vec<HeaderEntry>,
}

pub fn preload_plan(targets: &[NeighborTarget], headers: &[(String, String)], default_agent: &str) -> PreloadPlan {
    let mut ordered: Vec<NeighborTarget> = distinct_by_url(&targets.iter().filter(|item| is_http(&item.url)).cloned().collect::<Vec<_>>());
    ordered.sort_by(|a, b| b.ahead.cmp(&a.ahead));
    let ordered = ordered
        .into_iter()
        .map(|item| PreloadTarget {
            length: startup_bytes(item.bit_rate, item.ahead),
            url: item.url,
            bit_rate: item.bit_rate,
            ahead: item.ahead,
        })
        .collect();
    let agent = headers
        .iter()
        .find(|(name, _)| name == "User-Agent")
        .map(|(_, value)| value.clone())
        .unwrap_or_else(|| default_agent.to_string());
    let request_headers = headers
        .iter()
        .filter(|(name, _)| !name.eq_ignore_ascii_case("User-Agent") && name != "allowCrossProtocolRedirects")
        .map(|(name, value)| HeaderEntry { name: name.clone(), value: value.clone() })
        .collect();
    PreloadPlan { ordered, agent, request_headers }
}
