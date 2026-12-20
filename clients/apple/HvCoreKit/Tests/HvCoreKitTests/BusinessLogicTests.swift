import XCTest
@testable import HvCoreKit

final class BusinessLogicTests: XCTestCase {
    private func makeClip(
        id: String,
        account: String,
        mediaType: String,
        mp4Url: String,
        caption: String,
        createdAt: String
    ) -> ClipRecord {
        ClipRecord(
            catalogId: "cat-1",
            itemKey: id,
            postId: id,
            mediaKey: "m-\(id)",
            account: account,
            caption: caption,
            createdAtShanghai: createdAt,
            mediaType: mediaType,
            durationLabel: "0:10",
            width: 1280,
            height: 720,
            mp4Url: mp4Url,
            variantsJson: "[]"
        )
    }

    func testCatalogQueryFiltersSearchesAndGroups() {
        let clips = [
            makeClip(id: "1", account: "Alice", mediaType: "video", mp4Url: "https://cdn/1.mp4", caption: "Hello World", createdAt: "2026-02-01 10:00:00"),
            makeClip(id: "2", account: "Bob", mediaType: "pikpak", mp4Url: "", caption: "Second clip", createdAt: "2026-02-02 11:00:00"),
            makeClip(id: "3", account: "Alice", mediaType: "telegram", mp4Url: "", caption: "Third hello", createdAt: "2026-02-02 12:00:00"),
            makeClip(id: "4", account: "Carol", mediaType: "video", mp4Url: "", caption: "No url", createdAt: "2026-02-03 09:00:00")
        ]

        let all = CatalogQuery.filterAndGroup(clips: clips, searchText: "", filterMode: CatalogQuery.filterAll, groupBy: CatalogQuery.groupNone)
        XCTAssertEqual(all.count, 1)
        XCTAssertEqual(all.first?.items.count, 4)

        let searched = CatalogQuery.filterAndGroup(clips: clips, searchText: "hello", filterMode: CatalogQuery.filterAll, groupBy: CatalogQuery.groupNone)
        XCTAssertEqual(searched.first?.items.count, 2)

        let playable = CatalogQuery.filterAndGroup(clips: clips, searchText: "", filterMode: CatalogQuery.filterPlayable, groupBy: CatalogQuery.groupNone)
        XCTAssertEqual(playable.first?.items.count, 3)

        let pikpak = CatalogQuery.filterAndGroup(clips: clips, searchText: "", filterMode: CatalogQuery.filterPikPak, groupBy: CatalogQuery.groupNone)
        XCTAssertEqual(pikpak.first?.items.count, 1)
        XCTAssertEqual(pikpak.first?.items.first?.itemKey, "2")

        let telegram = CatalogQuery.filterAndGroup(clips: clips, searchText: "", filterMode: CatalogQuery.filterTelegram, groupBy: CatalogQuery.groupNone)
        XCTAssertEqual(telegram.first?.items.count, 1)

        let byAccount = CatalogQuery.filterAndGroup(clips: clips, searchText: "", filterMode: CatalogQuery.filterAll, groupBy: CatalogQuery.groupAccount)
        XCTAssertEqual(byAccount.count, 3)
        let alice = byAccount.first(where: { $0.title == "@alice" })
        XCTAssertEqual(alice?.items.count, 2)

        let byType = CatalogQuery.filterAndGroup(clips: clips, searchText: "", filterMode: CatalogQuery.filterAll, groupBy: CatalogQuery.groupMediaType)
        XCTAssertTrue(byType.contains(where: { $0.title == "PikPak" }))
        XCTAssertTrue(byType.contains(where: { $0.title == "Telegram" }))

        let byDate = CatalogQuery.filterAndGroup(clips: clips, searchText: "", filterMode: CatalogQuery.filterAll, groupBy: CatalogQuery.groupDate)
        XCTAssertEqual(byDate.count, 3)
        XCTAssertTrue(byDate.contains(where: { $0.title == "2026-02-02" && $0.items.count == 2 }))
    }

