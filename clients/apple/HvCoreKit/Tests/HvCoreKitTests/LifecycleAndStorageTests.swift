import XCTest
@testable import HvCoreKit

final class LifecycleTests: XCTestCase {
    func testVersionAndSessionLifecycle() async throws {
        XCTAssertEqual(HvCoreNative.apiVersion(), 1)
        XCTAssertEqual(HvCoreNative.expectedApiVersion, 1)

        let versionRaw = HvCoreClient.versionJson()
        let version = try HvJSON.decode(CoreVersionInfo.self, from: try XCTUnwrap(TestSupport.decodeJSON(versionRaw)))
        XCTAssertEqual(version.apiVersion, 1)
        XCTAssertFalse(version.coreVersion.isEmpty)
        XCTAssertGreaterThanOrEqual(version.crates.count, 8)

        let client = try HvCoreClient.open()
        defer { client.close() }
        XCTAssertTrue(client.isOpen)
        XCTAssertEqual(client.libraryName, "hv_core")

        let info = try client.sessionInfo()
        XCTAssertEqual(info.apiVersion, 1)
        XCTAssertFalse(info.coreVersion.isEmpty)

        let ping = try await client.call("ping") as? [String: Any]
        XCTAssertEqual(HvJSON.anyBool(ping?["pong"]), true)
        XCTAssertEqual(HvJSON.anyInt(ping?["apiVersion"]), 1)

        let caps = try await client.call("capabilities") as? [String: Any]
        XCTAssertEqual(HvJSON.anyBool(caps?["sync"]), true)
        XCTAssertEqual(HvJSON.anyBool(caps?["asyncTasks"]), true)

        client.close()
        XCTAssertFalse(client.isOpen)
        client.close()
        _ = await TestSupport.expectAsyncError("SESSION_CLOSED") {
            _ = try await client.call("ping")
        }
        let closedInfo = await TestSupport.expectAsyncError("SESSION_CLOSED") {
            _ = try client.sessionInfo()
        }
        XCTAssertNotNil(closedInfo)
    }

    func testErrorEnvelopesAndInvalidSession() async throws {
        let client = try HvCoreClient.open()
        defer { client.close() }

        let unsupported = await TestSupport.expectAsyncError("UNSUPPORTED") {
            _ = try await client.call("not.a.method")
        }
        XCTAssertFalse((unsupported?.message ?? "").isEmpty)
        XCTAssertTrue((unsupported?.rawJson ?? "").contains("\"apiVersion\":1"))

        let invalidCatalog = "{\"meta\":{},\"posts\":[{\"id\":\"1\",\"videos\":[]},{\"id\":\"1\",\"videos\":[]}]}"
        let validation = await TestSupport.expectAsyncError("VALIDATION") {
            _ = try await client.call("catalog.parse", payload: ["text": invalidCatalog, "validate": true])
        }
        XCTAssertFalse((validation?.message ?? "").isEmpty)

        let missing = await TestSupport.expectAsyncError("NOT_FOUND") {
            _ = try await client.call("plugin.manifest", payload: ["key": "missing"])
        }
        XCTAssertNotNil(missing)

        // 无效数据库路径（目录）触发 hv_last_error 解析。
        let dir = try TestSupport.tempDirectory("hv-open-dir")
        defer { try? FileManager.default.removeItem(at: dir) }
        let openError = TestSupport.expectSyncError(nil) {
            _ = try HvCoreClient.open(databasePath: dir.path)
        }
        XCTAssertNotNil(openError)
        XCTAssertFalse((openError?.code ?? "").isEmpty)
        XCTAssertFalse((openError?.message ?? "").isEmpty)
    }

    func testSecretsEnvelopeThroughFFI() async throws {
        let client = try HvCoreClient.open()
        defer { client.close() }

        _ = try await client.call("secrets.set", payload: [
            "service": "holyvideo.x.cookies",
            "account": "alice",
            "secret": "auth_token=abc"
        ])
        let fetched = try await client.call("secrets.get", payload: [
            "service": "holyvideo.x.cookies",
            "account": "alice"
        ]) as? [String: Any]
        XCTAssertEqual(HvJSON.anyBool(fetched?["found"]), true)
        XCTAssertFalse(((fetched?["secretBase64"] as? String) ?? "").isEmpty)

        let removed = try await client.call("secrets.delete", payload: [
            "service": "holyvideo.x.cookies",
            "account": "alice"
        ]) as? [String: Any]
        XCTAssertEqual(HvJSON.anyBool(removed?["deleted"]), true)

        let gone = try await client.call("secrets.get", payload: [
            "service": "holyvideo.x.cookies",
            "account": "alice"
        ]) as? [String: Any]
        XCTAssertEqual(HvJSON.anyBool(gone?["found"]), false)
    }
}

