package com.holyvideo.app.cms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsPlaybackRetryTest {
    @Test
    fun keepsRetryingUntilBothLimitsAreMet() {
        assertTrue(CmsPlaybackRetry.keepGoing(failedAttempts = 1, elapsedMs = 500))
        assertTrue(CmsPlaybackRetry.keepGoing(failedAttempts = 5, elapsedMs = 2_000))
        assertTrue(CmsPlaybackRetry.keepGoing(failedAttempts = 2, elapsedMs = 15_000))
        assertFalse(CmsPlaybackRetry.keepGoing(failedAttempts = 5, elapsedMs = 15_000))
        assertFalse(CmsPlaybackRetry.keepGoing(failedAttempts = 8, elapsedMs = 20_000))
    }

    @Test
    fun openWatchdogIsBetweenSlowLoadAndBudgetWindow() {
        assertTrue(CmsPlaybackRetry.OPEN_WATCHDOG_MS >= 5_000L)
        assertTrue(CmsPlaybackRetry.OPEN_WATCHDOG_MS < CmsPlaybackRetry.MIN_WINDOW_MS)
        assertTrue(CmsPlaybackRetry.OPEN_WATCHDOG_STALL_MS < CmsPlaybackRetry.OPEN_WATCHDOG_MS)
        assertTrue(CmsPlaybackRetry.OPEN_WATCHDOG_STALL_MS >= 3_000L)
        assertTrue(CmsPlaybackRetry.OPEN_WARM_HEAD_WAIT_MS < CmsPlaybackRetry.OPEN_WATCHDOG_STALL_MS)
        assertTrue(CmsPlaybackRetry.OPEN_WARM_HEAD_WAIT_MS >= 1_500L)
    }

    @Test
    fun resolveFailuresAlwaysReResolve() {
        assertTrue(
            CmsPlaybackRetry.shouldReResolve(
                fromResolve = true,
                sameAddressFailures = 0,
                message = "没有拿到播放地址。",
            ),
        )
    }

    @Test
    fun playerFailuresKeepUrlUntilSecondHitOrExpired() {
        assertFalse(
            CmsPlaybackRetry.shouldReResolve(
                fromResolve = false,
                sameAddressFailures = 1,
                message = "播不了这一集。可以换线路或重试。",
            ),
        )
        assertTrue(
            CmsPlaybackRetry.shouldReResolve(
                fromResolve = false,
                sameAddressFailures = 2,
                message = "播不了这一集。可以换线路或重试。",
            ),
        )
        assertTrue(
            CmsPlaybackRetry.shouldReResolve(
                fromResolve = false,
                sameAddressFailures = 1,
                message = "HTTP 403 Forbidden",
            ),
        )
        assertTrue(CmsPlaybackRetry.looksExpired("链接已过期"))
        assertEquals(2, CmsPlaybackRetry.SAME_URL_FAILURES_BEFORE_RERESOLVE)
    }

    @Test
    fun watchdogRetriesAFrozenOpenButNotPlaybackOrAUserPause() {
        assertTrue(
            CmsPlaybackRetry.watchdogShouldRetry(
                playbackState = CmsPlaybackRetry.STATE_BUFFERING,
                isPlaying = false,
                playWhenReady = true,
                positionMs = 0L,
                armedPositionMs = 0L,
            ),
        )
        assertTrue(
            CmsPlaybackRetry.watchdogShouldRetry(
                playbackState = CmsPlaybackRetry.STATE_IDLE,
                isPlaying = false,
                playWhenReady = true,
                positionMs = 0L,
                armedPositionMs = 0L,
            ),
        )
        assertFalse(
            CmsPlaybackRetry.watchdogShouldRetry(
                playbackState = CmsPlaybackRetry.STATE_READY,
                isPlaying = true,
                playWhenReady = true,
                positionMs = 0L,
                armedPositionMs = 0L,
            ),
        )
        assertFalse(
            CmsPlaybackRetry.watchdogShouldRetry(
                playbackState = CmsPlaybackRetry.STATE_READY,
                isPlaying = false,
                playWhenReady = false,
                positionMs = 1_000L,
                armedPositionMs = 1_000L,
            ),
        )
        assertFalse(
            CmsPlaybackRetry.watchdogShouldRetry(
                playbackState = CmsPlaybackRetry.STATE_BUFFERING,
                isPlaying = false,
                playWhenReady = true,
                positionMs = 800L,
                armedPositionMs = 0L,
            ),
        )
    }

    @Test
    fun watchdogDoesNotRetryWhileBufferOrBytesAdvance() {
        assertFalse(
            CmsPlaybackRetry.watchdogShouldRetry(
                playbackState = CmsPlaybackRetry.STATE_BUFFERING,
                isPlaying = false,
                playWhenReady = true,
                positionMs = 0L,
                armedPositionMs = 0L,
                bufferedPositionMs = 2_000L,
                armedBufferedPositionMs = 0L,
            ),
        )
        assertFalse(
            CmsPlaybackRetry.watchdogShouldRetry(
                playbackState = CmsPlaybackRetry.STATE_BUFFERING,
                isPlaying = false,
                playWhenReady = true,
                positionMs = 0L,
                armedPositionMs = 0L,
                bytesRecentlyFlowing = true,
            ),
        )
        assertTrue(
            CmsPlaybackRetry.watchdogHasProgress(
                positionMs = 0L,
                armedPositionMs = 0L,
                bufferedPositionMs = 500L,
                armedBufferedPositionMs = 0L,
                bytesRecentlyFlowing = false,
            ),
        )
        assertTrue(CmsPlaybackRetry.OPEN_WATCHDOG_PROGRESS_CAP_MS > CmsPlaybackRetry.OPEN_WATCHDOG_MS)
    }

    @Test
    fun standbyStillWantedKeepsTargetWhenUserSwipesOntoIt() {
        assertTrue(CmsPlaybackRetry.standbyStillWanted(currentEpisode = 3, targetIndex = 3))
        assertTrue(CmsPlaybackRetry.standbyStillWanted(currentEpisode = 2, targetIndex = 3))
        assertFalse(CmsPlaybackRetry.standbyStillWanted(currentEpisode = 4, targetIndex = 3))
        assertFalse(CmsPlaybackRetry.standbyStillWanted(currentEpisode = 0, targetIndex = 3))
    }

    @Test
    fun standbyAdoptTimeoutIsShortAndBeforeOpenWatchdog() {
        assertTrue(CmsPlaybackRetry.STANDBY_ADOPT_TIMEOUT_MS >= 1_500L)
        assertTrue(CmsPlaybackRetry.STANDBY_ADOPT_TIMEOUT_MS < CmsPlaybackRetry.OPEN_WATCHDOG_MS)
    }

}
