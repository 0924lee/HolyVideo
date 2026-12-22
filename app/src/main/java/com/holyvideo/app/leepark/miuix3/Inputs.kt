package com.holyvideo.app.leepark.miuix3

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField as FoundationBasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
    val borderColor = if (isError) colors.error else if (enabled) colors.outline else colors.outline.copy(alpha = 0.38f)
    val textColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, borderColor, shape)
                .clip(shape),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (label != null) {
                    CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                        Box(Modifier.padding(bottom = 2.dp)) {
                            val old = LocalTextStyle.current
                            CompositionLocalProvider(LocalTextStyle provides old.copy(fontSize = old.fontSize * 0.82f)) { label() }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (leadingIcon != null) {
                        CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                            Box(Modifier.padding(end = 8.dp)) { leadingIcon() }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) {
                            CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant.copy(alpha = 0.7f)) {
                                placeholder()
                            }
                        }
                        FoundationBasicTextField(
                            value = value,
                            onValueChange = onValueChange,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = enabled,
                            readOnly = readOnly,
                            textStyle = LocalTextStyle.current.merge(textStyle).copy(color = textColor),
                            keyboardOptions = keyboardOptions,
                            keyboardActions = keyboardActions,
                            singleLine = singleLine,
                            maxLines = maxLines,
                            minLines = minLines,
                            visualTransformation = visualTransformation,
                            cursorBrush = SolidColor(colors.primary),
                        )
                    }
                    if (trailingIcon != null) {
                        CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                            Box(Modifier.padding(start = 8.dp)) { trailingIcon() }
                        }
                    }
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
    MiuixSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled && onCheckedChange != null,
    )
}

@Composable
fun Checkbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val active = enabled && onCheckedChange != null
    Box(
        modifier = modifier.size(48.dp).clickable(enabled = active, role = Role.Checkbox) { onCheckedChange?.invoke(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        val bg = when {
            checked && active -> colors.primary
            checked -> colors.onSurface.copy(alpha = 0.38f)
            else -> Color.Transparent
        }
        val border = when {
            active -> colors.onSurfaceVariant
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
    val active = enabled && onClick != null
    Box(
        modifier = modifier.size(48.dp).clickable(enabled = active, role = Role.RadioButton) { onClick?.invoke() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = 2.dp.toPx()
            val color = when {
                !active -> colors.onSurface.copy(alpha = 0.38f)
                selected -> colors.primary
                else -> colors.onSurfaceVariant
            }
            drawCircle(color = color, style = Stroke(stroke))
            if (selected) drawCircle(color = color, radius = size.minDimension * 0.25f)
        }
    }
}

// ---------- Slider ----------

@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    MiuixSlider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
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
