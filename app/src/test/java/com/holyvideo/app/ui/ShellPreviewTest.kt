package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.GroupCard
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.MainTabBar
import com.holyvideo.app.ui.compose.NavRow
import com.holyvideo.app.ui.compose.SectionLabel
import com.holyvideo.app.ui.compose.ThemePreview
import com.holyvideo.app.ui.compose.ToggleRow
import top.yukonga.miuix.kmp.theme.MiuixTheme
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

/**
 * Robolectric raster of the new Compose surfaces. These are not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class ShellPreviewTest {
    @Test
    fun playbackBarMeasuresAsAStrip() {
        val activity = activity()
        val bar = ComposeView(activity)
        activity.setContentView(bar)
        bar.setContent {
            HolyTheme(Appearance()) {
                MainTabBar(
                    selected = MainTab.Resources,
                    floating = true,
                    surface = BarSurface.Solid,
                    backdrop = null,
                    onSelect = {},
                    onHeight = {},
                )
            }
        }
        val width = 1080
        val screen = 1920
        repeat(2) {
            bar.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(screen, MeasureSpec.AT_MOST),
            )
            bar.layout(0, 0, bar.measuredWidth, bar.measuredHeight)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue("width=${bar.measuredWidth}", bar.measuredWidth == width)
        assertTrue("height=${bar.measuredHeight}", bar.measuredHeight in 48..(screen / 4))
        save(draw(bar.measuredWidth, bar.measuredHeight) { canvas -> bar.draw(canvas) }, "rendered-preview-tab-bar-video-not-a-phone.png")
    }

    @Test
    fun themeControlsDrawInLightAndDark() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        listOf(ThemeChoice.Light, ThemeChoice.Dark).forEach { choice ->
            val appearance = Appearance(choice = choice, floatingBar = true)
            page.setContent {
                HolyTheme(appearance) {
                    val effect = AppearancePolicy.effective(appearance, 33)
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(com.holyvideo.app.ui.compose.GroupedSurface.page(MiuixTheme.colorScheme))
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ThemePreview(floating = true, frosted = false)
                        val colors = MiuixTheme.colorScheme
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("跟随系统" to (choice == ThemeChoice.System), "浅色" to (choice == ThemeChoice.Light), "深色" to (choice == ThemeChoice.Dark)).forEach { (label, selected) ->
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(if (selected) colors.onSurface else colors.onSurface.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    top.yukonga.miuix.kmp.basic.Text(
                                        label,
                                        color = if (selected) colors.surface else colors.onSurface,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        ToggleRow("启用 Monet 颜色", effect.monetNote ?: "用系统强调色", appearance.monet, icon = HolyIcons.Palette) {}
                        ToggleRow("模糊", "底栏模糊后面的页面，三页同一套", false) {}
                        ToggleRow("悬浮底栏", "底栏收成圆角胶囊", true) {}
                        ToggleRow("液态玻璃", "胶囊折射后面的页面，三页同一套", false) {}
                    }
                }
            }
            val width = 1080
            val height = 1600
            repeat(2) {
                shadowOf(Looper.getMainLooper()).idle()
                page.measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                )
                page.layout(0, 0, width, height)
            }
            assertTrue("height=${page.measuredHeight}", page.measuredHeight == height)
            val name = if (choice == ThemeChoice.Light) {
                "rendered-preview-theme-light-not-a-phone.png"
            } else {
                "rendered-preview-theme-dark-not-a-phone.png"
            }
            save(draw(width, height) { canvas -> page.draw(canvas) }, name)
        }
    }

    @Test
    @Config(sdk = [31])
    fun themeEntryDrawsInsideAGroupedCard() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(com.holyvideo.app.ui.compose.GroupedSurface.page(MiuixTheme.colorScheme))
                        .padding(16.dp),
                ) {
                    SectionLabel("外观")
                    GroupCard {
                        NavRow("主题设置", "自定义更多主题选项", HolyIcons.Palette) {}
                    }
                }
            }
        }
        val width = 1080
        val height = 420
        repeat(2) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
        }
        save(draw(width, height) { canvas -> page.draw(canvas) }, "rendered-preview-theme-entry-host-not-a-phone.png")
        assertTrue(page.measuredHeight == height)
    }

    private fun draw(width: Int, height: Int, block: (android.graphics.Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        block(android.graphics.Canvas(bitmap))
        return bitmap
    }

    private fun save(bitmap: Bitmap, name: String) {
        val dir = File(repoRoot(), "build/shell-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun activity(): AppCompatActivity {
        return Robolectric.buildActivity(HostActivity::class.java).setup().get()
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
