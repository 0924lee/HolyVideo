use std::fs;

use hv_model::{
    CatalogRecord, ClipRecord, Favorite, History, PlayableRecord, PluginSource,
};
use hv_storage::schema::{MIGRATIONS, SCHEMA_VERSION, V1_BASE_SQL};
use hv_storage::Database;
use rusqlite::Connection;

fn catalog(id: &str, name: &str, order: i32) -> CatalogRecord {
    CatalogRecord {
        id: id.into(),
        name: name.into(),
        source_kind: "imported".into(),
        file_name: format!("{}.json", name),
        stored_path: "/data/catalog".into(),
        imported_at: 1000 + order as i64,
        clip_count: 1,
        playable_count: 1,
        custom_name: String::new(),
        source_platform: "x".into(),
        source_accounts: "DemoUser".into(),
        refreshed_at: 2000,
        cover_url: "https://pbs.twimg.com/a.jpg".into(),
        list_order: order,
    }
}

fn clip(catalog_id: &str, item_key: &str, sort_index: i32) -> ClipRecord {
    ClipRecord {
        catalog_id: catalog_id.into(),
        item_key: item_key.into(),
        post_id: "p1".into(),
        media_key: "m1".into(),
        account: "DemoUser".into(),
        post_url: "https://x.com/DemoUser/status/p1".into(),
        caption: "caption".into(),
        created_at_shanghai: "2026-02-01 12:00:00".into(),
        created_at_epoch_ms: 1_769_918_400_000,
        possibly_sensitive: true,
        media_type: "video".into(),
        duration_ms: 15_000,
        duration_label: "0:15".into(),
        width: 1920,
        height: 1080,
        preview_image_url: "https://pbs.twimg.com/a.jpg".into(),
        mp4_url: "https://video.twimg.com/a.mp4".into(),
        bit_rate: 1_200_000,
        sort_index,
        variants_json: "[]".into(),
    }
}

#[test]
fn fresh_database_migrates_to_latest_and_settings_work() {
    let db = Database::open_in_memory().unwrap();
    assert_eq!(db.schema_version().unwrap(), SCHEMA_VERSION);
    assert_eq!(db.get_setting("missing").unwrap(), None);
    db.set_setting("player_loop", "true").unwrap();
    db.set_setting("player_loop", "false").unwrap();
    assert_eq!(db.get_setting("player_loop").unwrap().as_deref(), Some("false"));
    db.set_setting_json("selection", &serde_json::json!({"catalogId": "c1", "muted": true}))
        .unwrap();
    let selection: Option<serde_json::Value> = db.get_setting_json("selection").unwrap();
    assert_eq!(selection.unwrap()["muted"], true);
    assert_eq!(db.all_settings().unwrap().len(), 2);
    assert!(db.delete_setting("player_loop").unwrap());
    assert!(!db.delete_setting("player_loop").unwrap());
    assert!(db.set_setting("  ", "x").is_err());
}

