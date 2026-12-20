use std::ffi::{CStr, CString};
use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use hv_core::*;
use serde_json::{json, Value};

fn c_string(value: &str) -> CString {
    CString::new(value).unwrap()
}

fn take_string(pointer: *mut std::os::raw::c_char) -> String {
    assert!(!pointer.is_null(), "ffi returned null string");
    let text = unsafe { CStr::from_ptr(pointer) }
        .to_str()
        .unwrap()
        .to_string();
    hv_string_free(pointer);
    text
}

fn last_error() -> String {
    take_string(hv_last_error())
}

fn call(handle: u64, method: &str, payload: Value) -> Value {
    let method_c = c_string(method);
    let payload_c = c_string(&payload.to_string());
    let pointer = hv_session_call(handle, method_c.as_ptr(), payload_c.as_ptr());
    let text = take_string(pointer);
    serde_json::from_str(&text).unwrap()
}

fn call_ok(handle: u64, method: &str, payload: Value) -> Value {
    let envelope = call(handle, method, payload);
    assert_eq!(envelope["ok"], true, "call {} failed: {}", method, envelope);
    assert_eq!(envelope["apiVersion"], 1);
    envelope["value"].clone()
}

#[test]
fn version_session_handles_and_null_safety() {
    assert_eq!(hv_api_version(), 1);
    let version: Value = serde_json::from_str(&take_string(hv_version_json())).unwrap();
    assert_eq!(version["apiVersion"], 1);
    assert_eq!(version["coreVersion"], CORE_VERSION);
    assert_eq!(version["crates"].as_array().unwrap().len(), 8);
    hv_string_free(std::ptr::null_mut());

    let bad_config = c_string("{bad json");
    assert_eq!(hv_session_create(bad_config.as_ptr()), 0);
    let error: Value = serde_json::from_str(&last_error()).unwrap();
    assert_eq!(error["code"], "JSON");

    let empty = c_string("{}");
    let handle = hv_session_create(empty.as_ptr());
    assert!(handle > 0);
    let info: Value = serde_json::from_str(&take_string(hv_session_info(handle))).unwrap();
    assert_eq!(info["ok"], true);
    assert_eq!(info["value"]["apiVersion"], 1);
    let ping = call_ok(handle, "ping", json!({}));
    assert_eq!(ping["pong"], true);
    let caps = call_ok(handle, "capabilities", json!({}));
    assert_eq!(caps["sync"], true);
    assert_eq!(caps["asyncTasks"], true);

    let missing = call(0, "ping", json!({}));
    assert_eq!(missing["ok"], false);
    assert_eq!(missing["apiVersion"], 1);
    assert_eq!(missing["error"]["code"], "NOT_FOUND");

    let env = call(handle, "not.a.method", json!({}));
    assert_eq!(env["ok"], false);
    assert_eq!(env["error"]["code"], "UNSUPPORTED");

    // NULL 指针与非法 UTF-8 不会崩溃
    let null_call = take_string(hv_session_call(handle, std::ptr::null(), std::ptr::null()));
    let null_call: Value = serde_json::from_str(&null_call).unwrap();
    assert_eq!(null_call["ok"], false);
    assert_eq!(null_call["error"]["code"], "INVALID_INPUT");

    assert_eq!(hv_session_destroy(handle), 1);
    assert_eq!(hv_session_destroy(handle), 0);
    let after = call(handle, "ping", json!({}));
    assert_eq!(after["error"]["code"], "NOT_FOUND");
}

