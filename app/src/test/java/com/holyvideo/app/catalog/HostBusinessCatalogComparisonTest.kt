package com.holyvideo.app.catalog

import com.holyvideo.app.business.HostBusinessNative
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessCatalogComparisonTest {
    @Test
    fun jsonMarkdownCsvAndFileParsingMatchLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val jsonInputs = listOf(
            "videos.json" to JSON,
            "empty.json" to "{}",
            "empty-array.json" to "[]",
            "primitive.json" to "42",
            "items.json" to """{"items":[{"id":"1","title":"甲","url":"https://x.com/demo/status/1","videos":[{"url":"https://video.twimg.com/a.mp4","width":720,"height":1280,"bitrate":1000}]}],"meta":{"title":"标题"}}""",
            "data.json" to """{"data":[{"url":"https://twitter.com/SomeUser/status/9","caption":"c"}],"meta":{"label":"标签"}}""",
            "bad-items.json" to """{"posts":[1,"x",{"id":""},{"account":"a"}],"meta":{"name":"n"}}""",
            "pikpak.json" to """{"meta":{"name":"p"},"posts":[{"account":"pp","id":"1","caption":"cp","videos":[{"media_type":"pikpak","media_key":"pp1.gcid.fid.media.folder","variants":[{"media_id":"m1","width":720,"height":1280,"bit_rate":1200,"label":"高清"}],"preview_image_url":"https://pbs.twimg.com/p.jpg"}]}]}""",
            "pikpak-ref.json" to """{"posts":[{"account":"pp","id":"2","videos":[{"media_type":"pikpak","pikpak":{"gcid":"g c","file_id":"f/id","media_id":"","folder_id":"fo"},"label":"x"}]}]}""",
            "telegram.json" to """{"posts":[{"account":"tg","id":"3","videos":[{"media_type":"telegram","telegram":{"chat_id":-100,"message_id":42},"width":1920,"height":1080,"duration_ms":9000}]}]}""",
            "weird.json" to """{"posts":[{"account":"  @Demo  ","id":" 5 ","caption":"  hello   world  &amp; more ","possibly_sensitive":"1","videos":[{"best_mp4_url":"http://cdn.example/v.mp4","duration":"1:02","resolution":"1280 x 720","content_type":"m3u8","bit_rate":"500"}]}]}""",
            "sensitive-false.json" to """{"posts":[{"id":"7","possibly_sensitive":false,"sensitive":true,"videos":[{"url":"https://a/b.mp4","width":0,"height":0,"duration_ms":"2500"}]}]}""",
            "pikpak-bad.json" to """{"posts":[{"id":"8","videos":[{"media_type":"pikpak","media_key":"pp1.%ZZ.fid.media.folder","pikpak":{"gcid":"g","file_id":"f"}}]}]}""",
            "lenient.json" to "{posts:[{id:1,url:https://x.com/a/status/1}]}",
            "broken.json" to "{ this is not json",
            "trailing.json" to "{\"posts\":[]} trailing",
        )
        for ((name, text) in jsonInputs) {
            assertEquals("parseJson $name", outcome { CatalogParsers.parseJsonLegacy(name, text) }, outcome { CatalogParsers.parseJson(name, text) })
            assertEquals("parseFile json $name", outcome { CatalogParsers.parseFileLegacy(name, text) }, outcome { CatalogParsers.parseFile(name, text) })
        }

        val markdownInputs = listOf(
            "奶咪-video目录-2026.md" to MARKDOWN,
            "combined.md" to COMBINED,
            "escaped.md" to "| 账号 | 发帖时间（上海时区） | 时长 | 标题 | 原帖链接 |\n| --- | --- | --- | --- | --- |\n| @A | 2026-01-01 00:00:00 | 0:05 | a \\| b &amp; c | [链接](https://x.com/A/status/42) |\n| B | t | d | 标题 | <br>https://twitter.com/B/status/43. |\n|  |  |  |  | no link |",
            "tables.md" to "\n| account | created | duration | post |\n| --- | --- | --- | --- |\n| demo | 2026-01-01 | 1:00 | [cap](https://x.com/demo/status/1) |\n\n# break\n| 账号 | 标题 | 原帖 |\n| :---: | ---: | --- |\n| u | t | https://mobile.twitter.com/u/status/2 |",
            "no-table.md" to "# 只有标题\n没有表格",
            "empty.md" to "",
            "bom-crlf.md" to "\uFEFF| 账号 | 帖子 |\r\n| --- | --- |\r\n| u | https://x.com/u/status/9 |\r\n",
            "separators.md" to "| 账号 | 帖子 |\n| :-: | --- |\n| --- | --- |\n| u | https://x.com/u/status/3 |",
        )
        for ((name, text) in markdownInputs) {
            assertEquals("parseMarkdown $name", outcome { CatalogParsers.parseMarkdownLegacy(name, text) }, outcome { CatalogParsers.parseMarkdown(name, text) })
            assertEquals("parseFile md $name", outcome { CatalogParsers.parseFileLegacy(name, text) }, outcome { CatalogParsers.parseFile(name, text) })
        }

        val csvInputs = listOf(
            "奶咪-video目录.csv" to "\uFEFF$CSV",
            "quoted.csv" to "账号,发帖时间（上海时区）,时长,标题,原帖链接\nA,2026-01-01,0:05,\"hello, \"\"world\"\"\",https://x.com/A/status/1\n\n,,,,\nA,2026-01-02,0:06,\"multi\nline\",https://x.com/A/status/2\n",
            "no-header.csv" to "foo,bar\n1,2\n",
            "header-only.csv" to "账号,标题,原帖\n",
            "empty.csv" to "",
            "blank-only.csv" to " \n\n , \n",
            "unclosed.csv" to "账号,标题,原帖\nA,\"unclosed,https://x.com/A/status/1",
            "crlf.csv" to "账号,标题,原帖\r\nA,cap,https://x.com/A/status/5\r\n",
            "csv-by-content.txt" to "账号,标题,原帖\nA,cap,https://x.com/A/status/5\n",
        )
        for ((name, text) in csvInputs) {
            assertEquals("parseCsv $name", outcome { CatalogParsers.parseCsvLegacy(name, text) }, outcome { CatalogParsers.parseCsv(name, text) })
            assertEquals("parseFile csv $name", outcome { CatalogParsers.parseFileLegacy(name, text) }, outcome { CatalogParsers.parseFile(name, text) })
            assertEquals("csvRows $name", outcome { CatalogParsers.parseCsvRowsLegacy(text) }, outcome { CatalogParsers.parseCsvRows(text) })
        }

        for (raw in listOf(
            "", "  ", "https://x.com/i/status/55?s=20", "https://twitter.com/Anaimiya/status/66",
            "https://mobile.twitter.com/Anaimiya/status/67", "https://fxtwitter.com/u/status/68",
            "https://vxtwitter.com/u/statuses/69", "http://www.x.com/i/web/status/70",
            "https://example.com/u/status/1", "https://x.com/u/status/abc",
            "prefix https://x.com/u/status/71 suffix", "https://x.com/i/status/72/extra",
            "https://X.COM/u/status/73", "https://x.com/u/status/74?x=1&y=2",
        )) {
            assertEquals("parseStatus $raw", CatalogParsers.parseStatusLegacy(raw), CatalogParsers.parseStatus(raw))
        }
        val postCases = listOf(
            PostRecord(account = "Anaimiya2", postId = "1"),
            PostRecord(account = "FXHMRW", postId = "2"),
            PostRecord(account = "naimi", postId = "3"),
            PostRecord(account = "@AnaimiyaFan", postId = "4"),
            PostRecord(account = "other", postId = "5"),
            PostRecord(account = "", postId = "6"),
        )
        for (posts in listOf(emptyList(), postCases, postCases.take(1), postCases.drop(1))) {
            val names = listOf("videos.json", "video.json", "naimi.json", "fxhmrw.json", "attached-1.json", "x.json", "noext", ".hidden", "a.b.c")
            val metas = listOf("", "Meta", "naimi", "X")
            for (fileName in names) for (meta in metas) {
                assertEquals("suggestName $fileName/$meta", CatalogParsers.suggestNameLegacy(fileName, posts, meta), CatalogParsers.suggestName(fileName, posts, meta))
            }
            assertEquals("groupName", CatalogParsers.groupNameLegacy(posts), CatalogParsers.groupName(posts))
        }
        for ((account, id, raw) in listOf(
            Triple("demo", "42", "https://x.com/other/status/7"),
            Triple("@u", "", "https://twitter.com/v/status/8"),
            Triple("", "123", "plain"),
            Triple("", "001", ""),
            Triple("a", "abc", " https://x.com/p/status/9 "),
            Triple("a b", "5", "http://x.com/u/status/10"),
        )) {
            assertEquals("canonical $account/$id/$raw", CatalogParsers.canonicalPostUrlLegacy(account, id, raw), CatalogParsers.canonicalPostUrl(account, id, raw))
        }
    }

    @Test
    fun sourceVariantNormalizationEncodingAndSelectionMatchLegacy() {
        val labels = listOf("", " ", "1080p", "4K", "video", "MP4", "Hls", "hls", "a/b", "https://x", "x".repeat(24), "x".repeat(25), "中文清晰度", " 1080p ")
        for (raw in labels) {
            assertEquals("cleanLabel $raw", SourceVariants.cleanLabelLegacy(raw), SourceVariants.cleanLabel(raw))
        }
        val variantSets = listOf(
            emptyList(),
            listOf(
                SourceVariant("https://video.twimg.com/ext/1280x720/a.mp4", 0, 0, 800000, "video/mp4", "720p"),
                SourceVariant("https://video.twimg.com/ext/1280x720/a.mp4", 1920, 1080, 1200000, "video/mp4", ""),
                SourceVariant("http://cdn.example/b.m3u8", 0, 0, 0, "application/vnd.apple.mpegurl", "HLS"),
                SourceVariant("https://cdn.example/c.m3u8", 720, 1280, 0, "", ""),
                SourceVariant("https://cdn.example/audio.m4a", 0, 0, 128000, "audio/mp4", "audio"),
                SourceVariant("https://cdn.example/plain.mp4", 0, 0, 0, "", ""),
                SourceVariant("holyvideo-pp://gcid/fid/-", 0, 0, 0, "", "原文件"),
                SourceVariant("holyvideo-tg://123/5", 0, 0, 0, "", ""),
                SourceVariant("ftp://bad/x.mp4", 0, 0, 0, "", ""),
                SourceVariant("https://cdn.example/dup.mp4", 100, 200, 100, "video/mp4", "first"),
                SourceVariant("https://cdn.example/dup.mp4", 300, 200, 50, "", "second"),
            ),
            listOf(SourceVariant("https://audio/a", 0, 0, 0, "audio/mpeg", "")),
            listOf(SourceVariant("https://cdn.example/only.mpd", 0, 0, 0, "application/dash+xml", "DASH")),
        )
        for (raw in variantSets) {
            for (best in listOf("", "https://cdn.example/best.mp4", "http://cdn.example/http.mp4")) {
                for (w in listOf(0, 720)) for (h in listOf(0, 1280)) for (rate in listOf(0, 500000)) {
                    assertEquals(
                        "normalize $raw $best $w $h $rate",
                        SourceVariants.normalizeLegacy(raw, best, w, h, rate),
                        SourceVariants.normalize(raw, best, w, h, rate),
                    )
                }
            }
            assertEquals("encode $raw", SourceVariants.encodeLegacy(raw), SourceVariants.encode(raw))
            val encoded = SourceVariants.encode(raw)
            assertEquals("decode $raw", SourceVariants.decodeLegacy(encoded), SourceVariants.decode(encoded))
        }
        val weirdVariants = listOf(
            SourceVariant("https://cdn.example/q\"uote.mp4", 1, 2, 3, "video/mp4", "a\"b\\c\nd"),
            SourceVariant("https://cdn.example/中文.mp4", 720, 1280, 1000, "video/mp4", "中文\u0001标签"),
        )
        assertEquals(SourceVariants.encodeLegacy(weirdVariants), SourceVariants.encode(weirdVariants))
        for (raw in listOf(null, "", "  ", "[]", "null", "{}", "not json", """[{"url":"https://a/b.mp4","width":"720","height":1.9,"bitRate":"1000","contentType":"video/mp4","label":"hd"}]""", """[{"url":""},{"url":"https://x/y","width":"abc","label":"x"}]""")) {
            assertEquals("decode weird $raw", SourceVariants.decodeLegacy(raw), SourceVariants.decode(raw))
        }
        val selectable = SourceVariants.normalize(
            listOf(
                SourceVariant("https://cdn.example/1080.mp4", 1920, 1080, 2000000, "video/mp4", ""),
                SourceVariant("https://cdn.example/720.mp4", 1280, 720, 1000000, "video/mp4", ""),
                SourceVariant("https://cdn.example/480.mp4", 854, 480, 500000, "video/mp4", ""),
                SourceVariant("https://cdn.example/4k.mp4", 3840, 2160, 5000000, "video/mp4", ""),
                SourceVariant("holyvideo-tg://123/5", 0, 0, 0, "video/mp4", ""),
            ),
            "", 0, 0, 0,
        )
        val tiers = listOf(QualityTier.HIGHEST, QualityTier("side", 720), QualityTier("side", 900), QualityTier("rate", 1000000), QualityTier("rate", 900000), QualityTier("other", 10), QualityTier("side", 0))
        for (tier in tiers) {
            assertEquals("select $tier", SourceVariants.selectLegacy(selectable, tier)?.url, SourceVariants.select(selectable, tier)?.url)
            assertEquals("choose $tier", SourceVariants.chooseLegacy(selectable, tier)?.url, SourceVariants.choose(selectable, tier)?.url)
            assertEquals("choose tg $tier", SourceVariants.chooseLegacy(selectable.filter { !it.url.startsWith("holyvideo-") }, tier)?.url, SourceVariants.choose(selectable.filter { !it.url.startsWith("holyvideo-") }, tier)?.url)
        }
        assertEquals(SourceVariants.selectLegacy(emptyList(), QualityTier("side", 720)), SourceVariants.select(emptyList(), QualityTier("side", 720)))

    }

    @Test
    fun catalogJoinerMatchesLegacy() {
        val parsed = CatalogParsers.parseJsonLegacy("videos.json", JSON)
        val posts = parsed.posts + listOf(
            PostRecord(account = "x", postId = "", caption = "skip"),
            PostRecord(account = "x", postId = "77", caption = "link only", postUrl = "https://x.com/x/status/77"),
            PostRecord(account = "x", postId = "88", caption = "post caption", videos = listOf(
                VideoAsset(mediaKey = "", mediaType = "video", mp4Url = "https://video.twimg.com/88.mp4", width = 720, height = 1280, variants = listOf(SourceVariant("https://video.twimg.com/88.mp4", 0, 0, 100, "video/mp4", ""))),
                VideoAsset(mediaKey = "k2", mediaType = "video", mp4Url = "", durationLabel = "0:05"),
            )),
        )
        val indexed = CatalogJoiner.indexOfLegacy(parsed.posts)
        assertEquals(indexed, CatalogJoiner.indexOf(parsed.posts))
        val playables = indexed + mapOf(
            "77" to listOf(VideoAsset(mediaKey = "tg1", mediaType = "telegram", mp4Url = "holyvideo-tg://1/2", account = "", postUrl = "", caption = "", createdAtShanghai = "")),
            "88" to listOf(VideoAsset(mediaKey = "p1", mediaType = "pikpak", mp4Url = "", width = 100, height = 200, variants = listOf(SourceVariant("holyvideo-pp://a/b/-", 100, 200, 0, "video/mp4", "orig")))),
        )
        for (selection in listOf(emptyMap(), indexed, playables)) {
            val expected = CatalogJoiner.buildLegacy(posts, selection)
            val actual = CatalogJoiner.build(posts, selection)
            assertEquals("build $selection", expected, actual)
        }
        val clips = CatalogJoiner.buildLegacy(posts, playables).clips
        assertEquals(CatalogJoiner.newestFirstLegacy(clips), CatalogJoiner.newestFirst(clips))
        assertEquals(CatalogJoiner.newestFirstLegacy(clips.reversed()), CatalogJoiner.newestFirst(clips.reversed()))
    }

    @Test
    fun catalogSourceResolutionAndLabelsMatchLegacy() {
        val jsonDoc = SourceDocument(
            rawText = """{"meta":{"account":"DemoUser","accounts":[{"username":"Other"},{"username":"demo"}]},"posts":[{"postUrl":"https://x.com/DemoUser/status/1","videos":[{"mp4Url":"https://video.twimg.com/a.mp4","previewImageUrl":"https://pbs.twimg.com/b.jpg"}]}]}""",
            posts = listOf(
                PostRecord(account = "DemoUser", postId = "1", postUrl = "https://x.com/DemoUser/status/1", videos = listOf(VideoAsset(mp4Url = "https://video.twimg.com/a.mp4", previewImageUrl = "https://pbs.twimg.com/b.jpg"))),
            ),
        )
        val documents = listOf(
            jsonDoc,
            SourceDocument(),
            SourceDocument(rawText = "https://example.com/page", posts = emptyList()),
            SourceDocument(rawText = "https://www.bilibili.com/video/BV1 https://b23.tv/abc"),
            SourceDocument(rawText = "https://i0.hdslb.com/a.jpg https://x.com/u/status/1"),
            SourceDocument(rawText = "https://x.com/u/status/1 https://other.example/a"),
            SourceDocument(rawText = "https://example.com/page https://x.com/u/status/1"),
            SourceDocument(rawText = "just text", posts = listOf(PostRecord(account = "acc", postId = "2"))),
            SourceDocument(rawText = "posturls", posts = listOf(PostRecord(postId = "3", postUrl = "https://fxtwitter.com/Someone/status/5"))),
            SourceDocument(rawText = """{"meta":{"source":"pikpak"}}"""),
            SourceDocument(rawText = """{"meta":{"source":"telegram","account":"chan"}}"""),
            SourceDocument(rawText = "{bad json", posts = listOf(PostRecord(account = "fallback"))),
            SourceDocument(rawText = "{}", posts = listOf(PostRecord(account = "  @Handle  ", videos = listOf(VideoAsset(mediaType = "PIKPAK"))))),
            SourceDocument(rawText = "{}", posts = listOf(PostRecord(account = "  @Handle  ", videos = listOf(VideoAsset(mediaType = "Telegram"))))),
            SourceDocument(rawText = "t.co/x.com/u/status/1 https://x.com/i/status/9", posts = listOf(PostRecord(account = "u"))),
            SourceDocument(rawText = "https://t.co/abc", posts = listOf(PostRecord(account = "u"))),
            SourceDocument(rawText = "https://www.mobile.x.com/u/status/1"),
            SourceDocument(rawText = "https://x.com/u/status/1", storedPlatform = "x", storedAccounts = "Stored\n@Second\nstored"),
            SourceDocument(storedPlatform = "park", storedAccounts = "\n key \n"),
            SourceDocument(storedPlatform = "plugin", storedAccounts = "com.demo"),
            SourceDocument(storedPlatform = "maccms", storedAccounts = "\nhttps://api.example.com/a \n"),
            SourceDocument(storedPlatform = "telegram", storedAccounts = " channel "),
            SourceDocument(storedPlatform = "pikpak", storedAccounts = "\n acct \n"),
            SourceDocument(storedPlatform = "unsupported", rawText = "https://www.bilibili.com/a"),
            SourceDocument(storedPlatform = "unknown", rawText = ""),
        )
        for (doc in documents) {
            for (prefer in listOf(false, true)) {
                assertEquals("resolve $doc $prefer", CatalogSource.resolveLegacy(doc, prefer), CatalogSource.resolve(doc, prefer))
            }
        }
        val platforms = listOf("x", "telegram", "pikpak", "maccms", "plugin", "park", "unsupported", "other")
        for (platform in platforms) for (handles in listOf(emptyList(), listOf("https://api.example.com/path"), listOf("a", "b", "c", "d"))) {
            assertEquals("label $platform $handles", CatalogSource.labelLegacy(platform, handles), CatalogSource.label(platform, handles))
        }
        for (raw in listOf("", "   ", "demo", "@demo", "a,b，c d\ne", "a\nb", "a".repeat(16), "1".repeat(8) + ",2,3,4,5,6,7,8,9", "中文")) {
            assertEquals("configure $raw", outcome { CatalogSource.configureLegacy(raw) }, outcome { CatalogSource.configure(raw) })
            assertEquals("decodeAccounts $raw", CatalogSource.decodeAccountsLegacy(raw), CatalogSource.decodeAccounts(raw))
        }
        val lists = listOf(emptyList(), listOf("A", "B"), listOf("@a", "b"), listOf("demo"))
        for (handles in lists) {
            assertEquals(CatalogSource.encodeAccountsLegacy(handles), CatalogSource.encodeAccounts(handles))
        }
        for (doc in documents.take(8)) {
            assertEquals(CatalogSource.resolveLegacy(doc, false), CatalogSource.resolve(doc, false))
        }
    }

    private fun <T> outcome(block: () -> T): String {
        return try {
            val value = block()
            "OK:" + value
        } catch (error: Throwable) {
            "ERR:" + error.javaClass.name + ":" + error.message
        }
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
