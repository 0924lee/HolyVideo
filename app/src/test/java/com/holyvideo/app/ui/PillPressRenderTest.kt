package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.view.View.MeasureSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.ui.compose.liquid.PILL_PRESS_SCALE
import com.holyvideo.app.ui.compose.liquid.pillDrawGutterDp
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Host pixels for the press overflow geometry. This is not the glass shader
 * and not a phone compositor. The real capsule uses the same scale and gutter.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class PillPressRenderTest {
    @Test
    fun pressedScalePaintsAboveTheCapsule() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val view = ComposeView(activity)
        activity.setContentView(view)
        var pressed by mutableStateOf(false)
        val itemDp = FloatingBarSpec.metrics(3, 360f, 0f).itemDp
        view.setContent {
            val scale = if (pressed) PILL_PRESS_SCALE else 1f
            Box(Modifier.background(Color(0xFFFF00FF))) {
                Column {
                    Box(Modifier.fillMaxWidth().height(pillDrawGutterDp().dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(FloatingBarSpec.CAPSULE_DP.dp)
                            .padding(horizontal = FloatingBarSpec.INNER_DP.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF222222)),
                    )
                }
                Box(
                    Modifier
                        .offset(y = pillDrawGutterDp().dp + ((FloatingBarSpec.CAPSULE_DP - FloatingBarSpec.PILL_DP) / 2f).dp)
                        .padding(start = (FloatingBarSpec.INNER_DP * 2).dp)
                        .width(itemDp.dp)
                        .height(FloatingBarSpec.PILL_DP.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            clip = false
                        }
                        .background(Color(0xFF66CCFF), CircleShape),
                )
            }
        }
        val density = 3f
        val width = (FloatingBarSpec.metrics(3, 360f, 0f).capsuleDp * density).toInt()
        val gutter = (pillDrawGutterDp() * density).toInt()
        val capsule = (FloatingBarSpec.CAPSULE_DP * density).toInt()
        val height = gutter + capsule
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            view.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
        }
        val before = draw(view, width, height)
        save(before, "pill-press-before.png")
        pressed = true
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            view.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
        }
        val after = draw(view, width, height)
        save(after, "pill-press-during.png")
        val above = (gutter - 4f * density).toInt().coerceAtLeast(1)
        val x = ((FloatingBarSpec.INNER_DP * 2f + itemDp / 2f) * density).toInt()
        val resting = before.getPixel(x, above)
        val grown = after.getPixel(x, above)
        assertTrue("resting gutter ${hex(resting)} should stay the page", channel(resting, 0xFFFF00FF.toInt()) < 24)
        assertTrue(
            "pressed gutter ${hex(grown)} should be the pill, not the page ${hex(resting)}",
            channel(grown, 0xFF66CCFF.toInt()) < 80,
        )
        val pressedHeight = FloatingBarSpec.PILL_DP * PILL_PRESS_SCALE
        assertTrue(pressedHeight > FloatingBarSpec.CAPSULE_DP)
    }

    private fun draw(view: ComposeView, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        return bitmap
    }

    private fun save(bitmap: Bitmap, name: String) {
        val dir = File(repoRoot(), "build/pill-press")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }

    private fun channel(a: Int, b: Int): Int {
        return kotlin.math.abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)) +
            kotlin.math.abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)) +
            kotlin.math.abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b))
    }

    private fun hex(pixel: Int): String = String.format("#%08X", pixel)
}
