use std::cell::RefCell;
use std::collections::{BTreeMap, VecDeque};
use std::rc::Rc;

use hv_pikpak::{
    parse_file_detail, parse_file_list, parse_share_info, PikPakClient, PikPakConfig,
    PikPakDownloadLink, PikPakError, PikPakHttp, PikPakHttpRequest, PikPakHttpResponse,
    PikPakSession,
};
use serde_json::{json, Value};
use url::Url;

struct ScriptedHttp {
    responses: RefCell<VecDeque<Result<PikPakHttpResponse, PikPakError>>>,
    requests: Rc<RefCell<Vec<PikPakHttpRequest>>>,
}

impl ScriptedHttp {
    fn new(responses: Vec<Result<PikPakHttpResponse, PikPakError>>) -> Self {
        Self {
            responses: RefCell::new(responses.into()),
            requests: Rc::new(RefCell::new(Vec::new())),
        }
    }

    fn log(&self) -> Rc<RefCell<Vec<PikPakHttpRequest>>> {
        self.requests.clone()
    }
}

impl PikPakHttp for ScriptedHttp {
    fn send(&self, request: &PikPakHttpRequest) -> Result<PikPakHttpResponse, PikPakError> {
        self.requests.borrow_mut().push(request.clone());
        self.responses
            .borrow_mut()
            .pop_front()
            .unwrap_or_else(|| Err(PikPakError::network("没有预设响应")))
    }
}

fn ok_response(url: &str, body: Value) -> Result<PikPakHttpResponse, PikPakError> {
    Ok(PikPakHttpResponse::json(200, url, body))
}

fn config() -> PikPakConfig {
    PikPakConfig::new("test-client", "test-secret", "device-1")
        .with_bases("https://user.example", "https://drive.example")
}

