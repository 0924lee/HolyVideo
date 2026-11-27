package com.holyvideo.app.ui.compose

import android.os.Build
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * One copy of the TextureView band that sits behind the official play bar.
 * Official glass records a Compose [top.yukonga.miuix.kmp.blur.LayerBackdrop].
 * A TextureView is not in that layer, so the frame is drawn into the bar's own
 * capsule. This object never reads the catalog shell.
 */
internal class PlayBarFrame(
    val image: ImageBitmap,
    val top: Float,
    val bottom: Float,
    val destTop: Float = 0f,
    val destBottom: Float = 1f,
)

/**
 * [None] means no TextureView overlaps the bar, so the last picture must go.
 * [Miss] means one still overlaps but this copy failed, so the last picture
 * can stay for that one interval. [Ready] is a new copy, drawn only where
 * the texture still covers the bar.
 */
internal sealed class PlayBarShot {
    data object None : PlayBarShot()
    data object Miss : PlayBarShot()
    class Ready(val frame: PlayBarFrame) : PlayBarShot()
}

/**
 * Draws the latest video band into the official bar's own recorded layer.
 * Host tests have no surface and must not keep a frame loop running, or
 * Robolectric's idle wait never returns.
 */
@Composable
internal fun PlayBarVideoPlate() {
    val view = LocalView.current
    var frame by remember { mutableStateOf<PlayBarFrame?>(null) }
    LaunchedEffect(view) {
        frame = null
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) {
            frame = keptBarFrame(video = true, previous = null, shot = capturePlayBarFrame(view))
            return@LaunchedEffect
        }
        var held: PlayBarFrame? = null
        while (isActive) {
            val shot = capturePlayBarFrame(view)
            held = keptBarFrame(video = true, previous = held, shot = shot)
            frame = held
            delay(120)
        }
    }
    val shot = frame
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Color(0xFF121212))
        if (shot != null) drawPlayBarFrame(shot)
    }
}

/**
 * A video sample keeps the previous picture only when a texture is still
 * behind the bar and this copy missed. No overlapping texture drops it.
 * Any other caller drops it too.
 */
internal fun keptBarFrame(video: Boolean, previous: PlayBarFrame?, shot: PlayBarShot): PlayBarFrame? {
    val ready = (shot as? PlayBarShot.Ready)?.frame
    if (!video) return ready
    return when (shot) {
        is PlayBarShot.Ready -> shot.frame
        PlayBarShot.Miss -> previous
        PlayBarShot.None -> null
    }
}

internal fun capturePlayBarFrame(bar: View): PlayBarShot {
    val texture = textureBehind(bar) ?: return PlayBarShot.None
    if (!texture.isAvailable || texture.width < 2 || texture.height < 2) return PlayBarShot.Miss
    val outW = 240
    val outH = (outW.toFloat() * texture.height / texture.width).toInt().coerceIn(2, 640)
    val bitmap = runCatching { texture.getBitmap(outW, outH) }.getOrNull() ?: return PlayBarShot.Miss
    if (bitmap.width < 2 || bitmap.height < 2) {
        bitmap.recycle()
        return PlayBarShot.Miss
    }
    val place = bandPlacement(texture, bar)
    return PlayBarShot.Ready(
        PlayBarFrame(bitmap.asImageBitmap(), place.sourceTop, place.sourceBottom, place.destTop, place.destBottom),
    )
}

/**
 * The TextureView whose window rect overlaps the bar. A neighboring page that
 * has been slid aside does not overlap, so it is not the sample.
 */
internal fun textureBehind(bar: View): TextureView? {
    val root = bar.rootView ?: return null
    val barLoc = IntArray(2)
    bar.getLocationInWindow(barLoc)
    val barLeft = barLoc[0]
    val barRight = barLoc[0] + bar.width
    val barTop = barLoc[1]
    val barBottom = barLoc[1] + bar.height.coerceAtLeast(1)
    var best: TextureView? = null
    var bestOverlap = 0
    fun walk(view: View) {
        if (view is TextureView && view.isShown && view.width > 2 && view.height > 2) {
            val loc = IntArray(2)
            view.getLocationInWindow(loc)
            val left = maxOf(barLeft, loc[0])
            val right = minOf(barRight, loc[0] + view.width)
            val top = maxOf(barTop, loc[1])
            val bottom = minOf(barBottom, loc[1] + view.height)
            val overlap = (right - left).coerceAtLeast(0) * (bottom - top).coerceAtLeast(0)
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                best = view
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) walk(view.getChildAt(index))
        }
    }
    walk(root)
    return best
}

internal class BandPlacement(
    val sourceTop: Float,
    val sourceBottom: Float,
    val destTop: Float,
    val destBottom: Float,
)

/**
 * Source is the slice of the texture that overlaps the bar.
 * Dest is that same overlap inside the bar, so a clip that has nearly
 * slid off is not stretched across the capsule.
 */
internal fun bandPlacement(texture: View, bar: View): BandPlacement {
    val textureLoc = IntArray(2)
    val barLoc = IntArray(2)
    texture.getLocationInWindow(textureLoc)
    bar.getLocationInWindow(barLoc)
    val overlapTop = maxOf(textureLoc[1], barLoc[1])
    val overlapBottom = minOf(textureLoc[1] + texture.height, barLoc[1] + bar.height)
    if (texture.height < 2 || bar.height < 2 || overlapBottom <= overlapTop) {
        return BandPlacement(0.82f, 1f, 0f, 1f)
    }
    val sourceTop = ((overlapTop - textureLoc[1]).toFloat() / texture.height).coerceIn(0f, 0.99f)
    val sourceBottom = ((overlapBottom - textureLoc[1]).toFloat() / texture.height)
        .coerceIn(sourceTop + 1f / texture.height, 1f)
    val destTop = ((overlapTop - barLoc[1]).toFloat() / bar.height).coerceIn(0f, 1f)
    val destBottom = ((overlapBottom - barLoc[1]).toFloat() / bar.height).coerceIn(destTop, 1f)
    return BandPlacement(sourceTop, sourceBottom, destTop, destBottom)
}

internal fun bandFractions(texture: TextureView, bar: View): Pair<Float, Float> {
    val place = bandPlacement(texture, bar)
    return place.sourceTop to place.sourceBottom
}

private fun DrawScope.drawPlayBarFrame(shot: PlayBarFrame) {
    val image = shot.image
    val srcTop = (image.height * shot.top).roundToInt().coerceIn(0, image.height - 1)
    val srcBottom = (image.height * shot.bottom).roundToInt().coerceIn(srcTop + 1, image.height)
    val width = size.width.roundToInt().coerceAtLeast(1)
    val height = size.height.roundToInt().coerceAtLeast(1)
    val dstTop = (height * shot.destTop).roundToInt().coerceIn(0, height - 1)
    val dstBottom = (height * shot.destBottom).roundToInt().coerceIn(dstTop + 1, height)
    drawImage(
        image,
        srcOffset = IntOffset(0, srcTop),
        srcSize = IntSize(image.width, srcBottom - srcTop),
        dstOffset = IntOffset(0, dstTop),
        dstSize = IntSize(width, dstBottom - dstTop),
    )
}
