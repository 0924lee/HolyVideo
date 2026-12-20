use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

use hv_plugin::{
    HostHttpClient, HostHttpError, HostHttpRequest, HostHttpResponse, ParkEngine, ParkVideo,
    PluginError, PluginPlayInfo,
};
use serde_json::{json, Value};
use url::Url;

struct MockHttp {
    requests: Mutex<Vec<HostHttpRequest>>,
    handler: Box<dyn Fn(&HostHttpRequest) -> Result<HostHttpResponse, HostHttpError> + Send + Sync>,
}

impl MockHttp {
    fn new(
        handler: impl Fn(&HostHttpRequest) -> Result<HostHttpResponse, HostHttpError> + Send + Sync + 'static,
    ) -> Arc<Self> {
        Arc::new(Self {
            requests: Mutex::new(Vec::new()),
            handler: Box::new(handler),
        })
    }

    fn requests(&self) -> Vec<HostHttpRequest> {
        self.requests.lock().unwrap().clone()
    }
}

impl HostHttpClient for MockHttp {
    fn request(&self, request: &HostHttpRequest) -> Result<HostHttpResponse, HostHttpError> {
        self.requests.lock().unwrap().push(request.clone());
        (self.handler)(request)
    }
}

fn html_response(url: &str, html: &str) -> Result<HostHttpResponse, HostHttpError> {
    Ok(HostHttpResponse {
        status: 200,
        url: url.to_string(),
        headers: BTreeMap::from([("content-type".to_string(), "text/html; charset=utf-8".to_string())]),
        body: html.as_bytes().to_vec(),
    })
}

fn json_response(url: &str, value: Value) -> Result<HostHttpResponse, HostHttpError> {
    Ok(HostHttpResponse {
        status: 200,
        url: url.to_string(),
        headers: BTreeMap::from([("content-type".to_string(), "application/json".to_string())]),
        body: value.to_string().into_bytes(),
    })
}

fn demo_script() -> &'static str {
    r#"
Park.register({
  key: 'demo', name: 'Demo Site', version: '1.0.0', type: 'video', category: 'jav',
  homepage: 'https://example.com', domains: ['example.com'], network: {mode: 'native'},
  defaultFeed: 'home',
  feeds: [{key: 'home', label: '首页'}],
  capabilities: {search: true, detail: true, videos: true},
  async init() {
    this.store.set('inited', 'yes');
    return {ok: true};
  },
  async feed(key, request) {
    if (key !== 'home') throw Park.error('CONFIG', '未知列表');
    const page = Number(request.page) || 1;
    const response = await this.http.get('https://example.com/home', {params: {page: page}});
    const doc = Park.html.parse(response.body);
    const items = [];
    for (const card of doc.querySelectorAll('article.item')) {
      const link = card.querySelector('a[data-id]');
      const titleNode = card.querySelector('.title');
      if (!link || !titleNode) continue;
      const img = card.querySelector('img');
      const durationNode = card.querySelector('.duration');
      items.push({
        id: link.getAttribute('data-id'),
        title: Park.html.text(titleNode),
        cover: img ? img.getAttribute('src') : '',
        duration: durationNode ? Park.html.text(durationNode) : ''
      });
    }
    const host = new URL(response.url || 'https://example.com/home').hostname;
    return {items: items, page: page, hasNext: doc.querySelector('a.next-page') !== null, host: host};
  },
  async search(request) {
    const keyword = String(request.keyword || '').trim();
    if (!keyword) return {items: [], page: 1, hasNext: false};
    const response = await this.http.get('https://example.com/search', {params: {q: keyword}});
    const data = response.json();
    return {items: data.items, page: 1, hasNext: false};
  },
  async detail(id) {
    const response = await this.http.get('https://example.com/work/' + encodeURIComponent(id));
    const doc = Park.html.parse(response.body);
    const titleNode = doc.querySelector('h1.work-title');
    if (!titleNode) throw Park.error('NOT_FOUND', '内容不存在或已被删除');
    const tags = [];
    for (const a of doc.querySelectorAll('.tags a')) tags.push(Park.html.text(a));
    const hash = await Park.crypto.md5Hex(id);
    return {
      id: id,
      title: Park.html.text(titleNode),
      tags: tags,
      workCode: hash,
      query: new URL('https://example.com/a/b?x=1#h').pathname,
      searchParams: new URL('https://example.com/a?x=1&y=2').searchParams.get('y')
    };
  },
  async videos(id, episodeId) {
    const response = await this.http.get('https://example.com/api/play/' + encodeURIComponent(id), {params: {ep: episodeId}});
    this.http.ensureOk(response);
    const data = response.json();
    return data.streams;
  }
});
"#
}