#[test]
fn sign_in_list_files_and_detail_request_wrapping() {
    let http = ScriptedHttp::new(vec![
        ok_response(
            "https://user.example/v1/auth/signin",
            json!({
                "access_token": "access-1",
                "refresh_token": "refresh-1",
                "sub": "user-sub",
                "expires_in": 3600,
                "scope": "drive"
            }),
        ),
        ok_response(
            "https://drive.example/drive/v1/files",
            json!({
                "files": [
                    {
                        "kind": "drive#folder",
                        "id": "folder-1",
                        "name": "文件夹",
                        "hash": ""
                    },
                    {
                        "kind": "drive#file",
                        "id": "file-1",
                        "parent_id": "folder-1",
                        "name": "clip.mkv",
                        "size": "1048576",
                        "file_extension": "mkv",
                        "mime_type": "video/x-matroska",
                        "hash": "ABCDEF",
                        "thumbnail_link": "https://thumb.example/a.jpg?expire=9999999999",
                        "params": {"duration": "12", "width": "1920", "height": "1080"},
                        "medias": [
                            {
                                "media_id": "",
                                "media_name": "origin",
                                "is_origin": true,
                                "video": {"width": 1920, "height": 1080, "duration": 12, "bit_rate": 0}
                            },
                            {
                                "media_id": "media-1080",
                                "media_name": "1080p",
                                "resolution_name": "1080P",
                                "video": {"width": 1920, "height": 1080, "duration": 12, "bit_rate": 2000000},
                                "link": {"url": "https://cdn.example/1080.mp4", "token": "t", "expire": "1"}
                            },
                            {
                                "media_id": "not-ready",
                                "resolution_name": "480P",
                                "video": {"width": 854, "height": 480, "duration": 12, "bit_rate": 800000},
                                "link": {"url": ""}
                            }
                        ]
                    }
                ],
                "next_page_token": "page-2",
                "sync_time": "123",
                "version": "v1",
                "version_outdated": false
            }),
        ),
        ok_response(
            "https://drive.example/drive/v1/files/file-1",
            json!({
                "kind": "drive#file",
                "id": "file-1",
                "name": "clip.mkv",
                "size": "1048576",
                "hash": "ABCDEF",
                "web_content_link": "https://cdn.example/original.mp4",
                "links": {
                    "application/octet-stream": {
                        "url": "https://cdn.example/original-signed.mp4",
                        "token": "",
                        "expire": "9999999999"
                    }
                },
                "medias": [
                    {
                        "media_id": "media-1080",
                        "resolution_name": "1080P",
                        "video": {"width": 1920, "height": 1080, "bit_rate": 2000000},
                        "link": {"url": "https://cdn.example/1080-signed.mp4"}
                    }
                ]
            }),
        ),
        ok_response(
            "https://drive.example/drive/v1/files/file-1",
            json!({
                "kind": "drive#file",
                "id": "file-1",
                "name": "clip.mkv",
                "medias": [
                    {
                        "media_id": "media-1080",
                        "resolution_name": "1080P",
                        "video": {"width": 1920, "height": 1080, "bit_rate": 2000000},
                        "link": {"url": "https://cdn.example/1080-signed.mp4"}
                    }
                ]
            }),
        ),
    ]);
    let log = http.log();
    let client = PikPakClient::with_clock(Box::new(http), config(), || 1_000_000);
    let session = client.sign_in("user@example.com", "password-123", None).unwrap();
    assert_eq!(session.access_token, "access-1");
    assert_eq!(session.refresh_token, "refresh-1");
    assert_eq!(session.sub, "user-sub");
    assert_eq!(session.expires_at_millis, 1_000_000 + 3_600_000);
    assert_eq!(client.session().unwrap().access_token, "access-1");

    let list = client
        .list_files("folder-1", "page-1", 50, Some("kind:file"))
        .unwrap();
    assert_eq!(list.files.len(), 2);
    assert!(list.files[0].folder);
    assert_eq!(list.files[1].id, "file-1");
    assert_eq!(list.files[1].size, 1_048_576);
    assert_eq!(list.files[1].hash, "ABCDEF");
    assert_eq!(list.files[1].duration_sec, 12);
    assert_eq!(list.files[1].width, 1920);
    assert_eq!(list.files[1].height, 1080);
    assert_eq!(list.files[1].variants.len(), 2);
    assert!(list.files[1].variants[0].original);
    assert_eq!(list.files[1].variants[1].media_id.as_deref(), Some("media-1080"));
    assert_eq!(list.files[1].variants[1].label, "1080P");
    assert_eq!(list.next_page_token, "page-2");
    assert!(!list.version_outdated);

    let detail = client.get_file_detail("file-1").unwrap();
    assert_eq!(detail.node.id, "file-1");
    assert_eq!(
        detail.download_url().as_deref(),
        Some("https://cdn.example/original.mp4")
    );
    assert_eq!(
        detail.media_url("media-1080").as_deref(),
        Some("https://cdn.example/1080-signed.mp4")
    );
    assert_eq!(
        client.resolve_download_url("file-1", Some("media-1080")).unwrap(),
        "https://cdn.example/1080-signed.mp4"
    );

    let requests = log.borrow();
    assert_eq!(requests.len(), 4);
    let signin = &requests[0];
    assert_eq!(signin.method, "POST");
    assert_eq!(signin.url, "https://user.example/v1/auth/signin");
    assert_eq!(signin.headers.get("X-Client-ID").map(String::as_str), Some("test-client"));
    assert_eq!(signin.headers.get("X-Device-Id").map(String::as_str), Some("device-1"));
    let body: Value = serde_json::from_slice(signin.body.as_ref().unwrap()).unwrap();
    assert_eq!(body["client_id"], "test-client");
    assert_eq!(body["client_secret"], "test-secret");
    assert_eq!(body["grant_type"], "password");
    assert_eq!(body["username"], "user@example.com");
    assert_eq!(body["password"], "password-123");
    assert!(body.get("captcha_token").is_none());

    let listing = &requests[1];
    assert_eq!(listing.method, "GET");
    let url = Url::parse(&listing.url).unwrap();
    assert_eq!(url.path(), "/drive/v1/files");
    let pairs: BTreeMap<String, String> = url.query_pairs().into_owned().collect();
    assert_eq!(pairs.get("parent_id").map(String::as_str), Some("folder-1"));
    assert_eq!(pairs.get("page_token").map(String::as_str), Some("page-1"));
    assert_eq!(pairs.get("limit").map(String::as_str), Some("50"));
    assert_eq!(pairs.get("filters").map(String::as_str), Some("kind:file"));
    assert_eq!(
        listing.headers.get("Authorization").map(String::as_str),
        Some("Bearer access-1")
    );

    let detail_request = &requests[2];
    let url = Url::parse(&detail_request.url).unwrap();
    assert_eq!(url.path(), "/drive/v1/files/file-1");
    let pairs: BTreeMap<String, String> = url.query_pairs().into_owned().collect();
    assert_eq!(pairs.get("thumbnail_size").map(String::as_str), Some("SIZE_LARGE"));
    assert_eq!(pairs.get("with_audit").map(String::as_str), Some("true"));
}

#[test]
fn refresh_is_used_after_401_and_session_is_replaced() {
    let http = ScriptedHttp::new(vec![
        Ok(PikPakHttpResponse::json(
            401,
            "https://drive.example/drive/v1/files",
            json!({"error": "unauthenticated", "error_description": "token expired"}),
        )),
        ok_response(
            "https://user.example/v1/auth/token",
            json!({
                "access_token": "access-2",
                "refresh_token": "refresh-2",
                "sub": "user-sub",
                "expires_in": 7200
            }),
        ),
        ok_response(
            "https://drive.example/drive/v1/files",
            json!({"files": [], "next_page_token": ""}),
        ),
    ]);
    let client = PikPakClient::with_clock(Box::new(http), config(), || 2_000_000);
    client.set_session(Some(PikPakSession {
        access_token: "access-1".into(),
        refresh_token: "refresh-1".into(),
        sub: "user-sub".into(),
        expires_at_millis: 0,
        profile_id: "test-client".into(),
        device_id: "device-1".into(),
        scope: String::new(),
    }));
    let list = client.list_files("root", "", 10, None).unwrap();
    assert!(list.files.is_empty());
    let session = client.session().unwrap();
    assert_eq!(session.access_token, "access-2");
    assert_eq!(session.refresh_token, "refresh-2");
    assert_eq!(session.expires_at_millis, 2_000_000 + 7_200_000);
    assert!(session.is_expired(session.expires_at_millis));
    assert!(!session.is_expired(2_000_000));
}