#[test]
fn catalog_parse_storage_and_secrets_through_ffi() {
    let config = c_string(r#"{"databasePath":":memory:"}"#);
    let handle = hv_session_create(config.as_ptr());
    assert!(handle > 0);

    let catalog_text = r#"{
      "meta": {"name": "演示目录", "account": "DemoUser", "customMeta": "keep-me"},
      "posts": [{
        "account": "DemoUser",
        "id": "100",
        "url": "https://x.com/DemoUser/status/100",
        "caption": "caption",
        "created_at_shanghai": "2026-02-01 12:00:00",
        "unknownPostField": {"a": 1},
        "videos": [{
          "media_type": "video",
          "media_key": "m1",
          "duration_ms": 15000,
          "duration": "0:15",
          "width": 1280,
          "height": 720,
          "preview_image_url": "https://pbs.twimg.com/a.jpg",
          "best_mp4_url": "https://video.twimg.com/a.mp4",
          "best_mp4_bit_rate": 1200000,
          "customVideoField": "keep-video",
          "variants": [{"url": "https://video.twimg.com/a.mp4", "width": 1280, "height": 720, "bitRate": 1200000, "contentType": "video/mp4", "customVariant": 7}]
        }]
      }]
    }"#;
    let parsed = call_ok(handle, "catalog.parse", json!({"text": catalog_text}));
    assert_eq!(parsed["postCount"], 1);
    assert_eq!(parsed["videoCount"], 1);
    assert_eq!(parsed["clipCount"], 1);
    assert_eq!(parsed["playableCount"], 1);
    assert_eq!(parsed["catalog"]["meta"]["customMeta"], "keep-me");
    assert_eq!(
        parsed["catalog"]["posts"][0]["unknownPostField"]["a"],
        1
    );
    assert_eq!(
        parsed["catalog"]["posts"][0]["videos"][0]["customVideoField"],
        "keep-video"
    );
    assert_eq!(
        parsed["catalog"]["posts"][0]["videos"][0]["variants"][0]["customVariant"],
        7
    );
    assert!(parsed["canonicalJson"]
        .as_str()
        .unwrap()
        .contains("keep-video"));

    let clips = call_ok(handle, "catalog.build_clips", json!({"text": catalog_text}));
    assert_eq!(clips["clips"].as_array().unwrap().len(), 1);
    assert_eq!(clips["clips"][0]["mp4Url"], "https://video.twimg.com/a.mp4");
    assert_eq!(clips["duplicatesSkipped"], 0);

    let invalid = call(
        handle,
        "catalog.parse",
        json!({"text": {"meta": {}, "posts": [
            {"id": "1", "videos": []},
            {"id": "1", "videos": []}
        ]}}),
    );
    assert_eq!(invalid["ok"], false);
    assert_eq!(invalid["error"]["code"], "VALIDATION");

    call_ok(handle, "storage.set_setting", json!({"key": "player_loop", "value": "true"}));
    let setting = call_ok(handle, "storage.get_setting", json!({"key": "player_loop"}));
    assert_eq!(setting["value"], "true");
    let deleted = call_ok(handle, "storage.delete_setting", json!({"key": "player_loop"}));
    assert_eq!(deleted["deleted"], true);

    call_ok(
        handle,
        "storage.upsert_catalog",
        json!({"catalog": {
            "id": "cat-1", "name": "目录", "sourceKind": "imported", "fileName": "a.json",
            "storedPath": "/tmp/a.json", "importedAt": 1, "clipCount": 1, "playableCount": 1,
            "sourcePlatform": "x", "sourceAccounts": "DemoUser", "listOrder": 0
        }}),
    );
    let catalogs = call_ok(handle, "storage.catalogs", json!({}));
    assert_eq!(catalogs.as_array().unwrap().len(), 1);
    assert_eq!(catalogs[0]["id"], "cat-1");
    let catalog = call_ok(handle, "storage.catalog", json!({"id": "cat-1"}));
    assert_eq!(catalog["catalog"]["name"], "目录");
    call_ok(
        handle,
        "storage.upsert_clips",
        json!({"clips": [{
            "catalogId": "cat-1", "itemKey": "100#m1", "postId": "100", "mediaKey": "m1",
            "account": "DemoUser", "postUrl": "https://x.com/DemoUser/status/100", "caption": "c",
            "createdAtShanghai": "2026-02-01 12:00:00", "createdAtEpochMs": 1, "possiblySensitive": false,
            "mediaType": "video", "durationMs": 15000, "durationLabel": "0:15", "width": 1280,
            "height": 720, "previewImageUrl": "", "mp4Url": "https://video.twimg.com/a.mp4",
            "bitRate": 1200000, "sortIndex": 0, "variantsJson": "[]"
        }]}),
    );
    let clips = call_ok(handle, "storage.clips_for_catalog", json!({"catalogId": "cat-1"}));
    assert_eq!(clips.as_array().unwrap().len(), 1);
    assert_eq!(clips[0]["itemKey"], "100#m1");

    call_ok(
        handle,
        "storage.upsert_favorite",
        json!({"favorite": {
            "siteKey": "site", "dramaId": "d1", "title": "剧", "coverUrl": "", "rating": "9",
            "categoryTag": "tag", "totalEpisodes": 12, "finished": 0, "stream": "", "createdAt": 5
        }}),
    );
    let favorites = call_ok(handle, "storage.favorites", json!({}));
    assert_eq!(favorites.as_array().unwrap().len(), 1);
    call_ok(
        handle,
        "storage.upsert_history",
        json!({"history": {
            "siteKey": "site", "dramaId": "d1", "title": "剧", "coverUrl": "", "episodeIndex": 0,
            "episodeTitle": "第1集", "lineIndex": 0, "lineName": "线路", "totalEpisodes": 12,
            "positionMs": 1000, "durationMs": 60000, "lastWatchedAt": 9, "stream": "", "score": "",
            "categoryTag": "tag", "finished": 0
        }}),
    );
    let history = call_ok(handle, "storage.history", json!({}));
    assert_eq!(history[0]["positionMs"], 1000);
    call_ok(
        handle,
        "storage.upsert_plugin_source",
        json!({"source": {
            "catalogId": "plugin.demo", "manifestId": "com.example.demo", "version": "1.0.0",
            "apiVersion": "1", "capabilities": "{}", "origins": "https://example.com",
            "mediaOrigins": "", "publishOrigins": "", "updateUrls": "", "installedAt": 1,
            "sourceUrl": "", "previousVersion": "", "activeOrigin": "", "coverAlgorithm": "",
            "coverKey": "", "coverIv": ""
        }}),
    );
    let sources = call_ok(handle, "storage.plugin_sources", json!({}));
    assert_eq!(sources[0]["manifestId"], "com.example.demo");
    call_ok(
        handle,
        "storage.delete_plugin_source",
        json!({"catalogId": "plugin.demo"}),
    );

    call_ok(
        handle,
        "secrets.set",
        json!({"service": "holyvideo.x.cookies", "account": "alice", "secret": "auth_token=abc"}),
    );
    let secret = call_ok(
        handle,
        "secrets.get",
        json!({"service": "holyvideo.x.cookies", "account": "alice"}),
    );
    assert_eq!(secret["found"], true);
    assert!(!secret["secretBase64"].as_str().unwrap().is_empty());
    let removed = call_ok(
        handle,
        "secrets.delete",
        json!({"service": "holyvideo.x.cookies", "account": "alice"}),
    );
    assert_eq!(removed["deleted"], true);
    let gone = call_ok(
        handle,
        "secrets.get",
        json!({"service": "holyvideo.x.cookies", "account": "alice"}),
    );
    assert_eq!(gone["found"], false);

    assert_eq!(hv_session_destroy(handle), 1);
}

