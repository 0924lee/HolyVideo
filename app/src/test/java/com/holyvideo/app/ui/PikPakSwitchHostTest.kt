package com.holyvideo.app.ui

import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModelProvider
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.ImportMethod
import com.holyvideo.app.ui.compose.ImportPage
import com.holyvideo.app.ui.compose.PikPakCollectScreen
import org.junit.Assert.assertEquals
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
    fun switchingToPikPakGrowsTheFormInsteadOfShowingItAtFullHeight() {
        val method = mutableStateOf(ImportMethod.X)
        val page = page(method)
        settle(page)
        method.value = ImportMethod.PikPak
        frames(page, 32)
        val early = formHeight(page)
        settle(page)
        val full = formHeight(page)
        val labels = dump(page)
        assertTrue("early height $early, settled $full\n$labels", early > 0f && early < full * 0.75f)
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

    private fun frames(page: View, millis: Long) {
        ShadowChoreographer.setPaused(false)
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

    private fun formHeight(page: View): Float {
        val node = tagged(page.switchRoot() ?: error("import page did not compose"), "pikpak-form")
            ?: error("missing pikpak form")
        return node.boundsInRoot.height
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
            if (text.isNotBlank() || editable.isNotBlank() || tag.isNotBlank()) {
                found += "text=$text edit=$editable tag=$tag h=${current.boundsInRoot.height}"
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
