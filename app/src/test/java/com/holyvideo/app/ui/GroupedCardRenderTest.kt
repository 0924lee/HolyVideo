package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.FooterButton
import com.holyvideo.app.ui.compose.GroupCard
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.HolyPage
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SectionLabel
import com.holyvideo.app.ui.compose.ToggleRow
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * API 31 skips the runtime squircle shader, so the real Miuix card draws its rounded fallback.
 * These bitmaps are host renders, not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class GroupedCardRenderTest {
    @Test
    fun lightAndDarkPagesKeepCardContrast() {
        assertTrue(channels(lightColorScheme().surface, lightColorScheme().surfaceContainer) >= 0.06f)
        assertTrue(channels(darkColorScheme().surface, darkColorScheme().surfaceContainer) >= 0.06f)
        val collapsed = Color.White
        val stepped = GroupedSurface.separated(collapsed, collapsed)
        assertTrue(channels(stepped, collapsed) >= 0.06f)

        render("rendered-preview-resources-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light)) {
            ResourcesPage()
        }
        render("rendered-preview-settings-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light)) {
            SettingsPage()
        }
        render("rendered-preview-resources-dark-not-a-phone.png", Appearance(choice = ThemeChoice.Dark)) {
            ResourcesPage()
        }
        render("rendered-preview-settings-dark-not-a-phone.png", Appearance(choice = ThemeChoice.Dark)) {
            SettingsPage()
        }
    }

    @Test
    fun monetAndSystemStillSeparateTheCard() {
        render("rendered-preview-settings-monet-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light, monet = true)) {
            SettingsPage()
        }
        render("rendered-preview-settings-system-not-a-phone.png", Appearance(choice = ThemeChoice.System)) {
            SettingsPage()
        }
    }

    @Test
    @Config(qualifiers = "port-night-xxhdpi")
    fun systemNightUsesTheDarkPage() {
        render("rendered-preview-settings-system-night-not-a-phone.png", Appearance(choice = ThemeChoice.System)) {
            SettingsPage()
        }
    }

    private fun render(name: String, appearance: Appearance, content: @androidx.compose.runtime.Composable () -> Unit) {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent { HolyTheme(appearance) { content() } }
        val width = 1080
        val height = 1920
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            page.layout(0, 0, width, height)
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        val dir = File(repoRoot(), "build/card-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertGrouped(bitmap, name)
    }

    private fun assertGrouped(bitmap: Bitmap, name: String) {
        val page = quantize(bitmap.getPixel(8, 8))
        val runs = cardRuns(bitmap, page)
        assertTrue("$name has a wide card band; page=${hex(page)}", runs.isNotEmpty())
        val card = runs.groupingBy { it.color }.eachCount().maxBy { it.value }.key
        val gap = channelDistance(page, card)
        assertTrue("$name page ${hex(page)} and card ${hex(card)} differ by $gap", gap >= 18)
        val body = runs.filter { it.color == card }
        val top = body.first()
        val straight = body.firstOrNull { it.y >= top.y + 36 && it.left + 12 < top.left }
        assertTrue("$name top corner is inset from the card side (top=$top straight=$straight)", straight != null)
        val side = straight!!
        val outside = quantize(bitmap.getPixel((side.left - 12).coerceAtLeast(0), side.y))
        assertTrue(
            "$name side is page (${hex(outside)} page ${hex(page)} card ${hex(card)})",
            channelDistance(outside, page) + 8 < channelDistance(outside, card),
        )
        val inside = quantize(bitmap.getPixel(side.left + 48, side.y))
        assertTrue(
            "$name interior is the card (${hex(inside)} vs ${hex(card)})",
            channelDistance(inside, card) <= channelDistance(inside, page),
        )
        val corner = quantize(bitmap.getPixel(side.left, top.y))
        assertTrue(
            "$name rounded corner leaves the page showing (${hex(corner)} page ${hex(page)})",
            channelDistance(corner, page) + 8 < channelDistance(corner, card),
        )
        val separated = body.zipWithNext().any { (upper, next) ->
            next.y - upper.y > 8 && quantize(bitmap.getPixel(bitmap.width / 2, (upper.y + next.y) / 2)) == page
        }
        assertTrue("$name groups are separated by the page", separated || body.size == 1)
        val bottom = quantize(bitmap.getPixel(8, bitmap.height - 8))
        assertTrue("$name footer strip stays the page color", channelDistance(bottom, page) <= 12)
    }

    private data class Band(val y: Int, val left: Int, val color: Int)

    private fun cardRuns(bitmap: Bitmap, page: Int): List<Band> {
        val found = ArrayList<Band>()
        val limit = (bitmap.height * 0.72f).toInt()
        for (y in 0 until limit step 4) {
            var run = 0
            var best = 0
            var bestLeft = 0
            var start = 0
            var color = 0
            for (x in 0 until bitmap.width step 2) {
                val pixel = quantize(bitmap.getPixel(x, y))
                if (channelDistance(pixel, page) >= 18) {
                    if (run == 0) {
                        start = x
                        color = pixel
                    }
                    run += 2
                    if (run > best) {
                        best = run
                        bestLeft = start
                    }
                } else {
                    run = 0
                }
            }
            if (best > bitmap.width / 3) found += Band(y, bestLeft, color)
        }
        return found
    }

    private fun quantize(pixel: Int): Int {
        val mask = 0xFFF8F8F8.toInt()
        return pixel and mask
    }

    private fun channelDistance(a: Int, b: Int): Int {
        return abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)) +
            abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)) +
            abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b))
    }

    private fun hex(pixel: Int): String = String.format("#%08X", pixel)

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

@androidx.compose.runtime.Composable
private fun ResourcesPage() {
    HolyPage(title = "资源", reserveInsets = false, extraBottom = 80.dp) {
        Text(
            "导入 Markdown、CSV 或 JSON。",
            modifier = Modifier.padding(top = 8.dp),
            color = androidx.compose.ui.graphics.Color.Unspecified,
        )
        Column(Modifier.padding(top = 12.dp)) {
            GroupCard {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("奶咪")
                    Text("导入 · 193 条可播放")
                }
            }
        }
        Column(Modifier.padding(top = 12.dp)) {
            GroupCard {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("小仙云")
                    Text("导入 · 665 条可播放")
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun SettingsPage() {
    HolyPage(
        title = "设置",
        reserveInsets = false,
        extraBottom = 80.dp,
        footer = {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
                FooterButton("播放", onClick = {}, primary = true)
            }
        },
    ) {
        SectionLabel("外观")
        GroupCard {
            ToggleRow("迷你底栏", "收成短胶囊。关闭后仍是同一条底栏，改成宽扁尺寸", checked = true, onCheckedChange = {})
        }
        SectionLabel("播放")
        GroupCard {
            ToggleRow("循环当前", "播完从头再播", checked = true, onCheckedChange = {})
        }
    }
}

private fun channels(a: Color, b: Color): Float {
    return abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)
}
