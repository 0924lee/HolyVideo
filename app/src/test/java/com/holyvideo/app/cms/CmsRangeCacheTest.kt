package com.holyvideo.app.cms

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsRangeCacheTest {
    @Test
    fun putAndGetSubslice() {
        CmsRangeCache.clear()
        val url = "https://cdn.example/a.mp4"
        val body = ByteArray(4096) { it.toByte() }
        CmsRangeCache.put(url, 0L, body, totalLength = 10_000_000L)
        val mid = CmsRangeCache.get(url, 100L, 199L)
        assertNotNull(mid)
        assertEquals(100, mid!!.size)
        assertEquals(body[100], mid[0])
        assertEquals(10_000_000L, CmsRangeCache.rememberedTotal(url))
        assertNull(CmsRangeCache.get(url, 4000L, 5000L))
        CmsRangeCache.clear()
    }

    @Test
    fun clearKeyDoesNotCollideWithCiphertext() {
        CmsRangeCache.clear()
        val url = "https://cdn.example/enc.mp4"
        CmsRangeCache.put(url, 0L, byteArrayOf(1, 2, 3))
        CmsRangeCache.put(CmsRangeCache.clearKey(url), 0L, byteArrayOf(9, 8, 7))
        assertArrayEquals(byteArrayOf(1, 2, 3), CmsRangeCache.get(url, 0L, 2L))
        assertArrayEquals(byteArrayOf(9, 8, 7), CmsRangeCache.get(CmsRangeCache.clearKey(url), 0L, 2L))
        CmsRangeCache.clear()
    }

    @Test
    fun prefixServesWarmWindowWithoutClaimingEof() {
        CmsRangeCache.clear()
        val url = "https://cdn.example/b.mp4"
        val window = ByteArray(64 * 1024) { 7 }
        val total = 5_000_000L
        CmsRangeCache.put(url, 0L, window, total)
        val prefix = CmsRangeCache.prefix(url, 0L, 32 * 1024)
        assertNotNull(prefix)
        assertEquals(32 * 1024, prefix!!.bytes.size)
        // Contract: open span is the full object, not the cached prefix.
        assertEquals(total, CmsCencOpenPlan.warmOpenSpan(0L, -1L, prefix.totalLength))
        assertTrue(CmsCencOpenPlan.warmOpenSpan(0L, -1L, prefix.totalLength) > prefix.bytes.size)
        CmsRangeCache.clear()
    }

    /**
     * Behavioural stand-in for CmsCencDataSource.fill: open reports full span,
     * memory is refilled in OPEN_CHUNK windows until the span is drained.
     */
    @Test
    fun chunkedReadConsumesFullSpanNotJustFirstWindow() {
        CmsRangeCache.clear()
        val url = "https://cdn.example/chunked.mp4"
        val clearKey = CmsRangeCache.clearKey(url)
        val total = 5_000_000
        val chunk = CmsCencSessions.OPEN_CHUNK.toInt()
        // Store three clear windows like successive decrypt fills.
        var offset = 0
        while (offset < total) {
            val end = minOf(offset + chunk, total)
            val piece = ByteArray(end - offset) { ((offset + it) % 251).toByte() }
            CmsRangeCache.put(clearKey, offset.toLong(), piece, total.toLong())
            offset = end
        }
        val span = CmsCencOpenPlan.openSpanLength(0L, -1L, total.toLong())
        assertEquals(total.toLong(), span)
        // Simulate fillMemory + read loop.
        var readPos = 0L
        var remaining = span
        val out = ArrayList<Byte>()
        while (remaining > 0L) {
            val end = minOf(readPos + chunk - 1L, readPos + remaining - 1L)
            val window = CmsRangeCache.get(clearKey, readPos, end)
            assertNotNull("missing window at $readPos", window)
            for (b in window!!) out.add(b)
            readPos += window.size.toLong()
            remaining -= window.size.toLong()
        }
        assertEquals(total, out.size)
        assertEquals(((total - 1) % 251).toByte(), out.last())
        CmsRangeCache.clear()
    }

    @Test
    fun evictsWhenOverItemCap() {
        CmsRangeCache.clear()
        repeat(CmsRangeCache.MAX_ITEMS + 5) { i ->
            CmsRangeCache.put("https://cdn.example/$i", 0L, ByteArray(16) { i.toByte() })
        }
        val (items, _) = CmsRangeCache.stats()
        assertTrue(items <= CmsRangeCache.MAX_ITEMS)
        CmsRangeCache.clear()
    }

    @Test
    fun prefixWithSeveralWindowsDoesNotCrash() {
        CmsRangeCache.clear()
        val url = "https://cdn.example/multi.m3u8"
        CmsRangeCache.put(url, 0L, ByteArray(32) { 1 })
        CmsRangeCache.put("https://cdn.example/seg0.ts", 0L, ByteArray(16) { 2 })
        CmsRangeCache.put(url, 64L, ByteArray(48) { 3 })
        val prefix = CmsRangeCache.prefix(url, 0L, 1)
        assertNotNull(prefix)
        assertEquals(1, prefix!!.bytes.size)
        val mid = CmsRangeCache.get(url, 64L, 70L)
        assertNotNull(mid)
        assertEquals(7, mid!!.size)
        CmsRangeCache.clear()
    }
}
