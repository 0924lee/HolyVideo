import XCTest
@testable import HvCoreKit

private final class StateCollector: @unchecked Sendable {
    private let lock = NSLock()
    private var values: [String] = []

    func append(_ value: String) {
        lock.lock()
        values.append(value)
        lock.unlock()
    }

    func snapshot() -> [String] {
        lock.lock()
        defer { lock.unlock() }
        return values
    }
}

final class PluginAndParserTests: XCTestCase {
    private let customScript = """
    Park.register({
      key: 'ffi-kit-test', name: 'FFI Kit Test', version: '1.0.0', type: 'video', category: 'other',
      homepage: 'https://example.com', domains: ['example.com'], network: {mode: 'native'},
      defaultFeed: 'home', feeds: [{key: 'home', label: '首页'}],
      capabilities: {search: true, detail: true, videos: true},
      async feed(key, request) {
        return {items: [{id: 'w1', title: '作品一'}], page: Number(request.page) || 1, hasNext: false};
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
    """

    func testBundledRuntimeAndLeehavenManifest() async throws {
        let runtime = try TestSupport.fixtureText("park_runtime.js")
        XCTAssertFalse(runtime.isEmpty)
        XCTAssertTrue(runtime.contains("Park"))

        let leehaven = try TestSupport.fixtureText("leehaven.js")
        XCTAssertTrue(leehaven.contains("Park.register"))

        let client = try HvCoreClient.open()
        defer { client.close() }
        let plugins = PluginService(client: client)

        let manifest = try await plugins.load(key: "Leehaven", script: leehaven)
        XCTAssertEqual(manifest.key, "Leehaven")
        XCTAssertEqual(manifest.name, "LeeHaven")
        XCTAssertEqual(manifest.version, "0.0.6")
        XCTAssertEqual(manifest.defaultFeed, "trending")
        XCTAssertTrue(manifest.feeds?.contains(where: { $0.key == "trending" }) == true)
        XCTAssertEqual(manifest.capabilities?["videos"]?.boolValue, true)

        let unloaded = try await plugins.unload(key: "Leehaven")
        XCTAssertTrue(unloaded)
        let again = try await plugins.unload(key: "Leehaven")
        XCTAssertFalse(again)
    }

    func testPluginLifecycleFeedSearchDetailVideosAndAsyncTask() async throws {
        let client = try HvCoreClient.open()
        defer { client.close() }
        let plugins = PluginService(client: client)

        let manifest = try await plugins.load(key: "ffi-kit-test", script: customScript)
        XCTAssertEqual(manifest.key, "ffi-kit-test")
        XCTAssertEqual(manifest.name, "FFI Kit Test")
        XCTAssertEqual(manifest.version, "1.0.0")
        XCTAssertEqual(manifest.feeds?.first?.key, "home")
        XCTAssertEqual(manifest.capabilities?["videos"]?.boolValue, true)
        XCTAssertEqual(manifest.capabilities?["search"]?.boolValue, true)
        XCTAssertEqual(manifest.capabilities?["detail"]?.boolValue, true)

        let storedManifest = try await plugins.manifest(key: "ffi-kit-test")
        XCTAssertEqual(storedManifest.version, "1.0.0")

        let feed = try await plugins.feed(key: "ffi-kit-test", feed: "home", page: 2)
        XCTAssertEqual(feed.page, 2)
        XCTAssertFalse(feed.hasNext)
        XCTAssertEqual(feed.items.first?.title, "作品一")

        let search = try await plugins.search(key: "ffi-kit-test", keyword: "abc", page: 1)
        XCTAssertEqual(search.items.first?.id, "w2")
        XCTAssertEqual(search.items.first?.title, "abc")

        let detail = try await plugins.detail(key: "ffi-kit-test", id: "w1")
        XCTAssertEqual(detail.title, "详情-w1")
        XCTAssertEqual(detail.tags, ["标签"])

        let videos = try await plugins.videos(key: "ffi-kit-test", id: "w1", episodeId: "ep1")
        XCTAssertEqual(videos.count, 1)
        XCTAssertEqual(videos.first?.url, "https://cdn.example/w1.m3u8")
        XCTAssertEqual(videos.first?.label, "原画")
        XCTAssertEqual(videos.first?.quality, 1080)
        XCTAssertEqual(videos.first?.format, "hls")
        XCTAssertEqual(videos.first?.preferred, true)
        XCTAssertEqual(videos.first?.headers?["Referer"], "https://example.com/ep1")

        let rawInvoke = try await plugins.invoke(key: "ffi-kit-test", path: "detail", args: ["inv"])
        let invoked = try HvJSON.decode([String: AnyCodableTestValue].self, from: rawInvoke)
        XCTAssertEqual(invoked["title"]?.string, "详情-inv")

        let collector = StateCollector()
        let value = try await client.executeTask(
            "plugin.detail",
            payload: ["key": "ffi-kit-test", "id": "task-1"],
            pollInterval: 0.02,
            onState: { state in collector.append(state) }
        )
        let taskDetail = try HvJSON.decode([String: AnyCodableTestValue].self, from: value)
        XCTAssertEqual(taskDetail["title"]?.string, "详情-task-1")
        XCTAssertTrue(collector.snapshot().contains("done"))

        let missing = await TestSupport.expectAsyncError("NOT_FOUND") {
            _ = try await plugins.detail(key: "missing", id: "x")
        }
        XCTAssertNotNil(missing)

        let unloaded = try await plugins.unload(key: "ffi-kit-test")
        XCTAssertTrue(unloaded)
        let afterUnload = await TestSupport.expectAsyncError("NOT_FOUND") {
            _ = try await plugins.manifest(key: "ffi-kit-test")
        }
        XCTAssertNotNil(afterUnload)
    }

