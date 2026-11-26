package com.holyvideo.app.ui.compose

import android.graphics.Bitmap
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.graphics.asImageBitmap
import com.holyvideo.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    }

    @Test
    fun aShellTranslatedOffTheBarIsNotThePageUnderIt() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val shell = View(activity)
        shell.id = R.id.pageShell
        val bar = View(activity)
        root.addView(shell, FrameLayout.LayoutParams(1080, 1920))
        root.addView(bar, FrameLayout.LayoutParams(1080, 180, Gravity.BOTTOM))
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        root.measure(width, height)
        root.layout(0, 0, 1080, 1920)
        shell.translationX = 1080f
        assertNull(pageUnderBar(bar))
        assertNull(capturePageBand(bar))
        shell.translationX = 0f
        assertSame(shell, pageUnderBar(bar))
        val shot = capturePageBand(bar)
        assertEquals(0f, shot!!.top, 0f)
        assertEquals(1f, shot.bottom, 0f)
    }

    @Test
    fun leavingPlayDropsTheVideoFrame() {
        val pixels = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()
        val video = PlayBarFrame(pixels, 0.8f, 1f)
        val page = PlayBarFrame(pixels, 0f, 1f)
        assertNull(keptBarFrame(video = false, previous = video, captured = null))
        assertSame(page, keptBarFrame(video = false, previous = video, captured = page))
        assertSame(video, keptBarFrame(video = true, previous = video, captured = null))
    }
}
