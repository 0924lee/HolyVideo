use hv_model::Catalog;
use hv_telegram::{
    TelegramAuth, TelegramCatalog, TelegramExportGuard, TelegramFileSnapshot, TelegramFlood,
    TelegramHistory, TelegramImport, TelegramLinks, TelegramPhase, TelegramPlayback, TelegramRead,
    TelegramRef, TelegramSlot, TelegramTime, TelegramVideoMessage,
};

fn video(chat_id: i64, message_id: i64, date_unix: i64) -> TelegramVideoMessage {
    TelegramVideoMessage {
        chat_id,
        message_id,
        date_unix,
        caption: format!("caption-{}", message_id),
        width: 1920,
        height: 1080,
        duration_sec: 12,
        mime: "video/mp4".into(),
        album_id: 0,
        protected_content: false,
        username: "demochan".into(),
    }
}

#[test]
fn links_parse_public_private_invite_and_ids() {
    let public = TelegramLinks::parse_target("https://t.me/demochan/123").unwrap();
    assert_eq!(public.username, "demochan");
    assert!(!public.needs_explicit_join());
    assert_eq!(
        TelegramLinks::parse_target("https://t.me/demochan").unwrap().username,
        "demochan"
    );
    assert_eq!(
        TelegramLinks::parse_target("@demochan").unwrap().username,
        "demochan"
    );
    let private = TelegramLinks::parse_target("https://t.me/c/123456/77").unwrap();
    assert_eq!(private.chat_id, -(1_000_000_000_000 + 123456));
    let numeric = TelegramLinks::parse_target("-1001234567890").unwrap();
    assert_eq!(numeric.chat_id, -1001234567890);
    let invite = TelegramLinks::parse_target("https://t.me/+AbC_123").unwrap();
    assert_eq!(invite.invite, "AbC_123");
    assert!(invite.needs_explicit_join());
    assert_eq!(TelegramLinks::parse_target("https://t.me/joinchat/AbC_123").unwrap().invite, "AbC_123");
    assert!(TelegramLinks::parse_target("").is_none());
    assert!(TelegramLinks::parse_target("abc").is_none());

    assert_eq!(
        TelegramLinks::watch("demochan", 1, 123),
        "https://t.me/demochan/123"
    );
    assert_eq!(
        TelegramLinks::watch("", -(1_000_000_000_000 + 55), 123),
        "https://t.me/c/55/123"
    );
    assert_eq!(
        TelegramLinks::watch("", -123, 9),
        "https://t.me/c/123/9"
    );
    assert_eq!(TelegramLinks::account_label("@demochan", "Title", 1), "@demochan");
    assert_eq!(TelegramLinks::account_label("", "Title", 1), "Title");
    assert_eq!(TelegramLinks::account_label("", "", 42), "42");
    assert_eq!(TelegramRef::media_key(-100, 5), "-100:5");
    assert_eq!(TelegramRef::post_id(-100, 5), "-100_5");
    assert_eq!(TelegramRef::parse_media_key("-100:5"), Some((-100, 5)));
    assert_eq!(TelegramRef::parse_media_key("-100:0"), None);
    assert_eq!(TelegramRef::parse_media_key("bad"), None);
    assert_eq!(TelegramTime::shanghai(1_769_918_400), "2026-02-01 12:00");
    assert_eq!(TelegramTime::shanghai(0), "");
}

