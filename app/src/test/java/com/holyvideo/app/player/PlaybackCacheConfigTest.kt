package com.holyvideo.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class PlaybackCacheConfigTest {
    @Test
    fun firstCacheCallWaitsForTheDataStoreValueAndAppliesItOnce() {
        val applied = AtomicLong(-1L)
        val calls = AtomicInteger(0)
        val config = PlaybackCacheConfig { bytes ->
            calls.incrementAndGet()
            applied.set(bytes)
        }
        val entered = CountDownLatch(1)
        val done = CountDownLatch(1)
        val worker = Executors.newSingleThreadExecutor()
        try {
            worker.execute {
                entered.countDown()
                config.ensureConfigured()
                done.countDown()
            }
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            assertFalse("must wait until value is provided", done.await(120, TimeUnit.MILLISECONDS))
            config.provide(1024L)
            assertTrue(done.await(2, TimeUnit.SECONDS))
            assertEquals(1024L, applied.get())
            assertEquals(1, calls.get())
            config.ensureConfigured()
            assertEquals(1, calls.get())
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun provideAppliesImmediatelyAndLaterCallsDoNotReapply() {
        val applied = AtomicLong(-1L)
        val calls = AtomicInteger(0)
        val config = PlaybackCacheConfig { bytes ->
            calls.incrementAndGet()
            applied.set(bytes)
        }
        config.provide(2048L)
        assertEquals(2048L, applied.get())
        config.ensureConfigured()
        assertEquals(1, calls.get())
    }
}
