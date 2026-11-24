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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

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
        assertEquals(View.GONE, stage.text(R.id.positionText).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.bottomBlock).visibility)
        assertEquals(View.GONE, stage.view(R.id.muteButton).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
        assertEquals("竖屏", stage.text(R.id.orientationLabel).text.toString())

        stage.adapter.screenLandscape = false
        stage.holder.updatePresentation()
        stage.relayout()
        assertEquals(View.GONE, stage.text(R.id.positionText).visibility)
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.GONE, stage.view(R.id.muteButton).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
        assertEquals("横屏", stage.text(R.id.orientationLabel).text.toString())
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
        val hiddenLift = (stage.view(R.id.sideColumn).layoutParams as FrameLayout.LayoutParams).bottomMargin
        dispatch(seek, MotionEvent.ACTION_CANCEL, seek.width * 0.3f, seek.height / 2f)
        stage.relayout()
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.GONE, stage.view(R.id.seekColumn).visibility)
        assertEquals(View.GONE, stage.view(R.id.bottomBlock).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
        stage.adapter.chromeVisible = true
        stage.holder.layoutChrome()
        stage.relayout()
        val shown = (stage.view(R.id.sideColumn).layoutParams as FrameLayout.LayoutParams).bottomMargin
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
    fun landscapeMatchesThePortraitClockAndHideButton() {
        listOf(1920 to 1080, 1280 to 720, 960 to 400).forEach { (width, height) ->
            val stage = stage(
                width = width,
                height = height,
                landscape = true,
                bottomInsetDp = 24,
                caption = if (height < 500) "很长的横屏占位说明".repeat(20) else "厂房航拍占位，不是真实片源",
            )
            stage.adapter.startInset = (18 * stage.activity.resources.displayMetrics.density).toInt()
            stage.adapter.endInset = (40 * stage.activity.resources.displayMetrics.density).toInt()
            if (height < 500) stage.text(R.id.caption).maxLines = 8
            stage.relayout()
            assertEquals(View.GONE, stage.view(R.id.muteButton).visibility)
            assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
            stage.assertInside(R.id.portraitChromeButton, "hide ${width}x$height")
            stage.assertInside(R.id.orientationLabel, "direction ${width}x$height")
            assertEquals(View.GONE, stage.text(R.id.positionText).visibility)
            assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
            assertEquals(View.GONE, stage.view(R.id.scrubPreview).visibility)
            assertEquals("竖屏", stage.text(R.id.orientationLabel).text.toString())
            assertInfoOnLandscapeLabel(stage)
            val block = stage.view(R.id.bottomBlock)
            val seekTop = stage.view(R.id.seekColumn).top
            assertTrue("$width x $height last above seek", block.bottom - block.paddingBottom <= seekTop + 1)
            showClock(stage, "0:09 / 0:19")
            assertEquals(View.GONE, stage.view(R.id.bottomBlock).visibility)
            assertEquals(View.GONE, stage.view(R.id.scrubPreview).visibility)
            assertClockCentered(stage, "landscape ${width}x$height")
            val seek = stage.view(R.id.seek) as SeekBar
            dispatch(seek, MotionEvent.ACTION_CANCEL, seek.width * 0.4f, seek.height / 2f)
            stage.relayout()
            assertEquals(View.VISIBLE, stage.view(R.id.bottomBlock).visibility)
            assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
            assertInfoOnLandscapeLabel(stage)
        }
    }

    @Test
    fun landscapeHideRestoresAndAShortScrubDoesNotLeak() {
        val stage = stage(width = 1920, height = 1080, landscape = true, bottomInsetDp = 20, sensitive = false)
        stage.adapter.chromeVisible = false
        stage.holder.layoutChrome()
        stage.relayout()
        assertEquals(View.VISIBLE, stage.view(R.id.portraitChromeButton).visibility)
        stage.assertInside(R.id.portraitChromeButton, "hidden landscape")
        assertEquals(View.GONE, stage.view(R.id.orientationButton).visibility)
        assertEquals("显示", stage.text(R.id.portraitChromeLabel).text.toString())
        val hidden = (stage.view(R.id.sideColumn).layoutParams as FrameLayout.LayoutParams).bottomMargin
        stage.adapter.chromeVisible = true
        stage.holder.layoutChrome()
        stage.relayout()
        val shown = (stage.view(R.id.sideColumn).layoutParams as FrameLayout.LayoutParams).bottomMargin
        assertTrue("hidden=$hidden shown=$shown", hidden > shown)
        assertEquals("隐藏", stage.text(R.id.portraitChromeLabel).text.toString())
        showClock(stage, "1:02 / 3:40")
        assertClockCentered(stage, "landscape after restore")
        stage.holder.bind(sample(itemKey = "next", caption = "下一条", sensitive = false), false)
        stage.relayout()
        assertFalse(stage.scrubbing)
        assertEquals(View.GONE, stage.view(R.id.portraitScrubTime).visibility)
        assertEquals(View.VISIBLE, stage.view(R.id.bottomBlock).visibility)
    }

    @Test
    fun scrubClockIsCenteredOnTheWholeFrameWhileTheRailStaysOnTheRight() {
        listOf(480 to 800, 720 to 1280, 1080 to 1920, 1080 to 2400, 1440 to 2560).forEach { (width, height) ->
            val stage = stage(
                width = width,
                height = height,
                bottomInsetDp = 48,
                caption = "短",
            )
            stage.adapter.startInset = 0
            stage.adapter.endInset = (36 * stage.activity.resources.displayMetrics.density).toInt()
            stage.relayout()
            assertInfoOnLandscapeLabel(stage)
            showClock(stage, "0:09 / 0:19")
            assertClockCentered(stage, "${width}x$height")
        }
    }

    @Test
    fun clockStaysCenteredAfterInsetsFontAndCopyChange() {
        val stage = stage(width = 1080, height = 1920, bottomInsetDp = 64)
        stage.adapter.startInset = (20 * stage.activity.resources.displayMetrics.density).toInt()
        stage.adapter.endInset = (72 * stage.activity.resources.displayMetrics.density).toInt()
        stage.relayout()
        assertInfoOnLandscapeLabel(stage)
        showClock(stage, "0:02 / 1:05:09")
        assertClockCentered(stage, "asymmetric insets")
        val seek = stage.view(R.id.seek) as SeekBar
        dispatch(seek, MotionEvent.ACTION_CANCEL, seek.width * 0.4f, seek.height / 2f)
        stage.adapter.bottomInset = (140 * stage.activity.resources.displayMetrics.density).toInt()
        stage.adapter.endInset = (12 * stage.activity.resources.displayMetrics.density).toInt()
        stage.text(R.id.orientationLabel).textSize = 22f
        stage.text(R.id.sensitive).textSize = 18f
        stage.relayout()
        assertInfoOnLandscapeLabel(stage)
        showClock(stage, "12:34:56 / 23:59:59")
        assertClockCentered(stage, "after inset and type change")
        val time = stage.text(R.id.portraitScrubTime)
        val params = time.layoutParams as FrameLayout.LayoutParams
        assertEquals(0, params.marginStart)
        assertEquals(0, params.marginEnd)
        val seekTop = stage.view(R.id.seekColumn).top + stage.view(R.id.seek).top
        assertTrue("time=${time.bottom} seek=$seekTop", time.bottom <= seekTop)
    }

    @Test
    @Config(sdk = [33], fontScale = 1.3f, qualifiers = "port-xxhdpi")
    fun largeFontStillCentersTheClockAndMeetsTheLandscapeWord() {
        val stage = stage(width = 1080, height = 2400, bottomInsetDp = 72, sensitive = false, caption = "很长的占位说明".repeat(30))
        stage.text(R.id.caption).maxLines = 12
        stage.adapter.endInset = (24 * stage.activity.resources.displayMetrics.density).toInt()
        stage.relayout()
        assertEquals(View.GONE, stage.view(R.id.sensitive).visibility)
        assertInfoOnLandscapeLabel(stage)
        showClock(stage, "0:09 / 0:19")
        assertClockCentered(stage, "font 1.3")
    }

    @Test
    fun settingsCopyNoLongerClaimsAPortraitSoundButton() {
        val settings = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/SettingsScreen.kt").readText()
        assertTrue(settings.contains("关闭视频声音"))
        assertTrue(settings.contains("到时收起横屏界面"))
        assertFalse(settings.contains("横屏按钮与此相同"))
        assertFalse(settings.contains("竖屏用右侧隐藏按钮"))
        assertFalse(settings.contains("与画面声音按钮相同"))
        assertFalse(settings.contains("竖屏仍用右上角"))
        assertFalse(settings.contains("声音按钮"))
        val swipe = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/CatalogPageSwipe.kt").readText()
        assertTrue(swipe.contains("CatalogPageFlingVelocityDp"))
        val bar = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/MainTabBar.kt").readText()
        assertTrue(bar.contains("fun MainTabBar"))
    }

    private fun assertAligned(stage: Stage) {
        assertInfoOnLandscapeLabel(stage)
        val time = stage.view(R.id.portraitScrubTime)
        val margin = (time.layoutParams as FrameLayout.LayoutParams).bottomMargin
        assertEquals(0, (time.layoutParams as FrameLayout.LayoutParams).marginStart)
        assertEquals(0, (time.layoutParams as FrameLayout.LayoutParams).marginEnd)
        assertTrue(margin > stage.adapter.bottomInset)
        val gap = (PlayerChrome.PORTRAIT_TIME_GAP_DP * stage.activity.resources.displayMetrics.density).toInt()
        val seekClear = stage.adapter.bottomInset +
            (PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP * stage.activity.resources.displayMetrics.density).toInt() +
            (PlayerChrome.SEEK_BAR_DP * stage.activity.resources.displayMetrics.density).toInt()
        assertEquals(seekClear + gap, margin)
    }

    private fun showClock(stage: Stage, label: String) {
        val seek = stage.view(R.id.seek) as SeekBar
        dispatch(seek, MotionEvent.ACTION_DOWN, seek.width * 0.4f, seek.height / 2f)
        stage.text(R.id.portraitScrubTime).text = label
        stage.relayout()
    }

    private fun assertClockCentered(stage: Stage, label: String) {
        val time = stage.text(R.id.portraitScrubTime)
        val root = stage.holder.itemView
        val textLayout = time.layout
        assertNotNull("$label has no text layout", textLayout)
        val lineLeft = time.totalPaddingLeft + textLayout!!.getLineLeft(0)
        val lineRight = time.totalPaddingLeft + textLayout.getLineRight(0)
        val center = time.left + (lineLeft + lineRight) / 2f
        val frame = root.width / 2f
        assertTrue(
            "$label center=$center frame=$frame view=${time.left}+${time.width} root=${root.width}",
            abs(center - frame) <= 1f,
        )
        val density = stage.activity.resources.displayMetrics.density
        val oldStart = stage.adapter.startInset + (16 * density).toInt()
        val oldEnd = stage.adapter.endInset + (80 * density).toInt()
        val inner = (root.width - oldStart - oldEnd).coerceAtLeast(0)
        val oldCenter = oldStart + inner / 2f
        if (abs(oldCenter - frame) > 2f) {
            assertTrue(
                "$label center=$center still sits in the inset box at $oldCenter",
                abs(center - frame) + 1f < abs(center - oldCenter),
            )
        }
        val rail = stage.view(R.id.sideColumn)
        val endGap = root.width - rail.right
        val railEndDp = if (stage.adapter.screenLandscape) 4 else 8
        val expectedEnd = stage.adapter.endInset + (railEndDp * density).toInt()
        assertTrue(
            "$label rail ${rail.left}-${rail.right} endGap=$endGap expected=$expectedEnd",
            rail.width > 0 && rail.visibility == View.VISIBLE && abs(endGap - expectedEnd) <= 2,
        )
    }

    private fun assertInfoOnLandscapeLabel(stage: Stage) {
        val root = stage.holder.itemView
        val last = if (stage.view(R.id.sensitive).visibility == View.VISIBLE) {
            stage.view(R.id.sensitive)
        } else {
            stage.view(R.id.meta)
        }
        val label = stage.text(R.id.orientationLabel)
        val word = if (stage.adapter.screenLandscape) "竖屏" else "横屏"
        assertEquals(word, label.text.toString())
        val lastBottom = bottomIn(last, root)
        val labelBottom = bottomIn(label, root)
        assertTrue("last=$lastBottom label=$labelBottom", lastBottom > 0 && labelBottom > 0)
        assertTrue(
            "last=$lastBottom label=$labelBottom",
            abs(lastBottom - labelBottom) <= 1,
        )
    }

    private fun bottomIn(view: View, ancestor: View): Int {
        if (view.height <= 0) return -1
        var top = 0
        var current: View? = view
        while (current != null && current !== ancestor) {
            top += current.top
            val parent = current.parent as? View ?: return -1
            if (parent is android.widget.ScrollView) top -= parent.scrollY
            current = parent
        }
        if (current !== ancestor) return -1
        return top + view.height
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

        fun assertInside(id: Int, label: String) {
            val target = view(id)
            val targetAt = IntArray(2)
            val rootAt = IntArray(2)
            target.getLocationInWindow(targetAt)
            holder.itemView.getLocationInWindow(rootAt)
            val top = targetAt[1] - rootAt[1]
            assertTrue(
                "$label top=$top height=${target.height} root=${holder.itemView.height}",
                target.height > 0 && top >= 0 && top + target.height <= holder.itemView.height,
            )
        }

        fun text(id: Int): TextView = view(id) as TextView

        fun relayout() {
            val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            repeat(3) {
                holder.itemView.measure(widthSpec, heightSpec)
                holder.itemView.layout(0, 0, width, height)
                holder.layoutChrome()
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
    }
}
