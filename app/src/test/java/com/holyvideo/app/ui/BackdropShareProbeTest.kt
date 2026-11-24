package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.ui.compose.liquid.BlurFillHighlight
import com.holyvideo.app.ui.compose.liquid.catalogBlur
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import java.io.File
import java.io.FileOutputStream

/**
 * Host-only probe. Not a phone and not ColorOS.
 * Asks whether a bar in a second ComposeView can sample a catalog layer,
 * and whether the same composition can.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = android.app.Application::class)
class BackdropShareProbeTest {
    @Test
    fun compareSameCompositionAndSiblingSampling() {
        val same = drawSame()
        val sibling = drawSibling()
        val dir = File(repoRoot(), "build/bar-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, "probe-same-composition-host-not-a-phone.png")).use {
            same.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        FileOutputStream(File(dir, "probe-sibling-composition-host-not-a-phone.png")).use {
            sibling.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val samePixel = same.getPixel(same.width / 2, 20)
        val siblingPixel = sibling.getPixel(sibling.width / 2, sibling.height / 2)
        println("PROBE same=${hex(samePixel)} sibling=${hex(siblingPixel)}")
        assertTrue("same composition ${hex(samePixel)}", AndroidColor.red(samePixel) > 200 && AndroidColor.blue(samePixel) < 40)
        assertTrue(
            "sibling bar drawn on blue ${hex(siblingPixel)} still carries the red layer. Host NATIVE only, not a video frame and not a phone.",
            AndroidColor.red(siblingPixel) > 200 && AndroidColor.blue(siblingPixel) < 80,
        )
    }

    @Test
    fun siblingSampleTracksTheCapsuleNotTheLayerOrigin() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val slot = ProbeSlot()
        val root = FrameLayout(activity)
        val page = ComposeView(activity)
        val bar = ComposeView(activity)
        root.addView(page, FrameLayout.LayoutParams(400, 300))
        root.addView(bar, FrameLayout.LayoutParams(160, 64, Gravity.BOTTOM or Gravity.END))
        activity.setContentView(root)
        page.setContent { SplitPage(slot) }
        bar.setContent { Bar(slot) }
        val settled = raster(root, 400, 300)
        val center = settled.getPixel(400 - 80, 300 - 32)
        val left = settled.getPixel(400 - 158, 300 - 32)
        println("PROBE offset center=${hex(center)} left=${hex(left)}")
        assertTrue(
            "inset bar ${hex(center)} should sample the red half under the capsule, not the blue origin",
            AndroidColor.red(center) > 180 && AndroidColor.blue(center) < 80,
        )
        assertTrue(
            "capsule left end ${hex(left)} is the red page, not a dark block from a sample outside the layer",
            AndroidColor.red(left) > 180 && AndroidColor.blue(left) < 80 && AndroidColor.green(left) < 80,
        )
    }

    @Test
    fun translatedShellLeavesAStaleSampleUntilTheBarRedraws() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val slot = ProbeSlot()
        val root = FrameLayout(activity)
        val page = ComposeView(activity)
        val bar = ComposeView(activity)
        root.addView(page, FrameLayout.LayoutParams(400, 300))
        root.addView(bar, FrameLayout.LayoutParams(160, 64, Gravity.BOTTOM or Gravity.END))
        activity.setContentView(root)
        page.setContent { SplitPage(slot) }
        bar.setContent { Bar(slot) }
        val dir = File(repoRoot(), "build/bar-previews")
        dir.mkdirs()
        listOf(180f, 80f, 0f).forEachIndexed { index, translation ->
            page.translationX = translation
            root.invalidate()
            bar.invalidate()
            val frame = raster(root, 400, 300)
            FileOutputStream(File(dir, "probe-slide-frame-$index-host-not-a-phone.png")).use {
                frame.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        val fresh = raster(root, 400, 300)
        val center = fresh.getPixel(400 - 80, 300 - 32)
        val left = fresh.getPixel(400 - 158, 300 - 32)
        println("PROBE slide center=${hex(center)} left=${hex(left)}")
        assertTrue("redrawn center ${hex(center)}", AndroidColor.red(center) > 180 && AndroidColor.blue(center) < 80)
        assertTrue(
            "redrawn left ${hex(left)} stays on the red page. Host draw always re-executes the child, so this is not the phone's skipped display list.",
            AndroidColor.red(left) > 180 && AndroidColor.blue(left) < 80,
        )
    }

    @Test
    fun androidViewTextureDoesNotEnterTheSharedLayer() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val slot = ProbeSlot()
        val root = FrameLayout(activity)
        val page = ComposeView(activity)
        val bar = ComposeView(activity)
        root.addView(page, FrameLayout.LayoutParams(240, 320))
        root.addView(bar, FrameLayout.LayoutParams(240, 64, Gravity.BOTTOM))
        activity.setContentView(root)
        page.setContent {
            val backdrop = rememberLayerBackdrop()
            SideEffect { slot.backdrop = backdrop }
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Red)) {
                AndroidView(
                    factory = { android.view.TextureView(it) },
                    modifier = Modifier.size(80.dp).align(Alignment.BottomCenter),
                )
            }
        }
        bar.setContent { Bar(slot) }
        val drawn = runCatching {
            raster(root, 240, 320)
            val isolated = Bitmap.createBitmap(240, 64, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(isolated)
            canvas.drawColor(AndroidColor.BLUE)
            bar.draw(canvas)
            isolated.getPixel(120, 32)
        }
        val pixel = drawn.getOrNull()
        if (pixel != null) {
            assertTrue(
                "texture AndroidView sample ${hex(pixel)} is the red page or empty, not a video frame. Host only.",
                AndroidColor.red(pixel) > 200 || pixel == AndroidColor.BLUE || AndroidColor.alpha(pixel) == 0,
            )
        } else {
            val message = drawn.exceptionOrNull()?.message.orEmpty()
            assertTrue(
                "host could not put a TextureView in the layer ($message). Not a phone.",
                message.contains("hardware renderer") || message.contains("swizzle"),
            )
        }
    }

    @Test
    fun softwareCanvasDoesNotReadATextureView() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(AndroidColor.MAGENTA)
        val texture = android.view.TextureView(activity)
        texture.layout(0, 0, 32, 32)
        texture.draw(canvas)
        assertEquals(AndroidColor.MAGENTA, bitmap.getPixel(8, 8))
        val feed = java.io.File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt").readText()
        val bar = java.io.File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/MainTabBar.kt").readText()
        val shared = java.io.File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/SharedTabBar.kt").readText()
        listOf(feed, bar, shared).forEach { source ->
            assertFalse(source.contains("PixelCopy"))
            assertFalse(source.contains("getBitmap"))
            assertFalse(source.contains("AndroidView"))
            assertFalse(source.contains("MediaProjection"))
        }
    }

    private fun drawSame(): Bitmap {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val view = ComposeView(activity)
        activity.setContentView(view)
        view.setContent { SameComposition() }
        return raster(view, 240, 320)
    }

    private fun drawSibling(): Bitmap {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val slot = ProbeSlot()
        val root = FrameLayout(activity)
        val page = ComposeView(activity)
        val bar = ComposeView(activity)
        root.addView(page, FrameLayout.LayoutParams(240, 320))
        root.addView(bar, FrameLayout.LayoutParams(240, 64, Gravity.BOTTOM))
        activity.setContentView(root)
        page.setContent { Page(slot) }
        bar.setContent { Bar(slot) }
        raster(root, 240, 320)
        val isolated = Bitmap.createBitmap(240, 64, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(isolated)
        canvas.drawColor(AndroidColor.BLUE)
        bar.draw(canvas)
        return isolated
    }

    private fun raster(view: View, width: Int, height: Int): Bitmap {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        repeat(4) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            view.measure(widthSpec, heightSpec)
            view.layout(0, 0, width, height)
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        return bitmap
    }

    @Composable
    private fun SameComposition() {
        val backdrop = rememberLayerBackdrop()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Red))
            Box(
                Modifier
                    .fillMaxSize()
                    .catalogBlur(
                        backdrop = backdrop,
                        shape = RectangleShape,
                        tint = Color.Transparent,
                        highlight = BlurFillHighlight,
                        radius = 1.dp,
                    ),
            )
        }
    }

    @Composable
    private fun SplitPage(slot: ProbeSlot) {
        val backdrop = rememberLayerBackdrop()
        SideEffect { slot.backdrop = backdrop }
        Row(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            Box(Modifier.weight(1f).fillMaxHeight().background(Color.Blue))
            Box(Modifier.weight(1f).fillMaxHeight().background(Color.Red))
        }
    }

    @Composable
    private fun Page(slot: ProbeSlot) {
        val backdrop = rememberLayerBackdrop()
        SideEffect { slot.backdrop = backdrop }
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Red))
    }

    @Composable
    private fun Bar(slot: ProbeSlot) {
        val backdrop = slot.backdrop
        if (backdrop == null) {
            Box(Modifier.fillMaxSize().background(Color.Black))
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .catalogBlur(
                        backdrop = backdrop,
                        shape = RoundedCornerShape(0.dp),
                        tint = Color.Transparent,
                        highlight = BlurFillHighlight,
                        radius = 1.dp,
                    ),
            )
        }
    }

    private class ProbeSlot {
        var backdrop by mutableStateOf<LayerBackdrop?>(null)
    }

    private fun hex(pixel: Int): String = String.format("#%08X", pixel)

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }
}
