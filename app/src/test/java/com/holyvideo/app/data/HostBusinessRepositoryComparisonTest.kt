package com.holyvideo.app.data

import com.holyvideo.app.catalog.BatchProgress
import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.catalog.RefreshWrite
import com.holyvideo.app.cms.CmsCacheFirst
import com.holyvideo.app.cms.CmsCachePolicy
import com.holyvideo.app.cms.CmsError
import com.holyvideo.app.cms.cmsBrowsePlanData
import com.holyvideo.app.cms.cmsBrowsePlanLegacy
import com.holyvideo.app.cms.cmsSearchPlanData
import com.holyvideo.app.cms.cmsSearchPlanLegacy
import com.holyvideo.app.cms.IdempotentRetry
import com.holyvideo.app.plugin.PluginInputException
import com.holyvideo.app.plugin.acceptedPlaybackUrl
import com.holyvideo.app.plugin.acceptedPlaybackUrlLegacy
import com.holyvideo.app.plugin.pluginCacheQuery
import com.holyvideo.app.plugin.pluginCacheQueryLegacy
import com.holyvideo.app.plugin.pluginCacheVod
import com.holyvideo.app.plugin.pluginCacheVodLegacy
import com.holyvideo.app.plugin.pluginJsonQuote
import com.holyvideo.app.plugin.pluginJsonQuoteLegacy
import com.holyvideo.app.plugin.pluginSplitLines
import com.holyvideo.app.plugin.pluginSplitLinesLegacy
import com.holyvideo.app.business.HostBusinessNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessRepositoryComparisonTest {
    @Test
    fun catalogRefreshMatchesLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val existing = listOf(clip("a", playable = true), clip("b", playable = false))
        val incoming = listOf(
            clip("b", playable = false, epoch = 20),
            clip("a", playable = true, epoch = 30),
            clip("c", playable = true, epoch = 30),
            clip("d", playable = true, epoch = 10),
        )
        RefreshKind.values().forEach { kind ->
            listOf(true, false).forEach { complete ->
                assertEquals(
                    CatalogRefresh.writeForLegacy(existing, incoming, complete, kind),
                    CatalogRefresh.writeFor(existing, incoming, complete, kind),
                )
            }
        }
        val catalog = CatalogEntity(
            id = "c", name = "目录", sourceKind = "imported", fileName = "a.json", storedPath = "",
            importedAt = 1L, clipCount = 0, playableCount = 0,
        )
        listOf(
            emptyList(),
            listOf(clip("a", playable = true, epoch = 1, sort = 1)),
            listOf(clip("tg", playable = false, mediaType = "telegram", mediaKey = " -100:1 ", sort = 0)),
            listOf(clip("p", playable = false, mediaType = "video", preview = "https://cdn/p.jpg", sort = 0)),
        ).forEach { stored ->
            assertEquals(
                CatalogRefresh.rowAfterLegacy(catalog, stored, 99L),
                CatalogRefresh.rowAfter(catalog, stored, 99L),
            )
        }
        var progress = BatchProgress()
        listOf(RefreshKind.Updated, RefreshKind.Retained, RefreshKind.Failed, RefreshKind.Skipped, RefreshKind.Auth, RefreshKind.Cancelled).forEach { kind ->
            val before = progress
            assertEquals(CatalogRefresh.noteLegacy(before, kind), CatalogRefresh.note(before, kind))
            progress = CatalogRefresh.note(before, kind)
            val afterStop = progress
            assertEquals(CatalogRefresh.noteLegacy(afterStop, RefreshKind.Failed), CatalogRefresh.note(afterStop, RefreshKind.Failed))
        }
    }

    @Test
    fun cachePoliciesAndRepositoryPlansMatchLegacy() {
        listOf(0L, 50L, 100L).forEach { now ->
            listOf(0L, 50L, 100L).forEach { fetched ->
                listOf(60L, 100L).forEach { ttl ->
                    listOf(true, false).forEach { hasValue ->
                        assertEquals(
                            CmsCachePolicy.isFreshLegacy(now, fetched, ttl, hasValue),
                            CmsCachePolicy.isFresh(now, fetched, ttl, hasValue),
                        )
                    }
                }
            }
        }
        listOf(emptyList(), listOf("a"), listOf("a", "b", "c"), listOf("a", "b", "c", "d")).forEach { ids ->
            listOf(0, 1, 2, 16, -1).forEach { cap ->
                assertEquals(
                    CmsCachePolicy.overflowIdsLegacy(ids, cap),
                    CmsCachePolicy.overflowIds(ids, cap),
                )
            }
        }
        val typeIds = listOf(null, "", "  ", "动作", " 动作 ")
        val pages = listOf(-1, 0, 1, 2)
        typeIds.forEach { typeId ->
            pages.forEach { page ->
                assertEquals(cmsBrowsePlanLegacy(typeId, page), cmsBrowsePlanData(typeId, page))
            }
        }
        val words = listOf("", "  ", " 词 ", "a b", "中文")
        words.forEach { word ->
            pages.forEach { page ->
                val legacy = runCatching { cmsSearchPlanLegacy(word, page) }
                val native = runCatching { cmsSearchPlanData(word, page) }
                assertEquals(legacy.exceptionOrNull()?.message, native.exceptionOrNull()?.message)
                assertEquals(legacy.getOrNull(), native.getOrNull())
            }
        }
        val errors = listOf(
            CmsError.Protocol("x"),
            CmsError.Timeout(),
            CmsError.Network("n"),
            CmsError.Rejected("r"),
            CmsError.Http(500),
            RuntimeException("raw"),
        )
        errors.forEach { error ->
            assertEquals(
                IdempotentRetry.retriableLegacy(error),
                IdempotentRetry.retriable(error),
            )
        }
    }

    @Test
    fun pluginAndLibraryPoliciesMatchLegacy() {
        val urls = listOf(
            "",
            "  ",
            "http://cdn.example/a.mp4",
            "https://cdn.example/a.mp4",
            "https://x.com/__holyvideo_inline__/scope/index.m3u8",
            "http://x.com/__holyvideo_inline__/scope/index.m3u8",
            "https://127.0.0.1/a.mp4",
            "https://localhost/a",
            "https://[::1]/a",
            "https://sub.local/a",
            "https://example.com/a?x=1",
        )
        urls.forEach { url ->
            assertEquals(outcome { acceptedPlaybackUrlLegacy(url) }, outcome { acceptedPlaybackUrl(url) })
        }
        listOf("", "raw", " 词 ").forEach { raw ->
            listOf("", " ", " hot ", "最新").forEach { sort ->
                assertEquals(pluginCacheQueryLegacy(raw, sort), pluginCacheQuery(raw, sort))
            }
        }
        listOf("", "v1", " 词 ").forEach { vod ->
            listOf("", "post", "m3u8").forEach { stream ->
                assertEquals(pluginCacheVodLegacy(vod, stream), pluginCacheVod(vod, stream))
            }
        }
        listOf("", "abc", "a\"b\\c\n\r\t", "中文\u0001").forEach { text ->
            assertEquals(pluginJsonQuoteLegacy(text), pluginJsonQuote(text))
        }
        listOf("", " a \n b \r\n c ", "a\rb", "  \n\n ").forEach { raw ->
            assertEquals(pluginSplitLinesLegacy(raw), pluginSplitLines(raw))
        }
        val rows = listOf(
            clip("k", playable = false, epoch = 5, sort = 2),
            clip("k", playable = true, epoch = 5, sort = 1),
            clip("j", playable = true, epoch = 8, sort = 0),
            clip("k", playable = true, epoch = 9, sort = 3),
            clip("t", playable = false, epoch = 10, sort = 0),
        )
        assertEquals(libraryDedupeRowsLegacy(rows), libraryDedupeRows(rows))
        listOf("maccms", "plugin", "park", "x", "", "telegram").forEach { platform ->
            assertEquals(librarySideShelfLegacy(platform), librarySideShelf(platform))
        }
        val catalogs = listOf(
            catalog("one", "普通", "a.json", bundled = false),
            catalog("two", "其他", "b.json", bundled = true),
            catalog("n", "我的奶咪", "c.json", bundled = false),
            catalog("naimi", "x", "NAIMI-1.json", bundled = false),
        )
        listOf(catalogs, catalogs.drop(2), catalogs.take(2), catalogs.drop(1).take(1), emptyList()).forEach { list ->
            assertEquals(libraryPreferredCatalogIdLegacy(list), libraryPreferredCatalogId(list))
        }
    }

    private fun outcome(block: () -> Any?): String = try {
        "OK:" + block()
    } catch (error: PluginInputException) {
        "ERR:" + error.message + ":" + error.userFacing
    } catch (error: Throwable) {
        "ERR:" + error.javaClass.name + ":" + error.message
    }

    private fun clip(
        key: String,
        playable: Boolean,
        epoch: Long = 1L,
        sort: Int = 0,
        mediaType: String = "video",
        mediaKey: String = "m-$key",
        preview: String = "",
    ) = ClipEntity(
        catalogId = "c",
        itemKey = key,
        postId = key,
        mediaKey = mediaKey,
        account = "a",
        postUrl = "",
        caption = "",
        createdAtShanghai = "",
        createdAtEpochMs = epoch,
        possiblySensitive = false,
        mediaType = mediaType,
        durationMs = 0L,
        durationLabel = "",
        width = 0,
        height = 0,
        previewImageUrl = preview,
        mp4Url = if (playable) "https://cdn.example/$key.mp4" else "",
        bitRate = 0,
        sortIndex = sort,
    )

    private fun catalog(id: String, name: String, file: String, bundled: Boolean) = CatalogEntity(
        id = id,
        name = name,
        sourceKind = if (bundled) "bundled" else "imported",
        fileName = file,
        storedPath = "",
        importedAt = 0L,
        clipCount = 0,
        playableCount = 0,
    )
}
