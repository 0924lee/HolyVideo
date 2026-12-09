package com.holyvideo.app.cms

/**
 * Hide a playback failure behind the spinner and keep trying.
 * Give up only after both limits are met: at least [MIN_ATTEMPTS] failed
 * attempts, and at least [MIN_WINDOW_MS] since the first failure.
 * Fast failures therefore still get a full 15s of retries; slow failures
 * still get at least 5 attempts.
 */
object CmsPlaybackRetry {
    const val MIN_ATTEMPTS = 5
    const val MIN_WINDOW_MS = 15_000L

    /**
     * After [prepare] returns without an immediate error, wait this long for
     * READY before counting a silent failure. Connect timeout is 10s and a
     * normal open is usually 1–3s; 8s absorbs slow starts without letting the
     * spinner hang until the 15s budget alone decides.
     */
    const val OPEN_WATCHDOG_MS = 8_000L

    /**
     * First silent-open check when nothing is arriving. A stuck first cold open
     * (no KB/s, no buffer tip) often sits behind a cancelled detail warm; waiting
     * the full [OPEN_WATCHDOG_MS] lets the user leave first. Slow opens that still
     * move bytes keep using [OPEN_WATCHDOG_MS] slices up to the progress cap.
     */
    const val OPEN_WATCHDOG_STALL_MS = 4_000L

    /**
     * After resolve, wait this long for detail/onPlay warm to pin a playlist or
     * progressive head before Exo open claims the URL and cancels the Range.
     */
    const val OPEN_WARM_HEAD_WAIT_MS = 2_500L

    /**
     * While bytes or the buffer tip are still moving, keep waiting in
     * [OPEN_WATCHDOG_MS] slices up to this wall-clock cap before a silent reopen.
     */
    const val OPEN_WATCHDOG_PROGRESS_CAP_MS = 30_000L

    /**
     * After the user swipes onto a standby that is still IDLE (resolve/open not
     * yet BUFFERING), wait this long for promote before falling back to a cold
     * open that reuses [CmsPlayPreheat] / head caches.
     */
    const val STANDBY_ADOPT_TIMEOUT_MS = 2_500L

    /** Player-side failures keep the URL until this many consecutive hits. */
    const val SAME_URL_FAILURES_BEFORE_RERESOLVE = 2

    fun keepGoing(failedAttempts: Int, elapsedMs: Long): Boolean {
        return failedAttempts < MIN_ATTEMPTS || elapsedMs < MIN_WINDOW_MS
    }

    fun delayMs(failedAttempts: Int): Long = when {
        failedAttempts <= 1 -> 400L
        failedAttempts == 2 -> 700L
        failedAttempts == 3 -> 1_000L
        else -> 1_400L
    }

    fun looksExpired(message: String): Boolean {
        val text = message.lowercase()
        return "403" in text ||
            "410" in text ||
            "expired" in text ||
            "过期" in text ||
            "invalid" in text && "token" in text
    }

    /**
     * Script/resolve failures always need a new address.
     * Player failures reuse the URL until [sameAddressFailures] hits the
     * threshold or the message looks like an expired link.
     */
    fun shouldReResolve(
        fromResolve: Boolean,
        sameAddressFailures: Int,
        message: String,
    ): Boolean {
        if (fromResolve) return true
        if (sameAddressFailures >= SAME_URL_FAILURES_BEFORE_RERESOLVE) return true
        return looksExpired(message)
    }

    /** Media3 [androidx.media3.common.Player] states, copied so this stays unit-testable. */
    const val STATE_IDLE = 1
    const val STATE_BUFFERING = 2
    const val STATE_READY = 3
    const val STATE_ENDED = 4

    /**
     * Retry a silent open only when the picture is not moving and nothing is
     * still arriving. A READY player the user paused is left alone.
     * BUFFERING with a advancing clock, a growing buffer tip, or recent
     * download bytes is treated as progress — do not clear the surface.
     */
    fun watchdogShouldRetry(
        playbackState: Int,
        isPlaying: Boolean,
        playWhenReady: Boolean,
        positionMs: Long,
        armedPositionMs: Long,
        bufferedPositionMs: Long = 0L,
        armedBufferedPositionMs: Long = 0L,
        bytesRecentlyFlowing: Boolean = false,
    ): Boolean {
        if (isPlaying) return false
        if (playbackState == STATE_ENDED) return false
        if (playbackState == STATE_READY && !playWhenReady) return false
        if (positionMs > armedPositionMs + 250L) return false
        if (bufferedPositionMs > armedBufferedPositionMs + 250L) return false
        if (bytesRecentlyFlowing) return false
        return true
    }

    /** True when the open is still making progress without a rendered frame. */
    fun watchdogHasProgress(
        positionMs: Long,
        armedPositionMs: Long,
        bufferedPositionMs: Long,
        armedBufferedPositionMs: Long,
        bytesRecentlyFlowing: Boolean,
    ): Boolean {
        if (positionMs > armedPositionMs + 250L) return true
        if (bufferedPositionMs > armedBufferedPositionMs + 250L) return true
        return bytesRecentlyFlowing
    }

    /**
     * Standby prep is kept when the user is already on that episode, or when it
     * is still the next episode after the one on screen. Swiping onto the
     * preparing episode must not drop the in-flight resolve/open.
     */
    fun standbyStillWanted(currentEpisode: Int, targetIndex: Int): Boolean {
        return targetIndex == currentEpisode || targetIndex == currentEpisode + 1
    }
}
