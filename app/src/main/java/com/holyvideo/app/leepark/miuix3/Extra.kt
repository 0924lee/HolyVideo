package com.holyvideo.app.leepark.miuix3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.PortraitSheet
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

// ---------- Swipe to dismiss ----------

enum class SwipeToDismissBoxValue { StartToEnd, EndToStart, Settled }

class SwipeToDismissBoxState internal constructor(
    private val confirmValueChange: (SwipeToDismissBoxValue) -> Boolean,
) {
    internal var offset by mutableStateOf(0f)
    internal var width by mutableStateOf(1)

    internal fun onDrag(delta: Float) {
        offset = (offset + delta).coerceIn(-width.toFloat(), width.toFloat())
    }

    internal fun onRelease(): Boolean {
        val threshold = width * 0.35f
        val target = when {
            offset < -threshold -> SwipeToDismissBoxValue.EndToStart
            offset > threshold -> SwipeToDismissBoxValue.StartToEnd
            else -> SwipeToDismissBoxValue.Settled
        }
        val accepted = target != SwipeToDismissBoxValue.Settled && confirmValueChange(target)
        if (!accepted) offset = 0f
        return accepted
    }
}

@Composable
fun rememberSwipeToDismissBoxState(
    initialValue: SwipeToDismissBoxValue = SwipeToDismissBoxValue.Settled,
    confirmValueChange: (SwipeToDismissBoxValue) -> Boolean = { true },
    positionalThreshold: (totalDistance: Float) -> Float = { it * 0.35f },
): SwipeToDismissBoxState = remember(confirmValueChange) { SwipeToDismissBoxState(confirmValueChange) }

@Composable
fun SwipeToDismissBox(
    state: SwipeToDismissBoxState,
    backgroundContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enableDismissFromStartToEnd: Boolean = true,
    enableDismissFromEndToStart: Boolean = true,
    content: @Composable () -> Unit,
) {
    val animatedOffset by androidx.compose.animation.core.animateFloatAsState(
        targetValue = state.offset,
        animationSpec = if (com.holyvideo.app.ui.compose.rememberAnimatorScale() > 0f) {
            androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 500f)
        } else {
            androidx.compose.animation.core.snap()
        },
        label = "swipeOffset",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(state, enableDismissFromStartToEnd, enableDismissFromEndToStart) {
                state.width = size.width
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        val allowed = (dragAmount > 0 && enableDismissFromStartToEnd) || (dragAmount < 0 && enableDismissFromEndToStart)
                        if (allowed) {
                            change.consume()
                            state.onDrag(dragAmount)
                        }
                    },
                    onDragEnd = { state.onRelease() },
                    onDragCancel = { state.offset = 0f },
                )
            },
    ) {
        if (kotlin.math.abs(animatedOffset) > 0.5f) {
            backgroundContent()
        }
        Box(Modifier.graphicsLayer { translationX = animatedOffset }) { content() }
    }
}

// ---------- Date range picker ----------

enum class DisplayMode { Picker, Input }

interface SelectableDates {
    fun isSelectableDate(utcTimeMillis: Long): Boolean = true
    fun isSelectableYear(year: Int): Boolean = true
}

