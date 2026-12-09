package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsCencHttpRulesTest {
    @Test
    fun resolveTotalLengthUsesOnlyThisResponse() {
        val epA = CmsCencFetched(ByteArray(100), totalLength = 5_000_000L, code = 206)
        val epB = CmsCencFetched(ByteArray(50), totalLength = null, code = 206)
        assertEquals(5_000_000L, CmsCencHttp.resolveTotalLength(epA))
        // Missing Content-Range on this response must NOT fall back to another episode.
        assertNull(CmsCencHttp.resolveTotalLength(epB))
    }

    @Test
    fun resolveTotalLengthAcceptsFull200Body() {
        val body = ByteArray(800_000)
        val fetched = CmsCencFetched(body, totalLength = null, code = 200)
        assertEquals(800_000L, CmsCencHttp.resolveTotalLength(fetched))
    }

    @Test
    fun readBudgetAllowsLargeFull200LikeHghubx() {
        val probe = 512 * 1024
        val oldStyle = probe + 64
        val budget = CmsCencHttp.readBudget(200, probe, contentLength = 3_000_000L)
        assertTrue(budget > oldStyle)
        assertEquals(3_000_000, budget)
        val uncapped = CmsCencHttp.readBudget(200, probe, contentLength = null)
        assertEquals(CmsCencHttp.MAX_FULL_FALLBACK_BYTES, uncapped)
        assertEquals(probe + 64, CmsCencHttp.readBudget(206, probe, contentLength = null))
    }

    @Test
    fun sourceHasNoSharedLastTotalLength() {
        val source = java.io.File("src/main/java/com/holyvideo/app/cms/CmsCencDataSource.kt").readText()
        assertFalse(source.contains("lastTotalLength"))
        assertTrue(source.contains("resolveTotalLength"))
        assertTrue(source.contains("OPEN_CHUNK"))
        assertTrue(source.contains("MAX_FULL_FALLBACK_BYTES"))
    }
}