    func testCatalogMappingAndClipPlayback() throws {
        let document = CatalogDocument(
            meta: CatalogMeta(name: "演示目录", account: "@DemoUser", accounts: ["DemoUser", "Other"]),
            posts: [
                CatalogPost(
                    account: "DemoUser",
                    id: "100",
                    url: "https://x.com/DemoUser/status/100",
                    caption: "caption",
                    videos: [
                        VideoAsset(
                            mediaKey: "m1",
                            mediaType: "video",
                            width: 1280,
                            height: 720,
                            previewImageUrl: "https://pbs.twimg.com/a.jpg",
                            mp4Url: "https://video.twimg.com/a.mp4"
                        )
                    ]
                )
            ]
        )
        let parse = CatalogParseResult(
            catalog: document,
            canonicalJson: "{\"meta\":{},\"posts\":[]}\n",
            postCount: 1,
            videoCount: 1,
            clipCount: 1,
            playableCount: 1
        )

        XCTAssertEqual(CatalogMapping.inferSourcePlatform(document), "x")
        XCTAssertEqual(CatalogMapping.collectAccounts(document), "DemoUser,Other")
        XCTAssertEqual(CatalogMapping.findCoverUrl(document), "https://pbs.twimg.com/a.jpg")

        let record = CatalogMapping.buildRecord(parse: parse, id: "cat-abc", fileName: "demo.json", storedPath: "/tmp/cat-abc.json", importedAt: 123)
        XCTAssertEqual(record.name, "演示目录")
        XCTAssertEqual(record.sourcePlatform, "x")
        XCTAssertEqual(record.sourceAccounts, "DemoUser,Other")
        XCTAssertEqual(record.clipCount, 1)
        XCTAssertEqual(record.coverUrl, "https://pbs.twimg.com/a.jpg")
        XCTAssertEqual(record.displayTitle, "演示目录")

        let clip = FeedClip(
            itemKey: "100#m1",
            postId: "100",
            mediaKey: "m1",
            account: "DemoUser",
            caption: "caption",
            mediaType: "video",
            width: 1280,
            height: 720,
            mp4Url: "https://video.twimg.com/a.mp4",
            variants: [
                SourceVariant(url: "https://video.twimg.com/a.mp4", width: 1280, height: 720, bitRate: 1_200_000, contentType: "video/mp4")
            ]
        )
        let clipRecord = CatalogMapping.toClipRecord(catalogId: "cat-abc", clip: clip)
        XCTAssertEqual(clipRecord.itemKey, "100#m1")
        let variants = try JSONDecoder().decode([SourceVariant].self, from: Data(clipRecord.variantsJson.utf8))
        XCTAssertEqual(variants.first?.url, "https://video.twimg.com/a.mp4")

        let favorite = CatalogMapping.toFavorite(clipRecord, createdAtEpochSeconds: 500)
        XCTAssertEqual(favorite.siteKey, "cat-abc")
        XCTAssertEqual(favorite.dramaId, "100#m1")
        XCTAssertEqual(favorite.title, "caption")
        XCTAssertEqual(favorite.createdAt, 500)

        let history = CatalogMapping.toHistory(clipRecord, positionMs: 1500, durationMs: 60_000, finished: true, watchedAtEpochSeconds: 600)
        XCTAssertEqual(history.positionMs, 1500)
        XCTAssertEqual(history.durationMs, 60_000)
        XCTAssertEqual(history.finished, 1)
        XCTAssertEqual(history.lastWatchedAt, 600)

        let requestHistory = CatalogMapping.toHistory(
            request: PlayRequest(title: "片", url: "https://cdn/v.mp4", catalogId: "cat-1", itemKey: "k1", mediaType: "video"),
            positionMs: 2000,
            durationMs: 8000,
            finished: false,
            watchedAtEpochSeconds: 700
        )
        XCTAssertEqual(requestHistory.siteKey, "cat-1")
        XCTAssertEqual(requestHistory.dramaId, "k1")
        XCTAssertEqual(requestHistory.positionMs, 2000)

        let id1 = CatalogMapping.computeCatalogId("{\"meta\":{},\"posts\":[]}")
        let id2 = CatalogMapping.computeCatalogId("{\"meta\":{},\"posts\":[]}")
        XCTAssertEqual(id1, id2)
        XCTAssertTrue(id1.hasPrefix("cat-"))
        XCTAssertEqual(id1.count, 20)

        var pikpakClip = makeClip(id: "pk", account: "user", mediaType: "pikpak", mp4Url: "", caption: "pk", createdAt: "2026-02-01 00:00:00")
        pikpakClip.mediaKey = "pp1.GCID.FILE-1.-.FOLDER-9"
        XCTAssertEqual(ClipPlayback.resolveStreamUrl(pikpakClip), "holyvideo-pp://GCID/FILE-1/-")

        var variantClip = makeClip(id: "pv", account: "user", mediaType: "pikpak", mp4Url: "", caption: "pv", createdAt: "2026-02-01 00:00:00")
        variantClip.variantsJson = "[{\"url\":\"holyvideo-pp://A/B/C\",\"width\":1280,\"height\":720,\"bitRate\":0}]"
        XCTAssertEqual(ClipPlayback.resolveStreamUrl(variantClip), "holyvideo-pp://A/B/C")

        var telegramClip = makeClip(id: "tg", account: "user", mediaType: "telegram", mp4Url: "", caption: "tg", createdAt: "2026-02-01 00:00:00")
        telegramClip.catalogId = "cat-abc"
        let request = ClipPlayback.buildRequest(clip: telegramClip, catalog: record)
        XCTAssertEqual(request.url, "")
        XCTAssertEqual(request.mediaType, "telegram")
        XCTAssertEqual(request.catalogId, "cat-abc")
        XCTAssertEqual(request.itemKey, "tg")
        XCTAssertTrue(request.hasHistoryIdentity)
    }

