use std::collections::HashMap;

use hv_model::{directly_playable, Catalog};
use hv_pikpak::{
    PikPakCatalog, PikPakFolder, PikPakFolderPages, PikPakLinks, PikPakNode, PikPakPageBatch,
    PikPakPages, PikPakPlayback, PikPakProgress, PikPakQualities, PikPakQuality, PikPakRef,
    PikPakSecrets, PikPakShareLink, PikPakTier, PikPakVariantDraft, PikPakWalk, PikPakWalkLimits,
    PikPakWalkStop,
};

fn video(name: &str) -> PikPakNode {
    PikPakNode {
        id: format!("id-{}", name),
        name: format!("{}.mp4", name),
        folder: false,
        mime: "video/mp4".to_string(),
        hash: format!("hash-{}", name),
        variants: vec![PikPakVariantDraft::original("原文件", 0, 0)],
        ..Default::default()
    }
}

#[test]
fn catalog_keeps_identity_and_drops_secrets() {
    let json = PikPakCatalog::document(
        "片子",
        "user-sub",
        "folder-1",
        "片子",
        &[PikPakNode {
            id: "file-1".into(),
            name: "clip.mkv".into(),
            folder: false,
            hash: "ABCDEF".into(),
            thumbnail: "https://cdn.example/thumb?expire=1".into(),
            duration_sec: 12,
            width: 1920,
            height: 1080,
            variants: vec![
                PikPakVariantDraft::original("原文件", 1920, 1080),
                PikPakVariantDraft {
                    media_id: Some("media-1080".into()),
                    label: "1080P".into(),
                    width: 1920,
                    height: 1080,
                    bit_rate: 0,
                    original: false,
                },
            ],
            ..Default::default()
        }],
    );
    assert!(!json.contains("access_token"));
    assert!(!json.contains("refresh_token"));
    assert!(!json.contains("password"));
    assert!(!json.contains("best_mp4_url"));
    assert!(json.contains("\"source\":\"pikpak\""));
    assert!(json.contains("user-sub"));
    assert!(json.contains("ABCDEF"));
    assert!(json.contains("file-1"));
    assert!(!json.contains("https://cdn.example/video"));
    let parsed = Catalog::parse_json(&json).unwrap();
    parsed.validate().unwrap();
    let post = &parsed.posts[0];
    let video = &post.videos[0];
    assert_eq!(video.media_type, "pikpak");
    assert_eq!(video.mp4_url, "");
    assert!(directly_playable(&video.media_type, &video.mp4_url));
    let reference = PikPakRef::parse(&video.media_key).unwrap();
    assert_eq!(reference.gcid, "ABCDEF");
    assert_eq!(reference.file_id, "file-1");
    assert_eq!(reference.folder_id, "folder-1");
    assert_eq!(reference.media_id, None);
    assert_eq!(video.variants.len(), 2);
    assert!(video.variants.iter().all(|variant| variant.url.starts_with("holyvideo-pp://")));
    assert!(video.variants.iter().all(|variant| !variant.url.starts_with("http")));
    assert_eq!(parsed.meta.source, "pikpak");
    assert_eq!(parsed.meta.account, "user-sub");
}

#[test]
fn new_import_uses_the_selected_folder_name() {
    let path = [
        PikPakFolder::new("parent", "Shared"),
        PikPakFolder::new("child", "Selected"),
    ];
    let title = path.last().map(|f| f.name.clone()).unwrap_or_else(|| "网盘根目录".into());
    assert_eq!(title, "Selected");
    let browse = path.iter().map(|f| f.name.clone()).collect::<Vec<_>>().join("/");
    let json = PikPakCatalog::document("Selected", "account-id", "child", &browse, &[video("clip")]);
    let parsed = Catalog::parse_json(&json).unwrap();
    assert_eq!(parsed.meta.name, "Selected");
    assert_eq!(parsed.meta.folder_path, "Shared/Selected");
    assert_eq!(parsed.meta.folder_id, "child");
    assert_eq!(parsed.meta.account, "account-id");
}

