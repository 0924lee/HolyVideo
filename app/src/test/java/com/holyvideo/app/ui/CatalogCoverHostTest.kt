package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.CatalogCard
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.catalogMark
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
 * API 31 host renders of the resource card. These are not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class CatalogCoverHostTest {
    @Test
    fun marksFollowTheStoredPlatformOnly() {
        assertTrue(catalogMark("x") === HolyIcons.SourceX)
        assertTrue(catalogMark("telegram") === HolyIcons.SourceTelegram)
        assertTrue(catalogMark("") === HolyIcons.Resources)
        assertTrue(catalogMark("unsupported") === HolyIcons.Resources)
        assertTrue(catalogMark("mixed") === HolyIcons.Resources)
    }

    @Test
    fun lightAndDarkShowThePhotoAndTheFallback() {
        val photo = photoBitmap()
        render("rendered-preview-cover-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light)) {
            Column {
                card(platform = "x", cover = PHOTO_URL, title = "奶咪", preview = photo)
                card(platform = "telegram", cover = "", title = "福利2", preview = null)
            }
        }
        render("rendered-preview-cover-dark-not-a-phone.png", Appearance(choice = ThemeChoice.Dark)) {
            Column {
                card(platform = "x", cover = PHOTO_URL, title = "奶咪", preview = photo)
                card(platform = "x", cover = "", title = "小仙云", preview = null)
                card(platform = "", cover = "", title = "未识别目录", preview = null)
            }
        }
    }

    @Test
    fun photoFillsTheRightSideAndKeepsTheCardCorner() {
        val photo = photoBitmap()
        val bitmap = draw(Appearance(choice = ThemeChoice.Light)) {
            card(platform = "x", cover = PHOTO_URL, title = "奶咪", preview = photo)
        }
        val page = PAGE
        val content = bounds(bitmap) { !near(it, page) }
        val red = bounds(bitmap) { isPhoto(it) }
        assertTrue("photo $red content $content", red.bottom > red.top && content.bottom > content.top)
        assertTrue("photo is flush to the card edge", red.right >= content.right - 4)
        assertTrue("photo reaches the top of the card", red.top <= content.top + 72)
        assertTrue("photo reaches the bottom of the card", red.bottom >= content.bottom - 72)
        assertTrue(
            "photo spans the card height",
            red.bottom - red.top > (content.bottom - content.top) * 0.7f,
        )
        assertTrue(
            "top-right corner stays the page",
            near(bitmap.getPixel(content.right, content.top), page),
        )
        val midY = (content.top + content.bottom) / 2
        assertTrue("right edge is the photo", isPhoto(bitmap.getPixel(content.right.coerceAtMost(bitmap.width - 1), midY)))
        assertFalse("title side is not the photo", isPhoto(bitmap.getPixel(content.left + 24, midY)))
    }

    @Test
    fun missingCoverDoesNotChangeTheCardHeight() {
        val photo = photoBitmap()
        val withPhoto = draw(Appearance(choice = ThemeChoice.Light)) {
            card(platform = "x", cover = PHOTO_URL, title = "同样的标题", preview = photo)
        }
        val without = draw(Appearance(choice = ThemeChoice.Light)) {
            card(platform = "x", cover = "", title = "同样的标题", preview = null)
        }
        val photoBounds = bounds(withPhoto) { !near(it, PAGE) }
        val plainBounds = bounds(without) { !near(it, PAGE) }
        val photoHeight = photoBounds.bottom - photoBounds.top
        val plainHeight = plainBounds.bottom - plainBounds.top
        assertTrue("heights $photoHeight vs $plainHeight", abs(photoHeight - plainHeight) <= 6)
        assertFalse(bounds(without) { isPhoto(it) }.let { it.bottom > it.top })
    }

    @Test
    fun swappedCardsDoNotKeepThePreviousPhoto() {
        val photo = photoBitmap()
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var firstHasPhoto by mutableStateOf(true)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                    Column {
                        CatalogCard(
                            item = sample("a", "x", if (firstHasPhoto) PHOTO_URL else "", "第一张"),
                            busy = false,
                            onPlay = {},
                            onUpdate = {},
                            onRename = {},
                            onDelete = {},
                            preview = if (firstHasPhoto) photo else null,
                        )
                        CatalogCard(
                            item = sample("b", "telegram", if (firstHasPhoto) "" else PHOTO_URL, "第二张"),
                            busy = false,
                            onPlay = {},
                            onUpdate = {},
                            onRename = {},
                            onDelete = {},
                            preview = if (firstHasPhoto) null else photo,
                        )
                    }
                }
            }
        }
        val before = capture(page)
        val upper = photoCenterY(before)
        firstHasPhoto = false
        val after = capture(page)
        val lower = photoCenterY(after)
        assertTrue("photo moved down the list ($upper -> $lower)", lower > upper + 40)
        val topCardBottom = bounds(after) { !near(it, PAGE) }.top + (lower - upper)
        val stuck = (0 until after.width step 3).any { x ->
            (upper - 20).toInt().coerceAtLeast(0).let { y -> isPhoto(after.getPixel(x, y)) }
        }
        assertFalse("the first card kept the previous photo near y=$topCardBottom", stuck)
    }

    @Test
    fun actionsStayTappableAndThePhotoIsNotATarget() {
        val photo = photoBitmap()
        var plays = 0
        var updates = 0
        var renames = 0
        var deletes = 0
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                    card(platform = "x", cover = PHOTO_URL, title = "奶咪", preview = photo, onPlay = { plays += 1 }, onUpdate = { updates += 1 }, onRename = { renames += 1 }, onDelete = { deletes += 1 })
                }
            }
        }
        capture(page)
        val clicks = nodes(page).count { clickOf(it) != null }
        assertEquals(5, clicks)
        assertTrue(tap(page, "更新"))
        assertTrue(tap(page, "改名"))
        assertTrue(tap(page, "移除"))
        assertTrue(tap(page, "播放"))
        assertEquals(1, updates)
        assertEquals(1, renames)
        assertEquals(1, deletes)
        assertEquals(1, plays)
        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        val red = bounds(bitmap) { isPhoto(it) }
        val play = clickableBox(page, "播放")
        assertTrue("play overlaps the photo", play.right <= red.left + 8f)
        assertTrue("play target is tall", play.bottom - play.top >= 48f * page.resources.displayMetrics.density - 4f)
        val x = (red.left + red.right) / 2f
        val y = (play.top + play.bottom) / 2f
        val down = SystemClock.uptimeMillis()
        page.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        page.dispatchTouchEvent(MotionEvent.obtain(down, down + 80L, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, plays)
        assertEquals(1, updates)
    }

    @Test
    @Config(sdk = [31], qualifiers = "sw320dp-port-xxhdpi", fontScale = 1.6f)
    fun narrowLargeTypeKeepsTheTitleAndTheActions() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val title = "这是一个非常长的目录标题用来确认窄屏和大字体仍然能读"
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                    card(platform = "telegram", cover = "", title = title, preview = null)
                }
            }
        }
        val density = page.resources.displayMetrics.density
        val width = (320f * density).toInt()
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1800, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, 1800)
        }
        shadowOf(Looper.getMainLooper()).idle()
        val shown = nodes(page).mapNotNull { textOf(it) }.joinToString("\n")
        assertTrue(shown, shown.contains("这是一个非常长的目录标题"))
        val titleBox = nodes(page).first { textOf(it)?.contains("这是一个非常长的目录标题") == true }
        val titleWidth = widthOf(titleBox)
        assertTrue("title width $titleWidth", titleWidth > width * 0.45f)
        for (label in listOf("更新", "改名", "移除", "播放")) {
            val box = clickableBox(page, label)
            assertTrue("$label width", box.right - box.left > 24f)
            assertTrue("$label height", box.bottom - box.top >= 48f * density - 4f)
        }
        val bitmap = Bitmap.createBitmap(width, 1800, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        File(repoRoot(), "build/card-previews").mkdirs()
        FileOutputStream(File(repoRoot(), "build/card-previews/rendered-preview-cover-narrow-not-a-phone.png")).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Composable
    private fun card(
        platform: String,
        cover: String,
        title: String,
        preview: androidx.compose.ui.graphics.ImageBitmap?,
        onPlay: () -> Unit = {},
        onUpdate: () -> Unit = {},
        onRename: () -> Unit = {},
        onDelete: () -> Unit = {},
    ) {
        CatalogCard(
            item = sample(title, platform, cover, title),
            busy = false,
            onPlay = onPlay,
            onUpdate = onUpdate,
            onRename = onRename,
            onDelete = onDelete,
            preview = preview,
        )
    }

    private fun sample(id: String, platform: String, cover: String, title: String) = CatalogEntity(
        id = id,
        name = title,
        sourceKind = "imported",
        fileName = "very-long-catalog-file-name.json",
        storedPath = "/data/catalog.json",
        importedAt = 1L,
        clipCount = 12,
        playableCount = 12,
        sourcePlatform = platform,
        sourceAccounts = when (platform) {
            "x" -> "example"
            "telegram" -> "channel"
            else -> ""
        },
        coverUrl = cover,
    )

    private fun photoBitmap(): androidx.compose.ui.graphics.ImageBitmap {
        val raw = Bitmap.createBitmap(48, 72, Bitmap.Config.ARGB_8888)
        raw.eraseColor(android.graphics.Color.rgb(24, 36, 220))
        return raw.asImageBitmap()
    }

    private fun render(name: String, appearance: Appearance, content: @androidx.compose.runtime.Composable () -> Unit) {
        val bitmap = draw(appearance, content)
        val dir = File(repoRoot(), "build/card-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun draw(appearance: Appearance, content: @androidx.compose.runtime.Composable () -> Unit): Bitmap {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(appearance) {
                Box(Modifier.fillMaxSize().background(Color(PAGE))) { content() }
            }
        }
        return capture(page)
    }

    private fun capture(page: ComposeView): Bitmap {
        val width = 1080
        val height = 1800
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
        }
        shadowOf(Looper.getMainLooper()).idle()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        return bitmap
    }

    private fun photoCenterY(bitmap: Bitmap): Float {
        var count = 0
        var sum = 0L
        for (y in 0 until bitmap.height step 2) {
            for (x in 0 until bitmap.width step 4) {
                if (isPhoto(bitmap.getPixel(x, y))) {
                    count += 1
                    sum += y
                }
            }
        }
        assertTrue("expected a photo", count > 20)
        return sum.toFloat() / count
    }

    private data class Edges(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun bounds(bitmap: Bitmap, match: (Int) -> Boolean): Edges {
        var left = bitmap.width
        var top = bitmap.height
        var right = -1
        var bottom = -1
        for (y in 0 until bitmap.height step 2) {
            for (x in 0 until bitmap.width step 2) {
                if (!match(bitmap.getPixel(x, y))) continue
                if (x < left) left = x
                if (y < top) top = y
                if (x > right) right = x
                if (y > bottom) bottom = y
            }
        }
        return Edges(left, top, right, bottom)
    }

    private fun isPhoto(pixel: Int): Boolean {
        return android.graphics.Color.blue(pixel) > 190 &&
            android.graphics.Color.red(pixel) < 70 &&
            android.graphics.Color.green(pixel) < 80
    }

    private fun near(pixel: Int, page: Int): Boolean {
        return abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(page)) +
            abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(page)) +
            abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(page)) < 36
    }

    private fun tap(host: View, label: String): Boolean {
        val box = clickableBox(host, label)
        val x = (box.left + box.right) / 2f
        val y = (box.top + box.bottom) / 2f
        val down = SystemClock.uptimeMillis()
        val downResult = host.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        val upResult = host.dispatchTouchEvent(MotionEvent.obtain(down, down + 80L, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        return downResult && upResult
    }

    private data class Hit(val left: Float, val top: Float, val right: Float, val bottom: Float)

    private fun clickableBox(host: View, label: String): Hit {
        val labeled = nodes(host).first { textOf(it) == label }
        var current: Any? = labeled
        var chosen = labeled
        while (current != null) {
            if (clickOf(current) != null) chosen = current
            current = current.javaClass.methods.firstOrNull { it.name == "getParent" && it.parameterCount == 0 }?.invoke(current)
        }
        val bounds = chosen.javaClass.getMethod("getBoundsInRoot").invoke(chosen)
        return Hit(
            bounds.javaClass.getMethod("getLeft").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getTop").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getRight").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getBottom").invoke(bounds) as Float,
        )
    }

    private fun clickOf(node: Any): Any? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        return config.getOrNull(SemanticsActions.OnClick)
    }

    private fun widthOf(node: Any): Float {
        val bounds = node.javaClass.getMethod("getBoundsInRoot").invoke(node)
        return bounds.javaClass.getMethod("getWidth").invoke(bounds) as Float
    }

    private fun textOf(node: Any): String? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        return config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }?.ifBlank { null }
    }

    private fun nodes(host: View): List<Any> {
        val android = findComposeView(host) ?: return emptyList()
        val owner = android.javaClass.methods.first { it.name == "getSemanticsOwner" && it.parameterCount == 0 }.invoke(android)
        val root = owner.javaClass.methods.first { it.name == "getUnmergedRootSemanticsNode" && it.parameterCount == 0 }.invoke(owner)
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

    private companion object {
        const val PHOTO_URL = "https://cdn.example/first.jpg"
        const val PAGE = 0xFF2F6B4F.toInt()
    }
}