fn demo_http() -> Arc<MockHttp> {
    MockHttp::new(|request| {
        let url = Url::parse(&request.url).map_err(|_| HostHttpError::message("bad url"))?;
        let path = url.path();
        match path {
            "/home" => {
                let page = url
                    .query_pairs()
                    .find(|(key, _)| key == "page")
                    .map(|(_, value)| value.to_string())
                    .unwrap_or_default();
                let html = format!(
                    "<html><head><title>Demo</title></head><body><div class=\"list\">\
                     <article class=\"item\"><a data-id=\"w1\" href=\"/work/w1\" title=\"一\"><img src=\"https://img.example/1.jpg\" alt=\"x\"></a><h2 class=\"title\">  作品一 &amp; 标题 </h2><span class=\"duration\">10:20</span></article>\
                     <article class=\"item\"><a data-id=\"w2\" href=\"/work/w2\" title=\"二\"></a><div class=\"title\">作品二</div><img src=\"https://img.example/2.jpg\"><span class=\"duration\">0:05</span></article>\
                     </div><a class=\"next-page\" href=\"/home?page={}\">下一页</a></body></html>",
                    if page == "1" { 2 } else { 0 }
                );
                html_response(&request.url, &html)
            }
            "/search" => {
                let keyword = url
                    .query_pairs()
                    .find(|(key, _)| key == "q")
                    .map(|(_, value)| value.to_string())
                    .unwrap_or_default();
                json_response(
                    &request.url,
                    json!({"items": [{"id": "w2", "title": format!("搜索：{}", keyword), "cover": "https://img.example/2.jpg"}]}),
                )
            }
            "/work/w1" => html_response(
                &request.url,
                "<html><body><h1 class=\"work-title\">作品一</h1><div class=\"tags\"><a href=\"/tag/a\"><span>标签A</span></a><a>标签B</a></div></body></html>",
            ),
            "/work/missing" => html_response(&request.url, "<html><body><p>empty</p></body></html>"),
            "/api/play/w1" => json_response(
                &request.url,
                json!({"streams": [
                    {"url": "https://cdn.example/720.mp4", "label": "720P", "quality": 720, "format": "mp4", "preferred": false,
                     "headers": {"Referer": "https://example.com/"}},
                    {"url": "https://cdn.example/1080.m3u8", "label": "1080P", "quality": 1080, "format": "hls", "preferred": true}
                ]}),
            ),
            "/api/play/missing" => Ok(HostHttpResponse {
                status: 404,
                url: request.url.clone(),
                headers: BTreeMap::new(),
                body: b"missing".to_vec(),
            }),
            _ => Err(HostHttpError::network("unexpected path")),
        }
    })
}

