package com.holyvideo.app.ui

import android.animation.ValueAnimator
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModelProvider
import com.holyvideo.app.pikpak.PikPakFolder
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.ImportMethod
import com.holyvideo.app.ui.compose.ImportPage
import com.holyvideo.app.ui.compose.PikPakCollectForm
import com.holyvideo.app.ui.compose.PikPakCollectScreen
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
import org.robolectric.shadows.ShadowChoreographer
import java.util.concurrent.TimeUnit

/**
 * Host checks for the PikPak form inside the import page. These are not phone screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class PikPakSwitchHostTest {
    @Test
    fun switchingToLoggedInPikPakDoesNotCollapseTheStage() {
        val method = mutableStateOf(ImportMethod.Telegram)
        val page = loggedInPage(method)
        settle(page)
        val before = stageHeight(page)
        method.value = ImportMethod.PikPak
        frames(page, 16)
        val early = stageHeight(page)
        frames(page, 80)
        val mid = stageHeight(page)
        settle(page)
        val after = stageHeight(page)
        val message = "before=$before early=$early mid=$mid after=$after"
        assertTrue(message, before > 40f && after > 40f && early > 24f && mid > 24f)
        assertTrue(message, between(early, before, after) && between(mid, before, after))
        if (kotlin.math.abs(after - before) > 48f) {
            assertTrue(message, kotlin.math.abs(mid - after) <= kotlin.math.abs(early - after) + 12f)
            assertTrue(message, kotlin.math.abs(early - before) + 12f < kotlin.math.abs(after - before))
        }
    }

    @Test
    fun shortFolderListDoesNotScrollAndLongListKeepsSixRows() {
        val density = 3f
        val three = folderList(3)
        assertFalse(three.scrolls)
        assertEquals(3 * 64f * density, three.height, 4f)
        val eight = folderList(8)
        assertTrue(eight.scrolls)
        assertEquals(6 * 64f * density, eight.height, 4f)
        assertTrue(eight.labels.contains("列表可以上下滑动"))
        assertFalse(three.labels.contains("列表可以上下滑动"))
    }

    @Test
    fun switchingAwayKeepsTheTypedAccount() {
        val method = mutableStateOf(ImportMethod.PikPak)
        val page = page(method)
        settle(page)
        val fields = editables(page)
        assertTrue("login fields\n${dump(page)}", fields.isNotEmpty())
        fields[0].config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString("kept-account"))
        if (fields.size > 1) {
            fields[1].config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString("kept-secret"))
        }
        frames(page, 32)
        method.value = ImportMethod.X
        settle(page)
        method.value = ImportMethod.PikPak
        settle(page)
        val again = editables(page)
        assertEquals("kept-account", again.first().config.getOrNull(SemanticsProperties.EditableText)?.text)
        if (fields.size > 1) {
            val masked = again.getOrNull(1)?.config?.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
            assertEquals("kept-secret".length, masked.length)
        }
        val shown = dump(page)
        assertTrue(shown, shown.contains("登录"))
        assertTrue(shown, !shown.contains("正在登录"))
    }

    private fun between(value: Float, start: Float, end: Float): Boolean {
        val low = kotlin.math.min(start, end) - 16f
        val high = kotlin.math.max(start, end) + 16f
        return value in low..high
    }

    private fun loggedInPage(method: androidx.compose.runtime.MutableState<ImportMethod>): ComposeView {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        armMotionClock(activity)
        val page = ComposeView(activity)
        activity.setContentView(page)
        val state = PikPakCollectUi(
            loggedIn = true,
            account = "账号",
            path = listOf(PikPakFolder("root", "当前位置")),
            folders = List(4) { index -> PikPakFolder("id-$index", "文件夹${index + 1}") },
        )
        page.setContent {
            var current by remember { method }
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                ImportPage(
                    method = current,
                    onMethod = { current = it },
                    onBack = {},
                    x = {},
                    telegram = {
                        Column(Modifier.fillMaxWidth().height(120.dp)) {}
                    },
                    pikpak = {
                        PikPakCollectForm(
                            state = state,
                            onLogin = { _, _, _ -> },
                            onLogout = {},
                            onForget = {},
                            onOpen = {},
                            onUp = {},
                            onImport = {},
                            onCancel = {},
                            onRetry = {},
                            onPlay = {},
                        )
                    },
                    file = {},
                )
            }
        }
        return page
    }

    private fun stageHeight(page: View): Float {
        val node = tagged(page.switchRoot() ?: error("import page did not compose"), "import-method-stage")
            ?: error("missing import stage\n${dump(page)}")
        return node.boundsInRoot.height
    }

    private data class FolderList(val height: Float, val scrolls: Boolean, val labels: String)

    private fun folderList(count: Int): FolderList {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        ShadowChoreographer.setPaused(false)
        val page = ComposeView(activity)
        activity.setContentView(page)
        val state = PikPakCollectUi(
            loggedIn = true,
            account = "账号",
            folders = List(count) { index -> PikPakFolder("id-$index", "文件夹${index + 1}") },
        )
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                PikPakCollectForm(
                    state = state,
                    onLogin = { _, _, _ -> },
                    onLogout = {},
                    onForget = {},
                    onOpen = {},
                    onUp = {},
                    onImport = {},
                    onCancel = {},
                    onRetry = {},
                    onPlay = {},
                )
            }
        }
        settle(page)
        val root = page.switchRoot() ?: error("folder list did not compose")
        val node = tagged(root, "pikpak-folder-list") ?: error("missing folder list")
        val scrolls = node.config.getOrNull(SemanticsActions.ScrollBy) != null ||
            generateSequence(node) { it.parent }.any { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
        val labels = texts(root)
        return FolderList(node.boundsInRoot.height, scrolls, labels)
    }

    private fun page(method: androidx.compose.runtime.MutableState<ImportMethod>): ComposeView {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        ShadowChoreographer.setPaused(false)
        val model = ViewModelProvider(activity)[PikPakCollectViewModel::class.java]
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            var current by remember { method }
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                ImportPage(
                    method = current,
                    onMethod = { current = it },
                    onBack = {},
                    x = {},
                    telegram = {},
                    pikpak = {
                        PikPakCollectScreen(
                            model = model,
                            onPlay = {},
                            embedded = true,
                            active = current == ImportMethod.PikPak,
                        )
                    },
                    file = {},
                )
            }
        }
        return page
    }

    private fun settle(page: View) {
        repeat(8) { frames(page, 80) }
    }

    @After
    fun resetMotionClock() {
        ShadowChoreographer.setPaused(true)
    }

    private fun armMotionClock(activity: android.content.Context) {
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
            .invoke(null, 1f)
        ValueAnimator.setFrameDelay(10)
        ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        ShadowChoreographer.setPaused(true)
    }

    private fun frames(page: View, millis: Long) {
        ShadowChoreographer.setPaused(true)
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)
        page.measure(width, height)
        page.layout(0, 0, 1080, 2400)
        page.composeChild()?.javaClass?.methods?.firstOrNull {
            it.name == "measureAndLayoutForTest" && it.parameterCount == 0
        }?.invoke(page.composeChild())
    }

    private fun View.composeChild(): View? {
        if (javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return this
        if (this is ViewGroup) {
            for (index in 0 until childCount) {
                getChildAt(index).composeChild()?.let { return it }
            }
        }
        return null
    }

    private fun editables(page: View): List<SemanticsNode> {
        val root = page.switchRoot() ?: error("import page did not compose")
        val found = ArrayList<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            if (node.config.getOrNull(SemanticsActions.SetText) != null) found += node
            node.children.forEach { walk(it) }
        }
        walk(root)
        return found
    }

    private fun dump(page: View): String {
        val root = page.switchRoot() ?: return "no-root"
        return texts(root)
    }

    private fun texts(node: SemanticsNode): String {
        val found = ArrayList<String>()
        fun walk(current: SemanticsNode) {
            val text = current.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
            val editable = current.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
            val tag = current.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
            val described = current.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString()
            if (text.isNotBlank() || editable.isNotBlank() || tag.isNotBlank() || described.isNotBlank()) {
                found += "text=$text edit=$editable tag=$tag desc=$described h=${current.boundsInRoot.height}"
            }
            current.children.forEach { walk(it) }
        }
        walk(node)
        return found.joinToString("\n")
    }

    private fun tagged(node: SemanticsNode, tag: String): SemanticsNode? {
        if (node.config.getOrNull(SemanticsProperties.TestTag) == tag) return node
        node.children.forEach { child -> tagged(child, tag)?.let { return it } }
        return null
    }
}

private fun View.switchRoot(): SemanticsNode? = switchOwner()?.semanticsOwner?.unmergedRootSemanticsNode

private fun View.switchOwner(): RootForTest? = when (this) {
    is RootForTest -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).switchOwner() }
    else -> null
}
