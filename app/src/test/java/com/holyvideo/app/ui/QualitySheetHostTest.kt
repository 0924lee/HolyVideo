package com.holyvideo.app.ui

import android.os.Bundle
import android.os.Looper
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

/**
 * Opens the real quality dialog and lets the first frame run. The 1.7.21 crash
 * happened here, after Dialog.show returned, when Compose attached.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class QualitySheetHostTest {
    @Test
    fun openingTheSheetComposesAndWrapsItsRows() {
        val activity = activity()
        val heights = linkedMapOf<Int, Int>()
        for (count in listOf(0, 1, 3, 24)) {
            val dialog = QualitySheet.show(
                activity = activity,
                variants = variants(count),
                tier = QualityTier.HIGHEST,
                landscape = false,
                topInsetPx = 80,
                bottomInsetPx = 120,
                startInsetPx = 0,
                endInsetPx = 0,
                onPick = {},
            )
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("count=$count showing", dialog.isShowing)
            val height = sheetHeight(dialog)
            heights[count] = height
            assertTrue("count=$count height=$height", height > 0)
            dialog.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("count=$count dismissed", !dialog.isShowing)
        }
        val cap = capPx(activity, landscape = false)
        assertTrue("empty=${heights[0]} one=${heights[1]}", heights.getValue(0) < heights.getValue(1))
        assertTrue("one=${heights[1]} few=${heights[3]}", heights.getValue(1) <= heights.getValue(3))
        assertTrue("few=${heights[3]} many=${heights[24]} cap=$cap", heights.getValue(3) <= heights.getValue(24))
        assertTrue("many=${heights[24]} cap=$cap", heights.getValue(24) <= cap)
        assertTrue("empty=${heights[0]} cap=$cap", heights.getValue(0) < cap)
    }

    @Test
    fun repeatedOpenCloseAndLandscapeStayAttached() {
        val activity = activity()
        repeat(3) {
            val dialog = QualitySheet.show(
                activity = activity,
                variants = variants(2),
                tier = QualityTier.HIGHEST,
                landscape = true,
                topInsetPx = 40,
                bottomInsetPx = 40,
                startInsetPx = 0,
                endInsetPx = 80,
                onPick = {},
            )
            shadowOf(Looper.getMainLooper()).idle()
            val height = sheetHeight(dialog, width = 900, cap = 700)
            assertTrue(dialog.isShowing)
            assertTrue("height=$height", height in 1..700)
            dialog.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    @Config(fontScale = 1.8f)
    fun largeTypeStillComposes() {
        val activity = activity()
        val dialog = QualitySheet.show(
            activity = activity,
            variants = variants(4),
            tier = QualityTier(QualityTier.SIDE, 480),
            landscape = false,
            topInsetPx = 48,
            bottomInsetPx = 96,
            startInsetPx = 0,
            endInsetPx = 0,
            onPick = {},
        )
        shadowOf(Looper.getMainLooper()).idle()
        val height = sheetHeight(dialog)
        assertTrue(dialog.isShowing)
        assertTrue(height > 0)
        assertTrue(height <= capPx(activity, landscape = false, topPx = 48, bottomPx = 96))
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun settingsSheetStillOpensOverThePlayer() {
        val activity = activity()
        val dialog = SettingsSheet.show(
            activity = activity,
            settings = PlayerSettings(),
            muted = false,
            landscape = false,
            topInsetPx = 40,
            bottomInsetPx = 40,
            startInsetPx = 0,
            endInsetPx = 0,
            onSettings = {},
            onMuted = {},
            onClearCache = {},
            onExportDebug = {},
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.isShowing)
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(!dialog.isShowing)
    }

    private fun activity(): AppCompatActivity {
        return Robolectric.buildActivity(HostActivity::class.java).setup().get()
    }

    private fun sheetHeight(dialog: android.app.Dialog, width: Int = 1080, cap: Int = 2400): Int {
        val content = dialog.window?.findViewById<ViewGroup>(android.R.id.content)
            ?: error("dialog has no content")
        val sheet = content.getChildAt(0) ?: error("dialog content is empty")
        sheet.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        shadowOf(Looper.getMainLooper()).idle()
        sheet.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST),
        )
        sheet.layout(0, 0, sheet.measuredWidth, sheet.measuredHeight.coerceAtLeast(1))
        shadowOf(Looper.getMainLooper()).idle()
        return sheet.measuredHeight
    }

    private fun capPx(
        activity: AppCompatActivity,
        landscape: Boolean,
        topPx: Int = 80,
        bottomPx: Int = 120,
    ): Int {
        val density = activity.resources.displayMetrics.density
        val frame = PlayerChrome.qualityPanel(
            landscape = landscape,
            screenWidthDp = (activity.resources.displayMetrics.widthPixels / density).toInt(),
            screenHeightDp = (activity.resources.displayMetrics.heightPixels / density).toInt(),
            topInsetDp = (topPx / density).toInt(),
            bottomInsetDp = (bottomPx / density).toInt(),
            startInsetDp = 0,
            endInsetDp = 0,
        )
        return (frame.heightDp * density).toInt().coerceAtLeast(1)
    }

    private fun variants(count: Int): List<SourceVariant> {
        return List(count) { index ->
            val side = (720 - index * 16).coerceAtLeast(144)
            SourceVariant(
                url = "https://video.example/q$index.mp4",
                width = side * 16 / 9,
                height = side,
                bitRate = 2_000_000 - index * 10_000,
                contentType = "video/mp4",
                label = "清晰度选项-$index-很长的说明用来占一行",
            )
        }
    }
}

class HostActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(androidx.appcompat.R.style.Theme_AppCompat)
        super.onCreate(savedInstanceState)
    }
}