class DateRangePickerState internal constructor(
    initialSelectedStartDateMillis: Long?,
    initialSelectedEndDateMillis: Long?,
    val yearRange: IntRange,
    initialDisplayMode: DisplayMode,
    val selectableDates: SelectableDates,
    initialDisplayedMonthMillis: Long? = null,
) {
    var selectedStartDateMillis by mutableStateOf(initialSelectedStartDateMillis)
        private set
    var selectedEndDateMillis by mutableStateOf(initialSelectedEndDateMillis)
        private set
    var startText by mutableStateOf(formatUtcDate(initialSelectedStartDateMillis))
        private set
    var endText by mutableStateOf(formatUtcDate(initialSelectedEndDateMillis))
        private set
    var displayMode by mutableStateOf(initialDisplayMode)

    var displayedMonth: YearMonth by mutableStateOf(initialMonth(initialDisplayedMonthMillis ?: initialSelectedStartDateMillis ?: initialSelectedEndDateMillis))
        private set

    private fun initialMonth(millis: Long?): YearMonth {
        val month = if (millis != null) {
            Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().let { YearMonth.of(it.year, it.monthValue) }
        } else {
            YearMonth.now()
        }
        val year = month.year.coerceIn(yearRange.first, yearRange.last)
        return YearMonth.of(year, month.monthValue)
    }

    internal fun previousMonth() {
        val next = displayedMonth.minusMonths(1)
        if (next.year >= yearRange.first) displayedMonth = next
    }

    internal fun nextMonth() {
        val next = displayedMonth.plusMonths(1)
        if (next.year <= yearRange.last) displayedMonth = next
    }

    internal fun canGoPrevious(): Boolean = displayedMonth.minusMonths(1).year >= yearRange.first
    internal fun canGoNext(): Boolean = displayedMonth.plusMonths(1).year <= yearRange.last

    /** 日历单击：首次或已有完整范围时开始新范围；仅设置起点时形成/反向形成区间。 */
    internal fun selectDate(utcTimeMillis: Long) {
        val dateMillis = utcTimeMillis.toUtcDayMillis()
        if (dateMillis !in rangeMillis() || !selectableDates.isSelectableDate(dateMillis)) return
        val start = selectedStartDateMillis
        val end = selectedEndDateMillis
        if (start == null || end != null) {
            selectedStartDateMillis = dateMillis
            selectedEndDateMillis = null
        } else if (dateMillis < start) {
            selectedStartDateMillis = dateMillis
            selectedEndDateMillis = start
        } else {
            selectedEndDateMillis = dateMillis
        }
        startText = formatUtcDate(selectedStartDateMillis)
        endText = formatUtcDate(selectedEndDateMillis)
    }

    fun updateStart(text: String) {
        startText = text
        val value = parseUtcDate(text)?.takeIf { selectableDates.isSelectableDate(it) && it in rangeMillis() }
        selectedStartDateMillis = value
        if (value != null && selectedEndDateMillis != null && selectedEndDateMillis!! < value) {
            selectedEndDateMillis = value
            endText = formatUtcDate(value)
        }
    }

    fun updateEnd(text: String) {
        endText = text
        val value = parseUtcDate(text)?.takeIf { selectableDates.isSelectableDate(it) && it in rangeMillis() }
        selectedEndDateMillis = value
        if (value != null && selectedStartDateMillis != null && selectedStartDateMillis!! > value) {
            selectedStartDateMillis = value
            startText = formatUtcDate(value)
        }
    }

    private fun rangeMillis(): LongRange {
        val start = LocalDate.of(yearRange.first, 1, 1).toEpochDay() * 86_400_000L
        val end = LocalDate.of(yearRange.last, 12, 31).toEpochDay() * 86_400_000L
        return start..end
    }
}

private fun Long.toUtcDayMillis(): Long =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() * 86_400_000L

private fun formatUtcDate(millis: Long?): String {
    if (millis == null) return ""
    return Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
}

private fun parseUtcDate(text: String): Long? = runCatching {
    val date = LocalDate.parse(text.trim())
    date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
}.getOrNull()

@Composable
fun rememberDateRangePickerState(
    initialSelectedStartDateMillis: Long? = null,
    initialSelectedEndDateMillis: Long? = null,
    yearRange: IntRange = 1900..2100,
    initialDisplayedMonthMillis: Long? = null,
    initialDisplayMode: DisplayMode = DisplayMode.Picker,
    selectableDates: SelectableDates = object : SelectableDates {},
): DateRangePickerState = remember {
    DateRangePickerState(
        initialSelectedStartDateMillis,
        initialSelectedEndDateMillis,
        yearRange,
        initialDisplayMode,
        selectableDates,
        initialDisplayedMonthMillis,
    )
}