#[test]
fn plugin_and_async_task_through_ffi() {
    let config = c_string("{}");
    let handle = hv_session_create(config.as_ptr());
    assert!(handle > 0);
    let script = r#"
Park.register({
  key: 'ffi', name: 'FFI Plugin', version: '1.0.0', type: 'video', category: 'jav',
  homepage: 'https://example.com', domains: ['example.com'], network: {mode: 'native'},
  defaultFeed: 'home', feeds: [{key: 'home', label: '首页'}],
  capabilities: {search: true, detail: true, videos: true},
  async feed(key, request) {
    return {items: [{id: 'w1', title: '作品一'}], page: request.page || 1, hasNext: false};
  },
  async search(request) {
    return {items: [{id: 'w2', title: String(request.keyword || '')}], page: 1, hasNext: false};
  },
  async detail(id) {
    return {id: id, title: '详情-' + id, tags: ['标签']};
  },
  async videos(id, episodeId) {
    return [{url: 'https://cdn.example/' + id + '.m3u8', label: '原画', quality: 1080,
             format: 'hls', preferred: true, headers: {Referer: 'https://example.com/' + episodeId}}];
  }
});
"#;
    let loaded = call_ok(handle, "plugin.load", json!({"key": "ffi", "script": script}));
    assert_eq!(loaded["manifest"]["name"], "FFI Plugin");
    assert_eq!(loaded["manifest"]["key"], "ffi");
    assert_eq!(loaded["manifest"]["capabilities"]["videos"], true);
    let manifest = call_ok(handle, "plugin.manifest", json!({"key": "ffi"}));
    assert_eq!(manifest["version"], "1.0.0");
    let feed = call_ok(handle, "plugin.feed", json!({"key": "ffi", "feed": "home", "request": {"page": 2}}));
    assert_eq!(feed["page"], 2);
    assert_eq!(feed["items"][0]["title"], "作品一");
    let search = call_ok(handle, "plugin.search", json!({"key": "ffi", "request": {"keyword": "abc"}}));
    assert_eq!(search["items"][0]["id"], "w2");
    let detail = call_ok(handle, "plugin.detail", json!({"key": "ffi", "id": "w1"}));
    assert_eq!(detail["title"], "详情-w1");
    let videos = call_ok(handle, "plugin.videos", json!({"key": "ffi", "id": "w1", "episodeId": "ep1"}));
    assert_eq!(videos[0]["url"], "https://cdn.example/w1.m3u8");
    assert_eq!(videos[0]["preferred"], true);
    assert_eq!(videos[0]["headers"]["Referer"], "https://example.com/ep1");

    let missing = call(handle, "plugin.invoke", json!({"key": "missing", "path": "detail", "args": ["x"]}));
    assert_eq!(missing["ok"], false);
    assert_eq!(missing["error"]["code"], "NOT_FOUND");

    // 异步任务：提交 -> 轮询直到 done
    let method = c_string("plugin.detail");
    let payload = c_string(&json!({"key": "ffi", "id": "task-1"}).to_string());
    let task = hv_task_submit(handle, method.as_ptr(), payload.as_ptr());
    assert!(task > 0);
    let mut result = Value::Null;
    for _ in 0..200 {
        let poll = take_string(hv_task_poll(task));
        let value: Value = serde_json::from_str(&poll).unwrap();
        if value["state"] == "done" || value["state"] == "failed" {
            result = value;
            break;
        }
        std::thread::sleep(Duration::from_millis(5));
    }
    assert_eq!(result["state"], "done", "task result: {}", result);
    assert_eq!(result["ok"], true);
    assert_eq!(result["value"]["title"], "详情-task-1");
    // 已完成任务不可取消
    assert_eq!(hv_task_cancel(task), 0);
    let missing_poll: Value = serde_json::from_str(&take_string(hv_task_poll(999_999))).unwrap();
    assert_eq!(missing_poll["ok"], false);
    assert_eq!(missing_poll["error"]["code"], "NOT_FOUND");

    let unloaded = call_ok(handle, "plugin.unload", json!({"key": "ffi"}));
    assert_eq!(unloaded["unloaded"], true);
    assert_eq!(hv_session_destroy(handle), 1);
}

