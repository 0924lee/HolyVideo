use chrono::{TimeZone, Utc};
use hv_model::Catalog;
use hv_xcollect::{
    login_still_valid, parse_tweet_result_by_rest_id, parse_user_media, parse_user_tweets,
    XCookiePaste, XHandles, XSafety, XSession, XTimeline, XTimelinePage,
};
use serde_json::json;

#[test]
fn safety_drops_exploitative_text_and_keeps_ordinary_mentions() {
    assert!(XSafety::disallowed(["loli dance"]));
    assert!(XSafety::disallowed(["幼女"]));
    assert!(XSafety::disallowed(["20岁 色情"]));
    assert!(XSafety::disallowed(["lolita nude"]));
    assert!(!XSafety::disallowed(["今天带孩子去博物馆"]));
    assert!(!XSafety::disallowed(["8 years old science fair"]));
    assert!(!XSafety::disallowed(["21岁 色情"]));
    assert!(!XSafety::disallowed(["wearing lolita fashion"]));
    assert!(!XSafety::disallowed(Vec::<&str>::new()));
}

#[test]
fn session_redacts_values_and_rejects_broken_cookies() {
    let session = XSession::new("token-value", "ct0-value");
    assert!(!session.redact("see token-value and ct0-value").contains("token-value"));
    assert!(!session.redact("see token-value and ct0-value").contains("ct0-value"));
    assert_eq!(session.cookie_header(), "auth_token=token-value; ct0=ct0-value");
    let error = XSession::new("bad\ntoken", "ct0-value").validate().unwrap_err();
    assert!(!error.message.contains("bad"));
}

#[test]
fn handles_match_android_rules() {
    let normalize = |raw: &str| XHandles::normalize(raw);
    assert_eq!(normalize("vodimtenigranku").unwrap(), "vodimtenigranku");
    assert_eq!(normalize("@vodimtenigranku").unwrap(), "vodimtenigranku");
    assert_eq!(normalize("  @vodimtenigranku  ").unwrap(), "vodimtenigranku");
    assert_eq!(normalize("https://x.com/vodimtenigranku").unwrap(), "vodimtenigranku");
    assert_eq!(normalize("https://x.com/vodimtenigranku/").unwrap(), "vodimtenigranku");
    assert_eq!(
        normalize("https://www.x.com/vodimtenigranku?s=21&t=abc#top").unwrap(),
        "vodimtenigranku"
    );
    assert_eq!(normalize("http://twitter.com/vodimtenigranku").unwrap(), "vodimtenigranku");
    assert_eq!(
        normalize("https://www.twitter.com/vodimtenigranku/").unwrap(),
        "vodimtenigranku"
    );
    assert_eq!(
        normalize("https://mobile.twitter.com/vodimtenigranku/").unwrap(),
        "vodimtenigranku"
    );
    assert_eq!(
        normalize("https://mobile.x.com/vodimtenigranku").unwrap(),
        "vodimtenigranku"
    );
    assert_eq!(normalize("x.com/vodimtenigranku").unwrap(), "vodimtenigranku");
    assert_eq!(normalize("HTTPS://X.com/VodimTenigranku").unwrap(), "VodimTenigranku");
    assert_eq!(normalize("44196397").unwrap(), "44196397");
    assert_eq!(normalize("https://x.com/44196397").unwrap(), "44196397");
    assert_eq!(normalize("123456789012345").unwrap(), "123456789012345");
    assert!(normalize("1234567890123456").unwrap_err().message.contains("用户名不符合"));
    assert_eq!(XHandles::user_id("  ").unwrap(), "");
    assert_eq!(XHandles::user_id("123456789012345678").unwrap(), "123456789012345678");
    assert!(XHandles::user_id("44196397a").unwrap_err().message.contains("用户 id 必须是数字"));
    assert!(XHandles::user_id("https://x.com/i/user/44196397").is_err());

    let rejected = |raw: &str, snippet: &str| {
        let error = normalize(raw).unwrap_err();
        assert!(error.message.contains(snippet), "{} => {}", raw, error.message);
    };
    rejected("https://x.com/home", "功能页");
    rejected("https://x.com/search?q=vodimtenigranku", "功能页");
    rejected("https://twitter.com/explore/", "功能页");
    rejected("https://x.com/vodimtenigranku/status/123456", "不是博主主页");
    rejected("https://x.com/i/status/123456", "不是博主主页");
    rejected("https://twitter.com/vodimtenigranku/media", "不是博主主页");
    rejected("https://x.com.evil.com/vodimtenigranku", "不是 X 主页链接");
    rejected("https://notx.com/vodimtenigranku", "不是 X 主页链接");
    rejected("https://twitter.com.attacker.net/vodimtenigranku", "不是 X 主页链接");
    rejected("https://x.com@evil.com/vodimtenigranku", "不是 X 主页链接");
    rejected("https://evil.example/x.com/vodimtenigranku", "不是 X 主页链接");
    rejected("https://user:secret@x.com/vodimtenigranku", "不是 X 主页链接");
    rejected("https://x.com:8443/vodimtenigranku", "不是 X 主页链接");
    rejected("https://x.com/this_name_is_too_long", "用户名不符合");
    rejected("@", "用户名不符合");
    rejected("not a name", "用户名不符合");
    rejected("   ", "请填写");
    let error = normalize("https://x.com/vodimtenigranku/status/99").unwrap_err();
    assert!(!error.message.contains("vodimtenigranku"));
}

