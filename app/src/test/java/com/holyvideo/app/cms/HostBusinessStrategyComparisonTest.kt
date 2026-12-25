package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.plugin.PluginPages
import com.holyvideo.app.plugin.PluginPlayResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessStrategyComparisonTest {
    @Test
    fun searchMergeAndSeasonsMatchLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val fallbacksBefore = HostBusinessNative.shapeFallbackCount()
        val items = listOf(
            tree("1", "甲"),
            tree("2", "乙"),
            tree("", "无编号"),
            tree("", ""),
            tree("7", "视频").copy(kind = "post", stream = "post"),
            tree("7", "视频2"),
        )
        items.forEach { item ->
            assertEquals(CmsSearchMerge.stableIdLegacy(item), CmsSearchMerge.stableId(item))
            assertEquals(CmsSearchMerge.gridKeyLegacy(item, 3), CmsSearchMerge.gridKey(item, 3))
        }
        val existing = listOf(items[0], items[1], items[2], items[4])
        val incoming = listOf(items[1], items[2], items[3], items[4], items[5])
        assertEquals(CmsSearchMerge.appendLegacy(existing, incoming), CmsSearchMerge.append(existing, incoming))
        assertEquals(CmsSearchMerge.appendLegacy(existing, emptyList()), CmsSearchMerge.append(existing, emptyList()))

        val base = tree("s2", "示例 第2季").copy(seriesId = "series-9", season = 2)
        val s1 = tree("s1", "示例 第1季").copy(seriesId = "series-9", season = 1)
        val s3 = tree("s3", "示例 第3季").copy(seriesId = "series-9", season = 3)
        val other = tree("x", "别的").copy(seriesId = "other", season = 1)
        val post = tree("p", "帖子").copy(kind = "post", stream = "post", seriesId = "series-9", season = 4)
        val detail = PluginPages.detail(
            """{"id":"s2","title":"示例 第2季","series_id":"series-9","season":2,"seasons":[
                {"id":"s1","title":"示例 第1季","series_id":"series-9","season":1},
                {"id":"s2","title":"示例 第2季","series_id":"series-9","season":2}
            ],"related":[
                {"id":"s3","title":"示例 第3季","series_id":"series-9","season":3},
                {"id":"x","title":"别的","series_id":"other","season":1},
                {"id":"p","title":"帖子","kind":"post","series_id":"series-9","season":4}
            ]}""".trimIndent(),
            "s2",
        )
        val extra = listOf(tree("s4", "示例 第4季").copy(seriesId = "series-9", season = 4), other)
        assertEquals(CmsSeasons.optionsLegacy(detail, extra), CmsSeasons.options(detail, extra))
        listOf(base, s1, s3, post, other, tree("", "")).forEach { item ->
            assertEquals(CmsSeasons.isVideoSeasonLegacy(item), CmsSeasons.isVideoSeason(item))
            assertEquals(CmsSeasons.labelLegacy(item), CmsSeasons.label(item))
            assertEquals(CmsSeasons.sameSeriesLegacy("series-9", item), CmsSeasons.sameSeries("series-9", item))
        }
        val titles = listOf("示例 第2季", "示例 Season 3", "Sample S2", "FPS2", "普通标题", "第2季", "示例 第2部", "示例：第三季", "", "  ")
        titles.forEach { title ->
            assertEquals("query($title)", CmsSeasons.queryLegacy(title), CmsSeasons.query(title))
        }
        val options = listOf(s1, base, s3)
        listOf("s1", "s2", "s3", "missing", "").forEach { id ->
            assertEquals(CmsSeasons.selectedIndexLegacy(options, id), CmsSeasons.selectedIndex(options, id))
        }
        assertEquals(0, CmsSeasons.selectedIndex(emptyList(), "x"))
        assertEquals("unexpected shape fallback", fallbacksBefore, HostBusinessNative.shapeFallbackCount())
    }

    @Test
    fun playCacheKeyAndDiskEntryIdMatchLegacy() {
        val urls = listOf(
            "https://cdn.example/a/b.mp4?sign=abc&Expires=99&keep=1",
            "https://cdn.example/a/b.mp4?sign=abc&keep=1#frag",
            "https://cdn.example/a/b.mp4?wsSecret=x&wsTime=y&keep=2",
            "https://cdn.example/a.mp4?sign=x${CmsPlayCacheKey.CLEAR_SUFFIX}",
            "https://cdn.example/a.mp4",
            "",
            "not a url?sign=x",
            "https://cdn.example/path?&&sign=x&&a=1",
        )
        urls.forEach { url ->
            assertEquals("stripClear($url)", CmsPlayCacheKey.stripClearLegacy(url), CmsPlayCacheKey.stripClear(url))
            assertEquals("stripVolatile($url)", CmsPlayCacheKey.stripVolatileQueryLegacy(url), CmsPlayCacheKey.stripVolatileQuery(url))
        }
        urls.forEach { url ->
            CmsPlayCacheKey.forgetSource("cat")
            val legacyNoEpisode = CmsPlayCacheKey.stableLegacy(url)
            assertEquals("stable($url)", legacyNoEpisode, CmsPlayCacheKey.stable(url))
            if (url.isNotBlank()) {
                CmsPlayCacheKey.forgetSource("cat")
                CmsPlayCacheKey.rememberEpisodeLegacy(url, "cat", "vod", 0, 3)
                val legacyEpisode = CmsPlayCacheKey.stableLegacy(url)
                CmsPlayCacheKey.forgetSource("cat")
                CmsPlayCacheKey.rememberEpisode(url, "cat", "vod", 0, 3)
                assertEquals("episodeStable($url)", legacyEpisode, CmsPlayCacheKey.stable(url))
            }
        }
        CmsPlayCacheKey.forgetSource("cat")
        val live = "#EXTM3U\n#EXTINF:1,\na.ts\n".toByteArray()
        val vod = "#EXTM3U\n#EXT-X-ENDLIST\n".toByteArray()
        val cases = listOf(
            Triple("https://cdn.example/live.m3u8", CmsHlsPreheat.TYPE_PLAYLIST, live),
            Triple("https://cdn.example/vod.m3u8", CmsHlsPreheat.TYPE_PLAYLIST, vod),
            Triple("https://cdn.example/a.mp4", "video/mp4", byteArrayOf(1, 2, 3)),
            Triple("https://cdn.example/a", "", vod),
            Triple("", "video/mp4", byteArrayOf(1)),
            Triple("https://cdn.example/a", "video/mp4", ByteArray(0)),
        )
        cases.forEach { (url, type, bytes) ->
            assertEquals(
                CmsPlayCacheKey.shouldPersistToDiskLegacy(url, type, bytes),
                CmsPlayCacheKey.shouldPersistToDisk(url, type, bytes),
            )
        }
        listOf("key", "https://cdn.example/a.mp4", "").forEach { stable ->
            listOf(0L, 1L, -1L, 123_456_789L).forEach { start ->
                assertEquals(
                    CmsDiskRangeCache.entryIdLegacy(stable, start),
                    CmsDiskRangeCache.entryId(stable, start),
                )
            }
        }
    }

    @Test
    fun mediaHeadTakePrefixMatchesLegacy() {
        val url = "https://cdn.example/ep.mp4"
        CmsMediaHeadCache.clear()
        val bytes = ByteArray(1024) { (it % 251).toByte() }
        CmsMediaHeadCache.put(url, CmsMediaHeadCache.Entry(bytes, totalLength = 5_000_000L, contentType = "video/mp4"))
        val probes = listOf(0L to 256L, 0L to -1L, 100L to 50L, 1000L to 100L, 1024L to 10L, 2000L to 10L, -1L to 10L)
        probes.forEach { (position, length) ->
            val native = CmsMediaHeadCache.takePrefix(url, position, length)
            val legacy = CmsMediaHeadCache.takePrefixLegacy(url, position, length)
            assertEquals("take($position,$length)", snapshot(legacy), snapshot(native))
        }
        CmsMediaHeadCache.clear()
        CmsRangeCache.put(url, 0L, bytes, totalLength = 9_000_000L, contentType = "video/mp4")
        probes.forEach { (position, length) ->
            val native = CmsMediaHeadCache.takePrefix(url, position, length)
            val legacy = CmsMediaHeadCache.takePrefixLegacy(url, position, length)
            assertEquals("rangeTake($position,$length)", snapshot(legacy), snapshot(native))
        }
        CmsMediaHeadCache.clear()
    }

    @Test
    fun hlsExtractTargetsAndGuessTypeMatchLegacy() {
        val playlists = listOf(
            """
                #EXTM3U
                #EXT-X-VERSION:3
                #EXT-X-KEY:METHOD=AES-128,URI="keys/1.key",IV=0x1
                #EXT-X-MAP:URI="init.mp4"
                #EXTINF:4.0,
                seg0.ts
                #EXTINF:4.0,
                seg1.ts
                #EXTINF:4.0,
                seg2.ts
            """.trimIndent(),
            """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=800000
                low.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=2000000
                hi.m3u8
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",URI="audio/a.m3u8"
            """.trimIndent(),
            """
                #EXTM3U
                #EXT-X-KEY:METHOD=NONE
                #EXT-X-KEY:METHOD=AES-128,URI="k.key"
                #EXT-X-MAP:URI="/init.mp4"
                #EXTINF:2.0,
                ../a.ts
                #EXTINF:2.0,
                https://cdn.example/b.ts
                #EXTINF:2.0,
                http://127.0.0.1/blocked.ts
            """.trimIndent(),
            "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128\n#EXTINF:1,\nseg.ts\n",
            "not a playlist",
            "",
        )
        val urls = listOf(
            "https://cdn.example/vod/index.m3u8",
            "https://cdn.example/master.m3u8",
            "https://cdn.example/vod/sub/x.m3u8",
            "https://cdn.example/a.mp4",
        )
        playlists.forEach { text ->
            urls.forEach { url ->
                listOf(2, 6, Int.MAX_VALUE / 4).forEach { initial ->
                    assertEquals(
                        CmsHlsPreheat.extractTargetsLegacy(text, url, initial),
                        CmsHlsPreheat.extractTargets(text, url, initial),
                    )
                }
            }
        }
        val typeCases = listOf(
            "https://cdn.example/a.m3u8" to byteArrayOf(1),
            "https://cdn.example/a.mp4" to byteArrayOf(1),
            "https://cdn.example/init" to byteArrayOf(1),
            "https://cdn.example/a.mp4" to byteArrayOf(1),
            "https://cdn.example/a.m4s" to byteArrayOf(1),
            "https://cdn.example/a.ts" to byteArrayOf(1),
            "https://cdn.example/a.key" to byteArrayOf(1),
            "https://cdn.example/play" to "#EXTM3U\n".toByteArray(),
            "https://cdn.example/play" to byteArrayOf(1),
        )
        typeCases.forEach { (url, body) ->
            assertEquals(
                CmsHlsPreheat.guessTypeLegacy(url, body),
                CmsHlsPreheat.guessType(url, body),
            )
        }
    }

    @Test
    fun playPreheatPlanAndCacheKeyParseMatchLegacy() {
        val base = "https://cdn.example/warm-"
        val decrypt = CmsPlayDecrypt(
            kind = "mp4-cenc",
            key = ByteArray(16) { 1 },
            kid = ByteArray(16) { 2 },
        )
        val cases = listOf(
            PluginPlayResult(url = base + "a.mp4", headers = mapOf("Referer" to "https://ref.example/", "User-Agent" to "Ua")),
            PluginPlayResult(url = base + "b.m3u8", headers = emptyMap()),
            PluginPlayResult(url = base + "play", headers = mapOf("X" to "1")),
            PluginPlayResult(url = base + "c.mp4", headers = emptyMap(), decrypt = decrypt),
            PluginPlayResult(url = "holyvideo-tg://1", headers = emptyMap()),
            PluginPlayResult(url = base + "d.mp4", headers = mapOf("Range" to "bytes=0-", "Host" to "h", "Empty" to "  ")),
        )
        val origins = listOf("https://api.example", "https://x.com", "http://plain.example")
        cases.forEachIndexed { index, play ->
            val extra = mapOf("Range" to "bytes=0-", "Host" to "h", "Referer" to "https://extra.example/", "X-Index" to index.toString())
            CmsPlayHeaders.remember(play.url, extra)
            origins.forEach { origin ->
                listOf(true, false).forEach { attach ->
                    assertEquals(
                        CmsPlayPreheat.warmPlanLegacy(play, origin, attach),
                        CmsPlayPreheat.warmPlan(play, origin, attach),
                    )
                }
            }
        }
        val url = "https://cdn.example/parse-key.mp4?sign=x"
        CmsPlayCacheKey.forgetSource("cat")
        CmsPlayPreheat.forgetSource("cat")
        CmsPlayPreheat.put("cat\u0000vod\u00001\u00002\u0000token", PluginPlayResult(url = url))
        assertEquals("ep:cat\u0000vod\u00001\u00002", CmsPlayCacheKey.stableLegacy(url))
        CmsPlayPreheat.forgetSource("cat")
        CmsPlayCacheKey.forgetSource("cat")
    }

    private fun snapshot(entry: CmsMediaHeadCache.Entry?): String {
        if (entry == null) return "null"
        return "${entry.bytes.size}:${entry.bytes.contentHashCode()}:${entry.totalLength}:${entry.contentType}"
    }

    private fun tree(id: String, name: String) = CmsItem(
        vodId = id,
        name = name,
        pic = "",
        blurb = "",
        typeName = "",
        year = "",
        area = "",
        remarks = "",
    )
}
