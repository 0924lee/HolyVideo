package com.holyvideo.app.ui

import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.graphics.asAndroidBitmap
import com.holyvideo.app.ui.compose.PlayerRegion
import com.holyvideo.app.ui.compose.PlayerSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class PlayerSampleTest {
    @Test
    fun captureDrawsThePageAndSkipsTheBar() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val page = View(activity)
        page.setBackgroundColor(Color.RED)
        val bar = View(activity)
        bar.setBackgroundColor(Color.BLUE)
        root.addView(page, FrameLayout.LayoutParams(120, 80))
        root.addView(bar, FrameLayout.LayoutParams(120, 80))
        activity.setContentView(root)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 120, 80)
        val sample = PlayerSample(root, listOf(bar))
        sample.request(PlayerRegion(0f, 0f, 120f, 80f))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val frame = sample.frame ?: error("no sample")
        assertFalse(frame.samplesVideoFrames)
        val pixel = frame.image.asAndroidBitmap().getPixel(8, 8)
        assertEquals(Color.RED, pixel)
    }
}
