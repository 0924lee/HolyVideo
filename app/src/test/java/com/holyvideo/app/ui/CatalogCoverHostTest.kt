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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import okio.Path.Companion.toPath
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.CatalogCard
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SettingsScreen
import com.holyvideo.app.ui.compose.catalogCoverSide
import com.holyvideo.app.ui.compose.catalogMark
import org.junit.After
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
@OptIn(DelicateCoilApi::class)
class CatalogCoverHostTest {
    /** The cover keeps its own bitmap. A leaked activity holds that native buffer and later tests stop redrawing. */
    @After
    fun finishLeakedActivities() {
        val thread = Class.forName("android.app.ActivityThread").getMethod("currentActivityThread").invoke(null)
            ?: return
        val field = thread.javaClass.getDeclaredField("mActivities")
        field.isAccessible = true
        val records = (field.get(thread) as Map<*, *>).values.toList()
        records.forEach { record ->
            if (record == null) return@forEach
            val activityField = record.javaClass.getDeclaredField("activity")
            activityField.isAccessible = true
            val activity = activityField.get(record) as? android.app.Activity ?: return@forEach
            if (!activity.isFinishing) activity.finish()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun marksFollowTheStoredPlatformOnly() {
        assertTrue(catalogMark("x") === HolyIcons.SourceX)
        assertTrue(catalogMark("telegram") === HolyIcons.SourceTelegram)
        assertTrue(catalogMark("pikpak") === HolyIcons.SourcePikPak)
        assertTrue(catalogMark("pikpak") !== HolyIcons.Resources)
        assertTrue(catalogMark("pikpak") !== HolyIcons.Folder)
        assertTrue(catalogMark("") === HolyIcons.Resources)
        assertTrue(catalogMark("unsupported") === HolyIcons.Resources)
        assertTrue(catalogMark("mixed") === HolyIcons.Resources)
    }

    @Test
    fun pikpakCardUsesItsOwnMark() {
        render("pikpak-source-mark-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light), 900) {
            card(platform = "pikpak", cover = "", title = "网盘目录", preview = null)
        }
        render("pikpak-source-mark-dark-not-a-phone.png", Appearance(choice = ThemeChoice.Dark), 900) {
            card(platform = "pikpak", cover = "", title = "网盘目录", preview = null)
        }
    }

    @Test
    fun lightAndDarkShowEveryRatioAndTheFallback() {
        render("rendered-preview-cover-square-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light), 4200) {
            RatioGallery()
        }
        render("rendered-preview-cover-square-dark-not-a-phone.png", Appearance(choice = ThemeChoice.Dark), 4200) {
            RatioGallery()
        }
    }

    @Test
    fun everyRatioFillsTheSameSquare() {
        val bitmap = draw(Appearance(choice = ThemeChoice.Light), 4200) { RatioGallery() }
        val cards = cardBands(bitmap)
        assertEquals(7, cards.size)
        val plates = cards.take(6).map { slot ->
            val plate = coverSlot(bitmap, slot)
            assertTrue("cover stays on the right $plate card $slot", plate.left > slot.left + (slot.right - slot.left) * 0.45f)
            assertTrue("cover is flush to the card edge", plate.right >= slot.right - 6)
            assertTrue("cover left the top ${plate.top} ${slot.top}", plate.top <= slot.top + 8)
            assertTrue("cover left the bottom ${plate.bottom} ${slot.bottom}", plate.bottom >= slot.bottom - 8)
            val outside = bitmap.getPixel((plate.left - 8).coerceAtLeast(0), (plate.top + plate.bottom) / 2)
            assertFalse("the photo paints wider than the slot", isPlate(outside))
            plate
        }
        val side = plates.first().right - plates.first().left
        val tall = plates.first().bottom - plates.first().top
        assertTrue("cover $tall shorter than side $side", tall + 4 >= side)
        plates.forEach { plate ->
            assertTrue("slot height changed ${plate.bottom - plate.top} vs $tall", abs((plate.bottom - plate.top) - tall) <= 6)
            assertTrue("slot width changed ${plate.right - plate.left} vs $side", abs((plate.right - plate.left) - side) <= 6)
        }
        val heights = cards.map { it.bottom - it.top }
        heights.forEach { height ->
            assertTrue("card height $height vs ${heights.first()}", abs(height - heights.first()) <= 8)
        }
        assertCrop(bitmap, plates[0], wide = true)
        assertCrop(bitmap, plates[1], wide = false)
        assertCrop(bitmap, plates[2], wide = null)
        assertCrop(bitmap, plates[3], wide = true)
        assertCrop(bitmap, plates[4], wide = false)
        assertCrop(bitmap, plates[5], wide = true)
        assertFalse(bounds(bitmap, cards[6]) { isPlate(it) }.let { it.right > it.left })
        assertTrue(near(bitmap.getPixel(cards.first().right, cards.first().top), PAGE))
    }

    @Test
    fun pendingLoadAndFallbackKeepTheLoadedCardHeight() {
        val title = "同样的标题"
        val loaded = cardHeight(draw(Appearance(choice = ThemeChoice.Light)) {
            card(platform = "x", cover = PHOTO_URL, title = title, preview = plate(9, 16, "9:16"))
        })
        val beforeFailure = cardHeight(draw(Appearance(choice = ThemeChoice.Light)) {
            card(platform = "x", cover = "https://cdn.example/missing.jpg", title = title, preview = null)
        })
        val fallback = cardHeight(draw(Appearance(choice = ThemeChoice.Light)) {
            card(platform = "telegram", cover = "", title = title, preview = null)
        })
        assertTrue("pending $beforeFailure loaded $loaded", abs(beforeFailure - loaded) <= 8)
        assertTrue("fallback $fallback loaded $loaded", abs(fallback - loaded) <= 8)
    }

    @Test
    fun missingCoverDoesNotChangeTheCardHeight() {
        val photo = plate(16, 9, "16:9")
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
        assertFalse(bounds(without) { isPlate(it) }.let { it.bottom > it.top })
    }

    @Test
    fun swappedCardsDoNotKeepThePreviousPhoto() {
        val photo = plate(9, 16, "9:16")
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
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        val after = capture(page)
        val lower = photoCenterY(after)
        assertTrue("photo moved down the list ($upper -> $lower)", lower > upper + 40)
        val topCardBottom = bounds(after) { !near(it, PAGE) }.top + (lower - upper)
        val stuck = (0 until after.width step 3).any { x ->
            (upper - 20).toInt().coerceAtLeast(0).let { y -> isPlate(after.getPixel(x, y)) }
        }
        assertFalse("the first card kept the previous photo near y=$topCardBottom", stuck)
    }

    @Test
    fun actionsStayTappableAndThePhotoIsNotATarget() {
        val photo = plate(16, 9, "16:9")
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
        assertEquals(6, clicks)
        assertTrue(tap(page, "更新"))
        assertTrue(tap(page, "改名"))
        assertTrue(tap(page, "移除"))
        assertTrue(tap(page, "播放"))
        assertTrue(tap(page, "奶咪"))
        assertEquals(1, updates)
        assertEquals(1, renames)
        assertEquals(1, deletes)
        assertEquals(2, plays)
        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        val red = bounds(bitmap) { isPlate(it) }
        val density = page.resources.displayMetrics.density
        val update = clickableBox(page, "更新")
        val rename = clickableBox(page, "改名")
        val delete = clickableBox(page, "移除")
        val play = clickableBox(page, "播放")
        assertTrue("buttons left the row", play.top < update.bottom && delete.top < update.bottom)
        assertTrue("gap ${rename.left - update.right}", abs((rename.left - update.right) - 4f * density) <= 8f)
        assertTrue("gap ${delete.left - rename.right}", abs((delete.left - rename.right) - 4f * density) <= 8f)
        assertTrue("gap ${play.left - delete.right}", abs((play.left - delete.right) - 4f * density) <= 8f)
        assertTrue("play overlaps the photo", play.right <= red.left + 8f)
        assertTrue("play target is tall", play.bottom - play.top >= 48f * density - 4f)
        val x = (red.left + red.right) / 2f
        val y = (red.top + red.bottom) / 2f
        val down = SystemClock.uptimeMillis()
        page.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        page.dispatchTouchEvent(MotionEvent.obtain(down, down + 80L, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(3, plays)
        assertEquals(1, updates)
        assertEquals(1, renames)
        assertEquals(1, deletes)
    }

    @Test
    fun narrowLargeTypeKeepsTheTitleAndTheActions() {
        val previousQualifiers = org.robolectric.RuntimeEnvironment.getQualifiers()
        val previousFont = org.robolectric.RuntimeEnvironment.getFontScale()
        org.robolectric.RuntimeEnvironment.setQualifiers("sw320dp-port-xxhdpi")
        org.robolectric.RuntimeEnvironment.setFontScale(1.6f)
        try {
            narrowLargeTypeBody()
        } finally {
            org.robolectric.RuntimeEnvironment.setQualifiers(previousQualifiers)
            org.robolectric.RuntimeEnvironment.setFontScale(previousFont)
        }
    }

    private fun narrowLargeTypeBody() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val title = "测试素材 9:16 非真实视频 这是一个非常长的目录标题用来确认窄屏和大字体仍然能读"
        var plays = 0
        var updates = 0
        var renames = 0
        var deletes = 0
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                    card(
                        platform = "telegram",
                        cover = PHOTO_URL,
                        title = title,
                        preview = plate(9, 16, "9:16"),
                        onPlay = { plays += 1 },
                        onUpdate = { updates += 1 },
                        onRename = { renames += 1 },
                        onDelete = { deletes += 1 },
                    )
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
        assertFalse(nodes(page).any { textOf(it) == "播放" })
        for (label in listOf("更新", "改名", "移除")) {
            val box = clickableBox(page, label)
            assertTrue("$label width", box.right - box.left > 24f)
            assertTrue("$label height", box.bottom - box.top >= 48f * density - 4f)
        }
        assertTrue(tap(page, "更新"))
        assertTrue(tap(page, "改名"))
        assertTrue(tap(page, "移除"))
        assertTrue(tap(page, title))
        assertEquals(1, updates)
        assertEquals(1, renames)
        assertEquals(1, deletes)
        assertEquals(1, plays)
        lateinit var bitmap: Bitmap
        var inkHeight = 0
        for (step in 0 until 16) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1800, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, 1800)
            Thread.sleep(15)
            shadowOf(Looper.getMainLooper()).idle()
            bitmap = Bitmap.createBitmap(width, 1800, Bitmap.Config.ARGB_8888)
            page.draw(android.graphics.Canvas(bitmap))
            val bands = cardBands(bitmap)
            if (bands.size != 1) continue
            val ink = bounds(bitmap, bands[0]) { isPlate(it) }
            inkHeight = ink.bottom - ink.top
            if (inkHeight > 80) break
        }
        assertTrue("cover ink is missing", inkHeight > 80)
        val slot = cardBands(bitmap).single()
        val plate = coverSlot(bitmap, slot)
        val outside = bitmap.getPixel((plate.left - 8).coerceAtLeast(0), (plate.top + plate.bottom) / 2)
        assertFalse(isPlate(outside))
        assertTrue(plate.left > slot.left + (slot.right - slot.left) * 0.4f)
        assertTrue("cover left the right edge", plate.right >= slot.right - 6)
        assertTrue("cover left the top", plate.top <= slot.top + 8)
        assertTrue("cover left the bottom", plate.bottom >= slot.bottom - 8)
        listOf("更新", "改名", "移除").forEach { label ->
            val box = clickableBox(page, label)
            assertTrue("$label overlaps the cover", box.right <= plate.left + 8f)
        }
        val down = SystemClock.uptimeMillis()
        val x = (plate.left + plate.right) / 2f
        val y = (plate.top + plate.bottom) / 2f
        page.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        page.dispatchTouchEvent(MotionEvent.obtain(down, down + 80L, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, plays)
        assertEquals(1, updates)
        assertEquals(1, renames)
        assertEquals(1, deletes)
        File(repoRoot(), "build/card-previews").mkdirs()
        FileOutputStream(File(repoRoot(), "build/card-previews/rendered-preview-cover-square-narrow-not-a-phone.png")).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun coilDecodesWideAndTallIntoTheSameSquare() {
        val wide = File(repoRoot(), "build/card-previews/plate-16x9.png")
        val tall = File(repoRoot(), "build/card-previews/plate-9x16.png")
        wide.parentFile?.mkdirs()
        FileOutputStream(wide).use { plateBitmap(16, 9, "16:9").compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileOutputStream(tall).use { plateBitmap(9, 16, "9:16").compress(Bitmap.CompressFormat.PNG, 100, it) }
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        SingletonImageLoader.setUnsafe(localLoader(context, mapOf(WIDE_URL to wide, TALL_URL to tall)))
        try {
            val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
            val page = ComposeView(activity)
            activity.setContentView(page)
            var plays = 0
            var updates = 0
            page.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                    Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                        Column {
                            card(platform = "x", cover = WIDE_URL, title = "Coil 横图 非真实视频", preview = null, onPlay = { plays += 1 }, onUpdate = { updates += 1 })
                            card(platform = "x", cover = TALL_URL, title = "Coil 竖图 非真实视频", preview = null, onPlay = { plays += 1 })
                        }
                    }
                }
            }
            val bitmap = awaitPlate(page, 1080, 1600, cards = 2)
            val cards = cardBands(bitmap)
            assertEquals(2, cards.size)
            val squares = cards.map { coverSlot(bitmap, it) }
            val side = squares[0].right - squares[0].left
            val tall = squares[0].bottom - squares[0].top
            assertTrue("cover $tall shorter than side $side", tall + 4 >= side)
            squares.forEach { square ->
                assertTrue(abs((square.bottom - square.top) - tall) <= 8)
                assertTrue(abs((square.right - square.left) - side) <= 8)
                val outside = bitmap.getPixel((square.left - 8).coerceAtLeast(0), (square.top + square.bottom) / 2)
                assertFalse("decoded image escaped the slot", isPlate(outside))
            }
            assertCrop(bitmap, squares[0], wide = true)
            assertCrop(bitmap, squares[1], wide = false)
            val density = page.resources.displayMetrics.density
            val covers = nodes(page).mapNotNull { node ->
                if (clickOf(node) == null || textOf(node) != null) return@mapNotNull null
                val hit = hitOf(node)
                val width = hit.right - hit.left
                val height = hit.bottom - hit.top
                if (width < 96f * density || height + 2f < width) return@mapNotNull null
                hit
            }
            assertEquals(2, covers.size)
            covers.forEach { hit ->
                val hitWidth = hit.right - hit.left
                val hitHeight = hit.bottom - hit.top
                assertTrue("cover slot $hitWidth x $hitHeight", hitHeight + 2f >= hitWidth)
            }
            assertTrue(abs((covers[0].right - covers[0].left) - (covers[1].right - covers[1].left)) <= 2f)
            assertTrue(abs((covers[0].bottom - covers[0].top) - (covers[1].bottom - covers[1].top)) <= 2f)
            val wideHit = covers[0]
            val wideSquare = squares[0]
            assertTrue(abs(wideHit.left - wideSquare.left) <= 8f)
            assertTrue(abs(wideHit.right - wideSquare.right) <= 8f)
            val midY = (wideHit.top + wideHit.bottom) / 2f
            assertEdgeOpensOntoTheCard(bitmap, wideSquare)
            tapAt(page, (wideHit.left + wideHit.right) / 2f, midY)
            tapAt(page, wideHit.left + 6f, midY)
            val title = clickableBox(page, "Coil 横图 非真实视频")
            tapAt(page, (title.left + title.right) / 2f, (title.top + title.bottom) / 2f)
            assertEquals(3, plays)
            tap(page, "更新")
            assertEquals(1, updates)
            assertEquals(3, plays)
            FileOutputStream(File(repoRoot(), "build/card-previews/rendered-preview-cover-coil-not-a-phone.png")).use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        } finally {
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        }
    }

    @Test
    fun disabledPreviewsDoNotAskTelegramAndACacheUpdateFillsTheSameSquare() {
        val file = File(repoRoot(), "build/card-previews/plate-telegram.png")
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { plateBitmap(16, 9, "tg").compress(Bitmap.CompressFormat.PNG, 100, it) }
        var watched = mutableListOf<String>()
        val stills = object : com.holyvideo.app.catalog.CatalogStillSource {
            override fun cached(mediaKey: String): String? = if (mediaKey == "100:7") file.absolutePath else null
            override fun watch(mediaKey: String, onReady: (String) -> Unit) {
                watched += mediaKey
                cached(mediaKey)?.let(onReady)
            }
            override fun release(mediaKey: String, onReady: (String) -> Unit) = Unit
        }
        val hidden = draw(Appearance(choice = ThemeChoice.Light)) {
            card(platform = "telegram", cover = "tg:100:7", title = "关闭预览", preview = null, previews = false, stills = stills)
        }
        assertTrue(watched.isEmpty())
        assertFalse(bounds(hidden) { isPlate(it) }.let { it.bottom > it.top })
        watched = mutableListOf()
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                    card(platform = "telegram", cover = "tg:100:7", title = "Telegram 首图 非真实视频", preview = null, previews = true, stills = stills)
                }
            }
        }
        val shown = awaitPlate(page, 1080, 1200)
        assertEquals(listOf("100:7"), watched)
        val square = coverSlot(shown, cardBands(shown).single())
        val outside = shown.getPixel((square.left - 8).coerceAtLeast(0), (square.top + square.bottom) / 2)
        assertFalse(isPlate(outside))
    }

    @Test
    fun aReplacedCatalogDropsThePreviousTelegramStill() {
        val wrong = File(repoRoot(), "build/card-previews/plate-stale.png")
        wrong.parentFile?.mkdirs()
        FileOutputStream(wrong).use { plateBitmap(16, 9, "stale").compress(Bitmap.CompressFormat.PNG, 100, it) }
        var pending: ((String) -> Unit)? = null
        var released = 0
        val stills = object : com.holyvideo.app.catalog.CatalogStillSource {
            override fun cached(mediaKey: String): String? = null
            override fun watch(mediaKey: String, onReady: (String) -> Unit) {
                if (mediaKey == "100:7") pending = onReady
            }
            override fun release(mediaKey: String, onReady: (String) -> Unit) {
                if (mediaKey == "100:7" && pending === onReady) {
                    released += 1
                    pending = null
                }
            }
        }
        var catalogId by mutableStateOf("catalog-old")
        var cover by mutableStateOf("tg:100:7")
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        val activity = controller.get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                    CatalogCard(
                        item = sample(catalogId, "telegram", cover, "替换目录"),
                        busy = false,
                        onPlay = {},
                        onUpdate = {},
                        onRename = {},
                        onDelete = {},
                        previews = true,
                        stills = stills,
                        preview = null,
                    )
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        val stale = pending
        catalogId = "catalog-new"
        cover = "tg:200:3"
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, released)
        stale?.invoke(wrong.absolutePath)
        shadowOf(Looper.getMainLooper()).idle()
        val bitmap = Bitmap.createBitmap(1080, 900, Bitmap.Config.ARGB_8888)
        page.measure(MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(900, MeasureSpec.EXACTLY))
        page.layout(0, 0, 1080, 900)
        page.draw(android.graphics.Canvas(bitmap))
        assertFalse(bounds(bitmap) { isPlate(it) }.let { it.bottom > it.top })
        page.setContent { }
        activity.setContentView(android.view.View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(80, java.util.concurrent.TimeUnit.MILLISECONDS)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(80, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    @Test
    fun aSharpStillReplacesTheMiniAtTheSamePath() {
        val file = File(repoRoot(), "build/card-previews/telegram-cover-upgrade.png")
        file.parentFile?.mkdirs()
        writeSolid(file, android.graphics.Color.rgb(255, 96, 16))
        var pending: ((String) -> Unit)? = null
        val stills = object : com.holyvideo.app.catalog.CatalogStillSource {
            override fun cached(mediaKey: String): String? = if (mediaKey == "4:9") file.absolutePath else null
            override fun watch(mediaKey: String, onReady: (String) -> Unit) {
                if (mediaKey == "4:9") pending = onReady
            }
            override fun release(mediaKey: String, onReady: (String) -> Unit) {
                if (pending === onReady) pending = null
            }
        }
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        try {
            val activity = controller.get()
            val page = ComposeView(activity)
            activity.setContentView(page)
            page.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                    Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                        CatalogCard(
                            item = sample("catalog-cover", "telegram", "tg:4:9", "导入目录"),
                            busy = false,
                            onPlay = {},
                            onUpdate = {},
                            onRename = {},
                            onDelete = {},
                            previews = true,
                            stills = stills,
                            preview = null,
                        )
                    }
                }
            }
            val mini = awaitColor(page, 255, 96, 16)
            assertTrue(countColor(mini, 255, 96, 16) > 40)
            writeSolid(file, android.graphics.Color.rgb(16, 48, 220))
            pending?.invoke(file.absolutePath)
            val sharp = awaitColor(page, 16, 48, 220)
            assertTrue(countColor(sharp, 16, 48, 220) > 40)
            assertTrue(countColor(sharp, 255, 96, 16) < 8)
            page.setContent { }
            activity.setContentView(android.view.View(activity))
        } finally {
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun aFailedMiniDoesNotBlockTheLaterStill() {
        val file = File(repoRoot(), "build/card-previews/telegram-cover-retry.png")
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(64) { 1 })
        var pending: ((String) -> Unit)? = null
        val stills = object : com.holyvideo.app.catalog.CatalogStillSource {
            override fun cached(mediaKey: String): String? = file.absolutePath
            override fun watch(mediaKey: String, onReady: (String) -> Unit) {
                pending = onReady
            }
            override fun release(mediaKey: String, onReady: (String) -> Unit) {
                if (pending === onReady) pending = null
            }
        }
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        try {
            val activity = controller.get()
            val page = ComposeView(activity)
            activity.setContentView(page)
            page.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                    Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                        card(
                            platform = "telegram",
                            cover = "tg:4:9",
                            title = "导入目录",
                            preview = null,
                            stills = stills,
                        )
                    }
                }
            }
            repeat(8) { shadowOf(Looper.getMainLooper()).idle() }
            writeSolid(file, android.graphics.Color.rgb(16, 48, 220))
            pending?.invoke(file.absolutePath)
            val sharp = awaitColor(page, 16, 48, 220)
            assertTrue(countColor(sharp, 16, 48, 220) > 40)
            page.setContent { }
            activity.setContentView(android.view.View(activity))
        } finally {
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun darkThemeFadesALoadedPhotoIntoTheCard() {
        val bitmap = draw(Appearance(choice = ThemeChoice.Dark)) {
            card(platform = "x", cover = PHOTO_URL, title = "深色渐变 非真实视频", preview = plate(16, 9, "16:9"))
        }
        val square = coverSlot(bitmap, cardBands(bitmap).single())
        val mid = square.top + (square.bottom - square.top) / 2
        assertEdgeOpensOntoTheCard(bitmap, square)
    }

    @Test
    fun coverFadeIsThePhotosOwnAlphaAndBlurStaysOnThePhoto() {
        val source = librarySource()
        val paneStart = source.indexOf("private fun CatalogCoverPane")
        val paneEnd = source.indexOf("private fun telegramStill")
        assertTrue(paneStart >= 0 && paneEnd > paneStart)
        val pane = source.substring(paneStart, paneEnd)
        val fadeStart = source.indexOf("private fun FadedCoverImage")
        val fadeEnd = source.indexOf("private fun Modifier.fadedMark")
        assertTrue(fadeStart >= 0 && fadeEnd > fadeStart)
        val fade = source.substring(fadeStart, fadeEnd)
        assertTrue(fade.contains("CoverFadeEnd"))
        assertTrue(fade.contains("SDK_INT >= 33"))
        assertTrue(fade.contains("blurCoverLeft"))
        assertTrue(source.contains("fadedMark()"))
        assertFalse(pane.contains("horizontalGradient"))
        assertFalse(pane.contains("GroupedSurface"))
        assertFalse(pane.contains("surfaceContainer"))
        assertFalse(pane.contains("Color.White"))
        assertFalse(fade.contains("GroupedSurface"))
        assertFalse(fade.contains("surfaceContainer"))
        assertFalse(fade.contains("Color.White"))
        assertFalse(fade.contains("rememberLayerBackdrop"))
        assertFalse(fade.contains("LocalCatalogPageBackdrop"))
        assertFalse(fade.contains("LocalCatalogContentBackdrop"))
        assertFalse(fade.contains("GlassTopAppBar"))
        assertFalse(fade.contains("contentBackdrop"))
    }

    @Test
    fun coilExtremeRatiosKeepTheSameSquarePixels() {
        val wide = File(repoRoot(), "build/card-previews/plate-8x1.png")
        val tall = File(repoRoot(), "build/card-previews/plate-1x8.png")
        wide.parentFile?.mkdirs()
        FileOutputStream(wide).use { plateBitmap(8, 1, "8:1").compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileOutputStream(tall).use { plateBitmap(1, 8, "1:8").compress(Bitmap.CompressFormat.PNG, 100, it) }
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        SingletonImageLoader.setUnsafe(localLoader(context, mapOf(EXTREME_WIDE_URL to wide, EXTREME_TALL_URL to tall)))
        try {
            val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
            val page = ComposeView(activity)
            activity.setContentView(page)
            page.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                    Box(Modifier.fillMaxSize().background(Color(PAGE))) {
                        Column {
                            card(platform = "x", cover = EXTREME_WIDE_URL, title = "极端横图 非真实视频", preview = null)
                            card(platform = "x", cover = EXTREME_TALL_URL, title = "极端竖图 非真实视频", preview = null)
                        }
                    }
                }
            }
            val bitmap = awaitPlate(page, 1080, 1600, cards = 2)
            val density = page.resources.displayMetrics.density
            val covers = nodes(page).mapNotNull { node ->
                if (clickOf(node) == null || textOf(node) != null) return@mapNotNull null
                val hit = hitOf(node)
                val width = hit.right - hit.left
                val height = hit.bottom - hit.top
                if (width < 96f * density || height + 2f < width) return@mapNotNull null
                assertTrue("cover slot $width x $height", height + 2f >= width)
                hit
            }
            assertEquals(2, covers.size)
            val squares = cardBands(bitmap).map { coverSlot(bitmap, it) }
            assertEquals(2, squares.size)
            assertCrop(bitmap, squares[0], wide = true)
            assertCrop(bitmap, squares[1], wide = false)
            squares.forEach { square ->
                val outside = bitmap.getPixel((square.left - 8).coerceAtLeast(0), (square.top + square.bottom) / 2)
                assertFalse(isPlate(outside))
            }
        } finally {
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        }
    }

    @Test
    fun settingsPreviewSwitchMatchesTheOtherRows() {
        renderSettings("rendered-preview-settings-cover-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light))
        renderSettings("rendered-preview-settings-cover-dark-not-a-phone.png", Appearance(choice = ThemeChoice.Dark))
    }

    @Composable
    private fun RatioGallery() {
        Column {
            card(platform = "x", cover = PHOTO_URL, title = "测试素材 非真实视频", preview = plate(16, 9, "16:9"))
            card(platform = "x", cover = PHOTO_URL, title = "测试素材 非真实视频", preview = plate(9, 16, "9:16"))
            card(platform = "x", cover = PHOTO_URL, title = "测试素材 非真实视频", preview = plate(1, 1, "1:1"))
            card(platform = "x", cover = PHOTO_URL, title = "测试素材 非真实视频", preview = plate(8, 1, "8:1"))
            card(platform = "x", cover = PHOTO_URL, title = "测试素材 非真实视频", preview = plate(1, 8, "1:8"))
            card(
                platform = "x",
                cover = PHOTO_URL,
                title = "测试素材 16:9 非真实视频 很长的标题只占一行正方形不能跟着变高",
                preview = plate(16, 9, "16:9"),
            )
            card(platform = "telegram", cover = "", title = "测试素材 非真实视频", preview = null)
        }
    }

    @Composable
    private fun card(
        platform: String,
        cover: String,
        title: String,
        preview: androidx.compose.ui.graphics.ImageBitmap?,
        previews: Boolean = true,
        stills: com.holyvideo.app.catalog.CatalogStillSource? = null,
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
            previews = previews,
            stills = stills,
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

    private fun plateBitmap(widthParts: Int, heightParts: Int, label: String): Bitmap {
        val shortSide = 240
        val width = if (widthParts >= heightParts) shortSide * widthParts / heightParts else shortSide
        val height = if (heightParts >= widthParts) shortSide * heightParts / widthParts else shortSide
        val raw = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(raw)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = ORANGE
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = GRID
        paint.strokeWidth = 3f
        val step = minOf(width, height) / 8f
        var grid = step
        while (grid < width) {
            canvas.drawLine(grid, 0f, grid, height.toFloat(), paint)
            grid += step
        }
        grid = step
        while (grid < height) {
            canvas.drawLine(0f, grid, width.toFloat(), grid, paint)
            grid += step
        }
        val band = minOf(width, height) * 0.08f
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = TOP
        canvas.drawRect(0f, 0f, width.toFloat(), band, paint)
        paint.color = BOTTOM
        canvas.drawRect(0f, height - band, width.toFloat(), height.toFloat(), paint)
        paint.color = LEFT
        canvas.drawRect(0f, 0f, band, height.toFloat(), paint)
        paint.color = RIGHT
        canvas.drawRect(width - band, 0f, width.toFloat(), height.toFloat(), paint)
        val radius = minOf(width, height) * 0.16f
        paint.color = CENTER
        canvas.drawCircle(width / 2f, height / 2f, radius, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.textSize = radius * 0.7f
        canvas.drawText(label, width / 2f, height / 2f + paint.textSize * 0.3f, paint)
        return raw
    }

    private fun plate(widthParts: Int, heightParts: Int, label: String): androidx.compose.ui.graphics.ImageBitmap {
        return plateBitmap(widthParts, heightParts, label).asImageBitmap()
    }

    private fun localLoader(context: android.content.Context, files: Map<String, File>): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(Fetcher.Factory { data: coil3.Uri, options, _ ->
                    val file = files[data.toString()] ?: return@Factory null
                    Fetcher {
                        SourceFetchResult(
                            source = ImageSource(file.absolutePath.toPath(), options.fileSystem),
                            mimeType = "image/png",
                            dataSource = DataSource.DISK,
                        )
                    }
                })
            }
            .build()
    }

    private fun writeSolid(file: File, color: Int) {
        val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun awaitColor(page: ComposeView, red: Int, green: Int, blue: Int): Bitmap {
        val width = 1080
        val height = 900
        lateinit var bitmap: Bitmap
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            page.draw(android.graphics.Canvas(bitmap))
            if (countColor(bitmap, red, green, blue) > 40) return bitmap
            Thread.sleep(50)
        }
        error("cover color $red,$green,$blue did not paint")
    }

    private fun countColor(bitmap: Bitmap, red: Int, green: Int, blue: Int): Int {
        var count = 0
        for (y in 0 until bitmap.height step 3) {
            for (x in bitmap.width / 2 until bitmap.width step 3) {
                val pixel = bitmap.getPixel(x, y)
                if (kotlin.math.abs(android.graphics.Color.red(pixel) - red) < 28 &&
                    kotlin.math.abs(android.graphics.Color.green(pixel) - green) < 28 &&
                    kotlin.math.abs(android.graphics.Color.blue(pixel) - blue) < 28
                ) {
                    count += 1
                }
            }
        }
        return count
    }

    private fun awaitPlate(page: ComposeView, width: Int, height: Int, cards: Int = 1): Bitmap {
        var bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            page.draw(android.graphics.Canvas(bitmap))
            val painted = cardBands(bitmap).count { band ->
                bounds(bitmap, band) { isPlate(it) }.let { it.bottom > it.top && it.right > it.left }
            }
            if (painted >= cards) return bitmap
            Thread.sleep(50)
        }
        error("the Coil cover did not paint")
    }

    private fun tapAt(host: View, x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        host.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
        host.dispatchTouchEvent(MotionEvent.obtain(down, down + 80L, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun renderSettings(name: String, appearance: Appearance) {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(appearance) {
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
        val bitmap = capture(page, 9000)
        val title = nodes(page).first { textOf(it) == "资源预览图" }
        val summary = nodes(page).first { textOf(it) == "关闭后只显示来源图标" }
        val hit = hitOf(title)
        val below = hitOf(summary)
        assertTrue(hit.bottom - hit.top >= 16f)
        assertTrue(below.top >= hit.top)
        val top = (hit.top - 36f).toInt().coerceAtLeast(0)
        val bottom = (below.bottom + 36f).toInt().coerceAtMost(bitmap.height)
        val crop = Bitmap.createBitmap(bitmap, 0, top, bitmap.width, (bottom - top).coerceAtLeast(1))
        val dir = File(repoRoot(), "build/card-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
        page.setContent { }
        activity.finish()
        shadowOf(Looper.getMainLooper()).idleFor(32, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private fun render(name: String, appearance: Appearance, height: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
        val bitmap = draw(appearance, height, content)
        val dir = File(repoRoot(), "build/card-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun draw(
        appearance: Appearance,
        height: Int = 1800,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ): Bitmap {
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        val activity = controller.get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(appearance) {
                Box(Modifier.fillMaxSize().background(Color(PAGE))) { content() }
            }
        }
        val bitmap = capture(page, height)
        page.setContent { }
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        return bitmap
    }

    private fun capture(page: ComposeView, height: Int = 1800): Bitmap {
        val width = 1080
        lateinit var bitmap: Bitmap
        repeat(16) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
            Thread.sleep(15)
            shadowOf(Looper.getMainLooper()).idle()
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            page.draw(android.graphics.Canvas(bitmap))
        }
        return bitmap
    }

    private fun photoCenterY(bitmap: Bitmap): Float {
        var count = 0
        var sum = 0L
        for (y in 0 until bitmap.height step 2) {
            for (x in 0 until bitmap.width step 4) {
                if (isPlate(bitmap.getPixel(x, y))) {
                    count += 1
                    sum += y
                }
            }
        }
        assertTrue("expected a photo", count > 20)
        return sum.toFloat() / count
    }

    private data class Edges(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun bounds(bitmap: Bitmap, match: (Int) -> Boolean): Edges = bounds(bitmap, null, match)

    private fun bounds(bitmap: Bitmap, limit: Edges?, match: (Int) -> Boolean): Edges {
        val topLimit = limit?.top ?: 0
        val bottomLimit = limit?.bottom ?: (bitmap.height - 1)
        var left = bitmap.width
        var top = bitmap.height
        var right = -1
        var bottom = -1
        for (y in topLimit..bottomLimit step 2) {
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

    private fun cardBands(bitmap: Bitmap): List<Edges> {
        val found = ArrayList<Edges>()
        var top = -1
        for (y in 0..bitmap.height) {
            val row = y < bitmap.height && (0 until bitmap.width step 6).any { x -> !near(bitmap.getPixel(x, y), PAGE) }
            if (row && top < 0) top = y
            if (!row && top >= 0) {
                var left = bitmap.width
                var right = 0
                for (scan in top until y step 2) {
                    for (x in 0 until bitmap.width step 2) {
                        if (near(bitmap.getPixel(x, scan), PAGE)) continue
                        if (x < left) left = x
                        if (x > right) right = x
                    }
                }
                found += Edges(left, top, right, y - 1)
                top = -1
            }
        }
        return found
    }

    private fun cardHeight(bitmap: Bitmap): Int {
        val card = cardBands(bitmap).single()
        return card.bottom - card.top
    }

    private fun coverSlot(bitmap: Bitmap, card: Edges): Edges {
        val ink = bounds(bitmap, card) { isPlate(it) }
        assertTrue("cover ink is missing", ink.bottom > ink.top && ink.right > ink.left)
        val density = 3f
        val cardDp = (card.right - card.left) / density
        val sidePx = catalogCoverSide(cardDp.dp).value * density
        val left = (ink.right - sidePx).toInt()
        val slot = Edges(left, ink.top, ink.right, ink.bottom)
        val width = slot.right - slot.left
        val height = slot.bottom - slot.top
        assertTrue("cover ink is missing", height > 80)
        assertTrue("cover $height shorter than side $width", height + 4 >= width)
        return slot
    }

    private fun assertCrop(bitmap: Bitmap, plate: Edges, wide: Boolean?) {
        val height = plate.bottom - plate.top
        val width = plate.right - plate.left
        val inset = (width * 0.04f).toInt().coerceAtLeast(4)
        val topCount = count(bitmap, plate.left + inset, plate.right - inset, plate.top + 2, plate.top + inset * 2) { isTop(it) }
        val bottomCount = count(bitmap, plate.left + inset, plate.right - inset, plate.bottom - inset * 2, plate.bottom - 2) { isBottom(it) }
        val leftCount = count(
            bitmap,
            plate.left + (width * 0.16f).toInt(),
            plate.left + (width * 0.28f).toInt(),
            plate.top + inset,
            plate.bottom - inset,
        ) { isLeft(it) }
        val rightCount = count(bitmap, plate.right - inset * 2, plate.right - 2, plate.top + inset, plate.bottom - inset) { isRight(it) }
        val center = bounds(bitmap, plate) { isCenter(it) }
        val centerWidth = center.right - center.left
        val centerHeight = center.bottom - center.top
        assertTrue("center marker distorted $centerWidth x $centerHeight", centerWidth > 12 && abs(centerWidth - centerHeight) <= 8)
        val centerX = (center.left + center.right) / 2
        val centerY = (center.top + center.bottom) / 2
        assertTrue("center drifted", abs(centerX - (plate.left + plate.right) / 2) <= height / 8)
        assertTrue("center drifted vertically", abs(centerY - (plate.top + plate.bottom) / 2) <= height / 8)
        when (wide) {
            true -> {
                assertTrue("wide plate lost its top band ($topCount)", topCount > 4)
                assertTrue("wide plate lost its bottom band ($bottomCount)", bottomCount > 4)
                assertTrue("wide plate kept the left band ($leftCount)", leftCount == 0)
                assertTrue("wide plate kept the right band ($rightCount)", rightCount == 0)
            }
            false -> {
                assertTrue("tall plate lost its right band ($rightCount)", rightCount > 4)
                assertTrue("tall plate kept the top band ($topCount)", topCount == 0)
                assertTrue("tall plate kept the bottom band ($bottomCount)", bottomCount == 0)
            }
            null -> {
                assertTrue("square plate lost a band $topCount $bottomCount", topCount > 4 && bottomCount > 4)
                if (width + 4 >= height) {
                    assertTrue("square plate lost the right band ($rightCount)", rightCount > 4)
                }
            }
        }
    }

    private fun count(bitmap: Bitmap, left: Int, right: Int, top: Int, bottom: Int, match: (Int) -> Boolean): Int {
        var seen = 0
        val yStart = top.coerceAtLeast(0)
        val yEnd = bottom.coerceAtMost(bitmap.height - 1)
        val xStart = left.coerceAtLeast(0)
        val xEnd = right.coerceAtMost(bitmap.width - 1)
        for (y in yStart..yEnd step 2) {
            for (x in xStart..xEnd step 2) {
                if (match(bitmap.getPixel(x, y))) seen += 1
            }
        }
        return seen
    }

    private fun isPlate(pixel: Int): Boolean {
        return isOrange(pixel) || isGrid(pixel) || isTop(pixel) || isBottom(pixel) || isLeft(pixel) || isRight(pixel) || isCenter(pixel)
    }

    private fun isOrange(pixel: Int): Boolean {
        return channel(pixel, 0) > 210 && channel(pixel, 1) in 90..190 && channel(pixel, 2) < 70
    }

    private fun isGrid(pixel: Int): Boolean {
        return channel(pixel, 0) in 160..230 && channel(pixel, 1) in 55..125 && channel(pixel, 2) < 45
    }

    private fun isTop(pixel: Int): Boolean {
        return channel(pixel, 0) < 70 && channel(pixel, 1) > 150 && channel(pixel, 2) > 150
    }

    private fun isBottom(pixel: Int): Boolean {
        return channel(pixel, 0) < 50 && channel(pixel, 1) > 140 && channel(pixel, 2) < 90
    }

    private fun isLeft(pixel: Int): Boolean {
        return channel(pixel, 0) in 40..130 && channel(pixel, 1) < 80 && channel(pixel, 2) > 140
    }

    private fun isRight(pixel: Int): Boolean {
        return channel(pixel, 0) > 200 && channel(pixel, 1) > 160 && channel(pixel, 2) < 80
    }

    private fun isCenter(pixel: Int): Boolean {
        return channel(pixel, 0) > 150 && channel(pixel, 1) < 70 && channel(pixel, 2) > 180
    }

    private fun assertEdgeOpensOntoTheCard(bitmap: Bitmap, square: Edges) {
        val mid = square.top + (square.bottom - square.top) / 2
        val card = bitmap.getPixel((square.left - 8).coerceAtLeast(0), mid)
        val edge = bitmap.getPixel(square.left + 3, mid)
        val inner = bitmap.getPixel((square.left + square.right) / 2, mid)
        val edgeToCard = channelDistance(edge, card)
        val innerToCard = channelDistance(inner, card)
        assertTrue(
            "left edge $edgeToCard should sit on the card, photo is $innerToCard",
            edgeToCard + 24 < innerToCard,
        )
        assertTrue(
            "left edge luminance drifted from the card",
            abs(luma(edge) - luma(card)) < 0.18f,
        )
    }

    private fun channelDistance(a: Int, b: Int): Int {
        return abs(channel(a, 0) - channel(b, 0)) +
            abs(channel(a, 1) - channel(b, 1)) +
            abs(channel(a, 2) - channel(b, 2))
    }

    private fun luma(pixel: Int): Float {
        return (channel(pixel, 0) + channel(pixel, 1) + channel(pixel, 2)) / (255f * 3f)
    }

    private fun librarySource(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val file = File(current, "app/src/main/java/com/holyvideo/app/ui/compose/LibraryScreen.kt")
            if (file.isFile) return file.readText()
            dir = current.parentFile
        }
        error("LibraryScreen.kt")
    }

    private fun channel(pixel: Int, index: Int): Int {
        return when (index) {
            0 -> android.graphics.Color.red(pixel)
            1 -> android.graphics.Color.green(pixel)
            else -> android.graphics.Color.blue(pixel)
        }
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

    private fun hitOf(node: Any): Hit {
        val bounds = node.javaClass.getMethod("getBoundsInRoot").invoke(node)
        return Hit(
            bounds.javaClass.getMethod("getLeft").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getTop").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getRight").invoke(bounds) as Float,
            bounds.javaClass.getMethod("getBottom").invoke(bounds) as Float,
        )
    }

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
        const val WIDE_URL = "https://cdn.example/wide.png"
        const val TALL_URL = "https://cdn.example/tall.png"
        const val EXTREME_WIDE_URL = "https://cdn.example/extreme-wide.png"
        const val EXTREME_TALL_URL = "https://cdn.example/extreme-tall.png"
        const val PAGE = 0xFF2F6B4F.toInt()
        const val ORANGE = 0xFFFF8C14.toInt()
        const val GRID = 0xFFD26400.toInt()
        const val TOP = 0xFF00BEC8.toInt()
        const val BOTTOM = 0xFF00AA28.toInt()
        const val LEFT = 0xFF5028B4.toInt()
        const val RIGHT = 0xFFFAD21E.toInt()
        const val CENTER = 0xFFBE00FF.toInt()
    }
}
