package com.holyvideo.app.ui

import android.animation.ValueAnimator
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Steps the sheet spring the dialogs use. Host frames are not a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class PanelMotionTest {
    @Test
    fun openAndCloseStayBetweenTheEndsAndBackRunsOnce() {
        val view = view()
        val dims = mutableListOf<Float>()
        val motion = motion(view, PanelMotion.Axis.Y, scale = { 1f }, dims = dims)
        view.translationY = 400f
        motion.open()
        assertEquals(400f, view.translationY, 0.5f)
        assertEquals(0f, dims.last(), 0.01f)
        step(motion, 48)
        val mid = view.translationY
        val midDim = dims.last()
        assertTrue("enter $mid", mid > 8f && mid < 392f)
        assertTrue("dim $midDim", midDim > 0.02f && midDim < 0.98f)
        motion.animator?.end()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0f, view.translationY, 0.5f)
        assertEquals(1f, dims.last(), 0.01f)

        var ends = 0
        motion.close { ends += 1 }
        assertTrue(view.translationY < 8f)
        step(motion, 48)
        val leaving = view.translationY
        assertTrue("exit $leaving", leaving > 8f && leaving < 392f)
        motion.close { ends += 1 }
        motion.animator?.end()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(400f, view.translationY, 0.5f)
        assertEquals(1, ends)
    }

    @Test
    fun closeDuringEnterReversesAndScaleZeroSnaps() {
        val view = view()
        val motion = motion(view, PanelMotion.Axis.X, scale = { 1f }, dims = mutableListOf())
        view.translationX = 500f
        motion.open()
        step(motion, 80)
        val mid = view.translationX
        assertTrue("partial $mid", mid > 8f && mid < 490f)
        var ends = 0
        motion.close { ends += 1 }
        assertEquals(mid, view.translationX, 1.5f)
        step(motion, 80)
        assertTrue("reversed $mid -> ${view.translationX}", view.translationX > mid)
        motion.animator?.end()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(500f, view.translationX, 0.5f)
        assertEquals(1, ends)

        val snapped = view()
        val jump = motion(snapped, PanelMotion.Axis.Y, scale = { 0f }, dims = mutableListOf())
        snapped.translationY = 300f
        jump.open()
        assertEquals(0f, snapped.translationY, 0f)
        assertTrue(jump.animator == null)
        var closed = 0
        jump.close { closed += 1 }
        assertEquals(400f, snapped.translationY, 0f)
        assertEquals(1, closed)
    }

    @Test
    fun qualityAndPlaylistEnterOffScreenAndDismissOnce() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
            .invoke(null, 1f)
        var qualityEnds = 0
        val quality = QualitySheet.show(
            activity = activity,
            variants = listOf(
                com.holyvideo.app.catalog.SourceVariant(
                    "https://example.com/a.mp4", 1280, 720, 1_000_000, "video/mp4", "720p",
                ),
            ),
            tier = com.holyvideo.app.catalog.QualityTier.HIGHEST,
            landscape = false,
            topInsetPx = 0,
            bottomInsetPx = 0,
            startInsetPx = 0,
            endInsetPx = 0,
            onPick = {},
            onDismiss = { qualityEnds += 1 },
        ) as MotionDialog
        val panel = quality.window?.findViewById<android.view.ViewGroup>(android.R.id.content)?.getChildAt(0)
            ?: error("quality panel")
        assertTrue("portrait start ${panel.translationY}", panel.translationY > 100f)
        quality.motion?.open()
        step(quality.motion!!, 64)
        assertTrue("portrait mid ${panel.translationY}", panel.translationY > 8f)
        assertTrue(panel.translationY < panel.height + activity.resources.displayMetrics.heightPixels.toFloat())
        quality.dismiss()
        assertTrue(quality.isShowing)
        step(quality.motion!!, 64)
        assertTrue("portrait exit ${panel.translationY}", panel.translationY > 8f)
        quality.dismiss()
        quality.motion?.animator?.end()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(!quality.isShowing)
        assertEquals(1, qualityEnds)

        var playlistEnds = 0
        val playlist = PlaylistSheet.show(
            activity = activity,
            clips = listOf(clip()),
            currentIndex = 0,
            onJump = {},
            onDismiss = { playlistEnds += 1 },
        ) as MotionSheetDialog
        shadowOf(Looper.getMainLooper()).idle()
        val sheet = playlist.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?: error("playlist sheet")
        assertTrue(sheet.isAttachedToWindow)
        assertTrue(playlist.isShowing)
        playlist.cancel()
        assertTrue(playlist.isShowing)
        val leaving = playlist.motion ?: error("playlist motion")
        assertTrue(leaving.animator != null)
        leaving.animator?.end()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(!playlist.isShowing)
        assertEquals(1, playlistEnds)

        val side = QualitySheet.show(
            activity = activity,
            variants = listOf(
                com.holyvideo.app.catalog.SourceVariant(
                    "https://example.com/a.mp4", 1280, 720, 1_000_000, "video/mp4", "720p",
                ),
            ),
            tier = com.holyvideo.app.catalog.QualityTier.HIGHEST,
            landscape = true,
            topInsetPx = 0,
            bottomInsetPx = 0,
            startInsetPx = 0,
            endInsetPx = 40,
            onPick = {},
        ) as MotionDialog
        val sidePanel = side.window?.findViewById<android.view.ViewGroup>(android.R.id.content)?.getChildAt(0)
            ?: error("landscape panel")
        assertTrue("landscape start ${sidePanel.translationX}", sidePanel.translationX > 100f)
        assertEquals(0f, sidePanel.translationY, 0.5f)
        side.dismiss()
        side.motion?.animator?.end()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun step(motion: PanelMotion, ms: Long) {
        val animator = motion.animator ?: error("sheet spring is not running")
        animator.currentPlayTime = animator.currentPlayTime + ms
    }

    private fun motion(view: View, axis: PanelMotion.Axis, scale: () -> Float, dims: MutableList<Float>): PanelMotion {
        return PanelMotion(
            view = view,
            axis = axis,
            hidden = if (axis == PanelMotion.Axis.X) 500f else 400f,
            shown = 0f,
            dimTo = 1f,
            onDim = { dims += it },
            durationScale = scale,
        )
    }

    private fun view(): View {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
            .invoke(null, 1f)
        val root = FrameLayout(activity)
        val child = View(activity)
        root.addView(child, FrameLayout.LayoutParams(200, 200))
        activity.setContentView(root)
        return child
    }

    private fun clip() = ClipEntity(
        catalogId = "local",
        itemKey = "item",
        postId = "post",
        mediaKey = "media",
        account = "me",
        postUrl = "",
        caption = "一条",
        createdAtShanghai = "",
        createdAtEpochMs = 0L,
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 1_000L,
        durationLabel = "0:01",
        width = 720,
        height = 1280,
        previewImageUrl = "",
        mp4Url = "https://example.com/a.mp4",
        bitRate = 1,
        sortIndex = 0,
    )
}
