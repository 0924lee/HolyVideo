package com.holyvideo.app.plugin

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCoverChainTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
    private val primary = "https://cdn.example/a.jpg"
    private val next = "https://cdn.example/b.jpg"
    private val last = "https://cdn.example/c.jpg"

    @Test
    fun emptyBodyAndNonImageAreMisses() {
        assertNull(PluginCoverPull.image(ok = true, body = ByteArray(0), spec = null))
        assertNull(PluginCoverPull.image(ok = false, body = jpeg, spec = null))
        assertNull(PluginCoverPull.image(ok = true, body = "not-an-image".toByteArray(), spec = null))
        val opened = PluginCoverPull.image(ok = true, body = jpeg, spec = null)
        assertNotNull(opened)
        assertTrue(PluginCover.looksLikeImage(opened!!))
    }

    @Test
    fun primaryMissTriesTheNextAddressOnly() = runBlocking {
        val calls = mutableListOf<String>()
        val got = PluginCoverChain.first(listOf(primary, next, last)) { url ->
            calls += url
            when (url) {
                primary -> PluginCoverPull.image(true, ByteArray(0), null)
                next -> PluginCoverPull.image(true, "plain".toByteArray(), null)
                else -> PluginCoverPull.image(true, jpeg, null)
            }
        }
        assertEquals(listOf(primary, next, last), calls)
        assertTrue(PluginCover.looksLikeImage(got!!))
    }

    @Test
    fun aHitDoesNotRequestTheLaterAddress() = runBlocking {
        var later = 0
        val got = PluginCoverChain.first(listOf(primary, next)) { url ->
            if (url == next) later += 1
            if (url == primary) jpeg else null
        }
        assertEquals(0, later)
        assertTrue(PluginCover.looksLikeImage(got!!))
        assertEquals(
            "plugin-cover\u0000cat\u0000plain\u0000$primary",
            PluginCover.cacheKey("cat", primary, "plain"),
        )
    }

    @Test
    fun leavingTheScreenStopsTheReadAndSkipsTheNextAddress() = runBlocking {
        val calls = mutableListOf<String>()
        val started = CompletableDeferred<Unit>()
        val job = async {
            PluginCoverChain.first(listOf(primary, next)) { url ->
                calls += url
                if (url == primary) {
                    started.complete(Unit)
                    suspendUntilCancelled()
                }
                jpeg
            }
        }
        withTimeout(2_000) { started.await() }
        job.cancel()
        val error = runCatching { job.await() }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(listOf(primary), calls)
    }

    @Test
    fun siteRefererKeepsHttpsOriginSlash() {
        assertEquals("https://57cg9.com/", PluginCoverPull.siteReferer("https://57cg9.com"))
        assertEquals("https://57cg9.com/", PluginCoverPull.siteReferer("https://57cg9.com/"))
        assertEquals("https://www.redtube.com/", PluginCoverPull.siteReferer("https://www.redtube.com/dm/path"))
        assertEquals("", PluginCoverPull.siteReferer(""))
        assertEquals("", PluginCoverPull.siteReferer("http://insecure.example"))
        assertEquals("", PluginCoverPull.siteReferer("https://x.com/"))
    }

    @Test
    fun failedCoverRetriesOnceWithSiteReferer() = runBlocking {
        val seen = mutableListOf<Map<String, String>>()
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        PluginCoverBridge.bind(
            PluginWire { request ->
                seen += request.headers
                if (request.headers["Referer"].isNullOrBlank()) {
                    PluginHttpResponse(false, 403, request.url, emptyMap(), "blocked".toByteArray())
                } else {
                    PluginHttpResponse(true, 200, request.url, emptyMap(), jpeg)
                }
            },
        ) { null }
        try {
            val got = PluginCoverPull.bytes(primary, null, "https://57cg9.com")
            assertTrue(PluginCover.looksLikeImage(got!!))
            assertEquals(2, seen.size)
            assertTrue(seen[0]["Referer"].isNullOrBlank())
            assertEquals("https://57cg9.com/", seen[1]["Referer"])
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun oversizedBodyIsAMissAndDoesNotRetry() = runBlocking {
        var calls = 0
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        PluginCoverBridge.bind(
            PluginWire {
                calls += 1
                throw PluginInputException("响应太大。")
            },
        ) { null }
        try {
            assertNull(PluginCoverPull.bytes(primary, null, "https://57cg9.com"))
            assertEquals(CoverFetch.TooLarge, PluginCoverPull.fetch(primary, null, "https://57cg9.com"))
            assertEquals(2, calls)
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun connectionFailureStillPropagates() = runBlocking {
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        PluginCoverBridge.bind(PluginWire { throw java.io.IOException("reset") }) { null }
        try {
            val error = runCatching { PluginCoverPull.bytes(primary, null, "https://57cg9.com") }.exceptionOrNull()
            assertTrue(error is java.io.IOException)
            val fetched = PluginCoverPull.fetch(primary, null, "https://57cg9.com")
            assertTrue(fetched is CoverFetch.Failed)
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun successfulCoverKeepsEmptyHeaders() = runBlocking {
        val seen = mutableListOf<Map<String, String>>()
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        PluginCoverBridge.bind(
            PluginWire { request ->
                seen += request.headers
                PluginHttpResponse(true, 200, request.url, emptyMap(), jpeg)
            },
        ) { null }
        try {
            val got = PluginCoverPull.bytes(primary, null, "https://57cg9.com")
            assertTrue(PluginCover.looksLikeImage(got!!))
            assertEquals(1, seen.size)
            assertTrue(seen[0].isEmpty() || seen[0]["Referer"].isNullOrBlank())
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun anInFlightCoverReadObservesCancellation() = runBlocking {
        val wire = FlagWire()
        val previousWire = PluginCoverBridge.wire
        val previousSpec = PluginCoverBridge.spec
        PluginCoverBridge.bind(wire) { null }
        try {
            val job = async {
                PluginCoverFlight.share("cover-cancel") {
                    PluginCoverPull.bytes(primary, null)
                }
            }
            withTimeout(2_000) { wire.started.await() }
            job.cancel()
            runCatching { job.await() }
            withTimeout(2_000) { wire.stopped.await() }
            assertEquals(listOf(primary), wire.urls)
        } finally {
            PluginCoverBridge.bind(previousWire, previousSpec)
        }
    }

    @Test
    fun oneWaiterLeavingDoesNotStopTheSharedRead() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val hits = AtomicInteger(0)
        val first = async {
            PluginCoverFlight.share("cover-share") {
                hits.incrementAndGet()
                started.complete(Unit)
                release.await()
                jpeg
            }
        }
        withTimeout(2_000) { started.await() }
        val second = async {
            PluginCoverFlight.share("cover-share") {
                hits.incrementAndGet()
                byteArrayOf(0)
            }
        }
        withTimeout(2_000) {
            while (!second.isActive) delay(5)
            delay(40)
        }
        assertTrue(second.isActive)
        assertEquals(1, hits.get())
        second.cancel()
        runCatching { second.await() }
        release.complete(Unit)
        assertTrue(PluginCover.looksLikeImage(first.await()!!))
        assertEquals(1, hits.get())
    }

    @Test
    fun aCancelledReadDoesNotTakeAnotherChunk() {
        val reads = AtomicInteger(0)
        val error = assertThrows(CancellationException::class.java) {
            CoverRead.pump(
                cancelled = { reads.get() > 0 },
                read = {
                    reads.incrementAndGet()
                    4
                },
                accept = { _, _ -> },
            )
        }
        assertTrue(error.message.orEmpty().contains("取消"))
        assertEquals(1, reads.get())
        val blocked = AtomicInteger(0)
        assertThrows(CancellationException::class.java) {
            CoverRead.pump(cancelled = { true }, read = { blocked.incrementAndGet(); 1 }, accept = { _, _ -> })
        }
        assertEquals(0, blocked.get())
    }

    @Test
    fun pluginItemsKeepAlternateAddressesInOrder() {
        val item = PluginPages.page(
            """
            {"items":[{"id":"1","title":"示例","pic":"/a.jpg","pics":["/b.jpg","/a.jpg"],"thumb":"/c.jpg"}]}
            """.trimIndent(),
            1,
        ).items.single()
        assertEquals("/a.jpg", item.pic)
        assertEquals(listOf("/a.jpg", "/c.jpg", "/b.jpg"), item.pics)
        val ready = PluginPages.withCovers(
            com.holyvideo.app.cms.CmsPage(listOf(item), 1, 1, 1),
            "https://cdn.example",
        ).items.single()
        assertEquals(
            listOf(
                "https://cdn.example/a.jpg",
                "https://cdn.example/c.jpg",
                "https://cdn.example/b.jpg",
            ),
            ready.pics,
        )
        assertFalse(ready.pics.any { it.startsWith("http://") })
    }

    private suspend fun suspendUntilCancelled(): ByteArray? {
        kotlinx.coroutines.suspendCancellableCoroutine<Unit> { }
        return null
    }

    private class FlagWire : PluginWire {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val urls = mutableListOf<String>()

        override fun exchange(request: PluginHttpRequest): PluginHttpResponse = error("封面测试不走一次性请求")

        override fun exchange(request: PluginHttpRequest, cancelled: () -> Boolean): PluginHttpResponse {
            urls += request.url
            started.complete(Unit)
            while (!cancelled()) Thread.sleep(5)
            stopped.complete(Unit)
            throw CancellationException("封面请求已取消")
        }
    }
}