    func testXParsersAndCookieParser() async throws {
        let client = try HvCoreClient.open()
        defer { client.close() }
        let x = XCollectService(client: client)

        let userJSON = """
        {"data":{"user":{"result":{"__typename":"User","rest_id":"111","legacy":{"screen_name":"DemoUser","protected":false}}}}}
        """
        let user = try await x.parseUser(json: userJSON)
        XCTAssertEqual(user?.id, "111")
        XCTAssertEqual(user?.screenName, "DemoUser")
        XCTAssertEqual(user?.protectedAccount, false)
        let unavailable = try await x.parseUser(json: "{\"data\":{\"user\":{\"result\":{\"__typename\":\"UserUnavailable\"}}}}")
        XCTAssertNil(unavailable)

        let tweetResult = """
        {"__typename":"Tweet","rest_id":"1880000000000000001","legacy":{"full_text":"hello","created_at":"Sun Feb 01 04:00:00 +0000 2026","extended_entities":{"media":[{"type":"video","id_str":"m1","media_url_https":"https://pbs.twimg.com/t.jpg","original_info":{"width":1280,"height":720},"video_info":{"duration_millis":15000,"variants":[{"bitrate":2000000,"content_type":"video/mp4","url":"https://video.twimg.com/a.mp4"}]}}]}}}
        """
        let timelineJSON = """
        {"data":{"user":{"result":{"timeline_v2":{"timeline":{"instructions":[{"entries":[{"entryId":"tweet-1","content":{"itemContent":{"tweet_results":{"result":\(tweetResult)}}}},{"entryId":"cursor-bottom-1","content":{"cursorType":"Bottom","value":"cursor-2"}}]}]}}}}}}
        """
        let page = try await x.parseTimeline(json: timelineJSON)
        XCTAssertEqual(page.cursor, "cursor-2")
        XCTAssertEqual(page.posts.count, 1)
        XCTAssertEqual(page.posts.first?.id, "1880000000000000001")
        XCTAssertEqual(page.posts.first?.videos.first?.mediaKey, "m1")
        XCTAssertEqual(page.posts.first?.videos.first?.variants.first?.url, "https://video.twimg.com/a.mp4")

        let tweetJSON = """
        {"data":{"tweetResult":{"result":{"__typename":"Tweet","rest_id":"9","legacy":{"full_text":"external https://t.co/x","entities":{"urls":[{"url":"https://t.co/x","expanded_url":"https://video.example/v"}]}}}}}}
        """
        let tweet = try await x.parseTweet(json: tweetJSON)
        XCTAssertEqual(tweet?.id, "9")
        XCTAssertEqual(tweet?.externalUrls.first, "https://video.example/v")
        XCTAssertEqual(tweet?.videos.count, 0)
        let missingTweet = try await x.parseTweet(json: "{}")
        XCTAssertNil(missingTweet)

        let collectError = await TestSupport.expectAsyncError("INVALID_INPUT") {
            _ = try await client.call("x.collect", payload: [String: Any]())
        }
        XCTAssertNotNil(collectError)

        let header = XCookieParser.parse("auth_token=abc123; ct0=def456")
        XCTAssertTrue(header.success)
        XCTAssertEqual(header.authToken, "abc123")
        XCTAssertEqual(header.ct0, "def456")
        XCTAssertNil(header.error)

        let multiline = XCookieParser.parse("\nauth_token=line-token\nct0=line-ct0\n")
        XCTAssertTrue(multiline.success)
        XCTAssertEqual(multiline.authToken, "line-token")

        let json = XCookieParser.parse("{\"authToken\":\"json-token\",\"ct0\":\"json-ct0\"}")
        XCTAssertTrue(json.success)
        XCTAssertEqual(json.authToken, "json-token")
        XCTAssertEqual(json.ct0, "json-ct0")

        let missing = XCookieParser.parse("auth_token=only")
        XCTAssertFalse(missing.success)
        XCTAssertTrue((missing.error ?? "").contains("缺少"))

        let unsafe = XCookieParser.parse("{\"auth_token\":\"bad\\nvalue\",\"ct0\":\"ok\"}")
        XCTAssertFalse(unsafe.success)
        XCTAssertTrue((unsafe.error ?? "").contains("不能包含换行或分号"))

        XCTAssertFalse(XCookieParser.parse("").success)
        XCTAssertFalse(XCookieParser.isValidHeaderValue("bad;value"))
        XCTAssertTrue(XCookieParser.isValidHeaderValue("good-token_123"))
    }