    func testPluginResultParserAndMediaSniffer() throws {
        let rawPage = """
        {"items":[{"id":"w1","title":"作品一","cover":"https://img/1.jpg","description":"d"},{"slug":"w2","name":"作品二"}],"page":2,"hasNext":true}
        """
        let pageValue = try XCTUnwrap(TestSupport.decodeJSON(rawPage))
        let page = PluginResultParser.parsePage(pageValue, fallbackPage: 1)
        XCTAssertEqual(page.page, 2)
        XCTAssertTrue(page.hasNext)
        XCTAssertEqual(page.items.count, 2)
        XCTAssertEqual(page.items.first?.id, "w1")
        XCTAssertEqual(page.items.first?.title, "作品一")
        XCTAssertEqual(page.items.first?.cover, "https://img/1.jpg")
        XCTAssertEqual(page.items.last?.id, "w2")
        XCTAssertEqual(page.items.last?.title, "作品二")

        let rawDetail = """
        {"id":"w1","title":"作品一","cover":"https://img/c.jpg","description":"desc","tags":["标签A","标签B"],"chapters":[{"id":"1","title":"第 1 集","url":"https://site/w1/episode-1"}]}
        """
        let detailValue = try XCTUnwrap(TestSupport.decodeJSON(rawDetail))
        let detail = PluginResultParser.parseDetail(detailValue)
        XCTAssertEqual(detail.id, "w1")
        XCTAssertEqual(detail.title, "作品一")
        XCTAssertEqual(detail.tags.count, 2)
        XCTAssertEqual(detail.chapters.count, 1)
        XCTAssertEqual(detail.chapters.first?.id, "1")
        XCTAssertNotNil(detail.raw)

        XCTAssertTrue(MediaUrlSniffer.isLikelyMediaUrl("https://cdn.example/a.mp4"))
        XCTAssertTrue(MediaUrlSniffer.isLikelyMediaUrl("https://cdn.example/live/index.m3u8?token=1"))
        XCTAssertTrue(MediaUrlSniffer.isLikelyMediaUrl("https://cdn.example/stream", contentType: "video/mp4"))
        XCTAssertTrue(MediaUrlSniffer.isLikelyMediaUrl("https://cdn.example/stream", contentType: "application/vnd.apple.mpegurl"))
        XCTAssertFalse(MediaUrlSniffer.isLikelyMediaUrl("https://cdn.example/page.html", contentType: "text/html"))
        XCTAssertFalse(MediaUrlSniffer.isLikelyMediaUrl("not a url"))
    }

