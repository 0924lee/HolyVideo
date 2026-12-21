package com.holyvideo.app.leepark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue6LogicTest {
    @Test
    fun blocklistMatchesTagsTitleRegexAndBlockedItems() {
        val settings = JSONObject()
            .put("blockedTags", JSONArray().put("guro").put("title:*广告*").put("regex:spam\\d+").put("female:scat"))
            .put("blockedWorks", JSONObject().put("src:blocked1", "x"))
            .put("blockedAuthors", JSONObject().put("bad-author", "Bad"))
        assertTrue(ParkBlocklist.isBlocked(settings, "src", "w1", "normal", listOf("guro"), emptyList()))
        assertTrue(ParkBlocklist.isBlocked(settings, "src", "w2", "含广告内容", emptyList(), emptyList()))
        assertTrue(ParkBlocklist.isBlocked(settings, "src", "w3", "spam42", emptyList(), emptyList()))
        assertTrue(ParkBlocklist.isBlocked(settings, "src", "w4", "t", listOf("female:scat"), emptyList()))
        assertTrue(ParkBlocklist.isBlocked(settings, "src", "blocked1", "t", emptyList(), emptyList()))
        assertTrue(ParkBlocklist.isBlocked(settings, "src", "w5", "t", emptyList(), listOf("bad-author")))
        assertFalse(ParkBlocklist.isBlocked(settings, "src", "w6", "普通作品", listOf("romance"), listOf("good")))
        // 分类:标签不匹配错误分类
        assertFalse(ParkBlocklist.isBlocked(settings, "src", "w7", "t", listOf("male:scat"), emptyList()))
    }

    @Test
    fun detailExtrasParseVariantsRelatedSectionsAndMergeReadStates() {
        val variants = JSONArray()
            .put(JSONObject().put("id", "original").put("title", "Original"))
            .put(JSONObject().put("id", "v2").put("title", "Other Version").put("cover", "https://c/2")
                .put("editions", JSONArray().put("uncensored").put("chinese")))
        val parsedVariants = ParkDetailExtras.parseVariantWorks("src", "original", variants)
        assertEquals(listOf("v2"), parsedVariants.map { it.id })
        assertEquals("uncensored · chinese", ParkDetailExtras.variantLabel(parsedVariants[0]))

        val sections = JSONArray().put(JSONObject().put("title", "同作者")
            .put("items", JSONArray().put(JSONObject().put("id", "r1").put("title", "Related 1"))))
        val relatedSections = ParkDetailExtras.parseRelatedSections("src", sections)
        assertEquals(1, relatedSections.size)
        assertEquals("同作者", relatedSections[0].first)
        assertEquals("r1", relatedSections[0].second[0].id)

        val remote = listOf(
            ParkChapter("c1", "第一章", 0, false, 0, 0, 0, 0),
            ParkChapter("c2", "第二章", 1, false, 0, 0, 0, 0),
            ParkChapter("c3", "第三章", 2, false, 0, 0, 0, 0),
        )
        val local = listOf(
            ParkChapter("c1", "第一章", 0, true, 8, 10, 0, 0),
            ParkChapter("c2", "第二章", 1, false, 3, 10, 25, 100),
        )
        val merged = ParkDetailExtras.mergeChapterReadStates(remote, local)
        assertTrue(merged[0].read)
        assertEquals(8, merged[0].lastPage)
        assertEquals(25, merged[1].position)
        assertFalse(merged[2].read)
    }

    @Test
    fun subscriptionExtrasFlattenPostVideosAndPreviewOnly() {
        val post = ParkWork(
            "src", "post1", "帖子", "", mediaKind = "album",
            rawJson = JSONObject().put("id", "post1").put("title", "帖子")
                .put("url", "https://site/post1")
                .put("media", JSONArray()
                    .put(JSONObject().put("id", "m0").put("type", "image").put("preview", "https://cdn/0.jpg"))
                    .put(JSONObject().put("id", "m1").put("type", "video").put("preview", "https://cdn/1.jpg")
                        .put("episodeId", "ep1").put("previewOnly", true))
                    .put(JSONObject().put("id", "m2").put("type", "video").put("url", "https://cdn/2.mp4")))
                .toString(),
        )
        val videos = SubscriptionExtras.flattenPostVideos("src", listOf(post))
        assertEquals(2, videos.size)
        assertTrue(videos.all { it.mediaKind == "video" })
        assertEquals("post1:video:1", videos[0].id)
        assertEquals("https://cdn/2.mp4", JSONObject(videos[1].rawJson).optJSONArray("media").getJSONObject(0).getString("url"))
        // 帖子 previewOnly 检测
        val previewPost = ParkWork("src", "p2", "t", "", rawJson = JSONObject()
            .put("media", JSONArray().put(JSONObject().put("type", "video").put("previewOnly", true))).toString())
        assertTrue(SubscriptionExtras.isPreviewOnlyPost(previewPost))
        assertTrue(SubscriptionExtras.isPreviewOnlyPost(post))
        val normalPost = ParkWork("src", "p3", "t", "", rawJson = JSONObject()
            .put("media", JSONArray().put(JSONObject().put("type", "image"))).toString())
        assertFalse(SubscriptionExtras.isPreviewOnlyPost(normalPost))
    }

    @Test
    fun commentDisplayLogicParsesPartsBadgesAndPlainText() {
        val row = JSONObject()
            .put("badges", JSONArray().put("作者").put(JSONObject().put("label", "置顶")))
            .put("body", JSONArray()
                .put(JSONObject().put("type", "text").put("text", "你好"))
                .put(JSONObject().put("type", "link").put("text", "官网").put("url", "https://example.com"))
                .put(JSONObject().put("type", "image").put("url", "https://cdn/x.jpg")))
        val parts = CommentDisplayLogic.parseParts(row)
        assertEquals(listOf("text", "link", "image"), parts.map { it.kind })
        assertEquals(listOf("作者", "置顶"), CommentDisplayLogic.badges(row))
        assertTrue(CommentDisplayLogic.plainText(parts).contains("你好"))
        assertEquals(listOf("https://cdn/x.jpg"), CommentDisplayLogic.previewImages(parts))
        assertTrue(CommentDisplayLogic.parseParts(JSONObject().put("content", "plain")).single().text == "plain")
    }

    @Test
    fun gameLinkDetailsParseFieldsAndRenderAllText() {
        val raw = JSONObject().put("direct", true)
            .put("urls", JSONArray().put("https://pan.test/a").put("https://pan.test/b"))
            .put("extractionCodes", JSONArray().put("aaa").put("bbb"))
            .put("extractionCode", "fallback")
            .put("archivePassword", "pw123").toString()
        val parsed = GameLinkLogic.parse(raw)
        assertEquals(2, parsed.urls.size)
        assertEquals("aaa", parsed.codeAt(0))
        assertEquals("bbb", parsed.codeAt(1))
        assertEquals("pw123", parsed.archivePassword)
        assertTrue(parsed.direct)
        assertTrue(parsed.allText("游戏").contains("链接 1: https://pan.test/a"))
        assertTrue(parsed.allText("游戏").contains("解压密码: pw123"))
        // 单 url 缺省格式
        val single = GameLinkLogic.parse(JSONObject().put("url", "https://pan.test/single").put("extractionCode", "x").toString())
        assertEquals(listOf("https://pan.test/single"), single.urls)
        assertEquals("x", single.codeAt(0))
    }

    @Test
    fun voiceTimelineAndWorkFilterLogic() {
        val durations = listOf(10_000L, 20_000L, 5_000L)
        assertEquals(listOf(0L, 10_000L, 30_000L), VoiceTimelineLogic.offsets(durations))
        assertEquals(35_000L, VoiceTimelineLogic.total(durations))
        assertEquals(15_000L, VoiceTimelineLogic.position(1, 5_000L, durations))
        assertEquals(VoiceTimelinePosition(1, 5_000L, 15_000L), VoiceTimelineLogic.locate(15_000L, durations))
        assertEquals(VoiceTimelinePosition(2, 1_000L, 31_000L), VoiceTimelineLogic.locate(31_000L, durations))

        val work = JSONObject().put("voiceMediaForm", "mixed").put("voiceLanguageStatus", "chineseSubtitled")
        assertTrue(VoiceWorkFilterLogic.included(work, "all", "all"))
        assertTrue(VoiceWorkFilterLogic.included(work, "mixed", "chineseSubtitled"))
        assertFalse(VoiceWorkFilterLogic.included(work, "audioOnly", "all"))
        assertFalse(VoiceWorkFilterLogic.included(work, "all", "foreignOriginal"))
        assertEquals("纯音频", VoiceWorkFilterLogic.formLabel("audioOnly"))
        assertEquals("中文配音", VoiceWorkFilterLogic.languageLabel("chineseSpoken"))
        assertNull(VoiceWorkFilterLogic.formLabel("unknown"))
    }

    @Test
    fun novelStyleFormattingAndShortVideoPoolWindow() {
        assertEquals("serif", NovelStyleLogic.fontFamilyName("serif"))
        assertEquals("monospace", NovelStyleLogic.fontFamilyName("monospace"))
        assertEquals("sans-serif", NovelStyleLogic.fontFamilyName("system"))
        val formatted = NovelStyleLogic.formatParagraphs("第一段\n\n第二段", indent = true, paragraphGap = 20f)
        assertTrue(formatted.contains("\u3000\u3000第一段"))
        assertTrue(formatted.contains("\n\n"))
        // 图片标记不被缩进
        val img = NovelStyleLogic.formatParagraphs("![a](https://x/a.jpg)\n文本", indent = true, paragraphGap = 0f)
        assertTrue(img.startsWith("![a]"))
        assertTrue(img.contains("\u3000\u3000文本"))

        val window = ShortVideoPoolLogic.window(currentIndex = 2, itemCount = 6, preloadCount = 2, retainedCount = 1)
        assertEquals(setOf(2, 3, 4, 1), window)
        assertTrue(ShortVideoPoolLogic.window(5, 6, 2, 3).containsAll(listOf(5, 4, 3, 2)))
        assertTrue(ShortVideoPoolLogic.window(0, 0, 2, 2).isEmpty())
    }

    @Test
    fun tavernRelatedExtractionAndSummarySource() {
        val card = JSONObject().put("data", JSONObject()
            .put("name", "Alice")
            .put("character_book", JSONObject().put("name", "Alice Lore").put("entries", JSONObject()
                .put("0", JSONObject().put("keys", JSONArray().put("k1")).put("content", "c1")))))
        val book = TavernRelatedLogic.extractEmbeddedLorebook(card.toString())
        assertNotNull(book)
        val parsed = JSONObject(book!!)
        assertEquals("Alice Lore", parsed.getString("name"))
        assertEquals(1, parsed.getJSONArray("entries").length())
        assertEquals("k1", parsed.getJSONArray("entries").getJSONObject(0).getJSONArray("keys").getString(0))
        assertNull(TavernRelatedLogic.extractEmbeddedLorebook("{\"data\":{\"name\":\"A\"}}"))

        val doc = JSONObject().put("memory", "旧记忆")
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "user").put("name", "U").put("content", "hi"))
                .put(JSONObject().put("role", "assistant").put("name", "Alice").put("content", "hello")))
        val source = TavernRelatedLogic.buildSummarySource(doc)
        assertTrue(source.contains("旧记忆"))
        assertTrue(source.contains("Alice: hello"))
    }

    @Test
    fun probeSortingGroupsAndAlbumScrollMemory() {
        val keys = listOf("a", "b", "c", "d")
        val groups = mapOf("a" to "video", "b" to "video", "c" to "comic", "d" to "video")
        val results = mapOf(
            "a" to ParkProbeResult("unavailable", null, "不可用"),
            "b" to ParkProbeResult("available", 120L, "可用"),
            "c" to ParkProbeResult("login", null, "需要登录"),
            "d" to ParkProbeResult("available", 80L, "可用"),
        )
        val ordered = ParkProbeLogic.sortWithinGroups(keys, { groups[it] }, results)
        // video 组按 priority/耗时排：d(80) b(120) a(unavailable)，comic 组保持 c
        assertEquals(listOf("d", "b", "a", "c"), ordered)

        ParkAlbumScrollMemory.save("k1", 5, 20)
        assertEquals(5 to 20, ParkAlbumScrollMemory.read("k1"))
        ParkAlbumScrollMemory.clear("k1")
        assertEquals(0 to 0, ParkAlbumScrollMemory.read("k1"))
    }
}