    func testPikPakParsersCatalogAndServiceErrors() async throws {
        let client = try HvCoreClient.open()
        defer { client.close() }
        let pikpak = PikPakService(client: client)

        let share = try await pikpak.parseShareLink(text: "https://mypikpak.com/s/abc12345?pass_code=Xy9")
        XCTAssertEqual(share.shareId, "abc12345")
        XCTAssertEqual(share.passCode, "Xy9")
        XCTAssertEqual(share.canonicalUrl, "https://mypikpak.com/s/abc12345?pass_code=Xy9")

        let filesJSON = """
        {"files":[{"kind":"drive#file","id":"file-1","name":"clip.mkv","size":"1024","file_extension":"mkv","mime_type":"video/x-matroska","hash":"ABCDEF","params":{"duration":"12","width":"1920","height":"1080"},"medias":[{"media_id":"","is_origin":true,"video":{"width":1920,"height":1080}}]}],"next_page_token":"p2"}
        """
        let files = try await pikpak.parseFiles(json: filesJSON)
        XCTAssertEqual(files.files.first?.id, "file-1")
        XCTAssertEqual(files.files.first?.variants.first?.original, true)
        XCTAssertEqual(files.nextPageToken, "p2")

        let detailJSON = """
        {"kind":"drive#file","id":"file-1","name":"clip.mkv","hash":"ABCDEF","links":{"application/octet-stream":{"url":"https://cdn.example/original.mp4"}},"medias":[{"media_id":"m1080","resolution_name":"1080P","video":{"width":1920,"height":1080,"bit_rate":2000000},"link":{"url":"https://cdn.example/1080.mp4"}}]}
        """
        let detail = try await pikpak.parseDetail(json: detailJSON)
        XCTAssertEqual(detail.downloadUrl, "https://cdn.example/original.mp4")
        XCTAssertEqual(detail.medias.first?.url, "https://cdn.example/1080.mp4")
        XCTAssertEqual(detail.medias.first?.displayTitle, "1080P")

        let shareInfoJSON = """
        {"share_status":"OK","title":"分享","files":[{"id":"f1","name":"a.mp4"}]}
        """
        let shareInfo = try await pikpak.parseShareInfo(json: shareInfoJSON)
        XCTAssertEqual(shareInfo.shareStatus, "OK")
        XCTAssertEqual(shareInfo.files.first?.id, "f1")

        let node = PikPakNode(
            id: "file-1",
            name: "clip.mkv",
            hash: "ABCDEF",
            durationSec: 12,
            width: 1920,
            height: 1080,
            variants: [PikPakVariant(mediaId: "", label: "原文件", width: 1920, height: 1080, original: true)]
        )
        let document = try await pikpak.buildCatalogDocument(
            title: "片子",
            accountId: "user-sub",
            folderId: "folder-1",
            folderPath: "片子",
            videos: [node]
        )
        XCTAssertTrue(document.contains("\"source\":\"pikpak\""))
        XCTAssertFalse(document.contains("best_mp4_url"))
        XCTAssertFalse(document.contains("access_token"))
        let docObject = try XCTUnwrap(TestSupport.decodeJSON(document) as? [String: Any])
        let meta = try XCTUnwrap(docObject["meta"] as? [String: Any])
        XCTAssertEqual(meta["folder_id"] as? String, "folder-1")
        let posts = try XCTUnwrap(docObject["posts"] as? [[String: Any]])
        let videos = try XCTUnwrap(posts.first?["videos"] as? [[String: Any]])
        XCTAssertEqual(videos.first?["media_type"] as? String, "pikpak")

        let signInError = await TestSupport.expectAsyncError("INVALID_INPUT") {
            _ = try await client.call("pikpak.sign_in", payload: [String: Any]())
        }
        XCTAssertNotNil(signInError)
    }

