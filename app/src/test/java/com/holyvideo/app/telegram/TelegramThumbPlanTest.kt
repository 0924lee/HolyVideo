package com.holyvideo.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TelegramThumbPlanTest {
    @Test
    fun miniThenStillReplacesTheSameCell() {
        val dir = tempDir()
        val key = "-1005:7"
        val mini = TelegramThumbs.destination(dir, key, "jpg")
        mini.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()) + ByteArray(80))
        assertEquals(ThumbStage.MINI, TelegramThumbs.stage(dir, key))
        val shown = mutableListOf<String>()
        shown += TelegramThumbs.existing(dir, key)!!
        val still = File(dir, "source.jpg")
        still.writeBytes(ByteArray(12_000) { 0x11 })
        val sharp = TelegramThumbs.publishStill(dir, key, "jpg", still)
        assertTrue(sharp != null && sharp == shown.single())
        shown += sharp!!
        assertEquals(ThumbStage.STILL, TelegramThumbs.stage(dir, key))
        assertTrue(File(sharp).length() > 8_000L)
        assertFalse(File(dir, File(sharp).name + ".part").exists())
        assertNotEquals(
            TelegramThumbPlan.coilKey(sharp, 84L, still = false),
            TelegramThumbPlan.coilKey(File(sharp)),
        )
    }

    @Test
    fun partialFileIsNotTheSharpImage() {
        val dir = tempDir()
        val key = "-1005:9"
        File(dir, TelegramThumbs.cacheName(key) + ".jpg.part").writeBytes(ByteArray(20_000))
        assertEquals(ThumbStage.NONE, TelegramThumbs.stage(dir, key))
        assertEquals(null, TelegramThumbs.existing(dir, key))
    }

    @Test
    fun visibleCellsTakeTheFiveSlotsBeforeNearby() {
        val gate = TelegramThumbPlan.Gate(TelegramThumbPlan.STILL_SLOTS)
        val started = mutableListOf<String>()
        repeat(9) { index ->
            started += gate.offer("v$index", true).started.map { it.key }
        }
        repeat(6) { index ->
            started += gate.offer("n$index", false).started.map { it.key }
        }
        assertEquals(listOf("v0", "v1", "v2", "v3", "v4"), started)
        val next = gate.finish("v0", gate.generationOf("v0")).started.map { it.key }
        assertEquals(listOf("v5"), next)
        assertFalse(next.any { it.startsWith("n") })
    }

    @Test
    fun nearbyDownloadGivesItsSlotToAVisibleCell() {
        val gate = TelegramThumbPlan.Gate(slots = 1)
        val nearby = gate.offer("near", false).started.single()
        val change = gate.offer("visible", true)
        assertEquals(listOf("near"), change.stop)
        assertEquals("visible", change.started.single().key)
        assertEquals(0, gate.finish(nearby.key, nearby.generation).started.size)
        assertEquals(change.started.single().generation, gate.generationOf("visible"))
        gate.park("near", visible = false)
        val resumed = gate.finish("visible", change.started.single().generation).started.map { it.key }
        assertEquals(listOf("near"), resumed)
    }

    @Test
    fun leavingTheWindowCancelsAndAReturnUsesANewGeneration() {
        val gate = TelegramThumbPlan.Gate(slots = 2)
        val first = gate.offer("a", true).started.single()
        gate.offer("b", true)
        val left = gate.focus(visible = setOf("c"), nearby = emptySet())
        assertTrue(left.stop.containsAll(listOf("a", "b")))
        assertFalse(left.started.any { it.key == "a" })
        val again = gate.offer("a", true).started.single()
        assertNotEquals(first.generation, again.generation)
        assertEquals(0, gate.finish(first.key, first.generation).started.size)
        assertEquals(again.generation, gate.generationOf("a"))
    }

    @Test
    fun fastScrollKeepsOnlyTheNewWindow() {
        val gate = TelegramThumbPlan.Gate(slots = 5)
        listOf("a", "b", "c", "d", "e").forEach { gate.offer(it, true) }
        val change = gate.focus(visible = setOf("x", "y"), nearby = setOf("z"))
        assertEquals(setOf("a", "b", "c", "d", "e"), change.stop.toSet())
        assertTrue(change.started.isEmpty())
        val restarted = mutableListOf<String>()
        listOf("x", "y").forEach { restarted += gate.offer(it, true).started.map { started -> started.key } }
        restarted += gate.offer("z", false).started.map { it.key }
        assertEquals(listOf("x", "y", "z"), restarted)
    }

    @Test
    fun oneChatWindowIsOneMessageRequest() {
        val visible = (1..18).map { TelegramRef.mediaKey(-1005L, it.toLong()) }
        val nearby = (19..24).map { TelegramRef.mediaKey(-1005L, it.toLong()) }
        val keys = TelegramThumbPlan.ordered(visible, nearby)
        val batches = TelegramThumbPlan.batches(keys, TelegramRef::parseMediaKey)
        assertEquals(1, batches.size)
        assertEquals(24, batches.single().keys.size)
        assertEquals(visible + nearby, batches.single().keys)
        val overflow = (1..101).map { TelegramRef.mediaKey(-1005L, it.toLong()) }
        assertEquals(2, TelegramThumbPlan.batches(overflow, TelegramRef::parseMediaKey).size)
        val twoChats = listOf(TelegramRef.mediaKey(-1005L, 1L), TelegramRef.mediaKey(-1006L, 1L))
        assertEquals(2, TelegramThumbPlan.batches(twoChats, TelegramRef::parseMediaKey).size)
    }

    @Test
    fun sameSimulatedDelayUsesFewerReadsAndFinishesTheFirstScreenSooner() {
        val visible = 18
        val nearby = 6
        val previous = TelegramThumbPlan.simulate(
            visible,
            nearby,
            TelegramThumbPlan.Schedule(readParallel = 4, stillSlots = 2, keysPerRead = 1, visibleFirst = false),
            readDelay = 5,
            stillDelay = 10,
        )
        val current = TelegramThumbPlan.simulate(
            visible,
            nearby,
            TelegramThumbPlan.Schedule(
                readParallel = 1,
                stillSlots = TelegramThumbPlan.STILL_SLOTS,
                keysPerRead = TelegramThumbPlan.MESSAGE_BATCH,
                visibleFirst = true,
            ),
            readDelay = 5,
            stillDelay = 10,
        )
        assertEquals(visible + nearby, previous.readRequests)
        assertEquals(1, current.readRequests)
        assertEquals(95, previous.firstScreenTick)
        assertEquals(45, current.firstScreenTick)
        assertEquals(125, previous.windowTick)
        assertEquals(55, current.windowTick)
    }

    @Test
    fun cacheDropsTheOldestUnpinnedFileAndKeepsTheCap() {
        val entries = listOf(
            TelegramThumbPlan.Cached("old", 50, 1L),
            TelegramThumbPlan.Cached("mid", 50, 2L),
            TelegramThumbPlan.Cached("new", 40, 3L),
            TelegramThumbPlan.Cached("pinned", 40, 1L),
        )
        val victims = TelegramThumbPlan.victims(entries, maxBytes = 100, pinned = setOf("pinned"))
        assertEquals(listOf("old", "mid"), victims.map { it.name })
        assertFalse(victims.any { it.name == "pinned" || it.name == "new" })
        assertTrue(TelegramThumbPlan.victims(entries, maxBytes = 10_000, pinned = emptySet()).isEmpty())
    }

    @Test
    fun accountsDoNotShareADirectoryAndLogoutRemovesThem() {
        val cache = tempDir()
        val root = TelegramThumbs.root(cache)
        val first = TelegramThumbs.accountDir(root, "111")
        val second = TelegramThumbs.accountDir(root, "222")
        assertNotEquals(first.absolutePath, second.absolutePath)
        File(root, "legacy.jpg").writeBytes(byteArrayOf(1, 2, 3, 4))
        val session = TelegramThumbs.accountDir(root, "")
        File(session, "session.jpg").writeBytes(byteArrayOf(1, 2, 3, 4))
        TelegramThumbs.adoptLegacy(root, "111")
        assertTrue(File(first, "legacy.jpg").isFile)
        assertTrue(File(first, "session.jpg").isFile)
        assertFalse(File(second, "legacy.jpg").exists())
        File(second, "other.jpg").writeBytes(byteArrayOf(1, 2, 3, 4))
        TelegramThumbs.deleteAll(cache)
        assertFalse(root.exists())
    }

    @Test
    fun failuresRetryOnceAndAStaleGenerationDoesNotStartWork() {
        assertTrue(TelegramThumbPlan.shouldRetry(1))
        assertFalse(TelegramThumbPlan.shouldRetry(2))
        assertFalse(TelegramThumbPlan.shouldRetry(0))
        assertFalse(TelegramThumbPlan.canCancel(fileId = 5, playingFileId = 5))
        assertTrue(TelegramThumbPlan.canCancel(fileId = 5, playingFileId = 9))
        assertFalse(TelegramThumbPlan.canCancel(fileId = 0, playingFileId = 9))
        val gate = TelegramThumbPlan.Gate(slots = 1)
        val stale = gate.offer("cell", true).started.single()
        val replacement = gate.focus(visible = setOf("other"), nearby = emptySet())
        assertEquals(listOf("cell"), replacement.stop)
        assertEquals(0, gate.finish(stale.key, stale.generation).started.size)
        val current = gate.offer("other", true).started.single()
        assertEquals(current.generation, gate.generationOf("other"))
        assertNotEquals(stale.generation, gate.generationOf("cell"))
    }

    @Test
    fun scanIndexesLargestThumbAndRespectsStillMarker() {
        val root = tempDir()
        try {
            val mini = File(root, "_1005_7.jpg").apply { writeBytes(ByteArray(100)) }
            val still = File(root, "_1005_8.png").apply { writeBytes(ByteArray(4096)) }
            File(root, "_1005_8.still").writeBytes(byteArrayOf(1))
            File(root, "_1005_9.jpg.part").writeBytes(ByteArray(4096))
            val scanned = TelegramThumbs.scan(root)
            assertEquals(ThumbStage.MINI, scanned["_1005_7"]?.stage)
            assertEquals(still.absolutePath, scanned["_1005_8"]?.path)
            assertEquals(ThumbStage.STILL, scanned["_1005_8"]?.stage)
            assertNull(scanned["_1005_9"])
            assertNull(scanned["_1005_9.jpg"])
            assertTrue(mini.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rootMigrationMovesThumbnailsIntoDurableStorage() {
        val base = tempDir()
        val oldRoot = File(base, "cache/telegram-thumbs")
        val newRoot = File(base, "nobackup/telegram-thumbs")
        try {
            val file = File(oldRoot, "123/100_1.jpg").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(100) { it.toByte() })
            }
            TelegramThumbs.migrateRoot(oldRoot, newRoot)
            val moved = File(newRoot, "123/100_1.jpg")
            assertTrue(moved.isFile)
            assertFalse(file.exists())
            assertEquals(ThumbStage.MINI, TelegramThumbs.stage(File(newRoot, "123"), "100:1"))
        } finally {
            base.deleteRecursively()
        }
    }

    private fun tempDir(): File = java.nio.file.Files.createTempDirectory("tg-thumbs").toFile().apply {
        deleteOnExit()
    }
}