#[test]
fn catalogs_clips_playables_crud() {
    let db = Database::open_in_memory().unwrap();
    db.upsert_catalog(&catalog("c2", "第二", 1)).unwrap();
    db.upsert_catalog(&catalog("c1", "第一", 0)).unwrap();
    let mut updated = catalog("c1", "第一", 0);
    updated.custom_name = "自定义".into();
    db.upsert_catalog(&updated).unwrap();
    let all = db.catalogs().unwrap();
    assert_eq!(all.iter().map(|c| c.id.as_str()).collect::<Vec<_>>(), vec!["c1", "c2"]);
    assert_eq!(all[0].display_title(), "自定义");
    assert_eq!(db.catalog_by_name("第二").unwrap().unwrap().id, "c2");
    assert_eq!(db.catalog("missing").unwrap(), None);

    assert_eq!(db.upsert_clips(&[clip("c1", "p1#m1", 0), clip("c1", "p1#m2", 1)]).unwrap(), 2);
    let clips = db.clips_for_catalog("c1").unwrap();
    assert_eq!(clips.len(), 2);
    assert_eq!(clips[0].item_key, "p1#m1");
    assert!(clips[0].possibly_sensitive);
    assert_eq!(db.all_clips().unwrap().len(), 2);
    assert_eq!(db.clip_accounts("").unwrap(), vec!["DemoUser".to_string()]);
    assert_eq!(db.count_clips_for_post("p1").unwrap(), 2);
    let mut unresolved = clip("c1", "p1#unresolved", 2);
    unresolved.mp4_url.clear();
    db.upsert_clips(&[unresolved]).unwrap();
    assert_eq!(db.unresolved_clips().unwrap().len(), 1);
    assert_eq!(db.delete_unresolved_clips("c1", "p1").unwrap(), 1);
    assert_eq!(db.delete_clips_for_catalog("c1").unwrap(), 2);
    assert!(db.clips_for_catalog("c1").unwrap().is_empty());

    let playable = PlayableRecord {
        post_id: "p1".into(),
        media_key: "m1".into(),
        account: "DemoUser".into(),
        post_url: "https://x.com/DemoUser/status/p1".into(),
        caption: "caption".into(),
        created_at_shanghai: "2026-02-01 12:00:00".into(),
        possibly_sensitive: false,
        media_type: "video".into(),
        duration_ms: 1000,
        duration_label: "0:01".into(),
        width: 640,
        height: 360,
        preview_image_url: String::new(),
        mp4_url: "https://video.twimg.com/p.mp4".into(),
        bit_rate: 500,
        updated_at: 5,
        variants_json: "[]".into(),
    };
    db.upsert_playables(&[playable.clone()]).unwrap();
    assert_eq!(db.all_playables().unwrap().len(), 1);
    assert_eq!(db.playables_for_post("p1").unwrap().len(), 1);
    db.delete_playables_for_post("p1").unwrap();
    assert!(db.all_playables().unwrap().is_empty());

    assert!(db.delete_catalog("c2").unwrap());
    assert!(!db.delete_catalog("c2").unwrap());
    db.upsert_catalog(&CatalogRecord {
        id: "bundled".into(),
        source_kind: "bundled".into(),
        ..Default::default()
    })
    .unwrap();
    assert_eq!(db.delete_bundled_catalogs().unwrap(), 1);
}

#[test]
fn favorites_history_plugin_sources_and_storage_crud() {
    let db = Database::open_in_memory().unwrap();

    let fav = Favorite {
        site_key: "site".into(),
        drama_id: "d1".into(),
        title: "标题".into(),
        cover_url: "https://cover.example/a.jpg".into(),
        rating: "9.0".into(),
        category_tag: "tag".into(),
        total_episodes: 12,
        finished: 1,
        stream: "line".into(),
        created_at: 10,
    };
    db.upsert_favorite(&fav).unwrap();
    assert_eq!(db.favorite("site", "d1").unwrap().unwrap(), fav);
    assert_eq!(db.favorites().unwrap().len(), 1);
    assert!(db.delete_favorite("site", "d1").unwrap());
    assert!(db.favorite("site", "d1").unwrap().is_none());

    let history = History {
        site_key: "site".into(),
        drama_id: "d1".into(),
        title: "标题".into(),
        cover_url: "https://cover.example/a.jpg".into(),
        episode_index: 2,
        episode_title: "第3集".into(),
        line_index: 0,
        line_name: "线路".into(),
        total_episodes: 12,
        position_ms: 1234,
        duration_ms: 6000,
        last_watched_at: 30,
        stream: "line".into(),
        score: "8".into(),
        category_tag: "tag".into(),
        finished: 0,
    };
    db.upsert_history(&history).unwrap();
    assert_eq!(db.history_item("site", "d1").unwrap().unwrap(), history);
    assert_eq!(db.history().unwrap().len(), 1);
    db.upsert_history(&History {
        position_ms: 2000,
        last_watched_at: 40,
        ..history.clone()
    })
    .unwrap();
    assert_eq!(db.history_item("site", "d1").unwrap().unwrap().position_ms, 2000);
    assert!(db.delete_history("site", "d1").unwrap());
    assert!(db.history().unwrap().is_empty());
    db.upsert_history(&history).unwrap();
    assert_eq!(db.clear_history().unwrap(), 1);

    let source = PluginSource {
        catalog_id: "plugin.demo".into(),
        manifest_id: "com.example.demo".into(),
        version: "1.0.0".into(),
        api_version: "1".into(),
        capabilities: "{\"home\":true}".into(),
        origins: "https://example.com".into(),
        media_origins: "https://cdn.example".into(),
        publish_origins: "https://example.com".into(),
        update_urls: "".into(),
        installed_at: 100,
        source_url: "https://example.com/plugin.json".into(),
        previous_version: "".into(),
        active_origin: "https://example.com".into(),
        cover_algorithm: "".into(),
        cover_key: "".into(),
        cover_iv: "".into(),
    };
    db.upsert_plugin_source(&source).unwrap();
    assert_eq!(db.plugin_source("plugin.demo").unwrap().unwrap(), source);
    assert_eq!(db.plugin_sources().unwrap().len(), 1);
    db.set_plugin_storage("plugin.demo", "key", "value").unwrap();
    assert_eq!(
        db.plugin_storage("plugin.demo", "key").unwrap().as_deref(),
        Some("value")
    );
    assert_eq!(db.plugin_storage_all("plugin.demo").unwrap().len(), 1);
    assert!(db.delete_plugin_storage_key("plugin.demo", "key").unwrap());
    assert!(db.plugin_storage("plugin.demo", "key").unwrap().is_none());
    assert!(db.delete_plugin_source("plugin.demo").unwrap());
    assert!(db.plugin_sources().unwrap().is_empty());
}