#[test]
fn cookie_paste_parses_headers_netscape_json_and_chooses_saved_login() {
    let now = Utc.with_ymd_and_hms(2026, 11, 20, 0, 0, 0).unwrap().timestamp_millis();
    let parsed = XCookiePaste::parse(
        "guest_id=guest-secret; auth_token=token%2Dvalue; ct0=\"ct0-value\"; personalization_id=other",
        now,
    )
    .unwrap();
    assert_eq!(parsed.session.auth_token, "token-value");
    assert_eq!(parsed.session.ct0, "ct0-value");
    assert_eq!(parsed.expires_at_millis, None);
    assert_eq!(parsed.session.cookie_header(), "auth_token=token-value; ct0=ct0-value");
    assert!(!parsed.session.cookie_header().contains("guest-secret"));

    let netscape = "# Netscape HTTP Cookie File\n#HttpOnly_.x.com\tTRUE\t/\tTRUE\t0\tguest_id\tguest-secret\n.x.com\tTRUE\t/\tTRUE\t1893456000\tauth_token\ttoken-value\n.x.com\tTRUE\t/\tTRUE\t2000000000\tct0\tct0-value";
    let from_file = XCookiePaste::parse(netscape, now).unwrap();
    assert_eq!(from_file.session.auth_token, "token-value");
    assert_eq!(from_file.session.ct0, "ct0-value");
    assert_eq!(from_file.expires_at_millis, Some(1_893_456_000_000));
    assert!(!from_file.session.cookie_header().contains("guest-secret"));

    let as_array = XCookiePaste::parse(
        r#"[{"name":"guest_id","value":"guest-secret"},{"name":"auth_token","value":"token-value","expirationDate":1893456000},{"name":"ct0","value":"ct0-value"}]"#,
        now,
    )
    .unwrap();
    assert_eq!(as_array.session.auth_token, "token-value");
    assert_eq!(as_array.expires_at_millis, Some(1_893_456_000_000));

    let as_map = XCookiePaste::parse(
        r#"{"auth_token":"token-value","ct0":"ct0-value","guest_id":"guest-secret"}"#,
        now,
    )
    .unwrap();
    assert_eq!(as_map.session.ct0, "ct0-value");
    assert_eq!(as_map.expires_at_millis, None);
    assert!(!as_map.session.cookie_header().contains("guest-secret"));

    let error_text = |text: &str| XCookiePaste::parse(text, now).unwrap_err().message;
    let missing_token = error_text("ct0=ct0-value; guest_id=guest-secret");
    assert!(missing_token.contains("auth_token"));
    assert!(!missing_token.contains("ct0-value"));
    assert!(!missing_token.contains("guest-secret"));
    let missing_ct0 = error_text("auth_token=token-value");
    assert!(missing_ct0.contains("ct0"));
    assert!(!missing_ct0.contains("token-value"));
    let expired = error_text(
        ".x.com\tTRUE\t/\tTRUE\t1\tauth_token\ttoken-value\n.x.com\tTRUE\t/\tTRUE\t0\tct0\tct0-value",
    );
    assert!(expired.contains("过期"));
    assert!(!expired.contains("token-value"));
    let broken = error_text("{");
    assert!(broken.contains("JSON"));

    let saved = XSession::new("saved-token", "saved-ct0");
    let reused = XCookiePaste::choose("", "", "", Some(&saved), true, now).unwrap();
    assert_eq!(reused.session, saved);
    assert!(!reused.save);
    let pasted = XCookiePaste::choose(
        "auth_token=token-value; ct0=ct0-value",
        "",
        "",
        Some(&saved),
        true,
        now,
    )
    .unwrap();
    assert_eq!(pasted.session.auth_token, "token-value");
    assert!(pasted.save);
    assert_eq!(pasted.expires_at_millis, None);
    let not_remembered = XCookiePaste::choose("", "token-value", "ct0-value", Some(&saved), false, now)
        .unwrap();
    assert_eq!(not_remembered.session.auth_token, "token-value");
    assert!(!not_remembered.save);
    let blob_in_fallback = XCookiePaste::choose(
        "",
        "auth_token=token-value; ct0=ct0-value; guest_id=guest-secret",
        "",
        None,
        true,
        now,
    )
    .unwrap();
    assert_eq!(blob_in_fallback.session.ct0, "ct0-value");
    assert!(!blob_in_fallback.session.cookie_header().contains("guest-secret"));
    assert!(XCookiePaste::choose("", "", "", None, true, now).is_err());
    let half = XCookiePaste::choose("", "only-token", "", Some(&saved), true, now).unwrap_err();
    assert!(!half.message.contains("only-token"));
    assert!(login_still_valid(None, now));
    assert!(login_still_valid(Some(0), now));
    assert!(login_still_valid(Some(now + 1000), now));
    assert!(!login_still_valid(Some(now), now));
}