#[test]
fn pikpak_telegram_and_x_parsers_through_ffi() {
    let config = c_string("{}");
    let handle = hv_session_create(config.as_ptr());
    assert!(handle > 0);

    let share = call_ok(
        handle,
        "pikpak.parse_share_link",
        json!({"text": "https://mypikpak.com/s/abc12345?pass_code=Xy9"}),
    );
    assert_eq!(share["shareId"], "abc12345");
    assert_eq!(share["passCode"], "Xy9");
    assert_eq!(share["canonicalUrl"], "https://mypikpak.com/s/abc12345?pass_code=Xy9");

    let files_json = json!({
        "files": [{
            "kind": "drive#file", "id": "file-1", "name": "clip.mkv", "size": "1024",
            "file_extension": "mkv", "mime_type": "video/x-matroska", "hash": "ABCDEF",
            "params": {"duration": "12", "width": "1920", "height": "1080"},
            "medias": [{"media_id": "", "is_origin": true, "video": {"width": 1920, "height": 1080}}]
        }],
        "next_page_token": "p2"
    });
    let files = call_ok(handle, "pikpak.parse_files", json!({"json": files_json}));
    assert_eq!(files["files"][0]["id"], "file-1");
    assert_eq!(files["files"][0]["variants"][0]["original"], true);
    assert_eq!(files["nextPageToken"], "p2");

    let detail_json = json!({
        "kind": "drive#file", "id": "file-1", "name": "clip.mkv", "hash": "ABCDEF",
        "links": {"application/octet-stream": {"url": "https://cdn.example/original.mp4"}},
        "medias": [{"media_id": "m1080", "resolution_name": "1080P",
                    "video": {"width": 1920, "height": 1080, "bit_rate": 2000000},
                    "link": {"url": "https://cdn.example/1080.mp4"}}]
    });
    let detail = call_ok(handle, "pikpak.parse_detail", json!({"json": detail_json}));
    assert_eq!(detail["downloadUrl"], "https://cdn.example/original.mp4");
    assert_eq!(detail["medias"][0]["url"], "https://cdn.example/1080.mp4");

    let share_info = call_ok(
        handle,
        "pikpak.parse_share_info",
        json!({"json": {"share_status": "OK", "title": "分享", "files": [{"id": "f1", "name": "a.mp4"}]}}),
    );
    assert_eq!(share_info["shareStatus"], "OK");
    assert_eq!(share_info["files"][0]["id"], "f1");

    let document = call_ok(
        handle,
        "pikpak.catalog_document",
        json!({
            "title": "片子", "accountId": "user-sub", "folderId": "folder-1", "folderPath": "片子",
            "videos": [{
                "id": "file-1", "name": "clip.mkv", "hash": "ABCDEF", "durationSec": 12,
                "width": 1920, "height": 1080,
                "variants": [{"mediaId": "", "label": "原文件", "width": 1920, "height": 1080, "original": true}]
            }]
        }),
    );
    let text = document["json"].as_str().unwrap();
    assert!(text.contains("\"source\":\"pikpak\""));
    assert!(!text.contains("best_mp4_url"));
    assert!(!text.contains("access_token"));
    let parsed_doc: Value = serde_json::from_str(text).unwrap();
    assert_eq!(parsed_doc["meta"]["folder_id"], "folder-1");
    assert_eq!(parsed_doc["posts"][0]["videos"][0]["media_type"], "pikpak");

    let link = call_ok(handle, "telegram.links", json!({"input": "https://t.me/c/555/9"}));
    assert_eq!(link["chatId"], -(1_000_000_000_000_i64 + 555));
    let none = call_ok(handle, "telegram.links", json!({"input": "not a link"}));
    assert!(none.is_null());
    let phase = call_ok(handle, "telegram.auth_phase", json!({"name": "authorizationStateWaitPassword"}));
    assert_eq!(phase, "NeedPassword");
    let status = call_ok(handle, "telegram.tdjson_status", json!({}));
    assert!(status.get("loaded").is_some());
    let tg_doc = call_ok(
        handle,
        "telegram.catalog_document",
        json!({
            "title": "频道", "username": "demochan", "chatId": -100,
            "videos": [{
                "chatId": -100, "messageId": 5, "dateUnix": 1_769_918_400_i64,
                "caption": "hi", "width": 1920, "height": 1080, "durationSec": 12,
                "mime": "video/mp4", "albumId": 0, "protectedContent": false,
                "username": "demochan"
            }]
        }),
    );
    let tg_text = tg_doc["json"].as_str().unwrap();
    assert!(tg_text.contains("\"source\":\"telegram\""));
    assert!(tg_text.contains("\"chat_id\":-100"));
    assert!(!tg_text.contains("best_mp4_url"));

    let user_json = json!({"data": {"user": {"result": {"__typename": "User", "rest_id": "111", "legacy": {"screen_name": "DemoUser", "protected": false}}}}});
    let user = call_ok(handle, "x.parse_user", json!({"json": user_json}));
    assert_eq!(user["screenName"], "DemoUser");
    let tweet_result = json!({
        "__typename": "Tweet",
        "rest_id": "1880000000000000001",
        "legacy": {
            "full_text": "hello",
            "created_at": "Sun Feb 01 04:00:00 +0000 2026",
            "extended_entities": {"media": [{
                "type": "video",
                "id_str": "m1",
                "media_url_https": "https://pbs.twimg.com/t.jpg",
                "original_info": {"width": 1280, "height": 720},
                "video_info": {
                    "duration_millis": 15000,
                    "variants": [{
                        "bitrate": 2000000,
                        "content_type": "video/mp4",
                        "url": "https://video.twimg.com/a.mp4"
                    }]
                }
            }]}
        }
    });
    let timeline = json!({
        "data": {"user": {"result": {"timeline_v2": {"timeline": {"instructions": [{
            "entries": [
                {"entryId": "tweet-1", "content": {"itemContent": {"tweet_results": {"result": tweet_result}}}},
                {"entryId": "cursor-bottom-1", "content": {"cursorType": "Bottom", "value": "cursor-2"}}
            ]
        }]}}}}}
    });
    let page = call_ok(handle, "x.parse_timeline", json!({"json": timeline}));
    assert_eq!(page["cursor"], "cursor-2");
    assert_eq!(page["posts"][0]["id"], "1880000000000000001");
    assert_eq!(page["posts"][0]["videos"][0]["variants"][0]["url"], "https://video.twimg.com/a.mp4");
    let tweet = call_ok(
        handle,
        "x.parse_tweet",
        json!({"json": {"data": {"tweetResult": {"result": {
            "__typename": "Tweet", "rest_id": "9",
            "legacy": {"full_text": "external https://t.co/x",
                "entities": {"urls": [{"url": "https://t.co/x", "expanded_url": "https://video.example/v"}]}}
        }}}}}),
    );
    assert_eq!(tweet["id"], "9");
    assert_eq!(tweet["externalUrls"][0], "https://video.example/v");
    assert_eq!(tweet["videos"].as_array().unwrap().len(), 0);

    assert_eq!(hv_session_destroy(handle), 1);
}

