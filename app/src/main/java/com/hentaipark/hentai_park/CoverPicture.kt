package com.hentaipark.hentai_park

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal val parkCoverContentScale = ContentScale.Crop

@Composable
internal fun CoverPicture(bitmap: Bitmap, title: String, blurRadius: Dp) {
    if (blurRadius == 0.dp || Build.VERSION.SDK_INT >= 31) {
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        val frame = Modifier.fillMaxSize()
        Image(image, title, if (blurRadius == 0.dp) frame else frame.blur(blurRadius), contentScale = parkCoverContentScale)
        return
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val radius = with(LocalDensity.current) { blurRadius.toPx() }
    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (size.width == 0 || size.height == 0) return@Box
        key(bitmap, size, radius) {
            val cover by produceState<Bitmap?>(null) {
                value = withContext(Dispatchers.Default) { blurCover(bitmap, size, radius) }
            }
            cover?.let { Image(it.asImageBitmap(), title, Modifier.fillMaxSize(), contentScale = parkCoverContentScale) }
        }
    }
}

// 保留整张封面的比例，在显示区内用小图滤波，仅把模糊后的像素交给界面。
private fun blurCover(source: Bitmap, size: IntSize, radius: Float): Bitmap {
    val scale = minOf(1f, 4f / radius, 400f / maxOf(size.width, size.height))
    val width = (size.width * scale).roundToInt().coerceAtLeast(1)
    val height = (size.height * scale).roundToInt().coerceAtLeast(1)
    val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    // 模糊封面同样按 cover 裁切铺满，不留下透明/黑边再被拉伸。
    val cover = maxOf(width.toFloat() / source.width, height.toFloat() / source.height)
    val cropW = (width / cover).coerceAtMost(source.width.toFloat())
    val cropH = (height / cover).coerceAtMost(source.height.toFloat())
    val left = (source.width - cropW) / 2f
    val top = (source.height - cropH) / 2f
    Canvas(output).drawBitmap(
        source,
        android.graphics.Rect(left.toInt(), top.toInt(), (left + cropW).toInt().coerceAtLeast(left.toInt() + 1), (top + cropH).toInt().coerceAtLeast(top.toInt() + 1)),
        RectF(0f, 0f, width.toFloat(), height.toFloat()),
        Paint(Paint.FILTER_BITMAP_FLAG),
    )
    val pixels = IntArray(width * height)
    val scratch = IntArray(pixels.size)
    output.getPixels(pixels, 0, width, 0, 0, width, height)
    val reach = (scale * radius).roundToInt().coerceAtLeast(1)
    repeat(3) {
        boxBlurPass(pixels, scratch, width, height, reach, transpose = false)
        boxBlurPass(scratch, pixels, width, height, reach, transpose = true)
    }
    output.setPixels(pixels, 0, width, 0, 0, width, height)
    return output
}

/**
 * One box-blur pass with a sliding window. It produces the same clamped-edge integer
 * averages as the old nested loop, including when the radius exceeds the line length.
 */
internal fun boxBlurPass(
    input: IntArray,
    result: IntArray,
    width: Int,
    height: Int,
    reach: Int,
    transpose: Boolean,
) {
    if (width <= 0 || height <= 0) return
    val across = if (transpose) height else width
    val lines = if (transpose) width else height
    val divisor = reach * 2 + 1
    fun index(line: Int, pos: Int) = if (transpose) pos * width + line else line * width + pos
    fun clamped(value: Int) = value.coerceIn(0, across - 1)
    for (line in 0 until lines) {
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (delta in -reach..reach) {
            val color = input[index(line, clamped(delta))]
            a += color ushr 24
            r += (color ushr 16) and 255
            g += (color ushr 8) and 255
            b += color and 255
        }
        for (offset in 0 until across) {
            result[index(line, offset)] =
                ((a / divisor) shl 24) or ((r / divisor) shl 16) or ((g / divisor) shl 8) or (b / divisor)
            if (offset + 1 < across) {
                val leaving = input[index(line, clamped(offset - reach))]
                val entering = input[index(line, clamped(offset + 1 + reach))]
                a += (entering ushr 24) - (leaving ushr 24)
                r += ((entering ushr 16) and 255) - ((leaving ushr 16) and 255)
                g += ((entering ushr 8) and 255) - ((leaving ushr 8) and 255)
                b += (entering and 255) - (leaving and 255)
            }
        }
    }
}
