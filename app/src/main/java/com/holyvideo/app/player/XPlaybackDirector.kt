package com.holyvideo.app.player

/**
 * At most two X http(s) players: the one on screen, and the next one being prepared.
 * [XEngine.promote] must keep the same player and the same media. A miss is a
 * fallback, not a reused player.
 */
internal interface XEngine {
    fun prepare(slot: Int, url: String, generation: Int): Boolean

    /** Continue the player that [prepare] already started. Must not prepare again. */
    fun promote(slot: Int, generation: Int, play: Boolean, volume: Float): Boolean

    fun silence(slot: Int)

    fun hold(slot: Int, hold: Boolean)

    fun stop(slot: Int)

    fun release()
}

internal enum class XOffer {
    PREPARE,
    ALREADY,
    SKIP,
}

internal sealed class XClaim {
    data class Promote(
        val slot: Int,
        val generation: Int,
        val ready: Boolean,
    ) : XClaim()

    data class Fallback(val reason: String) : XClaim()
}

internal data class SlotRecord(
    val url: String?,
    val generation: Int,
    val mediaReady: Boolean,
)

internal object XPromotion {
    fun allow(record: SlotRecord, requestedGeneration: Int): Boolean {
        val url = record.url ?: return false
        return record.mediaReady &&
            record.generation > 0 &&
            record.generation == requestedGeneration &&
            XPlaybackDirector.isPublicHttp(url)
    }
}

