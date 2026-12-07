package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.catalogBatchEnabled
import com.holyvideo.app.ui.compose.emptyLibraryMarkSize
import com.holyvideo.app.ui.compose.FileImportForm
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.ImportMethod
import com.holyvideo.app.ui.compose.ImportPage
import com.holyvideo.app.ui.compose.LibraryBody
import com.holyvideo.app.ui.compose.MainTabBar
import com.holyvideo.app.ui.compose.SettingsScreen
import top.yukonga.miuix.kmp.theme.MiuixTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * API 31 host renders of the resource page. These are not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class LibraryToolbarHostTest {
    @Test
    fun menuOrderAndOneTapKeepsBatchMeaning() {
        val counts = Counts()
        val page = mount(Appearance(choice = ThemeChoice.Light), catalogs(3), extraBottom = 72.dp, counts = counts)
        try {
            assertFalse(texts(page).any { it == "资源导出" })
            val update = batch(page, "资源更新")
            val imports = batch(page, "资源导入")
            val export = batch(page, "资源导出")
            val base = batch(page, "秘密基地")
            assertTrue(
                "order u=${update.top}/${update.bottom}/${update.left} i=${imports.top}/${imports.left} e=${export.top}/${export.left} b=${base.top}/${base.left}",
                update.top < imports.top && imports.top < export.top && export.top < base.top,
            )
            assertEquals(export.left, base.left, 6f)
            assertFalse(texts(page).any { it == "网站" })
            assertEquals(update.left, imports.left, 6f)
            assertEquals(imports.left, export.left, 6f)
            assertEquals(width(update), width(imports), 6f)
            assertEquals(width(imports), width(export), 6f)
            val label = nodes(page).filter { textOf(it) == "资源更新" }.map { hitOf(it) }.maxBy { width(it) }
            val density = page.resources.displayMetrics.density
            assertTrue(
                "menu ${width(update)} label ${width(label)}",
                width(update) >= width(label) && width(update) <= width(label) + 72f * density,
            )
            assertTrue("menu stays under the 200dp floor ${width(update)}", width(update) < 160f * density)
            val minHeight = 36f * page.resources.displayMetrics.density
            assertTrue("item height ${height(update)}", height(update) >= minHeight)
            assertFalse(batchDisabled(page, "资源更新"))
            activate(page, "资源更新")
            activate(page, "资源导入")
            activate(page, "资源导出")
            assertEquals(1, counts.updates)
            assertEquals(1, counts.imports)
            assertEquals(1, counts.exports)
            assertEquals(0, counts.oneUpdates)
            activate(page, "资源更新")
            assertEquals(2, counts.updates)
            assertEquals(0, counts.oneUpdates)
            val play = button(page, "播放")
            tap(page, play)
            assertEquals(1, counts.plays)
            assertEquals(2, counts.updates)
            absent(page)
        } finally {
            release(page)
        }
    }

    @Test
    fun emptyRefreshingAndPickerReturnStaySingleShot() {
        val counts = Counts()
        val empty = open(emptyList(), refreshing = false, importing = false, counts = counts)
        try {
            assertTrue(texts(empty).any { it == "还没有目录" })
            assertTrue(batchDisabled(empty, "资源更新"))
            assertTrue(batchDisabled(empty, "资源导出"))
            assertFalse(batchDisabled(empty, "资源导入"))
            activate(empty, "资源更新")
            activate(empty, "资源导出")
            activate(empty, "资源导入")
            assertEquals(0, counts.updates)
            assertEquals(0, counts.exports)
            assertEquals(1, counts.imports)
            absent(empty)
        } finally {
            release(empty)
        }
        val locked = open(emptyList(), refreshing = false, importing = true, counts = counts)
        try {
            assertTrue(texts(locked).any { it == "还没有目录" })
            assertTrue(tagged(locked, "library-busy") != null)
            // Opening the glass menu needs frames, and idleFor does not return while the
            // import spinner's infinite transition is running. The enabled rule is shared.
            assertFalse(catalogBatchEnabled(importing = true, refreshing = false, hasCatalogs = false, action = "导入"))
            assertEquals(1, counts.imports)
        } finally {
            release(locked)
        }
        val busy = open(catalogs(2), refreshing = true, importing = false, counts = counts, status = "2/4")
        try {
            assertTrue(texts(busy).joinToString(" | "), texts(busy).any { it == "2/4" })
            assertTrue(batchDisabled(busy, "资源更新"))
            assertTrue(batchDisabled(busy, "资源导出"))
            assertFalse(batchDisabled(busy, "资源导入"))
            activate(busy, "资源更新")
            assertTrue(invokeMenu(busy, "取消"))
            assertEquals(0, counts.updates)
            assertEquals(1, counts.cancels)
            assertEquals(0, counts.oneUpdates)
        } finally {
            release(busy)
        }
        val ready = open(catalogs(2), refreshing = false, importing = false, counts = counts)
        try {
            activate(ready, "资源更新")
            activate(ready, "资源导出")
            assertEquals(1, counts.updates)
            assertEquals(1, counts.exports)
            assertEquals(0, counts.oneUpdates)
        } finally {
            release(ready)
        }
    }

    @Test
    fun lastCardScrollsFullyAboveTheFooter() {
        val tall = mount(
            Appearance(choice = ThemeChoice.Light),
            catalogs = catalogs(3),
            extraBottom = 72.dp,
            height = 2400,
        )
        try {
            val floor = tall.height - 72f * tall.resources.displayMetrics.density
            val title = placedText(tall, "末卡") ?: error("last title was not placed")
            val play = placedActions(tall, "播放").last()
            assertTrue("title ${title.bottom} floor $floor", title.top > 80f && title.bottom < floor)
            assertTrue("play ${play.bottom} floor $floor", play.bottom <= floor + 1f)
            assertTrue(play.top > title.top)
        } finally {
            release(tall)
        }
        val page = mount(
            Appearance(choice = ThemeChoice.Light),
            catalogs = catalogs(4),
            extraBottom = 72.dp,
            height = 1200,
        )
        try {
            val before = draw(page)
            scrollToEnd(page)
            val after = draw(page)
            val title = placedText(page, "末卡") ?: error("last title was not placed")
            val floor = page.height - 72f * page.resources.displayMetrics.density
            assertTrue("title ${title.bottom} floor $floor", title.bottom < floor)
            assertTrue("scrolling did not move the list", !sameStrip(before, after, 180, floor.toInt() - 40))
            absent(page)
        } finally {
            release(page)
        }
    }

    @Test
    fun narrowLargeTypeKeepsEqualButtons() {
        val previousQualifiers = org.robolectric.RuntimeEnvironment.getQualifiers()
        val previousFont = org.robolectric.RuntimeEnvironment.getFontScale()
        org.robolectric.RuntimeEnvironment.setQualifiers("sw320dp-port-xxhdpi")
        org.robolectric.RuntimeEnvironment.setFontScale(1.6f)
        try {
            val counts = Counts()
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
            val page = ComposeView(activity)
            activity.setContentView(page)
            val density = activity.resources.displayMetrics.density
            val width = (320f * density).toInt()
            page.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                    body(catalogs(2), extraBottom = 48.dp, counts = counts)
                }
            }
            layout(page, width, (640f * density).toInt())
            val update = batch(page, "资源更新")
            val imports = batch(page, "资源导入")
            val export = batch(page, "资源导出")
            assertEquals(width(update), width(imports), 6f)
            assertEquals(width(imports), width(export), 6f)
            assertTrue(update.top < imports.top && imports.top < export.top)
            assertTrue(texts(page).any { it == "资源更新" })
            assertTrue(texts(page).any { it == "资源导入" })
            assertTrue(texts(page).any { it == "资源导出" })
            assertTrue(texts(page).any { it == "资源" })
            activate(page, "资源更新")
            assertEquals(1, counts.updates)
            absent(page)
            release(page)
        } finally {
            org.robolectric.RuntimeEnvironment.setQualifiers(previousQualifiers)
            org.robolectric.RuntimeEnvironment.setFontScale(previousFont)
        }
    }

    @Test
    fun productionShellLetsCardsPassTheButtonsAndTheRealBar() {
        val counts = Counts()
        val tabs = TabSink()
        val page = shell(ThemeChoice.Light, catalogs(8), counts = counts, tabs = tabs, height = 1600)
        try {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            val before = draw(page)
            val settings = tabLabel(page, "设置")
            assertFalse(texts(page).any { it == "资源导出" })
            val scroll = hitOf(scrollNode(page))
            assertTrue(
                "list viewport ${scroll.bottom} ends above the bar ${settings.top}",
                scroll.bottom > settings.top,
            )
            scrollBy(scrollNode(page))?.invoke(0f, 900f)
            repeat(6) { shadowOf(Looper.getMainLooper()).idleFor(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
            settle(page)
            val mid = draw(page)
            assertTrue("mid scroll did not move the list", !sameStrip(before, mid, 180, settings.top.toInt() - 40))
            val beside = cardBesideBar(mid, settings, page.resources.displayMetrics.density, light = true)
            assertTrue("a card is not visible beside the bar", beside)
            val plays = counts.plays
            activate(page, "资源更新")
            assertEquals(1, counts.updates)
            assertEquals(plays, counts.plays)
            assertEquals(0, counts.imports)
            assertEquals(0, counts.exports)
            tap(page, settings)
            assertEquals(MainTab.Settings, tabs.tab)
            assertEquals(1, counts.updates)
            assertEquals(0, counts.imports)
            assertEquals(0, counts.exports)
            absent(page)
        } finally {
            release(page)
        }
    }

    @Test
    fun productionShellScrollClearsTheLastCard() {
        val page = shell(ThemeChoice.Light, catalogs(6), height = 1400)
        try {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            val settings = tabLabel(page, "设置")
            scrollToEnd(page)
            settle(page)
            val title = placedText(page, "末卡") ?: error("last title was not placed: ${dumpNodes(page)}")
            val file = placedText(page, "kept-file-name.json") ?: error("last file name was not placed")
            val play = placedActions(page, "播放").filter { it.bottom <= settings.top + 1f }.maxByOrNull { it.top }
                ?: error("last play action was not placed above the bar")
            assertTrue("title ${title.bottom} bar ${settings.top}", title.bottom <= settings.top + 1f)
            assertTrue("file ${file.bottom} bar ${settings.top}", file.bottom <= settings.top + 1f)
            assertTrue("play ${play.bottom} bar ${settings.top}", play.bottom <= settings.top + 1f)
            assertTrue(play.bottom < settings.top)
        } finally {
            release(page)
        }
    }

    @Test
    fun productionShellEmptyShortAndGestureInsets() {
        val counts = Counts()
        val empty = shell(ThemeChoice.Light, emptyList(), counts = counts, height = 1600)
        try {
            val note = placedText(empty, "还没有目录") ?: error("empty copy missing")
            val mark = tagged(empty, "empty-library-mark") ?: error("empty mark missing")
            val settings = tabLabel(empty, "设置")
            assertTrue("mark ${mark.bottom} bar ${settings.top}", mark.bottom < settings.top)
            assertTrue("copy ${note.top} mark ${mark.bottom}", note.top >= mark.top)
            assertTrue("copy was covered by the bar", settings.top - note.bottom > 8f)
            assertTrue(hitOf(scrollNode(empty)).bottom > settings.top - 8f)
            assertTrue(batchDisabled(empty, "资源更新"))
            assertTrue(batchDisabled(empty, "资源导出"))
            activate(empty, "资源更新")
            activate(empty, "资源导入")
            assertEquals(0, counts.updates)
            assertEquals(1, counts.imports)
        } finally {
            release(empty)
        }
        val short = shell(ThemeChoice.Dark, catalogs(1), height = 1600)
        try {
            val title = placedText(short, "末卡") ?: error("short title missing")
            val settings = tabLabel(short, "设置")
            assertTrue("short card started too low: ${title.top}", title.top < 700f)
            assertTrue(title.bottom < settings.top)
            assertTrue(hitOf(scrollNode(short)).bottom > settings.top - 8f)
            val bitmap = draw(short)
            write("rendered-preview-library-shell-short-dark-not-a-phone.png", bitmap)
        } finally {
            release(short)
        }
        val system = shell(ThemeChoice.System, catalogs(3), height = 1600)
        try {
            val settings = tabLabel(system, "设置")
            assertTrue(hitOf(scrollNode(system)).bottom > settings.top - 8f)
            val update = batch(system, "资源更新")
            val imports = batch(system, "资源导入")
            val export = batch(system, "资源导出")
            assertEquals(width(update), width(imports), 6f)
            assertEquals(width(imports), width(export), 6f)
        } finally {
            release(system)
        }
        val insetCounts = Counts()
        val inset = shell(ThemeChoice.Light, catalogs(5), counts = insetCounts, height = 1800)
        try {
            dispatchBars(inset, status = 96, nav = 144)
            layout(inset, 1080, 1801, frames = 3)
            layout(inset, 1080, 1800, frames = 4)
            val title = headerTitle(inset)
            val settings = tabLabel(inset, "设置")
            assertTrue(
                "status inset did not move the page, title=${title.top} holder=${statusTop(inset)}",
                title.top >= 88f,
            )
            assertTrue(hitOf(scrollNode(inset)).bottom > settings.top - 8f)
            activate(inset, "资源导入")
            assertEquals(1, insetCounts.imports)
            assertEquals(0, insetCounts.plays)
        } finally {
            release(inset)
        }
    }

    @Test
    fun productionShellNarrowLargeType() {
        val previousQualifiers = org.robolectric.RuntimeEnvironment.getQualifiers()
        val previousFont = org.robolectric.RuntimeEnvironment.getFontScale()
        org.robolectric.RuntimeEnvironment.setQualifiers("sw320dp-port-xxhdpi")
        org.robolectric.RuntimeEnvironment.setFontScale(1.6f)
        try {
            val counts = Counts()
            val density = org.robolectric.RuntimeEnvironment.getApplication().resources.displayMetrics.density
            val page = shell(
                ThemeChoice.Light,
                catalogs(4),
                counts = counts,
                width = (320f * density).toInt().coerceAtLeast(320),
                height = (700f * density).toInt(),
            )
            try {
                val update = batch(page, "资源更新")
                val imports = batch(page, "资源导入")
                val export = batch(page, "资源导出")
                assertTrue(update.top < imports.top && imports.top < export.top)
                assertEquals(width(update), width(imports), 8f)
                assertEquals(width(imports), width(export), 8f)
                activate(page, "资源更新")
                assertEquals(1, counts.updates)
                assertEquals(0, counts.plays)
            } finally {
                release(page)
            }
        } finally {
            org.robolectric.RuntimeEnvironment.setQualifiers(previousQualifiers)
            org.robolectric.RuntimeEnvironment.setFontScale(previousFont)
        }
    }

    @Test
    fun emptyMarkIsAboutTwiceTheSourceIconAndOnlyShowsWhenEmpty() {
        val counts = Counts()
        val light = shell(ThemeChoice.Light, emptyList(), counts = counts, height = 1600)
        try {
            assertEmptyMark(light)
            val before = counts.imports
            val mark = tagged(light, "empty-library-mark") ?: error("empty mark missing")
            tap(light, mark)
            assertEquals(before, counts.imports)
            activate(light, "资源导入")
            assertEquals(before + 1, counts.imports)
            val lightBitmap = draw(light)
            write("rendered-preview-library-empty-light-not-a-phone.png", lightBitmap)
            assertWatermark(lightBitmap, mark)
        } finally {
            release(light)
        }
        val dark = shell(ThemeChoice.Dark, emptyList(), height = 1600)
        try {
            assertEmptyMark(dark)
            val mark = tagged(dark, "empty-library-mark") ?: error("empty mark missing")
            assertWatermark(draw(dark), mark)
            write("rendered-preview-library-empty-dark-not-a-phone.png", draw(dark))
        } finally {
            release(dark)
        }
        val filled = shell(ThemeChoice.Light, catalogs(2), height = 1600)
        try {
            assertTrue(tagged(filled, "empty-library-mark") == null)
            assertFalse(texts(filled).any { it == "还没有目录" })
            assertTrue(described(filled, "目录操作") != null)
            assertFalse(texts(filled).any { it == "资源导出" })
        } finally {
            release(filled)
        }
        val previousQualifiers = org.robolectric.RuntimeEnvironment.getQualifiers()
        org.robolectric.RuntimeEnvironment.setQualifiers("sw320dp-port-xxhdpi")
        try {
            val density = org.robolectric.RuntimeEnvironment.getApplication().resources.displayMetrics.density
            val narrow = shell(
                ThemeChoice.Light,
                emptyList(),
                width = (320f * density).toInt().coerceAtLeast(320),
                height = (700f * density).toInt(),
            )
            try {
                assertEmptyMark(narrow)
                assertTrue(described(narrow, "目录操作") != null)
            } finally {
                release(narrow)
            }
        } finally {
            org.robolectric.RuntimeEnvironment.setQualifiers(previousQualifiers)
        }
    }

    @Test
    fun lightAndDarkHostPreviews() {
        saveShell("rendered-preview-library-shell-mid-light-not-a-phone.png", ThemeChoice.Light, toEnd = false)
        saveShell("rendered-preview-library-shell-mid-dark-not-a-phone.png", ThemeChoice.Dark, toEnd = false)
        saveShell("rendered-preview-library-shell-end-light-not-a-phone.png", ThemeChoice.Light, toEnd = true)
        saveShell("rendered-preview-library-shell-end-dark-not-a-phone.png", ThemeChoice.Dark, toEnd = true)
        saveLibrary("rendered-preview-library-light-not-a-phone.png", ThemeChoice.Light)
        saveLibrary("rendered-preview-library-dark-not-a-phone.png", ThemeChoice.Dark)
        saveImport("rendered-preview-import-light-not-a-phone.png", ThemeChoice.Light)
        saveImport("rendered-preview-import-dark-not-a-phone.png", ThemeChoice.Dark)
        saveSettings("rendered-preview-settings-light-not-a-phone.png", ThemeChoice.Light)
        saveSettings("rendered-preview-settings-dark-not-a-phone.png", ThemeChoice.Dark)
    }

    private fun saveLibrary(name: String, choice: ThemeChoice) {
        val page = shell(choice, catalogs(6), height = 1920)
        try {
            assertTrue(texts(page).any { it == "资源" })
            assertTrue(described(page, "目录操作") != null)
            assertFalse(texts(page).any { it == "资源导出" })
            write(name, draw(page))
        } finally {
            release(page)
        }
    }

    private fun saveImport(name: String, choice: ThemeChoice) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = choice)) {
                ImportPage(
                    method = ImportMethod.File,
                    onMethod = {},
                    onBack = {},
                    x = {},
                    telegram = {},
                    file = {
                        FileImportForm(importing = false, message = "", enabled = true, onPick = {})
                    },
                )
            }
        }
        layout(page, 1080, 1920)
        assertFalse(texts(page).any { it.contains("不采集、不选文件") })
        assertTrue(texts(page).any { it.contains("点按钮才打开文件选择") })
        write(name, draw(page))
        release(page)
    }

    private fun saveSettings(name: String, choice: ThemeChoice) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = choice)) {
                SettingsScreen(
                    settings = PlayerSettings(),
                    muted = false,
                    onSettings = {},
                    onMuted = {},
                    onClearCache = {},
                    onExportDebug = {},
                )
            }
        }
        layout(page, 1080, 2400)
        assertTrue(texts(page).any { it == "滑到就播" })
        assertFalse(texts(page).any { it.contains("下次启动生效") })
        assertFalse(texts(page).any { it.contains("保存到你选的位置") })
        write(name, draw(page))
        release(page)
    }

    private fun open(
        catalogs: List<CatalogEntity>,
        refreshing: Boolean,
        importing: Boolean,
        counts: Counts = Counts(),
        status: String = "",
        height: Int = 1800,
    ): ComposeView {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Dark)) {
                LibraryBody(
                    catalogs = catalogs,
                    loading = false,
                    importing = importing,
                    refreshing = refreshing,
                    refreshStatus = status,
                    previews = false,
                    extraBottom = 72.dp,
                    onImport = { counts.imports += 1 },
                    onExportAll = { counts.exports += 1 },
                    onUpdateAll = { counts.updates += 1 },
                    onCancelRefresh = { counts.cancels += 1 },
                    onPlay = { counts.plays += 1 },
                    onUpdate = { counts.oneUpdates += 1 },
                    onRename = { counts.renames += 1 },
                    onDelete = { counts.deletes += 1 },
                )
            }
        }
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        layout(page, 1080, height)
        return page
    }

    private fun mount(
        appearance: Appearance,
        catalogs: List<CatalogEntity>,
        extraBottom: androidx.compose.ui.unit.Dp = 0.dp,
        refreshing: () -> Boolean = { false },
        importing: () -> Boolean = { false },
        refreshStatus: () -> String = { "" },
        counts: Counts = Counts(),
        height: Int = 1800,
    ): ComposeView {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(appearance) {
                body(catalogs, extraBottom, refreshing, importing, refreshStatus, counts)
            }
        }
        layout(page, 1080, height)
        return page
    }

    @Composable
    private fun body(
        catalogs: List<CatalogEntity>,
        extraBottom: androidx.compose.ui.unit.Dp,
        refreshing: () -> Boolean = { false },
        importing: () -> Boolean = { false },
        refreshStatus: () -> String = { "" },
        counts: Counts,
    ) {
        LibraryBody(
            catalogs = catalogs,
            loading = false,
            importing = importing(),
            refreshing = refreshing(),
            refreshStatus = refreshStatus(),
            previews = false,
            extraBottom = extraBottom,
            onImport = { counts.imports += 1 },
            onExportAll = { counts.exports += 1 },
            onUpdateAll = { counts.updates += 1 },
            onCancelRefresh = { counts.cancels += 1 },
            onPlay = { counts.plays += 1 },
            onUpdate = { counts.oneUpdates += 1 },
            onRename = { counts.renames += 1 },
            onDelete = { counts.deletes += 1 },
        )
    }

    private fun shell(
        choice: ThemeChoice,
        catalogs: List<CatalogEntity>,
        counts: Counts = Counts(),
        refreshing: Boolean = false,
        importing: Boolean = false,
        width: Int = 1080,
        height: Int = 1800,
        tabs: TabSink = TabSink(),
    ): ComposeView {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            ShellChrome(
                choice = choice,
                catalogs = catalogs,
                counts = counts,
                refreshing = refreshing,
                importing = importing,
                onTab = { tabs.tab = it },
            )
        }
        layout(page, width, height, frames = 8)
        return page
    }

    @Composable
    private fun ShellChrome(
        choice: ThemeChoice,
        catalogs: List<CatalogEntity>,
        counts: Counts,
        refreshing: Boolean,
        importing: Boolean,
        onTab: (MainTab) -> Unit,
    ) {
        HolyTheme(Appearance(choice = choice, floatingBar = true)) {
            val density = LocalDensity.current
            val navPx = WindowInsets.navigationBars.getBottom(density)
            var barPx by remember { mutableIntStateOf(0) }
            val extra = with(density) { ShellNavigation.pageExtraBottomPx(navPx, barPx, barPx > 0).toDp() }
            Box(Modifier.fillMaxSize().background(GroupedSurface.page(MiuixTheme.colorScheme))) {
                LibraryBody(
                    catalogs = catalogs,
                    loading = false,
                    importing = importing,
                    refreshing = refreshing,
                    refreshStatus = "",
                    previews = false,
                    extraBottom = extra,
                    onImport = { counts.imports += 1 },
                    onExportAll = { counts.exports += 1 },
                    onUpdateAll = { counts.updates += 1 },
                    onCancelRefresh = { counts.cancels += 1 },
                    onPlay = { counts.plays += 1 },
                    onUpdate = { counts.oneUpdates += 1 },
                    onRename = { counts.renames += 1 },
                    onDelete = { counts.deletes += 1 },
                )
                MainTabBar(
                    selected = MainTab.Resources,
                    floating = true,
                    surface = BarSurface.Solid,
                    backdrop = null,
                    onSelect = onTab,
                    onHeight = { px -> if (px != barPx) barPx = px },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    private fun saveShell(name: String, choice: ThemeChoice, toEnd: Boolean) {
        val page = shell(choice, catalogs(8), height = 1920)
        try {
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            if (toEnd) {
                scrollToEnd(page)
            } else {
                scrollBy(scrollNode(page))?.invoke(0f, 900f)
                repeat(6) { shadowOf(Looper.getMainLooper()).idleFor(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
                settle(page)
            }
            val settings = tabLabel(page, "设置")
            val bitmap = draw(page)
            if (!toEnd) {
                assertTrue(
                    cardBesideBar(
                        bitmap,
                        settings,
                        page.resources.displayMetrics.density,
                        light = choice == ThemeChoice.Light,
                    ),
                )
            } else {
                val title = placedText(page, "末卡") ?: error("last title missing in $name")
                assertTrue("${title.bottom} vs ${settings.top}", title.bottom <= settings.top + 1f)
            }
            assertTrue(texts(page).any { it == "资源" })
            assertTrue(texts(page).any { it == "设置" })
            write(name, bitmap)
        } finally {
            release(page)
        }
    }

    private fun assertOrder(update: Hit, imports: Hit, export: Hit) {
        assertTrue(update.left < imports.left && imports.left < export.left)
        assertTrue(update.right <= imports.left && imports.right <= export.left)
        assertEquals(width(update), width(imports), 3f)
        assertEquals(width(imports), width(export), 3f)
        assertEquals(height(update), height(imports), 3f)
    }

    private fun assertAboveBar(host: View, button: Hit, tab: Hit) {
        val density = host.resources.displayMetrics.density
        val gap = tab.top - button.bottom
        assertTrue("button overlaps the bar, gap=$gap", gap > 8f * density)
        assertTrue("buttons sit too far above the bar, gap=$gap", gap < 96f * density)
    }

    private fun tabLabel(host: View, label: String): Hit {
        return nodes(host)
            .filter { textOf(it) == label }
            .map { hitOf(it) }
            .filter { it.bottom - it.top > 2f }
            .maxByOrNull { it.top }
            ?: error("missing tab $label")
    }

    private fun scrollNode(host: View): Any {
        return nodes(host).filter { scrollBy(it) != null }.maxByOrNull { height(hitOf(it)) }
            ?: error("no scroll")
    }

    private fun cardThroughGap(bitmap: Bitmap, left: Hit, right: Hit): Pair<Boolean, Int> {
        val x = ((left.right + right.left) / 2f).toInt().coerceIn(0, bitmap.width - 1)
        var sample = bitmap.getPixel(x, ((left.top + left.bottom) / 2f).toInt().coerceIn(0, bitmap.height - 1))
        var y = left.top.toInt() + 2
        val end = left.bottom.toInt() - 2
        while (y < end) {
            val pixel = bitmap.getPixel(x, y.coerceIn(0, bitmap.height - 1))
            if (isCard(pixel)) return true to pixel
            sample = pixel
            y += 3
        }
        return false to sample
    }

    private fun cardBesideBar(bitmap: Bitmap, tab: Hit, density: Float, light: Boolean): Boolean {
        val x = (40f * density).toInt().coerceIn(0, bitmap.width - 1)
        var y = tab.top.toInt()
        val end = tab.bottom.toInt().coerceAtMost(bitmap.height - 1)
        while (y <= end) {
            val pixel = bitmap.getPixel(x, y.coerceIn(0, bitmap.height - 1))
            val edge = bitmap.getPixel(2, y.coerceIn(0, bitmap.height - 1))
            val card = if (light) isCard(pixel) else channelGap(edge, pixel) >= 18 && !isBlue(pixel)
            if (card) return true
            y += 3
        }
        return false
    }

    private fun channelGap(first: Int, second: Int): Int {
        return abs(android.graphics.Color.red(first) - android.graphics.Color.red(second)) +
            abs(android.graphics.Color.green(first) - android.graphics.Color.green(second)) +
            abs(android.graphics.Color.blue(first) - android.graphics.Color.blue(second))
    }

    private fun contains(hit: Hit, x: Float, y: Float): Boolean {
        return x in hit.left..hit.right && y in hit.top..hit.bottom
    }

    private fun dumpNodes(host: View): String {
        return nodes(host).mapNotNull { node ->
            val text = textOf(node)
            val scroll = scrollBy(node) != null
            if (text == null && !scroll) return@mapNotNull null
            val hit = hitOf(node)
            "$text@[${hit.top.toInt()},${hit.bottom.toInt()}]" + if (scroll) " scroll" else ""
        }.joinToString(" ; ")
    }

    private fun holderFor(view: View): Any {
        val companion = Class.forName("androidx.compose.foundation.layout.WindowInsetsHolder")
            .getField("Companion")
            .get(null)
        return companion.javaClass.getMethod("getOrCreateFor", View::class.java).invoke(companion, view) as Any
    }

    private fun writeInsets(holder: Any, status: Int, nav: Int) {
        fun apply(getter: String, insets: Insets) {
            val bars = holder.javaClass.getMethod(getter).invoke(holder)
            val setter = bars.javaClass.methods.first { it.name.startsWith("setInsets") && it.parameterCount == 1 }
            setter.invoke(bars, insets)
            bars.javaClass.getMethod("setVisible", Boolean::class.javaPrimitiveType).invoke(bars, true)
        }
        apply("getStatusBars", Insets.of(0, status, 0, 0))
        apply("getNavigationBars", Insets.of(0, 0, 0, nav))
        apply("getSystemBars", Insets.of(0, status, 0, nav))
        apply("getSystemGestures", Insets.of(0, 0, 0, nav))
        apply("getTappableElement", Insets.of(0, 0, 0, nav))
    }

    private fun dispatchBars(view: View, status: Int, nav: Int) {
        val seen = ArrayList<View>()
        fun walk(current: View) {
            seen += current
            if (current is android.view.ViewGroup) {
                for (index in 0 until current.childCount) walk(current.getChildAt(index))
            }
        }
        walk(view.rootView)
        seen.distinct().forEach { writeInsets(holderFor(it), status, nav) }
    }

    private fun statusTop(view: View): String {
        val compose = findComposeView(view) ?: view
        val bars = holderFor(compose).javaClass.getMethod("getStatusBars").invoke(holderFor(compose))
        val insets = bars.javaClass.methods.first { it.name.startsWith("getInsets") && it.parameterCount == 0 }.invoke(bars)
        return insets?.toString() ?: "null"
    }

    private fun catalogs(count: Int): List<CatalogEntity> {
        return List(count) { index ->
            val last = index == count - 1
            CatalogEntity(
                id = "id-$index",
                name = if (last) "末卡" else "目录${index + 1}",
                sourceKind = "imported",
                fileName = "kept-file-name.json",
                storedPath = "/data/catalog.json",
                importedAt = 1L,
                clipCount = 12,
                playableCount = 12,
                sourcePlatform = if (index % 2 == 0) "x" else "telegram",
                sourceAccounts = if (index % 2 == 0) "kept_account" else "kept_channel",
            )
        }
    }

    private fun absent(host: View) {
        val joined = texts(host).joinToString("\n")
        assertFalse(joined.contains("播放全部"))
        assertFalse(joined.contains("导出全部"))
        assertFalse(joined.contains("更新全部"))
        assertFalse(joined.contains("点「导入」"))
        assertTrue(texts(host).any { it == "资源" })
    }

    private fun scrollToEnd(host: View) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val scrolling = nodes(host).filter { scrollBy(it) != null }
        check(scrolling.isNotEmpty()) { "no scroll" }
        scrolling.forEach { node ->
            val action = scrollBy(node) ?: return@forEach
            repeat(6) { action.invoke(0f, 4000f) }
        }
        repeat(8) { shadowOf(Looper.getMainLooper()).idleFor(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
        if (placedText(host, "末卡") == null) {
            val limit = runCatching { tabLabel(host, "设置").top }.getOrDefault(host.height * 0.72f)
            val from = (limit - 90f).coerceAtLeast(220f)
            repeat(10) { dragUp(host, from, 180f) }
        }
        settle(host)
    }

    private fun dragUp(host: View, fromY: Float, toY: Float) {
        val x = host.width * 0.42f
        val start = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, fromY, 0))
        var y = fromY
        var time = start
        while (y - 48f > toY) {
            y -= 48f
            time += 16
            host.dispatchTouchEvent(MotionEvent.obtain(start, time, MotionEvent.ACTION_MOVE, x, y, 0))
            shadowOf(Looper.getMainLooper()).idleFor(16, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        host.dispatchTouchEvent(MotionEvent.obtain(start, time + 16, MotionEvent.ACTION_UP, x, toY, 0))
        pump()
    }

    private fun pump() {
        shadowOf(Looper.getMainLooper()).idleFor(32, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private fun scrollBy(node: Any): ((Float, Float) -> Boolean)? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        val action = config.getOrNull(SemanticsActions.ScrollBy) ?: return null
        @Suppress("UNCHECKED_CAST")
        return action.action as (Float, Float) -> Boolean
    }

    private fun blueBand(bitmap: Bitmap): Pair<Int, Int> {
        val rows = (0 until bitmap.height).filter { y ->
            var blue = 0
            var x = 0
            while (x < bitmap.width) {
                if (isBlue(bitmap.getPixel(x, y))) blue += 1
                x += 6
            }
            blue > 20
        }
        check(rows.isNotEmpty()) { "footer buttons were not drawn" }
        return rows.first() to rows.last()
    }

    private fun sameStrip(before: Bitmap, after: Bitmap, top: Int, bottom: Int): Boolean {
        val start = top.coerceAtLeast(0)
        val end = bottom.coerceAtMost(minOf(before.height, after.height) - 1)
        for (y in start..end step 4) {
            for (x in 0 until before.width step 8) {
                if (before.getPixel(x, y) != after.getPixel(x, y)) return false
            }
        }
        return true
    }

    private fun isBlue(pixel: Int): Boolean {
        val red = android.graphics.Color.red(pixel)
        val green = android.graphics.Color.green(pixel)
        val blue = android.graphics.Color.blue(pixel)
        return blue > 180 && red < 120 && green in 80..190
    }

    private fun isPage(pixel: Int): Boolean {
        val red = android.graphics.Color.red(pixel)
        val green = android.graphics.Color.green(pixel)
        val blue = android.graphics.Color.blue(pixel)
        return red in 235..252 && abs(red - green) < 8 && abs(green - blue) < 8
    }

    private fun isCard(pixel: Int): Boolean {
        val red = android.graphics.Color.red(pixel)
        val green = android.graphics.Color.green(pixel)
        val blue = android.graphics.Color.blue(pixel)
        return red > 250 && green > 250 && blue > 250
    }

    private fun placedActions(host: View, label: String): List<Hit> {
        return nodes(host).map { hitOf(it) to textOf(it) }
            .filter { (hit, text) -> text == label && hit.bottom - hit.top > 2f }
            .map { it.first }
            .sortedBy { it.top }
    }

    private fun assertEmptyMark(page: ComposeView) {
        val mark = tagged(page, "empty-library-mark") ?: error("empty mark missing: ${dumpNodes(page)}")
        val note = placedText(page, "还没有目录") ?: error("empty copy missing")
        val title = headerTitle(page)
        val floor = runCatching { tabLabel(page, "设置").top }.getOrDefault(page.height * 0.92f)
        val density = page.resources.displayMetrics.density
        val cardWidth = page.width / density - 32f
        val expected = emptyLibraryMarkSize(cardWidth.dp).value * density
        assertEquals(expected, width(mark), 8f)
        assertEquals(expected, height(mark), 8f)
        assertTrue("mark top ${mark.top} title ${title.bottom}", mark.top > title.bottom + 4f)
        assertTrue("mark bottom ${mark.bottom} floor $floor", mark.bottom < floor - 4f)
        assertTrue(note.top >= mark.bottom - 8f)
        assertTrue(note.bottom < floor)
        assertEquals(page.width / 2f, (mark.left + mark.right) / 2f, 24f)
        val groupMid = (mark.top + note.bottom) / 2f
        val regionMid = (title.bottom + floor) / 2f
        val slack = ((floor - title.bottom) * 0.16f).coerceAtLeast(36f)
        assertTrue("group $groupMid region $regionMid", abs(groupMid - regionMid) <= slack)
        assertFalse(markIsClickable(page))
    }

    private fun assertWatermark(bitmap: Bitmap, mark: Hit) {
        val sampleY = ((mark.top + mark.bottom) / 2f).toInt().coerceIn(0, bitmap.height - 1)
        val page = bitmap.getPixel(6, sampleY)
        var strongest = 0
        var ink = page
        val left = mark.left.toInt().coerceAtLeast(0)
        val right = mark.right.toInt().coerceAtMost(bitmap.width - 1)
        val top = mark.top.toInt().coerceAtLeast(0)
        val bottom = mark.bottom.toInt().coerceAtMost(bitmap.height - 1)
        var y = top
        while (y <= bottom) {
            var x = left
            while (x <= right) {
                val pixel = bitmap.getPixel(x, y)
                val gap = channelGap(page, pixel)
                if (gap > strongest) {
                    strongest = gap
                    ink = pixel
                }
                x += 4
            }
            y += 4
        }
        val corner = bitmap.getPixel(
            (mark.left + 3f).toInt().coerceIn(0, bitmap.width - 1),
            (mark.top + 3f).toInt().coerceIn(0, bitmap.height - 1),
        )
        val spread = maxOf(
            abs(android.graphics.Color.red(ink) - android.graphics.Color.green(ink)),
            abs(android.graphics.Color.green(ink) - android.graphics.Color.blue(ink)),
        )
        assertTrue(
            "watermark contrast $strongest page=${Integer.toHexString(page)} ink=${Integer.toHexString(ink)}",
            strongest in 24..520,
        )
        assertTrue("ink is tinted, spread $spread", spread < 18)
        assertTrue("icon plate gap ${channelGap(page, corner)}", channelGap(page, corner) < 28)
    }

    private fun markIsClickable(host: View): Boolean {
        val node = nodes(host).firstOrNull { tagOf(it) == "empty-library-mark" } ?: return false
        return clickOf(node) != null
    }

    private fun tagged(host: View, tag: String): Hit? {
        return nodes(host).firstOrNull { tagOf(it) == tag }?.let { hitOf(it) }
    }

    private fun tagOf(node: Any): String? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        return config.getOrNull(SemanticsProperties.TestTag)
    }

    private fun placedText(host: View, label: String): Hit? {
        return nodes(host).map { hitOf(it) to textOf(it) }
            .filter { (hit, text) -> text == label && hit.bottom - hit.top > 2f }
            .maxByOrNull { it.first.top }
            ?.first
    }

    private fun openCatalogMenu(host: View) {
        if (texts(host).any { it == "资源导出" }) return
        val opened = invokeDescribed(host, "目录操作")
        check(opened) { "missing catalog menu\n${dumpNodes(host)}" }
        layoutNow(host)
    }

    private fun activate(host: View, label: String) {
        openCatalogMenu(host)
        invokeMenu(host, label)
        layoutNow(host)
    }

    private fun layoutNow(host: View) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val width = host.width.coerceAtLeast(1)
        val height = host.height.coerceAtLeast(1)
        host.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, width, height)
        findComposeView(host)?.let { compose ->
            compose.javaClass.methods.firstOrNull {
                it.name == "measureAndLayoutForTest" && it.parameterCount == 0
            }?.invoke(compose)
        }
        val spinning = tagged(host, "library-busy") != null
        repeat(8) {
            if (!spinning) pump()
            host.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, width, height)
            findComposeView(host)?.let { compose ->
                compose.javaClass.methods.firstOrNull {
                    it.name == "measureAndLayoutForTest" && it.parameterCount == 0
                }?.invoke(compose)
            }
        }
    }

    private fun invokeDescribed(host: View, label: String): Boolean {
        val node = nodes(host).firstOrNull { item ->
            val config = item.javaClass.getMethod("getConfig").invoke(item) as SemanticsConfiguration
            config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == label } == true
        } ?: return false
        return invokeClick(node)
    }

    private fun invokeMenu(host: View, label: String): Boolean {
        val node = nodes(host).lastOrNull { textOf(it) == label } ?: return false
        if (nodeDisabled(node)) return false
        return invokeClick(node)
    }

    private fun nodeDisabled(start: Any): Boolean {
        var current: Any? = start
        while (current != null) {
            val config = current.javaClass.getMethod("getConfig").invoke(current) as SemanticsConfiguration
            if (config.contains(SemanticsProperties.Disabled)) return true
            current = parentOf(current)
        }
        return false
    }

    private fun invokeClick(start: Any): Boolean {
        var current: Any? = start
        while (current != null) {
            val config = current.javaClass.getMethod("getConfig").invoke(current) as SemanticsConfiguration
            val action = config.getOrNull(SemanticsActions.OnClick)?.action
            if (action != null) {
                action.invoke()
                return true
            }
            current = parentOf(current)
        }
        return false
    }

    private fun finishMotion(host: View) {
        layoutNow(host)
    }

    private fun batch(host: View, label: String): Hit {
        openCatalogMenu(host)
        val hits = nodes(host).filter { textOf(it) == label }.map { clickableAround(it) }.distinct()
        check(hits.isNotEmpty()) { "missing $label in the catalog menu\n${dumpNodes(host)}" }
        val export = nodes(host).filter { textOf(it) == "资源导出" }.map { clickableAround(it) }.maxByOrNull { width(it) }
        return if (export == null) {
            hits.maxBy { width(it) }
        } else {
            hits.minBy { abs((it.left + it.right) - (export.left + export.right)) }
        }
    }

    private fun batchDisabled(host: View, label: String): Boolean {
        val target = batch(host, label)
        val labeled = nodes(host).filter { textOf(it) == label }.firstOrNull { node ->
            val hit = clickableAround(node)
            abs(hit.left - target.left) < 3f && abs(hit.top - target.top) < 3f
        } ?: return false
        var current: Any? = labeled
        while (current != null) {
            val config = current.javaClass.getMethod("getConfig").invoke(current) as SemanticsConfiguration
            if (config.contains(SemanticsProperties.Disabled)) return true
            current = parentOf(current)
        }
        return false
    }

    private fun described(host: View, label: String): Hit? {
        val node = nodes(host).firstOrNull { item ->
            val config = item.javaClass.getMethod("getConfig").invoke(item) as SemanticsConfiguration
            config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == label } == true
        } ?: return null
        return clickableAround(node)
    }

    private fun button(host: View, label: String): Hit {
        val hits = nodes(host).filter { textOf(it) == label }.map { clickableAround(it) }.distinct()
        check(hits.isNotEmpty()) { "missing $label" }
        val widest = hits.maxOf { width(it) }
        return hits.filter { width(it) >= widest - 2f }.maxBy { it.top }
    }

    private fun buttonAbove(host: View, label: String, top: Float): Hit {
        val labeled = nodes(host).filter { textOf(it) == label && hitOf(it).top < top }.minByOrNull { hitOf(it).top }
            ?: error("missing $label above $top")
        return clickableAround(labeled)
    }

    private fun clickableAround(labeled: Any): Hit {
        var current: Any? = labeled
        var chosen = labeled
        while (current != null) {
            if (clickOf(current) != null) chosen = current
            current = parentOf(current)
        }
        return hitOf(chosen)
    }

    private fun isDisabled(host: View, label: String): Boolean {
        val labeled = nodes(host).filter { textOf(it) == label }.maxByOrNull { width(clickableAround(it)) } ?: return false
        var current: Any? = labeled
        while (current != null) {
            val config = current.javaClass.getMethod("getConfig").invoke(current) as SemanticsConfiguration
            if (config.contains(SemanticsProperties.Disabled)) return true
            current = parentOf(current)
        }
        return false
    }

    private fun tap(host: View, hit: Hit) {
        tap(host, (hit.left + hit.right) / 2f, (hit.top + hit.bottom) / 2f)
    }

    private fun tap(host: View, x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        pump()
        host.dispatchTouchEvent(MotionEvent.obtain(down, down + 80L, MotionEvent.ACTION_UP, x, y, 0))
        pump()
    }

    private fun settle(host: View) {
        pump()
        host.measure(
            MeasureSpec.makeMeasureSpec(host.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(host.height, MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, host.width, host.height)
        pump()
    }

    private fun layout(page: ComposeView, width: Int, height: Int, frames: Int = 3) {
        repeat(frames) {
            pump()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
        }
        pump()
    }

    private fun draw(page: ComposeView): Bitmap {
        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        return bitmap
    }

    private fun write(name: String, bitmap: Bitmap) {
        val dir = File(repoRoot(), "build/card-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun release(page: ComposeView) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        page.setContent { }
        page.context.let { context ->
            if (context is android.app.Activity) context.finish()
        }
        shadowOf(Looper.getMainLooper()).idleFor(32, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private fun texts(host: View): List<String> = nodes(host).mapNotNull { textOf(it) }

    private fun parentOf(node: Any): Any? {
        return node.javaClass.methods.firstOrNull { it.name == "getParent" && it.parameterCount == 0 }?.invoke(node)
    }

    private fun clickOf(node: Any): Any? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        return config.getOrNull(SemanticsActions.OnClick)
    }

    private fun hitOf(node: Any): Hit {
        val bounds = node.javaClass.getMethod("getBoundsInRoot").invoke(node)
        return Hit(
            bounds.javaClass.getMethod("getLeft").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getTop").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getRight").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getBottom").invoke(bounds) as Float,
        )
    }

    private fun textOf(node: Any): String? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        return config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }?.ifBlank { null }
    }

    private fun nodes(host: View): List<Any> {
        val android = findComposeView(host) ?: return emptyList()
        val owner = android.javaClass.methods.first { it.name == "getSemanticsOwner" && it.parameterCount == 0 }.invoke(android)
        val root = owner.javaClass.methods.first { it.name == "getUnmergedRootSemanticsNode" && it.parameterCount == 0 }.invoke(owner) as Any
        val all = mutableListOf<Any>()
        fun walk(node: Any) {
            all += node
            val children = node.javaClass.methods.first { it.name == "getChildren" && it.parameterCount == 0 }.invoke(node) as List<*>
            children.filterNotNull().forEach { child -> walk(child) }
        }
        walk(root)
        return all
    }

    private fun findComposeView(view: View): View? {
        if (view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return view
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) {
                findComposeView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }

    private fun width(hit: Hit) = hit.right - hit.left

    private fun height(hit: Hit) = hit.bottom - hit.top

    private data class Hit(val left: Float, val top: Float, val right: Float, val bottom: Float)

    private fun headerTitle(host: View): Hit {
        return nodes(host)
            .filter { textOf(it) == "资源" }
            .map { hitOf(it) }
            .filter { it.bottom - it.top > 2f }
            .minByOrNull { it.top }
            ?: error("missing header")
    }

    private class TabSink {
        var tab = MainTab.Resources
    }

    private class Counts {
        var imports = 0
        var exports = 0
        var updates = 0
        var cancels = 0
        var plays = 0
        var oneUpdates = 0
        var renames = 0
        var deletes = 0

        fun cardActions(): Int = plays + oneUpdates + renames + deletes
    }
}
