package com.holyvideo.app.leepark.miuix3

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField as FoundationBasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.Checkbox as MiuixCheckbox
import top.yukonga.miuix.kmp.basic.RadioButton as MiuixRadioButton
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch

// ---------- Text field ----------

@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    var focused by remember { mutableStateOf(false) }
    val floated = focused || value.isNotEmpty()
    val labelProgress by animateFloatAsState(
        targetValue = if (floated) 1f else 0f,
        animationSpec = tween(150),
        label = "outlinedLabelFloat",
    )
    val borderWidth = 0.8.dp
    val borderColor = when {
        isError -> colors.error
        focused -> colors.primary
        else -> Color.Transparent
    }
    val labelColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        isError -> colors.error
        focused -> colors.primary
        else -> colors.onSecondaryContainer
    }
    val textColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
    var labelWidthPx by remember { mutableIntStateOf(0) }
    var labelHeightPx by remember { mutableIntStateOf(0) }
    var containerHeightPx by remember { mutableIntStateOf(0) }
    var leadingWidthPx by remember { mutableIntStateOf(0) }
    val labelScale = 1f - 0.4f * labelProgress
    // 与宿主 HolyTextField 一致：未浮动上下 16dp、浮动上下 22dp，始终对称，文字在框内垂直居中。
    val verticalPad = if (label != null) lerp(16f, 22f, labelProgress).dp else 16.dp
    val baseStyle = LocalTextStyle.current.merge(textStyle)
    val innerFocusRequester = remember { FocusRequester() }
    val outerInteraction = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .then(
                if (enabled) Modifier.onFocusChanged {
                    if (it.isFocused) runCatching { innerFocusRequester.requestFocus() }
                }.focusTarget() else Modifier,
            )
            .clickable(interactionSource = outerInteraction, indication = null, enabled = enabled) {
                runCatching { innerFocusRequester.requestFocus() }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .onSizeChanged { containerHeightPx = it.height },
        ) {
            Canvas(Modifier.matchParentSize()) {
                val corner = 16.dp.toPx()
                drawRoundRect(
                    color = if (enabled) colors.secondaryContainer else colors.surfaceContainerHigh.copy(alpha = 0.5f),
                    cornerRadius = CornerRadius(corner, corner),
                )
                if (borderColor != Color.Transparent) {
                    val stroke = borderWidth.toPx()
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(corner, corner),
                        style = Stroke(stroke),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leadingIcon != null) {
                    CompositionLocalProvider(LocalContentColor provides if (isError) colors.error else colors.onSurfaceVariant) {
                        Box(Modifier.padding(end = 8.dp).onSizeChanged { leadingWidthPx = it.width }) { leadingIcon() }
                    }
                }
                // 文本/占位同一内容的垂直内边距上下相等，避免不对称 padding 造成文字偏上/偏下。
                Box(
                    modifier = Modifier.weight(1f).padding(vertical = verticalPad),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder != null && (floated || label == null)) {
                        CompositionLocalProvider(
                            LocalContentColor provides colors.onSurfaceVariant.copy(alpha = 0.65f),
                            LocalTextStyle provides baseStyle,
                        ) { placeholder() }
                    }
                    FoundationBasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(innerFocusRequester)
                            .onFocusChanged { focused = it.isFocused },
                        enabled = enabled,
                        readOnly = readOnly,
                        textStyle = baseStyle.copy(color = textColor),
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        singleLine = singleLine,
                        maxLines = maxLines,
                        minLines = minLines,
                        visualTransformation = visualTransformation,
                        cursorBrush = SolidColor(borderColor),
                    )
                }
                if (trailingIcon != null) {
                    CompositionLocalProvider(LocalContentColor provides if (isError) colors.error else colors.onSurfaceVariant) {
                        Box(Modifier.padding(start = 8.dp)) { trailingIcon() }
                    }
                }
            }
            if (label != null) {
                val labelTextStyle = baseStyle
                CompositionLocalProvider(
                    LocalContentColor provides labelColor,
                    LocalTextStyle provides labelTextStyle,
                ) {
                    Box(
                        modifier = Modifier
                            .onSizeChanged {
                                labelWidthPx = it.width
                                labelHeightPx = it.height
                            }
                            .graphicsLayer {
                                val floatX = 16.dp.toPx()
                                val restX = 16.dp.toPx() + if (leadingIcon != null) leadingWidthPx + 8.dp.toPx() else 0f
                                translationX = restX + (floatX - restX) * labelProgress
                                val h = containerHeightPx.takeIf { it > 0 }?.toFloat() ?: 56.dp.toPx()
                                val restY = (h - labelHeightPx) / 2f
                                val floatY = 4.dp.toPx()
                                translationY = restY + (floatY - restY) * labelProgress
                                scaleX = labelScale
                                scaleY = labelScale
                                transformOrigin = TransformOrigin(0f, 0f)
                                alpha = if (enabled) 1f else 0.38f
                            },
                    ) { label() }
                }
            }
        }
        if (supportingText != null) {
            CompositionLocalProvider(LocalContentColor provides if (isError) colors.error else colors.onSurfaceVariant) {
                Box(Modifier.padding(start = 16.dp, top = 4.dp)) {
                    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodySmall) { supportingText() }
                }
            }
        }
    }
}

