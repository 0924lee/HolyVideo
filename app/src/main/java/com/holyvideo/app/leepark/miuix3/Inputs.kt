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
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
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
    val borderWidth = if (focused) 2.dp else 1.dp
    val borderColor = when {
        isError -> colors.error
        focused -> colors.primary
        !enabled -> colors.outline.copy(alpha = 0.38f)
        else -> colors.outline
    }
    val labelColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        isError -> colors.error
        focused -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val textColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
    var labelWidthPx by remember { mutableIntStateOf(0) }
    var labelHeightPx by remember { mutableIntStateOf(0) }
    var containerHeightPx by remember { mutableIntStateOf(0) }
    var leadingWidthPx by remember { mutableIntStateOf(0) }
    val labelScale = 1f - 0.25f * labelProgress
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
                val stroke = borderWidth.toPx()
                val left = stroke / 2f
                val top = stroke / 2f
                val right = size.width - stroke / 2f
                val bottom = size.height - stroke / 2f
                val corner = 12.dp.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
                if (label == null || labelProgress <= 0.02f || labelWidthPx <= 0) {
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(left, top),
                        size = Size(right - left, bottom - top),
                        cornerRadius = CornerRadius(corner),
                        style = Stroke(stroke),
                    )
                } else {
                    val floatX = 12.dp.toPx()
                    val gapLeft = (floatX - 4.dp.toPx()).coerceAtLeast(left + corner + 1f)
                    val fullGapWidth = labelWidthPx * labelScale + 8.dp.toPx()
                    val gapRight = (gapLeft + fullGapWidth * labelProgress)
                        .coerceAtMost(right - corner - 1f)
                    val path = Path()
                    path.moveTo(left + corner, top)
                    if (gapLeft > left + corner) path.lineTo(gapLeft, top)
                    if (gapRight < right - corner) {
                        path.moveTo(gapRight, top)
                        path.lineTo(right - corner, top)
                    } else {
                        path.moveTo(right - corner, top)
                    }
                    path.arcTo(Rect(right - 2 * corner, top, right, top + 2 * corner), -90f, 90f, false)
                    path.lineTo(right, bottom - corner)
                    path.arcTo(Rect(right - 2 * corner, bottom - 2 * corner, right, bottom), 0f, 90f, false)
                    path.lineTo(left + corner, bottom)
                    path.arcTo(Rect(left, bottom - 2 * corner, left + 2 * corner, bottom), 90f, 90f, false)
                    path.lineTo(left, top + corner)
                    path.arcTo(Rect(left, top, left + 2 * corner, top + 2 * corner), 180f, 90f, false)
                    drawPath(path = path, color = borderColor, style = Stroke(stroke))
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leadingIcon != null) {
                    CompositionLocalProvider(LocalContentColor provides if (isError) colors.error else colors.onSurfaceVariant) {
                        Box(Modifier.padding(end = 8.dp).onSizeChanged { leadingWidthPx = it.width }) { leadingIcon() }
                    }
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder != null && floated) {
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
                                val floatX = 12.dp.toPx()
                                val restX = 14.dp.toPx() + if (leadingIcon != null) leadingWidthPx + 8.dp.toPx() else 0f
                                translationX = restX + (floatX - restX) * labelProgress
                                val h = containerHeightPx.takeIf { it > 0 }?.toFloat() ?: 56.dp.toPx()
                                val restY = (h - labelHeightPx) / 2f
                                val floatY = -labelHeightPx * labelScale / 2f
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
                Box(Modifier.padding(start = 14.dp, top = 4.dp)) {
                    val old = LocalTextStyle.current
                    CompositionLocalProvider(LocalTextStyle provides old.copy(fontSize = old.fontSize * 0.82f)) { supportingText() }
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
    if (onCheckedChange != null) {
        MiuixSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
        )
        return
    }
    // Material3 用法：onCheckedChange=null 时通常由外层 toggleable 行处理点击。
    // 保持启用态视觉但不注册子级点击，避免吞掉父级行的切换事件。
    val colors = MaterialTheme.colorScheme
    val fraction by animateFloatAsState(if (checked) 1f else 0f, tween(160), label = "switchThumb")
    val trackColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.12f)
        checked -> colors.primary
        else -> colors.surfaceVariant
    }
    val thumbColor = when {
        !enabled -> colors.surface.copy(alpha = 0.6f)
        checked -> colors.onPrimary
        else -> colors.outline
    }
    Canvas(modifier.size(width = 52.dp, height = 32.dp)) {
        val trackH = 30.dp.toPx()
        val top = (size.height - trackH) / 2f
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, top),
            size = Size(size.width, trackH),
            cornerRadius = CornerRadius(trackH / 2f),
        )
        val thumbR = 11.dp.toPx()
        val startX = thumbR + 2.dp.toPx()
        val endX = size.width - thumbR - 2.dp.toPx()
        val cx = startX + (endX - startX) * fraction
        drawCircle(color = thumbColor, radius = thumbR, center = Offset(cx, size.height / 2f))
    }
}

@Composable
fun Checkbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val clickable = enabled && onCheckedChange != null
    Box(
        modifier = modifier.size(48.dp).clickable(enabled = clickable, role = Role.Checkbox) { onCheckedChange?.invoke(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        val bg = when {
            checked && enabled -> colors.primary
            checked -> colors.onSurface.copy(alpha = 0.38f)
            else -> Color.Transparent
        }
        val border = when {
            enabled -> colors.onSurfaceVariant
            else -> colors.onSurface.copy(alpha = 0.38f)
        }
        Canvas(Modifier.size(18.dp)) {
            val stroke = 2.dp.toPx()
            drawRoundRect(
                color = if (checked) bg else border,
                cornerRadius = CornerRadius(2.dp.toPx()),
                style = if (checked) androidx.compose.ui.graphics.drawscope.Fill else Stroke(stroke),
            )
            if (checked) {
                val path = Path().apply {
                    moveTo(size.width * 0.22f, size.height * 0.52f)
                    lineTo(size.width * 0.43f, size.height * 0.72f)
                    lineTo(size.width * 0.78f, size.height * 0.30f)
                }
                drawPath(path, colors.onPrimary, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
fun RadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val clickable = enabled && onClick != null
    Box(
        modifier = modifier.size(48.dp).clickable(enabled = clickable, role = Role.RadioButton) { onClick?.invoke() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = 2.dp.toPx()
            val color = when {
                !enabled -> colors.onSurface.copy(alpha = 0.38f)
                selected -> colors.primary
                else -> colors.onSurfaceVariant
            }
            drawCircle(color = color, style = Stroke(stroke))
            if (selected) drawCircle(color = color, radius = size.minDimension * 0.25f)
        }
    }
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
    val shape: Shape = RoundedCornerShape(8.dp)

    @Composable
    fun filterChipColors(
        containerColor: Color = Color.Transparent,
        labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
        leadingIconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
        selectedLabelColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedLeadingIconColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
        disabledContainerColor: Color = Color.Transparent,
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
            .then(if (selected && container.alpha == 0f) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape) else Modifier)
            .background(container)
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides icon) { leadingIcon() }
        }
        CompositionLocalProvider(LocalContentColor provides content) {
            val old = LocalTextStyle.current
            CompositionLocalProvider(LocalTextStyle provides old.copy(fontSize = old.fontSize * 0.9f)) { label() }
        }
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
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, colors.outline.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) { leadingIcon() }
        }
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            val old = LocalTextStyle.current
            CompositionLocalProvider(LocalTextStyle provides old.copy(fontSize = old.fontSize * 0.9f)) { label() }
        }
    }
}
