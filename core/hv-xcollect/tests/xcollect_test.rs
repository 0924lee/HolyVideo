use std::collections::HashMap;

use chrono::{DateTime, TimeZone, Utc};
use hv_model::Catalog;
use hv_xcollect::{
    XCollectError, XCollectRequest, XCollector, XHttpResult, XSession, XTransport,
};
use serde_json::Value;

struct FnTransport<F>(F);

impl<F> XTransport for FnTransport<F>
where
    F: Fn(&str, &HashMap<String, String>) -> Result<XHttpResult, XCollectError>,
{
    fn get(
        &self,
        url: &str,
        headers: &HashMap<String, String>,
    ) -> Result<XHttpResult, XCollectError> {
        (self.0)(url, headers)
    }
}

const USER_JSON: &str = include_str!("fixtures/user.json");
const MEDIA_PAGE: &str = include_str!("fixtures/media_page.json");
const MEDIA_PAGE_2: &str = include_str!("fixtures/media_page2.json");

fn session() -> XSession {
    XSession::new("token-value", "ct0-value")
}

fn fixed_time() -> DateTime<Utc> {
    Utc.with_ymd_and_hms(2026, 11, 20, 0, 0, 0).unwrap()
}

struct FixtureTransport {
    calls: std::cell::RefCell<usize>,
}

impl XTransport for FixtureTransport {
    fn get(
        &self,
        url: &str,
        headers: &HashMap<String, String>,
    ) -> Result<XHttpResult, XCollectError> {
        assert!(!url.contains("token-value") && !url.contains("ct0-value"));
        assert!(headers
            .get("cookie")
            .map(|c| c.starts_with("auth_token="))
            .unwrap_or(false));
        assert_eq!(headers.get("x-csrf-token").map(String::as_str), Some("ct0-value"));
        if url.contains("UserByScreenName") {
            Ok(XHttpResult::new(200, USER_JSON))
        } else {
            let mut calls = self.calls.borrow_mut();
            *calls += 1;
            Ok(XHttpResult::new(
                200,
                if *calls == 1 { MEDIA_PAGE } else { MEDIA_PAGE_2 },
            ))
        }
    }
}

fn run_collect(
    skip_replies: bool,
    include_retweets: bool,
    keep_foreign_videos: bool,
) -> hv_xcollect::XCollectOutcome {
    let collector = XCollector::with_clock(
        FixtureTransport {
            calls: std::cell::RefCell::new(0),
        },
        fixed_time,
    );
    let mut request = XCollectRequest::new("DemoUser", session());
    request.skip_replies = skip_replies;
    request.include_retweets = include_retweets;
    request.keep_foreign_videos = keep_foreign_videos;
    collector.collect(&request).unwrap()
}

