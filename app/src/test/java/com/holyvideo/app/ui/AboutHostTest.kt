package com.holyvideo.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.AboutRepositoryUrl
import com.holyvideo.app.ui.compose.AboutScreen
import com.holyvideo.app.ui.compose.AboutWash
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.aboutBackdropPlaying
import com.holyvideo.app.ui.compose.aboutBackdropShader
import com.holyvideo.app.ui.compose.aboutDeveloperBlur
import com.holyvideo.app.ui.compose.developerCardUsesBlur
import com.holyvideo.app.ui.compose.effect.bgEffectDraws
import com.holyvideo.app.ui.compose.effect.bgEffectLoopStarts
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import com.holyvideo.app.ui.compose.SettingsScreen
import com.holyvideo.app.ui.compose.aboutWashColor
import com.holyvideo.app.ui.compose.aboutWashFrames
import com.holyvideo.app.ui.compose.aboutWashPhase
import com.holyvideo.app.ui.compose.aboutWashTicks
import com.holyvideo.app.ui.compose.installedVersionName
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class AboutHostTest {
    @After
    fun resetMotionClock() {
        ShadowChoreographer.reset()
    }

    @Test
    fun settingsDropsTheFootnotesAndAboutKeepsTheDevelopers() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var opened = false
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                SettingsScreen(
                    settings = PlayerSettings(),
                    muted = false,
                    onSettings = {},
                    onMuted = {},
                    onClearCache = {},
                    onExportDebug = {},
                    onOpenAbout = { opened = true },
                )
            }
        }
        layout(page, 1080, 3200, idle = true)
        val shown = texts(page)
        assertFalse(shown.any { it.contains("下次启动生效") })
        assertFalse(shown.any { it.contains("保存到你选的位置") })
        assertFalse(shown.any { it == "开发者" })
        assertTrue(shown.any { it == "关于" })
        assertTrue(shown.any { it == "导出调试日志" })
        clickLabeled(page, "关于")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(opened)

        val aboutPage = ComposeView(activity)
        activity.setContentView(aboutPage)
        aboutPage.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                AboutScreen(onBack = { opened = false })
            }
        }
        layout(aboutPage, 1080, 2400)
        val about = texts(aboutPage)
        assertTrue(about.any { it == "关于" })
        val version = installedVersionName(activity)
        assertTrue("version blank, texts=$about", version.isNotBlank())
        assertTrue("version=$version texts=$about", about.any { it == version })
        assertFalse(about.any { it.contains("3.3.1") })
        assertTrue(about.any { it == "开发者" })
        assertTrue(about.any { it == "项目仓库" })
        assertTrue(about.any { it == "使用条款与免责声明" })
        assertTrue(about.any { it == "HolyVideo" || it.contains("HolyVideo") })
        clickLabeled(aboutPage, "返回")
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(opened)
        save(aboutPage, "about-light.png")

        val darkPage = ComposeView(activity)
        activity.setContentView(darkPage)
        darkPage.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Dark)) {
                AboutScreen(onBack = {})
            }
        }
        layout(darkPage, 1080, 2400)
        val darkVersion = installedVersionName(activity)
        assertTrue(texts(darkPage).any { it == darkVersion })
        assertTrue(texts(darkPage).any { it == "开发者" })
        save(darkPage, "about-dark.png")
        darkPage.setContent { }
        activity.finish()
        shadowOf(Looper.getMainLooper()).idleFor(40, TimeUnit.MILLISECONDS)
    }

    @Test
    fun aboutEntriesOpenRepositoryAndTermsPage() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                AboutScreen(onBack = {})
            }
        }
        try {
            layout(page, 1080, 2400)
            clickLabeled(page, "项目仓库")
            shadowOf(Looper.getMainLooper()).idle()
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(AboutRepositoryUrl, intent.dataString)

            clickLabeled(page, "使用条款与免责声明")
            shadowOf(Looper.getMainLooper()).idle()
            layout(page, 1080, 2400)
            val terms = texts(page)
            listOf(
                "1. 中国大陆下载与传播限制",
                "2. 年龄与使用资格",
                "3. 第三方内容与权利",
                "4. 使用风险与责任",
                "5. 免责边界",
                "6. 协议确认",
            ).forEach { section ->
                assertTrue("missing $section, texts=$terms", terms.any { it == section })
            }
            assertTrue(terms.any { it.contains("禁止在中国大陆地区下载、复制、分享或传播 HolyVideo") })
            assertTrue(terms.any { it.contains("本项目按 GPLv3 许可") })

            clickLabeled(page, "返回")
            shadowOf(Looper.getMainLooper()).idle()
            layout(page, 1080, 2400)
            val back = texts(page)
            assertTrue(back.any { it == "项目仓库" })
            assertTrue(back.any { it == "使用条款与免责声明" })
            assertTrue(back.any { it == "开发者" })
        } finally {
            page.setContent { }
            activity.finish()
            shadowOf(Looper.getMainLooper()).idleFor(40, TimeUnit.MILLISECONDS)
        }
    }

    @Test
    fun removedAnimationsStayStillAndLeavingStopsEitherBackdrop() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        Settings.Global.putFloat(
            activity.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        aboutWashTicks = 0
        bgEffectLoopStarts = 0
        bgEffectDraws = 0
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                AboutScreen(onBack = {})
            }
        }
        try {
            layout(page, 1080, 2400)
            assertFalse(aboutBackdropPlaying)
            assertEquals(
                aboutDeveloperBlur,
                developerCardUsesBlur(33, isRuntimeShaderSupported()),
            )
            val ticks = aboutWashTicks
            val loops = bgEffectLoopStarts
            val draws = bgEffectDraws
            shadowOf(Looper.getMainLooper()).idleFor(700, TimeUnit.MILLISECONDS)
            assertEquals(ticks, aboutWashTicks)
            assertEquals(loops, bgEffectLoopStarts)
            assertEquals(0, loops)
            if (!aboutBackdropShader) assertEquals(0, ticks)
            page.setContent { }
            shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS)
            assertEquals(draws, bgEffectDraws)
            assertEquals(loops, bgEffectLoopStarts)
        } finally {
            Settings.Global.putFloat(
                activity.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
            page.setContent { }
            activity.finish()
            shadowOf(Looper.getMainLooper()).idleFor(40, TimeUnit.MILLISECONDS)
        }
    }

    @Test
    fun theWashChangesAndStopsAfterThePageLeaves() {
        aboutWashFrames = 0
        aboutWashPhase = 0f
        aboutWashTicks = 0
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent { AboutWash(dark = false, modifier = Modifier.fillMaxSize()) }
        try {
        layout(page, 200, 200)
        val firstPhase = aboutWashPhase
        val firstClock = android.os.SystemClock.uptimeMillis()
        val first = draw(page).getPixel(100, 40)
        shadowOf(Looper.getMainLooper()).idleFor(700, TimeUnit.MILLISECONDS)
        layout(page, 200, 200)
        val running = aboutWashFrames
        val secondPhase = aboutWashPhase
        val second = draw(page).getPixel(100, 40)
        assertTrue("frames $running", running > 1)
        assertTrue(
            "phase $firstPhase -> $secondPhase ticks $aboutWashTicks clock $firstClock -> ${android.os.SystemClock.uptimeMillis()}",
            secondPhase > firstPhase + 0.05f,
        )
        val firstColor = aboutWashColor(firstPhase, dark = false).toArgb()
        val secondColor = aboutWashColor(secondPhase, dark = false).toArgb()
        assertNotEquals(firstColor, secondColor)
        if (first != 0 && second != 0) assertNotEquals(first, second)
        page.setContent { }
        val stopped = aboutWashFrames
        shadowOf(Looper.getMainLooper()).idleFor(80, TimeUnit.MILLISECONDS)
        assertEquals(stopped, aboutWashFrames)
        } finally {
            page.setContent { }
            activity.finish()
            shadowOf(Looper.getMainLooper()).idleFor(40, TimeUnit.MILLISECONDS)
        }
    }

    private fun layout(page: ComposeView, width: Int, height: Int, idle: Boolean = false) {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        repeat(3) {
            page.measure(widthSpec, heightSpec)
            page.layout(0, 0, width, height)
            if (idle) shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        }
    }

    private fun draw(page: ComposeView): Bitmap {
        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        return bitmap
    }

    private fun save(page: ComposeView, name: String) {
        val dir = File("build/card-previews")
        dir.mkdirs()
        val bitmap = try {
            draw(page)
        } catch (_: RuntimeException) {
            Bitmap.createBitmap(page.width.coerceAtLeast(1), page.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        }
        val center = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        if (center == 0) return
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun clickLabeled(host: View, label: String) {
        val root = host.aboutRoot() ?: error("no compose root")
        val node = root.aboutClickable(label) ?: error("missing $label")
        node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: error("$label has no click")
    }

    private fun texts(host: View): List<String> = nodes(host).mapNotNull { textOf(it) }

    private fun textOf(node: Any): String? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        return config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }?.ifBlank { null }
            ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
    }

    private fun clickOf(node: Any): Any? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        return config.getOrNull(SemanticsActions.OnClick)
    }

    private fun parentOf(node: Any): Any? {
        return node.javaClass.methods.firstOrNull { it.name == "getParent" && it.parameterCount == 0 }?.invoke(node)
    }

    private fun nodes(host: View): List<Any> {
        val android = findCompose(host) ?: return emptyList()
        val owner = android.javaClass.methods.first { it.name == "getSemanticsOwner" && it.parameterCount == 0 }.invoke(android)
        val root = owner.javaClass.methods.first { it.name == "getUnmergedRootSemanticsNode" && it.parameterCount == 0 }.invoke(owner) as Any
        val all = mutableListOf<Any>()
        fun walk(node: Any) {
            all += node
            val children = node.javaClass.methods.first { it.name == "getChildren" && it.parameterCount == 0 }.invoke(node) as List<*>
            children.filterNotNull().forEach { walk(it) }
        }
        walk(root)
        return all
    }

    private fun View.aboutRoot(): SemanticsNode? {
        val owner = when (this) {
            is RootForTest -> this
            is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).aboutRootOwner() }
            else -> null
        }
        return owner?.semanticsOwner?.unmergedRootSemanticsNode
    }

    private fun View.aboutRootOwner(): RootForTest? = when (this) {
        is RootForTest -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).aboutRootOwner() }
        else -> null
    }

    private fun SemanticsNode.aboutClickable(label: String): SemanticsNode? {
        val text = config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
        val description = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString()
        if (text == label || description == label) {
            var cursor: SemanticsNode? = this
            while (cursor != null) {
                if (cursor.config.getOrNull(SemanticsActions.OnClick) != null) return cursor
                cursor = cursor.parent
            }
        }
        children.forEach { child -> child.aboutClickable(label)?.let { return it } }
        return null
    }

    private fun findCompose(view: View): View? {
        if (view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findCompose(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }
}