internal class XPlaybackDirector(
    private val engine: XEngine,
    slotCount: Int = SLOT_COUNT,
) {
    var enabled: Boolean = true
        private set

    private val slots = Array(slotCount.coerceAtLeast(1)) { Slot(it) }

    fun setEnabled(on: Boolean) {
        if (enabled == on) return
        enabled = on
        if (!on) stopAll()
    }

    fun audibleCount(): Int = slots.count { it.audible }

    fun slotFor(url: String): Int = slots.indexOfFirst { it.url == url && it.phase != Phase.EMPTY }

    fun generationFor(url: String): Int = slots.firstOrNull { it.url == url && it.phase != Phase.EMPTY }?.generation ?: 0

    fun ready(url: String): Boolean = slots.any { it.url == url && it.ready && it.phase != Phase.EMPTY }

    /**
     * Takes the next http(s) URL into the one warm slot when the current clip is
     * http(s). The visible slot is left alone. [XOffer.SKIP] means the byte
     * prefetcher still owns that URL.
     */
    fun offer(currentIsHttp: Boolean, nextUrl: String?): XOffer {
        if (!enabled || !currentIsHttp || nextUrl == null || !isPublicHttp(nextUrl)) return XOffer.SKIP
        val existing = slots.firstOrNull { it.url == nextUrl && it.phase != Phase.EMPTY && it.phase != Phase.VISIBLE }
        if (existing != null) return XOffer.ALREADY
        val free = slots.firstOrNull { it.phase != Phase.VISIBLE } ?: return XOffer.SKIP
        if (free.url != null) engine.stop(free.id)
        free.generation += 1
        free.url = nextUrl
        free.phase = Phase.PREPARING
        free.ready = false
        free.audible = false
        engine.hold(free.id, false)
        val started = engine.prepare(free.id, nextUrl, free.generation)
        if (!started) {
            clear(free)
            return XOffer.SKIP
        }
        return XOffer.PREPARE
    }

    fun onPrepared(slot: Int, generation: Int) {
        val item = slots.getOrNull(slot) ?: return
        if (item.generation != generation || item.phase == Phase.EMPTY) return
        item.ready = true
        if (item.phase == Phase.PREPARING) item.phase = Phase.PREPARED
    }

    fun onFailed(slot: Int, generation: Int) {
        val item = slots.getOrNull(slot) ?: return
        if (item.generation != generation || item.phase == Phase.VISIBLE) return
        engine.stop(item.id)
        clear(item)
    }

    /**
     * Hands the already prepared player for [url] to the screen.
     * Any other slot is stopped first so only this one can be audible.
     */
    fun claim(url: String, play: Boolean, volume: Float): XClaim {
        if (!enabled) {
            stopAll()
            return XClaim.Fallback("disabled")
        }
        if (!isPublicHttp(url)) {
            stopAll()
            return XClaim.Fallback("not-http")
        }
        val slot = slots.firstOrNull { it.url == url && it.phase != Phase.EMPTY }
        if (slot == null) {
            stopAll()
            return XClaim.Fallback("no-slot")
        }
        slots.filter { it !== slot && it.phase != Phase.EMPTY }.forEach { other ->
            other.audible = false
            engine.stop(other.id)
            clear(other)
        }
        val ready = slot.ready
        val promoted = engine.promote(slot.id, slot.generation, play, volume)
        if (!promoted) {
            engine.stop(slot.id)
            clear(slot)
            return XClaim.Fallback("rejected")
        }
        slot.phase = Phase.VISIBLE
        slot.audible = play && volume > 0f
        return XClaim.Promote(slot.id, slot.generation, ready)
    }

    fun silenceAll() {
        slots.forEach {
            it.audible = false
            if (it.phase != Phase.EMPTY) engine.silence(it.id)
        }
    }

    fun holdWarm(hold: Boolean) {
        slots.forEach {
            if (it.phase != Phase.VISIBLE && it.phase != Phase.EMPTY) engine.hold(it.id, hold)
        }
    }

    /** Drops prepared-but-not-visible slots. The visible player stays. */
    fun cancelWarm(): Boolean {
        var dropped = false
        slots.forEach {
            if (it.phase != Phase.VISIBLE && it.phase != Phase.EMPTY) {
                engine.stop(it.id)
                clear(it)
                dropped = true
            }
        }
        return dropped
    }

    fun onSlotStopped(slot: Int) {
        val item = slots.getOrNull(slot) ?: return
        engine.stop(item.id)
        clear(item)
    }

    fun stopAll() {
        slots.forEach {
            if (it.phase != Phase.EMPTY) engine.stop(it.id)
            clear(it)
        }
    }

    fun quiesce() {
        slots.forEach { it.audible = false }
        slots.forEach { if (it.phase != Phase.EMPTY) engine.silence(it.id) }
        holdWarm(true)
    }

    fun visible(): XClaim.Promote? {
        val slot = slots.firstOrNull { it.phase == Phase.VISIBLE } ?: return null
        return XClaim.Promote(slot.id, slot.generation, slot.ready)
    }

    fun restoreVisible(play: Boolean, volume: Float): Boolean {
        val slot = slots.firstOrNull { it.phase == Phase.VISIBLE } ?: return false
        val ok = engine.promote(slot.id, slot.generation, play, volume)
        slot.audible = ok && play && volume > 0f
        if (ok) holdWarm(false)
        return ok
    }

    fun release() {
        stopAll()
        engine.release()
    }

    private fun clear(slot: Slot) {
        slot.url = null
        slot.phase = Phase.EMPTY
        slot.ready = false
        slot.audible = false
    }

    private class Slot(val id: Int) {
        var url: String? = null
        var generation: Int = 0
        var phase: Phase = Phase.EMPTY
        var ready: Boolean = false
        var audible: Boolean = false
    }

    private enum class Phase {
        EMPTY,
        PREPARING,
        PREPARED,
        VISIBLE,
    }

    companion object {
        const val SLOT_COUNT = 2

        fun isPublicHttp(url: String): Boolean {
            val scheme = when {
                url.startsWith("https://") -> "https://"
                url.startsWith("http://") -> "http://"
                else -> return false
            }
            val host = url.substring(scheme.length).substringBefore('/')
            if (host.isEmpty() || '@' in host) return false
            return true
        }
    }
}
