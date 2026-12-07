package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.ui.graphics.asImageBitmap
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.CatalogWashPaint
import com.holyvideo.app.ui.compose.CatalogWashTone
import com.holyvideo.app.ui.compose.UpdateSheetHost
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import com.holyvideo.app.update.UpdateApk
import com.holyvideo.app.update.UpdateCheck
import com.holyvideo.app.update.UpdateManifest
import com.holyvideo.app.update.UpdateUiState
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

/**
 * The update sheet is a second ComposeView. These bitmaps are host renders, not a phone.
 * API 31 has no runtime shader, so the plate and card stay the opaque catalog tones.
 * API 33 takes the glass path. Robolectric rejects that shader while drawing, so those
 * cases check the glass sampler ran and the page above the sheet stayed clear.
 * GitHub CI's test job is the x-catalog slice and does not run this class.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "w360dp-h800dp-xxhdpi")
class UpdateSheetThemeTest {
    private var activity: AppCompatActivity? = null

    @After
    fun finishHost() {
        activity?.finish()
        activity = null
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun darkAppearanceOnADayConfigUsesTheCatalogWashEveryOpen() {
        val harness = mount(Appearance(choice = ThemeChoice.Dark))
        val first = sample(harness, "dark-open-1")
        assertDarkWash(first, "first open")
        repeat(2) { index ->
            harness.state.value = harness.state.value.copy(showSheet = false)
            pump(2500)
            assertTrue(
                "sheet stayed up after close ${index + 1}: ${harness.host.semanticsText()}",
                !harness.host.semanticsText().contains("稍后"),
            )
            harness.state.value = harness.state.value.copy(showSheet = true)
            pump(900)
            val again = sample(harness, "dark-open-${index + 2}")
            assertDarkWash(again, "open ${index + 2}")
            assertClose(first.plate, again.plate, "plate drifted on open ${index + 2}")
            assertClose(first.card, again.card, "card drifted on open ${index + 2}")
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun lightAppearanceStaysOnTheLightWashWhenTheSystemIsNight() {
        val painted = sample(mount(Appearance(choice = ThemeChoice.Light)), "light-night")
        assertLightWash(painted, "forced light")
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun systemNightUsesTheSameDarkWash() {
        val painted = sample(mount(Appearance(choice = ThemeChoice.System)), "system-night")
        assertDarkWash(painted, "system night")
    }

    private fun assertDarkWash(painted: Painted, label: String) {
        val plate = CatalogWashTone.plate(dark = true)
        val card = CatalogWashTone.card(dark = true)
        assertClose(plate.toArgb(), painted.plate, "$label plate ${hex(painted.plate)} wanted ${hex(plate.toArgb())}")
        assertClose(card.toArgb(), painted.card, "$label card ${hex(painted.card)} wanted ${hex(card.toArgb())}")
        assertTrue("$label plate is neutral gray ${hex(painted.plate)}", cool(painted.plate))
        assertTrue("$label card blends into the plate", channelGap(painted.plate, painted.card) > 18)
        assertTrue(
            "$label version ink ${hex(painted.versionInk)} on ${hex(painted.plate)}",
            luminance(painted.versionInk) > luminance(painted.plate) + 0.45f,
        )
        assertTrue("$label later button ${hex(painted.later)}", luminance(painted.later) < 0.45f && !cool(painted.later))
        assertTrue("$label later sat on the plate", channelGap(painted.later, painted.plate) > 18)
        assertTrue("$label download was ${hex(painted.download)}", blue(painted.download))
        assertTrue(painted.versionVisible)
        assertPageLeftClear(painted, label)
    }

    @Test
    fun solidFallbackKeepsACustomPictureOffThePage() {
        val painted = sample(
            mount(
                Appearance(choice = ThemeChoice.Dark),
                wash = CatalogWashPaint(image = solidImage(Color.RED), photo = 1f),
            ),
            "solid-red",
        )
        assertDarkWash(painted, "custom picture, no shader")
    }

    @Test
    @Config(sdk = [33], qualifiers = "w360dp-h800dp-xxhdpi")
    fun shaderPathStaysOnGlassForTheDarkWash() {
        assertTrue(isRuntimeShaderSupported())
        assertSamplesGlass(mount(Appearance(choice = ThemeChoice.Dark)), "shader dark")
    }

    @Test
    @Config(sdk = [33], qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun shaderPathStaysOnGlassForTheLightWash() {
        assertTrue(isRuntimeShaderSupported())
        assertSamplesGlass(mount(Appearance(choice = ThemeChoice.Light)), "shader light")
    }

    @Test
    @Config(sdk = [33], qualifiers = "w360dp-h800dp-xxhdpi")
    fun shaderPathStaysOnGlassForACustomPicture() {
        assertSamplesGlass(
            mount(
                Appearance(choice = ThemeChoice.Dark),
                wash = CatalogWashPaint(image = solidImage(Color.RED), photo = 1f),
            ),
            "shader red",
        )
    }

    @Test
    @Config(sdk = [33], qualifiers = "w360dp-h800dp-xxhdpi")
    fun shaderPathStaysOnGlassWhenThePictureIsHidden() {
        assertSamplesGlass(
            mount(
                Appearance(choice = ThemeChoice.Light),
                wash = CatalogWashPaint(image = solidImage(Color.RED), photo = 0f),
            ),
            "shader hidden picture",
        )
    }

    private fun assertLightWash(painted: Painted, label: String) {
        val plate = CatalogWashTone.plate(dark = false)
        val card = CatalogWashTone.card(dark = false)
        assertClose(plate.toArgb(), painted.plate, "$label plate ${hex(painted.plate)}")
        assertClose(card.toArgb(), painted.card, "$label card ${hex(painted.card)}")
        assertTrue("$label plate went dark ${hex(painted.plate)}", luminance(painted.plate) > 0.7f)
        assertTrue(
            "$label version ink ${hex(painted.versionInk)} on ${hex(painted.plate)}",
            luminance(painted.versionInk) < luminance(painted.plate) - 0.45f,
        )
        assertTrue("$label later button ${hex(painted.later)}", luminance(painted.later) > 0.55f)
        assertTrue("$label download was ${hex(painted.download)}", blue(painted.download))
        assertTrue(painted.versionVisible)
        assertPageLeftClear(painted, label)
    }

    /**
     * Robolectric's runtime shader rejects the glass sampler. Reaching that sampler
     * is how this host shows the sheet is on the glass path. A solid plate would
     * draw through the squircle instead.
     */
    private fun assertSamplesGlass(harness: Harness, label: String) {
        val host = harness.host
        val bitmap = Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)
        val error = runCatching { host.draw(Canvas(bitmap)) }.exceptionOrNull()
        val trace = error?.stackTraceToString().orEmpty()
        assertTrue(
            "$label drew without the glass sampler (${error?.javaClass?.simpleName}: ${error?.message})",
            error is IllegalArgumentException && trace.contains("BackdropEffectScopeImpl"),
        )
        val above = bitmap.getPixel(bitmap.width / 2, 8)
        assertTrue("$label covered the page above the sheet ${hex(above)}", Color.alpha(above) < 80)
        bitmap.recycle()
    }

    private fun assertPageLeftClear(painted: Painted, label: String) {
        assertTrue(
            "$label covered the page above the sheet ${hex(painted.above)}",
            Color.alpha(painted.above) < 80,
        )
    }

    private fun mount(appearance: Appearance, wash: CatalogWashPaint = CatalogWashPaint()): Harness {
        val activity = Robolectric.buildActivity(SheetHostActivity::class.java).setup().get()
        this.activity = activity
        val state = MutableStateFlow(shownState())
        val host = ComposeView(activity).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val current by state.collectAsState()
                UpdateSheetHost(
                    state = current,
                    appearance = appearance,
                    wash = wash,
                    onLater = { state.value = state.value.copy(showSheet = false) },
                    onAction = {},
                    onHostOpen = {},
                )
            }
        }
        activity.setContentView(host)
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        host.measure(width, height)
        host.layout(0, 0, 1080, 2400)
        pump(900)
        val text = host.semanticsText()
        assertTrue(
            "sheet did not open: [$text] children=${host.childCount} ${host.width}x${host.height}\n${recentLogs()}",
            text.contains("目标版本"),
        )
        return Harness(host, state)
    }

    /**
     * Semantics bounds on this sheet stay at the origin, so colors come from the
     * drawn bitmap. The plate is the opaque fill just inside the top corner, the
     * card is the other fill under the header, and the version line sits between them.
     */
    private fun sample(harness: Harness, name: String): Painted {
        pump(200)
        val host = harness.host
        assertTrue(host.semanticsText().contains("1.7.147"))
        val bitmap = Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)
        host.draw(Canvas(bitmap))
        val top = sheetTop(bitmap)
        val above = bitmap.getPixel(bitmap.width / 2, 8)
        val plate = bitmap.getPixel(
            (bitmap.width * 0.08f).toInt().coerceIn(0, bitmap.width - 1),
            (top + 48).coerceIn(0, bitmap.height - 1),
        )
        val card = cardFill(bitmap, top, plate)
        val versionInk = versionInk(bitmap, top, plate)
        val laterFill = dominant(
            bitmap,
            left = 48,
            right = bitmap.width / 2 - 24,
            top = bitmap.height - 180,
            bottom = bitmap.height - 50,
            plate = plate,
        )
        val downloadFill = bluest(
            bitmap,
            left = bitmap.width / 2 + 24,
            right = bitmap.width - 48,
            top = bitmap.height - 180,
            bottom = bitmap.height - 50,
        )
        val dir = File("build/update-sheet-theme")
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val painted = Painted(
            plate = plate,
            card = card,
            versionInk = versionInk,
            later = laterFill,
            download = downloadFill,
            above = above,
            versionVisible = differs(versionInk, plate),
        )
        bitmap.recycle()
        return painted
    }

    private fun sheetTop(bitmap: Bitmap): Int {
        val x = bitmap.width / 2
        for (y in 0 until bitmap.height) {
            if (Color.alpha(bitmap.getPixel(x, y)) > 220) return y
        }
        error("sheet was not drawn")
    }

    private fun cardFill(bitmap: Bitmap, top: Int, plate: Int): Int {
        val counts = HashMap<Int, Int>()
        val sample = HashMap<Int, Int>()
        val x = (bitmap.width * 0.72f).toInt().coerceIn(0, bitmap.width - 1)
        var y = (top + 500).coerceAtMost(bitmap.height - 1)
        val end = (bitmap.height - 300).coerceAtLeast(y + 1)
        while (y < end) {
            val pixel = bitmap.getPixel(x, y)
            if (Color.alpha(pixel) > 220 && channelGap(pixel, plate) > 30) {
                val key = pixel and 0x00F0F0F0.toInt()
                counts[key] = (counts[key] ?: 0) + 1
                if (key !in sample) sample[key] = pixel
            }
            y += 3
        }
        val key = counts.maxByOrNull { it.value }?.key ?: error("card fill missing")
        return sample.getValue(key)
    }

    private fun versionInk(bitmap: Bitmap, top: Int, plate: Int): Int {
        var best = plate
        var bestGap = 0f
        val y0 = (top + 390).coerceIn(0, bitmap.height - 1)
        val y1 = (top + 450).coerceIn(y0 + 1, bitmap.height)
        val x0 = (bitmap.width * 0.35f).toInt()
        val x1 = (bitmap.width * 0.65f).toInt()
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val pixel = bitmap.getPixel(x, y)
                val gap = kotlin.math.abs(luminance(pixel) - luminance(plate))
                if (Color.alpha(pixel) > 220 && gap > bestGap) {
                    bestGap = gap
                    best = pixel
                }
                x += 2
            }
            y += 2
        }
        return best
    }

    private fun dominant(bitmap: Bitmap, left: Int, right: Int, top: Int, bottom: Int, plate: Int): Int {
        val counts = HashMap<Int, Int>()
        val sample = HashMap<Int, Int>()
        eachOpaque(bitmap, left, right, top, bottom) { pixel ->
            if (channelGap(pixel, plate) <= 18) return@eachOpaque
            val key = pixel and 0x00F0F0F0.toInt()
            counts[key] = (counts[key] ?: 0) + 1
            if (key !in sample) sample[key] = pixel
        }
        val key = counts.maxByOrNull { it.value }?.key ?: error("button fill missing")
        return sample.getValue(key)
    }

    private fun bluest(bitmap: Bitmap, left: Int, right: Int, top: Int, bottom: Int): Int {
        var best = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        var bestBlue = -1
        eachOpaque(bitmap, left, right, top, bottom) { pixel ->
            val score = Color.blue(pixel) - Color.red(pixel)
            if (score > bestBlue) {
                bestBlue = score
                best = pixel
            }
        }
        return best
    }

    private fun eachOpaque(
        bitmap: Bitmap,
        left: Int,
        right: Int,
        top: Int,
        bottom: Int,
        block: (Int) -> Unit,
    ) {
        val x0 = left.coerceIn(0, bitmap.width - 1)
        val x1 = right.coerceIn(x0 + 1, bitmap.width)
        val y0 = top.coerceIn(0, bitmap.height - 1)
        val y1 = bottom.coerceIn(y0 + 1, bitmap.height)
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.alpha(pixel) > 220) block(pixel)
                x += 4
            }
            y += 3
        }
    }

    private fun recentLogs(): String {
        return ShadowLog.getLogs().takeLast(12).joinToString("\n") { "${it.tag}: ${it.msg}" }
    }

    private fun pump(ms: Long) {
        var left = ms
        while (left > 0) {
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
            left -= 16
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertClose(expected: Int, actual: Int, message: String) {
        assertTrue(
            "$message expected ${hex(expected)} was ${hex(actual)}",
            kotlin.math.abs(Color.red(expected) - Color.red(actual)) <= 14 &&
                kotlin.math.abs(Color.green(expected) - Color.green(actual)) <= 14 &&
                kotlin.math.abs(Color.blue(expected) - Color.blue(actual)) <= 14,
        )
    }

    private fun cool(color: Int): Boolean {
        return Color.blue(color) > Color.red(color) + 12 && Color.blue(color) > Color.green(color) + 8
    }

    private fun blue(color: Int): Boolean {
        return Color.blue(color) > 140 && Color.blue(color) > Color.red(color) + 30
    }

    private fun channelGap(a: Int, b: Int): Int {
        return kotlin.math.abs(Color.red(a) - Color.red(b)) +
            kotlin.math.abs(Color.green(a) - Color.green(b)) +
            kotlin.math.abs(Color.blue(a) - Color.blue(b))
    }

    private fun differs(a: Int, b: Int): Boolean = kotlin.math.abs(luminance(a) - luminance(b)) > 0.35f

    private fun luminance(color: Int): Float {
        val red = Color.red(color) / 255f
        val green = Color.green(color) / 255f
        val blue = Color.blue(color) / 255f
        return 0.2126f * red + 0.7152f * green + 0.0722f * blue
    }

    private fun hex(color: Int): String = String.format("#%08X", color)

    private fun androidx.compose.ui.graphics.Color.toArgb(): Int {
        return android.graphics.Color.argb(
            (alpha * 255).toInt(),
            (red * 255).toInt(),
            (green * 255).toInt(),
            (blue * 255).toInt(),
        )
    }

    private fun shownState() = UpdateUiState(
        check = UpdateCheck.Available,
        summary = "有新版本",
        showSheet = true,
        offer = UpdateManifest(
            schemaVersion = 1,
            versionName = "9.9.9",
            versionCode = 200,
            publishedAt = "2026-11-29T02:10:12Z",
            changelog = "主题",
            apk = UpdateApk(
                name = "HolyVideo-9.9.9.apk",
                downloadUrl = "https://example.com/HolyVideo-9.9.9.apk",
                sizeBytes = 1000,
                sha256 = "ab".repeat(32),
            ),
        ),
    )

    private class Harness(
        val host: ComposeView,
        val state: MutableStateFlow<UpdateUiState>,
    )

    private fun solidImage(color: Int): androidx.compose.ui.graphics.ImageBitmap {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return bitmap.asImageBitmap()
    }

    private class Painted(
        val plate: Int,
        val card: Int,
        val versionInk: Int,
        val later: Int,
        val download: Int,
        val above: Int,
        val versionVisible: Boolean,
    )
}

class SheetHostActivity : AppCompatActivity()

private fun View.semanticsText(): String {
    val root = findRoot() ?: return ""
    val found = ArrayList<String>()
    fun walk(node: SemanticsNode) {
        node.config.getOrNull(SemanticsProperties.Text)?.forEach { found += it.text }
        node.children.forEach { walk(it) }
    }
    walk(root.semanticsOwner.rootSemanticsNode)
    return found.joinToString("\n")
}

private fun View.findRoot(): RootForTest? = when (this) {
    is RootForTest -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
    else -> null
}