#[test]
fn flood_auth_phases_and_read_rules() {
    assert_eq!(TelegramFlood::seconds(420, "FLOOD_WAIT_15"), Some(15));
    assert_eq!(TelegramFlood::seconds(429, "retry after 7"), Some(7));
    assert_eq!(TelegramFlood::seconds(400, "BAD"), None);
    assert!(TelegramFlood::can_wait(1));
    assert!(TelegramFlood::can_wait(20));
    assert!(!TelegramFlood::can_wait(0));
    assert!(!TelegramFlood::can_wait(21));

    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitTdlibParameters"),
        Some(TelegramPhase::Connecting)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitPhoneNumber"),
        Some(TelegramPhase::NeedPhone)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitCode"),
        Some(TelegramPhase::NeedCode)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitEmailAddress"),
        Some(TelegramPhase::NeedEmail)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitEmailCode"),
        Some(TelegramPhase::NeedEmailCode)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitPassword"),
        Some(TelegramPhase::NeedPassword)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitOtherDeviceConfirmation"),
        Some(TelegramPhase::NeedOtherDevice)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitRegistration"),
        Some(TelegramPhase::NeedRegistration)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateWaitPremiumPurchase"),
        Some(TelegramPhase::NeedPremium)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateReady"),
        Some(TelegramPhase::Ready)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateLoggingOut"),
        Some(TelegramPhase::LoggingOut)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateClosing"),
        Some(TelegramPhase::LoggingOut)
    );
    assert_eq!(
        TelegramAuth::phase("authorizationStateClosed"),
        Some(TelegramPhase::Closed)
    );
    assert_eq!(TelegramAuth::phase("unknown"), None);

    assert!(!TelegramRead::requests_allowed(true, false));
    assert!(TelegramRead::requests_allowed(false, true));
    assert!(TelegramRead::missing_message(404, ""));
    assert!(TelegramRead::missing_message(400, "MESSAGE_NOT_FOUND"));
    assert!(!TelegramRead::missing_message(400, "OTHER"));
    assert!(TelegramRead::session_not_ready(401, ""));
    assert!(TelegramRead::session_not_ready(400, "UNAUTHORIZED"));
    assert!(!TelegramRead::session_not_ready(400, "OTHER"));
}

#[test]
fn history_next_from_dedupe_and_protected() {
    assert_eq!(TelegramHistory::next_from(10, 0, 5), None);
    assert_eq!(TelegramHistory::next_from(10, 10, 5), None);
    assert_eq!(TelegramHistory::next_from(10, 5, 0), None);
    assert_eq!(TelegramHistory::next_from(10, 5, 3), Some(5));
    let existing = vec![video(1, 10, 100)];
    let mut page = vec![video(1, 10, 100), video(1, 11, 101), video(1, 0, 1)];
    let mut blocked = video(1, 12, 102);
    blocked.protected_content = true;
    page.push(blocked);
    let (kept, blocked) = TelegramHistory::accept(&existing, &page);
    assert_eq!(kept.len(), 2);
    assert_eq!(blocked, 1);
    assert_eq!(kept[1].message_id, 11);
}