#[test]
fn migrates_legacy_v1_file_and_backfills_cover_and_list_order() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("legacy.db");
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(V1_BASE_SQL).unwrap();
        conn.pragma_update(None, "user_version", 1).unwrap();
        conn.execute(
            "INSERT INTO catalogs (id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount) VALUES ('old', '旧目录', 'imported', 'old.json', '/tmp', 500, 1, 1)",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO clips (catalogId, itemKey, postId, mediaKey, account, postUrl, caption, createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, sortIndex) VALUES ('old', 'p1#m1', 'p1', 'm1', 'a', 'u', 'c', 't', 1, 0, 'video', 1000, '0:01', 640, 360, 'https://pbs.twimg.com/preview.jpg', 'https://v.example/a.mp4', 100, 0)",
            [],
        )
        .unwrap();
    }
    let db = Database::open(&path).unwrap();
    assert_eq!(db.schema_version().unwrap(), SCHEMA_VERSION);
    let catalog = db.catalog("old").unwrap().unwrap();
    assert_eq!(catalog.cover_url, "https://pbs.twimg.com/preview.jpg");
    assert_eq!(catalog.custom_name, "");
    assert_eq!(catalog.source_platform, "");
    assert_eq!(catalog.list_order, 0);
    let clips = db.clips_for_catalog("old").unwrap();
    assert_eq!(clips[0].variants_json, "");
    db.set_setting("k", "v").unwrap();
    assert_eq!(db.get_setting("k").unwrap().as_deref(), Some("v"));
}

#[test]
fn migration_five_to_six_uses_telegram_media_key_for_cover() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("v5.db");
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(V1_BASE_SQL).unwrap();
        for sql in &MIGRATIONS[..4] {
            conn.execute_batch(sql).unwrap();
        }
        conn.pragma_update(None, "user_version", 5).unwrap();
        conn.execute(
            "INSERT INTO catalogs (id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount, customName, sourcePlatform, sourceAccounts, refreshedAt, coverUrl) VALUES ('tg', '频道', 'imported', 'tg.json', '/tmp', 500, 1, 1, '', 'telegram', '@chan', 0, '')",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO clips (catalogId, itemKey, postId, mediaKey, account, postUrl, caption, createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, sortIndex, variantsJson) VALUES ('tg', 'p1#m1', 'p1', ' 123:45 ', 'a', 'u', 'c', 't', 1, 0, 'telegram', 1000, '0:01', 640, 360, '', '', 100, 0, '')",
            [],
        )
        .unwrap();
    }
    let db = Database::open(&path).unwrap();
    let catalog = db.catalog("tg").unwrap().unwrap();
    assert_eq!(catalog.cover_url, "tg:123:45");
    assert_eq!(db.schema_version().unwrap(), SCHEMA_VERSION);
}

#[test]
fn opening_newer_schema_fails_cleanly() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("future.db");
    {
        let conn = Connection::open(&path).unwrap();
        conn.execute_batch(V1_BASE_SQL).unwrap();
        conn.pragma_update(None, "user_version", 99).unwrap();
    }
    let error = Database::open(&path).err().expect("newer schema must fail");
    assert!(error.to_string().contains("99"));
    let _ = fs::remove_file(path);
}
