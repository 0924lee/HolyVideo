package com.holyvideo.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XWarmSessionTest {
    @Test
    fun nextHttpItemIsWarmedAndPreviousStaysOnBytePrefetch() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        val next = ahead("https://cdn.example/next.mp4")
        val previous = behind("https://cdn.example/prev.mp4")
        val rest = session.offer(currentIsHttp = true, targets = listOf(next, previous))
        assertEquals(listOf(previous), rest)
        assertEquals(next.url, session.slot())
        assertEquals(listOf("stop", "prepare:${next.url}"), engine.calls)
    }

    @Test
    fun sameNextUrlReusesTheSlotWithoutPreparingAgain() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        val next = ahead("https://cdn.example/next.mp4")
        session.offer(true, listOf(next))
        val rest = session.offer(true, listOf(next))
        assertTrue(rest.isEmpty())
        assertEquals(next.url, session.slot())
        assertEquals(listOf("stop", "prepare:${next.url}"), engine.calls)
    }

    @Test
    fun claimHitsOnlyTheWarmedUrlAndStopsTheEngine() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        val next = ahead("https://cdn.example/next.mp4")
        session.offer(true, listOf(next))
        assertTrue(session.claim(next.url))
        assertNull(session.slot())
        assertEquals("stop", engine.calls.last())
    }

    @Test
    fun claimOfAnotherUrlIsAMissAndDropsTheSlot() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        session.offer(true, listOf(ahead("https://cdn.example/next.mp4")))
        assertFalse(session.claim("https://cdn.example/other.mp4"))
        assertNull(session.slot())
        assertFalse(session.claim("holyvideo-tg://4"))
    }

    @Test
    fun fastSwipeCancelsTheStaleWarmBeforeTheNextOne() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        val first = ahead("https://cdn.example/a.mp4")
        val second = ahead("https://cdn.example/b.mp4")
        session.offer(true, listOf(first))
        assertTrue(session.cancel())
        assertNull(session.slot())
        assertFalse(session.claim(first.url))
        session.offer(true, listOf(second))
        assertEquals(second.url, session.slot())
        assertTrue(session.claim(second.url))
        assertFalse(session.claim(first.url))
    }

    @Test
    fun replacingTheNextUrlLeavesOnlyOneSlot() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        val first = ahead("https://cdn.example/a.mp4")
        val second = ahead("https://cdn.example/b.mp4")
        session.offer(true, listOf(first))
        session.offer(true, listOf(second))
        assertEquals(second.url, session.slot())
        assertFalse(session.claim(first.url))
        assertEquals(1, engine.calls.count { it == "prepare:${second.url}" })
    }

    @Test
    fun telegramCurrentDoesNotEnterThePool() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        val next = ahead("https://cdn.example/next.mp4")
        val rest = session.offer(currentIsHttp = false, targets = listOf(next))
        assertEquals(listOf(next), rest)
        assertNull(session.slot())
        assertTrue(engine.calls.isEmpty())
    }

    @Test
    fun telegramUrlIsNeverWarmed() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        val telegram = ahead("holyvideo-tg://12")
        val rest = session.offer(true, listOf(telegram))
        assertEquals(listOf(telegram), rest)
        assertNull(session.slot())
        assertTrue(engine.calls.isEmpty())
        assertFalse(XWarmSession.isPublicHttp(telegram.url))
        assertFalse(XWarmSession.isPublicHttp("https://user:pass@cdn.example/a.mp4"))
        assertFalse(session.claim(telegram.url))
    }

    @Test
    fun disabledSessionKeepsBytePrefetchAndClaimMisses() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        session.setEnabled(false)
        val next = ahead("https://cdn.example/next.mp4")
        assertEquals(listOf(next), session.offer(true, listOf(next)))
        assertNull(session.slot())
        assertFalse(session.claim(next.url))
        assertTrue(engine.calls.none { it.startsWith("prepare:") })
    }

    @Test
    fun failedPrepareFallsBackToBytePrefetch() {
        val engine = FakeEngine()
        engine.accept = false
        val session = XWarmSession(engine)
        val next = ahead("https://cdn.example/next.mp4")
        assertEquals(listOf(next), session.offer(true, listOf(next)))
        assertNull(session.slot())
    }

    @Test
    fun backgroundAndReleaseDropTheSlot() {
        val engine = FakeEngine()
        val session = XWarmSession(engine)
        val next = ahead("https://cdn.example/next.mp4")
        session.offer(true, listOf(next))
        session.quiesce()
        assertNull(session.slot())
        assertFalse(session.claim(next.url))
        session.offer(true, listOf(next))
        session.release()
        assertTrue(engine.calls.contains("release"))
        assertNull(session.slot())
        assertFalse(session.claim(next.url))
    }

    private fun ahead(url: String) = NeighborTarget(url, bitRate = 8_000_000, ahead = true)

    private fun behind(url: String) = NeighborTarget(url, bitRate = 8_000_000, ahead = false)

    private class FakeEngine : XWarmEngine {
        val calls = mutableListOf<String>()
        var accept = true

        override fun prepare(target: NeighborTarget): Boolean {
            calls += "prepare:${target.url}"
            return accept
        }

        override fun stop() {
            calls += "stop"
        }

        override fun release() {
            calls += "release"
        }
    }
}
