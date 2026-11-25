package com.holyvideo.app.telegram

import java.io.File
import java.nio.ByteBuffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramSmoothnessTest {
    @After
    fun tearDown() {
        TelegramTapTrace.begin(0L)
    }

    @Test
    fun theFirstPlayerReadIsNotHiddenBehindTheTdlibPrefix() {
        TelegramTapTrace.begin(1_000L)
        TelegramTapTrace.mark("ready", 1_002L)
        TelegramTapTrace.mark("message", 1_014L)
        TelegramTapTrace.mark("byte", 1_014L)
        TelegramTapTrace.mark("request", 1_017L)
        TelegramTapTrace.bind(7)
        TelegramTapTrace.mark("play", 1_020L)
        val head = ByteArray(64).also { "ftyp".toByteArray().copyInto(it, 4) }
        TelegramTapTrace.opened(99, 0L, 10_000_000L, 1_030L)
        TelegramTapTrace.read(99, 0L, 1L, head, 0, head.size, 1_031L)
        assertTrue(TelegramTapTrace.awaitingRead(7))
        TelegramTapTrace.opened(7, 0L, 10_000_000L, 1_200L)
        TelegramTapTrace.read(7, 0L, 300L * 1024L, head, 0, head.size, 1_250L)
        assertFalse(TelegramTapTrace.awaitingRead(7))
        TelegramTapTrace.opened(7, 9_500_000L, 10_000_000L, 1_300L)
        TelegramTapTrace.mark("size", 8_600L)
        TelegramTapTrace.detail("dim", "720x1280")
        val beforeFrame = TelegramTapTrace.line()
        assertEquals("会话 2 · 消息 14 · 请求 17 · 首字节 14 · 开流 200 · 读取 250 · 尺寸 7600 · 首帧 … (ms)", beforeFrame)
        TelegramTapTrace.mark("frame", 8_671L)
        val report = TelegramTapTrace.takeReport("frame")!!.toMap()
        assertEquals("250", report["read"])
        assertEquals("7600", report["size"])
        assertEquals("7671", report["frame"])
        assertEquals("20", report["play"])
        assertEquals("0K", report["offset"])
        assertEquals("300K", report["local"])
        assertEquals("mp4", report["fmt"])
        assertEquals("720x1280", report["dim"])
        assertEquals("2", report["opens"])
        assertEquals("1", report["tail"])
        assertNull(TelegramTapTrace.takeReport("left"))
        val text = report.values.joinToString(" ")
        assertFalse(text.contains("/"))
        assertFalse(text.contains("http"))
    }

    @Test
    fun containerIsReadFromTheFirstBytesOnly() {
        assertEquals("mp4", TelegramTapTrace.container(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()), 0, 8))
        assertEquals("mkv", TelegramTapTrace.container(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), 0, 4))
        assertEquals("ts", TelegramTapTrace.container(byteArrayOf(0x47, 0, 0, 0), 0, 4))
        assertEquals("other", TelegramTapTrace.container(byteArrayOf(1, 2, 3), 0, 3))
        assertEquals("other", TelegramTapTrace.container(byteArrayOf(1, 2, 3), 2, 4))
    }

    @Test
    fun sideLoadsWaitForTheHeadNotJustALocalPath() {
        assertTrue(TelegramSideLoad.shouldWait(7, complete = false, readableAtCursor = 4_096L, opening = false, headReady = false))
        assertFalse(TelegramSideLoad.shouldWait(7, complete = false, readableAtCursor = 4_096L, opening = false, headReady = true))
        assertFalse(TelegramSideLoad.shouldWait(7, complete = true, readableAtCursor = 0L, opening = false, headReady = false))
        assertTrue(TelegramSideLoad.shouldWait(7, complete = false, readableAtCursor = 1L, opening = true, headReady = true))
        val order = mutableListOf<String>()
        var local = 0L
        fun consider(kind: String) {
            val headReady = local >= TelegramPlayback.START_PREFIX
            if (TelegramSideLoad.shouldWait(7, false, local, opening = false, headReady = headReady)) return
            order += "$kind@${local / 1024}K"
        }
        local = 4L * 1024
        consider("still")
        local = TelegramPlayback.START_PREFIX
        consider("still")
        assertEquals(listOf("still@256K"), order)
    }

    @Test
    fun aSeekWaitsForTheHeaderBeforeMovingTheCursor() {
        val size = 50_000_000L
        val head = TelegramPlayback.startPrefix(size)
        assertTrue(TelegramStreamPlan.headFirst(20_000_000L, size, readFromStart = false, headLocal = 8_000L, headNeed = head))
        assertFalse(TelegramStreamPlan.headFirst(20_000_000L, size, readFromStart = true, headLocal = 8_000L, headNeed = head))
        assertFalse(TelegramStreamPlan.headFirst(20_000_000L, size, readFromStart = false, headLocal = head, headNeed = head))
        assertFalse(TelegramStreamPlan.headFirst(size - 4_000L, size, readFromStart = false, headLocal = 0L, headNeed = head))
        assertFalse(TelegramStreamPlan.headFirst(0L, size, readFromStart = false, headLocal = 0L, headNeed = head))

        val cursor = mutableListOf<Long>()
        var headLocal = 8_000L
        fun open(position: Long, readFromStart: Boolean) {
            if (TelegramStreamPlan.headFirst(position, size, readFromStart, headLocal, head)) {
                headLocal = head
                cursor += 0L
            }
            TelegramStreamPlan.retarget(position, size, cursor.lastOrNull() ?: 0L, headLocal)?.let { cursor += it }
        }
        open(20_000_000L, readFromStart = false)
        assertEquals(listOf(0L, TelegramStreamPlan.alignDown(20_000_000L)), cursor)
    }

    @Test
    fun theMoovReadStartsTheCursorAtTheAskedByte() {
        val size = 80_000_000L
        val moov = size - 150_000L
        assertEquals(TelegramStreamPlan.alignDown(moov), TelegramStreamPlan.retarget(moov, size, 0L, 256L * 1024L))
        assertTrue(moov - TelegramStreamPlan.alignDown(moov) < TelegramStreamPlan.ALIGN)
        assertNull(TelegramStreamPlan.retarget(moov + 4_000L, size, TelegramStreamPlan.alignDown(moov), 64_000L))
    }

    @Test
    fun aNeighborFindsItsIndexAfterTheVideoBody() {
        val size = 30_000_000L
        val head = box("ftyp", 24) + boxHeader("mdat", size - 24 - 200_000L)
        val tail = TelegramMp4Layout.tailAfterMdat(reader(head), headLocal = 1_048_576L, fileSize = size)
        assertEquals(size - 200_000L, tail)
        val from = TelegramStreamPlan.alignDown(tail!!)
        assertEquals(size - from, TelegramMp4Layout.tailLimit(from, size, localAtFrom = 0L))
        assertNull(TelegramMp4Layout.tailLimit(from, size, localAtFrom = size - from))
        assertNull(TelegramMp4Layout.tailLimit(1_000_000L, size, localAtFrom = 0L))

        val faststart = box("ftyp", 24) + box("moov", 400) + boxHeader("mdat", size - 424)
        assertNull(TelegramMp4Layout.tailAfterMdat(reader(faststart), 1_048_576L, size))
        assertNull(TelegramMp4Layout.tailAfterMdat(reader(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0, 0, 0, 0)), 1_048_576L, size))

        val large = box("ftyp", 24) + ByteBuffer.allocate(16).putInt(1).put("mdat".toByteArray()).putLong(size - 24 - 90_000L).array()
        assertEquals(size - 90_000L, TelegramMp4Layout.tailAfterMdat(reader(large), 1_048_576L, size))
        assertNull(TelegramMp4Layout.tailAfterMdat(reader(box("ftyp", 24)), 16L, size))
    }

    @Test
    fun gridKeyStaysTheSameWhenTheCacheTouchesTheStill() {
        val dir = java.nio.file.Files.createTempDirectory("tg-key").toFile()
        try {
            val key = "-1005:11"
            val mini = TelegramThumbs.destination(dir, key, "jpg")
            mini.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(600))
            val miniKey = TelegramThumbPlan.coilKey(mini)
            val source = File(dir, "src.jpg").apply { writeBytes(ByteArray(20_000) { 3 }) }
            val still = File(TelegramThumbs.publishStill(dir, key, "jpg", source)!!)
            val stillKey = TelegramThumbPlan.coilKey(still)
            assertNotEquals(miniKey, stillKey)
            still.setLastModified(still.lastModified() - 3_600_000L)
            assertEquals(stillKey, TelegramThumbPlan.coilKey(still))
            val now = System.currentTimeMillis()
            assertFalse(TelegramThumbPlan.shouldTouch(now - 1_000L, now))
            assertTrue(TelegramThumbPlan.shouldTouch(now - TelegramThumbPlan.TOUCH_MS, now))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun box(type: String, size: Int): ByteArray =
        ByteBuffer.allocate(size).putInt(size).put(type.toByteArray(Charsets.US_ASCII)).array()

    private fun boxHeader(type: String, size: Long): ByteArray =
        ByteBuffer.allocate(8).putInt(size.toInt()).put(type.toByteArray(Charsets.US_ASCII)).array()

    private fun reader(bytes: ByteArray): (Long, Int) -> ByteArray? = { offset, length ->
        if (offset >= bytes.size) null else bytes.copyOfRange(offset.toInt(), minOf(bytes.size, offset.toInt() + length))
    }
}