#[test]
fn quality_does_not_invent_a_missing_rung() {
    let options = PikPakQualities::from_drafts(&[PikPakVariantDraft::original("原文件", 1280, 720)]);
    assert_eq!(options.len(), 1);
    assert!(options[0].original);
    assert_eq!(options[0].label, "原文件");
    let picked = PikPakQualities::select(&options, PikPakTier::Side(1080)).unwrap();
    assert_eq!(picked.short_side(), 720);
    let options = PikPakQualities::from_drafts(&[
        PikPakVariantDraft::original("原文件", 1920, 1080),
        PikPakVariantDraft {
            media_id: Some("m720".into()),
            label: "720P".into(),
            width: 1280,
            height: 720,
            bit_rate: 0,
            original: false,
        },
    ]);
    assert_eq!(options.len(), 2);
    let highest = PikPakQualities::select(&options, PikPakTier::Max).unwrap();
    assert_eq!(highest.short_side(), 1080);
    assert_eq!(PikPakQualities::compact(&options[1]), "720p");
    assert_eq!(PikPakQualities::playing_label(&options[0]), "1080p");
    assert_eq!(PikPakQualities::strip_original_resolution("原文件 1080P"), "1080P");
    assert_eq!(PikPakQualities::strip_original_resolution("原文件"), "原文件");
    let started = PikPakPlayback::stream_url("gcid", "file", Some("m720"));
    assert_eq!(
        PikPakQualities::shown(&options, PikPakTier::Max, Some(&started))
            .unwrap()
            .media_id
            .as_deref(),
        Some("m720")
    );
    assert_eq!(
        PikPakQualities::shown(&options, PikPakTier::Max, None)
            .unwrap()
            .media_id,
        None
    );
    // 缺失的非原文件条目被忽略
    let drafts = PikPakQualities::from_drafts(&[PikPakVariantDraft {
        media_id: None,
        label: "1080P".into(),
        width: 1920,
        height: 1080,
        bit_rate: 0,
        original: false,
    }]);
    assert!(drafts.is_empty());
}

#[test]
fn stream_url_round_trip_does_not_carry_a_signature() {
    let url = PikPakPlayback::stream_url("ABCDEF", "file-1", Some("media-1080"));
    assert!(!url.contains("expire"));
    assert!(!url.contains("token"));
    let parsed = PikPakPlayback::parse(&url).unwrap();
    assert_eq!(parsed.0, "ABCDEF");
    assert_eq!(parsed.1, "file-1");
    assert_eq!(parsed.2.as_deref(), Some("media-1080"));
    assert!(PikPakPlayback::is_stream_url(&url));
    assert!(PikPakPlayback::keep(false, true, false, false) == false);
    assert!(PikPakPlayback::keep(true, true, false, false));
    assert!(PikPakPlayback::keep(true, false, false, true) == false);
    let reference = PikPakRef::new("gc id", "file/1", Some("m 1".into()), "folder");
    let key = reference.media_key();
    let back = PikPakRef::parse(&key).unwrap();
    assert_eq!(back.gcid, "gc id");
    assert_eq!(back.file_id, "file/1");
    assert_eq!(back.media_id.as_deref(), Some("m 1"));
    assert_eq!(back.folder_id, "folder");
    assert!(PikPakRef::parse("wrong.key").is_none());
    let empty_origin = PikPakRef::new("GCID", "file", None, "folder");
    assert!(empty_origin.media_key().contains(".-."));
}

#[test]
fn links_expiry_and_secret_redaction() {
    assert!(PikPakLinks::expired("", 100));
    assert!(PikPakLinks::expired("https://cdn.example/thumb?expire=99", 100));
    assert!(!PikPakLinks::expired("https://cdn.example/thumb?expire=101", 100));
    assert!(PikPakLinks::expired("https://cdn.example/thumb?e=1700000000000", 1_700_000_000));
    assert!(!PikPakLinks::expired("https://cdn.example/thumb", 100));
    let raw = "access_token=SECRET refresh_token: ALSOSECRET \"password\":\"hunter2\" bearer ABCDEF";
    let clean = PikPakSecrets::redact(raw);
    assert!(!clean.contains("SECRET"));
    assert!(!clean.contains("ALSOSECRET"));
    assert!(!clean.contains("hunter2"));
    assert!(!clean.contains("ABCDEF"));
    assert!(clean.contains("redacted"));
    assert!(PikPakSecrets::looks_secret("failed access_token=abc"));
    assert!(!PikPakSecrets::looks_secret("plain failure"));
}

