package com.holyvideo.app.player

internal enum class XPlayPhase {
    IDLE,
    BUFFERING,
    READY,
    ENDED,
}

/**
 * Whether the feed spinner should stay up. A player that is already playing,
 * or that has drawn a frame and is not in a later rebuffer, must hide it.
 * A real rebuffer after playback has started may show it again.
 */
internal object XBufferIndicator {
    fun show(playing: Boolean, rendered: Boolean, buffering: Boolean, playedOnce: Boolean): Boolean {
        if (playing) return false
        if (buffering && playedOnce) return true
        if (rendered && buffering && !playedOnce) return false
        if (buffering) return true
        if (rendered || playedOnce) return false
        return false
    }
}

/**
 * Events that happen before the page attaches a listener are kept and
 * delivered on [attach]. ExoPlayer does not repeat them.
 */
internal class XUiGate {
    var listener: XPlaybackListener? = null
        private set
    var rendered: Boolean = false
        private set

    fun clear() {
        listener = null
        rendered = false
    }

    fun detach() {
        listener = null
    }

    fun onRenderedFirstFrame() {
        rendered = true
        listener?.onRenderedFrame()
    }

    /** A new output surface must render its own frame before it is considered visible. */
    fun resetRendered() {
        rendered = false
    }

    fun onPlayback(phase: XPlayPhase, playWhenReady: Boolean) {
        val current = listener ?: return
        deliver(current, phase, playWhenReady)
    }

    fun onPlayWhenReady(playWhenReady: Boolean, phase: XPlayPhase, focusLoss: Boolean) {
        val current = listener ?: return
        if (playWhenReady && phase == XPlayPhase.READY) current.onPlayingState()
        if (!playWhenReady && focusLoss) current.onFocusLoss()
    }

    fun attach(listener: XPlaybackListener, phase: XPlayPhase, playWhenReady: Boolean) {
        this.listener = listener
        if (rendered) listener.onRenderedFrame()
        deliver(listener, phase, playWhenReady)
    }

    private fun deliver(listener: XPlaybackListener, phase: XPlayPhase, playWhenReady: Boolean) {
        when (phase) {
            XPlayPhase.BUFFERING -> listener.onBuffering()
            XPlayPhase.READY -> if (playWhenReady) listener.onPlayingState() else listener.onReadyPaused()
            XPlayPhase.ENDED -> listener.onEnded()
            XPlayPhase.IDLE -> Unit
        }
    }
}
