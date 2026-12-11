package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsPlayCacheKeyTest {
    @Test
    fun stripsVolatileQueryButKeepsPath() {
        val signed = "https://cdn.example/a/b.mp4?sign=abc&Expires=99&keep=1"
        assertEquals(
            "https://cdn.example/a/b.mp4?keep=1",
            CmsPlayCacheKey.stripVolatileQuery(signed),
        )
    }

    @Test
    fun prefersEpisodeIdentityOverUrl() {
        val url1 = "https://cdn.example/ep.mp4?sign=one"
        val url2 = "https://cdn.example/ep.mp4?sign=two"
        CmsPlayCacheKey.rememberEpisode(url1, "src", "vod", 0, 3)
        assertEquals(
            CmsPlayCacheKey.stable(url1),
            CmsPlayCacheKey.stable(url2),
        )
        assertTrue(CmsPlayCacheKey.stable(url1).startsWith("ep:"))
        CmsPlayCacheKey.forgetSource("src")
    }

    @Test
    fun clearSuffixSurvivesStableKey() {
        val url = "https://cdn.example/enc.mp4?sign=x"
        val clear = CmsRangeCache.clearKey(url)
        assertTrue(CmsPlayCacheKey.stable(clear).endsWith(CmsPlayCacheKey.CLEAR_SUFFIX))
        assertFalse(CmsPlayCacheKey.stable(url).endsWith(CmsPlayCacheKey.CLEAR_SUFFIX))
    }

    @Test
    fun livePlaylistNotPersisted() {
        val live = """
            #EXTM3U
            #EXTINF:1,
            a.ts
        """.trimIndent().toByteArray()
        assertFalse(
            CmsPlayCacheKey.shouldPersistToDisk(
                "https://cdn.example/live.m3u8",
                CmsHlsPreheat.TYPE_PLAYLIST,
                live,
            ),
        )
        val vod = """
            #EXTM3U
            #EXTINF:1,
            a.ts
            #EXT-X-ENDLIST
        """.trimIndent().toByteArray()
        assertTrue(
            CmsPlayCacheKey.shouldPersistToDisk(
                "https://cdn.example/vod.m3u8",
                CmsHlsPreheat.TYPE_PLAYLIST,
                vod,
            ),
        )
    }
}
