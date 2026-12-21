package com.holyvideo.app.leepark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParkGeometryTest {
    @Test
    fun danmakuSchedulerDispatchesAcrossLanesAndMovesWithTime() {
        val scheduler = DanmakuScheduler()
        scheduler.configure(width = 800f, height = 400f, rowHeight = 40f)
        assertEquals(4, scheduler.laneCount)
        assertEquals(133.33333f, scheduler.speed, 0.01f)

        val entry = DanmakuEntry("a", "hello", 100f)
        scheduler.add(entry)
        assertTrue(scheduler.contains("a"))
        assertEquals(1, scheduler.active.size)
        assertEquals(800f, scheduler.active[0].x, 0.01f)
        // 重复 id 不再入队
        scheduler.add(entry)
        assertEquals(1, scheduler.active.size)

        scheduler.advance(1_000_000_000L)
        assertEquals(800f - 133.33333f, scheduler.active[0].x, 0.5f)

        // 走出左边界后清理
        scheduler.advance(8_000_000_000L)
        assertTrue(scheduler.active.isEmpty())
        assertFalse(scheduler.hasWork)
    }

    @Test
    fun danmakuSchedulerUsesLanesAndQueuesWhenFull() {
        val scheduler = DanmakuScheduler()
        scheduler.configure(width = 600f, height = 300f, rowHeight = 50f)
        // laneCount = 4? 300/50=6 -> clamp 4
        assertEquals(4, scheduler.laneCount)
        for (i in 0 until 5) scheduler.add(DanmakuEntry("id$i", "m$i", 120f))
        assertEquals(4, scheduler.active.size)
        assertEquals(setOf(0, 1, 2, 3), scheduler.active.map { it.lane }.toSet())
        assertTrue(scheduler.hasWork)

        // 尾端留出 gap 后才会复用轨道派发第 5 条（速度 100px/s，距离 120+28=148px ≈ 1.48s）
        scheduler.advance(1_600_000_000L)
        assertEquals(5, scheduler.active.size)
        // 第 5 条在 1.6s 才派发，需要再飞 720px（7.2s）；额外 8s 后全部出屏。
        scheduler.advance(8_000_000_000L)
        assertTrue(scheduler.active.isEmpty())
        assertFalse(scheduler.hasWork)
    }

    @Test
    fun danmakuSchedulerDropsStalePendingAndClears() {
        val scheduler = DanmakuScheduler()
        // 轨道很少且弹幕比画面宽：同一轨永远被占用，后续消息留在 pending。
        scheduler.configure(width = 100f, height = 40f, rowHeight = 40f)
        assertEquals(1, scheduler.laneCount)
        scheduler.add(DanmakuEntry("first", "wide", 500f))
        assertEquals(1, scheduler.active.size)
        scheduler.add(DanmakuEntry("second", "pending", 100f))
        assertEquals(1, scheduler.active.size)

        // 超过 maxWait(4s) 的待发消息被丢弃；第一条宽弹幕也仍在飞。
        scheduler.advance(4_100_000_000L)
        scheduler.advance(20_000_000_000L)
        assertEquals(0, scheduler.active.size)
        assertFalse(scheduler.hasWork)

        scheduler.add(DanmakuEntry("x", "x", 20f))
        scheduler.clear()
        assertFalse(scheduler.hasWork)
        assertTrue(scheduler.contains("x"))
        scheduler.clear(forget = true)
        assertFalse(scheduler.contains("x"))

        scheduler.configure(width = 800f, height = 400f, rowHeight = 40f)
        scheduler.add(DanmakuEntry("y", "y", 20f))
        scheduler.configure(width = 400f, height = 200f, rowHeight = 40f)
        assertFalse(scheduler.hasWork)
    }

    @Test
    fun readerSpreadsPairDualPagesAndRespectWideAndCover() {
        val aspects = mapOf(0 to 0.7, 1 to 0.7, 2 to 0.7, 3 to 2.0, 4 to 0.7, 5 to 0.7)
        val dual = buildReaderSpreads(6, aspects, dual = true, coverSingle = true)
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3), listOf(4, 5)), dual.map { it.pages })

        val noCover = buildReaderSpreads(6, aspects, dual = true, coverSingle = false)
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3), listOf(4, 5)), noCover.map { it.pages })

        val singles = buildReaderSpreads(4, aspects, dual = false, splitWide = false)
        assertEquals(listOf(listOf(0), listOf(1), listOf(2), listOf(3)), singles.map { it.pages })

        val ltrSplit = buildReaderSpreads(4, aspects, dual = false, splitWide = true, rtl = false)
        assertEquals(5, ltrSplit.size)
        assertEquals(ReaderSpread(listOf(3), SpreadHalf.LEFT), ltrSplit[3])
        assertEquals(ReaderSpread(listOf(3), SpreadHalf.RIGHT), ltrSplit[4])

        val rtlSplit = buildReaderSpreads(4, aspects, dual = false, splitWide = true, rtl = true)
        assertEquals(ReaderSpread(listOf(3), SpreadHalf.RIGHT), rtlSplit[3])
        assertEquals(ReaderSpread(listOf(3), SpreadHalf.LEFT), rtlSplit[4])

        assertEquals(0, readerSpreadIndexOf(dual, 0))
        assertEquals(1, readerSpreadIndexOf(dual, 2))
        assertEquals(2, readerSpreadIndexOf(dual, 3))
        assertEquals(3, readerSpreadIndexOf(dual, 5))
        assertEquals(3, readerSpreadIndexOf(rtlSplit, 3))
        assertEquals(0, readerSpreadIndexOf(emptyList(), 9))
    }

    @Test
    fun readerTapZonesMirrorForRtlAndScrollMode() {
        assertEquals(ReaderTapAction.PREV, readerTapAction(0.1f, 0.5f, vertical = false, rtl = false))
        assertEquals(ReaderTapAction.NEXT, readerTapAction(0.9f, 0.5f, vertical = false, rtl = false))
        assertEquals(ReaderTapAction.NEXT, readerTapAction(0.1f, 0.5f, vertical = false, rtl = true))
        assertEquals(ReaderTapAction.PREV, readerTapAction(0.9f, 0.5f, vertical = false, rtl = true))
        assertEquals(ReaderTapAction.MENU, readerTapAction(0.5f, 0.5f, vertical = false))
        assertEquals(ReaderTapAction.NEXT, readerTapAction(0.9f, 0.6f, vertical = true))
        assertEquals(ReaderTapAction.PREV, readerTapAction(0.1f, 0.2f, vertical = true))
        assertEquals(ReaderTapAction.MENU, readerTapAction(0.5f, 0.5f, vertical = true))
    }
}
