package com.holyvideo.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XBufferIndicatorTest {
    @Test
    fun playingHidesTheSpinner() {
        assertFalse(XBufferIndicator.show(playing = true, rendered = true, buffering = false, playedOnce = true))
        assertFalse(XBufferIndicator.show(playing = true, rendered = false, buffering = false, playedOnce = false))
    }

    @Test
    fun firstFrameHidesTheSpinnerBeforePlaybackIsCounted() {
        assertFalse(XBufferIndicator.show(playing = false, rendered = true, buffering = true, playedOnce = false))
        assertFalse(XBufferIndicator.show(playing = false, rendered = true, buffering = false, playedOnce = false))
    }

    @Test
    fun realRebufferShowsTheSpinner() {
        assertTrue(XBufferIndicator.show(playing = false, rendered = true, buffering = true, playedOnce = true))
    }

    @Test
    fun initialBufferWithoutAFrameShowsTheSpinner() {
        assertTrue(XBufferIndicator.show(playing = false, rendered = false, buffering = true, playedOnce = false))
    }

    @Test
    fun readyEventBeforeAttachIsDeliveredAndHidesTheSpinner() {
        val gate = XUiGate()
        gate.onPlayback(XPlayPhase.READY, playWhenReady = false)
        gate.onRenderedFirstFrame()
        gate.onPlayWhenReady(playWhenReady = true, phase = XPlayPhase.READY, focusLoss = false)
        val ui = RecordingListener()
        gate.attach(ui, XPlayPhase.READY, playWhenReady = true)
        assertEquals(1, ui.rendered)
        assertEquals(1, ui.playing)
        assertEquals(0, ui.buffering)
        assertFalse(
            XBufferIndicator.show(
                playing = ui.playing > 0,
                rendered = ui.rendered > 0,
                buffering = ui.buffering > 0,
                playedOnce = ui.playing > 0,
            ),
        )
    }

    @Test
    fun attachWhileStillBufferingShowsTheSpinner() {
        val gate = XUiGate()
        gate.onPlayback(XPlayPhase.BUFFERING, playWhenReady = true)
        val ui = RecordingListener()
        gate.attach(ui, XPlayPhase.BUFFERING, playWhenReady = true)
        assertEquals(0, ui.rendered)
        assertEquals(0, ui.playing)
        assertEquals(1, ui.buffering)
        assertTrue(
            XBufferIndicator.show(
                playing = false,
                rendered = false,
                buffering = true,
                playedOnce = false,
            ),
        )
    }

    @Test
    fun resetRenderedRequiresAFrameOnTheNewSurface() {
        val gate = XUiGate()
        gate.onRenderedFirstFrame()
        gate.resetRendered()
        val ui = RecordingListener()
        gate.attach(ui, XPlayPhase.READY, playWhenReady = true)
        assertEquals(0, ui.rendered)
        assertEquals(1, ui.playing)
        gate.onRenderedFirstFrame()
        assertEquals(1, ui.rendered)
    }

    private class RecordingListener : XPlaybackListener {
        var playing = 0
        var paused = 0
        var buffering = 0
        var rendered = 0

        override fun onPlayingState() {
            playing++
        }

        override fun onReadyPaused() {
            paused++
        }

        override fun onBuffering() {
            buffering++
        }

        override fun onRenderedFrame() {
            rendered++
        }

        override fun onVideoSize(width: Int, height: Int, rotation: Int) = Unit

        override fun onError() = Unit

        override fun onEnded() = Unit

        override fun onFocusLoss() = Unit
    }
}