#[test]
fn demo_plugin_runs_feed_search_detail_and_videos() {
    let http = demo_http();
    let mut engine = ParkEngine::new("demo", demo_script(), http.clone()).unwrap();

    let manifest = engine.setup().unwrap();
    assert_eq!(manifest["key"], "demo");
    assert_eq!(manifest["name"], "Demo Site");
    assert_eq!(manifest["feeds"][0]["key"], "home");
    assert_eq!(manifest["capabilities"]["search"], true);
    assert_eq!(manifest["capabilities"]["detail"], true);
    assert_eq!(manifest["capabilities"]["videos"], true);
    assert_eq!(engine.stored_data()["inited"], "yes");

    let feed = engine.feed("home", &json!({"page": 1})).unwrap();
    assert_eq!(feed["page"], 1);
    assert_eq!(feed["hasNext"], true);
    let items = feed["items"].as_array().unwrap();
    assert_eq!(items.len(), 2);
    assert_eq!(items[0]["id"], "w1");
    assert_eq!(items[0]["title"], "作品一 & 标题");
    assert_eq!(items[0]["cover"], "https://img.example/1.jpg");
    assert_eq!(items[0]["duration"], "10:20");
    assert_eq!(items[1]["id"], "w2");
    assert_eq!(feed["host"], "example.com");
    let requests = http.requests();
    assert_eq!(requests.len(), 1);
    let url = Url::parse(&requests[0].url).unwrap();
    assert_eq!(url.path(), "/home");
    assert_eq!(
        url.query_pairs().find(|(k, _)| k == "page").map(|(_, v)| v.to_string()),
        Some("1".to_string())
    );
    assert_eq!(requests[0].method, "GET");
    assert!(requests[0].headers.get("user-agent").unwrap().contains("Mozilla/5.0"));

    let feed2 = engine.feed("home", &json!({"page": 2})).unwrap();
    assert_eq!(feed2["items"].as_array().unwrap().len(), 2);
    let requests = http.requests();
    let last_url = Url::parse(&requests.last().unwrap().url).unwrap();
    assert_eq!(
        last_url.query_pairs().find(|(k, _)| k == "page").map(|(_, v)| v.to_string()),
        Some("2".to_string())
    );

    let search = engine.search(&json!({"keyword": " 关键词 ", "page": 1})).unwrap();
    assert_eq!(search["items"][0]["title"], "搜索：关键词");
    let requests = http.requests();
    let search_url = Url::parse(&requests.last().unwrap().url).unwrap();
    assert_eq!(
        search_url.query_pairs().find(|(k, _)| k == "q").map(|(_, v)| v.to_string()),
        Some("关键词".to_string())
    );
    let empty = engine.search(&json!({"keyword": "   "})).unwrap();
    assert_eq!(empty["items"].as_array().unwrap().len(), 0);

    let detail = engine.detail("w1").unwrap();
    assert_eq!(detail["title"], "作品一");
    assert_eq!(detail["tags"], json!(["标签A", "标签B"]));
    assert_eq!(detail["workCode"], "a95dcb8aebb202efeedb10d5538edeb9");
    assert_eq!(detail["query"], "/a/b");
    assert_eq!(detail["searchParams"], "2");

    let videos = engine.videos("w1", "main").unwrap();
    assert_eq!(
        videos,
        vec![
            ParkVideo {
                url: "https://cdn.example/720.mp4".into(),
                label: "720P".into(),
                quality: Some(720),
                format: "mp4".into(),
                preferred: false,
                headers: BTreeMap::from([("Referer".to_string(), "https://example.com/".to_string())]),
            },
            ParkVideo {
                url: "https://cdn.example/1080.m3u8".into(),
                label: "1080P".into(),
                quality: Some(1080),
                format: "hls".into(),
                preferred: true,
                headers: BTreeMap::new(),
            }
        ]
    );
    let requests = http.requests();
    let last_url = Url::parse(&requests.last().unwrap().url).unwrap();
    assert_eq!(last_url.path(), "/api/play/w1");
    assert_eq!(
        last_url.query_pairs().find(|(k, _)| k == "ep").map(|(_, v)| v.to_string()),
        Some("main".to_string())
    );

    let missing = engine.detail("missing").unwrap_err();
    if missing.code != "NOT_FOUND" { panic!("missing detail error: {:?} diagnostics={:?}", missing, missing.diagnostics); }
    assert_eq!(missing.code, "NOT_FOUND");
    assert_eq!(missing.formatted_message(), "内容不存在或已被删除");
    let error = engine.videos("missing", "main").unwrap_err();
    assert_eq!(error.code, "NOT_FOUND");
}

