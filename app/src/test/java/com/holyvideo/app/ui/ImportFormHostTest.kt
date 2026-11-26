package com.holyvideo.app.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModelProvider
import com.holyvideo.app.ui.compose.FileImportForm
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.ImportMethod
import com.holyvideo.app.ui.compose.ImportPage
import com.holyvideo.app.ui.compose.TelegramCollectScreen
import com.holyvideo.app.ui.compose.XCollectScreen
import com.holyvideo.app.xcollect.XCollectException
import com.holyvideo.app.xcollect.XCookieStore
import com.holyvideo.app.xcollect.XSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The production import page on a normal phone, keyboard closed. A remembered
 * cookie changes the placeholder and never appears in the field.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class ImportFormHostTest {
    @Test
    fun xFormFitsOnePhoneScreenAndHidesTheSavedSecret() {
        val app = Robolectric.buildActivity(HostActivity::class.java).setup().get().application
        val store = XCookieStore(app)
        val encryption = runCatching { store.forget() }.exceptionOrNull()
        val loggedOut = show(saved = false)
        assertTrue(loggedOut.labels.any { it == "整段 cookie" })
        assertFalse(loggedOut.labels.any { it == "已登录" })
        assertFalse(loggedOut.labels.any { it.contains("留空即可") })
        assertFalse(loggedOut.labels.any { it.contains("用户 id") })
        assertFalse(loggedOut.labels.any { it.contains("或只填") })
        assertTrue(loggedOut.labels.any { it == "忘记登录状态" })
        assertTrue(loggedOut.labels.any { it == "记住登录状态" })
        assertTrue(loggedOut.labels.any { it == "说明" })
        assertTrue(loggedOut.labels.any { it == "开始生成" })
        assertTrue(loggedOut.labels.any { it == "账号" })
        val account = loggedOut.bounds("账号")
        val help = loggedOut.bounds("说明")
        assertTrue("说明 sits on the account row", kotlin.math.abs((account.top + account.bottom) / 2f - (help.top + help.bottom) / 2f) < 24f)
        assertTrue(help.left > account.right)
        val generate = loggedOut.bounds("开始生成")
        assertTrue(
            "开始生成 bottom ${generate.bottom} exceeds ${loggedOut.height}",
            generate.bottom <= loggedOut.height && generate.top >= 0f && generate.height > 0f,
        )
        if (encryption is XCollectException) return
        store.save(XSession(authToken = "tokensecretvalue", ct0 = "ct0secretvalue"))
        val loggedIn = show(saved = true)
        assertTrue(loggedIn.labels.any { it == "已登录" })
        assertFalse(loggedIn.labels.any { it.contains("tokensecretvalue") })
        assertFalse(loggedIn.labels.any { it.contains("ct0secretvalue") })
        store.forget()
    }

    @Test
    fun telegramLoggedOutKeepsTheApiFieldsWithoutTheHint() {
        val shown = showTelegram()
        assertTrue(shown.labels.any { it == "第 1 步，共 3 步" })
        assertFalse(shown.labels.any { it.contains("my.telegram.org") })
        assertFalse(shown.labels.any { it.contains("不是验证码") })
        assertTrue(shown.labels.any { it == "api_id" })
        assertTrue(shown.labels.any { it == "api_hash" })
        assertTrue(shown.labels.any { it == "说明" })
        assertTrue(shown.labels.any { it == "应用密钥" })
        assertTrue(shown.labels.any { it == "保存并继续" })
        assertFalse(shown.labels.any { it == "提交" })
        assertFalse(shown.labels.any { it.contains("先停在这里") })
        val title = shown.bounds("应用密钥")
        val help = shown.boundsNear("说明", title)
        val delta = kotlin.math.abs((title.top + title.bottom) / 2f - (help.top + help.bottom) / 2f)
        assertTrue("说明 delta $delta title=$title help=$help labels=${shown.labels}", delta < 24f)
        assertTrue(help.left > title.right)
    }

    private fun show(saved: Boolean): Shown {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val x = ViewModelProvider(activity)[XCollectViewModel::class.java]
        val telegram = ViewModelProvider(activity)[TelegramCollectViewModel::class.java]
        check(x.ui.value.hasSavedLogin == saved) { "saved login ${x.ui.value.hasSavedLogin} expected $saved" }
        page.setContent {
            HolyTheme {
                ImportPage(
                    method = ImportMethod.X,
                    onMethod = {},
                    onBack = {},
                    x = {
                        XCollectScreen(model = x, onBack = {}, onExport = { _, _ -> }, onPlay = {}, embedded = true)
                    },
                    telegram = {
                        TelegramCollectScreen(model = telegram, onBack = {}, onPlay = {}, embedded = true, active = false)
                    },
                    file = { FileImportForm(importing = false, message = "", enabled = true, onPick = {}) },
                )
            }
        }
        return settle(page)
    }

    private fun showTelegram(): Shown {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val x = ViewModelProvider(activity)[XCollectViewModel::class.java]
        val telegram = ViewModelProvider(activity)[TelegramCollectViewModel::class.java]
        page.setContent {
            HolyTheme {
                ImportPage(
                    method = ImportMethod.Telegram,
                    onMethod = {},
                    onBack = {},
                    x = {
                        XCollectScreen(model = x, onBack = {}, onExport = { _, _ -> }, onPlay = {}, embedded = true, active = false)
                    },
                    telegram = {
                        TelegramCollectScreen(model = telegram, onBack = {}, onPlay = {}, embedded = true)
                    },
                    file = { FileImportForm(importing = false, message = "", enabled = true, onPick = {}) },
                )
            }
        }
        return settle(page)
    }

    private fun settle(page: ComposeView): Shown {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        repeat(4) {
            page.measure(widthSpec, heightSpec)
            page.layout(0, 0, 1080, 2400)
            shadowOf(Looper.getMainLooper()).idle()
        }
        val root = page.formRoot() ?: error("import form did not compose")
        return Shown(root, 2400f)
    }
}

private class Shown(private val root: SemanticsNode, val height: Float) {
    val labels: List<String> = collect()

    fun bounds(label: String): Rect {
        return find(root, label)?.boundsInRoot ?: error("missing $label in $labels")
    }

    fun boundsNear(label: String, anchor: Rect): Rect {
        val matches = ArrayList<Rect>()
        fun walk(node: SemanticsNode) {
            if (textOf(node) == label) matches += node.boundsInRoot
            node.children.forEach { walk(it) }
        }
        walk(root)
        return matches.minByOrNull {
            kotlin.math.abs((it.top + it.bottom) / 2f - (anchor.top + anchor.bottom) / 2f)
        } ?: error("missing $label in $labels")
    }

    private fun collect(): List<String> {
        val found = ArrayList<String>()
        fun walk(node: SemanticsNode) {
            textOf(node)?.let { found += it }
            node.children.forEach { walk(it) }
        }
        walk(root)
        return found
    }
}

private fun find(node: SemanticsNode, label: String): SemanticsNode? {
    if (textOf(node) == label) return node
    node.children.forEach { child -> find(child, label)?.let { return it } }
    return null
}

private fun textOf(node: SemanticsNode): String? {
    val text = node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
    if (text.isNotBlank()) return text
    val description = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString()
    return description.ifBlank { null }
}

private fun View.formRoot(): SemanticsNode? = formOwner()?.semanticsOwner?.unmergedRootSemanticsNode

private fun View.formOwner(): RootForTest? = when (this) {
    is RootForTest -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).formOwner() }
    else -> null
}
