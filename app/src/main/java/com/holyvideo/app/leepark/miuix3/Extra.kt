package com.holyvideo.app.leepark.miuix3

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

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
        backgroundContent()
        Box(Modifier.graphicsLayer { translationX = state.offset }) { content() }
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
        val start = java.time.LocalDate.of(yearRange.first, 1, 1).toEpochDay() * 86_400_000L
        val end = java.time.LocalDate.of(yearRange.last, 12, 31).toEpochDay() * 86_400_000L
        return start..end
    }

    internal fun confirmIfValid() {
        if (startText.isBlank() && endText.isBlank()) {
            selectedStartDateMillis = null
            selectedEndDateMillis = null
        }
    }
}

private fun formatUtcDate(millis: Long?): String {
    if (millis == null) return ""
    return java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
}

private fun parseUtcDate(text: String): Long? = runCatching {
    val date = java.time.LocalDate.parse(text.trim())
    date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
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
    )
}

@Composable
fun DatePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(24.dp),
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        Column(
            modifier = modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(16.dp)
                .clip(shape)
                .background(containerColor)
                .padding(20.dp),
        ) {
            Box(Modifier.weight(1f, fill = false)) { content() }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

@Composable
fun DateRangePicker(
    state: DateRangePickerState,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("选择日期范围", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            state.startText, { state.updateStart(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("开始日期（YYYY-MM-DD）") },
            isError = state.startText.isNotBlank() && state.selectedStartDateMillis == null,
        )
        OutlinedTextField(
            state.endText, { state.updateEnd(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("结束日期（YYYY-MM-DD）") },
            isError = state.endText.isNotBlank() && state.selectedEndDateMillis == null,
        )
        Text(
            "可选年份 ${state.yearRange.first}–${state.yearRange.last}；UTC 日期按本地日期选择。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