@Composable
fun DatePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(16.dp),
    containerColor: androidx.compose.ui.graphics.Color = GroupedSurface.card(MiuixTheme.colorScheme),
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    content: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        BoxWithConstraints(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val cap = PortraitSheet.capDp(maxHeight.value.toInt(), PortraitSheet.PROMPT_CHROME_DP).dp
            MiuixCard(
                modifier = modifier.widthIn(max = 560.dp).fillMaxWidth(),
                colors = MiuixCardDefaults.defaultColors(color = containerColor, contentColor = colors.onSurface),
            ) {
                Column(Modifier.heightIn(max = cap).padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Box(Modifier.weight(1f, fill = false)) { content() }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (dismissButton != null) {
                            CompositionLocalProvider(LocalContentColor provides colors.onSurface) { dismissButton() }
                        }
                        CompositionLocalProvider(LocalContentColor provides colors.primary) { confirmButton() }
                    }
                }
            }
        }
    }
}

@Composable
fun DateRangePicker(
    state: DateRangePickerState,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val locale = Locale.getDefault()
    val firstWeekDay = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weekDays = remember(firstWeekDay) {
        (0L..6L).map { firstWeekDay.plus(it) }
    }
    val month = state.displayedMonth
    val firstOfMonth = remember(month) { month.atDay(1) }
    val daysInMonth = remember(month) { month.lengthOfMonth() }
    val leading = remember(firstOfMonth, firstWeekDay) {
        (firstOfMonth.dayOfWeek.value - firstWeekDay.value + 7) % 7
    }
    val start = state.selectedStartDateMillis
    val end = state.selectedEndDateMillis

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { state.previousMonth() },
                enabled = state.canGoPrevious(),
                modifier = Modifier.size(40.dp),
            ) { Text("‹", style = MaterialTheme.typography.headlineSmall) }
            Text(
                text = "${month.year}年${month.monthValue}月",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            IconButton(
                onClick = { state.nextMonth() },
                enabled = state.canGoNext(),
                modifier = Modifier.size(40.dp),
            ) { Text("›", style = MaterialTheme.typography.headlineSmall) }
        }
        Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            weekDays.forEach { day ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = day.getDisplayName(TextStyle.NARROW, locale),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        for (row in 0 until 6) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                for (col in 0 until 7) {
                    val dayNumber = row * 7 + col - leading + 1
                    if (dayNumber !in 1..daysInMonth) {
                        Box(Modifier.weight(1f).fillMaxHeight())
                    } else {
                        val date = month.atDay(dayNumber)
                        val millis = date.toEpochDay() * 86_400_000L
                        val enabled = date.year in state.yearRange && state.selectableDates.isSelectableDate(millis)
                        val isStart = start == millis
                        val isEnd = end == millis
                        val inRange = start != null && end != null && millis in start..end
                        val today = date == LocalDate.now()
                        val textColor = when {
                            !enabled -> colors.onSurface.copy(alpha = 0.38f)
                            isStart || isEnd -> colors.onPrimary
                            inRange -> colors.onSecondaryContainer
                            else -> colors.onSurface
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(
                                    if (inRange) colors.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                                )
                                .clickable(enabled = enabled) { state.selectDate(millis) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isStart || isEnd -> colors.primary
                                            else -> androidx.compose.ui.graphics.Color.Transparent
                                        },
                                    )
                                    .then(
                                        if (today && !isStart && !isEnd) Modifier.border(1.dp, colors.outline, CircleShape) else Modifier,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = dayNumber.toString(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = textColor,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (start != null || end != null) {
            val s = formatUtcDate(start).ifBlank { "未选择" }
            val e = formatUtcDate(end).ifBlank { "未选择" }
            Text(
                text = "$s – $e",
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