#[test]
fn walk_stops_early_and_says_so() {
    let mut tree: HashMap<String, Vec<PikPakNode>> = HashMap::new();
    tree.insert(
        "".into(),
        vec![
            PikPakNode {
                id: "a".into(),
                name: "A".into(),
                folder: true,
                ..Default::default()
            },
            video("root"),
        ],
    );
    tree.insert(
        "a".into(),
        vec![
            PikPakNode {
                id: "b".into(),
                name: "B".into(),
                folder: true,
                ..Default::default()
            },
            video("inside"),
        ],
    );
    tree.insert("b".into(), vec![video("deep")]);
    let stopped = PikPakWalk::collect(
        "",
        &mut |parent| Ok(tree.get(parent).cloned().unwrap_or_default()),
        PikPakWalkLimits {
            max_folders: 1,
            max_depth: 8,
            max_millis: 60_000,
        },
        &|| 0,
        &|| true,
    );
    assert_eq!(stopped.stop, Some(PikPakWalkStop::Folders));
    assert!(!stopped.videos.is_empty());
    let message = PikPakWalk::message("片子", &stopped);
    assert!(message.contains("没有列完"));
    assert!(message.contains("没有写入"));
    assert!(!message.contains("已写入"));
    assert!(!message.contains("已经列完"));

    let cancelled = PikPakWalk::collect(
        "",
        &mut |parent| Ok(tree.get(parent).cloned().unwrap_or_default()),
        PikPakWalkLimits::default(),
        &|| 0,
        &|| false,
    );
    assert_eq!(cancelled.stop, Some(PikPakWalkStop::Cancelled));
    assert_eq!(cancelled.folders_listed, 0);
    let cancel_text = PikPakWalk::message("片子", &cancelled);
    assert!(cancel_text.contains("已取消"));
    assert!(!cancel_text.contains("已经列完"));
    assert!(!cancel_text.contains("没有视频"));

    let empty = PikPakWalk::collect(
        "gone",
        &mut |_| Ok(Vec::new()),
        PikPakWalkLimits::default(),
        &|| 0,
        &|| true,
    );
    assert_eq!(empty.stop, None);
    assert!(empty.videos.is_empty());
    assert_eq!(empty.folders_listed, 1);
    let empty_text = PikPakWalk::message("片子", &empty);
    assert!(empty_text.contains("没有视频"));
    assert!(!empty_text.contains("已取消"));
}

#[test]
fn nested_videos_survive_paging_and_mixed_files() {
    let mut pages: HashMap<String, Vec<PikPakPageBatch>> = HashMap::new();
    pages.insert(
        "root".into(),
        vec![
            PikPakPageBatch {
                nodes: vec![
                    PikPakNode {
                        id: "sub".into(),
                        name: "子文件夹".into(),
                        folder: true,
                        ..Default::default()
                    },
                    PikPakNode {
                        id: "note".into(),
                        name: "说明.txt".into(),
                        folder: false,
                        ..Default::default()
                    },
                ],
                next_token: "page-2".into(),
            },
            PikPakPageBatch {
                nodes: vec![video("later")],
                next_token: String::new(),
            },
        ],
    );
    pages.insert(
        "sub".into(),
        vec![PikPakPageBatch {
            nodes: vec![video("inside")],
            next_token: String::new(),
        }],
    );
    let mut seen = HashMap::new();
    let result = PikPakWalk::collect(
        "root",
        &mut |parent| {
            let batches = pages.get(parent).cloned().unwrap_or_default();
            let gathered = PikPakPages::gather(
                &mut |token| {
                    let index = if token.is_empty() {
                        0
                    } else {
                        token.trim_start_matches("page-").parse::<usize>().unwrap_or(1) - 1
                    };
                    batches
                        .get(index)
                        .cloned()
                        .ok_or_else(|| hv_pikpak::PikPakError::not_found("缺少分页"))
                },
                &|| true,
                200,
                &mut |_| {},
            );
            seen.insert(parent.to_string(), gathered.pages);
            Ok(gathered.nodes)
        },
        PikPakWalkLimits::default(),
        &|| 0,
        &|| true,
    );
    assert_eq!(result.stop, None);
    let hashes: std::collections::HashSet<String> =
        result.videos.iter().map(|v| v.hash.clone()).collect();
    assert_eq!(
        hashes,
        ["hash-later", "hash-inside"].iter().map(|s| s.to_string()).collect()
    );
    assert_eq!(seen.get("root"), Some(&2));
    assert_eq!(seen.get("sub"), Some(&1));
    let text = PikPakWalk::message("片子", &result);
    assert!(text.contains("收入 2 个视频"));
    assert!(!text.contains("已取消"));
}

