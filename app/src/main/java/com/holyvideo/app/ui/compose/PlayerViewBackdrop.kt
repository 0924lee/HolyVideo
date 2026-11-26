package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.DefaultCameraDistance
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import com.holyvideo.app.shell.Appearance
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope

/**
 * Feeds a view sample into the same backdrop draw the catalog layer uses.
 * Construct only on Android 13+: the blur types this implements are not for older devices.
 * Press scale is undone about the top-left so the sampled picture stays put while the
 * capsule scales, which is how the blur library places a backdrop under a transformed layer.
 */
@Composable
internal fun rememberPlayerBackdrop(sample: PlayerSample?): Backdrop? {
    if (Build.VERSION.SDK_INT < Appearance.BLUR_SDK || sample == null) return null
    return remember(sample) { PlayerViewBackdrop(sample) }
}

internal class PlayerViewBackdrop(
    private val sample: PlayerSample,
) : Backdrop {
    override val isCoordinatesDependent: Boolean = true
    override var offsetResidualX: Float = 0f
    override var offsetResidualY: Float = 0f
    private val press = PressScale()

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        val frame = sample.frame
        val coordinates = coordinates
        if (coordinates == null) {
            drawRect(Color.Black)
            return
        }
        val position = coordinates.positionInWindow()
        val offset = if (frame == null) {
            Offset.Zero
        } else {
            Offset(position.x - frame.windowLeft, position.y - frame.windowTop)
        }
        val consumerSize = (density as? BackdropEffectScope)?.size ?: size
        withTransform({
            if (layerBlock != null) {
                press.inverse(this, density, consumerSize, layerBlock)
            }
            if (downscaleFactor > 1) {
                val inv = 1f / downscaleFactor
                val scaledX = offset.x * inv
                val scaledY = offset.y * inv
                val roundedX = kotlin.math.round(scaledX * 0.5f).toInt().toFloat() * 2f
                val roundedY = kotlin.math.round(scaledY * 0.5f).toInt().toFloat() * 2f
                offsetResidualX = (scaledX - roundedX) * downscaleFactor
                offsetResidualY = (scaledY - roundedY) * downscaleFactor
                translate(-roundedX, -roundedY)
                scale(inv, inv, Offset.Zero)
            } else {
                offsetResidualX = 0f
                offsetResidualY = 0f
                translate(-offset.x, -offset.y)
            }
        }) {
            if (frame == null) drawRect(Color.Black) else drawImage(frame.image)
        }
    }
}

private class PressScale : GraphicsLayerScope {
    override var size: Size = Size.Unspecified
    override var density: Float = 1f
    override var fontScale: Float = 1f
    override var scaleX: Float = 1f
    override var scaleY: Float = 1f
    override var alpha: Float = 1f
    override var translationX: Float = 0f
    override var translationY: Float = 0f
    override var shadowElevation: Float = 0f
    override var ambientShadowColor: Color = DefaultShadowColor
    override var spotShadowColor: Color = DefaultShadowColor
    override var rotationX: Float = 0f
    override var rotationY: Float = 0f
    override var rotationZ: Float = 0f
    override var cameraDistance: Float = DefaultCameraDistance
    override var transformOrigin: TransformOrigin = TransformOrigin.Center
    override var shape: Shape = RectangleShape
    override var clip: Boolean = false
    override var renderEffect: RenderEffect? = null
    override var blendMode: BlendMode = BlendMode.SrcOver
    override var colorFilter: ColorFilter? = null
    override var compositingStrategy: CompositingStrategy = CompositingStrategy.Auto

    fun inverse(
        transform: DrawTransform,
        density: Density,
        consumerSize: Size,
        layerBlock: GraphicsLayerScope.() -> Unit,
    ) {
        size = consumerSize
        this.density = density.density
        fontScale = density.fontScale
        scaleX = 1f
        scaleY = 1f
        layerBlock()
        if (scaleX != 0f && scaleY != 0f && (scaleX != 1f || scaleY != 1f)) {
            transform.scale(1f / scaleX, 1f / scaleY, Offset.Zero)
        }
    }
}
