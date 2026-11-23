package com.holyvideo.app.ui.compose

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * In-memory sample of the player page behind the floating bar.
 *
 * Draws the view siblings under the bar. The bar itself is skipped so the
 * glass does not sample its own output. The bitmap stays in memory and is
 * never written out. [Frame.samplesVideoFrames] is false: a TextureView or
 * SurfaceView composites its picture on a separate layer, and [View.draw]
 * does not include those frames. The page ground and the views drawn in
 * software (chrome, captions, black) are what the glass actually refracts.
 */
class PlayerSample(
    private val root: ViewGroup,
    private val skip: List<View>,
) {
    var frame by mutableStateOf<Frame?>(null)
        private set

    private var posted = false
    private var pending: PlayerRegion? = null
    private var raw: Bitmap? = null
    private var image: ImageBitmap? = null
    private var generation by mutableIntStateOf(0)
    private var noted = false

    fun request(region: PlayerRegion) {
        pending = region
        if (posted || !root.isAttachedToWindow) return
        posted = true
        root.post {
            posted = false
            val box = pending ?: return@post
            if (!root.isAttachedToWindow) return@post
            runCatching { capture(box) }.onFailure { ScreenLog.fail("player-sample", "capture") }
        }
    }

    private fun capture(region: PlayerRegion) {
        val rootLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)
        val rootRight = rootLoc[0] + root.width
        val rootBottom = rootLoc[1] + root.height
        val left = region.left.coerceIn(rootLoc[0].toFloat(), rootRight.toFloat())
        val top = region.top.coerceIn(rootLoc[1].toFloat(), rootBottom.toFloat())
        val right = (region.left + region.width).coerceIn(left, rootRight.toFloat())
        val bottom = (region.top + region.height).coerceIn(top, rootBottom.toFloat())
        val width = (right - left).toInt()
        val height = (bottom - top).toInt()
        if (width < 2 || height < 2) return
        val bitmap = bitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF000000.toInt())
        canvas.save()
        canvas.translate(rootLoc[0] - left, rootLoc[1] - top)
        canvas.clipRect(
            left - rootLoc[0],
            top - rootLoc[1],
            right - rootLoc[0],
            bottom - rootLoc[1],
        )
        for (index in 0 until root.childCount) {
            val child = root.getChildAt(index)
            if (child.visibility != View.VISIBLE || skip.any { it === child }) continue
            canvas.save()
            canvas.translate(child.left.toFloat(), child.top.toFloat())
            child.draw(canvas)
            canvas.restore()
        }
        canvas.restore()
        val picture = image ?: bitmap.asImageBitmap().also { image = it }
        generation += 1
        frame = Frame(
            image = picture,
            windowLeft = left,
            windowTop = top,
            samplesVideoFrames = false,
            generation = generation,
        )
        if (!noted) {
            noted = true
            ScreenLog.action("player-sample", "videoFrames=false source=view-draw")
        }
    }

    private fun bitmap(width: Int, height: Int): Bitmap {
        val current = raw
        if (current != null && current.width == width && current.height == height) {
            current.eraseColor(0)
            return current
        }
        image = null
        val created = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        raw = created
        return created
    }

    data class Frame(
        val image: ImageBitmap,
        val windowLeft: Float,
        val windowTop: Float,
        val samplesVideoFrames: Boolean,
        val generation: Int,
    )
}

data class PlayerRegion(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)