#[test]
fn page_gather_stops_on_repeat_token_and_on_cancel() {
    let repeated = PikPakPages::gather(
        &mut |_| {
            Ok(PikPakPageBatch {
                nodes: vec![video("only")],
                next_token: "again".into(),
            })
        },
        &|| true,
        5,
        &mut |_| {},
    );
    assert_eq!(repeated.stop, Some(PikPakWalkStop::Error));
    assert_eq!(repeated.pages, 2);

    let calls = std::cell::Cell::new(0usize);
    let cancelled = PikPakPages::gather(
        &mut |_| {
            calls.set(calls.get() + 1);
            Ok(PikPakPageBatch {
                nodes: vec![video("one")],
                next_token: "next".into(),
            })
        },
        &|| calls.get() == 0,
        200,
        &mut |_| {},
    );
    assert_eq!(cancelled.stop, Some(PikPakWalkStop::Cancelled));
    assert_eq!(cancelled.pages, 1);

    let pages = std::cell::Cell::new(0usize);
    let capped = PikPakPages::gather(
        &mut |_| {
            pages.set(pages.get() + 1);
            Ok(PikPakPageBatch {
                nodes: vec![video(&format!("page{}", pages.get()))],
                next_token: format!("token-{}", pages.get()),
            })
        },
        &|| true,
        2,
        &mut |_| {},
    );
    assert_eq!(capped.stop, Some(PikPakWalkStop::Pages));
    assert_eq!(capped.pages, 2);
    assert!(!PikPakWalk::message(
        "片子",
        &hv_pikpak::PikPakWalkResult {
            stop: Some(PikPakWalkStop::Pages),
            ..Default::default()
        }
    )
    .contains("已写入"));
}

#[test]
fn folder_picker_shows_each_page_then_sorts_and_progress_counts() {
    let mut pages: HashMap<String, (Vec<PikPakFolder>, String)> = HashMap::new();
    pages.insert(
        "".into(),
        (
            vec![PikPakFolder::new("2", "b"), PikPakFolder::new("1", "C")],
            "t1".into(),
        ),
    );
    pages.insert(
        "t1".into(),
        (
            vec![PikPakFolder::new("3", "a"), PikPakFolder::new("1", "C")],
            String::new(),
        ),
    );
    let mut shown: Vec<(Vec<String>, bool)> = Vec::new();
    let done = PikPakFolderPages::collect(
        &mut |token| {
            pages
                .get(token)
                .cloned()
                .ok_or_else(|| hv_pikpak::PikPakError::not_found("missing"))
        },
        &mut |folders, more| {
            shown.push((
                folders.iter().map(|f| f.name.clone()).collect(),
                more,
            ));
        },
        PikPakFolderPages::MAX_PAGES,
    )
    .unwrap();
    assert_eq!(
        shown,
        vec![
            (vec!["b".to_string(), "C".to_string()], true),
            (vec!["b".to_string(), "C".to_string(), "a".to_string()], false)
        ]
    );
    assert_eq!(
        done.iter().map(|f| f.name.as_str()).collect::<Vec<_>>(),
        vec!["a", "b", "C"]
    );
    let err = PikPakFolderPages::collect(
        &mut |_| Ok((vec![PikPakFolder::new("9", "x")], "same".into())),
        &mut |_, _| {},
        PikPakFolderPages::MAX_PAGES,
    )
    .unwrap_err();
    assert!(err.message.contains("重复"));

    let mut progress = PikPakProgress::default();
    assert_eq!(progress.line(), "正在列出");
    let video = PikPakNode {
        id: "v".into(),
        name: "a.mp4".into(),
        hash: "h".into(),
        ..Default::default()
    };
    let folder = PikPakNode {
        id: "f".into(),
        name: "sub".into(),
        folder: true,
        ..Default::default()
    };
    let mut lines = vec![progress.line()];
    PikPakPages::gather(
        &mut |token| {
            if token.is_empty() {
                Ok(PikPakPageBatch {
                    nodes: vec![video.clone(), folder.clone()],
                    next_token: "next".into(),
                })
            } else {
                Ok(PikPakPageBatch {
                    nodes: vec![video.clone()],
                    next_token: String::new(),
                })
            }
        },
        &|| true,
        200,
        &mut |batch| {
            progress.page(batch);
            lines.push(progress.line());
        },
    );
    progress.folder_done();
    lines.push(progress.line());
    assert_eq!(
        lines,
        vec![
            "正在列出",
            "正在列出：已读 1 页、0 个文件夹，看到 1 个视频",
            "正在列出：已读 2 页、0 个文件夹，看到 2 个视频",
            "正在列出：已读 2 页、1 个文件夹，看到 2 个视频",
        ]
    );
}

