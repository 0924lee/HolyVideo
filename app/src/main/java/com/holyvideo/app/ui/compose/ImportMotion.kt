package com.holyvideo.app.ui.compose

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.holyvideo.app.ui.animatorDurationScale

/** Same 220ms fade and height tween as the Telegram import steps. Scale 0 stays at 0. */
internal fun importMotionMs(scale: Float): Int = if (scale <= 0f) 0 else 220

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
