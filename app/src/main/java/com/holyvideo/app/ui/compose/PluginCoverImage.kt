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
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.plugin.PluginCover
import com.holyvideo.app.plugin.PluginCoverChain
import com.holyvideo.app.plugin.PluginCoverImages
import com.holyvideo.app.plugin.PluginCoverModel
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class PluginPaint(val bitmap: ImageBitmap, val fromMemory: Boolean)

@Composable
internal fun rememberPluginBitmap(
    catalogId: String,
    url: String,
    reload: Int = 0,
    onFailed: () -> Unit = {},
    size: Pair<Int, Int> = 720 to 720,
): ImageBitmap? = rememberPluginPaint(catalogId, listOf(url), reload, onFailed, size)?.bitmap

@Composable
internal fun rememberPluginBitmap(
    catalogId: String,
    urls: List<String>,
    reload: Int = 0,
    onFailed: () -> Unit = {},
    size: Pair<Int, Int> = 720 to 720,
): ImageBitmap? = rememberPluginPaint(catalogId, urls, reload, onFailed, size)?.bitmap

@Composable
internal fun rememberPluginPaint(
    catalogId: String,
    urls: List<String>,
    reload: Int = 0,
    onFailed: () -> Unit = {},
    size: Pair<Int, Int> = 720 to 720,
): PluginPaint? {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var image by remember(catalogId, urls, reload, size) { mutableStateOf<PluginPaint?>(null) }
    var attempt by remember(catalogId, urls, reload, size) { mutableIntStateOf(0) }
    LaunchedEffect(catalogId, urls, reload, size, attempt) {
        val allowed = urls.map { it.trim() }.filter { PluginCover.allowed(it) }.distinct()
        if (allowed.isEmpty()) {
            image = null
            if (urls.any { it.isNotBlank() }) onFailed()
            return@LaunchedEffect
        }
        val generation = app.repository.plugins.coverGeneration(catalogId)
        val painted = PluginCoverChain.first(allowed) { url ->
            val result = PluginCoverImages.loader(context).execute(
                pluginCoverRequest(context, catalogId, url, generation, size.first, size.second),
            )
            val decoded = (result.image?.asDrawable(context.resources) as? BitmapDrawable)?.bitmap
            val bitmap = decoded?.takeIf { it.width > 0 && it.height > 0 }?.asImageBitmap()
            if (bitmap == null) {
                null
            } else {
                val fromMemory = (result as? SuccessResult)?.dataSource == DataSource.MEMORY_CACHE
                PluginPaint(bitmap, fromMemory)
            }
        }
        if (painted != null) {
            image = painted
        } else if (allowed.size == 1 && attempt < 1) {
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
    PluginCoverBox(catalogId, listOf(url), modifier, contentScale)
}

@Composable
internal fun PluginCoverBox(
    catalogId: String,
    urls: List<String>,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val painted = rememberPluginPaint(catalogId, urls)
    val bitmap = painted?.bitmap
    val fade = remember(bitmap) { Animatable(0f) }
    LaunchedEffect(bitmap, painted?.fromMemory) {
        when {
            bitmap == null -> fade.snapTo(0f)
            painted.fromMemory -> fade.snapTo(1f)
            else -> fade.animateTo(1f, tween(180))
        }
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

internal fun pluginCoverRequest(
    context: android.content.Context,
    catalogId: String,
    url: String,
    generation: String,
    width: Int = 360,
    height: Int = width,
): ImageRequest {
    val key = PluginCover.cacheKey(catalogId, url, generation)
    return ImageRequest.Builder(context)
        .data(PluginCoverModel(catalogId, url, generation))
        .memoryCacheKey("$key#$width" + "x" + height)
        .diskCacheKey(key)
        .size(width, height)
        .allowHardware(false)
        .build()
}