final class CatalogAndStorageTests: XCTestCase {
    private let sampleCatalog = """
    {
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
          "variants": [{"url": "https://video.twimg.com/a.mp4", "width": 1280, "height": 720, "bitRate": 1200000, "contentType": "video/mp4", "label": "720p"}]
        }]
      }]
    }
    """

    func testCatalogParseValidateAndBuildClips() async throws {
        let client = try HvCoreClient.open()
        defer { client.close() }

        let parsedValue = try await client.call("catalog.parse", payload: ["text": sampleCatalog, "validate": true])
        let parsed = try HvJSON.decode(CatalogParseResult.self, from: parsedValue)
        XCTAssertEqual(parsed.postCount, 1)
        XCTAssertEqual(parsed.videoCount, 1)
        XCTAssertEqual(parsed.clipCount, 1)
        XCTAssertEqual(parsed.playableCount, 1)
        XCTAssertEqual(parsed.catalog.meta.name, "演示目录")
        XCTAssertEqual(parsed.catalog.posts.first?.id, "100")
        XCTAssertEqual(parsed.catalog.posts.first?.videos.first?.mediaKey, "m1")
        XCTAssertTrue(parsed.canonicalJson.contains("keep-video"))
        XCTAssertTrue(parsed.canonicalJson.contains("keep-me"))

        let validated = try await client.call("catalog.validate", payload: ["text": sampleCatalog]) as? [String: Any]
        XCTAssertEqual(HvJSON.anyBool(validated?["valid"]), true)

        let builtValue = try await client.call("catalog.build_clips", payload: ["text": sampleCatalog])
        let built = try HvJSON.decode(ClipBuild.self, from: builtValue)
        XCTAssertEqual(built.duplicatesSkipped, 0)
        XCTAssertEqual(built.clips.count, 1)
        XCTAssertEqual(built.clips.first?.mp4Url, "https://video.twimg.com/a.mp4")
        XCTAssertEqual(built.clips.first?.itemKey, "100#m1")
        XCTAssertEqual(built.clips.first?.variants?.first?.bitRate, 1_200_000)
    }

