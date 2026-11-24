package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.holyvideo.app.R
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.data.ClipEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class PortraitPlaybackHostTest {
    @Test
    fun portraitHidesTheClockUntilTheSeekBarIsDragged() {
        val stage = stage(width = 1080, height = 1920)
        val time = stage.text(R.id.portraitScrubTime)
        val info = stage.view(R.id.bottomBlock)
        val clock = stage.text(R.id.positionText)
        assertEquals(View.GONE, clock.visibility)
        assertEquals(View.GONE, time.visibility)
        assertEquals(View.VISIBLE, info.visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.sensitive).visibility)
        assertEquals(View.GONE, stage.view(R.id.muteButton).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
        assertEquals("隐藏", stage.text(R.id.portraitChromeLabel).text.toString())
        assertAligned(stage)

        val seek = stage.view(R.id.seek) as SeekBar
        dispatch(seek, MotionEvent.ACTION_DOWN, seek.width * 0.2f, seek.height / 2f)
        assertTrue(stage.scrubbing)
        stage.relayout()
        assertEquals(View.VISIBLE, time.visibility)
        assertEquals(View.GONE, info.visibility)
        assertEquals(View.GONE, clock.visibility)
        assertTrue(time.text.toString().contains(" / "))
        assertTrue(time.text.toString().endsWith("0:15"))
        val seekTop = stage.view(R.id.seekColumn).top + seek.top
        assertTrue("time=${time.bottom} seek=$seekTop", time.bottom <= seekTop)

        dispatch(seek, MotionEvent.ACTION_CANCEL, seek.width * 0.8f, seek.height / 2f)
        stage.relayout()
        assertFalse(stage.scrubbing)
        assertEquals(View.GONE, time.visibility)
        assertEquals(View.VISIBLE, info.visibility)
        assertEquals(View.GONE, stage.view(R.id.pauseIcon).visibility)
        assertAligned(stage)
    }

    @Test
    fun dragThenReleaseKeepsThePauseGlyphAndHidesTheClock() {
        val stage = stage(width = 1080, height = 2400)
        stage.view(R.id.pauseIcon).visibility = View.VISIBLE
        val seek = stage.view(R.id.seek) as SeekBar
        dispatch(seek, MotionEvent.ACTION_DOWN, seek.width * 0.5f, seek.height / 2f)
        stage.relayout()
        assertEquals(View.VISIBLE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.GONE, stage.view(R.id.bottomBlock).visibility)
        try {
            dispatch(seek, MotionEvent.ACTION_UP, seek.width * 0.7f, seek.height / 2f)
        } catch (_: UnsatisfiedLinkError) {
            // A committed seek prepares the player. This host has no ijk library.
        }
        assertFalse(stage.scrubbing)
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.bottomBlock).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.pauseIcon).visibility)
    }

    @Test
    fun changingTheClipOrRotatingClearsAPortraitScrub() {
        val stage = stage(width = 1080, height = 1920)
        val seek = stage.view(R.id.seek) as SeekBar
        dispatch(seek, MotionEvent.ACTION_DOWN, seek.width * 0.4f, seek.height / 2f)
        assertTrue(stage.scrubbing)
        stage.holder.bind(sample(itemKey = "next", caption = "下一条占位"), false)
        stage.relayout()
        assertFalse(stage.scrubbing)
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.bottomBlock).visibility)
        assertEquals("@placeholder", stage.text(R.id.account).text.toString())

        dispatch(seek, MotionEvent.ACTION_DOWN, seek.width * 0.4f, seek.height / 2f)
        stage.adapter.screenLandscape = true
        stage.holder.updatePresentation()
        stage.relayout()
        assertFalse(stage.scrubbing)
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.VISIBLE, stage.text(R.id.positionText).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.bottomBlock).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.muteButton).visibility)
        assertEquals(View.GONE, stage.view(R.id.portraitChromeButton).visibility)
        assertTrue(stage.text(R.id.positionText).text.toString().isNotEmpty())

        stage.adapter.screenLandscape = false
        stage.holder.updatePresentation()
        stage.relayout()
        assertEquals(View.GONE, stage.text(R.id.positionText).visibility)
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.GONE, stage.view(R.id.muteButton).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
    }

    @Test
    fun hidingChromeKeepsTheHideButtonAndDropsTheClockAfterRelease() {
        val stage = stage(width = 1080, height = 1920)
        var toggles = 0
        stage.onToggle = { toggles += 1 }
        stage.view(R.id.portraitChromeButton).performClick()
        assertEquals(1, toggles)
        val seek = stage.view(R.id.seek) as SeekBar
        dispatch(seek, MotionEvent.ACTION_DOWN, seek.width * 0.3f, seek.height / 2f)
        stage.adapter.chromeVisible = false
        stage.holder.layoutChrome()
        stage.relayout()
        assertEquals(View.VISIBLE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.GONE, stage.view(R.id.bottomBlock).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
        assertEquals(View.GONE, stage.view(R.id.playlistButton).visibility)
        assertEquals("显示", stage.text(R.id.portraitChromeLabel).text.toString())
        val hiddenLift = (stage.view(R.id.sideScroller).layoutParams as FrameLayout.LayoutParams).bottomMargin
        dispatch(seek, MotionEvent.ACTION_CANCEL, seek.width * 0.3f, seek.height / 2f)
        stage.relayout()
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.GONE, stage.view(R.id.seekColumn).visibility)
        assertEquals(View.GONE, stage.view(R.id.bottomBlock).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
        stage.adapter.chromeVisible = true
        stage.holder.layoutChrome()
        stage.relayout()
        val shown = (stage.view(R.id.sideScroller).layoutParams as FrameLayout.LayoutParams).bottomMargin
        assertTrue("hidden=$hiddenLift shown=$shown", hiddenLift > shown)
        assertEquals("隐藏", stage.text(R.id.portraitChromeLabel).text.toString())
        assertEquals(View.VISIBLE, stage.view(R.id.playlistButton).visibility)
    }

    @Test
    fun longCopyAndAMissingSensitiveMarkStayAboveTheSeekBar() {
        listOf(1080 to 2400, 720 to 1280, 480 to 800).forEach { (width, height) ->
            val stage = stage(width = width, height = height, sensitive = false, caption = "占位说明".repeat(80))
            stage.text(R.id.caption).maxLines = 12
            stage.text(R.id.caption).textSize = 28f
            stage.relayout()
            assertEquals(View.GONE, stage.view(R.id.sensitive).visibility)
            assertAligned(stage)
            val block = stage.view(R.id.bottomBlock)
            val seekTop = stage.view(R.id.seekColumn).top
            assertTrue("$width x $height block=${block.bottom} seek=$seekTop", block.top < seekTop)
            assertTrue(block.bottom - block.paddingBottom <= seekTop)
        }
    }

    @Test
    fun landscapeKeepsTheSoundButtonAndTheAlwaysOnClock() {
        val stage = stage(width = 1920, height = 1080, landscape = true, bottomInsetDp = 24)
        assertEquals(View.VISIBLE, stage.view(R.id.muteButton).visibility)
        assertEquals(View.GONE, stage.view(R.id.portraitChromeButton).visibility)
        assertEquals(View.VISIBLE, stage.text(R.id.positionText).visibility)
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.bottomBlock).visibility)
        val before = stage.text(R.id.positionText).text.toString()
        assertTrue(before.contains(" / "))
        val seek = stage.view(R.id.seek) as SeekBar
        dispatch(seek, MotionEvent.ACTION_DOWN, seek.width * 0.6f, seek.height / 2f)
        stage.relayout()
        assertEquals(View.VISIBLE, stage.view(R.id.scrubPreview).visibility)
        assertEquals(View.VISIBLE, stage.text(R.id.positionText).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.bottomBlock).visibility)
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        dispatch(seek, MotionEvent.ACTION_CANCEL, seek.width * 0.6f, seek.height / 2f)
        stage.relayout()
        assertEquals(View.GONE, stage.view(R.id.scrubPreview).visibility)
        assertEquals(View.VISIBLE, stage.text(R.id.positionText).visibility)
        assertNotEquals("", stage.text(R.id.positionText).text.toString())
    }

    @Test
    fun settingsCopyNoLongerClaimsAPortraitSoundButton() {
        val settings = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/SettingsScreen.kt").readText()
        assertTrue(settings.contains("关闭视频声音，横屏按钮与此相同"))
        assertTrue(settings.contains("竖屏用右侧隐藏按钮"))
        assertFalse(settings.contains("与画面声音按钮相同"))
        assertFalse(settings.contains("竖屏仍用右上角"))
        assertFalse(settings.contains("声音按钮"))
        val swipe = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/CatalogPageSwipe.kt").readText()
        assertTrue(swipe.contains("CatalogPageFlingVelocityDp"))
        val bar = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/MainTabBar.kt").readText()
        assertTrue(bar.contains("fun MainTabBar"))
    }

    private fun assertAligned(stage: Stage) {
        val block = stage.view(R.id.bottomBlock)
        val time = stage.view(R.id.portraitScrubTime)
        val margin = (time.layoutParams as FrameLayout.LayoutParams).bottomMargin
        assertEquals(block.paddingBottom, margin)
        assertTrue(margin > stage.adapter.bottomInset)
        val gap = (PlayerChrome.PORTRAIT_TIME_GAP_DP * stage.activity.resources.displayMetrics.density).toInt()
        val seekTop = stage.adapter.bottomInset +
            (PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP * stage.activity.resources.displayMetrics.density).toInt() +
            (PlayerChrome.SEEK_BAR_DP * stage.activity.resources.displayMetrics.density).toInt()
        assertEquals(seekTop + gap, margin)
        if (stage.view(R.id.sensitive).visibility == View.VISIBLE) {
            val sensitive = stage.view(R.id.sensitive)
            assertEquals(block.height - block.paddingBottom, sensitive.bottom)
        } else {
            val meta = stage.view(R.id.meta)
            assertEquals(block.height - block.paddingBottom, meta.bottom)
        }
    }

    private fun stage(
        width: Int,
        height: Int,
        landscape: Boolean = false,
        bottomInsetDp: Int = 96,
        sensitive: Boolean = true,
        caption: String = "厂房航拍占位，不是真实片源",
    ): Stage {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        var scrubbing = false
        var onToggle: () -> Unit = {}
        val adapter = FeedAdapter(
            onOpen = {},
            onRematch = {},
            onToggleMute = {},
            onUserPaused = {},
            onScrubbing = { scrubbing = it },
            onOpenPlaylist = {},
            onOpenQuality = {},
            onToggleOrientation = {},
            onVideoTap = { true },
            onChromeNudged = {},
            onToggleChrome = { onToggle() },
        )
        adapter.screenLandscape = landscape
        adapter.bottomInset = (bottomInsetDp * activity.resources.displayMetrics.density).toInt()
        adapter.topInset = (24 * activity.resources.displayMetrics.density).toInt()
        val holder = adapter.onCreateViewHolder(root, 0)
        root.addView(holder.itemView, FrameLayout.LayoutParams(width, height))
        val stage = Stage(activity, adapter, holder, width, height, { scrubbing }, { onToggle = it })
        holder.bind(sample(sensitive = sensitive, caption = caption), false)
        stage.relayout()
        return stage
    }

    private fun dispatch(view: View, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sample(
        itemKey: String = "item-1",
        sensitive: Boolean = true,
        caption: String = "厂房航拍占位，不是真实片源",
    ): ClipEntity {
        return ClipEntity(
            catalogId = "local",
            itemKey = itemKey,
            postId = "post-1",
            mediaKey = "media-1",
            account = "placeholder",
            postUrl = "",
            caption = caption,
            createdAtShanghai = "2026-11-24 08:00",
            createdAtEpochMs = 0L,
            possiblySensitive = sensitive,
            mediaType = "video",
            durationMs = 15_000L,
            durationLabel = "0:15",
            width = 1920,
            height = 1080,
            previewImageUrl = "",
            mp4Url = "https://example.com/placeholder.mp4",
            bitRate = 800_000,
            sortIndex = 0,
        )
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found from ${System.getProperty("user.dir")}")
    }

    private class Stage(
        val activity: AppCompatActivity,
        val adapter: FeedAdapter,
        val holder: FeedAdapter.Holder,
        val width: Int,
        val height: Int,
        private val scrubbingOf: () -> Boolean,
        private val toggleOf: (() -> Unit) -> Unit,
    ) {
        val scrubbing: Boolean get() = scrubbingOf()
        var onToggle: () -> Unit
            get() = {}
            set(value) = toggleOf(value)

        fun view(id: Int): View = holder.itemView.findViewById(id)

        fun text(id: Int): TextView = view(id) as TextView

        fun relayout() {
            val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            repeat(2) {
                holder.itemView.measure(widthSpec, heightSpec)
                holder.itemView.layout(0, 0, width, height)
                holder.layoutChrome()
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
    }
}
