package com.holyvideo.app.ui.compose

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.plugin.PluginCover
import com.holyvideo.app.plugin.PluginCoverImages
import com.holyvideo.app.plugin.PluginCoverModel
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun rememberPluginBitmap(catalogId: String, url: String, reload: Int = 0, onFailed: () -> Unit = {}): ImageBitmap? {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var image by remember(catalogId, url, reload) { mutableStateOf<ImageBitmap?>(null) }
    var attempt by remember(catalogId, url, reload) { mutableIntStateOf(0) }
    LaunchedEffect(catalogId, url, reload, attempt) {
        if (url.isBlank()) {
            image = null
            return@LaunchedEffect
        }
        if (!PluginCover.allowed(url)) {
            image = null
            onFailed()
            return@LaunchedEffect
        }
        val generation = app.repository.plugins.coverGeneration(catalogId)
        val key = PluginCover.cacheKey(catalogId, url, generation)
        val result = PluginCoverImages.loader(context).execute(
            ImageRequest.Builder(context)
                .data(PluginCoverModel(catalogId, url, generation))
                .memoryCacheKey(key)
                .diskCacheKey(key)
                .size(720)
                .allowHardware(false)
                .build(),
        )
        val bitmap = (result.image?.asDrawable(context.resources) as? BitmapDrawable)?.bitmap
        if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
            image = bitmap.asImageBitmap()
        } else if (attempt < 1) {
            delay(350)
            attempt += 1
        } else {
            image = null
            onFailed()
        }
    }
    return image
}

@Composable
internal fun PluginCoverBox(
    catalogId: String,
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val bitmap = rememberPluginBitmap(catalogId, url)
    val fade = remember(bitmap) { Animatable(0f) }
    LaunchedEffect(bitmap) {
        if (bitmap != null) fade.animateTo(1f, tween(180)) else fade.snapTo(0f)
    }
    Box(modifier.background(MiuixTheme.colorScheme.surfaceContainer)) {
        if (bitmap != null) {
            Image(
                bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
                contentScale = contentScale,
            )
        }
    }
}

internal fun pluginCoverRequest(context: android.content.Context, catalogId: String, url: String, generation: String): ImageRequest {
    val key = PluginCover.cacheKey(catalogId, url, generation)
    return ImageRequest.Builder(context)
        .data(PluginCoverModel(catalogId, url, generation))
        .memoryCacheKey(key)
        .diskCacheKey(key)
        .size(360)
        .allowHardware(false)
        .build()
}