    func testStorageCrudWithRealSQLiteAndServices() async throws {
        let directory = try TestSupport.tempDirectory("hv-storage")
        defer { try? FileManager.default.removeItem(at: directory) }
        let databasePath = directory.appendingPathComponent("test.db").path

        do {
            let client = try HvCoreClient.open(databasePath: databasePath)
            defer { client.close() }
            let settings = SettingsService(client: client)
            let library = LibraryService(client: client)
            let catalogService = CatalogService(client: client, catalogDirectory: directory.appendingPathComponent("catalogs"))

            try await settings.set(SettingKeys.theme, value: "dark")
            let theme = try await settings.get(SettingKeys.theme)
            XCTAssertEqual(theme, "dark")
            let all = try await settings.all()
            XCTAssertEqual(all[SettingKeys.theme], "dark")
            let deletedSetting = try await settings.delete(SettingKeys.theme)
            XCTAssertTrue(deletedSetting)
            let deletedTheme = try await settings.get(SettingKeys.theme)
            XCTAssertNil(deletedTheme)

            let catalog = CatalogRecord(
                id: "cat-1",
                name: "目录",
                sourceKind: "imported",
                fileName: "a.json",
                storedPath: "/tmp/a.json",
                importedAt: 1,
                clipCount: 1,
                playableCount: 1,
                sourcePlatform: "x",
                sourceAccounts: "DemoUser"
            )
            let catalogPayload = try HvJSON.encodeObject(catalog)
            _ = try await client.call("storage.upsert_catalog", payload: ["catalog": catalogPayload])
            let catalogs = try await catalogService.listCatalogs()
            XCTAssertEqual(catalogs.count, 1)
            XCTAssertEqual(catalogs.first?.id, "cat-1")
            let fetched = try await catalogService.getCatalog("cat-1")
            XCTAssertEqual(fetched?.name, "目录")

            let clip = ClipRecord(
                catalogId: "cat-1",
                itemKey: "100#m1",
                postId: "100",
                mediaKey: "m1",
                account: "DemoUser",
                postUrl: "https://x.com/DemoUser/status/100",
                caption: "c",
                createdAtShanghai: "2026-02-01 12:00:00",
                createdAtEpochMs: 1,
                mediaType: "video",
                durationMs: 15000,
                durationLabel: "0:15",
                width: 1280,
                height: 720,
                mp4Url: "https://video.twimg.com/a.mp4",
                bitRate: 1_200_000,
                sortIndex: 0,
                variantsJson: "[]"
            )
            let clipsPayload = try HvJSON.encodeAny([clip])
            _ = try await client.call("storage.upsert_clips", payload: ["clips": clipsPayload])
            let clips = try await catalogService.loadClips(catalogId: "cat-1")
            XCTAssertEqual(clips.count, 1)
            XCTAssertEqual(clips.first?.itemKey, "100#m1")

            let favorite = CatalogMapping.toFavorite(clip, createdAtEpochSeconds: 5)
            try await library.addFavorite(favorite)
            let favorites = try await library.listFavorites()
            XCTAssertEqual(favorites.count, 1)
            XCTAssertEqual(favorites.first?.title, "c")
            let removedFavorite = try await library.removeFavorite(siteKey: favorite.siteKey, dramaId: favorite.dramaId)
            XCTAssertTrue(removedFavorite)

            let history = CatalogMapping.toHistory(clip, positionMs: 1000, durationMs: 60_000, finished: false, watchedAtEpochSeconds: 9)
            try await library.saveHistory(history)
            let histories = try await library.listHistory()
            XCTAssertEqual(histories.first?.positionMs, 1000)
            let removedHistory = try await library.removeHistory(siteKey: history.siteKey, dramaId: history.dramaId)
            XCTAssertTrue(removedHistory)

            let source = PluginSourceRecord(
                catalogId: "plugin.demo",
                manifestId: "com.example.demo",
                version: "1.0.0",
                apiVersion: "1",
                origins: "https://example.com",
                installedAt: 1
            )
            try await library.savePluginSource(source)
            let sources = try await library.listPluginSources()
            XCTAssertEqual(sources.first?.manifestId, "com.example.demo")
            let deletedSource = try await library.deletePluginSource(catalogId: "plugin.demo")
            XCTAssertTrue(deletedSource)

            let deletedCatalog = try await catalogService.deleteCatalog("cat-1")
            XCTAssertTrue(deletedCatalog)
            let remaining = try await catalogService.listCatalogs()
            XCTAssertTrue(remaining.isEmpty)

            try await settings.set("persist", value: "yes")
        }

        // 重新打开同一 SQLite 文件验证真实持久化。
        do {
            let reopened = try HvCoreClient.open(databasePath: databasePath)
            defer { reopened.close() }
            let settings = SettingsService(client: reopened)
            let persisted = try await settings.get("persist")
            XCTAssertEqual(persisted, "yes")
        }
    }

    func testCatalogServiceImportExportDelete() async throws {
        let directory = try TestSupport.tempDirectory("hv-catalog-service")
        defer { try? FileManager.default.removeItem(at: directory) }
        let catalogDirectory = directory.appendingPathComponent("catalogs", isDirectory: true)

        let client = try HvCoreClient.open()
        defer { client.close() }
        let service = CatalogService(client: client, catalogDirectory: catalogDirectory)

        let imported = try await service.importCatalog(catalogJson: sampleCatalog, fileName: "real.json")
        XCTAssertEqual(imported.record.name, "演示目录")
        XCTAssertEqual(imported.record.sourcePlatform, "x")
        XCTAssertEqual(imported.record.sourceAccounts, "DemoUser")
        XCTAssertEqual(imported.record.clipCount, 1)
        XCTAssertEqual(imported.record.playableCount, 1)
        XCTAssertTrue(FileManager.default.fileExists(atPath: imported.record.storedPath))
        XCTAssertEqual(imported.clips.count, 1)
        XCTAssertEqual(imported.clips.first?.itemKey, "100#m1")

        let catalogs = try await service.listCatalogs()
        XCTAssertEqual(catalogs.count, 1)
        XCTAssertEqual(catalogs.first?.id, imported.record.id)

        let exported = try await service.exportCatalogJson(catalogId: imported.record.id)
        XCTAssertTrue(exported.contains("keep-video"))
        XCTAssertTrue(exported.contains("customMeta"))

        let missing = await TestSupport.expectAsyncError("NOT_FOUND") {
            _ = try await service.exportCatalogJson(catalogId: "missing")
        }
        XCTAssertNotNil(missing)

        let deleted = try await service.deleteCatalog(imported.record.id)
        XCTAssertTrue(deleted)
        let afterDelete = try await service.listCatalogs()
        XCTAssertTrue(afterDelete.isEmpty)
        XCTAssertFalse(FileManager.default.fileExists(atPath: imported.record.storedPath))
    }
}
