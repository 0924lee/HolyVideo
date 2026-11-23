package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.runtime.Composable
import com.holyvideo.app.shell.Appearance
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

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
