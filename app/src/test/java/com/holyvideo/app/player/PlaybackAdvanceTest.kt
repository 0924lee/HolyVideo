package com.holyvideo.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackAdvanceTest {
    @Test
    fun loopWinsOverAutoNext() {
        assertEquals(
            PlaybackAdvance.Action.ReplayCurrent,
            PlaybackAdvance.afterEnded(loop = true, autoNext = true, hasNext = true),
        )
        assertEquals(
            PlaybackAdvance.Action.ReplayCurrent,
            PlaybackAdvance.afterEnded(loop = true, autoNext = false, hasNext = true),
        )
    }

    @Test
    fun autoNextAdvancesOnlyWhenThereIsANextItem() {
        assertEquals(
            PlaybackAdvance.Action.Next,
            PlaybackAdvance.afterEnded(loop = false, autoNext = true, hasNext = true),
        )
        assertEquals(
            PlaybackAdvance.Action.Stop,
            PlaybackAdvance.afterEnded(loop = false, autoNext = true, hasNext = false),
        )
    }

    @Test
    fun bothOffStopsAtTheEnd() {
        assertEquals(
            PlaybackAdvance.Action.Stop,
            PlaybackAdvance.afterEnded(loop = false, autoNext = false, hasNext = true),
        )
    }
}
