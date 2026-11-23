package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.Developers
import java.io.File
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
 * Opens the real developer dialog and reads the painted sheet.
 * API 31 skips the runtime squircle shader. These bitmaps are host renders, not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "port-xxhdpi")
class DeveloperSheetThemeTest {
    @Test
    fun directDarkThemeIsNotWhite() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val color = IntArray(1)
        activity.setContent {
            com.holyvideo.app.ui.compose.HolyTheme(Appearance(choice = ThemeChoice.Dark)) {
                val sheet = com.holyvideo.app.ui.compose.GroupedSurface.card(top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme)
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .background(sheet)
                        .size(40.dp)
                        .onGloballyPositioned { color[0] = sheet.toArgb() },
                )
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("direct dark card ${hex(color[0])}", color[0] != 0 && relativeLuminance(color[0]) < 0.35f)
    }

    @Test
    fun lightSheetKeepsNameAndRoleReadable() {
        val painted = open(Appearance(choice = ThemeChoice.Light), expectLight = true)
        assertTrue("light sheet was ${hex(painted.sheet)}", relativeLuminance(painted.sheet) > 0.7f)
        assertTrue("name contrast ${painted.nameContrast}", painted.nameContrast >= 4.5f)
        assertTrue("role contrast ${painted.roleContrast}", painted.roleContrast >= 3f)
        assertTrue("github contrast ${painted.githubContrast}", painted.githubContrast >= 3f)
        assertTrue("close contrast ${painted.closeContrast}", painted.closeContrast >= 3f)
        painted.dialog.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(!painted.dialog.isShowing)
    }

    @Test
    fun darkSheetKeepsNameAndRoleReadable() {
        val painted = open(Appearance(choice = ThemeChoice.Dark), expectLight = false)
        assertTrue("dark sheet was ${hex(painted.sheet)}", relativeLuminance(painted.sheet) < 0.35f)
        assertTrue("name contrast ${painted.nameContrast}", painted.nameContrast >= 4.5f)
        assertTrue("role contrast ${painted.roleContrast}", painted.roleContrast >= 3f)
        assertTrue("close contrast ${painted.closeContrast}", painted.closeContrast >= 3f)
    }

    @Test
    @Config(qualifiers = "port-night-xxhdpi")
    fun systemNightFollowsTheDarkScheme() {
        val painted = open(Appearance(choice = ThemeChoice.System), expectLight = false)
        assertTrue("system night sheet was ${hex(painted.sheet)}", relativeLuminance(painted.sheet) < 0.35f)
        assertTrue(painted.nameContrast >= 4.5f)
    }

    @Test
    @Config(qualifiers = "port-night-xxhdpi")
    fun forcedLightWinsOverSystemNight() {
        val painted = open(Appearance(choice = ThemeChoice.Light, monet = true), expectLight = true)
        assertTrue("forced light sheet was ${hex(painted.sheet)}", relativeLuminance(painted.sheet) > 0.55f)
        assertTrue(painted.nameContrast >= 4.5f)
        assertTrue(painted.roleContrast >= 3f)
    }

    @Test
    @Config(sdk = [28], qualifiers = "port-xxhdpi")
    fun olderSdkStillUsesTheLightSheet() {
        val painted = open(Appearance(choice = ThemeChoice.Light), expectLight = true)
        assertTrue(relativeLuminance(painted.sheet) > 0.7f)
        assertTrue(painted.nameContrast >= 4.5f)
    }

    @Test
    fun reopeningAfterAThemeChangeUsesTheNewScheme() {
        val light = open(Appearance(choice = ThemeChoice.Light), expectLight = true)
        assertTrue(relativeLuminance(light.sheet) > 0.7f)
        light.dialog.dismiss()
        light.activity.finish()
        shadowOf(Looper.getMainLooper()).idle()
        val dark = open(Appearance(choice = ThemeChoice.Dark), expectLight = false)
        assertTrue("reopened sheet ${hex(dark.sheet)}", relativeLuminance(dark.sheet) < 0.35f)
        assertTrue(dark.nameContrast >= 4.5f)
    }

