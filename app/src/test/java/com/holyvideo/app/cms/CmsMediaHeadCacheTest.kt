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

    /**
     * Regression for 1.7.185 silence / short play: a warm prefix must never become the
     * open() length. ProgressiveMediaPeriod treats that return value as EOF.
     */
    @Test
    fun warmOpenSpanReportsTotalNotWindow() {
        val window = 2L * 1024L * 1024L
        val total = 5_000_000L
        assertEquals(total, CmsCencOpenPlan.warmOpenSpan(0L, -1L, total))
        assertEquals(total - 100L, CmsCencOpenPlan.warmOpenSpan(100L, -1L, total))
        assertEquals(512L, CmsCencOpenPlan.warmOpenSpan(0L, 512L, total))
        // Unknown total → unset, so the player keeps reading after the cached prefix.
        assertEquals(-1L, CmsCencOpenPlan.warmOpenSpan(0L, -1L, null, unset = -1L))
        assertTrue(CmsCencOpenPlan.warmOpenSpan(0L, -1L, total) > window)
    }

    @Test
    fun takePrefixPastWindowMissesSoNetworkCanContinue() {
        CmsMediaHeadCache.clear()
        val url = "https://cdn.example/ep2.mp4"
        CmsMediaHeadCache.put(
            url,
            CmsMediaHeadCache.Entry(ByteArray(1024), totalLength = 9_000_000L),
        )
        // After the warm window, takePrefix must miss so DataSource opens the network.
        assertNull(CmsMediaHeadCache.takePrefix(url, position = 1024L, length = -1L))
        assertNull(CmsMediaHeadCache.takePrefix(url, position = 2_000_000L, length = 100L))
        CmsMediaHeadCache.clear()
    }
}