struct Upstream {
    addr: std::net::SocketAddr,
    captured: Arc<Mutex<Vec<BTreeMapString>>>,
    shutdown: Arc<AtomicBool>,
    thread: Option<std::thread::JoinHandle<()>>,
}

type BTreeMapString = std::collections::BTreeMap<String, String>;

impl Drop for Upstream {
    fn drop(&mut self) {
        self.shutdown.store(true, Ordering::SeqCst);
        if let Some(thread) = self.thread.take() {
            let _ = thread.join();
        }
    }
}

fn start_upstream() -> Upstream {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let addr = listener.local_addr().unwrap();
    listener.set_nonblocking(true).unwrap();
    let captured = Arc::new(Mutex::new(Vec::new()));
    let shutdown = Arc::new(AtomicBool::new(false));
    let captured_loop = captured.clone();
    let shutdown_loop = shutdown.clone();
    let thread = std::thread::spawn(move || {
        let body = b"hello-proxy";
        while !shutdown_loop.load(Ordering::Relaxed) {
            match listener.accept() {
                Ok((mut stream, _)) => {
                    let _ = handle_upstream(&mut stream, &captured_loop, body);
                }
                Err(error) if error.kind() == std::io::ErrorKind::WouldBlock => {
                    std::thread::sleep(Duration::from_millis(5));
                }
                Err(_) => break,
            }
        }
    });
    Upstream {
        addr,
        captured,
        shutdown,
        thread: Some(thread),
    }
}

