package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.holyvideo.app.shell.Appearance
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * The catalog composition publishes its layer. The resident bar, a second
 * ComposeView drawn above the sliding shell, reads it. Play does not sample
 * this layer: the video is a TextureView, and this object only carries the
 * catalog GraphicsLayer.
 *
 * [sampleEpoch] is the invalidation the backdrop draw is missing. Miuix stores
 * the consumer's layout coordinates and only redraws when that state changes.
 * Moving the shell with [android.view.View.setTranslationX] does not run
 * `onGloballyPositioned`, so a hardware display list keeps the sample from an
 * earlier translation. The draw lambda reads [sampleEpoch]. Bumping it marks
 * that draw dirty without rebuilding the blur shader and without reading pixels
 * back on the CPU.
 */
class CatalogBackdropSlot {
    var backdrop by mutableStateOf<LayerBackdrop?>(null)
    var sampleEpoch by mutableIntStateOf(0)
        private set

    fun advanceSample(redraw: Boolean) {
        if (redraw) sampleEpoch += 1
    }
}

/**
 * Backdrop for the self-built bar. [rememberLayerBackdrop] is not called below
 * Android 13: the blur path is runtime shaders. Older devices keep a solid bar.
 *
 * The recorded picture is only [placeholder]. The wash and the official glass
 * surfaces stay outside this layer, so the bar cannot sample them.
 */
@Composable
internal fun rememberCatalogBackdrop(placeholder: Color): LayerBackdrop? {
    if (Build.VERSION.SDK_INT < Appearance.BLUR_SDK) return null
    val fill by rememberUpdatedState(placeholder)
    return rememberLayerBackdrop(onDraw = { drawRect(fill) })
}

/**
 * Backdrop for official page glass. Records whatever composable wears
 * [top.yukonga.miuix.kmp.blur.layerBackdrop] with this instance, which is the wash.
 */
@Composable
internal fun rememberCatalogPageBackdrop(): LayerBackdrop? {
    if (Build.VERSION.SDK_INT < Appearance.BLUR_SDK) return null
    return rememberLayerBackdrop()
}
