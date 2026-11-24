package com.holyvideo.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshNoticeTest {
    @Test
    fun leavingClearsAFinishedSummaryAndComingBackDoesNotRestoreIt() {
        val notice = RefreshNotice()
        val gen = notice.begin()
        notice.finish(gen, "成功 3，保留 0，失败 0，跳过 0。")
        assertEquals("成功 3，保留 0，失败 0，跳过 0。", notice.snapshot().second)
        assertFalse(notice.snapshot().first)
        assertTrue(notice.setVisible(false))
        assertEquals("", notice.snapshot().second)
        assertFalse(notice.setVisible(true))
        assertEquals("", notice.snapshot().second)
    }

    @Test
    fun leavingDuringARefreshKeepsProgressAndDoesNotCancelIt() {
        val notice = RefreshNotice()
        val gen = notice.begin()
        notice.progress(gen, "2/3 QueenGuider")
        assertFalse(notice.setVisible(false))
        val away = notice.snapshot()
        assertTrue(away.first)
        assertEquals("2/3 QueenGuider", away.second)
        notice.setVisible(true)
        assertEquals("2/3 QueenGuider", notice.snapshot().second)
        notice.finish(gen, "成功 1，保留 0，失败 0，跳过 0。")
        assertEquals("成功 1，保留 0，失败 0，跳过 0。", notice.snapshot().second)
    }

    @Test
    fun finishingWhileHiddenDoesNotRefillAfterReturning() {
        val notice = RefreshNotice()
        val gen = notice.begin()
        notice.progress(gen, "1/1 目录")
        notice.setVisible(false)
        notice.finish(gen, "成功 1，保留 0，失败 0，跳过 0。")
        assertEquals("", notice.snapshot().second)
        assertFalse(notice.snapshot().first)
        notice.setVisible(true)
        assertEquals("", notice.snapshot().second)
    }

    @Test
    fun anOlderFinishDoesNotWipeOrRefillANewerRun() {
        val notice = RefreshNotice()
        val first = notice.begin()
        val second = notice.begin()
        notice.progress(second, "1/1 新的")
        notice.finish(first, "成功 9，保留 0，失败 0，跳过 0。")
        assertTrue(notice.snapshot().first)
        assertEquals("1/1 新的", notice.snapshot().second)
        notice.setVisible(false)
        notice.finish(first, "成功 9，保留 0，失败 0，跳过 0。")
        assertEquals("1/1 新的", notice.snapshot().second)
        notice.finish(second, "成功 1，保留 0，失败 0，跳过 0。")
        assertEquals("", notice.snapshot().second)
    }

    @Test
    fun aResultStoredWhileAwayIsNotShownOnReturn() {
        val notice = RefreshNotice()
        val gen = notice.begin()
        notice.setVisible(false)
        notice.result(gen, "需要 X 登录后才能更新。")
        notice.idle(gen)
        assertEquals("", notice.snapshot().second)
        notice.setVisible(true)
        assertEquals("", notice.snapshot().second)
    }
}