#[test]
fn fixture_becomes_importable_catalog() {
    let outcome = run_collect(false, false, false);
    assert_eq!(outcome.account, "DemoUser");
    assert!(outcome.complete);
    assert!(!outcome.json.contains("token-value"));
    assert!(!outcome.json.contains("ct0-value"));
    assert!(!outcome.json.contains("loli dance"));
    assert!(!outcome.summary().contains("loli dance"));
    assert!(outcome.safety_ids.contains(&"1880000000000000004".to_string()));
    let root: Value = serde_json::from_str(&outcome.json).unwrap();
    let meta = &root["meta"];
    assert_eq!(meta["account"], "DemoUser");
    assert_eq!(meta["post_count"].as_u64().unwrap() as usize, outcome.kept);
    let posts = root["posts"].as_array().unwrap();
    let by_id: HashMap<String, &Value> = posts
        .iter()
        .map(|post| (post["id"].as_str().unwrap().to_string(), post))
        .collect();
    assert!(!by_id.contains_key("1880000000000000002"));
    assert!(!by_id.contains_key("1880000000000000003"));
    assert!(!by_id.contains_key("1880000000000000009"));
    assert!(by_id.contains_key("1880000000000000005"));
    assert!(by_id.contains_key("1880000000000000011"));
    let river = by_id.get("1880000000000000001").unwrap();
    assert!(river.get("best_mp4_url").is_none());
    let video = &river["videos"][0];
    assert_eq!(
        video["best_mp4_url"],
        "https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4"
    );
    assert_eq!(video["duration"], "0:15");
    assert_eq!(river["created_at_shanghai"], "2026-02-01 12:00:00");
    let urls: Vec<&str> = video["variants"]
        .as_array()
        .unwrap()
        .iter()
        .map(|v| v["url"].as_str().unwrap())
        .collect();
    assert_eq!(
        urls,
        vec![
            "https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4",
            "https://video.twimg.com/ext_tw_video/1/pu/vid/1280x720/mid.mp4",
            "https://video.twimg.com/ext_tw_video/1/pu/vid/640x360/low.mp4",
        ]
    );
    assert_eq!(video["variants"][0]["label"], "1080p");
    assert!(!urls.iter().any(|u| u.contains(".m3u8") || u.contains("/aud/")));
    let single = &by_id.get("1880000000000000007").unwrap()["videos"][0];
    assert_eq!(single["variants"].as_array().unwrap().len(), 1);
    assert_eq!(
        single["best_mp4_url"],
        single["variants"][0]["url"]
    );
    assert!(by_id.get("1880000000000000006").unwrap()["videos"][0]["best_mp4_url"]
        .as_str()
        .unwrap()
        .ends_with(".m3u8"));
    assert!(outcome.markdown.contains("| 账号 | 发帖时间（上海时区） | 时长 | 帖子 |"));
    assert!(outcome
        .markdown
        .contains("https://x.com/DemoUser/status/1880000000000000005"));

    let parsed = Catalog::parse_json(&outcome.json).unwrap();
    assert_eq!(parsed.meta.name, "DemoUser");
    let clips = parsed.build_clips().clips;
    assert!(!clips.is_empty());
    assert!(clips.iter().all(|clip| clip.playable()));
    let stored = clips
        .iter()
        .find(|clip| clip.post_id == "1880000000000000001")
        .unwrap();
    assert_eq!(
        stored.mp4_url,
        "https://video.twimg.com/ext_tw_video/1/pu/vid/1920x1080/high.mp4"
    );
    assert_eq!(stored.variants.len(), 3);
}

#[test]
fn foreign_videos_stay_filtered_by_default_and_are_kept_when_enabled() {
    let defaults = run_collect(false, false, false);
    assert!(!defaults.json.contains("1880000000000000009"));
    assert!(!defaults.json.contains("1880000000000000002"));
    assert_eq!(defaults.skipped_foreign, 1);
    assert_eq!(defaults.skipped_retweets, 1);

    let retweets_only = run_collect(false, true, false);
    assert!(retweets_only.json.contains("1880000000000000002"));
    assert!(!retweets_only.json.contains("1880000000000000009"));
    assert_eq!(retweets_only.skipped_foreign, 1);

    let kept = run_collect(false, false, true);
    let root: Value = serde_json::from_str(&kept.json).unwrap();
    let by_id: HashMap<String, &Value> = root["posts"]
        .as_array()
        .unwrap()
        .iter()
        .map(|post| (post["id"].as_str().unwrap().to_string(), post))
        .collect();
    assert!(by_id.contains_key("1880000000000000002"));
    assert!(by_id.contains_key("1880000000000000009"));
    assert_eq!(kept.skipped_foreign, 0);
    assert_eq!(kept.skipped_retweets, 0);
    assert_eq!(
        by_id.get("1880000000000000009").unwrap()["videos"][0]["best_mp4_url"],
        "https://video.twimg.com/ext_tw_video/9/pu/vid/640x360/foreign.mp4"
    );
    assert_eq!(
        by_id.get("1880000000000000002").unwrap()["videos"][0]["best_mp4_url"],
        "https://video.twimg.com/ext_tw_video/2/pu/vid/640x360/rt.mp4"
    );
    assert!(kept.summary().contains("非原创 0"));
    assert!(kept.summary().contains("跳过转帖 0"));
}

