package com.holyvideo.app.cms

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class CmsDiskRangeCacheAsyncTest {
    @Test
    fun initReturnsBeforeIndexLoadAndPublicOperationsWaitThenWork() {
        val context = RuntimeEnvironment.getApplication()
        CmsDiskRangeCache.resetForTest()
        try {
            CmsDiskRangeCache.init(context)
            // No sleep before put/get: both must wait for the background index load and writer.
            val url = "https://cdn.example/async-range.mp4"
            val body = ByteArray(4096) { ((it * 7) % 251).toByte() }
            CmsDiskRangeCache.put(url, 0L, body, totalLength = 9_000_000L, contentType = "video/mp4")
            var slice: CmsRangeCache.Slice? = null
            val deadline = System.currentTimeMillis() + 5_000L
            while (slice == null && System.currentTimeMillis() < deadline) {
                slice = CmsDiskRangeCache.get(url, 100L, 199L)
                if (slice == null) Thread.sleep(10)
            }
            assertNotNull(slice)
            assertEquals(100, slice!!.bytes.size)
            assertArrayEquals(body.copyOfRange(100, 200), slice.bytes)
            assertEquals(9_000_000L, CmsDiskRangeCache.rememberedTotal(url))
            assertEquals("video/mp4", slice.contentType)

            CmsDiskRangeCache.clearAll()
            assertNull(CmsDiskRangeCache.get(url, 100L, 199L))
        } finally {
            CmsDiskRangeCache.resetForTest()
        }
    }

    @Test
    fun clearAllRightAfterInitDoesNotWaitForItselfOrThrow() {
        val context = RuntimeEnvironment.getApplication()
        CmsDiskRangeCache.resetForTest()
        try {
            CmsDiskRangeCache.init(context)
            CmsDiskRangeCache.clearAll()
            assertNull(CmsDiskRangeCache.get("https://cdn.example/none", 0L, 1L))
        } finally {
            CmsDiskRangeCache.resetForTest()
        }
    }
}
