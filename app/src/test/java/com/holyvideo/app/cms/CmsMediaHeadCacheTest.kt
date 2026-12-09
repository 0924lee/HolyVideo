package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsMediaHeadCacheTest {
    @Test
    fun takePrefixServesWarmedHead() {
        CmsMediaHeadCache.clear()
        val url = "https://cdn.example/ep1.mp4"
        val bytes = ByteArray(1024) { it.toByte() }
        CmsMediaHeadCache.put(url, CmsMediaHeadCache.Entry(bytes, totalLength = 5_000_000L))
        val hit = CmsMediaHeadCache.takePrefix(url, position = 0L, length = 256L)
        assertNotNull(hit)
        assertEquals(256, hit!!.bytes.size)
        assertEquals(5_000_000L, hit.totalLength)
        assertNull(CmsMediaHeadCache.takePrefix(url, position = 2_000L, length = 10L))
        CmsMediaHeadCache.clear()
        assertNull(CmsMediaHeadCache.takePrefix(url, position = 0L, length = 10L))
    }

    @Test
    fun warmSkipsHlsUrlsWithoutFetch() {
        CmsMediaHeadCache.clear()
        // classify() sees m3u8 in the path and warm returns before any network call.
        CmsMediaHeadCache.warm(
            url = "https://cdn.example/index.m3u8",
            headers = emptyMap(),
            browser = null,
            connector = CmsConnector(),
            headBytes = 1024,
        )
        assertNull(CmsMediaHeadCache.get("https://cdn.example/index.m3u8"))
    }
}
