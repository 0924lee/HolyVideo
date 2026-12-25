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
            "coverCipher.material" to buildJsonObject { put("raw", "0123456789abcdef") },
        )
        for ((op, payload) in calls) {
            val result = HostBusinessNative.call(op, payload)
            assertTrue("$op expected Success, got $result (${HostBusinessNative.lastError})", result is HostBusinessResult.Success)
        }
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
