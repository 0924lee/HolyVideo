package com.holyvideo.app.leepark

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/**
 * 动图/GIF 渲染：API 28+ 用 ImageDecoder 解码为 AnimatedImageDrawable 并通过 ImageView 播放；
 * 低版本或加载失败回退 ParkCover 静态展示。仅访问 http/https URL，读取上限 12MB。
 */
@Composable
fun ParkAnimatedGif(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    if ((Build.VERSION.SDK_INT < 28) || !(url.startsWith("https://") || url.startsWith("http://"))) {
        ParkCover(url, modifier, placeholder = "动图", contentScale = contentScale)
        return
    }
    val context = LocalContext.current
    var drawable by remember(url) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(url) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.instanceFollowRedirects = true
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        require(out.size() + n <= 12 * 1024 * 1024) { "动图超过大小限制" }
                        out.write(buf, 0, n)
                    }
                    val source = if (Build.VERSION.SDK_INT >= 28) {
                        android.graphics.ImageDecoder.createSource(ByteBuffer.wrap(out.toByteArray()))
                    } else null
                    if (Build.VERSION.SDK_INT >= 28 && source != null) {
                        android.graphics.ImageDecoder.decodeDrawable(source)
                    } else null
                }
            }.getOrNull()
        }
        drawable = loaded
    }
    val current = drawable
    if (current == null) {
        ParkCover(url, modifier, placeholder = "动图", contentScale = contentScale)
        return
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            android.widget.ImageView(ctx).apply {
                scaleType = if (contentScale == ContentScale.Crop) {
                    android.widget.ImageView.ScaleType.CENTER_CROP
                } else {
                    android.widget.ImageView.ScaleType.FIT_CENTER
                }
                setImageDrawable(current)
            }
        },
        update = { view ->
            if (view.drawable !== current) view.setImageDrawable(current)
            if (Build.VERSION.SDK_INT >= 28) {
                (current as? AnimatedImageDrawable)?.let { anim ->
                    runCatching { if (!anim.isRunning) anim.start() }
                }
            }
        },
    )
}
