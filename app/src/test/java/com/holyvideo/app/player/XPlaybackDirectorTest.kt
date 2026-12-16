package com.holyvideo.app.player

import com.holyvideo.app.pikpak.PikPakPlayback
import com.holyvideo.app.telegram.TelegramPlayback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XPlaybackDirectorTest {
    @Test
    fun preparedSlotIsPromotedWithoutPreparingAgain() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val url = "https://cdn.example/next.mp4"
        assertEquals(XOffer.PREPARE, director.offer(currentIsHttp = true, nextUrl = url))
        director.onPrepared(director.slotFor(url), director.generationFor(url))
        val prepares = engine.prepares
        val claim = director.claim(url, play = true, volume = 1f)
        assertTrue(claim is XClaim.Promote)
        val promoted = claim as XClaim.Promote
        assertTrue(promoted.ready)
        assertEquals(prepares, engine.prepares)
        assertEquals(1, engine.promotes)
        assertEquals(1, director.audibleCount())
        assertEquals(0, engine.audibleCountExcept(promoted.slot))
    }

    @Test
    fun promotingWhileStillPreparingDoesNotPrepareAgain() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val url = "https://cdn.example/next.mp4"
        director.offer(true, url)
        val prepares = engine.prepares
        val claim = director.claim(url, play = true, volume = 1f) as XClaim.Promote
        assertFalse(claim.ready)
        assertEquals(prepares, engine.prepares)
        assertEquals(1, engine.promotes)
    }

    @Test
    fun wrongUrlFallsBackAndIsNotAudible() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        director.offer(true, "https://cdn.example/next.mp4")
        val claim = director.claim("https://cdn.example/other.mp4", play = true, volume = 1f)
        assertTrue(claim is XClaim.Fallback)
        assertEquals("no-slot", (claim as XClaim.Fallback).reason)
        assertEquals(0, engine.promotes)
        assertEquals(0, director.audibleCount())
        assertEquals(0, engine.audibleCount())
    }

    @Test
    fun fastSwipeDropsTheStaleSlotBeforeTheNewOneIsPromoted() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val first = "https://cdn.example/a.mp4"
        val second = "https://cdn.example/b.mp4"
        director.offer(true, first)
        val stale = director.generationFor(first)
        val staleSlot = director.slotFor(first)
        assertEquals(XOffer.PREPARE, director.offer(true, second))
        director.onPrepared(staleSlot, stale)
        val missed = director.claim(first, play = true, volume = 1f)
        assertTrue(missed is XClaim.Fallback)
        assertEquals(0, engine.promotes)
        director.offer(true, second)
        val claim = director.claim(second, play = true, volume = 1f)
        assertTrue(claim is XClaim.Promote)
        assertEquals(second, engine.urlOf((claim as XClaim.Promote).slot))
        assertEquals(0, director.audibleCount() - 1)
    }

    @Test
    fun onlyTheVisibleSlotIsAudible() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val current = "https://cdn.example/current.mp4"
        val next = "https://cdn.example/next.mp4"
        director.offer(true, current)
        director.claim(current, play = true, volume = 1f)
        assertEquals(XOffer.PREPARE, director.offer(true, next))
        assertEquals(1, director.audibleCount())
        assertEquals(1, engine.audibleCount())
        val warm = director.slotFor(next)
        assertFalse(engine.isAudible(warm))
    }

    @Test
    fun aThirdUrlReplacesTheWarmSlotOnly() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val current = "https://cdn.example/current.mp4"
        director.offer(true, current)
        director.claim(current, play = true, volume = 1f)
        director.offer(true, "https://cdn.example/next.mp4")
        director.offer(true, "https://cdn.example/later.mp4")
        assertEquals(-1, director.slotFor("https://cdn.example/next.mp4"))
        assertTrue(director.slotFor("https://cdn.example/later.mp4") >= 0)
        assertTrue(director.slotFor(current) >= 0)
        assertEquals(1, director.audibleCount())
    }

    @Test
    fun telegramStreamsEnterTheWarmPoolLikeOtherMedia() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val url = TelegramPlayback.streamUrl(12)
        assertTrue(XPlaybackDirector.isWarmMedia(url))
        assertEquals(XOffer.PREPARE, director.offer(true, url))
        val claim = director.claim(url, play = true, volume = 1f)
        assertTrue(claim is XClaim.Promote)
        assertEquals(1, engine.promotes)
        assertEquals(0, engine.audibleCountExcept((claim as XClaim.Promote).slot))
        assertFalse(XPlaybackDirector.isPublicHttp(url))
        assertFalse(XPlaybackDirector.isPublicHttp("https://user:pass@cdn.example/a.mp4"))
    }

    @Test
    fun disabledAndRejectedClaimsFallBack() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        director.setEnabled(false)
        assertEquals(XOffer.SKIP, director.offer(true, "https://cdn.example/a.mp4"))
        assertTrue(director.claim("https://cdn.example/a.mp4", true, 1f) is XClaim.Fallback)
        director.setEnabled(true)
        engine.rejectPromote = true
        director.offer(true, "https://cdn.example/a.mp4")
        val rejected = director.claim("https://cdn.example/a.mp4", true, 1f)
        assertTrue(rejected is XClaim.Fallback)
        assertEquals("rejected", (rejected as XClaim.Fallback).reason)
        assertEquals(0, director.audibleCount())
        assertEquals(0, engine.promotes)
    }

    @Test
    fun quiesceClearsAudioAndKeepsThePreparedPlayer() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val url = "https://cdn.example/next.mp4"
        director.offer(true, url)
        director.onPrepared(director.slotFor(url), director.generationFor(url))
        director.claim(url, play = true, volume = 1f)
        director.quiesce()
        assertEquals(0, director.audibleCount())
        assertEquals(0, engine.audibleCount())
        assertTrue(director.ready(url))
        assertTrue(director.restoreVisible(play = true, volume = 1f))
        assertEquals(1, director.audibleCount())
        assertEquals(1, engine.prepares)
    }

    @Test
    fun leavingTheVisibleSlotDoesNotPromoteAStoppedPlayer() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val url = "https://cdn.example/current.mp4"
        director.offer(true, url)
        val claim = director.claim(url, play = true, volume = 1f) as XClaim.Promote
        director.onSlotStopped(claim.slot)
        val again = director.claim(url, play = true, volume = 1f)
        assertTrue(again is XClaim.Fallback)
        assertEquals(1, engine.promotes)
    }

    @Test
    fun mutedPlaybackIsNotAudible() {
        val engine = FakeEngine()
        val director = XPlaybackDirector(engine)
        val url = "https://cdn.example/next.mp4"
        director.offer(true, url)
        director.claim(url, play = true, volume = 0f)
        assertEquals(0, director.audibleCount())
        assertEquals(1, engine.promotes)
    }

    @Test
    fun pikPakWarmSlotsPromoteWithoutDroppingNeighbors() {
        val engine = FakeEngine(3)
        val director = XPlaybackDirector(engine, slotCount = 3)
        val first = PikPakPlayback.streamUrl("AAA", "file-a", null)
        val second = PikPakPlayback.streamUrl("BBB", "file-b", "m720")
        val third = PikPakPlayback.streamUrl("CCC", "file-c", "m720")
        assertEquals(XOffer.PREPARE, director.offerUrl(first))
        director.onPrepared(director.slotFor(first), director.generationFor(first))
        assertTrue(director.claim(first, play = true, volume = 1f) is XClaim.Promote)
        assertEquals(XOffer.PREPARE, director.offerUrl(second))
        assertEquals(XOffer.PREPARE, director.offerUrl(third))
        director.onPrepared(director.slotFor(second), director.generationFor(second))
        director.onPrepared(director.slotFor(third), director.generationFor(third))
        val prepares = engine.prepares
        assertTrue(director.claim(second, play = true, volume = 1f, keepUrls = setOf(first, third)) is XClaim.Promote)
        assertEquals(prepares, engine.prepares)
        assertTrue(director.ready(first))
        assertTrue(director.ready(third))
        assertEquals(1, director.audibleCount())
    }

    private class FakeEngine(private val slotCount: Int = XPlaybackDirector.SLOT_COUNT) : XEngine {
        private class PlayerSlot {
            var url: String? = null
            var generation: Int = -1
            var mediaReady: Boolean = false
            var audible: Boolean = false
            var prepares: Int = 0
        }

        private val slots = Array(slotCount) { PlayerSlot() }
        var prepares: Int = 0
        var promotes: Int = 0
        var rejectPromote: Boolean = false

        override fun prepare(slot: Int, url: String, generation: Int): Boolean {
            if (!XPlaybackDirector.isWarmMedia(url)) return false
            val item = slots[slot]
            item.url = url
            item.generation = generation
            item.mediaReady = true
            item.audible = false
            item.prepares += 1
            prepares += 1
            return true
        }

        override fun promote(slot: Int, generation: Int, play: Boolean, volume: Float): Boolean {
            val item = slots[slot]
            if (rejectPromote) return false
            if (!XPromotion.allow(SlotRecord(item.url, item.generation, item.mediaReady), generation)) return false
            item.audible = play && volume > 0f
            promotes += 1
            return true
        }

        override fun silence(slot: Int) {
            slots[slot].audible = false
        }

        override fun hold(slot: Int, hold: Boolean) = Unit

        override fun stop(slot: Int) {
            val item = slots[slot]
            item.url = null
            item.generation = -1
            item.mediaReady = false
            item.audible = false
        }

        override fun release() {
            slots.forEachIndexed { index, _ -> stop(index) }
        }

        fun audibleCount(): Int = slots.count { it.audible }

        fun audibleCountExcept(slot: Int): Int = slots.filterIndexed { index, item -> index != slot && item.audible }.size

        fun isAudible(slot: Int): Boolean = slots[slot].audible

        fun urlOf(slot: Int): String? = slots[slot].url
    }
}
