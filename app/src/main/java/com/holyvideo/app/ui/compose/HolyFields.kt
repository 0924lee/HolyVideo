package com.holyvideo.app.ui.compose

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val SwitchEase = CubicBezierEasing(
    SwitchSquash.EASE_X1,
    SwitchSquash.EASE_Y1,
    SwitchSquash.EASE_X2,
    SwitchSquash.EASE_Y2,
)

private fun switchTravel() = tween<Float>(SwitchSquash.DURATION_MS, easing = SwitchEase)

/**
 * Miuix [TextField] plus a label that also lifts on focus, a primary glow, and
 * an error shake. The library label is left blank so it does not sit on top of
 * this one. An empty blurred field drops the label back.
 */
@Composable
internal fun HolyTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    shakeToken: Int = 0,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = MiuixTheme.colorScheme
    val focus = remember { MutableInteractionSource() }
    val focused by focus.collectIsFocusedAsState()
    val floated = FieldMotion.floated(focused, value)
    val place by animateFloatAsState(
        targetValue = if (floated) 1f else 0f,
        animationSpec = tween(FieldMotion.FLOAT_MS),
        label = "field-label",
    )
    val shake = remember { Animatable(0f) }
    LaunchedEffect(shakeToken) {
        if (shakeToken <= 0 || error.isNullOrBlank()) return@LaunchedEffect
        shake.snapTo(0f)
        shake.animateTo(1f, tween(FieldMotion.SHAKE_MS, easing = LinearEasing))
    }
    val showError = !error.isNullOrBlank()
    val tone = FieldMotion.tone(focused, showError)
    val border = when (tone) {
        FieldTone.Error -> colors.error
        FieldTone.Focus -> colors.primary
        FieldTone.Rest -> null
    }
    val shift = FieldMotion.shakeOffset(shake.value)
    Column(modifier.offset { IntOffset(shift.roundToInt(), 0) }) {
        Box(Modifier.fillMaxWidth()) {
            TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .fieldGlow(border)
                    .squircleBorder(
                        width = if (border != null) 0.8.dp else 0.dp,
                        color = border ?: colors.primary,
                        cornerRadius = TextFieldDefaults.CornerRadius,
                    ),
                insideMargin = DpSize(16.dp, lerp(16f, 22f, place).dp),
                colors = TextFieldDefaults.textFieldColors(
                    backgroundColor = colors.secondaryContainer,
                    labelColor = colors.onSecondaryContainer,
                    borderColor = colors.secondaryContainer,
                ),
                label = "",
                enabled = enabled,
                singleLine = singleLine,
                maxLines = maxLines,
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                interactionSource = focus,
                cursorBrush = SolidColor(border ?: colors.primary),
            )
            if (label.isNotEmpty()) {
                Text(
                    label,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 16.dp, end = 16.dp, top = lerp(14f, 3f, place).dp)
                        .fillMaxWidth(),
                    color = border ?: colors.onSecondaryContainer,
                    fontSize = lerp(17f, 10f, place).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showError) {
            Text(
                error.orEmpty(),
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, end = 4.dp),
                color = colors.error,
                style = MiuixTheme.textStyles.footnote1,
            )
        }
    }
}

private fun Modifier.fieldGlow(border: Color?): Modifier {
    if (border == null) return this
    val glow = border
    return drawBehind {
        val spread = 2.dp.toPx()
        drawRoundRect(
            color = glow.copy(alpha = 0.28f),
            topLeft = Offset(-spread, -spread),
            size = Size(size.width + spread * 2f, size.height + spread * 2f),
            cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx()),
        )
    }
}

/**
 * Capsule switch with the same track as Miuix, and a thumb that stretches
 * while it travels, overshoots the other way, then settles as a circle.
 */
@Composable
internal fun HolySwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val travel = remember { Animatable(if (checked) 1f else 0f) }
    var origin by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(checked, dragging) {
        if (dragging) return@LaunchedEffect
        origin = travel.value
        travel.animateTo(
            targetValue = if (checked) 1f else 0f,
            animationSpec = switchTravel(),
        )
    }
    val target = if (checked) 1f else 0f
    val thumb = if (checked) colors.onPrimary else colors.onSecondary
    val canToggle = enabled && onCheckedChange != null
    Box(
        modifier
            .size(49.dp, 28.dp)
            .clip(CircleShape)
            .drawBehind {
                val track = if (!enabled) {
                    colors.disabledSecondary
                } else {
                    Color(
                        SwitchTrack.mix(travel.value, colors.secondary.toArgb(), colors.primary.toArgb())
                            .toLong() and 0xFFFFFFFFL,
                    )
                }
                drawRect(track)
            }
            .then(
                if (canToggle) {
                    Modifier.toggleable(value = checked, enabled = true, role = Role.Switch, onValueChange = onCheckedChange)
                } else {
                    Modifier
                },
            )
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = canToggle,
                state = rememberDraggableState { delta ->
                    dragging = true
                    val span = with(density) { 21.dp.toPx() }.coerceAtLeast(1f)
                    scope.launch {
                        travel.snapTo((travel.value + delta / span).coerceIn(0f, 1f))
                    }
                },
                onDragStopped = {
                    val end = travel.value >= 0.5f
                    dragging = false
                    if (end != checked) {
                        onCheckedChange?.invoke(end)
                    } else {
                        origin = travel.value
                        travel.animateTo(if (checked) 1f else 0f, switchTravel())
                    }
                },
            ),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset {
                    androidx.compose.ui.unit.IntOffset(
                        lerp(4.dp.toPx(), 25.dp.toPx(), travel.value).roundToInt(),
                        0,
                    )
                }
                .graphicsLayer {
                    val scale = if (dragging) {
                        SwitchSquash.Scale(1f, 1f)
                    } else {
                        SwitchSquash.scaleDuring(origin, target, travel.value)
                    }
                    scaleX = scale.x
                    scaleY = scale.y
                }
                .size(20.dp)
                .background(thumb, CircleShape),
        )
    }
}