    func testTelegramLinksAuthCatalogAndTdJsonStatus() async throws {
        let client = try HvCoreClient.open()
        defer { client.close() }
        let telegram = TelegramService(client: client)

        let channelLink = try await telegram.links(input: "https://t.me/c/555/9")
        XCTAssertEqual(channelLink?.chatId, -(1_000_000_000_000 + 555))
        let none = try await telegram.links(input: "not a link")
        XCTAssertNil(none)
        let publicLink = try await telegram.links(input: "https://t.me/demochan")
        XCTAssertEqual(publicLink?.username, "demochan")
        let atName = try await telegram.links(input: "@demochan")
        XCTAssertEqual(atName?.username, "demochan")

        let phase = try await telegram.authPhase(name: "authorizationStateWaitPassword")
        XCTAssertEqual(phase, "NeedPassword")
        let unknownPhase = try await telegram.authPhase(name: "bogus")
        XCTAssertNil(unknownPhase)
        XCTAssertTrue(TelegramAuthPhases.describe("NeedPassword").contains("两步验证"))
        XCTAssertTrue(TelegramAuthPhases.describe("NeedPhone").contains("手机号"))
        XCTAssertEqual(TelegramAuthPhases.describe(nil), "未知阶段")
        XCTAssertGreaterThanOrEqual(TelegramAuthPhases.stages.count, 10)

        let status = try await telegram.tdjsonStatus(configuredPath: nil)
        if status.loaded {
            XCTAssertNotNil(status.path)
        } else {
            XCTAssertFalse((status.error ?? "").isEmpty)
        }

        let videos = [
            TelegramVideoMessage(
                chatId: -100,
                messageId: 5,
                dateUnix: 1_769_918_400,
                caption: "hi",
                width: 1920,
                height: 1080,
                durationSec: 12,
                mime: "video/mp4",
                albumId: 0,
                protectedContent: false,
                username: "demochan"
            )
        ]
        let document = try await telegram.buildCatalogDocument(
            title: "频道",
            username: "demochan",
            chatId: -100,
            videos: videos
        )
        XCTAssertTrue(document.contains("\"source\":\"telegram\""))
        XCTAssertTrue(document.contains("\"chat_id\":-100"))
        XCTAssertFalse(document.contains("best_mp4_url"))
        let docObject = try XCTUnwrap(TestSupport.decodeJSON(document) as? [String: Any])
        let meta = try XCTUnwrap(docObject["meta"] as? [String: Any])
        XCTAssertEqual(meta["source"] as? String, "telegram")
        let posts = try XCTUnwrap(docObject["posts"] as? [[String: Any]])
        let docVideos = try XCTUnwrap(posts.first?["videos"] as? [[String: Any]])
        XCTAssertEqual(docVideos.first?["media_type"] as? String, "telegram")
    }
}

/// 仅用于把任意 JSON 对象解码为可读字符串的测试辅助类型。
struct AnyCodableTestValue: Decodable {
    let string: String?

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        self.string = try? container.decode(String.self)
    }
}
