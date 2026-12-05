package com.holyvideo.app.challenge

import com.holyvideo.app.plugin.PluginChallenge
import com.holyvideo.app.plugin.PluginHttpRequest
import com.holyvideo.app.plugin.PluginHttpResponse
import com.holyvideo.app.plugin.PluginWire
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChallengeCoordinatorTest {
    private val guarded = PluginChallenge("https://guarded.example", "https://guarded.example/list")

    @Test
    fun unchallengedTrafficNeverBuildsASessionWire() {
        val built = AtomicInteger(0)
        val coordinator = ChallengeCoordinator(sessionWire = { built.incrementAndGet(); okWire() })
        repeat(100) { assertNull(coordinator.wireFor("https://plain.example/list?page=$it")) }
        assertEquals(0, built.get())
        assertTrue(coordinator.tickets.value.isEmpty())
    }

    @Test
    fun callersOnOneOriginShareATicketAndPassTogether() = runBlocking {
        val session = SwitchWire()
        val coordinator = ChallengeCoordinator(sessionWire = { session })
        val one = async { coordinator.verify(guarded) }
        val two = async { coordinator.verify(guarded.copy(pageUrl = "https://guarded.example/v/1")) }
        val ticket = awaitTicket(coordinator)
        assertEquals(1, coordinator.tickets.value.size)
        assertEquals("https://guarded.example/list", ticket.pageUrl)

        session.challenge = true
        assertFalse(coordinator.confirm(ticket.id))
        assertNotNull(coordinator.ticket(ticket.id))

        session.challenge = false
        assertTrue(coordinator.confirm(ticket.id))
        assertTrue(one.await())
        assertTrue(two.await())
        assertTrue(coordinator.tickets.value.isEmpty())
        assertSame(session, coordinator.wireFor("https://guarded.example/list?page=2"))
        assertSame(session, coordinator.wireFor("https://guarded.example/v/3"))
        assertNull(coordinator.wireFor("https://plain.example/list"))
        assertEquals("https://guarded.example/list", session.lastUrl)
    }

    @Test
    fun cancellingTheTicketAnswersEveryWaiterWithFalse() = runBlocking {
        val coordinator = ChallengeCoordinator(sessionWire = { okWire() })
        val waiter = async { coordinator.verify(guarded) }
        val ticket = awaitTicket(coordinator)
        coordinator.cancel(ticket.id)
        assertFalse(waiter.await())
        assertNull(coordinator.wireFor("https://guarded.example/list"))
        assertFalse(coordinator.confirm(ticket.id))
    }

    @Test
    fun anUnansweredTicketTimesOutAndCloses() = runBlocking {
        val coordinator = ChallengeCoordinator(sessionWire = { okWire() }, waitMs = 150)
        assertFalse(coordinator.verify(guarded))
        assertTrue(coordinator.tickets.value.isEmpty())
        assertFalse(coordinator.remembers(guarded.origin))
    }

    @Test
    fun aCallerThatGoesAwayLeavesTheTicketForTheUser() = runBlocking {
        val coordinator = ChallengeCoordinator(sessionWire = { okWire() })
        val leaving = launch { coordinator.verify(guarded) }
        val ticket = awaitTicket(coordinator)
        leaving.cancel()
        leaving.join()
        assertNotNull(coordinator.ticket(ticket.id))
        assertTrue(coordinator.confirm(ticket.id))
        assertTrue(coordinator.remembers(guarded.origin))
    }

    @Test
    fun aConfirmWithoutASessionStackOrOnANetworkErrorDoesNotPass() = runBlocking {
        val none = ChallengeCoordinator(sessionWire = { null })
        val waiting = async { none.verify(guarded) }
        val ticket = awaitTicket(none)
        assertFalse(none.confirm(ticket.id))
        none.cancel(ticket.id)
        assertFalse(waiting.await())

        val broken = ChallengeCoordinator(sessionWire = { PluginWire { error("offline") } })
        val again = async { broken.verify(guarded) }
        val second = awaitTicket(broken)
        assertFalse(broken.confirm(second.id))
        assertNotNull(broken.ticket(second.id))
        broken.cancel(second.id)
        assertFalse(again.await())
    }

    @Test
    fun passedOriginsAreRememberedWithoutCookiesAndExpire() = runBlocking {
        val now = AtomicLong(1_000_000_000L)
        val book = MemoryBook()
        val first = ChallengeCoordinator(sessionWire = { okWire() }, book = book, clock = now::get)
        val waiter = async { first.verify(guarded) }
        assertTrue(first.confirm(awaitTicket(first).id))
        assertTrue(waiter.await())
        assertEquals(mapOf("https://guarded.example" to now.get()), book.saved)

        val restarted = ChallengeCoordinator(sessionWire = { okWire() }, book = book, clock = now::get)
        assertNotNull(restarted.wireFor("https://guarded.example/list"))

        now.addAndGet(ChallengeCoordinator.REMEMBER_MS + 1)
        val stale = ChallengeCoordinator(sessionWire = { okWire() }, book = book, clock = now::get)
        assertNull(stale.wireFor("https://guarded.example/list"))
    }

    @Test
    fun differentOriginsQueueTheirOwnTickets() = runBlocking {
        val coordinator = ChallengeCoordinator(sessionWire = { okWire() })
        val a = async { coordinator.verify(guarded) }
        val b = async { coordinator.verify(PluginChallenge("https://other.example", "https://other.example/")) }
        withTimeout(5_000) { while (coordinator.tickets.value.size < 2) delay(5) }
        val firstShown = coordinator.current()!!
        assertTrue(coordinator.confirm(firstShown.id))
        val next = coordinator.current()!!
        assertTrue(next.id != firstShown.id)
        coordinator.cancel(next.id)
        assertEquals(setOf(true, false), setOf(a.await(), b.await()))
    }

    private suspend fun awaitTicket(coordinator: ChallengeCoordinator): ChallengeTicket {
        return withTimeout(5_000) {
            while (coordinator.current() == null) delay(5)
            coordinator.current()!!
        }
    }

    private fun okWire() = PluginWire { request -> PluginHttpResponse(true, 200, request.url, emptyMap(), "ok".toByteArray()) }

    private class SwitchWire : PluginWire {
        @Volatile var challenge = false
        @Volatile var lastUrl = ""

        override fun exchange(request: PluginHttpRequest): PluginHttpResponse {
            lastUrl = request.url
            return if (challenge) {
                PluginHttpResponse(false, 403, request.url, mapOf("cf-mitigated" to "challenge"), ByteArray(0))
            } else {
                PluginHttpResponse(true, 200, request.url, emptyMap(), "ok".toByteArray())
            }
        }
    }

    private class MemoryBook : ChallengeOriginBook {
        var saved: Map<String, Long> = emptyMap()
        override fun load(): Map<String, Long> = saved
        override fun save(origins: Map<String, Long>) {
            saved = origins
        }
    }
}
