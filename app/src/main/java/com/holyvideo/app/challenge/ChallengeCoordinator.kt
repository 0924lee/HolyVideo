package com.holyvideo.app.challenge

import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.plugin.PluginChallenge
import com.holyvideo.app.plugin.PluginChallengeGate
import com.holyvideo.app.plugin.PluginChallengeSniffer
import com.holyvideo.app.plugin.PluginHttpRequest
import com.holyvideo.app.plugin.PluginWire
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One site check waiting for the user. Requests to the same origin share it. */
class ChallengeTicket internal constructor(
    val id: Long,
    val challenge: PluginChallenge,
    internal val openedAt: Long,
) {
    internal val result = CompletableDeferred<Boolean>()
    val origin: String get() = challenge.origin
    val pageUrl: String get() = challenge.pageUrl
}

/** Origins whose check was passed, by time. Only host names are kept, never cookies. */
interface ChallengeOriginBook {
    fun load(): Map<String, Long>
    fun save(origins: Map<String, Long>)

    object None : ChallengeOriginBook {
        override fun load(): Map<String, Long> = emptyMap()
        override fun save(origins: Map<String, Long>) = Unit
    }
}

/**
 * Plugin side of the human-check shell.
 *
 * A challenged request opens a ticket that the UI shows as the site's own page. Once the
 * user passes it, the origin is remembered and its later plugin requests use [sessionWire],
 * the same network stack that passed the check. Origins that were never challenged are not
 * touched. Waiting is bounded by [waitMs]; a caller that is cancelled leaves the ticket open
 * for the user, and other callers keep waiting on it.
 */
class ChallengeCoordinator(
    private val sessionWire: (String) -> PluginWire?,
    private val book: ChallengeOriginBook = ChallengeOriginBook.None,
    private val clock: () -> Long = System::currentTimeMillis,
    private val waitMs: Long = WAIT_MS,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : PluginChallengeGate {
    private val ids = AtomicLong(0)
    private val gate = Any()
    private val _tickets = MutableStateFlow<List<ChallengeTicket>>(emptyList())
    val tickets: StateFlow<List<ChallengeTicket>> = _tickets.asStateFlow()

    private val passed: ConcurrentHashMap<String, Long> by lazy {
        val now = clock()
        ConcurrentHashMap(book.load().filterValues { now - it in 0 until REMEMBER_MS })
    }

    override fun wireFor(url: String): PluginWire? {
        if (passed.isEmpty()) return null
        val origin = CmsUrls.origin(url)
        if (!passed.containsKey(origin)) return null
        return sessionWire(origin)
    }

    fun remembers(origin: String): Boolean = passed.containsKey(origin)

    override suspend fun verify(challenge: PluginChallenge): Boolean {
        val ticket = open(challenge)
        val left = waitMs - (clock() - ticket.openedAt)
        val answer = if (left <= 0) null else withTimeoutOrNull(left) { ticket.result.await() }
        if (answer == null) {
            finish(ticket, false)
            return ticket.result.await()
        }
        return answer
    }

    fun current(): ChallengeTicket? = _tickets.value.firstOrNull()

    fun ticket(id: Long): ChallengeTicket? = _tickets.value.firstOrNull { it.id == id }

    /** The user gave up, or the page closed. Waiting calls fail with a readable message. */
    fun cancel(id: Long) {
        ticket(id)?.let { finish(it, false) }
    }

    /**
     * Asks the same stack for the challenged page. The ticket is closed as passed only when
     * that answer is no longer a check, so a mistaken tap or an early page finish changes nothing.
     */
    suspend fun confirm(id: Long): Boolean {
        val ticket = ticket(id) ?: return false
        val wire = sessionWire(ticket.origin) ?: return false
        val clear = withContext(io) {
            try {
                val response = wire.exchange(
                    PluginHttpRequest(ticket.pageUrl, "GET", emptyMap(), ByteArray(0), PROBE_TIMEOUT_MS),
                )
                response.status > 0 &&
                    !PluginChallengeSniffer.challenged(response.status, response.headers, response.body)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
        if (clear) finish(ticket, true)
        return clear
    }

    private fun open(challenge: PluginChallenge): ChallengeTicket {
        synchronized(gate) {
            _tickets.value.firstOrNull { it.origin == challenge.origin }?.let { return it }
            val ticket = ChallengeTicket(ids.incrementAndGet(), challenge, clock())
            _tickets.update { it + ticket }
            return ticket
        }
    }

    private fun finish(ticket: ChallengeTicket, ok: Boolean) {
        synchronized(gate) {
            if (ticket.result.isCompleted) return
            if (ok) {
                passed[ticket.origin] = clock()
                runCatching { book.save(HashMap(passed)) }
            }
            _tickets.update { list -> list.filterNot { it.id == ticket.id } }
            ticket.result.complete(ok)
        }
    }

    companion object {
        const val WAIT_MS = 5L * 60L * 1000L
        const val PROBE_TIMEOUT_MS = 15_000
        const val REMEMBER_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