@Composable
fun TextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) = OutlinedTextField(
    value, onValueChange, modifier, enabled, readOnly, label = label, placeholder = placeholder,
    visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
    keyboardActions = keyboardActions, singleLine = singleLine, maxLines = maxLines, minLines = minLines,
)

// ---------- Switch / Checkbox / Radio ----------

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // 与宿主 ToggleRow 同一个 HolySwitch：胶囊轨道、拉伸滑块和 400ms 动画。
    com.holyvideo.app.ui.compose.HolySwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
fun Checkbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // 宿主 Miuix 官方复选框，保留 onCheckedChange=null 时仅展示、不抢父行点击的行为。
    MiuixCheckbox(
        state = if (checked) ToggleableState.On else ToggleableState.Off,
        onClick = if (enabled && onCheckedChange != null) {
            { onCheckedChange(!checked) }
        } else null,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
fun RadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    MiuixRadioButton(
        selected = selected,
        onClick = if (enabled && onClick != null) onClick else null,
        modifier = modifier,
        enabled = enabled,
    )
}

// ---------- Slider ----------

data class SliderColors(
    val thumbColor: Color,
    val activeTrackColor: Color,
    val inactiveTrackColor: Color,
    val disabledThumbColor: Color,
    val disabledActiveTrackColor: Color,
    val disabledInactiveTrackColor: Color,
)

object SliderDefaults {
    @Composable
    fun colors(
        thumbColor: Color = MaterialTheme.colorScheme.primary,
        activeTrackColor: Color = MaterialTheme.colorScheme.primary,
        inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
        disabledThumbColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        disabledActiveTrackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        disabledInactiveTrackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
    ): SliderColors = SliderColors(
        thumbColor = thumbColor,
        activeTrackColor = activeTrackColor,
        inactiveTrackColor = inactiveTrackColor,
        disabledThumbColor = disabledThumbColor,
        disabledActiveTrackColor = disabledActiveTrackColor,
        disabledInactiveTrackColor = disabledInactiveTrackColor,
    )
}

private fun Modifier.sliderInput(
    enabled: Boolean,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)?,
    horizontalPaddingDp: Float = 0f,
): Modifier = if (!enabled) this else pointerInput(enabled, valueRange, steps, horizontalPaddingDp) {
    val inputScope = this
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val padPx = horizontalPaddingDp * density
        fun widthPx() = (inputScope.size.width.toFloat() - padPx * 2f).coerceAtLeast(1f)
        fun valueAt(x: Float): Float {
            val fraction = ((x - padPx) / widthPx()).coerceIn(0f, 1f)
            val raw = valueRange.start + fraction * (valueRange.endInclusive - valueRange.start)
            val snapped = if (steps > 0) {
                val intervals = steps + 1
                val stepSize = (valueRange.endInclusive - valueRange.start) / intervals
                valueRange.start + ((raw - valueRange.start) / stepSize).roundToInt().coerceIn(0, intervals) * stepSize
            } else raw
            return snapped.coerceIn(valueRange.start, valueRange.endInclusive)
        }
        onValueChange(valueAt(down.position.x))
        down.consume()
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            onValueChange(valueAt(change.position.x))
            change.consume()
        }
        onValueChangeFinished?.invoke()
    }
}