fn handle_upstream(
    stream: &mut TcpStream,
    captured: &Arc<Mutex<Vec<BTreeMapString>>>,
    body: &[u8],
) -> std::io::Result<()> {
    stream.set_read_timeout(Some(Duration::from_secs(5)))?;
    let mut buffer = Vec::new();
    let mut chunk = [0u8; 1024];
    loop {
        let read = stream.read(&mut chunk)?;
        if read == 0 {
            return Ok(());
        }
        buffer.extend_from_slice(&chunk[..read]);
        if buffer.windows(4).any(|w| w == b"\r\n\r\n") {
            break;
        }
    }
    let text = String::from_utf8_lossy(&buffer);
    let head = text.split("\r\n\r\n").next().unwrap_or("");
    let mut lines = head.split("\r\n");
    let _request_line = lines.next().unwrap_or("");
    let mut headers = BTreeMapString::new();
    for line in lines {
        if let Some((name, value)) = line.split_once(':') {
            headers.insert(name.trim().to_lowercase(), value.trim().to_string());
        }
    }
    captured.lock().unwrap().push(headers.clone());
    let range = headers.get("range").cloned().unwrap_or_default();
    let (status, response_body, extra) = if range == "bytes=0-4" {
        (206, b"hello".to_vec(), "Content-Range: bytes 0-4/11\r\n")
    } else {
        (200, body.to_vec(), "")
    };
    let head = format!(
        "HTTP/1.1 {} {}\r\nContent-Type: video/mp4\r\nContent-Length: {}\r\n{}Accept-Ranges: bytes\r\nConnection: close\r\n\r\n",
        status,
        if status == 206 { "Partial Content" } else { "OK" },
        response_body.len(),
        extra
    );
    stream.write_all(head.as_bytes())?;
    stream.write_all(&response_body)?;
    stream.flush()
}

