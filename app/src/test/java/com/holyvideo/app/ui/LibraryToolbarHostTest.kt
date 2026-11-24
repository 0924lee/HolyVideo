package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.FileImportForm
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.ImportMethod
import com.holyvideo.app.ui.compose.ImportPage
import com.holyvideo.app.ui.compose.LibraryBody
import com.holyvideo.app.ui.compose.SettingsScreen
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
    fun footerOrderSizeAndOneTapKeepsBatchMeaning() {
        val counts = Counts()
        val page = mount(Appearance(choice = ThemeChoice.Light), catalogs(3), extraBottom = 72.dp, counts = counts)
        try {
            val update = button(page, "更新")
            val imports = button(page, "导入")
            val export = button(page, "导出")
            assertTrue(update.left < imports.left)
            assertTrue(imports.left < export.left)
            assertTrue(update.right <= imports.left)
            assertTrue(imports.right <= export.left)
            assertEquals(width(update), width(imports), 2f)
            assertEquals(width(imports), width(export), 2f)
            assertEquals(height(update), height(imports), 2f)
            assertEquals(height(imports), height(export), 2f)
            val minHeight = 36f * page.resources.displayMetrics.density
            assertTrue("button height ${height(update)}", height(update) >= minHeight)
            val minWidth = 200f
            assertTrue("button width ${width(update)}", width(update) >= minWidth)
            val gap = imports.left - update.right
            assertTrue("gap $gap", gap in 12f..48f)
            assertTrue(abs(update.top - imports.top) <= 2f)
            assertTrue(abs(export.top - imports.top) <= 2f)
            assertFalse(isDisabled(page, "更新"))
            tap(page, update)
            tap(page, imports)
            tap(page, export)
            assertEquals(1, counts.updates)
            assertEquals(1, counts.imports)
            assertEquals(1, counts.exports)
            assertEquals(0, counts.oneUpdates)
            tap(page, update)
            assertEquals(2, counts.updates)
            assertEquals(0, counts.oneUpdates)
            val play = buttonAbove(page, "播放", imports.top)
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
            assertTrue(isDisabled(empty, "更新"))
            assertTrue(isDisabled(empty, "导出"))
            assertFalse(isDisabled(empty, "导入"))
            tap(empty, button(empty, "更新"))
            tap(empty, button(empty, "导出"))
            tap(empty, button(empty, "导入"))
            assertEquals(0, counts.updates)
            assertEquals(0, counts.exports)
            assertEquals(1, counts.imports)
            absent(empty)
        } finally {
            release(empty)
        }
        val locked = open(emptyList(), refreshing = false, importing = true, counts = counts)
        try {
            assertTrue(isDisabled(locked, "导入"))
            tap(locked, button(locked, "导入"))
            assertEquals(1, counts.imports)
        } finally {
            release(locked)
        }
        val busy = open(catalogs(2), refreshing = true, importing = false, counts = counts, status = "2/4")
        try {
            assertTrue(texts(busy).joinToString(" | "), texts(busy).any { it == "2/4" })
            assertTrue(isDisabled(busy, "更新"))
            assertTrue(isDisabled(busy, "导出"))
            assertFalse(isDisabled(busy, "导入"))
            tap(busy, button(busy, "更新"))
            tap(busy, button(busy, "取消"))
            assertEquals(0, counts.updates)
            assertEquals(1, counts.cancels)
            assertEquals(0, counts.oneUpdates)
        } finally {
            release(busy)
        }
        val ready = open(catalogs(2), refreshing = false, importing = false, counts = counts)
        try {
            tap(ready, button(ready, "更新"))
            tap(ready, button(ready, "导出"))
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
            val footer = button(tall, "导入")
            val title = placedText(tall, "末卡") ?: error("last title was not placed")
            val play = placedActions(tall, "播放").last()
            assertTrue("title ${title.bottom} footer ${footer.top}", title.top > 80f && title.bottom < footer.top)
            assertTrue("play ${play.bottom} footer ${footer.top}", play.bottom <= footer.top + 1f)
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
            org.robolectric.shadows.ShadowChoreographer.setPaused(false)
            val before = draw(page)
            val node = nodes(page).firstOrNull { scrollBy(it) != null } ?: error("no scroll")
            repeat(4) { scrollBy(node)?.invoke(0f, 4000f) }
            repeat(8) {
                shadowOf(Looper.getMainLooper()).idleFor(16, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
            settle(page)
            val after = draw(page)
            val footerTop = blueBand(after).first
            var padding = 0
            var y = footerTop - 1
            while (y >= 0 && isPage(after.getPixel(after.width / 2, y))) {
                padding += 1
                y -= 1
            }
            assertTrue("page padding above footer was $padding", padding >= 8)
            val card = (footerTop - 80 downTo 80).firstOrNull { y ->
                isCard(after.getPixel(after.width / 2, y))
            }
            assertTrue("the last card is not in view above the footer", card != null && card < footerTop)
            assertTrue("scrolling did not move the list", !sameStrip(before, after, 180, footerTop - 40))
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
            val update = button(page, "更新")
            val imports = button(page, "导入")
            val export = button(page, "导出")
            assertEquals(width(update), width(imports), 3f)
            assertEquals(width(imports), width(export), 3f)
            assertEquals(height(update), height(imports), 3f)
            assertTrue(texts(page).any { it == "更新" })
            assertTrue(texts(page).any { it == "导入" })
            assertTrue(texts(page).any { it == "导出" })
            assertTrue(texts(page).any { it == "资源" })
            tap(page, update)
            assertEquals(1, counts.updates)
            absent(page)
            release(page)
        } finally {
            org.robolectric.RuntimeEnvironment.setQualifiers(previousQualifiers)
            org.robolectric.RuntimeEnvironment.setFontScale(previousFont)
        }
    }

    @Test
    fun lightAndDarkHostPreviews() {
        saveLibrary("rendered-preview-library-light-not-a-phone.png", ThemeChoice.Light)
        saveLibrary("rendered-preview-library-dark-not-a-phone.png", ThemeChoice.Dark)
        saveImport("rendered-preview-import-light-not-a-phone.png", ThemeChoice.Light)
        saveImport("rendered-preview-import-dark-not-a-phone.png", ThemeChoice.Dark)
        saveSettings("rendered-preview-settings-light-not-a-phone.png", ThemeChoice.Light)
        saveSettings("rendered-preview-settings-dark-not-a-phone.png", ThemeChoice.Dark)
    }

    private fun saveLibrary(name: String, choice: ThemeChoice) {
        val page = mount(Appearance(choice = choice), catalogs(3), extraBottom = 72.dp, height = 1920)
        try {
            assertTrue(texts(page).any { it == "资源" })
            assertTrue(texts(page).any { it == "更新" && button(page, "更新").top > 400f })
            write(name, draw(page))
        } finally {
            release(page)
        }
    }

    private fun saveImport(name: String, choice: ThemeChoice) {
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
        assertTrue(texts(page).any { it.contains("不采集、不选文件") })
        assertTrue(texts(page).any { it.contains("点按钮才打开文件选择") })
        write(name, draw(page))
        release(page)
    }

    private fun saveSettings(name: String, choice: ThemeChoice) {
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
        assertTrue(texts(page).any { it == "下次启动生效，不改正在播放的地址。" })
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
                    onRename = {},
                    onDelete = {},
                )
            }
        }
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
            onRename = {},
            onDelete = {},
        )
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
        val node = nodes(host).firstOrNull { scrollBy(it) != null } ?: error("no scroll")
        val action = scrollBy(node) ?: error("no scroll action")
        repeat(6) { action.invoke(0f, 6000f) }
        settle(host)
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

    private fun placedText(host: View, label: String): Hit? {
        return nodes(host).map { hitOf(it) to textOf(it) }
            .filter { (hit, text) -> text == label && hit.bottom - hit.top > 2f }
            .maxByOrNull { it.first.top }
            ?.first
    }

    private fun button(host: View, label: String): Hit {
        val labeled = nodes(host).filter { textOf(it) == label }.maxByOrNull { hitOf(it).top }
            ?: error("missing $label")
        return clickableAround(labeled)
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
        val labeled = nodes(host).filter { textOf(it) == label }.maxByOrNull { hitOf(it).top } ?: return false
        var current: Any? = labeled
        while (current != null) {
            val config = current.javaClass.getMethod("getConfig").invoke(current) as SemanticsConfiguration
            if (config.contains(SemanticsProperties.Disabled)) return true
            current = parentOf(current)
        }
        return false
    }

    private fun tap(host: View, hit: Hit) {
        val x = (hit.left + hit.right) / 2f
        val y = (hit.top + hit.bottom) / 2f
        val down = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        host.dispatchTouchEvent(MotionEvent.obtain(down, down + 80L, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun settle(host: View) {
        shadowOf(Looper.getMainLooper()).idle()
        host.measure(
            MeasureSpec.makeMeasureSpec(host.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(host.height, MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, host.width, host.height)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun layout(page: ComposeView, width: Int, height: Int) {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
        }
        shadowOf(Looper.getMainLooper()).idle()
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

    private class Counts {
        var imports = 0
        var exports = 0
        var updates = 0
        var cancels = 0
        var plays = 0
        var oneUpdates = 0
    }
}