#[test]
fn user_tweets_and_tweet_result_by_rest_id_handle_quotes_external_links_and_retweets() {
    let fixture: serde_json::Value =
        serde_json::from_str(include_str!("fixtures/media_page.json")).unwrap();
    let media: XTimelinePage = parse_user_media(&fixture);
    assert_eq!(media.cursor.as_deref(), Some("cursor-1"));
    assert_eq!(media.posts.len(), 6);
    let tweets: XTimelinePage = parse_user_tweets(&fixture);
    assert_eq!(tweets.posts.len(), media.posts.len());

    // TweetWithVisibilityResults 包装
    let wrapped = json!({
        "data": {"tweetResult": {"result": {
            "__typename": "TweetWithVisibilityResults",
            "tweet": {
                "__typename": "Tweet",
                "rest_id": "200",
                "legacy": {
                    "full_text": "wrapped",
                    "created_at": "Sun Feb 01 04:00:00 +0000 2026",
                    "extended_entities": {"media": [{
                        "type": "video", "id_str": "m1",
                        "original_info": {"width": 640, "height": 360},
                        "video_info": {"duration_millis": 2500, "variants": [
                            {"bitrate": 100, "content_type": "video/mp4", "url": "https://video.twimg.com/w.mp4"}
                        ]}
                    }]}
                }
            }
        }}}
    });
    let post = parse_tweet_result_by_rest_id(&wrapped).unwrap();
    assert_eq!(post.id, "200");
    assert_eq!(post.caption, "wrapped");
    assert_eq!(post.videos.len(), 1);
    assert_eq!(post.videos[0].duration_ms, 2500);

    // 引用推文不把自己的视频当成自己的
    let quoted = json!({
        "data": {"tweetResult": {"result": {
            "__typename": "Tweet",
            "rest_id": "201",
            "legacy": {"full_text": "quote only", "created_at": "Sun Feb 01 04:00:00 +0000 2026"},
            "quoted_status_result": {"result": {
                "__typename": "Tweet",
                "rest_id": "199",
                "legacy": {
                    "full_text": "quoted",
                    "extended_entities": {"media": [{
                        "type": "video", "id_str": "q1",
                        "video_info": {"duration_millis": 1000, "variants": [
                            {"content_type": "video/mp4", "url": "https://video.twimg.com/q.mp4"}
                        ]}
                    }]}
                }
            }}
        }}}
    });
    let post = parse_tweet_result_by_rest_id(&quoted).unwrap();
    assert_eq!(post.id, "201");
    assert!(post.videos.is_empty());

    // 外链推文：仅保留外链，自身无附件 → 不会凭空产出视频
    let external = json!({
        "data": {"tweetResult": {"result": {
            "__typename": "Tweet",
            "rest_id": "202",
            "legacy": {
                "full_text": "看这个 https://t.co/abc",
                "created_at": "Sun Feb 01 04:00:00 +0000 2026",
                "entities": {"urls": [{"url": "https://t.co/abc", "expanded_url": "https://video.example/watch/9"}], "hashtags": []}
            }
        }}}
    });
    let post = parse_tweet_result_by_rest_id(&external).unwrap();
    assert_eq!(post.external_urls, vec!["https://video.example/watch/9"]);
    assert!(post.videos.is_empty());

    // 转发包装：自身无视频时取被转推原帖的视频
    let retweeted = json!({
        "data": {"tweetResult": {"result": {
            "__typename": "Tweet",
            "rest_id": "203",
            "legacy": {
                "full_text": "RT",
                "created_at": "Sun Feb 01 04:00:00 +0000 2026",
                "retweeted_status_id_str": "150",
                "retweeted_status_result": {"result": {
                    "__typename": "Tweet",
                    "rest_id": "150",
                    "legacy": {
                        "full_text": "original",
                        "extended_entities": {"media": [{
                            "type": "video", "id_str": "rt1",
                            "original_info": {"width": 1280, "height": 720},
                            "video_info": {"duration_millis": 3000, "variants": [
                                {"bitrate": 2000, "content_type": "video/mp4", "url": "https://video.twimg.com/rt.mp4"}
                            ]}
                        }]}
                    }
                }}
            }
        }}}
    });
    let post = parse_tweet_result_by_rest_id(&retweeted).unwrap();
    assert!(post.is_retweet);
    assert_eq!(post.videos.len(), 1);
    assert_eq!(post.videos[0].media_key, "rt1");

    // 自己带视频时不被转发对象覆盖
}

