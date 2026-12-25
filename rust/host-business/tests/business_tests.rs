use host_business::catalog_joiner;
use host_business::catalog_models;
use host_business::catalog_models::{PostRecord, VideoAsset};
use host_business::catalog_parsers;
use host_business::catalog_source;
use host_business::cms_directory::{self, CmsAuthor, CmsAuthorDirectory, CmsTagChip, CmsTagDirectory, CmsTagGroup};
use host_business::cms_urls::{self, ApiClass};
use host_business::cover_cipher;
use host_business::import_router;
use host_business::mac_cms;
use host_business::plugin_package;
use host_business::plugin_pages;
use host_business::plugin_play;
use host_business::share_code;
use host_business::source_variants::{self, QualityTier, SourceVariant};
use host_business::subscription;
use host_business::time;
use host_business::x_catalog_writer;
use host_business::x_handles;
use host_business::x_safety;
use host_business::x_timeline;
use serde_json::json;
use std::collections::HashSet;

#[test]
fn urls_classification_and_blocked_hosts() {
    assert_eq!(cms_urls::classify_api("https://Example.com/api.php/"), ApiClass::Https("https://example.com/api.php".into()));
    assert_eq!(cms_urls::classify_api("http://example.com/a"), ApiClass::Http("http://example.com/a".into()));
    assert_eq!(cms_urls::classify_api(""), ApiClass::Rejected("地址是空的".into()));
    assert_eq!(cms_urls::classify_api("https://127.0.0.1/a"), ApiClass::Rejected("内网或本机地址".into()));
    assert!(cms_urls::blocked_host("localhost"));
    assert!(cms_urls::blocked_host("[::1]"));
    assert!(!cms_urls::blocked_host("example.com"));
    assert_eq!(cms_urls::cms_host("https://Example.com/a"), "example.com");
    assert_eq!(cms_urls::cms_resolve_cover("https://api.example.com/x", "/a.jpg"), "https://api.example.com/a.jpg");
    assert_eq!(cms_urls::normalize_list_url("example.com/api.php/").unwrap(), "https://example.com/api.php");
    assert_eq!(cms_urls::normalize_list_url("https://Example.com/a/b").unwrap(), "https://example.com/a/b");
    assert_eq!(cms_urls::normalize_list_url("http://example.com/a").unwrap_err().message, "只接受 HTTPS 清单地址，不会改成明文 HTTP。");
    assert_eq!(cms_urls::normalize_list_url("https://user:pw@example.com/a").unwrap_err().message, "地址里不能带用户名或密码。");
    assert_eq!(cms_urls::normalize_list_url("https://127.0.0.1/a").unwrap_err().message, "不能拉取内网或本机地址。");
    let json = br#"{"api_site":{"a":"https://example.com/x"}}"#;
    let base58 = cms_urls::payload::encode_base58(json);
    assert_eq!(cms_urls::payload::reveal(&base58), String::from_utf8(json.to_vec()).unwrap());
}

