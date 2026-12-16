package com.holyvideo.app.player

import java.io.InterruptedIOException
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Decides when an HTTP neighbor prefetch may start. The current HTTP clip
 * contributes nothing until it is effectively playing. A newer clip, quality,
 * or exit invalidates the previous decision so a late callback cannot start it.
 */
internal data class NeighborTarget(
    val url: String,
    val bitRate: Int,
    val ahead: Boolean,
)

internal class HttpNeighborPrefetch(
    private val start: (List<NeighborTarget>) -> Unit,
    private val cancelFetch: () -> Unit,
) {
    private var clipKey: String = ""
    private var playbackUrl: String = ""
    private var targets: List<NeighborTarget> = emptyList()
    private var enabled: Boolean = false
    private var fired: Boolean = false
    private var suspended: Boolean = false

    fun prepare(
        clipKey: String,
        httpClip: Boolean,
        playbackUrl: String,
        neighbors: List<NeighborTarget>,
        prefetch: Boolean,
    ) {
        if (!httpClip) {
            val changed = arm(clipKey, "", neighbors, prefetch)
            if (changed) cancelFetch()
            if (prefetch) {
                val http = httpOnly(neighbors)
                if (http.isNotEmpty()) {
                    val ready = take(clipKey)
                    if (ready != null) start(ready)
                }
            }
            return
        }
        if (arm(clipKey, playbackUrl, neighbors, prefetch)) cancelFetch()
    }

    /** @return true when the armed request changed and any in-flight prefetch was cancelled */
    fun retarget(
        clipKey: String,
        playbackUrl: String,
        neighbors: List<NeighborTarget>,
        prefetch: Boolean,
    ): Boolean {
        val changed = arm(clipKey, playbackUrl, neighbors, prefetch)
        if (changed) cancelFetch()
        return changed
    }

    /**
     * Starts the armed neighbor prefetch once. [clipKey] comes from the player's
     * playback-state callback. That state is not a rendered video frame.
     */
    fun onEffectivePlaying(clipKey: String) {
        val ready = take(clipKey) ?: return
        start(ready)
    }

    fun onPrefetchToggled(
        enabled: Boolean,
        clipKey: String,
        httpClip: Boolean,
        playbackUrl: String,
        neighbors: List<NeighborTarget>,
        stillPlaying: Boolean,
    ) {
        if (!httpClip) {
            if (!enabled) cancelFetch()
            return
        }
        val changed = arm(clipKey, playbackUrl, neighbors, enabled)
        if (!enabled || changed) cancelFetch()
        if (enabled && stillPlaying) onEffectivePlaying(clipKey)
    }

    fun onUserPause() = Unit

    fun onFailed(clipKey: String) {
        if (clipKey.isEmpty() || clipKey != this.clipKey || !enabled) return
        fired = false
        cancelFetch()
    }

    /** Current HTTP playback ran out of buffer. Stop the neighbor transfer and allow the next play state to resume it. */
    fun onPlaybackStalled(clipKey: String) {
        if (clipKey.isEmpty() || clipKey != this.clipKey || !enabled) return
        fired = false
        cancelFetch()
    }

    fun onHostStop() {
        suspended = true
        fired = false
        cancelFetch()
    }

    fun onHostStart() {
        suspended = false
    }

    fun onExit() {
        clearArmed()
        suspended = true
        cancelFetch()
    }

    /**
     * The current HTTP clip is already playing and the neighbor split changed
     * (for example the X warm player was turned on or off). Restart the armed
     * targets once. Does nothing before the first play, while suspended, or
     * when prefetch is off.
     */
    fun refresh() {
        if (suspended || !enabled || !fired || clipKey.isEmpty()) return
        fired = false
        cancelFetch()
        onEffectivePlaying(clipKey)
    }

    private fun arm(
        clipKey: String,
        playbackUrl: String,
        neighbors: List<NeighborTarget>,
        prefetch: Boolean,
    ): Boolean {
        val http = if (prefetch) httpOnly(neighbors) else emptyList()
        val nowEnabled = prefetch && http.isNotEmpty()
        val same = this.clipKey == clipKey &&
            this.playbackUrl == playbackUrl &&
            targets == http &&
            enabled == nowEnabled &&
            clipKey.isNotEmpty()
        if (same) return false
        this.clipKey = clipKey
        this.playbackUrl = playbackUrl
        this.targets = http
        this.enabled = nowEnabled
        this.fired = false
        return true
    }

    private fun take(clipKey: String): List<NeighborTarget>? {
        if (suspended || !enabled || fired || clipKey.isEmpty() || clipKey != this.clipKey) return null
        fired = true
        return targets
    }

    private fun clearArmed() {
        clipKey = ""
        playbackUrl = ""
        targets = emptyList()
        enabled = false
        fired = false
    }

    private fun httpOnly(neighbors: List<NeighborTarget>): List<NeighborTarget> {
        val http = neighbors.filter { it.url.startsWith("http://") || it.url.startsWith("https://") }
        val ahead = http.filter { it.ahead }.distinctBy { it.url }
        val behind = http.filterNot { it.ahead }.distinctBy { it.url }.filter { item -> ahead.none { it.url == item.url } }
        return ahead + behind
    }
}

/**
 * One in-flight prefetch. [begin] and [cancel] only bump a ticket and schedule
 * [Abortable.abort] on [closer]. They do not close the socket on the caller,
 * so the main thread is not stuck behind a blocked read.
 */
internal class PreloadRun(private val closer: Executor) {
    fun interface Abortable {
        fun abort()
    }

    private val generation = AtomicInteger(0)
    private val open = AtomicReference<Abortable?>(null)

    fun begin(): Int {
        val ticket = generation.incrementAndGet()
        abortOpen()
        return ticket
    }

    fun cancel() {
        generation.incrementAndGet()
        abortOpen()
    }

    fun isCurrent(ticket: Int): Boolean = ticket == generation.get()

    fun attach(ticket: Int, source: Abortable): Boolean {
        if (!isCurrent(ticket)) return false
        open.set(source)
        if (!isCurrent(ticket)) {
            if (open.compareAndSet(source, null)) schedule(source)
            return false
        }
        return true
    }

    fun detach(source: Abortable) {
        open.compareAndSet(source, null)
    }

    private fun abortOpen() {
        val source = open.getAndSet(null) ?: return
        schedule(source)
    }

    private fun schedule(source: Abortable) {
        runCatching { closer.execute { runCatching { source.abort() } } }
    }
}

/**
 * Closes one prefetch source at most once, including when the read is blocked
 * inside [open]. A second close is a no-op. Cached bytes are not this object's
 * concern and are left untouched.
 */
internal class ReadAbort(private val closeUpstream: () -> Unit) {
    private val aborted = AtomicBoolean(false)

    fun abort() {
        if (aborted.compareAndSet(false, true)) {
            runCatching { closeUpstream() }
        }
    }

    fun isAborted(): Boolean = aborted.get()

    fun <T> open(block: () -> T): T {
        if (aborted.get()) throw InterruptedIOException("cancelled")
        val value = block()
        if (aborted.get()) {
            runCatching { closeUpstream() }
            throw InterruptedIOException("cancelled")
        }
        return value
    }
}
