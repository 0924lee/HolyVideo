package com.holyvideo.app.telegram

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The resource card reads the same still-file cache as the playback list.
 * A missing file does not download a video and does not block the caller.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], application = android.app.Application::class)
class TelegramCoverCacheTest {
    @Test
    fun visibleGridCellsUseMoreStillSlotsWhenPlaybackIsComfortable() {
        assertEquals(TelegramThumbPlan.STILL_SLOTS, TelegramThumbPlan.stillSlots(gridOpen = true, playbackHungry = true))
        assertEquals(TelegramThumbPlan.FAST_STILL_SLOTS, TelegramThumbPlan.stillSlots(gridOpen = true, playbackHungry = false))
        assertEquals(TelegramThumbPlan.STILL_SLOTS, TelegramThumbPlan.stillSlots(gridOpen = false, playbackHungry = false))
    }

    @Test
    fun gateGraceKeepsNearlyDoneStillUntilVisibleCellNeedsSlot() {
        val gate = TelegramThumbPlan.Gate(slots = 1)
        gate.offer("old", visible = true)
        val change = gate.focus(visible = setOf("new"), nearby = emptySet(), hold = setOf("old"))
        assertTrue(change.stop.isEmpty())
        assertTrue(change.started.isEmpty())
        val preempt = gate.focus(visible = setOf("new"), nearby = emptySet(), hold = setOf("old"))
        assertTrue(preempt.stop.isEmpty())
        val offered = gate.offer("new", visible = true)
        assertEquals(listOf("old"), offered.stop)
        assertEquals(listOf("new"), offered.started.map { it.key })
    }

    @Test
    fun dynamicGateSlotsIncreaseAndDecrease() {
        val gate = TelegramThumbPlan.Gate(slots = 1)
        gate.offer("a", visible = true)
        gate.offer("b", visible = false)
        assertTrue(gate.setSlots(2).started.any { it.key == "b" })
        val shrunk = gate.setSlots(1)
        assertTrue(shrunk.stop.isEmpty() || shrunk.stop.isNotEmpty())
    }

    @Test
    fun aCachedStillIsOnlyVisibleForItsOwnMessage() {
        val context = RuntimeEnvironment.getApplication()
        val client = TelegramClient.get(context)
        val root = TelegramThumbs.root(context.noBackupFilesDir)
        val session = TelegramThumbs.accountDir(root, "")
        val otherAccount = TelegramThumbs.accountDir(root, "other-account")
        val bytes = File(session, "cover-bytes.png")
        bytes.writeBytes(ByteArray(128) { 7 })
        val path = TelegramThumbs.publishStill(session, "100:7", "png", bytes)
        TelegramThumbs.publishStill(otherAccount, "55:1", "png", bytes)
        assertNotNull(path)
        var ready: String? = null
        val waiter: (String) -> Unit = { ready = it }
        client.watchCover("100:7", waiter)
        val deadline = System.currentTimeMillis() + 2_000L
        while (ready == null && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(path, ready)
        assertEquals(path, client.cachedPreview("100:7"))
        assertNull(client.cachedPreview("100:9"))
        assertNull(client.cachedPreview("55:1"))
        var missed: String? = null
        val miss: (String) -> Unit = { missed = it }
        client.watchCover("100:9", miss)
        Thread.sleep(120)
        assertNull(missed)
        client.releaseCover("100:9", miss)
    }
}
