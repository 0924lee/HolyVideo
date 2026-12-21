package com.holyvideo.app.leepark

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

/**
 * 阅读器/相册胶片条的独立降采样缩略图（内存 LRU，按 file:mtime:reqSize 缓存）。
 * 纯逻辑 [sampleSize] 与 [decode] 可单测；不把整张缓存页解码进缩略图。
 */
object ParkThumbnails {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    /** 在保证短边 >= reqSize 的前提下选择最大 2 的幂 inSampleSize。 */
    fun sampleSize(width: Int, height: Int, reqSize: Int = 160): Int {
        if (width <= 0 || height <= 0 || reqSize <= 0) return 1
        val target = reqSize.coerceAtLeast(1)
        var sample = 1
        while (minOf(width, height) / (sample * 2) >= target) sample *= 2
        return sample
    }

    fun decode(path: String, reqSize: Int = 160): Bitmap? {
        val file = File(path)
        if (!file.isFile) return null
        val key = "${file.absolutePath}:${file.lastModified()}:$reqSize"
        cache.get(key)?.let { return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val sample = sampleSize(bounds.outWidth, bounds.outHeight, reqSize)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = runCatching { BitmapFactory.decodeFile(path, options) }.getOrNull() ?: return null
        cache.put(key, bitmap)
        return bitmap
    }
}

@Composable
fun ParkLocalThumb(
    path: String?,
    modifier: Modifier = Modifier,
    reqSize: Int = 160,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: String = "",
) {
    val colors = MiuixTheme.colorScheme
    var bitmap by remember(path, reqSize) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path, reqSize) {
        val target = path
        bitmap = if (target.isNullOrBlank()) null else withContext(Dispatchers.IO) { ParkThumbnails.decode(target, reqSize) }
    }
    Box(modifier.background(colors.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        } else if (placeholder.isNotBlank()) {
            Text(placeholder, color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 1)
        }
    }
}
