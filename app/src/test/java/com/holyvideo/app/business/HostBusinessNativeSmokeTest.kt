package com.holyvideo.app.business

import com.holyvideo.app.catalog.SourceDocument
import com.holyvideo.app.cms.CmsAuthorDirectory
import com.holyvideo.app.cms.CmsCounts
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsItem
import com.holyvideo.app.cms.CmsTagDirectory
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessNativeSmokeTest {
    @Test
    fun nativeLibraryLoadsAndAnswersEveryCoarseCall() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val minimalPack = """{"schemaVersion":1,"manifest":{"id":"x","apiVersion":"1","runtime":{"kind":"quickjs","entry":"inline"},"capabilities":{}},"code":"c"}"""
        val minimalBundle = """{"bundleVersion":1,"sources":[$minimalPack]}"""
        val minimalDetail = CmsDetail(
            item = CmsItem(
                vodId = "1", name = "n", pic = "", blurb = "", typeName = "", year = "", area = "", remarks = "",
            ),
            lines = emptyList(),
            lineIndex = 0,
            counts = CmsCounts(),
        )
        val calls: List<Pair<String, JsonObject>> = listOf(
            "share.decode" to buildJsonObject { put("text", shareCode("{}")) },
            "share.decodeBody" to buildJsonObject { put("body", shareCode("{}").removePrefix("hghubx-src://")) },
            "import.route" to buildJsonObject { put("raw", "hello") },
            "subscription.looksLike" to buildJsonObject { put("text", "{}") },
            "subscription.parse" to buildJsonObject { put("text", "{}"); put("allowHttp", false) },
            "subscription.merge" to buildJsonObject { put("texts", buildJsonArray { }); put("allowHttp", false) },
            "pluginPackage.looksLikePackage" to buildJsonObject { put("text", minimalPack) },
            "pluginPackage.looksLikeBundle" to buildJsonObject { put("text", minimalBundle) },
            "pluginPackage.parse" to buildJsonObject { put("text", minimalPack) },
            "pluginPackage.parseBundle" to buildJsonObject { put("text", minimalBundle) },
            "catalog.parseFile" to buildJsonObject { put("fileName", "a.md"); put("text", "# only") },
            "catalog.parseJson" to buildJsonObject { put("fileName", "a.json"); put("text", "{}") },
            "catalog.parseMarkdown" to buildJsonObject { put("fileName", "a.md"); put("text", "# only") },
            "catalog.parseCsv" to buildJsonObject { put("fileName", "a.csv"); put("text", "") },
            "catalog.parseCsvRows" to buildJsonObject { put("text", "a,b\n") },
            "catalog.suggestName" to buildJsonObject { put("fileName", "a.json"); put("posts", buildJsonArray { }); put("metaName", "") },
            "catalog.groupName" to buildJsonObject { put("posts", buildJsonArray { }) },
            "catalog.canonicalPostUrl" to buildJsonObject { put("account", "a"); put("postId", "1"); put("raw", "") },
            "catalog.parseStatus" to buildJsonObject { put("raw", "") },
            "catalogSource.resolve" to buildJsonObject { put("document", sourceDocumentJson(SourceDocument())); put("preferStored", false) },
            "catalogSource.configure" to buildJsonObject { put("raw", "demo") },
            "catalogSource.label" to buildJsonObject { put("platform", "x"); put("handles", buildJsonArray { add(JsonPrimitive("a")) }) },
            "catalogSource.encodeAccounts" to buildJsonObject { put("handles", buildJsonArray { add(JsonPrimitive("a")) }) },
            "catalogSource.decodeAccounts" to buildJsonObject { put("raw", "a,b") },
            "catalogJoiner.build" to buildJsonObject { put("posts", buildJsonArray { }); put("playables", buildJsonArray { }) },
            "catalogJoiner.indexOf" to buildJsonObject { put("posts", buildJsonArray { }) },
            "catalogJoiner.newestFirst" to buildJsonObject { put("clips", buildJsonArray { }) },
            "sourceVariants.normalize" to buildJsonObject {
                put("raw", buildJsonArray { })
                put("bestUrl", "")
                put("width", 0)
                put("height", 0)
                put("bitRate", 0)
            },
            "sourceVariants.cleanLabel" to buildJsonObject { put("raw", "1080p") },
            "sourceVariants.encode" to buildJsonObject { put("variants", buildJsonArray { }) },
            "sourceVariants.decode" to buildJsonObject { put("raw", "[]") },
            "sourceVariants.select" to buildJsonObject {
                put("variants", buildJsonArray { })
                put("tier", buildJsonObject { put("kind", "max"); put("value", 0) })
            },
            "sourceVariants.choose" to buildJsonObject {
                put("variants", buildJsonArray { })
                put("tier", buildJsonObject { put("kind", "side"); put("value", 720) })
            },
            "xTimeline.user" to buildJsonObject { put("root", "{}") },
            "xTimeline.page" to buildJsonObject { put("root", "{}"); put("includeNestedReposts", false) },
            "xTimeline.linkedTweet" to buildJsonObject { put("root", "{}") },
            "xHandles.normalize" to buildJsonObject { put("raw", "demo") },
            "xHandles.userId" to buildJsonObject { put("raw", "123") },
            "xSafety.disallowed" to buildJsonObject { put("parts", buildJsonArray { add(JsonPrimitive("safe")) }) },
            "xCatalogWriter.build" to buildJsonObject {
                put("rawPosts", buildJsonArray { })
                put("account", "demo")
                put("ownerId", "1")
                put("collectedAtEpochMs", 0)
                put("includeRetweets", false)
                put("skipReplies", false)
                put("keepForeignVideos", false)
                put("splitAfter", 400)
            },
            "macCms.categories" to buildJsonObject { put("text", """{"class":[]}""") },
            "macCms.page" to buildJsonObject { put("text", """{"list":[]}"""); put("api", "https://api.example.com") },
            "macCms.detail" to buildJsonObject {
                put("text", """{"list":[{"vod_id":"1","vod_play_url":"a${'$'}https://cdn/a.mp4"}]}""")
                put("api", "https://api.example.com")
                put("vodId", "1")
            },
            "cmsDirectoryCache.writeTags" to buildJsonObject { put("directory", cmsTagDirectoryJson(CmsTagDirectory())) },
            "cmsDirectoryCache.readTags" to buildJsonObject { put("payload", """{"total":-1,"groupCount":-1,"missing":false,"groups":[]}""") },
            "cmsDirectoryCache.writeAuthors" to buildJsonObject { put("directory", cmsAuthorDirectoryJson(CmsAuthorDirectory())) },
            "cmsDirectoryCache.readAuthors" to buildJsonObject { put("payload", """{"total":-1,"missing":false,"pages":1,"people":[]}""") },
            "pluginPages.page" to buildJsonObject { put("text", "{}"); put("fallbackPage", 1); put("albums", false) },
            "pluginPages.works" to buildJsonObject { put("text", "{}"); put("fallbackPage", 1) },
            "pluginPages.detail" to buildJsonObject { put("text", "{}"); put("vodId", "1") },
            "pluginPages.comments" to buildJsonObject { put("text", "{}"); put("episode", 1) },
            "pluginPages.segments" to buildJsonObject { put("text", "{}") },
            "pluginPages.attachPlayback" to buildJsonObject {
                put("detail", cmsDetailJson(minimalDetail))
                put("postPayload", "")
                put("playbackPayload", "")
                put("origin", "https://cdn.example")
            },
            "pluginPages.body" to buildJsonObject { put("html", "<p>x</p>") },
            "pluginPages.prose" to buildJsonObject { put("blurb", "a"); put("body", "b") },
            "pluginPages.playbackUrl" to buildJsonObject { put("text", """{"video_url":"https://a/b"}""") },
            "pluginPages.runtimeCategories" to buildJsonObject { put("text", "{}") },
            "pluginPages.tags" to buildJsonObject { put("text", "{}") },
            "pluginPages.searchHot" to buildJsonObject { put("text", "{}") },
            "pluginPages.authorDirectory" to buildJsonObject { put("text", "{}") },
            "pluginPages.tagDirectory" to buildJsonObject { put("text", "{}") },
            "pluginPages.related" to buildJsonObject { put("text", "{}") },
            "pluginPages.mirrors" to buildJsonObject { put("text", "{}") },
            "pluginPages.withCoversPage" to buildJsonObject {
                put("page", cmsPageJson(com.holyvideo.app.cms.CmsPage(emptyList(), 1, 1, 0)))
                put("origin", "https://cdn.example")
            },
            "pluginPages.withCoversDetail" to buildJsonObject {
                put("detail", cmsDetailJson(minimalDetail))
                put("origin", "https://cdn.example")
            },
            "pluginPages.withCoversItems" to buildJsonObject {
                put("items", buildJsonArray { })
                put("origin", "https://cdn.example")
            },
            "pluginInline.register" to buildJsonObject {
                put("sourceId", "demo")
                put("playlist", "#EXTM3U\nseg.ts\n")
                put("baseUrl", "https://cdn.example/play/")
                put("children", buildJsonArray { })
                put("scope", "0123456789abcdef")
            },
            "pluginPlay.parse" to buildJsonObject {
                put("text", """{"video_url":"https://cdn.example/a.mp4"}""")
                put("sourceId", "demo")
                put("scopeSeed", "0000000000000000")
            },
            "share.encode" to buildJsonObject { put("json", "{}") },
            "cmsImport.plan" to buildJsonObject { put("existing", buildJsonArray { }); put("sites", buildJsonArray { }); put("takenIds", buildJsonArray { }) },
            "cmsImport.missing" to buildJsonObject { put("existing", buildJsonArray { }); put("listedApis", buildJsonArray { }) },
            "cmsImport.newId" to buildJsonObject { put("host", "api.example"); put("api", "https://api.example/a"); put("taken", buildJsonArray { }) },
            "cmsImport.shortHash" to buildJsonObject { put("api", "https://api.example/a") },
            "catalogExport.postsOf" to buildJsonObject { put("clips", buildJsonArray { }) },
            "catalogExport.document" to buildJsonObject { put("catalog", buildJsonObject { put("id", "c1"); put("name", "n") }); put("posts", buildJsonArray { }) },
            "catalogExport.entryName" to buildJsonObject { put("title", "demo"); put("fileName", "demo.json"); put("used", buildJsonArray { }) },
            "catalogExport.zip" to buildJsonObject {
                put("listed", buildJsonArray {
                    add(buildJsonObject {
                        put("catalog", buildJsonObject { put("id", "c1"); put("name", "demo"); put("fileName", "demo.json") })
                        put("clips", buildJsonArray { })
                    })
                })
            },
            "xCookie.parse" to buildJsonObject { put("text", "auth_token=a; ct0=b"); put("nowEpochMs", 0) },
            "xCookie.choose" to buildJsonObject { put("paste", "auth_token=a; ct0=b"); put("authToken", ""); put("ct0", ""); put("saved", kotlinx.serialization.json.JsonNull); put("remember", false); put("nowEpochMs", 0) },
            "cmsSearch.stableId" to buildJsonObject { put("item", buildJsonObject { put("vodId", "1"); put("name", "n") }) },
            "cmsSearch.gridKey" to buildJsonObject { put("item", buildJsonObject { put("vodId", "1"); put("name", "n") }); put("index", 0) },
            "cmsSearch.append" to buildJsonObject { put("existing", buildJsonArray { }); put("incoming", buildJsonArray { }) },
            "cmsSeasons.isVideoSeason" to buildJsonObject { put("item", buildJsonObject { put("vodId", "1"); put("name", "n") }) },
            "cmsSeasons.sameSeries" to buildJsonObject { put("seriesId", "1"); put("item", buildJsonObject { put("vodId", "1"); put("name", "n") }) },
            "cmsSeasons.label" to buildJsonObject { put("item", buildJsonObject { put("vodId", "1"); put("name", "第一季") }) },
            "cmsSeasons.query" to buildJsonObject { put("title", "测试 第一季") },
            "cmsSeasons.selectedIndex" to buildJsonObject { put("vodIds", buildJsonArray { add(JsonPrimitive("1")) }); put("vodId", "1") },
            "cmsSeasons.options" to buildJsonObject { put("detail", cmsDetailJson(minimalDetail)); put("extra", buildJsonArray { }) },
            "cmsPlayCacheKey.normalizeUrl" to buildJsonObject { put("url", "https://cdn.example/a.mp4?sign=1") },
            "cmsPlayCacheKey.stripClear" to buildJsonObject { put("url", "https://cdn.example/a.mp4") },
            "cmsPlayCacheKey.stripVolatileQuery" to buildJsonObject { put("url", "https://cdn.example/a.mp4?sign=1") },
            "cmsPlayCacheKey.shouldPersist" to buildJsonObject { put("url", "https://cdn.example/a.mp4"); put("contentType", "video/mp4"); put("bytesBase64", "AA==") },
            "cmsDiskRange.entryId" to buildJsonObject { put("stableKey", "k"); put("start", 0) },
            "cmsMediaHead.takePlan" to buildJsonObject { put("position", 0); put("length", 32); put("hasHead", false); put("headSize", 64); put("warmHeadBytes", 1024); put("rangeMaxSlice", 4096) },
            "cmsPlayPreheat.parseCacheKey" to buildJsonObject { put("key", "a\u0000b\u00000\u00000\u0000x") },
            "cmsPlayPreheat.planWarm" to buildJsonObject { put("url", "https://cdn.example/a.mp4"); put("decryptKind", kotlinx.serialization.json.JsonNull); put("decryptKeySize", 0); put("apiOrigin", ""); put("attachSite", false); put("extraHeaders", buildJsonArray { }); put("playHeaders", buildJsonArray { }) },
            "cmsHls.extractTargets" to buildJsonObject { put("playlistText", "#EXTM3U\nseg1.ts"); put("playlistUrl", "https://cdn.example/live/a.m3u8"); put("initialSegments", 1) },
            "cmsHls.guessType" to buildJsonObject { put("url", "https://cdn.example/a.m3u8"); put("isPlaylist", true) },
            "neighbor.startupBytes" to buildJsonObject { put("bitRate", 1_000_000); put("ahead", true) },
            "neighbor.hole" to buildJsonObject { put("cachedBytes", 0); put("wanted", 1024) },
            "neighbor.httpOnly" to buildJsonObject { put("neighbors", buildJsonArray { }) },
            "neighbor.preloadPlan" to buildJsonObject { put("targets", buildJsonArray { }); put("headers", buildJsonArray { }); put("defaultAgent", "HV") },
            "cmsProxy.decide" to buildJsonObject { put("https", true); put("socksHost", ""); put("socksPort", 0); put("httpHost", ""); put("httpPort", 0); put("httpsHost", ""); put("httpsPort", 0); put("selected", buildJsonArray { }) },
            "cmsUrls.host" to buildJsonObject { put("raw", "https://cdn.example/a") },
            "cmsUrls.origin" to buildJsonObject { put("api", "https://cdn.example/a") },
            "cmsUrls.resolveCover" to buildJsonObject { put("api", "https://cdn.example"); put("raw", "/a.jpg") },
            "cmsUrls.blockedHost" to buildJsonObject { put("host", "127.0.0.1") },
            "cmsUrls.classifyApi" to buildJsonObject { put("raw", "https://cdn.example/api.php") },
            "cmsUrls.normalizeListUrl" to buildJsonObject { put("raw", "https://cdn.example/list.json") },
            "telegram.document" to buildJsonObject { put("title", "t"); put("username", "u"); put("chatId", -100123456); put("videos", buildJsonArray { }) },
            "telegram.coverMediaKey" to buildJsonObject { put("videos", buildJsonArray { }) },
            "telegram.refreshTarget" to buildJsonObject { put("username", "u"); put("chatId", -100123456) },
            "telegram.summarize" to buildJsonObject { put("title", "t"); put("kept", 1); put("blocked", 0); put("complete", true) },
            "telegramThumb.ordered" to buildJsonObject { put("visible", buildJsonArray { }); put("nearby", buildJsonArray { }) },
            "telegramThumb.stillSlots" to buildJsonObject { put("gridOpen", true); put("playbackHungry", false) },
            "telegramThumb.batches" to buildJsonObject { put("keys", buildJsonArray { }); put("limit", 20) },
            "telegramThumb.victims" to buildJsonObject { put("entries", buildJsonArray { }); put("maxBytes", 1024); put("pinned", buildJsonArray { }) },
            "telegramThumb.simulate" to buildJsonObject { put("visible", 1); put("nearby", 0); put("readParallel", 1); put("stillSlots", 1); put("keysPerRead", 1); put("visibleFirst", true); put("readDelay", 1); put("stillDelay", 1) },
            "pikpak.document" to buildJsonObject { put("title", "t"); put("accountId", "a"); put("folderId", "f"); put("folderPath", "/"); put("videos", buildJsonArray { }) },
            "pikpakQualities.fromDrafts" to buildJsonObject { put("drafts", buildJsonArray { }) },
            "pikpakQualities.select" to buildJsonObject { put("options", buildJsonArray { }); put("tierKind", "max"); put("tierValue", 0) },
            "pikpakQualities.shown" to buildJsonObject { put("options", buildJsonArray { }); put("tierKind", "max"); put("tierValue", 0); put("startedUrl", kotlinx.serialization.json.JsonNull) },
            "pikpakQualities.asVariants" to buildJsonObject { put("gcid", "g"); put("fileId", "f"); put("options", buildJsonArray { }) },
            "pikpakQualities.compact" to buildJsonObject { put("option", buildJsonObject { put("mediaId", kotlinx.serialization.json.JsonNull); put("label", "1080p"); put("width", 1920); put("height", 1080); put("bitRate", 0); put("original", false) }) },
            "pikpakQualities.playingLabel" to buildJsonObject { put("option", buildJsonObject { put("mediaId", kotlinx.serialization.json.JsonNull); put("label", "原文件 1080p"); put("width", 1920); put("height", 1080); put("bitRate", 0); put("original", true) }) },
            "pikpakQualities.stripOriginalResolution" to buildJsonObject { put("label", "原文件 1080p") },
            "catalogRefresh.writeFor" to buildJsonObject { put("existing", buildJsonArray { }); put("incoming", buildJsonArray { }); put("complete", true); put("kind", "replace") },
            "catalogRefresh.rowAfter" to buildJsonObject { put("catalog", buildJsonObject { put("id", "c1"); put("name", "n") }); put("clips", buildJsonArray { }); put("now", 1) },
            "catalogRefresh.note" to buildJsonObject { put("progress", buildJsonObject { }); put("kind", "Updated") },
            "cmsRepository.isFresh" to buildJsonObject { put("now", 10); put("fetchedAt", 5); put("ttl", 100); put("hasValue", true) },
            "cmsRepository.overflowIds" to buildJsonObject { put("ids", buildJsonArray { add(JsonPrimitive("1")); add(JsonPrimitive("2")) }); put("cap", 1) },
            "cmsRepository.browsePlan" to buildJsonObject { put("typeId", kotlinx.serialization.json.JsonNull); put("page", 1) },
            "cmsRepository.searchPlan" to buildJsonObject { put("word", "test"); put("page", 1) },
            "pluginRepo.acceptedPlaybackUrl" to buildJsonObject { put("url", "https://cdn.example/a.mp4") },
            "pluginRepo.cacheQuery" to buildJsonObject { put("raw", "a"); put("sort", "hot") },
            "pluginRepo.cacheVod" to buildJsonObject { put("vodId", "1"); put("stream", "post") },
            "pluginRepo.jsonQuote" to buildJsonObject { put("text", "a\"b") },
            "pluginRepo.splitLines" to buildJsonObject { put("raw", "a\nb") },
            "libraryRepository.dedupe" to buildJsonObject { put("rows", buildJsonArray { }) },
            "libraryRepository.sideShelf" to buildJsonObject { put("platform", "plugin") },
            "libraryRepository.preferredCatalogId" to buildJsonObject { put("catalogs", buildJsonArray { }) },
            "cmsCacheFirst.retriable" to buildJsonObject { put("cancellation", false); put("timeout", true); put("network", false); put("cmsError", false); put("recoverable", false) },
        )
        for ((op, payload) in calls) {
            val result = HostBusinessNative.call(op, payload)
            assertTrue("$op expected Success, got $result (${HostBusinessNative.lastError})", result is HostBusinessResult.Success)
        }
        val zipBytes = HostBusinessNative.exportCatalogZip(buildJsonObject {
            put("listed", buildJsonArray {
                add(buildJsonObject {
                    put("catalog", buildJsonObject { put("id", "c1"); put("name", "demo"); put("fileName", "demo.json") })
                    put("clips", buildJsonArray { })
                })
            })
        })
        assertTrue("exportCatalogZip returned null: ${HostBusinessNative.lastError}", zipBytes != null && zipBytes.size > 30)
        assertArrayEquals(
            ByteArray(0),
            HostBusinessNative.decryptCover(ByteArray(0), "aes-128-cbc", "0123456789abcdef", "abcdef0123456789"),
        )
    }

    private fun shareCode(json: String): String {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        return "hghubx-src://" + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }
}