@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors? = null,
    thumb: (@Composable () -> Unit)? = null,
    track: (@Composable () -> Unit)? = null,
) {
    val safeValue = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val sliderSemantics = Modifier.semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(safeValue, valueRange, steps)
        if (!enabled) disabled()
        setProgress { target ->
            if (!enabled) return@setProgress false
            onValueChange(target.coerceIn(valueRange.start, valueRange.endInclusive))
            true
        }
    }
    if (thumb != null && track != null) {
        val latestChange by rememberUpdatedState(onValueChange)
        val latestFinished by rememberUpdatedState(onValueChangeFinished)
        val fraction = if (valueRange.endInclusive == valueRange.start) 0f
            else ((safeValue - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
        var containerWidth by remember { mutableIntStateOf(0) }
        var thumbWidth by remember { mutableIntStateOf(0) }
        Box(
            modifier = modifier
                .then(sliderSemantics)
                .heightIn(min = 48.dp)
                .onSizeChanged { containerWidth = it.width }
                .sliderInput(enabled, valueRange, steps, { latestChange(it) }, { latestFinished?.invoke() }),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { track() }
            Box(
                modifier = Modifier
                    .onSizeChanged { thumbWidth = it.width }
                    .graphicsLayer {
                        translationX = fraction * (containerWidth - thumbWidth).coerceAtLeast(0)
                    },
            ) { thumb() }
        }
        return
    }
    if (colors != null) {
        val latestChange by rememberUpdatedState(onValueChange)
        val latestFinished by rememberUpdatedState(onValueChangeFinished)
        val fraction = if (valueRange.endInclusive == valueRange.start) 0f
            else ((safeValue - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
        val thumbColor = if (enabled) colors.thumbColor else colors.disabledThumbColor
        val activeColor = if (enabled) colors.activeTrackColor else colors.disabledActiveTrackColor
        val inactiveColor = if (enabled) colors.inactiveTrackColor else colors.disabledInactiveTrackColor
        Canvas(
            modifier = modifier
                .then(sliderSemantics)
                .heightIn(min = 40.dp)
                .sliderInput(enabled, valueRange, steps, { latestChange(it) }, { latestFinished?.invoke() }, 10f),
        ) {
            val centerY = size.height / 2f
            val trackHeight = 4.dp.toPx()
            val thumbRadius = 10.dp.toPx().coerceAtMost(size.width / 2f)
            val startX = thumbRadius
            val endX = size.width - thumbRadius
            val trackWidth = (endX - startX).coerceAtLeast(0f)
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            if (trackWidth > 0f) {
                drawRoundRect(
                    color = inactiveColor,
                    topLeft = Offset(startX, centerY - trackHeight / 2f),
                    size = Size(trackWidth, trackHeight),
                    cornerRadius = radius,
                )
                val activeWidth = trackWidth * fraction
                if (activeWidth > 0f) {
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(startX, centerY - trackHeight / 2f),
                        size = Size(activeWidth, trackHeight),
                        cornerRadius = radius,
                    )
                }
            }
            drawCircle(color = thumbColor, radius = thumbRadius, center = Offset(startX + trackWidth * fraction, centerY))
        }
        return
    }
    MiuixSlider(
        value = safeValue,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
    )
}

// ---------- Chips ----------

data class FilterChipColors(
    val containerColor: Color,
    val labelColor: Color,
    val leadingIconColor: Color,
    val selectedContainerColor: Color,
    val selectedLabelColor: Color,
    val selectedLeadingIconColor: Color,
    val disabledContainerColor: Color,
    val disabledLabelColor: Color,
)

object FilterChipDefaults {
    // 宿主标签/筛选片：全圆角药丸、surfaceContainer / secondaryContainer 两态、无描边。
    val shape: Shape = CircleShape

    @Composable
    fun filterChipColors(
        containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
        labelColor: Color = MaterialTheme.colorScheme.onSurface,
        leadingIconColor: Color = MaterialTheme.colorScheme.onSurface,
        selectedContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
        selectedLabelColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedLeadingIconColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
        disabledContainerColor: Color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.5f),
        disabledLabelColor: Color = labelColor.copy(alpha = 0.38f),
    ) = FilterChipColors(
        containerColor, labelColor, leadingIconColor,
        selectedContainerColor, selectedLabelColor, selectedLeadingIconColor,
        disabledContainerColor, disabledLabelColor,
    )
}

@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    colors: FilterChipColors = FilterChipDefaults.filterChipColors(),
) {
    val container = if (!enabled) colors.disabledContainerColor else if (selected) colors.selectedContainerColor else colors.containerColor
    val content = if (!enabled) colors.disabledLabelColor else if (selected) colors.selectedLabelColor else colors.labelColor
    val icon = if (selected) colors.selectedLeadingIconColor else colors.leadingIconColor
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .background(container)
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides icon) { leadingIcon() }
        }
        CompositionLocalProvider(
            LocalContentColor provides content,
            LocalTextStyle provides MaterialTheme.typography.labelMedium,
        ) { label() }
        if (trailingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides content) { trailingIcon() }
        }
    }
}

@Composable
fun AssistChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(CircleShape)
            .background(colors.surfaceContainer)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) { leadingIcon() }
        }
        CompositionLocalProvider(
            LocalContentColor provides colors.onSurface,
            LocalTextStyle provides MaterialTheme.typography.labelMedium,
        ) { label() }
    }
}