#[test]
fn existing_leehaven_plugin_loads_and_parses_live_api_shapes() {
    let script = include_str!("fixtures/Leehaven.js");
    let http = MockHttp::new(|request| {
        let url = Url::parse(&request.url).map_err(|_| HostHttpError::message("bad url"))?;
        let pairs: Vec<(String, String)> = url.query_pairs().into_owned().collect();
        match url.path() {
            "/api/manga/" => {
                if let Some((_, keyword)) = pairs.iter().find(|(key, _)| key == "search") {
                    return json_response(
                        &request.url,
                        json!({"data": [{"slug": "demo-2", "title": {"rendered": format!("搜索 {}", keyword)}, "meta": {}}]}),
                    );
                }
                json_response(
                    &request.url,
                    json!({"data": [{
                        "slug": "demo-1",
                        "title": {"rendered": "作品 &amp; 一"},
                        "meta": {"vraven_remote_thumbnail": "/img/a.jpg"}
                    }]}),
                )
            }
            "/watch/demo-1/" => html_response(
                &request.url,
                "<html><head><meta property=\"og:image\" content=\"https://img.leehaven.xxx/cover.jpg\"></head><body>\
                 <h1 class=\"entry-title\">Demo Title</h1>\
                 <a href=\"/watch/demo-1/episode-2/\">EP2</a>\
                 <a href=\"/watch/demo-1/episode-1/\">EP1</a>\
                 <a href=\"/watch/demo-1/episode-1/\">EP1 dup</a>\
                 <a href=\"/watch/other/episode-1/\">other</a></body></html>",
            ),
            "/watch/demo-1/episode-1/" => html_response(
                &request.url,
                "<html><body><script type=\"application/ld+json\">{\"@type\":\"VideoObject\",\"contentUrl\":\"https://cdn.leehaven.xxx/media/ep1/master.m3u8\"}</script></body></html>",
            ),
            _ => Err(HostHttpError::network(format!("unexpected {}", url.path()))),
        }
    });
    let mut engine = ParkEngine::new("Leehaven", script, http.clone()).unwrap();
    let manifest = engine.setup().unwrap();
    assert_eq!(manifest["key"], "Leehaven");
    assert_eq!(manifest["name"], "LeeHaven");
    assert_eq!(manifest["version"], "0.0.6");
    assert_eq!(manifest["defaultFeed"], "trending");
    assert_eq!(manifest["capabilities"]["videos"], true);

    let feed = engine.feed("trending", &json!({"page": 1})).unwrap();
    assert_eq!(feed["items"][0]["id"], "demo-1");
    assert_eq!(feed["items"][0]["title"], "作品 & 一");
    assert_eq!(feed["items"][0]["cover"], "https://img.Leehaven.xxx/img/a.jpg");
    assert_eq!(feed["hasNext"], false);

    let search = engine.search(&json!({"keyword": "测试", "page": 1})).unwrap();
    assert_eq!(search["items"][0]["id"], "demo-2");
    assert_eq!(search["items"][0]["title"], "搜索 测试");

    let detail = engine.detail("demo-1").unwrap();
    assert_eq!(detail["id"], "demo-1");
    assert_eq!(detail["title"], "Demo Title");
    assert_eq!(detail["cover"], "https://img.leehaven.xxx/cover.jpg");
    let chapters = detail["chapters"].as_array().unwrap();
    assert_eq!(chapters.len(), 2);
    assert_eq!(chapters[0]["id"], "1");
    assert_eq!(chapters[1]["id"], "2");

    let videos = engine.videos("demo-1", "1").unwrap();
    assert_eq!(videos.len(), 1);
    assert_eq!(
        videos[0].url,
        "https://cdn.leehaven.xxx/media/ep1/master.m3u8"
    );
    assert_eq!(videos[0].label, "第 1 集");
    assert_eq!(videos[0].format, "hls");
    assert!(videos[0].preferred);
    assert_eq!(
        videos[0].headers.get("Referer").map(String::as_str),
        Some("https://leehaven.xxx/watch/demo-1/episode-1/")
    );

    let requests = http.requests();
    let api_request = requests
        .iter()
        .find(|request| request.url.starts_with("https://Leehaven.xxx/api/"))
        .unwrap();
    let url = Url::parse(&api_request.url).unwrap();
    let pairs: BTreeMap<String, String> = url.query_pairs().into_owned().collect();
    assert_eq!(pairs.get("trending_period").map(String::as_str), Some("monthly"));
    assert_eq!(pairs.get("per_page").map(String::as_str), Some("20"));
}

