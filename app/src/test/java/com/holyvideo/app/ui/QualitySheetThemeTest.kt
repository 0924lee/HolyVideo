package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.HolyTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.math.pow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Opens the production quality dialog and reads the painted sheet.
 * These bitmaps are host renders, not a phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "port-xxhdpi")
class QualitySheetThemeTest {
    @Test
    fun lightAppearanceStillPaintsADarkQualitySheet() {
        val bitmap = open(Appearance(choice = ThemeChoice.Light, monet = true), landscape = false)
        assertDarkSheet(bitmap, "light app")
        save(bitmap, "quality-sheet-light-app-host-not-a-phone.png")
    }

    @Test
    fun darkAndSystemAppearancesStayDark() {
        val dark = open(Appearance(choice = ThemeChoice.Dark), landscape = false)
        assertDarkSheet(dark, "dark app")
        val system = open(Appearance(choice = ThemeChoice.System, monet = true), landscape = true)
        assertDarkSheet(system, "system monet landscape")
        save(system, "quality-sheet-landscape-host-not-a-phone.png")
    }

    @Test
    @Config(sdk = [31], qualifiers = "port-night-xxhdpi")
    fun systemNightDoesNotLightenTheSheet() {
        val bitmap = open(Appearance(choice = ThemeChoice.System), landscape = false)
        assertDarkSheet(bitmap, "system night")
    }

    @Test
    fun catalogThemeStaysLightWhenTheQualitySheetIsForcedDark() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val color = IntArray(1)
        activity.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light, monet = true)) {
                val card = GroupedSurface.card(top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme)
                Box(
                    Modifier
                        .background(card)
                        .size(48.dp),
                )
                color[0] = card.toArgb()
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("catalog card ${hex(color[0])}", color[0] != 0 && luminance(color[0]) > 0.7f)
        val sheet = open(Appearance(choice = ThemeChoice.Light), landscape = false)
        assertDarkSheet(sheet, "after a light catalog card")
    }

    private fun open(appearance: Appearance, landscape: Boolean): Bitmap {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val app = activity.application as HolyVideoApp
        runBlocking { app.settings.writeAppearance(appearance) }
        val stored = runBlocking { app.settings.readAppearance() }
        check(stored.choice == appearance.choice)
        val dialog = QualitySheet.show(
            activity = activity,
            variants = variants(),
            tier = QualityTier.HIGHEST,
            landscape = landscape,
            topInsetPx = 48,
            bottomInsetPx = 96,
            startInsetPx = 0,
            endInsetPx = if (landscape) 48 else 0,
            onPick = {},
        )
        shadowOf(Looper.getMainLooper()).idle()
        val content = dialog.window?.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)
            ?: error("quality sheet has no content")
        val width = if (landscape) 900 else 1000
        content.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.AT_MOST),
        )
        shadowOf(Looper.getMainLooper()).idle()
        content.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.AT_MOST),
        )
        val height = content.measuredHeight.coerceAtLeast(1)
        content.layout(0, 0, width, height)
        shadowOf(Looper.getMainLooper()).idle()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        content.draw(Canvas(bitmap))
        dialog.dismiss()
        activity.finish()
        shadowOf(Looper.getMainLooper()).idle()
        return bitmap
    }

    private fun assertDarkSheet(bitmap: Bitmap, label: String) {
        var dark = 0
        var white = 0
        var blue = 0
        var lightInk = 0
        val step = 2
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val color = bitmap.getPixel(x, y)
                if (Color.alpha(color) > 16) {
                    val l = luminance(color)
                    if (l < 0.35f) dark += 1
                    if (l > 0.88f) white += 1
                    if (l > 0.72f) lightInk += 1
                    val red = Color.red(color)
                    val green = Color.green(color)
                    val blueChannel = Color.blue(color)
                    if (blueChannel > 150 && blueChannel > red + 30 && blueChannel > green) blue += 1
                }
                x += step
            }
            y += step
        }
        assertTrue("$label dark=$dark white=$white", dark > white * 6 && dark > 200)
        assertTrue("$label selected blue=$blue", blue > 8)
        assertTrue("$label light text=$lightInk", lightInk > 8)
        val mid = bitmap.getPixel(bitmap.width / 2, (bitmap.height * 0.45f).toInt().coerceIn(0, bitmap.height - 1))
        assertTrue("$label card ${hex(mid)}", luminance(mid) < 0.4f)
        val outside = bitmap.getPixel(2, 2)
        assertTrue("$label plate ${hex(outside)}", Color.alpha(outside) == 0)
    }

    private fun variants(): List<SourceVariant> {
        return listOf(
            SourceVariant("https://example.com/1080.mp4", 1080, 2400, 10_400_000, "video/mp4", "1080p"),
            SourceVariant("https://example.com/720.mp4", 720, 1600, 2_200_000, "video/mp4", "720p"),
            SourceVariant("https://example.com/480.mp4", 480, 1066, 950_000, "video/mp4", "480p"),
            SourceVariant("https://example.com/320.mp4", 320, 710, 632_000, "video/mp4", "320p"),
        )
    }

    private fun save(bitmap: Bitmap, name: String) {
        val dir = File(repoRoot(), "build/quality-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun luminance(color: Int): Float {
        val red = Color.red(color) / 255f
        val green = Color.green(color) / 255f
        val blue = Color.blue(color) / 255f
        return 0.2126f * red.pow(2.2f) + 0.7152f * green.pow(2.2f) + 0.0722f * blue.pow(2.2f)
    }

    private fun hex(color: Int): String = Integer.toHexString(color)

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
