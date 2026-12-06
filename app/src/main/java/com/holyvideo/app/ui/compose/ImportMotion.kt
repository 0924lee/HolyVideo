package com.holyvideo.app.ui.compose

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import com.holyvideo.app.ui.animatorDurationScale
import kotlin.math.roundToInt

/** Same 220ms clock as the Telegram import steps. Scale 0 stays at 0. */
internal fun importMotionMs(scale: Float): Int = if (scale <= 0f) 0 else 220

/**
 * Import-method handoff only. One and a half times [importMotionMs].
 * Form content, including [ImportFade], stays on the 220ms clock.
 * Scale 0 stays at 0. This is not the 1.7.91 page-transition clock.
 */
internal fun importSwitchMotionMs(scale: Float): Int = if (scale <= 0f) 0 else 330

/**
 * Opening crossfade inside [importSwitchMotionMs]. The height move uses the
 * whole 330ms. The fade stays the same fraction of that clock (135 / 330).
 */
private const val ImportSwitchFadeWindowMs = 135

private fun importRevealAlpha(fraction: Float, motion: Int): Float {
    if (motion <= 0) return 1f
    val window = ImportSwitchFadeWindowMs.toFloat() / motion.toFloat()
    return (fraction / window).coerceIn(0f, 1f)
}

@Composable
internal fun <T> ImportFade(
    target: T,
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { importMotionMs(animatorDurationScale(context)) }
    Column(modifier.fillMaxWidth().animateContentSize(tween(motion))) {
        AnimatedContent(
            targetState = target,
            transitionSpec = {
                if (motion == 0) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    fadeIn(tween(motion)) togetherWith fadeOut(tween(motion))
                }
            },
            label = label,
        ) { value ->
            Column(Modifier.fillMaxWidth()) { content(value) }
        }
    }
}

/**
 * One stage for every import method. Hidden forms stay composed and are
 * measured at their full height, but they are not placed, announced, or
 * clickable. A switch moves the stage height from the old full height to the
 * new one and crossfades. Children are measured with an unbounded height, so
 * the reveal does not reflow them at the in-between height.
 * Cards stay on the official glass card for the whole handoff.
 * Login and import still start only from the buttons inside each form.
 */
@Composable
internal fun ImportMethodStage(
    method: ImportMethod,
    x: @Composable () -> Unit,
    telegram: @Composable () -> Unit,
    pikpak: @Composable () -> Unit,
    file: @Composable () -> Unit,
    subscription: @Composable () -> Unit,
    website: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val motion = remember(context) { importSwitchMotionMs(animatorDurationScale(context)) }
    var fromMethod by remember { mutableStateOf(method) }
    var toMethod by remember { mutableStateOf(method) }
    var fraction by remember { mutableFloatStateOf(1f) }
    var revealing by remember { mutableStateOf(false) }
    if (toMethod != method) {
        fromMethod = toMethod
        toMethod = method
        fraction = 0f
        revealing = true
    }
    LaunchedEffect(toMethod) {
        if (!revealing) return@LaunchedEffect
        if (motion == 0) {
            fraction = 1f
        } else {
            val anim = Animatable(0f)
            anim.animateTo(1f, tween(motion)) { fraction = value }
        }
        fraction = 1f
        revealing = false
    }
    val progress = fraction
    val fade = importRevealAlpha(progress, motion)
    val fullHeight = remember { IntArray(ImportMethod.entries.size) }
    SubcomposeLayout(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
            .testTag("import-method-stage"),
    ) { constraints ->
        val width = when {
            constraints.maxWidth != Constraints.Infinity -> constraints.maxWidth
            else -> constraints.minWidth.coerceAtLeast(0)
        }
        val loose = Constraints(
            minWidth = width,
            maxWidth = width,
            minHeight = 0,
            maxHeight = Constraints.Infinity,
        )
        val placeable = ImportMethod.entries.associateWith { entry ->
            val selected = entry == toMethod
            val departing = entry == fromMethod && entry != toMethod && fade < 1f
            val shown = selected || departing
            subcompose(entry) {
                Layout(
                    content = {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = when {
                                        selected -> fade
                                        departing -> 1f - fade
                                        else -> 0f
                                    }
                                }
                                .then(if (selected) Modifier else Modifier.clearAndSetSemantics {}),
                        ) {
                            when (entry) {
                                ImportMethod.X -> x()
                                ImportMethod.Telegram -> telegram()
                                ImportMethod.PikPak -> pikpak()
                                ImportMethod.File -> file()
                                ImportMethod.Subscription -> subscription()
                                ImportMethod.Website -> website()
                            }
                        }
                    },
                ) { measurables, childConstraints ->
                    val child = measurables.first().measure(
                        childConstraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
                    )
                    fullHeight[entry.ordinal] = child.height
                    if (shown) {
                        layout(child.width, child.height) { child.place(0, 0) }
                    } else {
                        layout(child.width, 0) {}
                    }
                }
            }.first().measure(loose)
        }
        val fromHeight = fullHeight[fromMethod.ordinal]
        val toHeight = fullHeight[toMethod.ordinal]
        val height = (fromHeight + (toHeight - fromHeight) * progress).roundToInt().coerceAtLeast(0)
        layout(width, height) {
            val showFrom = fromMethod != toMethod && fade < 1f
            val fromOnTop = showFrom && (1f - fade) >= fade
            if (showFrom && !fromOnTop) placeable.getValue(fromMethod).place(0, 0)
            if (showFrom && fromOnTop) {
                placeable.getValue(toMethod).place(0, 0)
                placeable.getValue(fromMethod).place(0, 0)
            } else {
                placeable.getValue(toMethod).place(0, 0)
            }
        }
    }
}
