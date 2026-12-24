package com.holyvideo.app.ui.compose

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.compose.effect.BgEffectBackground
import com.holyvideo.app.ui.compose.effect.OS3_BG_FRAG
import top.yukonga.miuix.kmp.material.RuntimeShader
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported

/** True when the about page is driving a per-frame loop. A zero duration scale leaves this false. */
internal var aboutBackdropPlaying: Boolean = true

/** True when the OS3 shader path is the one composed. */
internal var aboutBackdropShader: Boolean = false

internal fun aboutUsesShader(sdk: Int, supported: Boolean, created: Boolean): Boolean =
    sdk >= Appearance.BLUR_SDK && supported && created

/** Animator duration scale of 0 is the system "remove animations" switch. */
internal fun aboutFrameLoopRuns(durationScale: Float): Boolean = durationScale > 0f

internal fun animatorDurationScale(context: Context): Float {
    return runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }.getOrDefault(1f)
}

internal fun os3ShaderCreates(): Boolean = runCatching {
    RuntimeShader(OS3_BG_FRAG)
}.isSuccess

@Composable
internal fun AboutBackdrop(dark: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val playing = remember(context) { aboutFrameLoopRuns(animatorDurationScale(context)) }
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> resumed = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val activePlaying = playing && resumed
    val probe = remember {
        if (Build.VERSION.SDK_INT >= Appearance.BLUR_SDK && isRuntimeShaderSupported()) {
            runCatching { RuntimeShader(OS3_BG_FRAG) }.getOrNull()
        } else {
            null
        }
    }
    val shader = aboutUsesShader(Build.VERSION.SDK_INT, isRuntimeShaderSupported(), probe != null)
    aboutBackdropPlaying = activePlaying
    aboutBackdropShader = shader
    if (!shader) {
        AboutWash(dark = dark, playing = activePlaying, modifier = modifier)
        return
    }
    BgEffectBackground(
        dynamicBackground = activePlaying,
        isDarkTheme = dark,
        isFullSize = true,
        modifier = modifier,
        runtimeShader = probe,
        content = {},
    )
}
