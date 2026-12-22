package com.holyvideo.app.leepark

import com.holyvideo.app.leepark.miuix3.DateRangePickerState
import com.holyvideo.app.leepark.miuix3.DisplayMode
import com.holyvideo.app.leepark.miuix3.ParkDialogEntry
import com.holyvideo.app.leepark.miuix3.ParkDialogHostState
import com.holyvideo.app.leepark.miuix3.ParkDialogKind
import com.holyvideo.app.leepark.miuix3.SelectableDates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Continue11LogicTest {
    private fun utc(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test
    fun calendarGridRangeSelectionAndMonthNavigation() {
        val allowed = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis != utc(2024, 2, 14)
        }
        val state = DateRangePickerState(
            initialSelectedStartDateMillis = utc(2024, 2, 3),
            initialSelectedEndDateMillis = utc(2024, 2, 10),
            yearRange = 2024..2025,
            initialDisplayMode = DisplayMode.Picker,
            selectableDates = allowed,
            initialDisplayedMonthMillis = utc(2024, 2, 1),
        )
        assertEquals(YearMonth.of(2024, 2), state.displayedMonth)
        assertEquals("2024-02-03", state.startText)
        assertEquals("2024-02-10", state.endText)

        // 已有完整范围时再次点击：开始新范围
        state.selectDate(utc(2024, 2, 5))
        assertEquals(utc(2024, 2, 5), state.selectedStartDateMillis)
        assertNull(state.selectedEndDateMillis)
        assertEquals("", state.endText)

        // 第二次点击晚于起点：形成正向区间；14 日被 selectableDates 禁用
        state.selectDate(utc(2024, 2, 14))
        assertNull(state.selectedEndDateMillis)
        state.selectDate(utc(2024, 2, 12))
        assertEquals(utc(2024, 2, 12), state.selectedEndDateMillis)

        // 仅有起点时点击更早日期：反向形成区间
        state.selectDate(utc(2024, 2, 6))
        assertEquals(utc(2024, 2, 6), state.selectedStartDateMillis)
        assertNull(state.selectedEndDateMillis)
        state.selectDate(utc(2024, 2, 1))
        assertEquals(utc(2024, 2, 1), state.selectedStartDateMillis)
        assertEquals(utc(2024, 2, 6), state.selectedEndDateMillis)

        // 范围外年份与月份导航边界
        state.selectDate(utc(2023, 12, 31))
        assertEquals(utc(2024, 2, 1), state.selectedStartDateMillis)
        state.selectDate(utc(2025, 1, 1))
        assertEquals(utc(2025, 1, 1), state.selectedStartDateMillis)
        assertNull(state.selectedEndDateMillis)
        state.selectDate(utc(2024, 12, 31))
        assertEquals(utc(2024, 12, 31), state.selectedStartDateMillis)
        assertEquals(utc(2025, 1, 1), state.selectedEndDateMillis)

        assertTrue(state.canGoPrevious())
        state.previousMonth()
        assertEquals(YearMonth.of(2024, 1), state.displayedMonth)
        assertFalse(state.canGoPrevious())
        state.previousMonth()
        assertEquals(YearMonth.of(2024, 1), state.displayedMonth)
        repeat(3) { state.nextMonth() }
        assertEquals(YearMonth.of(2024, 4), state.displayedMonth)
        repeat(30) { state.nextMonth() }
        assertEquals(YearMonth.of(2025, 12), state.displayedMonth)
        assertFalse(state.canGoNext())
        state.previousMonth()
        assertEquals(YearMonth.of(2025, 11), state.displayedMonth)
        assertTrue(state.canGoPrevious())
    }

    @Test
    fun dialogEntryDragAndHostLifecycleState() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val host = ParkDialogHostState(scope)
        val sheet = ParkDialogEntry(host.nextId(), ParkDialogKind.Sheet, host)
        val center = ParkDialogEntry(host.nextId(), ParkDialogKind.Center, host)
        host.entries.add(sheet)
        host.entries.add(center)
        assertEquals(2, host.entries.size)
        assertTrue(sheet.markClosing())
        assertFalse(sheet.markClosing())
        sheet.dragBy(-20f)
        assertEquals(0f, sheet.dragOffset, 0f)
        sheet.dragBy(120f)
        assertEquals(120f, sheet.dragOffset, 0f)
        host.remove(center)
        assertEquals(listOf(sheet), host.entries)
    }
}
