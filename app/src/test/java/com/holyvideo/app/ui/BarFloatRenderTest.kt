package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.MainTabBar
import com.holyvideo.app.shell.BarSurface
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import kotlin.math.abs

/**
 * API 31 native draw of the real floating bar. Not a phone screenshot.
 * The host may not run the glass shader; the assertions below are the pixels it did draw.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class BarFloatRenderTest {
    @Test
    fun floatingCapsuleLeavesThePageShowingAroundIt() {
        val bitmap = draw(floating = true, name = "rendered-preview-floating-bar-light-not-a-phone.png")
        val density = 3
        val gap = FloatingBarSpec.bottomGapDp(0) * density
        val capsule = FloatingBarSpec.CAPSULE_DP * density
        val metrics = FloatingBarSpec.metrics(3, bitmap.width / density.toFloat(), 0f)
        // The vertical center of the middle tab is the resources glyph. Sample the card
        // fill just inside the capsule's bottom edge, below the icon and the label.
        val y = bitmap.height - gap - 16
        val margin = bitmap.getPixel(8, y)
        val body = bitmap.getPixel(bitmap.width / 2, y)
        val selectedX = ((metrics.sideDp + FloatingBarSpec.INNER_DP + metrics.itemDp * 2.5f) * density).toInt()
        val selected = bitmap.getPixel(selectedX, y)
        val outsideX = (metrics.sideDp * density).toInt() - 16
        val outside = bitmap.getPixel(outsideX.coerceAtLeast(4), y)
        val under = bitmap.getPixel(bitmap.width / 2, bitmap.height - 4)
        assertTrue("side margin ${hex(margin)} stays content, not the capsule", channel(margin, 0xFFFFFFFF.toInt()) > 40)
        assertTrue("capsule ${hex(body)} is the light card", channel(body, 0xFFFFFFFF.toInt()) < 40)
        assertTrue("selected ${hex(selected)} is not a solid blue pill", channel(selected, 0xFF3482FF.toInt()) > 80)
        assertTrue(
            "old full-width inset ${hex(outside)} is page, capsule is centered at side=${metrics.sideDp}",
            channel(outside, 0xFFFF0000.toInt()) < 48,
        )
        assertTrue(metrics.itemDp * 3f + metrics.innerDp * 2f == metrics.capsuleDp)
        assertTrue(metrics.sideDp > FloatingBarSpec.SIDE_DP)
        assertTrue("content ${hex(under)} reaches the bottom edge under the bar", channel(under, 0xFFFF0000.toInt()) < 30 || channel(under, 0xFF0000FF.toInt()) < 30)
    }

    @Test
    fun blurRequestOnApi31StaysASolidCapsule() {
        val bitmap = draw(floating = true, surface = BarSurface.Blur, name = "rendered-preview-api31-blur-fallback-not-a-phone.png")
        val density = 3
        val y = bitmap.height - FloatingBarSpec.bottomGapDp(0) * density - 16
        val capsule = bitmap.getPixel(bitmap.width / 2, y)
        assertTrue(
            "api 31 capsule ${hex(capsule)} stays a solid card; this host does not run the glass shader",
            channel(capsule, 0xFFFFFFFF.toInt()) < 48,
        )
    }

    @Test
    fun playBarStaysDarkWhenTheAppThemeIsLight() {
        val light = Appearance(
            choice = ThemeChoice.Light,
            monet = true,
            blur = true,
            floatingBar = true,
            liquidGlass = true,
        )
        val forced = light.forPlayBar()
        assertTrue(forced.choice == ThemeChoice.Dark && !forced.monet && light.choice == ThemeChoice.Light)
        val bitmap = draw(
            floating = true,
            name = "rendered-preview-play-bar-fixed-dark-not-a-phone.png",
            appearance = forced,
            videoUnderlay = true,
        )
        val density = 3
        val gap = FloatingBarSpec.bottomGapDp(0) * density
        val capsule = FloatingBarSpec.CAPSULE_DP * density
        val metrics = FloatingBarSpec.metrics(3, bitmap.width / density.toFloat(), 0f)
        val capsuleTop = bitmap.height - gap - capsule
        val y = capsuleTop + 10
        val page = bitmap.getPixel(8, bitmap.height - 160 * density - 40)
        val unselectedX = ((metrics.sideDp + FloatingBarSpec.INNER_DP + metrics.itemDp * 0.5f) * density).toInt()
        val selectedX = ((metrics.sideDp + FloatingBarSpec.INNER_DP + metrics.itemDp * 2.5f) * density).toInt()
        val unselected = bitmap.getPixel(unselectedX, y)
        val selected = bitmap.getPixel(selectedX, capsuleTop + 22)
        val glyph = bitmap.getPixel(unselectedX, bitmap.height - gap - capsule / 2 - 18)
        assertTrue("page ${hex(page)} stays light", lum(page) > 0.75f)
        assertTrue("play capsule ${hex(unselected)} stays dark over a light theme", lum(unselected) < 0.45f)
        assertTrue("play pill ${hex(selected)} stays dark", lum(selected) < 0.55f)
        assertTrue("glyph ${hex(glyph)} stays lighter than the capsule ${hex(unselected)}", lum(glyph) > lum(unselected) + 0.2f)
        val resources = draw(
            floating = true,
            name = "rendered-preview-resources-bar-light-theme-not-a-phone.png",
            appearance = light.copy(liquidGlass = false, blur = false),
        )
        val resourceCapsule = resources.getPixel(unselectedX, y)
        val leftX = ((metrics.sideDp + 16f) * density).toInt()
        val midY = capsuleTop + capsule / 2
        val resourceLeft = resources.getPixel(leftX, midY)
        assertTrue("resources capsule ${hex(resourceCapsule)} follows the light theme", lum(resourceCapsule) > 0.7f)
        assertTrue("resources capsule left end ${hex(resourceLeft)} is not a stuck dark block", lum(resourceLeft) > 0.7f)
        val docked = draw(
            floating = false,
            name = "rendered-preview-play-bar-docked-dark-not-a-phone.png",
            appearance = forced.copy(floatingBar = false),
            videoUnderlay = true,
        )
        val capsuleY = (docked.height - (20 + 27) * density).coerceIn(0, docked.height - 1)
        val capX = ((12 + 18) * density).coerceIn(0, docked.width - 1)
        val edge = docked.getPixel(capX, capsuleY)
        assertTrue("docked play ${hex(edge)} stays dark", lum(edge) < 0.45f)
    }

    @Test
    fun dockedBarIsAnInsetCapsule() {
        val bitmap = draw(floating = false, name = "rendered-preview-docked-bar-light-not-a-phone.png")
        val density = 3f
        val corner = bitmap.getPixel(4, bitmap.height - 8)
        val y = (bitmap.height - (20f + 27f) * density).toInt().coerceIn(0, bitmap.height - 1)
        val capsule = bitmap.getPixel(bitmap.width / 2, y)
        assertTrue("inset capsule corner ${hex(corner)} body ${hex(capsule)}", channel(corner, capsule) > 12)
    }

    @Test
    fun pagerSpringMovesBeforeItArrives() {
        val spec = PagerNavigationSpringSpec.vectorize(Float.VectorConverter)
        val mid = spec.getValueFromNanos(
            32_000_000L,
            AnimationVector1D(0f),
            AnimationVector1D(1f),
            AnimationVector1D(0f),
        ).value
        assertTrue("spring position $mid", mid > 0.01f && mid < 0.95f)
        assertTrue(FloatingBarSpec.bottomGapDp(24) == FloatingBarSpec.BOTTOM_GAP_DP)
        assertTrue(FloatingBarSpec.bottomGapDp(0) == FloatingBarSpec.BOTTOM_GAP_WITHOUT_NAV_DP)
        assertTrue(FloatingBarSpec.SIDE_DP >= 24)
    }

    private fun draw(
        floating: Boolean,
        name: String,
        surface: BarSurface = BarSurface.Solid,
        appearance: Appearance = Appearance(choice = ThemeChoice.Light, floatingBar = floating),
        videoUnderlay: Boolean = false,
    ): Bitmap {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val view = ComposeView(activity)
        activity.setContentView(view)
        view.setContent {
            HolyTheme(appearance) {
                Box(Modifier.fillMaxSize().background(Color(0xFFF7F7F7))) {
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(160.dp)) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(Color.Red))
                        Box(Modifier.weight(1f).fillMaxHeight().background(Color.Blue))
                    }
                    MainTabBar(
                        selected = MainTab.Settings,
                        floating = floating,
                        surface = surface,
                        backdrop = null,
                        videoUnderlay = videoUnderlay,
                        onSelect = {},
                        onHeight = {},
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        val width = 1080
        val height = 600
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            view.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        val dir = java.io.File(repoRoot(), "build/bar-previews")
        dir.mkdirs()
        java.io.FileOutputStream(java.io.File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun repoRoot(): java.io.File {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (java.io.File(current, "settings.gradle.kts").isFile && java.io.File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }

    private fun channel(a: Int, b: Int): Int {
        return abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)) +
            abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)) +
            abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b))
    }

    private fun lum(pixel: Int): Float {
        val red = android.graphics.Color.red(pixel) / 255f
        val green = android.graphics.Color.green(pixel) / 255f
        val blue = android.graphics.Color.blue(pixel) / 255f
        return 0.299f * red + 0.587f * green + 0.114f * blue
    }

    private fun hex(pixel: Int): String = String.format("#%08X", pixel)
}
