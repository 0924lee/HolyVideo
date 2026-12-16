package com.holyvideo.app.pikpak

import com.holyvideo.app.catalog.QualityTier
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PikPakPlaybackPlanTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun evictionNeverClosesThePlayingSlot() {
        val playing = PikPakSlots.key("AAA", null)
        val order = listOf(playing, "b|origin", "c|origin", "d|origin", "e|m1")
        assertEquals(listOf("b|origin"), PikPakSlots.victims(order, keep = setOf(playing, "e|m1")))
        assertEquals(listOf(playing), PikPakSlots.victims(order, keep = setOf("e|m1")))
        val allKept = order.toSet()
        assertTrue(PikPakSlots.victims(order, keep = allKept).isEmpty())
        assertTrue(PikPakSlots.victims(order.take(4), keep = emptySet()).isEmpty())
        assertEquals("aaa|" + PikPakRef.ORIGIN, playing)
        assertNotEquals(playing, PikPakSlots.key("aaa", "m1"))
    }

    @Test
    fun qualitiesAndTheHandleShareOneDetailRequest() = runBlocking {
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        var now = 1_000L
        val details = PikPakDetailCache(scope, now = { now }) { fileId ->
            calls.incrementAndGet()
            gate.await()
            "detail-$fileId"
        }
        val qualities = async(Dispatchers.Default) { details.get("f1") }
        val handle = async(Dispatchers.Default) { details.get("f1") }
        while (calls.get() == 0) Thread.sleep(5)
        gate.complete(Unit)
        assertEquals(listOf("detail-f1", "detail-f1"), listOf(qualities, handle).awaitAll())
        assertEquals("detail-f1", details.get("f1"))
        assertEquals(1, calls.get())
        now += PikPakDetailCache.TTL_MS
        details.get("f1")
        assertEquals(2, calls.get())
    }

    @Test
    fun aFailedDetailIsRetriedByTheNextOpen() = runBlocking {
        val calls = AtomicInteger()
        val details = PikPakDetailCache(scope) { fileId ->
            if (calls.incrementAndGet() == 1) throw IllegalStateException("offline")
            "detail-$fileId"
        }
        try {
            details.get("f2")
            fail("first call should fail")
        } catch (_: IllegalStateException) {
        }
        assertEquals("detail-f2", details.get("f2"))
        assertEquals(2, calls.get())
    }

    @Test
    fun headWarmNeedsAKnownLength() {
        assertNull(PikPakWarmPlan.headBytes(3L * 1024 * 1024, 0L))
        assertNull(PikPakWarmPlan.headBytes(0L, 10_000L))
        assertEquals(1_000_000L, PikPakWarmPlan.headBytes(3L * 1024 * 1024, 1_000_000L))
        assertEquals(3L * 1024 * 1024, PikPakWarmPlan.headBytes(3L * 1024 * 1024, 50_000_000L))
    }

    @Test
    fun warmPlanPrefetchesHeadAndTailForOriginals() {
        val size = 60L * 1024 * 1024
        val ranges = PikPakWarmPlan.ranges(size, transcode = false, tier = PikPakWarmTier.FULL)
        assertEquals(2, ranges.size)
        assertEquals(0L, ranges[0].first)
        assertEquals(8L * 1024 * 1024, ranges[0].last + 1)
        assertEquals(size - 512 * 1024, ranges[1].first)
        assertEquals(size - 1, ranges[1].last)
        val transcode = PikPakWarmPlan.ranges(size, transcode = true, tier = PikPakWarmTier.NEAR)
        assertEquals(listOf(0L until 2L * 1024 * 1024), transcode)
        val small = PikPakWarmPlan.ranges(1024, transcode = false, tier = PikPakWarmTier.FULL)
        assertEquals(listOf(0L until 1024), small)
    }

    @Test
    fun onlyRepositionAdvancesPikPakSeekEpoch() {
        assertFalse(PikPakSeekPlan.advancesEpoch(-1L, 0L))
        assertFalse(PikPakSeekPlan.advancesEpoch(0L, 0L))
        assertTrue(PikPakSeekPlan.advancesEpoch(0L, 256L * 1024L))
        assertFalse(PikPakSeekPlan.advancesEpoch(1024L, 1024L))
        assertFalse(PikPakSeekPlan.advancesEpoch(0L, 256L * 1024L, establishedPlayback = false))
    }

    @Test
    fun seekEpochIsPublishedBeforeTheRangeTicketOpens() {
        val source = sequenceOf("src/main/java", "app/src/main/java")
            .map { File(it, "com/holyvideo/app/pikpak/PikPakStreamSource.kt") }
            .first { it.isFile }
            .readText()
        val open = source.substringAfter("override fun open(dataSpec: DataSpec): Long")
            .substringBefore("override fun read(")
        val epochAt = open.indexOf("active.onRangeOpen(position)")
        val ticketAt = open.indexOf("active.cache.beginRead(")
        assertTrue(epochAt >= 0)
        assertTrue(ticketAt > epochAt)
    }

    @Test
    fun blockStorePersistsBlocksAcrossInstances() = runBlocking {
        val directory = File(System.getProperty("java.io.tmpdir"), "leepark-pp-block-${System.nanoTime()}")
        try {
            val store = PikPakBlockStore(directory)
            val bytes = ByteArray(64) { it.toByte() }
            store.write("GCID/origin", 256L * 1024, bytes)
            assertEquals(bytes.toList(), store.read("GCID/origin", 256L * 1024, bytes.size)?.toList())
            assertNull(store.read("GCID/origin", 0L, bytes.size))
            val reopened = PikPakBlockStore(directory)
            assertEquals(bytes.toList(), reopened.read("GCID/origin", 256L * 1024, bytes.size)?.toList())
            reopened.clear()
            assertNull(reopened.read("GCID/origin", 256L * 1024, bytes.size))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun metadataPersistsKnownStreamSize() = runBlocking {
        val file = File(System.getProperty("java.io.tmpdir"), "leepark-pp-meta-${System.nanoTime()}.json")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val first = PikPakMetadataStore(file, scope)
            first.ensureLoaded()
            first.remember("abc", "file-1", "m720", 4096L, 1280, 720, 900_000, 12_000L)
            first.rememberStreamSize("abc", "m720", 8192L)
            first.flush()
            val second = PikPakMetadataStore(file, scope)
            second.ensureLoaded()
            assertEquals(8192L, second.knownStreamSize("abc", "m720"))
            val meta = second.meta("abc", "m720")
            assertEquals("file-1", meta?.fileId)
            assertEquals(1280, meta?.width)
            assertEquals(720, meta?.height)
        } finally {
            file.delete()
            scope.cancel()
        }
    }

    @Test
    fun visibleCoversOfOneFolderShareOneListing() = runBlocking {
        val loads = AtomicInteger()
        var now = 0L
        val future = System.currentTimeMillis() / 1000L + 3_600L
        val batch = PikPakThumbBatch(scope, now = { now })
        val load: suspend (String) -> Map<String, String> = { folder ->
            loads.incrementAndGet()
            Thread.sleep(30)
            (1..5).associate { "$folder-$it" to "https://thumb.example/$folder/$it?e=$future" } +
                ("$folder-old" to "https://thumb.example/$folder/old?e=1")
        }
        val links = (1..5).map { index -> async(Dispatchers.Default) { batch.link("A", "A-$index", load) } }.awaitAll()
        assertEquals(1, loads.get())
        assertTrue(links.all { it.startsWith("https://thumb.example/A/") })
        assertEquals("", batch.link("A", "A-missing", load))
        assertEquals("", batch.link("A", "A-old", load))
        assertEquals(1, loads.get())
        batch.link("B", "B-1", load)
        assertEquals(2, loads.get())
        now += PikPakThumbBatch.TTL_MS
        batch.link("A", "A-1", load)
        assertEquals(3, loads.get())
    }

    @Test
    fun theLabelNamesTheVariantThePlayerWasHanded() {
        val options = listOf(
            PikPakQuality(null, "原文件", 1920, 1080, 8_000_000, true),
            PikPakQuality("m720", "720P", 1280, 720, 2_000_000, false),
        )
        val started = PikPakPlayback.streamUrl("gcid", "file", "m720")
        assertEquals("m720", PikPakQualities.shown(options, QualityTier.HIGHEST, started)?.mediaId)
        assertNull(PikPakQualities.shown(options, QualityTier.HIGHEST, null)?.mediaId)
        val gone = PikPakPlayback.streamUrl("gcid", "file", "m480")
        assertNull(PikPakQualities.shown(options, QualityTier.HIGHEST, gone)?.mediaId)
    }

    @Test
    fun aQualityRefreshDoesNotReopenThePlayingItem() {
        val source = sequenceOf("src/main/java", "app/src/main/java")
            .map { File(it, "com/holyvideo/app/ui/FeedActivity.kt") }
            .first { it.isFile }
            .readText()
        val body = source.substringAfter("private fun resolvePikPak(").substringBefore("private fun stillPikPak(")
        val afterRefresh = body.substringAfter("hub.loadQualities(")
        assertFalse(afterRefresh.contains("playFile("))
        assertTrue(afterRefresh.contains("refreshQuality()"))
    }

    @Test
    fun folderPickerShowsEachPageThenSortsTheList() = runBlocking {
        val pages = mapOf(
            "" to (listOf(PikPakFolder("2", "b"), PikPakFolder("1", "C")) to "t1"),
            "t1" to (listOf(PikPakFolder("3", "a"), PikPakFolder("1", "C")) to ""),
        )
        val shown = mutableListOf<Pair<List<String>, Boolean>>()
        val done = PikPakFolderPages.collect(
            load = { token -> pages.getValue(token) },
            onPage = { folders, more -> shown += folders.map { it.name } to more },
        )
        assertEquals(listOf(listOf("b", "C") to true, listOf("b", "C", "a") to false), shown)
        assertEquals(listOf("a", "b", "C"), done.map { it.name })
        try {
            PikPakFolderPages.collect(load = { _ -> listOf(PikPakFolder("9", "x")) to "same" })
            fail("a repeated token must stop the listing")
        } catch (_: IllegalStateException) {
        }
    }

    @Test
    fun importProgressCountsPagesFoldersAndVideos() = runBlocking {
        val progress = PikPakProgress()
        val lines = mutableListOf(progress.line())
        val video = PikPakNode("v", "a.mp4", folder = false, hash = "h")
        val folder = PikPakNode("f", "sub", folder = true)
        PikPakPages.gather(
            load = { token ->
                if (token.isEmpty()) PikPakPageBatch(listOf(video, folder), "next") else PikPakPageBatch(listOf(video), "")
            },
            onPage = { batch ->
                progress.page(batch)
                lines += progress.line()
            },
        )
        progress.folderDone()
        lines += progress.line()
        assertEquals(
            listOf(
                "正在列出",
                "正在列出：已读 1 页、0 个文件夹，看到 1 个视频",
                "正在列出：已读 2 页、0 个文件夹，看到 2 个视频",
                "正在列出：已读 2 页、1 个文件夹，看到 2 个视频",
            ),
            lines,
        )
    }
}