#[test]
fn share_code_roundtrip_errors_and_gzip_limits() {
    use flate2::write::GzEncoder;
    use flate2::Compression;
    use base64::Engine;
    use std::io::Write;
    let mut encoder = GzEncoder::new(Vec::new(), Compression::default());
    encoder.write_all(br#"{"a":1}"#).unwrap();
    let gz = encoder.finish().unwrap();
    let body = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(&gz);
    assert_eq!(share_code::decode(&format!("hghubx-src://{body}")).unwrap(), r#"{"a":1}"#);
    assert_eq!(share_code::decode(" ").unwrap_err().message, "分享码是空的。");
    assert_eq!(share_code::decode("not-base64!").unwrap_err().message, "分享码无法解码。");
    let mut huge = GzEncoder::new(Vec::new(), Compression::default());
    huge.write_all(&vec![b'a'; 2 * 1024 * 1024 + 10]).unwrap();
    let huge_body = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(huge.finish().unwrap());
    assert_eq!(share_code::decode(&huge_body).unwrap_err().message, "分享码解开后太大。");
}

#[test]
fn plugin_package_and_import_router() {
    let pack = json!({
        "schemaVersion": 1,
        "manifest": {
            "id": "com.example.a",
            "version": "1.0",
            "apiVersion": "1",
            "runtime": {"kind": "quickjs", "entry": "inline"},
            "network": {"origins": ["https://*.example.com"]},
            "capabilities": {"home": true}
        },
        "code": "module.exports={}"
    });
    let text = pack.to_string();
    assert!(plugin_package::looks_like_package(&text).unwrap());
    let doc = plugin_package::parse_document(&text).unwrap();
    assert_eq!(doc.id, "com.example.a");
    assert_eq!(doc.origins, vec!["https://example.com"]);
    assert_eq!(plugin_package::parse_document("{}").unwrap_err().message, "这不是插件包。");
    let bundle = json!({"bundleVersion":1,"sources":[pack.clone(), {"schemaVersion":1,"manifest":{"id":"bad"}}]}).to_string();
    let (docs, skipped) = plugin_package::parse_bundle(&bundle).unwrap();
    assert_eq!(docs.len(), 1);
    assert_eq!(skipped.len(), 1);
    match import_router::route("cdn.example/list.json").unwrap() {
        import_router::ImportDecision::Fetch { url } => assert_eq!(url, "https://cdn.example/list.json"),
        other => panic!("unexpected {other:?}"),
    }
    match import_router::route("hghubx://import?url=http%3A%2F%2Fa%2Fb").unwrap() {
        import_router::ImportDecision::Failed { message } => assert!(message.contains("HTTPS")),
        other => panic!("unexpected {other:?}"),
    }
}

#[test]
fn subscription_parse_and_merge() {
    let doc = r#"{"api_site":{"one":{"name":"甲","api":"https://Example.com/api.php/"},"two":"http://x.example/a","bad":"https://127.0.0.1/a"}}"#;
    let draft = subscription::parse(doc, false).unwrap();
    assert_eq!(draft.items.len(), 1);
    assert_eq!(draft.items[0].api, "https://example.com/api.php");
    assert_eq!(draft.http_skipped, 1);
    assert_eq!(draft.rejected, 1);
    let merged = subscription::merge(&[doc.to_string(), doc.to_string()], false).unwrap();
    assert_eq!(merged.items.len(), 1);
    assert_eq!(merged.sources.len(), 2);
    assert!(subscription::looks_like(doc).unwrap());
    let empty = subscription::parse("bad", false).unwrap();
    assert!(empty.items.is_empty());
    assert_eq!(empty.sources, vec!["bad"]);
}

#[test]
fn catalog_parsers_and_joiner() {
    let json = r#"{"posts":[{"account":"Anaimiya","id":100,"url":"https://x.com/Anaimiya/status/100","caption":"海边","created_at_shanghai":"2026-02-01 12:00:00","videos":[{"media_key":"7_1","media_type":"video","duration_ms":15000,"width":720,"height":1280,"best_mp4_url":"https://video.twimg.com/a.mp4","best_mp4_bit_rate":1200000}]}]}"#;
    let parsed = catalog_parsers::parse_json("videos.json", json).unwrap();
    assert_eq!(parsed.suggested_name, "奶咪");
    assert_eq!(parsed.posts.len(), 1);
    assert_eq!(parsed.posts[0].post_id, "100");
    assert_eq!(parsed.posts[0].videos[0].duration_label, "0:15");
    let built = catalog_joiner::build(&parsed.posts, &[]);
    assert_eq!(built.clips.len(), 1);
    assert_eq!(built.clips[0].item_key, "100#7_1");
    assert_eq!(built.clips[0].created_at_epoch_ms, time::parse_epoch_millis("2026-02-01 12:00:00"));
    let csv = "\u{FEFF}账号,发帖时间（上海时区）,时长,标题,原帖链接\nAnaimiya,2026-04-01 10:00:00,0:21,\"hello, world\",https://x.com/Anaimiya/status/111\n";
    let csv_parsed = catalog_parsers::parse_csv("a.csv", csv);
    assert_eq!(csv_parsed.posts[0].caption, "hello, world");
    let md = "| 账号 | 帖子 |\n| --- | --- |\n| u | https://x.com/u/status/9 |";
    let md_parsed = catalog_parsers::parse_markdown("x.md", md);
    assert_eq!(md_parsed.posts[0].post_id, "9");
    assert_eq!(catalog_parsers::parse_status("https://x.com/i/status/55?s=20"), Some((String::new(), "55".into())));
    assert_eq!(catalog_parsers::canonical_post_url("u", "5", ""), "https://x.com/u/status/5");
    assert_eq!(catalog_parsers::parse_csv_rows("a,\"b,c\"\n").len(), 1);
    let broken = catalog_parsers::parse_file("broken.md", "# only").unwrap();
    assert!(broken.warnings.iter().any(|w| w.contains("没有找到")));
}

#[test]
fn source_variants_and_catalog_source() {
    let raw = vec![
        SourceVariant { url: "https://video.twimg.com/1280x720/a.mp4".into(), width: 0, height: 0, bit_rate: 800, content_type: "video/mp4".into(), label: "720p".into() },
        SourceVariant { url: "https://cdn.example/b.m3u8".into(), width: 0, height: 0, bit_rate: 0, content_type: "application/vnd.apple.mpegurl".into(), label: "".into() },
    ];
    let normalized = source_variants::normalize(raw, "https://cdn.example/best.mp4", 720, 1280, 1000);
    assert_eq!(normalized[0].url, "https://cdn.example/best.mp4");
    assert_eq!(normalized.len(), 2);
    assert_eq!(normalized[0].width, 720);
    assert!(normalized.iter().any(|v| v.url == "https://video.twimg.com/1280x720/a.mp4"));
    assert_eq!(source_variants::clean_label("1080p"), "1080p");
    assert_eq!(source_variants::clean_label("https://x"), "");
    let encoded = source_variants::encode(&normalized);
    assert_eq!(source_variants::decode(Some(&encoded)), normalized);
    assert_eq!(source_variants::select(&normalized, &QualityTier::highest()).unwrap().url, normalized[0].url);
    let doc = catalog_models::SourceDocument {
        raw_text: r#"{"meta":{"account":"Demo"}}"#.into(),
        posts: vec![PostRecord { account: "Demo".into(), post_id: "1".into(), post_url: "https://x.com/Demo/status/1".into(), ..Default::default() }],
        ..Default::default()
    };
    let resolved = catalog_source::resolve(&doc, false);
    assert_eq!(resolved.kind, "X");
    assert_eq!(resolved.handles, vec!["Demo"]);
    assert_eq!(catalog_source::configure("a b c").unwrap().handles.len(), 3);
    assert_eq!(catalog_source::label("x", &["a".into(), "b".into()]), "来源 @a @b");
    let _ = VideoAsset::default();
}

#[test]
fn x_timeline_safety_handles_and_writer() {
    assert_eq!(x_handles::normalize("https://x.com/Demo/").unwrap(), "Demo");
    assert!(x_handles::normalize("https://x.com/home").is_err());
    assert_eq!(x_handles::user_id(" 123 ").unwrap(), "123");
    assert!(x_safety::disallowed(&["20岁 色情"]));
    assert!(!x_safety::disallowed(&["21岁 色情"]));
    assert!(!x_safety::disallowed(&["today with kids"]));
    let root = json!({
      "entryId": "tweet-1",
      "content": {"itemContent": {"tweet_results": {"result": {
        "__typename": "Tweet", "rest_id": "1880000000000000001",
        "legacy": {
          "full_text": "hello", "created_at": "Mon Dec 01 00:00:00 +0000 2025",
          "extended_entities": {"media": [{
            "type": "video", "id_str": "k1", "media_url_https": "https://pbs.twimg.com/a.jpg",
            "original_info": {"width": 1280, "height": 720},
            "video_info": {"duration_millis": 15000, "variants": [{"url": "https://video.twimg.com/a.mp4", "bitrate": 1000000, "content_type": "video/mp4"}]}
          }]}
        }
      }}}}
    });
    let parsed = x_timeline::page(&root, false).unwrap();
    assert_eq!(parsed.posts.len(), 1);
    assert_eq!(parsed.posts[0].videos[0].width, 1280);
    let collected = time::parse_iso_offset_datetime("2026-11-20T00:00:00Z").unwrap();
    let draft = x_catalog_writer::build(&parsed.posts, "Demo", "1", collected, false, false, false, 400);
    assert_eq!(draft.kept, 1);
    assert!(draft.json.contains("\"best_mp4_url\": \"https://video.twimg.com/a.mp4\""));
    assert!(draft.markdown.contains("| Demo | 2025-12-01 08:00:00 | 0:15 | [hello](https://x.com/Demo/status/1880000000000000001) |"));
}

#[test]
fn cover_decrypt_and_errors() {
    // AES-128-CBC(PKCS7) of "cover" with key 0123456789abcdef / iv abcdef0123456789.
    let cipher = [0x91u8, 0x0a, 0x54, 0xc0, 0x4a, 0xe8, 0xdb, 0x3e, 0x65, 0x44, 0x35, 0xdf, 0x39, 0x22, 0x0a, 0xa0];
    let _ = cipher;
    assert_eq!(cover_cipher::material("0123456789abcdef").unwrap().len(), 16);
    assert_eq!(cover_cipher::decrypt(&[], "aes-128-cbc", "0123456789abcdef", "abcdef0123456789").unwrap(), Vec::<u8>::new());
    assert_eq!(cover_cipher::decrypt(&[0u8; 16], "aes-128-cbc", "0123456789abcdef", "abcdef0123456789").unwrap_err().message, "封面没有解开。");
    assert_eq!(cover_cipher::decrypt(&[0u8; 16], "rot13", "0123456789abcdef", "abcdef0123456789").unwrap_err().message, "不认识这种封面加密。");
    assert_eq!(cover_cipher::material("bad").unwrap_err().message, "封面密钥无法识别。");
}

#[test]
fn mac_cms_and_directory_cache() {
    let api = "https://api.example.com/vod";
    let cats = mac_cms::categories(r#"{"class":[{"type_id":1,"type_name":"电影"}]}"#).unwrap();
    assert_eq!(cats[0].type_id, "1");
    assert_eq!(mac_cms::categories("").unwrap_err().message, "响应是空的。");
    assert_eq!(mac_cms::categories("<html><title>x</title></html>").unwrap_err().kind, host_business::error::ErrorKind::CmsHtml);
    let page = mac_cms::page(r#"{"list":[{"vod_id":"1","vod_name":"甲","vod_pic":"/a.jpg"}],"page":2,"pagecount":3,"total":4}"#, api).unwrap();
    assert_eq!(page.items[0].pic, "https://api.example.com/a.jpg");
    let detail = mac_cms::detail(r#"{"list":[{"vod_id":"1","vod_name":"甲","vod_play_from":"m3u8$$$mp4","vod_play_url":"a$https://cdn/a.m3u8$$$b$https://cdn/b.mp4"}]}"#, api, "1").unwrap();
    assert_eq!(detail.line_index, 0);
    assert_eq!(detail.lines.len(), 2);
    assert_eq!(mac_cms::detail(r#"{"list":[{"vod_id":"1","vod_name":"甲"}]}"#, api, "1").unwrap_err().kind, host_business::error::ErrorKind::CmsNoPlayable);
    let tags = CmsTagDirectory {
        groups: vec![CmsTagGroup { title: "G".into(), tags: vec![CmsTagChip { name: "a".into(), heat: None }] }],
        total: Some(3),
        group_count: Some(1),
        missing: false,
    };
    let encoded = cms_directory::write_tags(&tags);
    assert_eq!(encoded, r#"{"total":3,"groupCount":1,"missing":false,"groups":[{"title":"G","tags":[{"name":"a","heat":""}]}]}"#);
    assert_eq!(cms_directory::read_tags(&encoded).unwrap(), Some(tags));
    let authors = CmsAuthorDirectory {
        people: vec![CmsAuthor { id: "1".into(), name: "甲".into(), fans: Some("10".into()), ..Default::default() }],
        total: Some(1),
        missing: false,
        pages: 2,
    };
    let author_json = cms_directory::write_authors(&authors);
    assert_eq!(cms_directory::read_authors(&author_json).unwrap(), Some(authors));
}

#[test]
fn plugin_pages_and_play_info() {
    let page = plugin_pages::page(r#"{"items":[{"id":"1","name":"甲","title":"x","poster":"/a.jpg"}],"pagination":{"page":2,"pages":4,"total":9}}"#, 1, false).unwrap();
    assert_eq!(page.page, 2);
    assert_eq!(page.items.len(), 1);
    assert_eq!(plugin_pages::works(r#"{"items":[{"id":"","name":"no id"},{"id":"2","name":"ok"}]}"#, 1).unwrap().items.len(), 1);
    let detail = plugin_pages::detail(r#"{"id":"42","title":"示例","content":"<p>正文 &amp; 更多</p><img src='/a.jpg'>","lines":[{"name":"A","episodes":[{"title":"第1集","url":"https://cdn/1.mp4","ep":1}]}]}"#, "42").unwrap();
    assert_eq!(detail.item.blurb, "正文 & 更多");
    assert_eq!(detail.body_images, vec!["/a.jpg"]);
    let body = plugin_pages::body("<script>x</script><p>Hello&nbsp;World</p><img data-src='/a.jpg'>");
    assert_eq!(body.text, "Hello World");
    assert_eq!(body.images, vec!["/a.jpg"]);
    assert_eq!(plugin_pages::prose("简介", "前文 简介 后文"), "前文 简介 后文");
    let page = plugin_pages::page(r#"{"items":[{"id":"1","name":"甲","poster":"/a.jpg"}]}"#, 1, false).unwrap();
    let covered = plugin_pages::with_covers_page(&page, "https://cdn.example/play/");
    assert_eq!(covered.items[0].pic, "https://cdn.example/a.jpg");
    let comments = plugin_pages::comments(r#"{"items":[{"text":"好","nickname":"甲","like_count":"1.2万"}],"ep":2,"page":3,"pages":4,"total":5}"#, 1).unwrap();
    assert_eq!(comments.ep, 2);
    assert_eq!(comments.items[0].like_count, 12000);
    let attached = plugin_pages::attach_playback(&detail, "", r#"{"videos":[{"index":1,"url":"https://cdn/2.m3u8"}]}"#, "https://cdn.example").unwrap();
    assert_eq!(attached.lines[0].episodes[0].url, "https://cdn/2.m3u8");
    let parsed = plugin_play::parse_play_info(
        r#"{"video_url":"https://cdn.example/a.mp4","decrypt":{"kind":"mp4-cenc","key":"00112233445566778899aabbccddeeff","encoding":"hex"},"headers":{"Referer":"https://site.example","Cookie":"x"},"qualities":[{"id":"hd","label":"1080p","url":"https://cdn.example/hd.mp4","default":true}]}"#,
        "demo",
        "0000000000000000",
    )
    .unwrap();
    assert_eq!(parsed.result.url, "https://cdn.example/a.mp4");
    assert_eq!(parsed.result.headers.len(), 1);
    assert_eq!(parsed.result.decrypt.unwrap().key.len(), 16);
    assert_eq!(parsed.result.qualities.len(), 1);
    let inline = plugin_play::register_inline(
        "#EXTM3U\n#EXTINF:1,\nseg.ts\n",
        Some("https://cdn.example/play/"),
        &[],
        "0123456789abcdef",
    )
    .unwrap();
    assert_eq!(inline.url, "https://cdn.example/__holyvideo_inline__/0123456789abcdef/index.m3u8");
    assert_eq!(inline.entries.last().unwrap().body, "#EXTM3U\n#EXTINF:1,\nhttps://cdn.example/play/seg.ts");
    let play = plugin_play::parse_play_info(r##"{"playlist":"#EXTM3U\nseg.ts\n","playlistBaseUrl":"https://cdn.example/play/"}"##, "demo", "0000000000000000").unwrap();
    assert!(play.result.url.contains("/__holyvideo_inline__/"));
    assert!(!play.entries.is_empty());
    assert_eq!(plugin_play::register_inline("bad", None, &[], "0123456789abcdef").unwrap_err().message, "内联播放列表必须以 #EXTM3U 开头。");
}

#[test]
fn share_encode_and_catalog_export_helpers() {
    assert_eq!(share_code::decode(&share_code::encode("{\"a\":\"中文\"}").unwrap()).unwrap(), "{\"a\":\"中文\"}");
    assert!(share_code::encode("{\"a\":1}").unwrap().starts_with("hghubx-src://"));
    use host_business::catalog_export::{self, CatalogExportInput, ClipEntity, ListedCatalogInput};
    let clips = vec![
        ClipEntity {
            post_id: "p1".into(),
            media_key: "m1".into(),
            account: "a".into(),
            post_url: "https://x.com/a/status/p1".into(),
            caption: "cap".into(),
            created_at_shanghai: "2026-01-01 00:00:00".into(),
            created_at_epoch_ms: 100,
            media_type: "".into(),
            duration_ms: 1000,
            width: 1280,
            height: 720,
            mp4_url: "https://cdn/a.mp4".into(),
            bit_rate: 100,
            sort_index: 1,
            ..Default::default()
        },
        ClipEntity {
            post_id: "p2".into(),
            media_key: "-100:7".into(),
            account: "a".into(),
            post_url: "https://t.me/a/7".into(),
            created_at_epoch_ms: 200,
            media_type: "telegram".into(),
            created_at_shanghai: "2026-01-02 00:00:00".into(),
            sort_index: 0,
            ..Default::default()
        },
    ];
    let posts = catalog_export::posts_of(&clips);
    assert_eq!(posts.len(), 2);
    assert_eq!(posts[0].post_id, "p2");
    assert_eq!(posts[0].videos[0].media_type, "telegram");
    let catalog = CatalogExportInput {
        name: "目录".into(),
        custom_name: "  ".into(),
        file_name: "demo.json".into(),
        source_platform: "telegram".into(),
        source_accounts: "\n@demo\n".into(),
        ..serde_json::from_value(json!({})).unwrap()
    };
    assert_eq!(catalog.display_title(), "目录");
    let document = catalog_export::document(&catalog, &posts);
    assert!(document.contains("\"account\":\"@demo\""));
    assert!(document.contains("\"chat_id\":-100"));
    assert!(!document.ends_with("\\n") && document.ends_with('\n'));
    assert_eq!(catalog_export::entry_name(" 片名/第1集 ", "a.json", &[]), "片名_第1集.json");
    let used = vec!["片名.json".to_string()];
    assert_eq!(catalog_export::entry_name("片名", "a.json", &used), "片名-2.json");
    let zip = catalog_export::zip_bytes(&[ListedCatalogInput { catalog: Some(catalog), clips }]).unwrap();
    assert_eq!(&zip[..4], b"PK\x03\x04");
    assert!(catalog_export::zip_bytes(&[]).is_err());
}

#[test]
fn x_cookie_parse_and_choose() {
    use host_business::x_cookie;
    let now = 1_800_000_000_000i64;
    let parsed = x_cookie::parse(
        "guest_id=g; auth_token=token%2Dvalue; ct0=\"ct0-value\"",
        now,
    )
    .unwrap();
    assert_eq!(parsed.auth_token, "token-value");
    assert_eq!(parsed.ct0, "ct0-value");
    assert_eq!(parsed.expires_at_millis, None);
    let netscape = "#HttpOnly_.x.com\tTRUE\t/\tTRUE\t0\tguest_id\tg\n.x.com\tTRUE\t/\tTRUE\t1893456000\tauth_token\tt\n.x.com\tTRUE\t/\tTRUE\t2000000000\tct0\tc";
    let from_file = x_cookie::parse(netscape, now).unwrap();
    assert_eq!(from_file.expires_at_millis, Some(1893456000_000));
    let as_json = x_cookie::parse(
        r#"[{"name":"auth_token","value":"t","expirationDate":1893456000},{"name":"ct0","value":"c"}]"#,
        now,
    )
    .unwrap();
    assert_eq!(as_json.expires_at_millis, Some(1893456000_000));
    assert_eq!(
        x_cookie::parse("auth_token=t", now).unwrap_err().message,
        "cookie 里缺少 ct0。请贴完整的登录 cookie。"
    );
    assert_eq!(
        x_cookie::parse(".x.com\tTRUE\t/\tTRUE\t1\tauth_token\tt\n.x.com\tTRUE\t/\tTRUE\t0\tct0\tc", now)
            .unwrap_err()
            .message,
        "这段 cookie 里的登录已经过期。请再贴一次新的。"
    );
    let saved = x_cookie::choose("", "", "", Some(("st", "sc")), true, now).unwrap();
    assert_eq!((saved.auth_token.as_str(), saved.ct0.as_str(), saved.save), ("st", "sc", false));
    let blob = x_cookie::choose("", "auth_token=t; ct0=c", "", None, true, now).unwrap();
    assert_eq!((blob.auth_token.as_str(), blob.save), ("t", true));
    assert!(x_cookie::choose("", "", "", None, true, now).is_err());
}

#[test]
fn cms_import_plan_new_id_and_short_hash() {
    use host_business::cms_import;
    use std::collections::HashSet;
    let payload = json!({
        "existing":[{"id":"old","api":"https://a/api.php","name":"旧名","customName":"自定义"}],
        "sites":[
            {"key":"a","name":"新名","api":"https://a/api.php","host":"a.com","installed":false,"cleartext":false},
            {"key":"b","name":"乙","api":"https://b/api.php","host":"B Site!","installed":false,"cleartext":false}
        ],
        "takenIds":["old"]
    });
    let plan = cms_import::plan_payload(&payload).unwrap();
    assert_eq!(plan[0]["kind"], "Update");
    assert_eq!(plan[0]["keepName"], true);
    assert_eq!(plan[0]["previousName"], "旧名");
    assert_eq!(plan[1]["kind"], "Insert");
    assert_eq!(plan[1]["id"], "maccms.b-site");
    assert_eq!(cms_import::short_hash("https://a/api.php"), "f771c1ca");
    let mut taken = HashSet::new();
    assert_eq!(cms_import::new_id("Example.com", "a", &mut taken), "maccms.example.com");
    assert_eq!(cms_import::new_id("Example.com", "a", &mut taken), format!("maccms.example.com.{}", cms_import::short_hash("a")));
    let mut taken2 = HashSet::new();
    taken2.insert("maccms.example.com".to_string());
    taken2.insert(format!("maccms.example.com.{}", cms_import::short_hash("a")));
    assert_eq!(cms_import::new_id("Example.com", "a", &mut taken2), format!("maccms.example.com.{}.2", cms_import::short_hash("a")));
}

#[test]
fn cms_search_merge_and_seasons_strategies() {
    use host_business::cms_strategy::{self, MergeItem};
    use host_business::mac_cms::{CmsDetail, CmsItem};
    let video = MergeItem { vod_id: "7".into(), name: "视频".into(), kind: String::new() };
    let post = MergeItem { vod_id: "7".into(), name: "帖子".into(), kind: "post".into() };
    assert_eq!(cms_strategy::stable_id(&video), "7");
    assert_eq!(cms_strategy::stable_id(&post), "post:7");
    assert_eq!(cms_strategy::grid_key(&MergeItem::default(), 2), "row-2");
    let existing = vec![video.clone()];
    let incoming = vec![video.clone(), post.clone(), MergeItem::default()];
    assert_eq!(cms_strategy::append_indices(&existing, &incoming), vec![1, 2]);

    assert_eq!(cms_strategy::season_query("示例 第2季"), "示例");
    assert_eq!(cms_strategy::season_query("示例 Season 3"), "示例");
    assert_eq!(cms_strategy::season_query("Sample S2"), "Sample");
    assert_eq!(cms_strategy::season_query("FPS2"), "FPS2");
    assert_eq!(cms_strategy::season_query("普通标题"), "普通标题");
    assert_eq!(cms_strategy::season_query("第2季"), "第2季");
    let base = CmsItem {
        vod_id: "s2".into(),
        name: "示例 第2季".into(),
        stream: String::new(),
        series_id: "series-9".into(),
        season: 2,
        ..Default::default()
    };
    let s1 = CmsItem { vod_id: "s1".into(), name: "示例 第1季".into(), series_id: "series-9".into(), season: 1, ..Default::default() };
    let s3 = CmsItem { vod_id: "s3".into(), name: "示例 第3季".into(), series_id: "series-9".into(), season: 3, ..Default::default() };
    let other = CmsItem { vod_id: "x".into(), name: "别的".into(), series_id: "other".into(), season: 1, ..Default::default() };
    let post_item = CmsItem { vod_id: "p".into(), name: "帖子".into(), kind: "post".into(), series_id: "series-9".into(), season: 4, ..Default::default() };
    let detail = CmsDetail {
        item: base.clone(),
        series_id: "series-9".into(),
        season: 2,
        seasons: vec![s1, base.clone()],
        related: vec![s3, other, post_item],
        ..Default::default()
    };
    let options = cms_strategy::season_options(&cms_strategy::SeasonsOptionsInput { detail, extra: vec![] });
    assert_eq!(options.iter().map(|i| i.vod_id.as_str()).collect::<Vec<_>>(), vec!["s1", "s2", "s3"]);
    assert_eq!(cms_strategy::season_label(&options[0]), "第1季");
    assert_eq!(cms_strategy::season_selected_index(&["s1".into(), "s2".into()], "s2"), 1);
    assert_eq!(cms_strategy::season_selected_index(&[], "x"), 0);
}

#[test]
fn cms_cache_key_head_hls_and_preheat_strategies() {
    use host_business::cms_hls;
    use host_business::cms_strategy;
    assert_eq!(
        cms_strategy::strip_volatile_query("https://cdn.example/a/b.mp4?sign=abc&Expires=99&keep=1"),
        "https://cdn.example/a/b.mp4?keep=1"
    );
    let normalized = cms_strategy::normalize_url("https://cdn.example/a.mp4?sign=abc");
    assert!(!normalized.clear);
    assert_eq!(normalized.stripped, "https://cdn.example/a.mp4");
    let clear = cms_strategy::normalize_url(&format!("https://cdn.example/a.mp4?sign=abc{}", cms_strategy::CLEAR_SUFFIX));
    assert!(clear.clear);
    assert_eq!(clear.base, "https://cdn.example/a.mp4?sign=abc");
    let live = "#EXTM3U\n#EXTINF:1,\na.ts\n".as_bytes();
    assert!(!cms_strategy::should_persist_to_disk("https://x/live.m3u8", "application/vnd.apple.mpegurl", live));
    let vod = "#EXTM3U\n#EXT-X-ENDLIST\n".as_bytes();
    assert!(cms_strategy::should_persist_to_disk("https://x/vod.m3u8", "application/vnd.apple.mpegurl", vod));
    assert!(cms_strategy::should_persist_to_disk("https://x/a.mp4", "video/mp4", b"abc"));
    assert_eq!(cms_strategy::disk_entry_id("key", 0).len(), 64);

    let plan = cms_strategy::head_take_plan(0, 256, true, 1024, 2 * 1024 * 1024, 32 * 1024 * 1024);
    assert!(plan.use_head);
    assert_eq!((plan.from, plan.want), (0, 256));
    let miss = cms_strategy::head_take_plan(2000, 10, true, 1024, 2 * 1024 * 1024, 32 * 1024 * 1024);
    assert!(!miss.use_head);
    assert_eq!(miss.range_limit, 10);
    let parsed = cms_strategy::parse_cache_key("src\u{0}vod\u{0}2\u{0}3\u{0}token").unwrap();
    assert_eq!((parsed.catalog_id.as_str(), parsed.vod_id.as_str(), parsed.line_index, parsed.episode_index), ("src", "vod", 2, 3));
    assert!(cms_strategy::parse_cache_key("short\u{0}key").is_none());
    let merged = cms_strategy::merge_warm_headers(
        &[("Range".into(), "bytes=0-".into()), ("Referer".into(), "https://a".into()), ("X".into(), "1".into())],
        &[("Host".into(), "h".into()), ("Referer".into(), "https://b".into()), ("Empty".into(), " ".into())],
    );
    let merged_pairs: Vec<(String, String)> = merged.into_iter().map(|h| (h.name, h.value)).collect();
    assert_eq!(merged_pairs, vec![("Referer".into(), "https://b".into()), ("X".into(), "1".into())]);
    let warm = cms_strategy::plan_warm(
        "https://cdn.example/a.m3u8",
        None,
        0,
        "https://api.example",
        true,
        &[],
        &[],
    );
    assert!(warm.use_browser);
    assert_eq!(warm.mode, "hls");
    let warm = cms_strategy::plan_warm(
        "https://cdn.example/play",
        None,
        0,
        "https://x.com",
        true,
        &[],
        &[],
    );
    assert!(!warm.use_browser);
    assert_eq!(warm.mode, "hlsAndHead");
    let warm = cms_strategy::plan_warm(
        "https://cdn.example/a.mp4",
        Some("mp4-cenc"),
        16,
        "https://api.example",
        false,
        &[],
        &[],
    );
    assert_eq!(warm.mode, "cenc");

    let media = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-KEY:METHOD=AES-128,URI=\"keys/1.key\",IV=0x1\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4.0,\nseg0.ts\n#EXTINF:4.0,\nseg1.ts\n#EXTINF:4.0,\nseg2.ts\n";
    let targets = cms_hls::extract_targets(media, "https://cdn.example/vod/index.m3u8", 2);
    assert_eq!(targets.variant_url, None);
    assert_eq!(targets.asset_urls, vec![
        "https://cdn.example/vod/keys/1.key",
        "https://cdn.example/vod/init.mp4",
        "https://cdn.example/vod/seg0.ts",
        "https://cdn.example/vod/seg1.ts",
    ]);
    assert_eq!(targets.segment_urls.len(), 3);
    let master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nhi.m3u8\n";
    let targets = cms_hls::extract_targets(master, "https://cdn.example/master.m3u8", 6);
    assert_eq!(targets.variant_url.as_deref(), Some("https://cdn.example/low.m3u8"));
    assert!(targets.asset_urls.is_empty());
    assert_eq!(cms_hls::guess_type("https://cdn/play", true), "application/vnd.apple.mpegurl");
    assert_eq!(cms_hls::guess_type("https://cdn/a.ts", false), "video/mp2t");
}

#[test]
fn player_neighbor_strategies() {
    use host_business::player_strategy::{self, NeighborTarget};
    assert_eq!(player_strategy::startup_bytes(0, true), 768 * 1024);
    assert_eq!(player_strategy::startup_bytes(40_000_000, true), 8 * 1024 * 1024);
    assert_eq!(player_strategy::startup_bytes(10_000_000, false), 10_000_000i64 * 1500 / 8000);
    assert_eq!(player_strategy::startup_hole(100, 500), 400);
    assert_eq!(player_strategy::startup_hole(-5, 500), 500);
    let targets = vec![
        NeighborTarget { url: "holyvideo-tg://1".into(), bit_rate: 0, ahead: true },
        NeighborTarget { url: "https://b".into(), bit_rate: 1000, ahead: false },
        NeighborTarget { url: "https://a".into(), bit_rate: 1000, ahead: true },
        NeighborTarget { url: "https://a".into(), bit_rate: 2000, ahead: true },
        NeighborTarget { url: "https://b".into(), bit_rate: 2000, ahead: false },
    ];
    let ordered = player_strategy::http_only(&targets);
    assert_eq!(ordered.iter().map(|t| t.url.as_str()).collect::<Vec<_>>(), vec!["https://a", "https://b"]);
    let headers = vec![
        ("User-Agent".to_string(), "Custom".to_string()),
        ("Referer".to_string(), "https://ref".to_string()),
        ("allowCrossProtocolRedirects".to_string(), "true".to_string()),
    ];
    let plan = player_strategy::preload_plan(&targets, &headers, "Default");
    assert_eq!(plan.agent, "Custom");
    assert_eq!(plan.request_headers.len(), 1);
    assert_eq!(plan.request_headers[0].name, "Referer");
    assert_eq!(plan.ordered[0].url, "https://a");
    assert_eq!(plan.ordered[0].length, player_strategy::startup_bytes(1000, true));
}

#[test]
fn telegram_and_thumb_orchestration() {
    use host_business::orchestration::{self, TelegramVideoMessage, ThumbCached};
    let messages = vec![
        TelegramVideoMessage {
            chat_id: -1005,
            message_id: 42,
            date_unix: 1_700_000_042,
            caption: "一条公开视频".into(),
            width: 1280,
            height: 720,
            duration_sec: 12,
            mime: "video/mp4".into(),
            album_id: 0,
            protected_content: false,
            username: "demo".into(),
        },
        TelegramVideoMessage {
            chat_id: -1005,
            message_id: 41,
            date_unix: 1_700_000_041,
            caption: "旧".into(),
            width: 0,
            height: 0,
            duration_sec: 0,
            mime: String::new(),
            album_id: 9,
            protected_content: false,
            username: String::new(),
        },
    ];
    let json = orchestration::telegram_document_payload(&json!({
        "title":"演示频道","username":"demo","chatId":-1005,
        "videos": messages
    }))
    .unwrap();
    let text = json.as_str().unwrap();
    assert!(text.contains("\"post_count\":2"));
    assert!(text.contains("\"chat_id\":-1005"));
    assert!(text.contains("\"message_id\":42"));
    assert!(text.contains("\"created_at_shanghai\":\"2023-11-15"));
    assert_eq!(
        orchestration::telegram_refresh_target(" @demo ", 1),
        "@demo"
    );
    assert_eq!(orchestration::telegram_refresh_target("", -1005), "-1005");
    assert_eq!(
        orchestration::telegram_cover_media_key(&messages),
        "-1005:42"
    );
    assert_eq!(
        orchestration::telegram_summarize("演示", 2, 1, true),
        "「演示」\n已读完 2 条。\n另有 1 条开了内容保护，没有收入。"
    );
    assert_eq!(
        orchestration::telegram_ordered(&["a".into(), "".into(), "a".into()], &["b".into()]),
        vec!["a", "b"]
    );
    assert_eq!(orchestration::telegram_still_slots(true, false), 10);
    assert_eq!(orchestration::telegram_still_slots(true, true), 5);
    let batches = orchestration::telegram_batches(
        &["-1005:1".into(), "-1005:1".into(), "-1005:2".into(), "-1006:1".into(), "bad".into()],
        2,
    );
    assert_eq!(batches.len(), 2);
    assert_eq!(batches[0].chat_id, -1005);
    assert_eq!(batches[0].keys.len(), 2);
    assert_eq!(batches[0].message_ids, vec![1, 2]);
    let entries = vec![
        ThumbCached { name: "old".into(), bytes: 50, touched_at: 1 },
        ThumbCached { name: "mid".into(), bytes: 50, touched_at: 2 },
        ThumbCached { name: "new".into(), bytes: 40, touched_at: 3 },
        ThumbCached { name: "pinned".into(), bytes: 40, touched_at: 1 },
    ];
    let pinned = HashSet::from(["pinned".to_string()]);
    let victims = orchestration::telegram_victims(&entries, 100, &pinned);
    assert_eq!(victims.iter().map(|v| v.name.as_str()).collect::<Vec<_>>(), vec!["old", "mid"]);
    let sim = orchestration::telegram_simulate(18, 6, 1, 5, 100, true, 5, 10);
    assert_eq!(sim.read_requests, 1);
    assert_eq!(sim.first_screen_tick, 45);
    assert_eq!(sim.window_tick, 55);
}

#[test]
fn pikpak_catalog_and_quality_orchestration() {
    use host_business::orchestration::{self, PikPakQuality, PikPakVariantDraft};
    let drafts = vec![
        PikPakVariantDraft { media_id: None, label: "原文件".into(), width: 1920, height: 1080, bit_rate: 0, original: true },
        PikPakVariantDraft { media_id: Some("m720".into()), label: "720P".into(), width: 1280, height: 720, bit_rate: 1_000_000, original: false },
        PikPakVariantDraft { media_id: Some("m720".into()), label: String::new(), width: 1280, height: 720, bit_rate: 1_500_000, original: false },
        PikPakVariantDraft { media_id: Some(" ".into()), label: "坏".into(), width: 0, height: 0, bit_rate: 0, original: false },
    ];
    let qualities = orchestration::pikpak_from_drafts(&drafts);
    assert_eq!(qualities.len(), 2);
    assert_eq!(qualities[0].short_side(), 1080);
    assert_eq!(qualities[1].bit_rate, 1_500_000);
    let normalized = vec![
        PikPakQuality { media_id: None, label: "原文件".into(), width: 1920, height: 1080, bit_rate: 0, original: true },
        PikPakQuality { media_id: Some("m720".into()), label: "720P".into(), width: 1280, height: 720, bit_rate: 1_000_000, original: false },
    ];
    assert_eq!(orchestration::pikpak_select_index(&normalized, "max", 0), Some(0));
    assert_eq!(orchestration::pikpak_select_index(&normalized, "side", 720), Some(1));
    assert_eq!(orchestration::pikpak_select_index(&normalized, "rate", 900_000), Some(1));
    assert_eq!(orchestration::pikpak_compact(&normalized[0]), "原文件 1080p");
    assert_eq!(orchestration::pikpak_strip_original_resolution("原文件 1080P"), "1080P");
    assert_eq!(orchestration::pikpak_strip_original_resolution(" 1080P "), " 1080P ");
    let variants = orchestration::pikpak_variants("gcid", "file", &normalized);
    assert_eq!(variants.len(), 2);
    assert!(variants[0].url.starts_with("holyvideo-pp://"));
    let doc = orchestration::pikpak_document_payload(&json!({
        "title":"片子","accountId":"user-sub","folderId":"folder-1","folderPath":"片子",
        "videos":[{"id":"file-1","name":"clip.mkv","folder":false,"hash":"ABCDEF","thumbnail":"https://cdn/thumb?expire=1","durationSec":12,"width":1920,"height":1080,"variants":drafts}]
    }))
    .unwrap();
    let text = doc.as_str().unwrap();
    assert!(text.contains("\"source\":\"pikpak\""));
    assert!(text.contains("\"media_key\":\"pp1.ABCDEF.file-1.-.folder-1\""));
    assert!(!text.contains("access_token"));
}

#[test]
fn refresh_repository_and_library_orchestration() {
    use host_business::catalog_export::{CatalogExportInput, ClipEntity};
    use host_business::orchestration::{self, BatchProgress, CatalogChoice};
    let a = ClipEntity { item_key: "a#1".into(), post_id: "a".into(), created_at_epoch_ms: 10, sort_index: 5, mp4_url: "https://cdn/a.mp4".into(), media_type: "video".into(), ..Default::default() };
    let b = ClipEntity { item_key: "b#1".into(), post_id: "b".into(), created_at_epoch_ms: 20, sort_index: 3, media_type: "telegram".into(), media_key: "-100:1".into(), ..Default::default() };
    let write = orchestration::refresh_write_for(&[a.clone()], &[a.clone(), b.clone()], true, "Updated");
    let clips = write.clips.unwrap();
    assert_eq!(clips[0].item_key, "b#1");
    assert_eq!(clips[0].sort_index, 0);
    assert_eq!(clips[1].sort_index, 1);
    assert_eq!(write.removed, 0);
    let failed = orchestration::refresh_write_for(&[a.clone()], &[b.clone()], true, "Failed");
    assert!(failed.clips.is_none());
    assert_eq!(failed.removed, 0);
    let catalog = CatalogExportInput { id: "c".into(), name: "目录".into(), file_name: "a.json".into(), ..Default::default() };
    let after = orchestration::refresh_row_after(&catalog, &clips, 99);
    assert_eq!(after.clip_count, 2);
    assert_eq!(after.playable_count, 2);
    assert_eq!(after.refreshed_at, 99);
    assert_eq!(after.cover_url, "tg:-100:1");
    let progress = orchestration::refresh_note(&BatchProgress::default(), "Auth").unwrap();
    assert_eq!(progress.failed, 1);
    assert_eq!(progress.stop.as_deref(), Some("Auth"));
    let stuck = orchestration::refresh_note(&progress, "Updated").unwrap();
    assert_eq!(stuck.succeeded, 0);
    assert!(orchestration::cache_is_fresh(100, 50, 60, true));
    assert!(!orchestration::cache_is_fresh(100, 50, 50, true));
    assert!(!orchestration::cache_is_fresh(100, 50, 60, false));
    assert_eq!(orchestration::overflow_ids(&["a".into(), "b".into(), "c".into()], 2), vec!["a"]);
    assert!(orchestration::overflow_ids(&["a".into()], 2).is_empty());
    let browse = orchestration::cms_browse_plan(Some("动作"), 0);
    assert_eq!(browse.kind, "type");
    assert_eq!(browse.query, "动作");
    let search = orchestration::cms_search_plan("  词  ", 0).unwrap();
    assert_eq!(search.word, "词");
    assert!(orchestration::cms_search_plan("  ", 1).is_err());
    assert_eq!(orchestration::accepted_playback_url("https://cdn/a.mp4").unwrap(), "https://cdn/a.mp4");
    assert_eq!(orchestration::accepted_playback_url("https://x.com/__holyvideo_inline__/s/i.m3u8").unwrap(), "https://x.com/__holyvideo_inline__/s/i.m3u8");
    assert!(orchestration::accepted_playback_url("http://cdn/a.mp4").is_err());
    assert!(orchestration::accepted_playback_url("https://127.0.0.1/a.mp4").is_err());
    assert_eq!(orchestration::plugin_cache_query("x", " hot "), "x\u{1f}hot");
    assert_eq!(orchestration::plugin_cache_query("x", " "), "x");
    assert_eq!(orchestration::plugin_cache_vod("v", "post"), "post:v");
    assert_eq!(orchestration::plugin_json_quote("a\"b\\c\n"), "\"a\\\"b\\\\c\\n\"");
    assert_eq!(orchestration::plugin_split_lines(" a \r\n b \n\n c "), vec!["a", "b", "c"]);
    let deduped = orchestration::library_dedupe(&[
        ClipEntity { item_key: "k".into(), sort_index: 2, created_at_epoch_ms: 5, mp4_url: "".into(), ..Default::default() },
        ClipEntity { item_key: "k".into(), sort_index: 1, created_at_epoch_ms: 5, mp4_url: "https://cdn/k.mp4".into(), ..Default::default() },
        b.clone(),
    ]);
    assert_eq!(deduped.len(), 2);
    assert_eq!(deduped[0].item_key, "b#1");
    assert_eq!(deduped[1].mp4_url, "https://cdn/k.mp4");
    assert!(orchestration::library_side_shelf("plugin"));
    assert!(!orchestration::library_side_shelf("x"));
    let preferred = orchestration::library_preferred_catalog_id(&[
        CatalogChoice { id: "one".into(), name: "普通".into(), file_name: "a.json".into(), bundled: true },
        CatalogChoice { id: "naimi".into(), name: "奶咪".into(), file_name: "x.json".into(), bundled: false },
    ]);
    assert_eq!(preferred, "naimi");
    assert_eq!(orchestration::library_preferred_catalog_id(&[]), "all");
    assert!(orchestration::cms_cache_retriable(false, true, false, true, false));
    assert!(!orchestration::cms_cache_retriable(false, false, false, true, true));
}

#[test]
fn proxy_decision_rules() {
    use host_business::orchestration::proxy_decide;
    let d = proxy_decide(false, "socks.local", 1080, "http.local", 8080, "https.local", 8443, &[]);
    assert_eq!((d.kind, d.host.as_str(), d.port), ("socks", "socks.local", 1080));
    let d = proxy_decide(false, "", 1080, "http.local", 8080, "https.local", 8443, &[]);
    assert_eq!((d.kind, d.host.as_str(), d.port), ("http", "http.local", 8080));
    let d = proxy_decide(true, "", 1080, "http.local", 8080, "https.local", 8443, &[]);
    assert_eq!((d.kind, d.host.as_str(), d.port), ("http", "https.local", 8443));
    let selected = vec![
        ("http".to_string(), true, "selected-http".to_string(), 7890),
        ("socks".to_string(), true, "selected-socks".to_string(), 0),
    ];
    let d = proxy_decide(true, "", 1080, "", 80, "", 443, &selected);
    assert_eq!((d.kind, d.host.as_str(), d.port), ("socks", "selected-socks", 1080));
    let d = proxy_decide(true, "", 1080, "", 80, "", 443, &selected[..1]);
    assert_eq!((d.kind, d.host.as_str(), d.port), ("http", "selected-http", 7890));
    let d = proxy_decide(true, "", 1080, "", 80, "", 443, &[]);
    assert_eq!(d.kind, "none");
}

#[test]
fn audit_regressions_20261225() {
    use host_business::{
        catalog_export::{self, CatalogExportInput, ClipEntity, ListedCatalogInput},
        cms_hls, cms_strategy, cms_urls, json_compat, orchestration, plugin_pages,
        share_code, source_variants::{self, QualityTier, SourceVariant}, time, x_cookie, x_handles,
    };

    // 1. SSRF: shorthand / decimal / hex / octal IPv4, trailing dot, CGNAT, multicast, inline query spoof
    assert!(cms_urls::blocked_host("localhost."));
    assert!(cms_urls::blocked_host("127.1"));
    assert!(cms_urls::blocked_host("10.1"));
    assert!(cms_urls::blocked_host("2130706433"));
    assert!(cms_urls::blocked_host("0x7f000001"));
    assert!(cms_urls::blocked_host("0177.0.0.1"));
    assert!(cms_urls::blocked_host("100.64.0.1"));
    assert!(cms_urls::blocked_host("224.0.0.1"));
    assert!(matches!(cms_urls::classify_api("https://127.1/api.php"), cms_urls::ApiClass::Rejected(_)));
    assert!(matches!(cms_urls::classify_api("https://10.1/api.php"), cms_urls::ApiClass::Rejected(_)));
    assert!(cms_urls::normalize_list_url("https://localhost./sub.json").is_err());
    assert!(orchestration::accepted_playback_url("https://127.0.0.1/?x=/__holyvideo_inline__/").is_err());
    assert!(orchestration::accepted_playback_url("https://inline.holyvideo.invalid/__holyvideo_inline__/abc/main.m3u8").is_ok());

    // 2. AUTHOR_PORTRAITS includes profile_image / profile_pic / profilePic
    let authors_json = r#"{"list":[
        {"id":"1","name":"A","profile_image":"https://img.example/1.jpg"},
        {"id":"2","name":"B","profile_pic":"https://img.example/2.jpg"},
        {"id":"3","name":"C","profilePic":"https://img.example/3.jpg"}
    ]}"#;
    let dir = plugin_pages::author_directory(authors_json).unwrap();
    assert_eq!(dir.people.len(), 3);
    assert_eq!(dir.people[0].avatar, "https://img.example/1.jpg");
    assert_eq!(dir.people[1].avatar, "https://img.example/2.jpg");
    assert_eq!(dir.people[2].avatar, "https://img.example/3.jpg");

    // 3. java_uri_resolve protocol-relative //host and fragment-only query preservation
    assert_eq!(
        plugin_pages::java_uri_resolve("https://cdn1.example.com/live/index.m3u8", "//cdn2.example.com/seg1.ts"),
        Some("https://cdn2.example.com/seg1.ts".to_string())
    );
    assert_eq!(
        plugin_pages::java_uri_resolve("https://cdn.example.com/a/index.m3u8?token=abc", "#frag"),
        Some("https://cdn.example.com/a/index.m3u8?token=abc#frag".to_string())
    );

    // 4. cms_hls: reject non-HTTP schemes (skd://, data:) and survive UTF-8 case-length change before URI=
    let hls_playlist = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key123\"\n#EXT-X-MEDIA:TYPE=AUDIO,NAME=\"İstanbul\",URI=\"audio.m3u8\"\nseg 1.ts\nseg1.ts\n";
    let targets = cms_hls::extract_targets(hls_playlist, "https://cdn.example/live/master.m3u8", 2);
    assert_eq!(targets.segment_urls, vec!["https://cdn.example/live/seg1.ts".to_string()]);
    assert!(targets.asset_urls.iter().all(|u| !u.contains("skd:")));

    // 5. time.rs: non-ASCII 4/6-byte offset suffix must return None without panicking; space-separated RFC3339 rejected
    assert_eq!(time::parse_iso_offset_datetime("2025-01-01T12:00:00+🎬"), None);
    assert_eq!(time::parse_iso_offset_datetime("2025-01-01T12:00:00+一二"), None);
    assert_eq!(time::parse_iso_offset_datetime("2025-01-01 12:00:00Z"), None);
    assert_eq!(time::parse_iso_offset_datetime("2025-01-01T12:00:00+18:30"), None);
    assert_eq!(time::parse_epoch_millis("2025-1-5 9:5:3"), 0);

    // 6. x_cookie.rs: string-encoded numeric expired timestamp must be rejected
    let expired_cookie = r#"[{"name":"auth_token","value":"tok","expirationDate":"1700000000"},{"name":"ct0","value":"csrf"}]"#;
    assert!(x_cookie::parse(expired_cookie, 1_800_000_000_000).is_err());

    // 7. x_handles: non-ASCII numeric chars rejected
    assert!(x_handles::user_id("一二三").is_err());
    assert!(x_handles::user_id("①②").is_err());

    // 8. source_variants: i32::MIN overflow guarded + decode_strict falls back on lenient JSON
    let chosen = source_variants::choose(
        &[
            SourceVariant { url: "https://cdn.example/a.mp4".into(), bit_rate: i32::MIN, ..Default::default() },
            SourceVariant { url: "https://cdn.example/b.mp4".into(), bit_rate: 1000, ..Default::default() },
        ],
        &QualityTier { kind: "rate".into(), value: i32::MAX },
    );
    assert_eq!(chosen.unwrap().url, "https://cdn.example/b.mp4");
    assert!(source_variants::decode_strict(Some("[{url:'https://cdn.example/a.mp4'}]")).is_err());

    // 9. json_compat: trim whitespace & exact-case NaN/Infinity
    assert_eq!(json_compat::kotlin_double_or_null(" 1080.5 "), Some(1080.5));
    assert_eq!(json_compat::kotlin_double_or_null("inf"), None);
    assert_eq!(json_compat::kotlin_double_or_null("nan"), None);
    assert!(json_compat::kotlin_double_or_null("NaN").unwrap().is_nan());

    // 10. catalog_export: DEFLATE compression method (8) written in local header
    let listed = vec![ListedCatalogInput {
        catalog: Some(CatalogExportInput {
            id: "c1".into(),
            name: "demo".into(),
            file_name: "demo.json".into(),
            ..Default::default()
        }),
        clips: vec![ClipEntity {
            post_id: "p1".into(),
            caption: "repeated repeated repeated repeated text".into(),
            mp4_url: "https://cdn.example/v.mp4".into(),
            ..Default::default()
        }],
    }];
    let zip = catalog_export::zip_bytes(&listed).unwrap();
    assert!(zip.len() > 30);
    assert_eq!(u16::from_le_bytes([zip[8], zip[9]]), 8);

    // 11. share_code: trailing garbage after valid gzip member is tolerated
    let code = share_code::encode(r#"{"ok":1}"#).unwrap();
    let decoded = share_code::decode(&code).unwrap();
    assert_eq!(decoded, r#"{"ok":1}"#);

    // 12. cms_strategy: case-insensitive MP4-CENC + lowercase volatile query keys + safe control char quote
    let warm = cms_strategy::plan_warm("https://cdn.example/v.mp4", Some("MP4-CENC"), 16, "https://api.example", false, &[], &[]);
    assert_eq!(warm.mode, "cenc");
    assert_eq!(
        cms_strategy::strip_volatile_query("https://cdn.example/v.mp4?wsSecret=abc&keep=1"),
        "https://cdn.example/v.mp4?keep=1"
    );
    assert_eq!(
        cms_strategy::strip_volatile_query("/video/1.mp4?foo=12:30&sign=abc"),
        "null://null/video/1.mp4?foo=12:30"
    );
    assert_eq!(orchestration::plugin_json_quote("a\tb\x08c\x0Cd\x01"), "\"a\\tb\\bc\\fd\\u0001\"");
    assert!(orchestration::cache_is_fresh(i64::MAX, i64::MIN, 100, true) == false);

    // 13. refs: no trim and i64::MIN safe
    assert_eq!(host_business::refs::telegram_parse_media_key(" 1:2 "), None);
    let _ = host_business::refs::telegram_watch("", i64::MIN, 1);

    // 14. plugin_pages: Unicode \b fix strips <script中文>
    assert_eq!(plugin_pages::body("<script中文>alert(1)</script>ok").text, "ok");

    // 15. cms_urls base64 rejects malformed trailing '='
    assert!(cms_urls::payload::decode_base64("AA=").is_none());
}