#[test]
fn proxy_through_ffi_real_loopback_forwarding() {
    let upstream = start_upstream();
    let config = c_string("{}");
    let handle = hv_session_create(config.as_ptr());
    assert!(handle > 0);
    let started = call_ok(handle, "proxy.start", json!({"port": 0}));
    assert!(started["address"].as_str().unwrap().starts_with("127.0.0.1:"));
    assert_eq!(started["port"].as_u64().unwrap() > 0, true);
    let upstream_url = format!("http://{}/media/clip.mp4", upstream.addr);
    let route = call_ok(
        handle,
        "proxy.add_route",
        json!({
            "url": upstream_url,
            "headers": {
                "Referer": "https://site.example/watch",
                "Cookie": "sid=ffi",
                "User-Agent": "FFIProxy/1.0"
            }
        }),
    );
    let local_url = route["localUrl"].as_str().unwrap().to_string();
    assert!(local_url.starts_with("http://127.0.0.1:"));
    let response = ureq::AgentBuilder::new()
        .build()
        .get(&local_url)
        .set("Range", "bytes=0-4")
        .call()
        .unwrap();
    assert_eq!(response.status(), 206);
    assert_eq!(response.header("content-range"), Some("bytes 0-4/11"));
    let body = response.into_string().unwrap();
    assert_eq!(body, "hello");
    let captured = upstream.captured.lock().unwrap();
    assert_eq!(captured.len(), 1);
    let headers = &captured[0];
    assert_eq!(headers.get("range").map(String::as_str), Some("bytes=0-4"));
    assert_eq!(headers.get("referer").map(String::as_str), Some("https://site.example/watch"));
    assert_eq!(headers.get("cookie").map(String::as_str), Some("sid=ffi"));
    assert_eq!(headers.get("user-agent").map(String::as_str), Some("FFIProxy/1.0"));

    let status = call_ok(handle, "proxy.status", json!({}));
    assert_eq!(status["running"], true);
    assert_eq!(status["routes"], 1);
    let stopped = call_ok(handle, "proxy.stop", json!({}));
    assert_eq!(stopped["stopped"], true);
    let status = call_ok(handle, "proxy.status", json!({}));
    assert_eq!(status["running"], false);
    assert_eq!(hv_session_destroy(handle), 1);
}
