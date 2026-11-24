package com.holyvideo.app.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.holyvideo.app.R
import com.holyvideo.app.catalog.PlayerChrome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class PlayerRailTest {
    @Test
    fun topBarImportIsGoneAndLibraryImportRemains() {
        val activity = activity()
        val feed = activity.layoutInflater.inflate(R.layout.activity_feed, null)
        val top = feed.findViewById<LinearLayout>(R.id.topBar)
        assertEquals(4, top.childCount)
        assertEquals(R.id.chromeToggle, top.getChildAt(top.childCount - 1).id)
        FeedTopBar.apply(top, landscape = false, chromeVisible = true)
        assertEquals(View.GONE, top.visibility)
        FeedTopBar.apply(top, landscape = true, chromeVisible = true)
        assertEquals(View.GONE, top.visibility)
        assertEquals(View.GONE, top.findViewById<View>(R.id.catalogButton).visibility)
        assertEquals(View.GONE, top.findViewById<View>(R.id.accountButton).visibility)
        assertEquals(View.GONE, top.findViewById<View>(R.id.counter).visibility)
        assertEquals(View.GONE, top.findViewById<View>(R.id.chromeToggle).visibility)
        FeedTopBar.apply(top, landscape = true, chromeVisible = false)
        assertEquals(View.GONE, top.visibility)
        assertEquals(R.id.counter, top.getChildAt(top.childCount - 2).id)
        assertNotNull(feed.findViewById(R.id.emptyAction))
        assertNotNull(feed.findViewById(R.id.pageShell))
        assertNotNull(feed.findViewById(R.id.playBar))
        val descriptions = (0 until top.childCount).map { top.getChildAt(it).contentDescription?.toString().orEmpty() }
        assertFalse(descriptions.any { it.contains("导入") })
        assertFalse(descriptions.any { it.contains("资料库") })

        val root = repoRoot()
        assertFalse(File(root, "app/src/main/res/drawable/ic_import.xml").exists())
        val feedSource = File(root, "app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt").readText()
        assertFalse(feedSource.contains("importButton"))
        assertFalse(feedSource.contains("libraryButton"))
        assertTrue(feedSource.contains("onTab = ::selectTab"))
        assertFalse(feedSource.contains("settingsButton"))
        assertFalse(feedSource.contains("onOpenSettings"))
        assertTrue(feedSource.contains("launchImport()"))
        val library = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/LibraryScreen.kt").readText()
        assertTrue(library.contains("\"导入\""))
        assertFalse(library.contains("导入 JSON 并播放"))
        val importer = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/ImportScreen.kt").readText()
        assertTrue(importer.contains("从 X 生成"))
        assertTrue(importer.contains("从 Telegram 生成"))
        assertTrue(importer.contains("导入文件"))
        assertTrue(importer.contains("选择文件"))
    }

    @Test
    fun railOrderPutsLandscapeWhereTheOriginalPostWas() {
        val holder = holder(toggles = { })
        val rail = holder.itemView.findViewById<LinearLayout>(R.id.sideRail)
        val column = holder.itemView.findViewById<LinearLayout>(R.id.sideColumn)
        assertEquals(R.id.portraitChromeButton, column.getChildAt(0).id)
        assertEquals(4, rail.childCount)
        assertEquals(R.id.muteButton, rail.getChildAt(0).id)
        assertEquals(R.id.playlistButton, rail.getChildAt(1).id)
        assertEquals(R.id.qualityButton, rail.getChildAt(2).id)
        assertEquals(R.id.orientationButton, rail.getChildAt(3).id)
        assertEquals(1, count(holder.itemView, R.id.orientationButton))
        assertEquals("横屏", holder.itemView.findViewById<TextView>(R.id.orientationLabel).text.toString())
        val railText = (0 until rail.childCount).joinToString(" ") { childText(rail.getChildAt(it)) }
        assertFalse(railText.contains("设置"))
        assertFalse(railText.contains("原帖"))
        val status = holder.itemView.findViewById<TextView>(R.id.statusOpen)
        assertEquals("打开原帖", status.text.toString())
        assertFalse(isDescendant(rail, status))
        assertNotNull(holder.itemView.findViewById(R.id.player))
        assertNotNull(holder.itemView.findViewById(R.id.seek))
        assertFalse(File(repoRoot(), "app/src/main/res/drawable/ic_open.xml").exists())
        val adapterSource = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/FeedAdapter.kt").readText()
        assertTrue(adapterSource.contains("postUrl"))
        assertTrue(adapterSource.contains("statusOpen"))
        assertFalse(adapterSource.contains("openButton"))
        assertFalse(adapterSource.contains("settingsButton"))
    }

    @Test
    fun landscapeClickStillTogglesAndIsNotDuplicated() {
        var toggles = 0
        var nudges = 0
        val holder = holder(toggles = { toggles += 1 }, nudges = { nudges += 1 })
        holder.itemView.findViewById<View>(R.id.orientationButton).performClick()
        assertEquals(1, toggles)
        assertEquals(1, nudges)
        holder.itemView.findViewById<View>(R.id.playlistButton).performClick()
        assertEquals(1, toggles)
        assertEquals(2, nudges)
    }

    @Test
    fun portraitAndLandscapeRailsSitOnTheTimeRow() {
        val tall = place(width = 1080, height = 2400, landscape = false, bottomInsetDp = 48, endInsetDp = 12, textSizeSp = 13f)
        assertAligned(tall, scrolls = false)
        val small = place(width = 720, height = 700, landscape = false, bottomInsetDp = 24, endInsetDp = 0, textSizeSp = 13f)
        assertAligned(small, scrolls = true)
        val wide = place(width = 1920, height = 480, landscape = true, bottomInsetDp = 16, endInsetDp = 48, textSizeSp = 13f)
        assertAligned(wide, scrolls = true)
        val aboveBar = place(width = 1080, height = 2400, landscape = false, bottomInsetDp = 96, endInsetDp = 12, textSizeSp = 13f)
        assertAligned(aboveBar, scrolls = false)
        val largeType = place(width = 1080, height = 2400, landscape = true, bottomInsetDp = 48, endInsetDp = 0, textSizeSp = 80f)
        assertAligned(largeType, scrolls = false)
        val button = largeType.holder.itemView.findViewById<View>(R.id.orientationButton)
        val margin = (largeType.holder.itemView.findViewById<View>(R.id.sideColumn).layoutParams as FrameLayout.LayoutParams).bottomMargin
        val seekTop = largeType.adapter.bottomInset + dp(largeType.activity, PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP) +
            dp(largeType.activity, PlayerChrome.SEEK_BAR_DP)
        assertTrue("large type margin=$margin seekTop=$seekTop button=${button.height}", margin >= seekTop)
        assertEquals(View.GONE, largeType.holder.itemView.findViewById<View>(R.id.muteButton).visibility)
        assertEquals(View.GONE, largeType.holder.itemView.findViewById<View>(R.id.positionText).visibility)
    }

    @Test
    fun hiddenChromeRemovesTheRailAndRestoresTheSameAlignment() {
        val placed = place(width = 1080, height = 2400, landscape = false, bottomInsetDp = 36, endInsetDp = 8, textSizeSp = 13f)
        placed.adapter.chromeVisible = false
        placed.holder.layoutChrome()
        assertEquals(View.VISIBLE, placed.holder.itemView.findViewById<View>(R.id.sideColumn).visibility)
        assertEquals(View.VISIBLE, placed.holder.itemView.findViewById<View>(R.id.portraitChromeButton).visibility)
        assertEquals(View.GONE, placed.holder.itemView.findViewById<View>(R.id.playlistButton).visibility)
        assertEquals(View.GONE, placed.holder.itemView.findViewById<View>(R.id.muteButton).visibility)
        assertEquals("显示", placed.holder.itemView.findViewById<TextView>(R.id.portraitChromeLabel).text.toString())
        assertEquals(View.GONE, placed.holder.itemView.findViewById<View>(R.id.seekColumn).visibility)
        val hiddenMargin = (placed.holder.itemView.findViewById<View>(R.id.sideColumn).layoutParams as FrameLayout.LayoutParams).bottomMargin
        placed.adapter.chromeVisible = true
        placed.holder.layoutChrome()
        val shownMargin = (placed.holder.itemView.findViewById<View>(R.id.sideColumn).layoutParams as FrameLayout.LayoutParams).bottomMargin
        assertTrue(hiddenMargin > shownMargin)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, placed.holder.itemView.findViewById<View>(R.id.sideColumn).visibility)
        assertAligned(placed, scrolls = false)
    }

    private fun assertAligned(placed: Placed, scrolls: Boolean) {
        val lp = placed.holder.itemView.findViewById<View>(R.id.sideColumn).layoutParams as FrameLayout.LayoutParams
        val button = placed.holder.itemView.findViewById<View>(R.id.orientationButton)
        val seekTop = placed.adapter.bottomInset +
            dp(placed.activity, PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP) +
            dp(placed.activity, PlayerChrome.SEEK_BAR_DP)
        val timeRow = dp(placed.activity, PlayerChrome.PORTRAIT_TIME_SLOT_DP)
        val expected = PlayerChrome.sideRailBottomMarginPx(
            bottomInsetPx = placed.adapter.bottomInset,
            seekBarPx = dp(placed.activity, PlayerChrome.SEEK_BAR_DP),
            seekPaddingBottomPx = dp(placed.activity, PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP),
            timeRowPx = timeRow,
            lastButtonPx = button.height,
        )
        assertEquals(expected, lp.bottomMargin)
        assertTrue("margin=${lp.bottomMargin} seekTop=$seekTop", lp.bottomMargin >= seekTop)
        assertEquals(Gravity.END or Gravity.BOTTOM, lp.gravity)
        assertEquals(scrolls, lp.height != ViewGroup.LayoutParams.WRAP_CONTENT)
        if (scrolls) {
            assertTrue(lp.height > 0)
            assertTrue(lp.topMargin > 0)
        }
        val endPad = dp(placed.activity, if (placed.adapter.screenLandscape) 4 else 8)
        assertEquals(placed.adapter.endInset + endPad, lp.marginEnd)
        if (scrolls) {
            val rail = placed.holder.itemView.findViewById<LinearLayout>(R.id.sideRail)
            val last = rail.getChildAt(rail.childCount - 1)
            val visibleBottom = placed.scroller.scrollY + placed.scroller.height
            assertTrue(
                "last=${last.bottom} visible=$visibleBottom scroll=${placed.scroller.scrollY}",
                last.bottom <= visibleBottom + 2 && last.bottom > placed.scroller.scrollY,
            )
        }
        val rail = placed.holder.itemView.findViewById<LinearLayout>(R.id.sideRail)
        val visible = (0 until rail.childCount).map { rail.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
        val hide = placed.holder.itemView.findViewById<View>(R.id.portraitChromeButton)
        assertEquals(View.VISIBLE, hide.visibility)
        assertEquals(0, (hide.layoutParams as LinearLayout.LayoutParams).topMargin)
        assertEquals(3, visible.size)
        val gaps = visible.map { (it.layoutParams as LinearLayout.LayoutParams).topMargin }
        assertEquals(1, gaps.distinct().size)
        assertTrue(gaps.first() > 0)
    }

    private fun place(
        width: Int,
        height: Int,
        landscape: Boolean,
        bottomInsetDp: Int,
        endInsetDp: Int,
        textSizeSp: Float,
    ): Placed {
        var toggles = 0
        val activity = activity()
        val parent = FrameLayout(activity)
        activity.setContentView(parent)
        val adapter = adapter(toggles = { toggles += 1 }, nudges = {})
        adapter.screenLandscape = landscape
        adapter.bottomInset = dp(activity, bottomInsetDp)
        adapter.endInset = dp(activity, endInsetDp)
        adapter.topInset = dp(activity, 24)
        val holder = adapter.onCreateViewHolder(parent, 0)
        parent.addView(holder.itemView, FrameLayout.LayoutParams(width, height))
        val time = holder.itemView.findViewById<TextView>(R.id.positionText)
        time.text = "0:05 / 0:20"
        time.textSize = textSizeSp
        val specW = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val specH = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        holder.itemView.measure(specW, specH)
        holder.itemView.layout(0, 0, width, height)
        holder.layoutChrome()
        shadowOf(Looper.getMainLooper()).idle()
        holder.itemView.measure(specW, specH)
        holder.itemView.layout(0, 0, width, height)
        holder.layoutChrome()
        shadowOf(Looper.getMainLooper()).idle()
        return Placed(activity, adapter, holder, holder.itemView.findViewById(R.id.sideScroller), toggles)
    }

    private fun holder(toggles: () -> Unit, nudges: () -> Unit = {}): FeedAdapter.Holder {
        val activity = activity()
        val parent = FrameLayout(activity)
        return adapter(toggles, nudges).onCreateViewHolder(parent, 0)
    }

    private fun adapter(toggles: () -> Unit, nudges: () -> Unit): FeedAdapter {
        return FeedAdapter(
            onOpen = {},
            onRematch = {},
            onToggleMute = {},
            onUserPaused = {},
            onScrubbing = {},
            onOpenPlaylist = {},
            onOpenQuality = {},
            onToggleOrientation = toggles,
            onVideoTap = { true },
            onChromeNudged = nudges,
            onToggleChrome = {},
        )
    }

    private class Placed(
        val activity: AppCompatActivity,
        val adapter: FeedAdapter,
        val holder: FeedAdapter.Holder,
        val scroller: View,
        val toggles: Int,
    )

    private fun activity(): AppCompatActivity {
        return Robolectric.buildActivity(HostActivity::class.java).setup().get()
    }

    private fun dp(activity: AppCompatActivity, value: Int): Int {
        return (value * activity.resources.displayMetrics.density).toInt()
    }

    private fun childText(view: View): String {
        if (view is TextView) return view.text?.toString().orEmpty()
        if (view is ViewGroup) {
            return (0 until view.childCount).joinToString(" ") { childText(view.getChildAt(it)) }
        }
        return ""
    }

    private fun count(view: View, id: Int): Int {
        var found = if (view.id == id) 1 else 0
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) found += count(view.getChildAt(index), id)
        }
        return found
    }

    private fun isDescendant(parent: View, child: View): Boolean {
        var cursor: View? = child
        while (cursor != null) {
            if (cursor === parent) return true
            cursor = cursor.parent as? View
        }
        return false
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
}