#[test]
fn shares_another_source_and_catalog_validation() {
    let fixture: serde_json::Value =
        serde_json::from_str(include_str!("fixtures/media_page.json")).unwrap();
    let page = XTimeline::page(&fixture);
    let shared = page.posts.iter().find(|post| post.id == "1880000000000000009").unwrap();
    assert_eq!(shared.videos[0].source_user_id, "999");

    let draft = hv_xcollect::XCatalogWriter::build(
        &page.posts,
        "DemoUser",
        "111",
        Utc.with_ymd_and_hms(2026, 11, 20, 0, 0, 0).unwrap(),
        false,
        false,
        false,
        400,
    );
    assert_eq!(draft.skipped_foreign, 1);
    let catalog = Catalog::parse_json(&draft.json).unwrap();
    catalog.validate().unwrap();
    assert!(draft.markdown.contains("账号：@DemoUser"));
    assert!(draft.markdown.contains("收集时间（上海）：2026-11-20 08:00:00"));
}

#[test]
fn user_profile_parses_protected_and_normal() {
    let user = json!({"data":{"user":{"result":{"__typename":"User","rest_id":"1","core":{"screen_name":"@Demo"},"privacy":{"protected":true}}}}});
    let profile = XTimeline::user(&user).unwrap();
    assert_eq!(profile.screen_name, "Demo");
    assert!(profile.protected_account);
    let unavailable = json!({"data":{"user":{"result":{"__typename":"UserUnavailable"}}}});
    assert!(XTimeline::user(&unavailable).is_none());
    assert!(XTimeline::user(&json!({})).is_none());
}