#[test]
fn playback_windows_priorities_and_snapshots() {
    assert_eq!(TelegramPlayback::stream_url(9), "holyvideo-tg://9");
    assert_eq!(TelegramPlayback::file_id_of_stream("holyvideo-tg://9/x"), Some(9));
    assert_eq!(TelegramPlayback::file_id_of_stream("holyvideo-tg://0"), None);
    assert_eq!(TelegramPlayback::file_id_of_stream("https://x"), None);
    assert!(TelegramPlayback::is_stream_url("holyvideo-tg://9"));
    assert_eq!(
        TelegramPlayback::local_playback_url("/data/a.mp4").as_deref(),
        Some("/data/a.mp4")
    );
    assert_eq!(
        TelegramPlayback::local_playback_url("file:///a.mp4").as_deref(),
        Some("file:///a.mp4")
    );
    assert_eq!(TelegramPlayback::local_playback_url("http://x"), None);

    assert_eq!(TelegramPlayback::priority(TelegramSlot::Current, false), 32);
    assert_eq!(TelegramPlayback::priority(TelegramSlot::Current, true), 12);
    assert_eq!(TelegramPlayback::priority(TelegramSlot::Next, false), 30);
    assert_eq!(TelegramPlayback::priority(TelegramSlot::Next, true), 32);
    assert_eq!(TelegramPlayback::priority(TelegramSlot::Previous, false), 27);
    assert_eq!(TelegramPlayback::priority(TelegramSlot::Ahead, true), 28);
    assert_eq!(
        TelegramPlayback::slot_priority(TelegramSlot::Next, false, true),
        TelegramPlayback::GRID_SIDE_PRIORITY
    );
    assert_eq!(
        TelegramPlayback::slot_priority(TelegramSlot::Current, false, true),
        32
    );
    assert_eq!(TelegramPlayback::grid_hold_limit(1, 2, false), 0);
    assert_eq!(TelegramPlayback::grid_hold_limit(10_000_000, 10_000_000, true), 0);
    assert_eq!(TelegramPlayback::grid_hold_limit(100, 1000, true), 0);
    assert_eq!(
        TelegramPlayback::grid_hold_limit(10_000_000, 100_000_000, true),
        10_000_000 + 2 * 1024 * 1024
    );
    assert!(!TelegramPlayback::should_yield(100, 1000, true));
    assert!(!TelegramPlayback::should_yield(1000, 1000, false));
    assert!(TelegramPlayback::should_yield(9_000_000, 0, false));
    assert!(TelegramPlayback::neighbor_warmed(0, 0, true));
    assert!(TelegramPlayback::neighbor_warmed(1_048_576, 0, false));
    assert!(!TelegramPlayback::neighbor_warmed(100, 0, false));
    assert!(TelegramPlayback::keep_current_playback(true, true, false, false));
    assert!(!TelegramPlayback::keep_current_playback(true, true, false, true));
    assert_eq!(TelegramPlayback::download_limit(TelegramSlot::Current, 999), 0);
    assert_eq!(TelegramPlayback::neighbor_limit(100), 100);
    assert_eq!(TelegramPlayback::neighbor_limit(0), 8 * 1024 * 1024);
    assert_eq!(TelegramPlayback::start_prefix(0), 256 * 1024);
    assert_eq!(TelegramPlayback::start_prefix(100), 100);

    let snapshot = TelegramFileSnapshot {
        file_id: 0,
        path: "/tmp/part".into(),
        download_offset: 0,
        prefix: 300_000,
        expected: 1_000_000,
        complete: false,
    };
    assert!(TelegramPlayback::can_start(&snapshot, true));
    assert!(!TelegramPlayback::can_start(&snapshot, false));
    let blank_path = TelegramFileSnapshot {
        path: String::new(),
        ..snapshot.clone()
    };
    assert!(!TelegramPlayback::can_start(&blank_path, true));
    assert!(!TelegramPlayback::can_start(&TelegramFileSnapshot::default(), true));
    assert!(TelegramPlayback::can_start(
        &TelegramFileSnapshot {
            path: "/a".into(),
            complete: true,
            ..Default::default()
        },
        false
    ));
    let complete = TelegramFileSnapshot {
        file_id: 5,
        download_offset: 1000,
        prefix: 500,
        complete: true,
        ..Default::default()
    };
    assert_eq!(TelegramPlayback::known_length(&complete), 1500);
    assert_eq!(TelegramPlayback::readable_bytes(&complete, 1200), 300);
    assert_eq!(TelegramPlayback::readable_bytes(&complete, 900), 0);
    assert!(TelegramPlayback::is_exhausted(&complete, 1500));
    assert!(!TelegramPlayback::is_exhausted(&complete, 1499));
    assert_eq!(TelegramPlayback::buffer_label(50, 100, false), "正在缓冲 50%");
    assert_eq!(TelegramPlayback::buffer_label(50, 0, true), "正在缓冲完再播");
    assert_eq!(TelegramPlayback::buffer_label(100, 100, false), "正在缓冲 99%");
    assert_eq!(TelegramPlayback::neighbor_indexes(5, 2), vec![1, 3, 4]);
    assert_eq!(TelegramPlayback::neighbor_indexes(5, 0), vec![1, 2]);
    assert_eq!(TelegramPlayback::preview_rows(10, 4, 6, 2), vec![2, 3, 4, 5, 6, 7, 8]);
    assert!(TelegramPlayback::preview_rows(0, 0, 0, 2).is_empty());
    assert_eq!(
        TelegramPlayback::preview_source("https://x/a.jpg", Some("/cache")).as_deref(),
        Some("https://x/a.jpg")
    );
    assert_eq!(
        TelegramPlayback::preview_source("tg://abc", Some("/cache")).as_deref(),
        Some("/cache")
    );
    assert_eq!(TelegramPlayback::seek_after_buffer(-5), 0);
}

