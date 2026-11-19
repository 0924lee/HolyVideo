package com.holyvideo.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogParserTest {
    @Test
    fun bundledAssetFilesMatchTheCollectedCatalogs() {
        val naimi = CatalogParsers.parseFile("naimi.json", asset("naimi.json"))
        val naimiClips = CatalogJoiner.build(naimi.posts).clips
        assertEquals("奶咪", naimi.suggestedName)
        assertEquals(197, naimi.posts.size)
        assertEquals(200, naimiClips.size)
        assertEquals(200, naimiClips.count { it.playable })
        assertTrue(naimiClips.all { clip ->
            if (clip.playable) clip.variants.size == 1 && clip.variants[0].url == clip.mp4Url
            else clip.variants.isEmpty()
        })
        assertEquals(setOf("Anaimiya", "Anaimiya2"), naimi.posts.map { it.account }.toSet())

        val fx = CatalogParsers.parseFile("fxhmrw.json", asset("fxhmrw.json"))
        val fxClips = CatalogJoiner.build(fx.posts).clips
        assertEquals("FXHMRW", fx.suggestedName)
        assertEquals(666, fx.posts.size)
        assertEquals(666, fxClips.count { it.playable })
        assertTrue(fxClips.all { clip ->
            clip.playable && clip.variants.size == 1 && clip.variants[0].url == clip.mp4Url
        })
        assertTrue(fxClips.all { it.account.equals("FXHMRW", ignoreCase = true) })
    }

    @Test
    fun bundledCatalogFileNamesUseGroupTitles() {
        val naimi = listOf(PostRecord(account = "Anaimiya2", postId = "1"))
        assertEquals("奶咪", CatalogParsers.suggestName("naimi.json", naimi, ""))
        val fx = listOf(PostRecord(account = "FXHMRW", postId = "2"))
        assertEquals("FXHMRW", CatalogParsers.suggestName("fxhmrw.json", fx, ""))
    }

    @Test
    fun jsonExpandsEveryAssetAndKeepsGif() {
        val parsed = CatalogParsers.parseJson("videos.json", JSON)
        assertEquals("奶咪", parsed.suggestedName)
        val clips = CatalogJoiner.build(parsed.posts).clips
        assertEquals(listOf("100#7_1", "100#7_2", "90#3_9"), clips.map { it.itemKey })
        val gif = clips.first { it.itemKey == "100#7_2" }
        assertEquals("animated_gif", gif.mediaType)
        assertEquals("https://video.twimg.com/b.mp4", gif.mp4Url)
        assertEquals("https://pbs.twimg.com/b.jpg", gif.previewImageUrl)
        assertTrue(gif.possiblySensitive)
        assertTrue(clips.first().createdAtEpochMs > clips.last().createdAtEpochMs)
    }

    @Test
    fun markdownYearTablesAndTwitterLinks() {
        val parsed = CatalogParsers.parseMarkdown("奶咪-video目录-2026.md", MARKDOWN)
        assertEquals(3, parsed.posts.size)
        assertEquals("奶咪-video目录-2026", parsed.suggestedName)
        assertEquals("海边，风很大", parsed.posts[0].caption)
        assertEquals("100", parsed.posts[0].postId)
        assertEquals("https://x.com/Anaimiya/status/100", parsed.posts[0].postUrl)
        assertEquals("Anaimiya2", parsed.posts[1].account)
        assertEquals("90", parsed.posts[1].postId)
        assertEquals("80", parsed.posts[2].postId)
        assertTrue(parsed.warnings.isEmpty())
    }

    @Test
    fun combinedMarkdownUsesTitleAndBareLink() {
        val parsed = CatalogParsers.parseMarkdown("combined.md", COMBINED)
        assertEquals(1, parsed.posts.size)
        assertEquals("标题里有, 逗号", parsed.posts[0].caption)
        assertEquals("77", parsed.posts[0].postId)
    }

    @Test
    fun csvBomQuotesAndJoin() {
        val csv = CatalogParsers.parseCsv("奶咪-video目录.csv", "\uFEFF$CSV")
        assertEquals(2, csv.posts.size)
        assertEquals("hello, world", csv.posts[0].caption)
        assertEquals("111", csv.posts[0].postId)
        val json = CatalogParsers.parseJson("videos.json", JSON)
        val index = CatalogJoiner.indexOf(json.posts)
        val built = CatalogJoiner.build(csv.posts, index)
        val clips = built.clips
        assertEquals(listOf("111#link", "100#7_1", "100#7_2"), clips.map { it.itemKey })
        assertFalse(clips.first { it.postId == "111" }.playable)
        assertEquals("https://video.twimg.com/a.mp4", clips.first { it.itemKey == "100#7_1" }.mp4Url)
        assertEquals("表格文案", clips.first { it.itemKey == "100#7_1" }.caption)
        assertEquals(0, built.duplicatesSkipped)
    }

    @Test
    fun dedupesSameAssetAndSortsNewestFirst() {
        val first = CatalogParsers.parseJson("a.json", JSON)
        val again = CatalogParsers.parseJson("b.json", JSON)
        val built = CatalogJoiner.build(first.posts + again.posts)
        assertEquals(3, built.clips.size)
        assertEquals(3, built.duplicatesSkipped)
        assertEquals("100", built.clips.first().postId)
    }

    @Test
    fun brokenFileDoesNotThrow() {
        val parsed = CatalogParsers.parseFile("broken.json", "{ this is not json")
        assertTrue(parsed.posts.isEmpty())
        assertTrue(parsed.warnings.isNotEmpty())
        val markdown = CatalogParsers.parseFile("empty.md", "# 只有标题\n没有表格")
        assertTrue(markdown.warnings.any { it.contains("没有找到") })
    }

    @Test
    fun statusLinksCoverShortAndTwitterHosts() {
        assertEquals("" to "55", CatalogParsers.parseStatus("https://x.com/i/status/55?s=20"))
        assertEquals("Anaimiya" to "66", CatalogParsers.parseStatus("https://twitter.com/Anaimiya/status/66"))
        assertEquals("Anaimiya" to "67", CatalogParsers.parseStatus("https://mobile.twitter.com/Anaimiya/status/67"))
    }

    private fun asset(name: String): String {
        val candidates = listOf(
            File("src/main/assets/catalogs/$name"),
            File("app/src/main/assets/catalogs/$name"),
        )
        val file = candidates.firstOrNull { it.isFile } ?: error("找不到 $name")
        return file.readText()
    }

    private companion object {
        val JSON = """
            {
              "meta": {"account": "Anaimiya", "year": 2026},
              "posts": [
                {
                  "account": "Anaimiya",
                  "id": 100,
                  "url": "https://x.com/Anaimiya/status/100",
                  "caption": "海边",
                  "created_at_shanghai": "2026-02-01 12:00:00",
                  "possibly_sensitive": true,
                  "public_metrics": {"like_count": 3},
                  "videos": [
                    {
                      "media_key": "7_1",
                      "media_type": "video",
                      "duration_ms": 15000,
                      "duration": "0:15",
                      "width": 720,
                      "height": 1280,
                      "preview_image_url": "https://pbs.twimg.com/a.jpg",
                      "best_mp4_url": "https://video.twimg.com/a.mp4",
                      "best_mp4_bit_rate": 1200000
                    },
                    {
                      "media_key": "7_2",
                      "media_type": "animated_gif",
                      "duration_ms": 2000,
                      "duration": "0:02",
                      "width": 480,
                      "height": 480,
                      "preview_image_url": "https://pbs.twimg.com/b.jpg",
                      "best_mp4_url": "https://video.twimg.com/b.mp4",
                      "best_mp4_bit_rate": 400000
                    }
                  ]
                },
                {
                  "account": "Anaimiya2",
                  "id": "90",
                  "url": "https://x.com/Anaimiya2/status/90",
                  "caption": "更早",
                  "created_at_shanghai": "2026-01-02 08:00:00",
                  "videos": [
                    {
                      "media_key": "3_9",
                      "media_type": "video",
                      "duration_ms": 8000,
                      "duration": "0:08",
                      "width": 720,
                      "height": 1280,
                      "preview_image_url": "https://pbs.twimg.com/c.jpg",
                      "best_mp4_url": "https://video.twimg.com/c.mp4",
                      "best_mp4_bit_rate": 800000
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val MARKDOWN = """
            # 2026

            | 账号 | 发帖时间（上海时区） | 时长 | 帖子 |
            | --- | --- | --- | --- |
            | Anaimiya | 2026-02-01 12:00:00 | 0:15 | [海边，风很大](https://x.com/Anaimiya/status/100) |
            | Anaimiya2 | 2026-01-02 08:00:00 | 0:08 | [另一条](https://twitter.com/Anaimiya2/status/90) |

            ## 2025

            | 账号 | 发帖时间（上海时区） | 时长 | 帖子 |
            | --- | --- | --- | --- |
            | Anaimiya | 2025-12-12 18:00:00 | 0:08 | [旧的](https://x.com/i/web/status/80) |
        """.trimIndent()

        val COMBINED = """
            | 账号 | 发帖时间（上海时区） | 时长 | 标题 | 原帖链接 |
            | --- | --- | --- | --- | --- |
            | Anaimiya | 2026-03-03 09:30:00 | 1:02 | 标题里有, 逗号 | https://x.com/Anaimiya/status/77 |
        """.trimIndent()

        val CSV = """
            账号,发帖时间（上海时区）,时长,标题,原帖链接
            Anaimiya,2026-04-01 10:00:00,0:21,"hello, world",https://x.com/Anaimiya/status/111
            Anaimiya,2026-02-01 12:00:00,0:15,表格文案,https://x.com/Anaimiya/status/100
        """.trimIndent()
    }
}
