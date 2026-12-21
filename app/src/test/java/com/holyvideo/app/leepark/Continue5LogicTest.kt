package com.holyvideo.app.leepark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue5LogicTest {
    private fun mediaWork(source: String, id: String, media: JSONArray): ParkWork = ParkWork(
        source = source,
        id = id,
        title = "Work $id",
        cover = "https://cdn.test/$id-cover.jpg",
        mediaKind = "album",
        rawJson = JSONObject().put("id", id).put("title", "Work $id")
            .put("media", media).toString(),
    )

    @Test
    fun albumEntriesExpandEveryMediaWhenUncollapsedAndAggregateWhenCollapsed() {
        val workA = mediaWork(
            "src", "a",
            JSONArray()
                .put(JSONObject().put("id", "s1").put("type", "image").put("order", 0).put("preview", "https://cdn.test/s1.jpg"))
                .put(JSONObject().put("id", "v1").put("type", "video").put("order", 1).put("preview", "https://cdn.test/v1.mp4"))
                .put(JSONObject().put("id", "s2").put("type", "image").put("order", 2).put("previewResource", JSONObject().put("url", "https://res.test/s2"))),
        )
        val workB = mediaWork(
            "src", "b",
            JSONArray()
                .put(JSONObject().put("id", "v2").put("type", "video").put("order", 0)
                    .put("previewResource", JSONObject().put("url", "https://res.test/v2"))),
        )
        val works = listOf(workA, workB)

        val expanded = buildAlbumEntries(works, "all", collapseGroups = false)
        assertEquals(listOf("s1", "v1", "s2", "v2"), expanded.map { it.media.id })
        assertEquals(listOf(0, 1, 2, 0), expanded.map { it.mediaIndex })
        assertEquals(listOf(3, 3, 3, 1), expanded.map { it.count })

        val collapsed = buildAlbumEntries(works, "all", collapseGroups = true)
        assertEquals(listOf("s1", "v2"), collapsed.map { it.media.id })
        assertEquals(listOf(3, 1), collapsed.map { it.count })
        assertEquals(listOf("a", "b"), collapsed.map { it.work.id })

        val videos = buildAlbumEntries(works, "video", collapseGroups = false)
        assertEquals(listOf("v1", "v2"), videos.map { it.media.id })
        assertEquals(listOf(1, 0), videos.map { it.mediaIndex })
        assertEquals(listOf(1, 1), videos.map { it.count })
        val videosCollapsed = buildAlbumEntries(works, "video", collapseGroups = true)
        assertEquals(listOf("v1", "v2"), videosCollapsed.map { it.media.id })
        assertEquals(listOf(1, 1), videosCollapsed.map { it.count })

        val images = buildAlbumEntries(works, "image", collapseGroups = false)
        assertEquals(listOf("s1", "s2"), images.map { it.media.id })
        // 视频无 preview 时预览为空；图片无 preview 时回退到作品封面
        assertEquals("", albumEntryPreview(expanded.first { it.media.id == "v2" }))
        assertEquals("https://cdn.test/a-cover.jpg", albumEntryPreview(images.first { it.media.id == "s2" }))
    }

    @Test
    fun subscriptionAlbumArgsParseAndMergeDedupeMediaInOrder() {
        val args = JSONArray(buildSubscriptionAlbumArgs("channel:123", 2, "cursor-2"))
        assertEquals("channel:123", args.getJSONObject(0).getString("target"))
        assertEquals(2, args.getJSONObject(1).getInt("page"))
        assertEquals("cursor-2", args.getJSONObject(1).getString("cursor"))
        val argsNull = JSONArray(buildSubscriptionAlbumArgs("x", 1, null))
        assertTrue(argsNull.getJSONObject(1).isNull("cursor"))

        val pageJson = JSONObject()
            .put("cursor", "next-3")
            .put("hasNext", true)
            .put("items", JSONArray()
                .put(JSONObject().put("id", "p1").put("title", "Post 1").put("text", "hello")
                    .put("media", JSONArray()
                        .put(JSONObject().put("id", "m2").put("type", "image").put("order", 2).put("preview", "https://cdn.test/2.jpg"))
                        .put(JSONObject().put("id", "m1").put("type", "image").put("order", 1).put("preview", "https://cdn.test/1.jpg"))))
                .put(JSONObject().put("id", ""))
                .put(JSONObject().put("id", "p2").put("text", "only text")))
        val parsed = parseSubscriptionAlbumPage("src", pageJson.toString())
        assertEquals(listOf("p1", "p2"), parsed.works.map { it.id })
        assertEquals("only text", parsed.works[1].title)
        assertEquals("next-3", parsed.nextCursor)
        assertTrue(parsed.hasNext)
        val invalid = parseSubscriptionAlbumPage("src", "not-json")
        assertTrue(invalid.works.isEmpty())
        assertNull(invalid.nextCursor)
        assertFalse(invalid.hasNext)

        val existing = parsed.works.take(1)
        val incoming = listOf(
            ParkWork(
                source = "src", id = "p1", title = "Post 1 updated", cover = "", mediaKind = "album",
                rawJson = JSONObject().put("id", "p1").put("title", "Post 1 updated")
                    .put("media", JSONArray()
                        .put(JSONObject().put("id", "m3").put("type", "video").put("order", 3).put("url", "https://cdn.test/3.mp4"))
                        .put(JSONObject().put("id", "m2").put("type", "image").put("order", 2).put("preview", "https://cdn.test/2b.jpg")))
                    .toString(),
            ),
            ParkWork(
                source = "src", id = "p3", title = "Post 3", cover = "", mediaKind = "album",
                rawJson = JSONObject().put("id", "p3").put("title", "Post 3").toString(),
            ),
        )
        val merged = mergeSubscriptionAlbumWorks("src", existing, incoming)
        assertEquals(listOf("p1", "p3"), merged.map { it.id })
        val mergedObj = JSONObject(merged[0].rawJson)
        assertEquals("Post 1 updated", merged[0].title)
        val mediaIds = mergedObj.getJSONArray("media").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }
        }
        assertEquals(listOf("m1", "m2", "m3"), mediaIds)
        assertEquals("https://cdn.test/2b.jpg", mergedObj.getJSONArray("media").getJSONObject(1).getString("preview"))
    }

    @Test
    fun dictionaryLocaleMappingAndGuideClaimRelease() {
        assertEquals("zh-Hans", dictionaryLocaleFor("zh-CN"))
        assertEquals("zh-Hant", dictionaryLocaleFor("zh-TW"))
        assertEquals("ja", dictionaryLocaleFor("ja"))
        val source = "src-locale-test"
        assertTrue(ParkDictionaryGuideSeen.claim(source, "zh-Hans"))
        assertFalse(ParkDictionaryGuideSeen.claim(source, "zh-Hans"))
        assertTrue(ParkDictionaryGuideSeen.claim(source, "zh-Hant"))
        ParkDictionaryGuideSeen.release(source, "zh-Hans")
        assertTrue(ParkDictionaryGuideSeen.claim(source, "zh-Hans"))
        ParkDictionaryGuideSeen.release(source, "zh-Hans")
        ParkDictionaryGuideSeen.release(source, "zh-Hant")
    }

    @Test
    fun tavernProposalReviewParsesCardAndChanges() {
        val raw = JSONObject()
            .put("card", "{\"name\":\"A\"}")
            .put("changes", JSONArray()
                .put(JSONObject().put("id", "name").put("label", "名称").put("value", "A"))
                .put(JSONObject().put("id", "empty"))
                .put(JSONObject().put("id", "entries").put("label", "词条").put("value", JSONObject().put("n", 2))))
            .toString()
        val review = parseTavernProposalReview(raw)
        assertEquals("{\"name\":\"A\"}", review.card)
        assertEquals(3, review.changes.size)
        assertEquals("name" to "名称：A", review.changes[0])
        assertEquals("empty" to "empty：", review.changes[1])
        assertTrue(review.changes[2].second.startsWith("词条："))
        assertTrue(review.changes[2].second.contains("\"n\":2"))
        val bad = parseTavernProposalReview("not-json")
        assertEquals("", bad.card)
        assertTrue(bad.changes.isEmpty())
    }

    @Test
    fun pluginBatchCandidatesFilterByActionAndOrigin() {
        val rows = listOf(
            JSONObject().put("key", "builtin-one").put("origin", "builtin"),
            JSONObject().put("key", "official-one").put("origin", "official"),
            JSONObject().put("key", "third-one").put("origin", "thirdParty"),
            JSONObject().put("key", "default-origin"),
        )
        val all = rows.map { it.getString("key") }.toSet()
        val (restore, restoreSkipped) = batchPluginCandidates(rows, all, "restore")
        assertEquals(listOf("builtin-one", "official-one", "default-origin"), restore.map { it.getString("key") })
        assertEquals(1, restoreSkipped)
        val (uninstall, uninstallSkipped) = batchPluginCandidates(rows, all, "uninstall")
        assertEquals(listOf("third-one"), uninstall.map { it.getString("key") })
        assertEquals(3, uninstallSkipped)
        val (subset, subsetSkipped) = batchPluginCandidates(rows, setOf("third-one", "unknown"), "restore")
        assertTrue(subset.isEmpty())
        assertEquals(1, subsetSkipped)
    }

    @Test
    fun startupPluginChangeIdentityAndIgnoredVersionCheck() {
        val desc = JSONObject()
            .put("existing", JSONObject().put("key", "official.old").put("version", "1.0.0"))
            .put("entry", JSONObject().put("key", "official.new").put("version", "2.0.0"))
            .toString()
        assertEquals("official.new" to "2.0.0", pluginChangeIdentity(desc))
        val existingOnly = JSONObject().put("existing", JSONObject().put("key", "k").put("version", "1.1.0")).toString()
        assertEquals("k" to "1.1.0", pluginChangeIdentity(existingOnly))
        assertNull(pluginChangeIdentity("{}"))
        assertNull(pluginChangeIdentity("bad"))

        val ignored = mapOf("k" to "1.1.0")
        assertTrue(isIgnoredSourceUpdate("k", "1.1.0", ignored))
        assertFalse(isIgnoredSourceUpdate("k", "1.1.1", ignored))
        assertFalse(isIgnoredSourceUpdate("other", "1.1.0", ignored))
        assertFalse(isIgnoredSourceUpdate("", "", ignored))
    }
}
