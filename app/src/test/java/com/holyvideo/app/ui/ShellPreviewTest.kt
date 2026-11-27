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
import com.holyvideo.app.ui.compose.ActionRow
import com.holyvideo.app.ui.compose.ChoiceBlock
import com.holyvideo.app.ui.compose.GroupCard
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.MainTabBar
import com.holyvideo.app.ui.compose.NavRow
import com.holyvideo.app.ui.compose.SectionLabel
import com.holyvideo.app.ui.compose.ThemePreview
import com.holyvideo.app.ui.compose.ToggleRow
import com.holyvideo.app.ui.compose.glyphInk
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
                        ToggleRow("模糊", "资源和设置模糊底栏后面的页面。播放页是深色玻璃外观，透出视频，不折射画面", false, icon = HolyIcons.Blur) {}
                        ToggleRow("迷你底栏", "收成短胶囊。关闭后仍是同一条底栏，改成宽扁尺寸", true, icon = HolyIcons.Capsule) {}
                        ToggleRow("液态玻璃", "资源和设置折射底栏后面的页面。播放页是深色玻璃外观，透出视频，不折射画面", false, icon = HolyIcons.Droplet) {}
                    }
                }
            }
            val width = 1080
            val height = 2200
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

    @Test
    fun settingGlyphsHaveInk() {
        listOf(
            HolyIcons.Speed,
            HolyIcons.Loop,
            HolyIcons.Fast,
            HolyIcons.SwipePlay,
            HolyIcons.Bookmark,
            HolyIcons.Prefetch,
            HolyIcons.Warm,
            HolyIcons.Mute,
            HolyIcons.AudioFocus,
            HolyIcons.Cellular,
            HolyIcons.Frame,
            HolyIcons.Landscape,
            HolyIcons.Rotate,
            HolyIcons.Sun,
            HolyIcons.Sliders,
            HolyIcons.Layers,
            HolyIcons.Trash,
            HolyIcons.Log,
            HolyIcons.Export,
            HolyIcons.Blur,
            HolyIcons.Capsule,
            HolyIcons.Droplet,
            HolyIcons.Palette,
        ).forEach { icon ->
            val ink = glyphInk(icon)
            assertTrue("${icon.name} ${ink.width}x${ink.height}", ink.width > 8f && ink.height > 8f)
        }
    }

    @Test
    @Config(sdk = [31])
    fun settingsRowsDrawWithIcons() {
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
                    SectionLabel("播放")
                    GroupCard {
                        ChoiceBlock("倍速", "正在播放的这条马上换速", listOf("1×", "1.25×", "1.5×"), 0, HolyIcons.Speed) {}
                        ToggleRow("循环当前", "播完从头再播。关掉则停住", true, icon = HolyIcons.Loop) {}
                        ToggleRow("静音", "关闭视频声音", false, icon = HolyIcons.Mute) {}
                        ActionRow("清除播放缓存", onClick = {}, icon = HolyIcons.Trash)
                    }
                    SectionLabel("外观")
                    GroupCard {
                        NavRow("主题设置", "自定义更多主题选项", HolyIcons.Palette) {}
                        ToggleRow("模糊", "资源和设置模糊底栏后面的页面。播放页是深色玻璃外观，透出视频，不折射画面", false, icon = HolyIcons.Blur) {}
                        ToggleRow("迷你底栏", "收成短胶囊。关闭后仍是同一条底栏，改成宽扁尺寸", true, icon = HolyIcons.Capsule) {}
                        ToggleRow("液态玻璃", "资源和设置折射底栏后面的页面。播放页是深色玻璃外观，透出视频，不折射画面", false, icon = HolyIcons.Droplet) {}
                    }
                }
            }
        }
        val width = 1080
        val height = 2400
        repeat(2) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
        }
        save(draw(width, height) { canvas -> page.draw(canvas) }, "rendered-preview-settings-icons-host-not-a-phone.png")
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
