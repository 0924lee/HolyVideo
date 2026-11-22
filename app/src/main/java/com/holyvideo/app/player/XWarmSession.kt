package com.holyvideo.app.player

/**
 * One muted prepare slot for the next X http(s) item.
 *
 * The visible player stays on GSY's release-then-prepare path. This session only
 * decides whether a separate warm engine may prepare the next URL. Telegram
 * streams and any non-http URL never enter the slot. Turning the session off
 * leaves every neighbor on the existing byte prefetcher.
 */
internal interface XWarmEngine {
    /** @return false when the engine could not start, so the caller keeps the byte prefetch */
    fun prepare(target: NeighborTarget): Boolean

    fun stop()

    fun release()
}

internal class XWarmSession(
    private val engine: XWarmEngine,
) {
    var enabled: Boolean = true
        private set

    private var slotUrl: String? = null

    fun setEnabled(on: Boolean) {
        if (enabled == on) return
        enabled = on
        if (!on) {
            slotUrl = null
            engine.stop()
        }
    }

    fun slot(): String? = slotUrl

    /**
     * When warming is on and [currentIsHttp] is true, the first ahead http(s)
     * target is taken by the warm engine and removed from the returned list.
     * Everything else, including the previous item, stays with the byte prefetcher.
     */
    fun offer(currentIsHttp: Boolean, targets: List<NeighborTarget>): List<NeighborTarget> {
        if (!enabled || !currentIsHttp) return targets
        val warm = targets.firstOrNull { it.ahead && isPublicHttp(it.url) } ?: run {
            if (slotUrl != null) {
                slotUrl = null
                engine.stop()
            }
            return targets
        }
        if (slotUrl == warm.url) {
            return targets.filterNot { it.ahead && it.url == warm.url }
        }
        engine.stop()
        val started = engine.prepare(warm)
        if (!started) {
            slotUrl = null
            return targets
        }
        slotUrl = warm.url
        return targets.filterNot { it.ahead && it.url == warm.url }
    }

    /** Drops the slot so a late swipe cannot treat it as current. @return true when a slot was cleared */
    fun cancel(): Boolean {
        val had = slotUrl != null
        slotUrl = null
        engine.stop()
        return had
    }

    /**
     * True only when [url] is the warmed http(s) item. The warm engine is always
     * stopped, including on a hit, so it cannot stay audible while the visible
     * player starts.
     */
    fun claim(url: String): Boolean {
        val hit = enabled && slotUrl != null && slotUrl == url && isPublicHttp(url)
        slotUrl = null
        engine.stop()
        return hit
    }

    /** Background, lock screen, or leaving the page. The slot cannot be claimed afterwards. */
    fun quiesce() {
        slotUrl = null
        engine.stop()
    }

    fun release() {
        slotUrl = null
        engine.release()
    }

    companion object {
        fun isPublicHttp(url: String): Boolean {
            val scheme = when {
                url.startsWith("https://") -> "https://"
                url.startsWith("http://") -> "http://"
                else -> return false
            }
            val rest = url.substring(scheme.length)
            val host = rest.substringBefore('/')
            if (host.isEmpty() || '@' in host) return false
            return true
        }
    }
}
