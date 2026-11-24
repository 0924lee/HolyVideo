package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.holyvideo.app.shell.Appearance
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * The catalog composition publishes its layer. The resident bar, a second
 * ComposeView drawn above the sliding shell, reads it. Play does not sample
 * this layer: the video is a TextureView, and this object only carries the
 * catalog GraphicsLayer.
 */
class CatalogBackdropSlot {
    var backdrop by mutableStateOf<LayerBackdrop?>(null)
}

/**
 * Backdrop for the catalog pages. [rememberLayerBackdrop] is not called below
 * Android 13: miuix-blur's Android archive declares minSdk 33 and its blur path
 * is runtime shaders. Older devices keep a solid bar.
 */
@Composable
internal fun rememberCatalogBackdrop(): LayerBackdrop? {
    if (Build.VERSION.SDK_INT < Appearance.BLUR_SDK) return null
    return rememberLayerBackdrop()
}
