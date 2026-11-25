package com.holyvideo.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramTapNetworkTest {
    @Test
    fun tailCursorMovesBackToTheBodyOnce() {
        val size = 5_000_000L
        var active = 0L
        var have = 0L
        val requests = mutableListOf<Long>()
        fun played(position: Long) {
            val next = TelegramStreamPlan.retarget(position, size, active, have) ?: return
            requests += next
            active = next
            have = 0L
        }
        played(0L)
        have = 32_000L
        played(1_000L)
        played(size - 80L)
        have = 4_000L
        played(size - 40L)
        played(180_000L)
        have = 8_000L
        played(182_000L)
        assertEquals(
            listOf(TelegramStreamPlan.alignDown(size - 80L), TelegramStreamPlan.alignDown(180_000L)),
            requests,
        )
    }

    @Test
    fun aDownloadedTailDoesNotCountAsTheBody() {
        val size = 8_000_000L
        val tail = size - TelegramStreamPlan.TAIL
        val body = TelegramStreamPlan.retarget(120_000L, size, tail, 900_000L)
        assertEquals(TelegramStreamPlan.alignDown(120_000L), body)
        assertNull(TelegramStreamPlan.retarget(tail + 100L, size, tail, 900_000L))
    }

    @Test
    fun sequentialReadsDoNotProbeOrRestart() {
        val file = java.nio.file.Files.createTempFile("tg-seq", ".bin").toFile()
        try {
            file.writeBytes(ByteArray(64 * 1024) { 7 })
            val waits = mutableListOf<Long>()
            val moves = mutableListOf<Long>()
            val supply = object : TelegramByteSupply {
                override fun localBytes(position: Long): Long = (file.length() - position).coerceAtLeast(0L)
                override fun path(): String = file.absolutePath
                override fun length(): Long = file.length()
                override fun complete(): Boolean = false
                override fun onGap(position: Long) {
                    val next = TelegramStreamPlan.retarget(position, file.length(), 0L, file.length())
                    if (next != null) moves += next
                }
                override fun awaitBytes(position: Long, waitMs: Long): Long {
                    waits += waitMs
                    return localBytes(position)
                }
            }
            val reader = TelegramStreamReader(supply)
            val buffer = ByteArray(16)
            val started = System.nanoTime()
            repeat(30) { step ->
                reader.position = step * 100L
                assertEquals(16, reader.read(buffer, 0, 16, 5_000))
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000L
            reader.close()
            assertTrue(moves.isEmpty())
            assertTrue(waits.isEmpty())
            assertTrue("sequential reads took ${elapsedMs}ms", elapsedMs < 1_000L)
        } finally {
            file.delete()
        }
    }

    @Test
    fun sideLoadsWaitUntilThePlayingFileHasAByte() {
        assertTrue(TelegramSideLoad.shouldWait(playbackFileId = 7, complete = false, readableAtCursor = 0L, opening = false))
        assertTrue(TelegramSideLoad.shouldWait(playbackFileId = 0, complete = false, readableAtCursor = 0L, opening = true))
        assertFalse(TelegramSideLoad.shouldWait(playbackFileId = 7, complete = false, readableAtCursor = 1L, opening = false))
        assertFalse(TelegramSideLoad.shouldWait(playbackFileId = 7, complete = true, readableAtCursor = 0L, opening = false))
        assertFalse(TelegramSideLoad.shouldWait(playbackFileId = 0, complete = false, readableAtCursor = 0L, opening = false))
        val steps = mutableListOf<String>()
        var opening = true
        var readable = 0L
        fun consider(kind: String) {
            val wait = TelegramSideLoad.shouldWait(7, false, readable, opening)
            if (kind != "video" && wait) return
            steps += kind
        }
        consider("video")
        consider("still")
        consider("neighbor")
        opening = false
        readable = 1L
        consider("still")
        assertEquals(listOf("video", "still"), steps)
        assertTrue(TelegramMediaGrid.thumbPriority(onScreen = true, playbackHeld = true, playbackHungry = true) <= 4)
        assertNotNull(TelegramStreamPlan.retarget(2_000_000L, 6_000_000L, 0L, 256L * 1024L))
    }

    @Test
    fun aLocalReadStillReportsItsPosition() {
        val file = java.nio.file.Files.createTempFile("tg-local", ".bin").toFile()
        try {
            file.writeBytes(ByteArray(4 * 1024) { 4 })
            val gaps = mutableListOf<Long>()
            val supply = object : TelegramByteSupply {
                override fun localBytes(position: Long): Long = (file.length() - position).coerceAtLeast(0L)
                override fun path(): String = file.absolutePath
                override fun length(): Long = file.length()
                override fun complete(): Boolean = false
                override fun onGap(position: Long) {
                    gaps += position
                }
                override fun awaitBytes(position: Long, waitMs: Long): Long = localBytes(position)
            }
            val reader = TelegramStreamReader(supply)
            val buffer = ByteArray(16)
            assertEquals(16, reader.read(buffer, 0, 16, 1_000))
            reader.position = 200L
            assertEquals(16, reader.read(buffer, 0, 16, 1_000))
            reader.close()
            assertEquals(listOf(0L, 200L), gaps)
        } finally {
            file.delete()
        }
    }

    @Test
    fun tapTraceIsLocalStagesOnly() {
        TelegramTapTrace.begin(1_000L)
        TelegramTapTrace.mark("ready", 1_012L)
        TelegramTapTrace.mark("ready", 9_000L)
        TelegramTapTrace.mark("message", 1_040L)
        TelegramTapTrace.mark("request", 1_090L)
        TelegramTapTrace.mark("byte", 1_400L)
        val waiting = TelegramTapTrace.line()
        assertEquals("会话 12 · 消息 40 · 请求 90 · 首字节 400 · 开流 … · 读取 … · 尺寸 … · 首帧 … (ms)", waiting)
        TelegramTapTrace.mark("frame", 1_900L)
        val done = TelegramTapTrace.line()
        assertEquals("会话 12 · 消息 40 · 请求 90 · 首字节 400 · 开流 … · 读取 … · 尺寸 … · 首帧 900 (ms)", done)
        assertFalse(done.contains("api"))
        assertFalse(done.contains("session"))
        assertFalse(done.contains("http"))
        assertFalse(done.contains("/"))
        TelegramTapTrace.begin(0L)
    }
}
