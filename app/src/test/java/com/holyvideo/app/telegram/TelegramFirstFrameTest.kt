package com.holyvideo.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramFirstFrameTest {
    @Test
    fun anOldPlayerCannotStampTheNewTap() {
        val first = TelegramTapTrace.begin(1_000L)
        TelegramTapTrace.mark(TelegramTapTrace.FRAME, first, 2_000L)
        val second = TelegramTapTrace.begin(5_000L)
        TelegramTapTrace.mark(TelegramTapTrace.FRAME, first, 5_100L)
        assertEquals(
            "准备 … · 等数据 … · 缓冲 … · 解码 … · 首帧 … · 总计 …",
            TelegramTapTrace.line(),
        )
        TelegramTapTrace.mark(TelegramTapTrace.PREPARE, second, 5_080L)
        TelegramTapTrace.mark(TelegramTapTrace.BYTE, second, 5_100L)
        TelegramTapTrace.mark(TelegramTapTrace.BUFFER, second, 5_180L)
        TelegramTapTrace.mark(TelegramTapTrace.DECODE, second, 5_200L)
        TelegramTapTrace.mark(TelegramTapTrace.FRAME, second, 5_250L)
        assertEquals(
            "准备 80ms · 等数据 20ms · 缓冲 80ms · 解码 20ms · 首帧 50ms · 总计 250ms",
            TelegramTapTrace.line(),
        )
        TelegramTapTrace.begin(0L)
    }

    @Test
    fun cachedBytesDoNotLookLikeADataWait() {
        val tap = TelegramTapTrace.begin(2_000L)
        TelegramTapTrace.mark(TelegramTapTrace.BYTE, tap, 2_000L)
        TelegramTapTrace.mark(TelegramTapTrace.PREPARE, tap, 2_150L)
        val line = TelegramTapTrace.line()
        assertTrue(line.contains("准备 150ms"))
        assertTrue(line.contains("等数据 0ms"))
        TelegramTapTrace.begin(0L)
    }

    @Test
    fun moovAtTheHeadStaysThereAndMoovAtTheTailIsWarmed() {
        val head = box("ftyp", ByteArray(8)) + box("moov", ByteArray(12)) + box("mdat", ByteArray(4))
        assertEquals(TelegramMoovHint.Place.HEAD, TelegramMoovHint.place(head))
        val tail = box("ftyp", ByteArray(8)) + box("mdat", ByteArray(32))
        assertEquals(TelegramMoovHint.Place.TAIL, TelegramMoovHint.place(tail))
        assertEquals(TelegramMoovHint.Place.UNKNOWN, TelegramMoovHint.place(box("ftyp", ByteArray(8))))
        assertEquals(TelegramMoovHint.Place.UNKNOWN, TelegramMoovHint.place(ByteArray(0)))
        val size = 9_000_000L
        assertEquals(size - TelegramStreamPlan.TAIL, TelegramStreamPlan.tailWarm(TelegramMoovHint.Place.TAIL, size, 0L))
        assertNull(TelegramStreamPlan.tailWarm(TelegramMoovHint.Place.HEAD, size, 0L))
        assertNull(TelegramStreamPlan.tailWarm(TelegramMoovHint.Place.UNKNOWN, size, 0L))
        assertNull(TelegramStreamPlan.tailWarm(TelegramMoovHint.Place.TAIL, size, size - TelegramStreamPlan.TAIL))
        assertNull(TelegramStreamPlan.tailWarm(TelegramMoovHint.Place.TAIL, TelegramStreamPlan.TAIL, 0L))
    }

    @Test
    fun startGateIsTheShortOfficialStartAndALongerRebuffer() {
        assertEquals(100, TelegramStartGate.PLAYBACK_MS)
        assertEquals(2_000, TelegramStartGate.REBUFFER_MS)
        assertTrue(TelegramStartGate.REBUFFER_MS - TelegramStartGate.PLAYBACK_MS >= 1_000)
        assertTrue(TelegramStartGate.appliesTo("holyvideo-tg://4"))
        assertFalse(TelegramStartGate.appliesTo("https://video.twimg.com/ext_tw_video/1/pu/vid/avc1.mp4"))
        assertFalse(TelegramStartGate.appliesTo(""))
    }

    @Test
    fun aLocalHeadReadDoesNotCancelTheTailAndAHoleDoes() {
        val file = java.nio.file.Files.createTempFile("tg-head", ".bin").toFile()
        try {
            file.writeBytes(ByteArray(8 * 1024) { 3 })
            val quiet = mutableListOf<Long>()
            val local = supply(file, 6_000_000L, quiet) { (file.length() - it).coerceAtLeast(0L) }
            val reader = TelegramStreamReader(local)
            val buffer = ByteArray(64)
            assertEquals(64, reader.read(buffer, 0, 64, 1_000))
            reader.close()
            assertTrue(quiet.isEmpty())

            var visible = false
            val holes = mutableListOf<Long>()
            val missing = supply(file, 6_000_000L, holes) { if (visible) file.length() else 0L }
            missing.onArm = { visible = true }
            val again = TelegramStreamReader(missing)
            assertEquals(64, again.read(buffer, 0, 64, 1_000))
            again.close()
            assertEquals(listOf(0L), holes)
        } finally {
            file.delete()
        }
    }

    private fun supply(
        file: java.io.File,
        size: Long,
        gaps: MutableList<Long>,
        available: (Long) -> Long,
    ): ArmSupply {
        return ArmSupply(file, size, gaps, available)
    }

    private class ArmSupply(
        private val file: java.io.File,
        private val size: Long,
        private val gaps: MutableList<Long>,
        private val available: (Long) -> Long,
    ) : TelegramByteSupply {
        var onArm: () -> Unit = {}

        override fun localBytes(position: Long): Long = available(position)

        override fun path(): String = file.absolutePath

        override fun length(): Long = size

        override fun complete(): Boolean = false

        override fun onGap(position: Long) {
            gaps += position
            onArm()
        }

        override fun awaitBytes(position: Long, waitMs: Long): Long = localBytes(position)
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        val out = ByteArray(size)
        out[0] = (size ushr 24).toByte()
        out[1] = (size ushr 16).toByte()
        out[2] = (size ushr 8).toByte()
        out[3] = size.toByte()
        type.encodeToByteArray().copyInto(out, 4)
        payload.copyInto(out, 8)
        return out
    }
}