    func testPlaybackServiceAndProxyStatusWithRealCore() async throws {
        let client = try HvCoreClient.open()
        defer { client.close() }
        let proxy = ProxyService(client: client)
        let playback = PlaybackService(proxy: proxy)

        let remote = await playback.prepare(PlayRequest(title: "片", url: "https://cdn.example/video.mp4", headers: ["Referer": "https://site.example/watch"]))
        XCTAssertTrue(remote.ready)
        XCTAssertTrue(remote.proxied)
        XCTAssertTrue(remote.sourceUrl.hasPrefix("http://127.0.0.1:"))
        let status = try await proxy.status()
        XCTAssertTrue(status.running)
        XCTAssertEqual(status.routes, 1)

        let pikpakRef = await playback.prepare(PlayRequest(url: "holyvideo-pp://GCID/FILE/-"))
        XCTAssertFalse(pikpakRef.ready)
        XCTAssertTrue(pikpakRef.requiresPikPakResolve)
        XCTAssertTrue(pikpakRef.message.contains("PikPak"))

        let telegramRef = await playback.prepare(PlayRequest(url: "", mediaType: "telegram"))
        XCTAssertFalse(telegramRef.ready)
        XCTAssertTrue(telegramRef.requiresTdlib)
        XCTAssertTrue(telegramRef.message.contains("TDLib"))

        let directory = try TestSupport.tempDirectory("hv-local-file")
        defer { try? FileManager.default.removeItem(at: directory) }
        let localFile = directory.appendingPathComponent("sample.mp4")
        try Data([0, 1, 2]).write(to: localFile)
        let local = await playback.prepare(PlayRequest(url: localFile.path))
        XCTAssertTrue(local.ready)
        XCTAssertFalse(local.proxied)
        XCTAssertTrue(local.sourceUrl.hasPrefix("file://"))

        let unsupported = await playback.prepare(PlayRequest(url: "ftp://example.com/a.mp4"))
        XCTAssertFalse(unsupported.ready)
        XCTAssertTrue(unsupported.message.contains("不支持"))

        let stopped = try await proxy.stop()
        XCTAssertTrue(stopped)
        let statusAfter = try await proxy.status()
        XCTAssertFalse(statusAfter.running)
    }

    func testInMemorySecretStoreAndThemeNormalization() async throws {
        let store = InMemorySecretStore()
        try await store.setSecret("secret-value", service: SecretServices.xCookies, account: SecretServices.defaultAccount)
        let loaded = try await store.getSecret(service: SecretServices.xCookies, account: SecretServices.defaultAccount)
        XCTAssertEqual(loaded, "secret-value")
        let deleted = try await store.deleteSecret(service: SecretServices.xCookies, account: SecretServices.defaultAccount)
        XCTAssertTrue(deleted)
        let gone = try await store.getSecret(service: SecretServices.xCookies, account: SecretServices.defaultAccount)
        XCTAssertNil(gone)
        let deletedAgain = try await store.deleteSecret(service: SecretServices.xCookies, account: SecretServices.defaultAccount)
        XCTAssertFalse(deletedAgain)

        XCTAssertEqual(SettingsService.normalizeTheme("LIGHT"), "light")
        XCTAssertEqual(SettingsService.normalizeTheme("dark"), "dark")
        XCTAssertEqual(SettingsService.normalizeTheme("nonsense"), "default")
    }
}
