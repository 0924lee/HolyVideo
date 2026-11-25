package com.holyvideo.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class TelegramTapStartTest {
    @Test
    fun tailProbeDoesNotRequireTheMiddle() {
        val size = 4_000_000L
        val head = TelegramPlayback.START_PREFIX
        val tailNeed = size - 100L
        assertEquals(TelegramStreamPlan.alignDown(tailNeed), TelegramStreamPlan.retarget(tailNeed, size, 0L, head))
        val middle = 1_500_000L
        val jumped = TelegramStreamPlan.retarget(middle, size, 0L, head)
        assertEquals(TelegramStreamPlan.alignDown(middle), jumped)
        assertTrue(jumped!! > head)
        assertTrue(jumped < middle)
        assertNullWait(80_000L, size, head)

        val file = java.nio.file.Files.createTempFile("tg-stream", ".mp4").toFile()
        TelegramFiles.clear()
        val previous = TelegramFiles.onGap
        try {
            val bytes = ByteArray(size.toInt())
            bytes[0] = 'f'.code.toByte()
            bytes[1] = 't'.code.toByte()
            bytes[2] = 'y'.code.toByte()
            bytes[3] = 'p'.code.toByte()
            val mark = "moov".toByteArray()
            System.arraycopy(mark, 0, bytes, bytes.size - mark.size, mark.size)
            file.writeBytes(bytes)
            TelegramFiles.update(
                TelegramFileSnapshot(
                    fileId = 41,
                    path = file.absolutePath,
                    downloadOffset = 0L,
                    prefix = head,
                    expected = size,
                ),
            )
            TelegramFiles.update(
                TelegramFileSnapshot(
                    fileId = 41,
                    path = file.absolutePath,
                    downloadOffset = size - head,
                    prefix = head,
                    expected = size,
                ),
            )
            assertEquals(head, TelegramFiles.localBytes(41, 0L))
            assertEquals(head, TelegramFiles.localBytes(41, size - head))
            assertEquals(0L, TelegramFiles.localBytes(41, 800_000L))
            assertTrue(TelegramPlayback.canStart(TelegramFiles.peek(41)))

            val reader = TelegramStreamReader(TelegramFileSupply(41))
            val headBytes = ByteArray(4)
            reader.position = 0L
            assertEquals(4, reader.read(headBytes, 0, 4, 50))
            assertEquals("ftyp", String(headBytes))
            val tailBytes = ByteArray(4)
            reader.position = size - 4
            assertEquals(4, reader.read(tailBytes, 0, 4, 50))
            assertEquals("moov", String(tailBytes))
            assertEquals(0L, TelegramFiles.localBytes(41, 800_000L))

            TelegramFiles.onGap = { _, position ->
                val target = TelegramStreamPlan.retarget(position, size, 0L, TelegramFiles.localBytes(41, 0L))
                assertEquals(TelegramStreamPlan.alignDown(middle), target)
                TelegramFiles.notePrefix(41, target!!, TelegramStreamPlan.ALIGN)
            }
            reader.position = middle
            val sample = ByteArray(4)
            assertEquals(4, reader.read(sample, 0, 4, 1_000))
            assertEquals(0L, TelegramFiles.localBytes(41, 800_000L))
            reader.close()
        } finally {
            TelegramFiles.onGap = previous
            TelegramFiles.clear()
            file.delete()
        }
    }

    @Test
    fun missingBytesStayAnError() {
        val file = java.nio.file.Files.createTempFile("tg-hole", ".bin").toFile()
        TelegramFiles.clear()
        try {
            file.writeBytes(ByteArray(64 * 1024))
            TelegramFiles.update(
                TelegramFileSnapshot(fileId = 42, path = file.absolutePath, prefix = 1024, expected = 64L * 1024L),
            )
            val reader = TelegramStreamReader(object : TelegramByteSupply {
                override fun localBytes(position: Long) = if (position < 1024L) 1024L - position else 0L
                override fun path() = file.absolutePath
                override fun length() = file.length()
                override fun complete() = false
                override fun onGap(position: Long) = Unit
                override fun awaitBytes(position: Long, waitMs: Long) = 0L
            })
            reader.position = 4_000L
            assertThrows(IOException::class.java) {
                reader.read(ByteArray(8), 0, 8, 20)
            }
            reader.close()
        } finally {
            TelegramFiles.clear()
            file.delete()
        }
    }

    @Test
    fun anOlderTapCannotMoveTheDownload() {
        val gate = TelegramPlaybackGate()
        val first = gate.bump()
        val second = gate.bump()
        assertFalse(gate.isCurrent(first))
        assertTrue(gate.isCurrent(second))
        val started = mutableListOf<Int>()
        fun start(token: Long, fileId: Int) {
            if (!gate.isCurrent(token)) return
            if (!TelegramStreamPlan.allowsSeek(fileId, fileId)) return
            started += fileId
        }
        start(first, 1)
        start(second, 2)
        assertEquals(listOf(2), started)
        assertFalse(TelegramStreamPlan.allowsSeek(activeFileId = 2, requestFileId = 1))
        assertTrue(TelegramStreamPlan.allowsSeek(activeFileId = 2, requestFileId = 2))
    }

    @Test
    fun sameCursorDoesNotShrinkAndALaterPieceStays() {
        TelegramFiles.clear()
        try {
            TelegramFiles.update(TelegramFileSnapshot(fileId = 43, path = "/cache/a", prefix = 1_000, expected = 9_000))
            TelegramFiles.update(TelegramFileSnapshot(fileId = 43, path = "/cache/a", prefix = 100, expected = 9_000))
            assertEquals(1_000L, TelegramFiles.peek(43).prefix)
            assertEquals(1_000L, TelegramFiles.localBytes(43, 0L))
            TelegramFiles.update(
                TelegramFileSnapshot(
                    fileId = 43,
                    path = "/cache/a",
                    downloadOffset = 5_000L,
                    prefix = 200L,
                    expected = 9_000,
                ),
            )
            assertEquals(1_000L, TelegramFiles.localBytes(43, 0L))
            assertEquals(200L, TelegramFiles.localBytes(43, 5_000L))
            assertEquals(0L, TelegramFiles.localBytes(43, 2_000L))
            assertFalse(TelegramPlayback.canStart(TelegramFiles.peek(43)))
        } finally {
            TelegramFiles.clear()
        }
    }

    private fun assertNullWait(need: Long, fileSize: Long, have: Long) {
        assertNull(TelegramStreamPlan.retarget(need, fileSize, 0L, have))
    }
}