#[test]
fn import_rules_and_catalog_document() {
    assert_eq!(TelegramImport::next_cursor(0, 100), Some(100));
    assert_eq!(TelegramImport::next_cursor(100, 100), None);
    assert_eq!(TelegramImport::next_cursor(0, 0), None);
    assert!(TelegramImport::allow_flood(20, 40));
    assert!(!TelegramImport::allow_flood(21, 0));
    assert!(!TelegramImport::allow_flood(20, 41));
    assert!(TelegramImport::history_fallback(0));
    assert!(!TelegramImport::history_fallback(1));
    assert_eq!(TelegramImport::reading(0), "正在读取");
    assert_eq!(TelegramImport::reading(3), "正在读取，已有 3 条");
    assert_eq!(TelegramImport::counted(3), "已有 3 条");
    assert_eq!(TelegramImport::flood(7), "Telegram 要求等待 7 秒");
    assert!(TelegramImport::open_timeout().contains("打开频道超时"));
    assert!(TelegramImport::page_timeout(3).contains("已有 3 条"));
    assert!(TelegramImport::flood_stop(4).contains("停在 4 条"));

    let videos = vec![video(-100, 1, 1000), video(-100, 2, 2000)];
    let json = TelegramCatalog::document("频道", "demochan", -100, &videos);
    assert!(!TelegramExportGuard::leaks(&json).contains(&"\"api_hash\"".to_string()));
    assert!(TelegramExportGuard::keeps_reference(&json, -100, 2));
    assert!(TelegramExportGuard::keeps_reference(&json, -100, 1));
    assert!(!json.contains("best_mp4_url"));
    let parsed = Catalog::parse_json(&json).unwrap();
    assert_eq!(parsed.meta.source, "telegram");
    assert_eq!(parsed.meta.name, "频道");
    assert_eq!(parsed.posts.len(), 2);
    assert_eq!(parsed.posts[0].post_id, "-100_2");
    assert_eq!(parsed.posts[0].account, "demochan");
    assert_eq!(parsed.posts[0].created_at_shanghai, "1970-01-01 08:33");
    let parsed_video = &parsed.posts[0].videos[0];
    assert_eq!(parsed_video.media_type, "telegram");
    assert_eq!(parsed_video.media_key, "-100:2");
    assert_eq!(parsed_video.mp4_url, "");
    assert!(parsed.build_clips().clips.iter().all(|clip| clip.playable()));
    assert_eq!(TelegramCatalog::cover_media_key(&videos), "-100:2");
    assert_eq!(TelegramCatalog::refresh_target("demochan", -100), "@demochan");
    assert_eq!(TelegramCatalog::refresh_target("", -100), "-100");
    assert!(TelegramCatalog::summarize("频道", 2, 0, true).contains("已读完 2 条"));
    assert!(TelegramCatalog::summarize("频道", 2, 1, false).contains("内容保护"));
    assert!(TelegramExportGuard::leaks("{\"api_hash\":\"x\"}").contains(&"\"api_hash\"".to_string()));
    assert!(!TelegramExportGuard::keeps_reference(&format!("{} best_mp4_url", json), -100, 2));
}