#[test]
fn crypto_cookies_persist_and_error_paths_are_real() {
    let script = r#"
Park.register({
  key: 'probe', name: 'Probe', version: '0.1.0', type: 'comic', category: 'other',
  homepage: 'https://example.com', domains: ['example.com'], network: {mode: 'native'},
  async search(request) {
    const md5 = await Park.crypto.md5Hex(['a', 'b']);
    const sha = await Park.crypto.sha256Hex('abc');
    const mac = await Park.crypto.hmacSha256Hex('key', 'text');
    const uuid = await Park.crypto.uuid();
    const digest = await Park.crypto.digestBytes('sha1', [97, 98, 99]);
    const random = await Park.crypto.randomBytes(4);
    const hex = function (arr) { return Array.from(arr).map(function (x) { var s = (x & 0xff).toString(16); return s.length === 1 ? '0' + s : s; }).join(''); };
    const encrypted = await Park.crypto.aesGcmEncrypt('001122', '00112233445566778899aabbccddeeff', '000102030405060708090a0b', 'aabb');
    const decrypted = await Park.crypto.aesGcmDecrypt(hex(encrypted), '00112233445566778899aabbccddeeff', '000102030405060708090a0b', 'aabb');
    const ecb = await Park.crypto.aesEcbDecrypt('Z0x+8454yr2c7JwSWCOmOQ==', '0123456789abcdef');

    await this.cookies.set('https://example.com/', {sid: 'abc'});
    const withCookie = await this.http.get('https://example.com/needs-cookie');
    const cookies = await this.cookies.get('https://example.com/');
    this.store.set('probe', {count: 3, nested: {ok: true}});

    return {
      items: [{
        id: 'probe-1',
        title: md5[0] + '|' + md5[1] + '|' + sha + '|' + mac + '|' + uuid,
        cover: hex(digest) + '|' + random.length + '|' + hex(decrypted) + '|' + ecb + '|' + hex(encrypted),
        extra: withCookie.body + '|' + JSON.stringify(cookies)
      }],
      page: 1,
      hasNext: false,
      rejected: function () { return 1; }
    };
  },
  async detail(id) {
    if (id === 'network') {
      await this.http.get('https://example.com/network-fail');
    }
    if (id === 'http-500') {
      this.http.ensureOk(await this.http.get('https://example.com/http-500'));
    }
    if (id === 'config') {
      await this.http.get('file:///etc/passwd');
    }
    return {id: id, title: 'ok'};
  }
});
"#;
    let http = MockHttp::new(|request| {
        let url = Url::parse(&request.url).map_err(|_| HostHttpError::message("bad url"))?;
        match url.path() {
            "/needs-cookie" => {
                let cookie = request
                    .headers
                    .get("cookie")
                    .cloned()
                    .unwrap_or_default();
                Ok(HostHttpResponse {
                    status: 200,
                    url: request.url.clone(),
                    headers: BTreeMap::from([(
                        "set-cookie".to_string(),
                        "token=xyz; Path=/; HttpOnly".to_string(),
                    )]),
                    body: format!("cookie={}", cookie).into_bytes(),
                })
            }
            "/network-fail" => Err(HostHttpError::network("offline")),
            "/http-500" => Ok(HostHttpResponse {
                status: 500,
                url: request.url.clone(),
                headers: BTreeMap::new(),
                body: b"oops".to_vec(),
            }),
            _ => Err(HostHttpError::network("unexpected")),
        }
    });
    let mut engine = ParkEngine::new("probe", script, http.clone()).unwrap();
    let feed = match engine.search(&json!({})) {
        Ok(value) => value,
        Err(error) => panic!("probe failed: {:?} diagnostics={:?}", error, error.diagnostics),
    };
    let item = &feed["items"][0];
    let title = item["title"].as_str().unwrap().split('|').collect::<Vec<_>>();
    assert_eq!(title[0], "0cc175b9c0f1b6a831c399e269772661");
    assert_eq!(title[1], "92eb5ffee6ae2fec3ad71c777531578f");
    assert_eq!(
        title[2],
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    );
    assert_eq!(
        title[3],
        "6afa9046a9579cad143a384c1b564b9a250d27d6f6a63f9f20bf3a7594c9e2c6"
    );
    assert_eq!(title[4].len(), 36);
    assert_eq!(title[4].chars().nth(14), Some('4'));
    let cover = item["cover"].as_str().unwrap().split('|').collect::<Vec<_>>();
    assert_eq!(cover[0], "a9993e364706816aba3e25717850c26c9cd0d89d");
    assert_eq!(cover[1], "4");
    assert_eq!(cover[2], "001122");
    assert_eq!(cover[3], "hello");
    assert_eq!(cover[4].len(), 38);
    assert_eq!(item["extra"], "cookie=sid=abc|{\"sid\":\"abc\",\"token\":\"xyz\"}");
    assert_eq!(engine.stored_data()["probe"]["count"], 3);
    assert_eq!(engine.stored_data()["probe"]["nested"]["ok"], true);

    let network = engine.detail("network").unwrap_err();
    assert_eq!(network.code, "NETWORK");
    let http_error = engine.detail("http-500").unwrap_err();
    assert_eq!(http_error.code, "HTTP");
    assert_eq!(http_error.status, Some(500));
    let config = engine.detail("config").unwrap_err();
    assert_eq!(config.code, "CONFIG");
    assert!(config.message.contains("地址无效"));

    for request in http.requests() {
        if request.url.ends_with("/needs-cookie") {
            assert_eq!(request.headers.get("cookie").map(String::as_str), Some("sid=abc"));
        }
    }
}

