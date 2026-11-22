package com.holyvideo.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class NeighborPrefetchTest {
    @Test
    fun preparingAnHttpClipDoesNotPrefetch() {
        val harness = Harness()
        harness.prefetch.prepare("a", httpClip = true, playbackUrl = "http://a", neighborUrls = listOf("http://b"), prefetch = true)
        assertEquals(emptyList<List<String>>(), harness.started)
    }

    @Test
    fun effectivePlayStartsNeighborsOnce() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b", "http://c"), true)
        harness.prefetch.onEffectivePlaying("a")
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(listOf(listOf("http://b", "http://c")), harness.started)
    }

    @Test
    fun repeatedPlayingAfterRebufferDoesNotStartAgain() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        harness.prefetch.onEffectivePlaying("a")
        val cancels = harness.cancels
        harness.prefetch.onEffectivePlaying("a")
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(1, harness.started.size)
        assertEquals(cancels, harness.cancels)
    }

    @Test
    fun pausedPlaybackDoesNotStartOrCancel() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        val cancels = harness.cancels
        harness.prefetch.onUserPause()
        assertEquals(cancels, harness.cancels)
        assertTrue(harness.started.isEmpty())
    }

    @Test
    fun staleCallbackAndFastSwipeDoNotStartTheOldClip() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        harness.prefetch.prepare("b", true, "http://b", listOf("http://c", "holyvideo-tg://9"), true)
        harness.prefetch.onEffectivePlaying("a")
        assertTrue(harness.started.isEmpty())
        harness.prefetch.onEffectivePlaying("b")
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(listOf(listOf("http://c")), harness.started)
    }

    @Test
    fun qualityChangeCancelsAndWaitsForTheNextEffectivePlay() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a-high", listOf("http://b-high"), true)
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(listOf(listOf("http://b-high")), harness.started)
        val changed = harness.prefetch.retarget("a", "http://a-low", listOf("http://b-low"), true)
        assertTrue(changed)
        assertEquals(1, harness.started.size)
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(listOf(listOf("http://b-high"), listOf("http://b-low")), harness.started)
    }

    @Test
    fun sameQualityDoesNotCancelAnInFlightPrefetch() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        val cancels = harness.cancels
        assertFalse(harness.prefetch.retarget("a", "http://a", listOf("http://b"), true))
        assertEquals(cancels, harness.cancels)
    }

    @Test
    fun failureBeforePlayDoesNotStartAndALaterPlayDoes() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        harness.prefetch.onFailed("a")
        assertTrue(harness.started.isEmpty())
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(listOf(listOf("http://b")), harness.started)
    }

    @Test
    fun failureOfTheOldClipDoesNotCancelTheNewPrefetch() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        harness.prefetch.onEffectivePlaying("a")
        harness.prefetch.prepare("b", true, "http://b", listOf("http://c"), true)
        harness.prefetch.onEffectivePlaying("b")
        val cancels = harness.cancels
        val started = harness.started.size
        harness.prefetch.onFailed("a")
        assertEquals(cancels, harness.cancels)
        assertEquals(started, harness.started.size)
    }

    @Test
    fun prefetchOffNeverStartsAndCancelsTheCurrentOne() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        harness.prefetch.onEffectivePlaying("a")
        harness.prefetch.onPrefetchToggled(false, "a", true, "http://a", listOf("http://b"), stillPlaying = true)
        val started = harness.started.size
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(started, harness.started.size)
        assertEquals(1, started)
    }

    @Test
    fun turningPrefetchOnWhileAlreadyPlayingStartsOnce() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), false)
        harness.prefetch.onEffectivePlaying("a")
        assertTrue(harness.started.isEmpty())
        harness.prefetch.onPrefetchToggled(true, "a", true, "http://a", listOf("http://b"), stillPlaying = true)
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(listOf(listOf("http://b")), harness.started)
    }

    @Test
    fun turningPrefetchOnWhilePreparingWaitsForPlay() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), false)
        harness.prefetch.onPrefetchToggled(true, "a", true, "http://a", listOf("http://b"), stillPlaying = false)
        assertTrue(harness.started.isEmpty())
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(listOf(listOf("http://b")), harness.started)
    }

    @Test
    fun leavingThePlayerDropsALateCallback() {
        val harness = Harness()
        harness.prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        harness.prefetch.onHostStop()
        harness.prefetch.onEffectivePlaying("a")
        assertTrue(harness.started.isEmpty())
        harness.prefetch.onHostStart()
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(listOf(listOf("http://b")), harness.started)
        harness.prefetch.onExit()
        harness.prefetch.onHostStart()
        harness.prefetch.onEffectivePlaying("a")
        assertEquals(1, harness.started.size)
    }

    @Test
    fun telegramClipStillPrefetchesHttpNeighborsImmediately() {
        val harness = Harness()
        harness.prefetch.prepare(
            "tg",
            httpClip = false,
            playbackUrl = "",
            neighborUrls = listOf("holyvideo-tg://1", "http://x"),
            prefetch = true,
        )
        assertEquals(listOf(listOf("http://x")), harness.started)
        harness.prefetch.onEffectivePlaying("old-http")
        assertEquals(1, harness.started.size)
    }

    @Test
    fun preloadLengthStays768Kb() {
        assertEquals(768L * 1024L, NeighborPreloader.NEIGHBOR_PRELOAD_BYTES)
    }

    @Test
    fun cancelReturnsWhileTheBlockedReadIsAbortedOnAnotherThread() {
        val closer = daemonCloser()
        val run = PreloadRun(closer)
        val entered = CountDownLatch(1)
        val hold = CountDownLatch(1)
        val abortThread = AtomicReference<Thread>()
        val ticket = run.begin()
        val source = PreloadRun.Abortable {
            abortThread.set(Thread.currentThread())
            entered.countDown()
            assertTrue(hold.await(2, TimeUnit.SECONDS))
        }
        assertTrue(run.attach(ticket, source))
        val caller = Thread.currentThread()
        val startedAt = System.nanoTime()
        run.cancel()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        assertTrue("cancel blocked the caller for ${elapsedMs}ms", elapsedMs < 200)
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        assertNotEquals(caller, abortThread.get())
        assertFalse(run.isCurrent(ticket))
        hold.countDown()
        closer.shutdown()
    }

    @Test
    fun staleTicketCannotAttachOrOpenTheOldRead() {
        val closer = daemonCloser()
        val run = PreloadRun(closer)
        val ticket = run.begin()
        run.cancel()
        var aborted = false
        assertFalse(run.attach(ticket, PreloadRun.Abortable { aborted = true }))
        assertFalse(aborted)
        assertFalse(run.isCurrent(ticket))
        closer.shutdown()
    }

    @Test
    fun replacingTheTicketAbortsTheBlockedReadAndKeepsStoredBytes() {
        val closer = daemonCloser()
        val run = PreloadRun(closer)
        val cache = linkedMapOf<String, ByteArray>()
        val reading = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val ticket = run.begin()
        val abort = ReadAbort { }
        val source = PreloadRun.Abortable { abort.abort() }
        assertTrue(run.attach(ticket, source))
        val reader = Thread {
            cache["http://b"] = byteArrayOf(1, 2, 3, 4)
            reading.countDown()
            try {
                abort.open<Int> {
                    while (!abort.isAborted()) Thread.sleep(5)
                    throw InterruptedIOException("cancelled")
                }
            } catch (_: InterruptedIOException) {
                finished.countDown()
            }
        }
        reader.isDaemon = true
        reader.start()
        assertTrue(reading.await(2, TimeUnit.SECONDS))
        val next = run.begin()
        assertTrue(finished.await(2, TimeUnit.SECONDS))
        reader.join(2_000)
        assertFalse(run.isCurrent(ticket))
        assertTrue(run.isCurrent(next))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), cache["http://b"])
        val again = cache["http://b"]
        assertEquals(4, again?.size)
        assertNull(cache["missing"])
        closer.shutdown()
    }

    @Test
    fun cancelAbortsOnlyThePrefetchConnection() {
        val closer = daemonCloser()
        val run = PreloadRun(closer)
        val playback = CountDownLatch(1)
        val prefetch = CountDownLatch(1)
        val ticket = run.begin()
        assertTrue(run.attach(ticket, PreloadRun.Abortable { prefetch.countDown() }))
        run.cancel()
        assertTrue(prefetch.await(2, TimeUnit.SECONDS))
        assertEquals(1, playback.count)
        closer.shutdown()
    }

    @Test
    fun fastSwipeCancelsTheBlockedPrefetchBeforeTheNextPlay() {
        val closer = daemonCloser()
        val run = PreloadRun(closer)
        val cache = linkedMapOf<String, ByteArray>()
        val blocked = CountDownLatch(1)
        val released = CountDownLatch(1)
        val prefetch = HttpNeighborPrefetch(
            start = { urls ->
                val ticket = run.begin()
                Thread {
                    if (!run.isCurrent(ticket)) return@Thread
                    val abort = ReadAbort { released.countDown() }
                    if (!run.attach(ticket, PreloadRun.Abortable { abort.abort() })) return@Thread
                    cache[urls.single()] = byteArrayOf(9)
                    blocked.countDown()
                    try {
                        abort.open<Unit> {
                            while (!abort.isAborted()) Thread.sleep(5)
                            throw InterruptedIOException("cancelled")
                        }
                    } catch (_: InterruptedIOException) {
                    }
                }.apply { isDaemon = true }.start()
            },
            cancelFetch = { run.cancel() },
        )
        prefetch.prepare("a", true, "http://a", listOf("http://b"), true)
        prefetch.onEffectivePlaying("a")
        assertTrue(blocked.await(2, TimeUnit.SECONDS))
        prefetch.prepare("b", true, "http://b", listOf("http://c"), true)
        assertTrue(released.await(2, TimeUnit.SECONDS))
        prefetch.onEffectivePlaying("a")
        assertArrayEquals(byteArrayOf(9), cache["http://b"])
        assertNull(cache["http://c"])
        prefetch.onEffectivePlaying("b")
        closer.shutdown()
    }

    private fun daemonCloser(): ExecutorService {
        return Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-closer").apply { isDaemon = true }
        }
    }

    private class Harness {
        val started = mutableListOf<List<String>>()
        var cancels = 0
        val prefetch = HttpNeighborPrefetch(
            start = { started += it },
            cancelFetch = { cancels += 1 },
        )
    }

    private fun assertArrayEquals(expected: ByteArray, actual: ByteArray?) {
        assertTrue(actual != null && expected.contentEquals(actual))
    }
}