#[test]
fn video_detection_keeps_duration_without_a_mime() {
    let bare = PikPakNode {
        id: "id".into(),
        name: "无后缀".into(),
        folder: false,
        duration_sec: 12,
        hash: "abc".into(),
        ..Default::default()
    };
    let text = PikPakNode {
        id: "id2".into(),
        name: "说明.txt".into(),
        folder: false,
        mime: "text/plain".into(),
        ..Default::default()
    };
    assert!(PikPakWalk::is_video(&bare));
    assert!(!PikPakWalk::is_video(&text));
    assert!(!PikPakWalk::is_video(&PikPakNode {
        id: "id3".into(),
        name: "目录".into(),
        folder: true,
        ..Default::default()
    }));
    assert_eq!(PikPakWalk::extension_of(&PikPakNode {
        name: "clip.MKV".into(),
        ..Default::default()
    }), "mkv");
    assert_eq!(PikPakWalk::extension_of(&PikPakNode {
        extension: ".mp4".into(),
        ..Default::default()
    }), "mp4");
}

#[test]
fn share_link_parsing_validates_host_and_pass_code() {
    let link = PikPakShareLink::parse("https://mypikpak.com/s/abc12345?pass_code=Xy9").unwrap();
    assert_eq!(link.share_id, "abc12345");
    assert_eq!(link.pass_code.as_deref(), Some("Xy9"));
    assert_eq!(link.canonical_url(), "https://mypikpak.com/s/abc12345?pass_code=Xy9");
    let bare = PikPakShareLink::parse("mypikpak.com/s/share_1234").unwrap();
    assert_eq!(bare.share_id, "share_1234");
    assert_eq!(bare.pass_code, None);
    let www = PikPakShareLink::parse("https://www.pikpak.com/s/share-9999").unwrap();
    assert_eq!(www.share_id, "share-9999");
    for bad in [
        "",
        "https://evil.example/s/abc12345",
        "https://mypikpak.com/folder/abc",
        "https://mypikpak.com/s/abc",
        "https://mypikpak.com/s/abc12345?pass_code=bad code",
        "https://user:pass@mypikpak.com/s/abc12345",
    ] {
        assert!(PikPakShareLink::parse(bad).is_err(), "accepted {}", bad);
    }
}

#[test]
fn quality_rank_prefers_higher_rate_and_original() {
    let options = vec![
        PikPakQuality {
            media_id: None,
            label: "原文件".into(),
            width: 1920,
            height: 1080,
            bit_rate: 8_000_000,
            original: true,
        },
        PikPakQuality {
            media_id: Some("m720".into()),
            label: "720P".into(),
            width: 1280,
            height: 720,
            bit_rate: 2_000_000,
            original: false,
        },
    ];
    let chosen = PikPakQualities::select(&options, PikPakTier::Rate(2_500_000)).unwrap();
    assert_eq!(chosen.media_id.as_deref(), Some("m720"));
    let variants = PikPakQualities::as_variants("gcid", "file", &options);
    assert_eq!(variants.len(), 2);
    assert_eq!(variants[0].content_type, "video/mp4");
    assert_eq!(variants[1].content_type, "video/mp2t");
    let tier = PikPakTier::decode("side:720");
    assert_eq!(tier, PikPakTier::Side(720));
    assert_eq!(PikPakTier::decode("bogus"), PikPakTier::Max);
}
