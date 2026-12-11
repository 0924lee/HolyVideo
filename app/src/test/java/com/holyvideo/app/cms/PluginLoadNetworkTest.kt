package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginCall
import com.holyvideo.app.plugin.PluginFetchOffThread
import com.holyvideo.app.plugin.PluginHttpRequest
import com.holyvideo.app.plugin.PluginHttpResponse
import com.holyvideo.app.plugin.PluginMethodMemory
import com.holyvideo.app.plugin.PluginScriptLanes
import com.holyvideo.app.plugin.PluginWire
import com.holyvideo.app.ui.compose.CmsHomeMemory
import com.holyvideo.app.ui.compose.CmsRailRow
import com.holyvideo.app.ui.compose.CoverDecode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginLoadNetworkTest {
    @Test
    fun cacheIsShownBeforeTheRefreshAndAFailedRefreshKeepsIt() = runBlocking {
        val shown = CmsCacheFirst.updates("cached") {
            throw IllegalStateException("refresh failed")
        }.toList()
        assertEquals(listOf("cached"), shown)
        val replaced = CmsCacheFirst.updates("cached") { "fresh" }.toList()
        assertEquals(listOf("cached", "fresh"), replaced)
        val waited = CmsCacheFirst.updates<String>(null) { "only" }.toList()
        assertEquals(listOf("only"), waited)
    }

    @Test
    fun idempotentGetRetriesANetworkFailureAndNotACertificate() {
        var network = 0
        val value = IdempotentRetry.get {
            network += 1
            if (network == 1) throw CmsError.Network("down")
            "ok"
        }
        assertEquals("ok", value)
        assertEquals(2, network)
        var certificates = 0
        val thrown = runCatching {
            IdempotentRetry.get {
                certificates += 1
                throw CmsError.Certificate()
            }
        }.exceptionOrNull()
        assertTrue(thrown is CmsError.Certificate)
        assertEquals(1, certificates)
    }

    @Test
    fun aKnownEmptyMethodIsNotProbedAgain() = runBlocking {
        val memory = PluginMethodMemory()
        val calls = mutableListOf<String>()
        val first = memory.resolve(
            "catalog",
            "topics",
            listOf("topics", "api_topics"),
            false,
            { it },
            { it == "rows" },
        ) { method ->
            calls += method
            if (method == "topics") PluginCall.Value("empty") else PluginCall.Value("rows")
        }
        assertEquals("api_topics", first?.method)
        calls.clear()
        val second = memory.resolve(
            "catalog",
            "topics",
            listOf("topics", "api_topics"),
            false,
            { it },
            { it == "rows" },
        ) { method ->
            calls += method
            PluginCall.Value("empty")
        }
        assertEquals(listOf("api_topics"), calls)
        assertEquals("empty", second?.json)
        calls.clear()
        memory.resolve(
            "catalog",
            "topics",
            listOf("topics", "api_topics"),
            true,
            { it },
            { it == "rows" },
        ) { method ->
            calls += method
            PluginCall.Missing
        }
        assertEquals(listOf("topics", "api_topics"), calls)
    }

    @Test
    fun rankMemoryKeepsTheWinningKind() = runBlocking {
        val memory = PluginMethodMemory()
        val calls = mutableListOf<String>()
        val hit = memory.resolveRank(
            "catalog",
            false,
            listOf("rank"),
            listOf("hot", "recommend"),
            { it },
            { it == "rows" },
        ) { method, kind ->
            calls += "$method:$kind"
            if (kind == "recommend") PluginCall.Value("rows") else PluginCall.Value("empty")
        }
        assertEquals("rank\u0001recommend", hit?.method)
        calls.clear()
        memory.resolveRank(
            "catalog",
            false,
            listOf("rank"),
            listOf("hot", "recommend"),
            { it },
            { it == "rows" },
        ) { method, kind ->
            calls += "$method:$kind"
            PluginCall.Value("empty")
        }
        assertEquals(listOf("rank:recommend"), calls)
    }

    @Test
    fun fetchLeavesTheCallerThreadAndCapsOneHost() {
        val inFlight = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val names = mutableListOf<String>()
        val hold = CountDownLatch(1)
        val entered = CountDownLatch(PluginFetchOffThread.ORIGIN_LIMIT)
        val wire = PluginWire {
            val now = inFlight.incrementAndGet()
            peak.updateAndGet { current -> maxOf(current, now) }
            synchronized(names) { names += Thread.currentThread().name }
            entered.countDown()
            hold.await(3, TimeUnit.SECONDS)
            inFlight.decrementAndGet()
            PluginHttpResponse(true, 200, it.url, emptyMap(), ByteArray(0))
        }
        val request = PluginHttpRequest("https://lane-limit.test/item", "GET", emptyMap(), ByteArray(0), 4_000)
        val workers = (0 until 4).map {
            Thread { PluginFetchOffThread.exchange(wire, request) }
        }
        workers.forEach { it.start() }
        assertTrue(entered.await(3, TimeUnit.SECONDS))
        Thread.sleep(150)
        assertTrue(peak.get() <= PluginFetchOffThread.ORIGIN_LIMIT)
        assertEquals(PluginFetchOffThread.ORIGIN_LIMIT, inFlight.get())
        hold.countDown()
        workers.forEach { it.join(3_000) }
        assertTrue(names.all { it.contains("hv-plugin-fetch") })
        assertEquals(4, names.size)
    }

    @Test
    fun scriptLanesOverlapAndCloseTheirRuntimes() = runBlocking {
        val pools = List(3) { index ->
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "lane-$index").apply { isDaemon = true }
            }
        }
        val dispatchers = pools.map { it.asCoroutineDispatcher() }
        val current = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val closed = AtomicInteger(0)
        val lanes = PluginScriptLanes<AutoCloseable>(dispatchers = dispatchers) {
            AutoCloseable { closed.incrementAndGet() }
        }
        try {
            coroutineScope {
                repeat(3) {
                    launch {
                        lanes.use("source") {
                            val now = current.incrementAndGet()
                            peak.updateAndGet { seen -> maxOf(seen, now) }
                            delay(80)
                            current.decrementAndGet()
                        }
                    }
                }
            }
            assertTrue(peak.get() >= 2)
            lanes.close("source")
            assertTrue(closed.get() >= 2)
        } finally {
            dispatchers.forEach { it.close() }
            pools.forEach { it.shutdownNow() }
        }
    }

    @Test
    fun scriptRuntimeStaysOnItsThreadAndIsNotClosedWhileRunning() = runBlocking {
        val pools = List(3) { index ->
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "pin-$index").apply { isDaemon = true }
            }
        }
        val dispatchers = pools.map { it.asCoroutineDispatcher() }
        val pins = java.util.Collections.synchronizedList(mutableListOf<PinnedRuntime>())
        val inUse = AtomicInteger(0)
        val lanes = PluginScriptLanes<PinnedRuntime>(dispatchers = dispatchers) {
            PinnedRuntime(Thread.currentThread(), inUse).also { pins.add(it) }
        }
        try {
            val threads = mutableSetOf<String>()
            coroutineScope {
                repeat(3) {
                    launch {
                        lanes.use("source") { pin ->
                            assertEquals(pin.owner, Thread.currentThread())
                            synchronized(threads) { threads.add(pin.owner.name) }
                            delay(40)
                        }
                    }
                }
            }
            assertTrue(threads.size >= 2)
            lanes.use("source") { pin ->
                assertEquals(pin.owner, Thread.currentThread())
                assertTrue(pin.owner.name.startsWith("pin-"))
            }
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val running = launch(kotlinx.coroutines.Dispatchers.Default) {
                lanes.use("source") {
                    inUse.incrementAndGet()
                    entered.countDown()
                    assertTrue(release.await(3, TimeUnit.SECONDS))
                    inUse.decrementAndGet()
                }
            }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val closing = launch { lanes.close("source") }
            delay(120)
            assertTrue(closing.isActive)
            release.countDown()
            closing.join()
            running.join()
            assertTrue(pins.isNotEmpty())
            assertTrue(pins.all { it.closedOn == it.owner && !it.closedWhileRunning })
        } finally {
            dispatchers.forEach { it.close() }
            pools.forEach { it.shutdownNow() }
        }
    }

    @Test
    fun coverDecodeFollowsTheCardAndStaysInsideBounds() {
        assertEquals(96 to 128, CoverDecode.box(10, 0.75f))
        assertEquals(1080 to 360, CoverDecode.box(4_000, 3f))
        val card = CoverDecode.box(480, 0.75f)
        assertEquals(480, card.first)
        assertEquals(640, card.second)
    }

    @Test
    fun arrivedRailsKeepPlanOrder() {
        assertEquals(
            listOf("latest", "channel"),
            CmsHomePlan.visibleRails(listOf("latest", "rank", "channel"), setOf("channel", "latest")),
        )
    }

    @Test
    fun directoryCacheRoundTrips() {
        val tags = CmsTagDirectory(
            groups = listOf(CmsTagGroup("组", listOf(CmsTagChip("夜", "3")))),
            total = 1,
            groupCount = 1,
        )
        val readTags = CmsDirectoryCache.readTags(CmsDirectoryCache.writeTags(tags))
        assertEquals(listOf("夜"), readTags?.names())
        assertEquals(1, readTags?.total)
        val authors = CmsAuthorDirectory(
            people = listOf(CmsAuthor(id = "7", name = "甲", fans = "2")),
            total = 1,
            pages = 2,
        )
        val readAuthors = CmsDirectoryCache.readAuthors(CmsDirectoryCache.writeAuthors(authors))
        assertEquals("甲", readAuthors?.people?.single()?.name)
        assertEquals(2, readAuthors?.pages)
        assertEquals(false, readAuthors?.pending)
    }

    @Test
    fun homeMemoryKeepsABoundedSnapshot() {
        val door = listOf(CmsDoor(CmsDoorKind.Latest, "最近上新"))
        val rail = listOf(CmsRailRow(CmsRail(CmsRailKind.Latest, "home", "最近上新"), emptyList()))
        CmsHomeMemory.keep("memory-empty", emptyList(), emptyList())
        assertNull(CmsHomeMemory.recall("memory-empty"))
        repeat(5) { index ->
            CmsHomeMemory.keep("memory-$index", door, rail)
        }
        assertNull(CmsHomeMemory.recall("memory-0"))
        assertEquals(1, CmsHomeMemory.recall("memory-4")?.doors?.size)
    }

    @Test
    fun homeMemoryForgetDropsSnapshot() {
        val door = listOf(CmsDoor(CmsDoorKind.Latest, "最近上新"))
        val rail = listOf(CmsRailRow(CmsRail(CmsRailKind.Latest, "home", "最近上新"), emptyList()))
        CmsHomeMemory.keep("forget-me", door, rail)
        assertEquals(1, CmsHomeMemory.recall("forget-me")?.doors?.size)
        CmsHomeMemory.forget("forget-me")
        assertNull(CmsHomeMemory.recall("forget-me"))
    }
}

private class PinnedRuntime(
    val owner: Thread,
    private val inUse: AtomicInteger,
) : AutoCloseable {
    var closedOn: Thread? = null
    var closedWhileRunning: Boolean = false

    override fun close() {
        closedOn = Thread.currentThread()
        closedWhileRunning = inUse.get() != 0
    }
}