#[test]
fn share_info_and_share_files_parse_responses() {
    let http = ScriptedHttp::new(vec![
        ok_response(
            "https://drive.example/drive/v1/share",
            json!({
                "share_status": "OK",
                "share_status_text": "ok",
                "pass_code_token": "token-1",
                "title": "分享标题",
                "file_num": "1",
                "expiration_at": "2026-12-31T00:00:00Z",
                "owner": {"id": "owner-1"},
                "files": [{"kind": "drive#file", "id": "file-1", "name": "a.mp4", "hash": "H"}],
                "next_page_token": "n1",
                "forbid_follow": true
            }),
        ),
        ok_response(
            "https://drive.example/drive/v1/share/detail",
            json!({
                "share_status": "OK",
                "files": [{"kind": "drive#file", "id": "file-2", "name": "b.mp4", "hash": "H2"}],
                "next_page_token": ""
            }),
        ),
    ]);
    let client = PikPakClient::new(Box::new(http), config());
    let info = client.share_info("share-1234", Some("abcd")).unwrap();
    assert_eq!(info.share_status, "OK");
    assert_eq!(info.pass_code_token, "token-1");
    assert_eq!(info.title, "分享标题");
    assert_eq!(info.file_num, "1");
    assert_eq!(info.owner_id, "owner-1");
    assert_eq!(info.files.len(), 1);
    assert_eq!(info.files[0].id, "file-1");
    assert_eq!(info.next_page_token, "n1");
    assert!(info.forbid_follow);
    let files = client
        .share_files("share-1234", "token-1", "", "", 100)
        .unwrap();
    assert_eq!(files.files.len(), 1);
    assert_eq!(files.files[0].id, "file-2");
    assert_eq!(files.next_page_token, "");
}

#[test]
fn errors_redact_secrets_and_flag_captcha() {
    let http = ScriptedHttp::new(vec![Ok(PikPakHttpResponse::json(
        400,
        "https://user.example/v1/auth/signin",
        json!({
            "error": "captcha_required",
            "error_description": "access_token=LEAKED captcha verification required"
        }),
    ))]);
    let client = PikPakClient::new(Box::new(http), config());
    let error = client.sign_in("user", "pw", None).unwrap_err();
    assert!(error.captcha_required);
    assert!(!error.message.contains("LEAKED"));
    assert!(error.message.contains("redacted"));
    assert_eq!(
        hv_pikpak::PikPakErrors::user_message(&error),
        "需要验证后才能继续。请先在 PikPak 里完成验证，再回到这里点登录。这里没有官方登录页。"
    );
    let network = PikPakError::network("offline");
    assert_eq!(hv_pikpak::PikPakErrors::user_message(&network), "网络没有连上。");
    let secret = PikPakError::new("bad password=hunter2");
    assert_eq!(
        hv_pikpak::PikPakErrors::user_message(&secret),
        "没有完成。请重试。"
    );
    let cleaned = PikPakError::new("http://example/a@b token").message;
    assert_eq!(
        hv_pikpak::PikPakErrors::scan_detail(&PikPakError::new(cleaned)),
        "PikPakError"
    );
    let info = PikPakError::new("refresh_token=invalid value");
    assert!(hv_pikpak::PikPakSecrets::redact(&info.message).contains("redacted"));
    assert!(!hv_pikpak::PikPakSecrets::redact(&info.message).contains("invalid"));
}

#[test]
fn parse_helpers_reject_malformed_objects() {
    assert!(parse_file_list(&json!([])).is_err());
    assert!(parse_file_detail(&json!({"name": "x"})).is_err());
    assert!(parse_share_info(&json!(null)).is_err());
    let detail = parse_file_detail(&json!({
        "id": "f",
        "name": "clip.mp4",
        "links": {"origin": {"url": "https://cdn.example/o.mp4"}}
    }))
    .unwrap();
    assert_eq!(
        detail.download_url().as_deref(),
        Some("https://cdn.example/o.mp4")
    );
    let empty = parse_file_list(&json!({"files": []})).unwrap();
    assert!(empty.files.is_empty());
    let link: PikPakDownloadLink = PikPakDownloadLink::default();
    assert!(link.url.is_empty());
}