#[test]
fn script_syntax_error_and_unsupported_methods_surface() {
    let http = demo_http();
    let error = ParkEngine::new("bad", "Park.register({", http.clone()).err().unwrap();
    assert_eq!(error.code, "SCRIPT");
    assert!(!error.message.is_empty());

    let no_method = r#"
Park.register({
  key: 'minimal', name: 'Minimal', version: '0.1.0', type: 'comic', category: 'other',
  homepage: 'https://example.com', domains: ['example.com'], network: {mode: 'native'}
});
"#;
    let mut engine = ParkEngine::new("minimal", no_method, http).unwrap();
    engine.setup().unwrap();
    let error = engine.detail("x").unwrap_err();
    assert_eq!(error.code, "UNSUPPORTED");
    assert!(error.message.contains("不支持"));
    let args_error = engine.invoke("any", &json!({"not": "array"})).unwrap_err();
    assert_eq!(args_error.code, "CONFIG");
    let bad_key = ParkEngine::new(
        "  ",
        no_method,
        MockHttp::new(|_| Err(HostHttpError::message("no calls"))),
    )
    .err()
    .unwrap();
    assert_eq!(bad_key.code, "CONFIG");
    let host_error = HostHttpError::network("offline");
    assert_eq!(host_error.code, "NETWORK");
    let plugin_error = PluginError::new("HTTP", "HTTP {status}");
    assert!(plugin_error.formatted_message().contains("{status}"));
}

#[test]
fn legacy_plugin_play_info_parses_streams_and_headers() {
    let result = PluginPlayInfo::parse(
        r#"{"streams":{"main":"https://cdn.example/a.m3u8","hevc":"https://cdn.example/a-hevc.m3u8"},"headers":{"Referer":"https://site.example/play","User-Agent":"Agent/1.0","Origin":"https://x.com"},"qualities":[{"id":"q1","label":"1080P","url":"https://cdn.example/1080.mp4","default":true},{"key":"auto","name":"Auto","streams":{"hevc":"https://cdn.example/auto.m3u8"},"auto":true}]}"#,
        "com.example",
    );
    assert_eq!(result.url, "https://cdn.example/a.m3u8");
    assert_eq!(result.hevc_url, "https://cdn.example/a-hevc.m3u8");
    assert_eq!(result.headers.get("Referer").map(String::as_str), Some("https://site.example/play"));
    assert_eq!(result.headers.get("User-Agent").map(String::as_str), Some("Agent/1.0"));
    assert!(!result.headers.contains_key("Origin"));
    assert_eq!(result.qualities.len(), 2);
    assert!(result.qualities[0].is_default);
    assert_eq!(result.qualities[0].url, "https://cdn.example/1080.mp4");
    assert!(result.qualities[1].is_auto);
    assert_eq!(result.qualities[1].url, "https://cdn.example/auto.m3u8");

    let from_qualities = PluginPlayInfo::parse(
        r#"{"video_url":"","qualities":[{"id":"a","label":"720P","url":"https://cdn.example/720.mp4"},{"id":"b","label":"1080P","url":"https://cdn.example/1080.mp4","default":true}]}"#,
        "x",
    );
    assert_eq!(from_qualities.url, "https://cdn.example/1080.mp4");
    let with_data = PluginPlayInfo::parse(
        r#"{"data":{"video_url":"https://cdn.example/data.mp4","headers":{"referer":"https://site.example/","User-Agent":"bad\nheader"}}}"#,
        "x",
    );
    assert_eq!(with_data.url, "https://cdn.example/data.mp4");
    assert_eq!(
        with_data.headers.get("Referer").map(String::as_str),
        Some("https://site.example/")
    );
    assert!(!with_data.headers.contains_key("User-Agent"));
    let empty = PluginPlayInfo::parse("not json", "x");
    assert!(empty.url.is_empty());
    assert!(empty.qualities.is_empty());
}