#[test]
fn flags_and_rate_limit_keep_partial_catalog() {
    let replies = run_collect(true, false, false);
    assert!(!replies.json.contains("1880000000000000008"));
    let retweets = run_collect(false, true, false);
    assert!(retweets.json.contains("1880000000000000002"));

    let media_calls = std::cell::Cell::new(0usize);
    let transport = FnTransport(|url: &str, headers: &HashMap<String, String>| {
        assert!(!url.contains("token-value") && !url.contains("ct0-value"));
        assert!(headers.get("cookie").map(|c| c.starts_with("auth_token=")).unwrap_or(false));
        if url.contains("UserByScreenName") {
            Ok(XHttpResult::new(200, USER_JSON))
        } else {
            media_calls.set(media_calls.get() + 1);
            if media_calls.get() == 1 {
                Ok(XHttpResult::new(200, MEDIA_PAGE))
            } else {
                Ok(XHttpResult::new(429, ""))
            }
        }
    });
    let collector = XCollector::new(transport);
    let outcome = collector
        .collect(&XCollectRequest::new("DemoUser", session()))
        .unwrap();
    assert!(outcome.kept > 0);
    assert!(outcome.summary().contains("限流"));
    assert!(!outcome.summary().contains("token-value"));
    assert!(!outcome.complete);
}

#[test]
fn missing_feature_is_retried_once() {
    let calls = std::cell::Cell::new(0usize);
    let transport = FnTransport(|url: &str, _headers: &HashMap<String, String>| {
        if url.contains("UserByScreenName") {
            calls.set(calls.get() + 1);
            if calls.get() == 1 {
                Ok(XHttpResult::new(
                    200,
                    r#"{"errors":[{"message":"The following features cannot be null: some_feature","code":336}]}"#,
                ))
            } else {
                assert!(url.contains("some_feature"));
                Ok(XHttpResult::new(200, USER_JSON))
            }
        } else {
            Ok(XHttpResult::new(
                200,
                r#"{"data":{"user":{"result":{"timeline_v2":{"timeline":{"instructions":[]}}}}}}"#,
            ))
        }
    });
    let collector = XCollector::new(transport);
    let outcome = collector
        .collect(&XCollectRequest::new("@DemoUser", session()))
        .unwrap();
    assert_eq!(outcome.kept, 0);
    assert_eq!(calls.get(), 2);
}

#[test]
fn login_failure_does_not_echo_cookie() {
    let transport = FnTransport(|_url: &str, _headers: &HashMap<String, String>| {
        Ok(XHttpResult::new(401, "token-value"))
    });
    let error = XCollector::new(transport)
        .collect(&XCollectRequest::new("DemoUser", session()))
        .unwrap_err();
    assert!(!error.message.contains("token-value"));
    assert!(error.message.contains("登录"));
    assert!(error.invalidates_login);
}

#[test]
fn rate_limit_after_first_page_is_not_complete_refresh() {
    let media_calls = std::cell::Cell::new(0usize);
    let transport = FnTransport(move |url: &str, _headers: &HashMap<String, String>| {
        if url.contains("UserByScreenName") {
            Ok(XHttpResult::new(200, USER_JSON))
        } else {
            media_calls.set(media_calls.get() + 1);
            if media_calls.get() == 1 {
                Ok(XHttpResult::new(200, MEDIA_PAGE))
            } else {
                Ok(XHttpResult::new(
                    429,
                    r#"{"errors":[{"code":88,"message":"Rate limit exceeded."}]}"#,
                ))
            }
        }
    });
    let collector = XCollector::with_clock(transport, fixed_time);
    let outcome = collector
        .collect(&XCollectRequest::new("DemoUser", session()))
        .unwrap();
    assert!(!outcome.complete);
    assert!(outcome.kept > 0);
    assert!(outcome.warnings.iter().any(|w| w.contains("限流")));
}
