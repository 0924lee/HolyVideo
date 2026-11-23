package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.view.View.MeasureSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.CacheLimit
import com.holyvideo.app.ui.compose.GroupCard
import com.holyvideo.app.ui.compose.Hairline
import com.holyvideo.app.ui.compose.HolyIcons
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SettingSliderRow
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Host bitmaps of the four settings sliders. API 31 skips the runtime shader.
 * These are not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class SnapSliderRenderTest {
    @Test
    fun lightAndDarkRowsRenderOnTheHost() {
        render("light", Appearance())
        render("dark", Appearance(choice = ThemeChoice.Dark))
    }

    private fun render(name: String, appearance: Appearance) {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val host = ComposeView(activity)
        activity.setContentView(host)
        host.setContent {
            HolyTheme(appearance) {
                val page = if (appearance.choice == ThemeChoice.Dark) Color(0xFF000000) else Color(0xFFF7F7F7)
                Column(Modifier.fillMaxWidth().background(page).padding(16.dp)) {
                    GroupCard {
                        SettingSliderRow(
                            title = "倍速", summary = "正在播放的这条马上换速", value = "1×",
                            icon = HolyIcons.Speed, index = 2, count = 6, ticks = true, onIndex = {},
                        )
                        Hairline()
                        SettingSliderRow(
                            title = "比例", summary = "自动时竖屏铺满，横屏和更宽的片子完整显示", value = "自动",
                            icon = HolyIcons.Frame, index = 0, count = 3, ticks = true, onIndex = {},
                        )
                        Hairline()
                        SettingSliderRow(
                            title = "横屏自动隐藏", summary = "竖屏仍用右上角的显示按钮", value = "4 秒",
                            icon = HolyIcons.Landscape, index = 1, count = 5, ticks = true, onIndex = {},
                        )
                        Hairline()
                        CacheLimit(mb = 10 * 1024, onChange = {}, onFinished = {})
                    }
                }
            }
        }
        val width = 1080
        val height = 1600
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            host.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            host.layout(0, 0, width, height)
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        host.draw(android.graphics.Canvas(bitmap))
        val out = File("build/slider-previews").apply { mkdirs() }
        File(out, "settings-sliders-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val painted = (0 until width step 20).any { x -> (0 until 900 step 20).any { y -> bitmap.getPixel(x, y) != 0 } }
        assertTrue("$name drew nothing", painted)
    }
}