    private fun open(appearance: Appearance, expectLight: Boolean): Painted {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val app = activity.application as HolyVideoApp
        runBlocking { app.settings.writeAppearance(appearance) }
        val stored = runBlocking { app.settings.readAppearance() }
        check(stored.choice == appearance.choice) { "store ${stored.choice} wanted ${appearance.choice}" }
        val dialog = DeveloperDetailSheet.show(activity, Developers.bundled)
        val sheet = awaitSheet(dialog, expectLight)
        val content = dialog.window?.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)
            ?: error("detail has no content")
        val width = 900
        content.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.AT_MOST),
        )
        content.layout(0, 0, width, content.measuredHeight.coerceAtLeast(1))
        shadowOf(Looper.getMainLooper()).idle()
        val bitmap = Bitmap.createBitmap(width, content.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(sheet)
        content.draw(canvas)
        val name = dir(bitmap, 0.08f, 0.22f)
        val role = dir(bitmap, 0.55f, 0.72f)
        val github = dir(bitmap, 0.72f, 0.84f)
        val close = dir(bitmap, 0.84f, 0.98f)
        File("build/developer-sheet").mkdirs()
        val mode = if (relativeLuminance(sheet) > 0.5f) "light" else "dark"
        File("build/developer-sheet/developer-sheet-$mode-host.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
        dialog.dismiss()
        activity.finish()
        shadowOf(Looper.getMainLooper()).idle()
        return Painted(
            activity = activity,
            dialog = dialog,
            sheet = sheet,
            nameContrast = contrast(sheet, name),
            roleContrast = contrast(sheet, role),
            githubContrast = contrast(sheet, github),
            closeContrast = contrast(sheet, close),
        )
    }

    private fun awaitSheet(dialog: android.app.Dialog, light: Boolean): Int {
        val deadline = System.currentTimeMillis() + 2500
        var color = 0
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            color = sheetColor(dialog) ?: 0
            if (color != 0) {
                val luminance = relativeLuminance(color)
                if (light && luminance > 0.55f) return color
                if (!light && luminance < 0.35f) return color
            }
            Thread.sleep(20)
        }
        error("sheet stayed ${hex(color)} for light=$light")
    }

    private fun sheetColor(dialog: android.app.Dialog): Int? {
        val background = dialog.window?.decorView?.background as? GradientDrawable ?: return null
        return background.color?.defaultColor
    }

    /** Pixel in the band that differs most from the sheet, so text or a button is sampled. */
    private fun dir(bitmap: Bitmap, from: Float, until: Float): Int {
        val y0 = (bitmap.height * from).toInt().coerceIn(0, bitmap.height - 1)
        val y1 = (bitmap.height * until).toInt().coerceIn(y0 + 1, bitmap.height)
        var best = bitmap.getPixel(bitmap.width / 2, y0)
        var bestGap = 0f
        val sheet = bitmap.getPixel(8, y0)
        for (y in y0 until y1 step 2) {
            for (x in 40 until bitmap.width - 40 step 3) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.alpha(pixel) < 200) continue
                val gap = kotlin.math.abs(relativeLuminance(pixel) - relativeLuminance(sheet))
                if (gap > bestGap) {
                    bestGap = gap
                    best = pixel
                }
            }
        }
        return best
    }

    private fun contrast(a: Int, b: Int): Float {
        val left = relativeLuminance(a) + 0.05f
        val right = relativeLuminance(b) + 0.05f
        return maxOf(left, right) / minOf(left, right)
    }

    private fun relativeLuminance(color: Int): Float {
        fun channel(value: Int): Float {
            val s = value / 255f
            return if (s <= 0.04045f) s / 12.92f else ((s + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
        }
        return 0.2126f * channel(Color.red(color)) +
            0.7152f * channel(Color.green(color)) +
            0.0722f * channel(Color.blue(color))
    }

    private fun hex(color: Int): String = String.format("#%08X", color)

    private class Painted(
        val activity: HostActivity,
        val dialog: android.app.Dialog,
        val sheet: Int,
        val nameContrast: Float,
        val roleContrast: Float,
        val githubContrast: Float,
        val closeContrast: Float,
    )
}
