package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.FullButton
import com.holyvideo.app.ui.compose.GroupCard
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.ImportMethod
import com.holyvideo.app.ui.compose.ImportPage
import com.holyvideo.app.ui.compose.SectionLabel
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
import top.yukonga.miuix.kmp.basic.TextField
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Host renders of the import page and its method popup. These are not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class ImportHostTest {
    @Test
    fun switchingMethodsKeepsTypedTextAndDoesNotOpenThePicker() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val method = mutableStateOf(ImportMethod.initial)
        val picks = mutableIntStateOf(0)
        val expanded = mutableStateOf(false)
        page.setContent {
            var current by remember { method }
            var picked by remember { picks }
            var open by remember { expanded }
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                ImportPage(
                    method = current,
                    onMethod = { current = it },
                    onExpanded = { open = it },
                    onBack = {},
                    x = {
                        var handle by remember { mutableStateOf("kept-handle") }
                        TextField(
                            value = handle,
                            onValueChange = { handle = it },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            label = "用户名",
                        )
                    },
                    telegram = {
                        var channel by remember { mutableStateOf("kept-channel") }
                        TextField(
                            value = channel,
                            onValueChange = { channel = it },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            label = "频道",
                        )
                    },
                    file = {
                        FullButton("选择文件", onClick = { picked += 1 }, primary = true)
                    },
                )
            }
        }
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        settle(page)
        openMethodMenu(page)
        assertTrue(expanded.value)
        assertEquals(0, picks.intValue)
        assertTrue(visibleText(page), clickText(page, "文件"))
        pump(page)
        settle(page)
        assertEquals(ImportMethod.File, method.value)
        assertEquals(0, picks.intValue)
        assertTrue("file button\n${visibleText(page)}", invokeClicks(page, "选择文件") > 0)
        settle(page)
        assertEquals(1, picks.intValue)
        openMethodMenu(page)
        assertTrue(clickText(page, "Telegram"))
        settle(page)
        assertEquals(ImportMethod.Telegram, method.value)
        assertEquals(1, picks.intValue)
        val whileTelegram = visibleText(page)
        assertTrue(whileTelegram, whileTelegram.contains("Telegram"))
        assertFalse(whileTelegram, whileTelegram.contains("从 Telegram 生成"))
        assertTrue(whileTelegram, whileTelegram.contains("kept-channel"))
        assertTrue(whileTelegram, whileTelegram.contains("kept-handle"))
        openMethodMenu(page)
        assertTrue(clickText(page, "X"))
        settle(page)
        assertEquals(ImportMethod.X, method.value)
        assertTrue(visibleText(page).contains("kept-handle"))
        assertEquals(1, picks.intValue)
    }

    @Test
    fun lightAndDarkPageAndMenuAreHostRenders() {
        render("rendered-preview-import-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light), openMenu = false)
        render("rendered-preview-import-dark-not-a-phone.png", Appearance(choice = ThemeChoice.Dark), openMenu = false)
        render("rendered-preview-import-menu-light-not-a-phone.png", Appearance(choice = ThemeChoice.Light), openMenu = true)
        render("rendered-preview-import-menu-dark-not-a-phone.png", Appearance(choice = ThemeChoice.Dark), openMenu = true)
    }

    @Test
    @Config(sdk = [31], qualifiers = "sw320dp-port-xxhdpi")
    fun narrowScreenStillOpensTheMethodMenu() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                ImportPage(
                    method = ImportMethod.X,
                    onMethod = {},
                    onBack = {},
                    x = { FullButton("开始生成", onClick = {}) },
                    telegram = {},
                    file = {},
                )
            }
        }
        settle(page, width = 720, height = 1280)
        openMethodMenu(page, width = 720, height = 1280)
        assertTrue(visibleText(page).contains("Telegram"))
        assertTrue(visibleText(page).contains("文件"))
    }

    private fun render(name: String, appearance: Appearance, openMenu: Boolean) {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(appearance) {
                ImportPage(
                    method = ImportMethod.X,
                    onMethod = {},
                    onBack = {},
                    x = { PreviewXForm() },
                    telegram = {},
                    file = {},
                )
            }
        }
        settle(page)
        if (openMenu) {
            openMethodMenu(page)
            val shown = visibleText(page)
            assertTrue(shown, shown.contains("Telegram") && shown.contains("文件"))
        }
        val bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        page.draw(android.graphics.Canvas(bitmap))
        val dir = File(repoRoot(), "build/import-previews")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(bitmap.getPixel(8, 80) != 0)
    }

    @androidx.compose.runtime.Composable
    private fun PreviewXForm() {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            SectionLabel("账号")
            GroupCard {
                TextField(
                    value = "",
                    onValueChange = {},
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    label = "用户名，或主页链接",
                    singleLine = true,
                )
            }
            Column(Modifier.padding(top = 12.dp)) {
                FullButton("开始生成", onClick = {}, primary = true)
            }
        }
    }

    private fun openMethodMenu(host: View, width: Int = 1080, height: Int = 1920) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val invoked = invokeClicks(host, "导入方式")
        pump(host, width, height)
        settle(host as? ComposeView ?: return, width, height)
        assertTrue("invoked=$invoked\n${errorLogs()}\n${visibleText(host)}", visibleText(host).contains("Telegram"))
    }

    private fun pump(host: View, width: Int = 1080, height: Int = 1920) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        val root = host.rootView
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        repeat(12) {
            shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)
            root.measure(widthSpec, heightSpec)
            root.layout(0, 0, width, height)
            findComposeView(host)?.let { compose ->
                compose.javaClass.methods.firstOrNull { it.name == "measureAndLayoutForTest" && it.parameterCount == 0 }?.invoke(compose)
            }
        }
    }

    private fun settle(host: ComposeView, width: Int = 1080, height: Int = 1920) {
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idle()
            host.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, width, height)
        }
    }

    private fun errorLogs(): String {
        return runCatching {
            org.robolectric.shadows.ShadowLog.getLogs()
                .filter { item ->
                    val msg = item.msg.orEmpty()
                    item.tag == "ComposeInternal" || msg.contains("Exception") || msg.contains("Constraints") || item.throwable != null
                }
                .takeLast(8)
                .joinToString("\n") { item ->
                    val thrown = item.throwable?.let { error ->
                        error.javaClass.name + ": " + error.message + "\n" + error.stackTrace.take(8).joinToString("\n")
                    }.orEmpty()
                    "${item.tag}: ${item.msg}\n$thrown"
                }
                .ifBlank { "no-error-logs" }
        }.getOrElse { it.toString() }
    }

    private fun visibleText(host: View): String {
        return nodes(host).mapNotNull { textOf(it) }.joinToString("\n")
    }

    private fun invokeClicks(host: View, label: String): Int {
        var count = 0
        nodes(host).filter { textOf(it)?.contains(label) == true }.forEach { labeled ->
            var current: Any? = labeled
            while (current != null) {
                val config = current.javaClass.getMethod("getConfig").invoke(current) as SemanticsConfiguration
                val action = config.getOrNull(SemanticsActions.OnClick)?.action
                if (action != null) {
                    action.invoke()
                    count += 1
                    break
                }
                current = current.javaClass.methods.firstOrNull { it.name == "getParent" && it.parameterCount == 0 }?.invoke(current)
            }
        }
        return count
    }

    private fun clickText(host: View, label: String): Boolean {
        val labeled = nodes(host).firstOrNull { textOf(it) == label && boundsHeight(it) > 1f }
            ?: nodes(host).firstOrNull { textOf(it)?.contains(label) == true && boundsHeight(it) > 1f }
            ?: return false
        var node = labeled
        var current: Any? = labeled
        while (current != null) {
            val config = current.javaClass.getMethod("getConfig").invoke(current) as SemanticsConfiguration
            val role = config.getOrNull(SemanticsProperties.Role)?.toString().orEmpty()
            if (role.contains("DropdownList") || config.getOrNull(SemanticsActions.OnClick) != null && boundsWidth(current) > 600f) {
                node = current
                break
            }
            current = current.javaClass.methods.firstOrNull { it.name == "getParent" && it.parameterCount == 0 }?.invoke(current)
        }
        val bounds = node.javaClass.getMethod("getBoundsInRoot").invoke(node)
        val left = bounds.javaClass.getMethod("getLeft").invoke(bounds) as Float
        val top = bounds.javaClass.getMethod("getTop").invoke(bounds) as Float
        val right = bounds.javaClass.getMethod("getRight").invoke(bounds) as Float
        val bottom = bounds.javaClass.getMethod("getBottom").invoke(bounds) as Float
        val x = (left + right) / 2f
        val y = (top + bottom) / 2f
        val down = SystemClock.uptimeMillis()
        val downResult = host.dispatchTouchEvent(event(down, down, MotionEvent.ACTION_DOWN, x, y))
        shadowOf(Looper.getMainLooper()).idle()
        val upResult = host.dispatchTouchEvent(event(down, down + 90L, MotionEvent.ACTION_UP, x, y))
        shadowOf(Looper.getMainLooper()).idle()
        return downResult && upResult
    }

    private fun event(down: Long, time: Long, action: Int, x: Float, y: Float): MotionEvent {
        return MotionEvent.obtain(down, time, action, x, y, 0)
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

    private fun nodes(host: View): List<Any> {
        val roots = mutableListOf<View>()
        fun add(view: View?) {
            if (view == null) return
            roots += view
            if (view is android.view.ViewGroup) {
                for (index in 0 until view.childCount) add(view.getChildAt(index))
            }
        }
        add(host.rootView)
        runCatching {
            val manager = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
            val field = manager.javaClass.declaredFields.first { it.name == "mViews" }
            field.isAccessible = true
            val raw = field.get(manager)
            val views = when (raw) {
                is List<*> -> raw.filterIsInstance<View>()
                is Array<*> -> raw.filterIsInstance<View>()
                else -> emptyList()
            }
            views.forEach { add(it) }
        }
        runCatching {
            val popup = Class.forName("org.robolectric.shadows.ShadowPopupWindow")
                .getMethod("getLatestPopupWindow").invoke(null) as? android.widget.PopupWindow
            add(popup?.contentView)
        }
        runCatching {
            val dialog = Class.forName("org.robolectric.shadows.ShadowDialog")
                .getMethod("getLatestDialog").invoke(null) as? android.app.Dialog
            add(dialog?.window?.decorView)
        }
        val all = mutableListOf<Any>()
        roots.mapNotNull { findComposeView(it) }.distinct().forEach { android ->
            val owner = android.javaClass.methods.first { it.name == "getSemanticsOwner" && it.parameterCount == 0 }.invoke(android)
            val root = owner.javaClass.methods.first { it.name == "getUnmergedRootSemanticsNode" && it.parameterCount == 0 }.invoke(owner)
            fun walk(node: Any) {
                all += node
                val children = node.javaClass.methods.first { it.name == "getChildren" && it.parameterCount == 0 }.invoke(node) as List<*>
                children.filterNotNull().forEach { child -> walk(child) }
            }
            walk(root)
        }
        return all
    }

    private fun textOf(node: Any): String? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        val text = config.getOrNull(SemanticsProperties.Text)
        val editable = config.getOrNull(SemanticsProperties.EditableText)
        return listOfNotNull(text?.joinToString { it.text }, editable?.text).joinToString(" ").ifBlank { null }
    }

    private fun boundsWidth(node: Any): Float {
        val bounds = node.javaClass.getMethod("getBoundsInRoot").invoke(node)
        return bounds.javaClass.getMethod("getWidth").invoke(bounds) as Float
    }

    private fun boundsHeight(node: Any): Float {
        val bounds = node.javaClass.getMethod("getBoundsInRoot").invoke(node)
        return bounds.javaClass.getMethod("getHeight").invoke(bounds) as Float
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

    class HostActivity : AppCompatActivity()
}
