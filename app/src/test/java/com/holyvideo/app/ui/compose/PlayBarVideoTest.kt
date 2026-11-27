package com.holyvideo.app.ui.compose

import android.graphics.Bitmap
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.graphics.asImageBitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The official play bar copies the TextureView under the capsule.
 * A page that has slid aside must not become that copy.
 * This does not paint ColorOS glass.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class PlayBarVideoTest {
    @Test
    fun theBarSamplesTheTextureUnderItNotThePageThatSlidAside() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val aside = TextureView(activity)
        val onScreen = TextureView(activity)
        val bar = View(activity)
        root.addView(aside, FrameLayout.LayoutParams(1080, 1920))
        root.addView(onScreen, FrameLayout.LayoutParams(1080, 1920))
        root.addView(bar, FrameLayout.LayoutParams(1080, 180, Gravity.BOTTOM))
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        root.measure(width, height)
        root.layout(0, 0, 1080, 1920)
        aside.translationX = 1080f
        assertSame(onScreen, textureBehind(bar))
        val span = bandFractions(onScreen, bar)
        assertEquals(1740f / 1920f, span.first, 0.02f)
        assertEquals(1f, span.second, 0.02f)
        val full = bandPlacement(onScreen, bar)
        assertEquals(0f, full.destTop, 0.02f)
        assertEquals(1f, full.destBottom, 0.02f)
    }

    @Test
    fun leavingPlayDropsTheVideoFrame() {
        val pixels = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()
        val video = PlayBarFrame(pixels, 0.8f, 1f)
        val page = PlayBarFrame(pixels, 0f, 1f)
        assertNull(keptBarFrame(video = false, previous = video, shot = PlayBarShot.None))
        assertNull(keptBarFrame(video = false, previous = video, shot = PlayBarShot.Miss))
        assertSame(page, keptBarFrame(video = false, previous = video, shot = PlayBarShot.Ready(page)))
        assertNull(keptBarFrame(video = true, previous = video, shot = PlayBarShot.None))
        assertSame(video, keptBarFrame(video = true, previous = video, shot = PlayBarShot.Miss))
    }

    @Test
    fun aTextureTranslatedOffTheBarDoesNotKeepItsPicture() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val clip = TextureView(activity)
        val bar = View(activity)
        root.addView(clip, FrameLayout.LayoutParams(1080, 1920))
        root.addView(bar, FrameLayout.LayoutParams(1080, 180, Gravity.BOTTOM))
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        root.measure(width, height)
        root.layout(0, 0, 1080, 1920)
        val pixels = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()
        val held = PlayBarFrame(pixels, 0.8f, 1f)
        assertSame(clip, textureBehind(bar))
        assertSame(held, keptBarFrame(video = true, previous = held, shot = capturePlayBarFrame(bar)))
        clip.translationY = -140f
        val sliver = bandPlacement(clip, bar)
        assertTrue(sliver.destBottom - sliver.destTop < 0.4f)
        clip.translationY = -1920f
        assertNull(textureBehind(bar))
        assertNull(keptBarFrame(video = true, previous = held, shot = capturePlayBarFrame(bar)))
    }
}