/**
 * Official [GlassTextField] for import pages. The error line sits under the
 * field. The field itself is not wrapped in another glass surface.
 */
@Composable
internal fun ImportGlassField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
) {
    val fieldModifier = Modifier
        .fillMaxWidth()
        .then(
            if (onFocusChange == null) Modifier
            else Modifier.onFocusChanged { onFocusChange(it.isFocused) },
        )
    Column(modifier) {
        if (trailingIcon == null) {
            GlassTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = fieldModifier,
                label = label,
                useLabelAsPlaceholder = true,
                enabled = enabled,
                singleLine = singleLine,
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
            )
        } else {
            GlassTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = fieldModifier,
                label = label,
                useLabelAsPlaceholder = true,
                enabled = enabled,
                singleLine = singleLine,
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                trailingIcon = trailingIcon,
            )
        }
        if (!error.isNullOrBlank()) {
            Text(
                error,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, end = 4.dp),
                color = MiuixTheme.colorScheme.error,
                style = MiuixTheme.textStyles.footnote1,
            )
        }
    }
}

/**
 * Import step button. Clicks move default to loading, then success or failure,
 * then back. A click during success or failure does nothing, so the states
 * never run backwards. [onClick] returns false when the field check refused
 * the step; the button stays on default so a shake can play instead.
 */
@Composable
internal fun GuideButton(
    label: String,
    successCopy: String,
    failureCopy: String,
    successPulse: Int,
    failurePulse: Int,
    onClick: () -> Boolean,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true,
    primary: Boolean = true,
    minHeight: Dp = ButtonDefaults.MinHeight,
    verticalPadding: Dp = 13.dp,
    onPhase: (GuidePhase) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    var state by remember { mutableStateOf(GuideButtonState()) }
    var holdUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(successPulse) {
        if (successPulse <= 0) return@LaunchedEffect
        val next = GuideButtonMotion.succeed(state, SystemClock.uptimeMillis())
        if (next.phase == GuidePhase.Success) {
            holdUntil = next.holdUntilMs
            state = next
        }
    }
    LaunchedEffect(failurePulse) {
        if (failurePulse <= 0) return@LaunchedEffect
        val next = GuideButtonMotion.fail(state, SystemClock.uptimeMillis())
        if (next.phase == GuidePhase.Failure) {
            holdUntil = next.holdUntilMs
            state = next
        }
    }
    LaunchedEffect(state.phase, holdUntil) {
        onPhase(state.phase)
        if (state.phase != GuidePhase.Success && state.phase != GuidePhase.Failure) return@LaunchedEffect
        val wait = (holdUntil - SystemClock.uptimeMillis()).coerceAtLeast(0L)
        kotlinx.coroutines.delay(wait)
        state = GuideButtonMotion.tick(state, holdUntil.coerceAtLeast(SystemClock.uptimeMillis()))
        onPhase(state.phase)
    }
    val background = when (state.phase) {
        GuidePhase.Default -> if (primary) colors.primary else colors.secondaryVariant
        GuidePhase.Loading -> (if (primary) colors.primary else colors.secondaryVariant).copy(alpha = 0.72f)
        // Miuix 0.9.4 has no success role. This fill is app-owned.
        GuidePhase.Success -> Color(0xFF2F9E62)
        GuidePhase.Failure -> colors.error
    }
    val animated by animateColorAsState(background, tween(GuideButtonMotion.COLOR_MS), label = "guide-fill")
    val on = if (primary || state.phase == GuidePhase.Success || state.phase == GuidePhase.Failure) {
        colors.onPrimary
    } else {
        colors.onSecondaryVariant
    }
    val tinted = state.phase != GuidePhase.Default
    top.yukonga.miuix.kmp.basic.Button(
        onClick = {
            if (state.phase != GuidePhase.Default || !enabled) return@Button
            if (!onClick()) return@Button
            state = GuideButtonMotion.click(state)
            onPhase(state.phase)
        },
        modifier = modifier,
        minHeight = minHeight,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = verticalPadding),
        enabled = state.phase == GuidePhase.Default && enabled,
        colors = if (primary || tinted) {
            ButtonDefaults.buttonColorsPrimary(
                color = animated,
                disabledColor = if (tinted) animated else colors.disabledPrimaryButton,
                contentColor = on,
                disabledContentColor = if (tinted) on else colors.disabledOnPrimaryButton,
            )
        } else {
            ButtonDefaults.buttonColors(
                color = animated,
                disabledColor = if (tinted) animated else colors.disabledSecondaryVariant,
                contentColor = on,
                disabledContentColor = if (tinted) on else colors.disabledOnSecondaryVariant,
            )
        },
    ) {
        when (state.phase) {
            GuidePhase.Loading -> InfiniteProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = on,
            )
            else -> Text(
                GuideButtonMotion.caption(state.phase, label, successCopy, failureCopy),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Drop parenthetical hint notes from field placeholders.
 * Keeps the leading prompt; removes both fullwidth and ASCII parentheses.
 */
internal fun stripHintParens(text: String): String {
    return text
        .replace(Regex("（[^）]*）"), "")
        .replace(Regex("\\([^)]*\\)"), "")
        .replace(Regex("\\s{2,}"), " ")
        .trim()
        .trimEnd('：', ':')
        .trim()
}
