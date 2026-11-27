package com.holyvideo.app.ui

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.telegram.TelegramAuthGuide
import com.holyvideo.app.telegram.TelegramChannelList
import com.holyvideo.app.telegram.TelegramChatChoice
import com.holyvideo.app.telegram.TelegramPhase
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.TelegramCollectForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class TelegramLoginFlowHostTest {
    @Test
    fun unknownStateShowsNoSubmitAndBusyDisablesThePhoneButton() {
        val unknown = labels(TelegramCollectUi(guide = TelegramAuthGuide.unknown(7), phase = TelegramPhase.Unsupported))
        assertTrue(unknown.any { it.contains("不认识的授权状态 7") })
        assertTrue(unknown.any { it == "回到手机号" })
        assertFalse(unknown.any { it == "提交" || it == "提交验证码" || it == "保存并继续" })
        assertFalse(unknown.any { it.contains("先停在这里") })

        val busy = labels(TelegramCollectUi(guide = TelegramAuthGuide.phone(), phase = TelegramPhase.NeedPhone, busy = true, hasApi = true))
        assertTrue(busy.any { it == "发送验证码" })
        assertFalse(busy.any { it.contains("应用密钥已保存") })
        assertTrue(busy.any { it == "第2步/共3步" })
        assertFalse(busy.any { it == "api_id" })
    }

    @Test
    fun premiumAndQrStayOnAnExplainedExit() {
        val premium = TelegramAuthGuide.fromAuthorization(
            org.drinkless.tdlib.TdApi.AuthorizationStateWaitPremiumPurchase("sku", 7, "help@telegram.org", "s"),
        )
        val labels = labels(TelegramCollectUi(guide = premium, phase = premium.phase, hasApi = true))
        assertTrue(labels.any { it.contains("不能代付") })
        assertTrue(labels.any { it == "回到手机号" })
        assertFalse(labels.any { it == "提交" })
        assertTrue(labels.any { it == "退出登录" })
        assertTrue(labels.any { it == "清除密钥" })
    }

    @Test
    fun listingJoinedChannelsShowsFeedbackAndLeavingDoesNotSurfaceTheScopeError() {
        var taps = 0
        var leaves = 0
        val guide = TelegramAuthGuide.ready()
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                TelegramCollectForm(
                    state = TelegramCollectUi(
                        guide = guide,
                        phase = guide.phase,
                        hasApi = true,
                        listingChannels = true,
                        status = TelegramChannelList.LISTING,
                    ),
                    onSaveApi = { _, _ -> },
                    onSubmit = {},
                    onResend = {},
                    onRecovery = {},
                    onRetry = {},
                    onRestart = {},
                    onLogout = {},
                    onForget = {},
                    onRead = {},
                    onCancel = {},
                    onListChannels = { taps += 1 },
                    onDismissChannels = {},
                    onLeaveChannels = { leaves += 1 },
                    onConfirmJoin = {},
                    onConsumeJoin = {},
                    onPlay = {},
                    embedded = false,
                    active = false,
                    onBack = {},
                )
            }
        }
        settle(page)
        val labels = collect(page.formRoot() ?: error("listing form did not compose"))
        assertTrue(labels.any { it == "选择频道" })
        assertTrue(labels.any { it == TelegramChannelList.LISTING })
        assertFalse(labels.any { it.contains("rememberCoroutineScope") || it.contains("left the composition") })
        click(page, "选择频道")
        assertEquals(1, taps)
        activity.setContentView(View(activity))
        pump()
        assertEquals(1, leaves)
    }

    @Test
    fun listedChannelsOpenTheChooser() {
        val guide = TelegramAuthGuide.ready()
        val reads = ArrayList<String>()
        val page = show(
            TelegramCollectUi(
                guide = guide,
                phase = guide.phase,
                hasApi = true,
                channels = listOf(TelegramChatChoice(7, "红果演示", "HuStleBunny28")),
                status = "已列出 1 个频道。",
            ),
            ThemeChoice.Light,
            onRead = { reads += it },
        )
        val dialog = Class.forName("org.robolectric.shadows.ShadowDialog")
            .getMethod("getLatestDialog")
            .invoke(null) as? android.app.Dialog
        assertTrue(dialog?.isShowing != true)
        val root = page.formRoot() ?: error("channel popup did not compose")
        val labels = collect(root)
        assertTrue(labels.joinToString(" | "), labels.any { it == "已加入1个频道" })
        assertFalse(labels.any { it == "已列出 1 个频道。" })
        assertTrue(labels.joinToString(" | "), labels.any { it == "红果演示" })
        assertFalse(labels.any { it.contains("rememberCoroutineScope") || it.contains("left the composition") })
        click(page, "红果演示")
        assertEquals(listOf("@HuStleBunny28"), reads)
    }

    @Test
    fun progressGapMatchesTheGapAboveTheStepButton() {
        val ready = TelegramAuthGuide.ready()
        val channel = show(
            TelegramCollectUi(guide = ready, phase = ready.phase, hasApi = true),
            ThemeChoice.Light,
        )
        assertSameStepGap(channel.formRoot() ?: error("channel step did not compose"))

        val credentials = TelegramAuthGuide.credentials()
        val keys = show(
            TelegramCollectUi(guide = credentials, phase = credentials.phase),
            ThemeChoice.Light,
        )
        assertSameStepGap(keys.formRoot() ?: error("credentials step did not compose"))
    }

    @Test
    fun lightAndDarkCredentialsKeepTheSameStepCopy() {
        listOf(ThemeChoice.Light, ThemeChoice.Dark).forEach { choice ->
            val page = show(TelegramCollectUi(), choice)
            val root = page.formRoot() ?: error("$choice form did not compose")
            val labels = collect(root)
            assertTrue(labels.any { it == "应用密钥" })
            assertTrue(labels.any { it == "第1步/共3步" })
            assertFalse(labels.any { it.contains("my.telegram.org") })
            assertTrue(labels.any { it == "保存并继续" })
            assertFalse(labels.any { it == "提交" })
        }
    }

    private fun assertSameStepGap(root: SemanticsNode) {
        val progress = tagged(root, "telegram-step-progress") ?: error("missing progress")
        val card = tagged(root, "telegram-step-card") ?: error("missing card")
        val button = tagged(root, "telegram-step-button") ?: error("missing button")
        val above = card.boundsInRoot.top - progress.boundsInRoot.bottom
        val below = button.boundsInRoot.top - card.boundsInRoot.bottom
        assertEquals(above, below, 2f)
        assertTrue("progress-to-card $above px", above > 24f)
    }

    private fun tagged(node: SemanticsNode, tag: String): SemanticsNode? {
        if (node.config.getOrNull(SemanticsProperties.TestTag) == tag) return node
        node.children.forEach { child -> tagged(child, tag)?.let { return it } }
        return null
    }

    private fun labels(state: TelegramCollectUi): List<String> {
        val page = show(state, ThemeChoice.Light)
        val root = page.formRoot() ?: error("telegram form did not compose")
        return collect(root)
    }

    private fun show(
        state: TelegramCollectUi,
        choice: ThemeChoice,
        onRead: (String) -> Unit = {},
    ): ComposeView {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = choice)) {
                TelegramCollectForm(
                    state = state,
                    onSaveApi = { _, _ -> },
                    onSubmit = {},
                    onResend = {},
                    onRecovery = {},
                    onRetry = {},
                    onRestart = {},
                    onLogout = {},
                    onForget = {},
                    onRead = onRead,
                    onCancel = {},
                    onListChannels = {},
                    onDismissChannels = {},
                    onLeaveChannels = {},
                    onConfirmJoin = {},
                    onConsumeJoin = {},
                    onPlay = {},
                    embedded = false,
                    active = false,
                    onBack = {},
                )
            }
        }
        settle(page)
        return page
    }

    private fun settle(page: View) {
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        repeat(4) {
            page.measure(width, height)
            page.layout(0, 0, 1080, 2400)
            composeView(page)?.javaClass?.methods?.firstOrNull {
                it.name == "measureAndLayoutForTest" && it.parameterCount == 0
            }?.invoke(composeView(page))
            pump()
        }
    }

    /** A few queued frames, then stop. An endless progress frame must not keep the looper running. */
    private fun composeView(view: View): View? {
        if (view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                composeView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun pump(times: Int = 8) {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(times) {
            if (looper.isIdle) return
            looper.runOneTask()
        }
    }

    private fun click(host: View, label: String) {
        val root = host.formRoot() ?: error("no compose root")
        val node = clickable(root, label) ?: error("missing $label")
        node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: error("$label has no click")
        pump()
    }

    private fun clickable(node: SemanticsNode, label: String): SemanticsNode? {
        val text = node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
        if (text == label && node.config.getOrNull(SemanticsActions.OnClick) != null) return node
        node.children.forEach { child ->
            clickable(child, label)?.let { return it }
        }
        if (text == label) {
            var cursor: SemanticsNode? = node
            while (cursor != null) {
                if (cursor.config.getOrNull(SemanticsActions.OnClick) != null) return cursor
                cursor = cursor.parent
            }
        }
        return null
    }

    private fun collect(node: SemanticsNode): List<String> {
        val found = ArrayList<String>()
        fun walk(current: SemanticsNode) {
            val text = current.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
            if (text.isNotBlank()) found += text
            current.children.forEach { walk(it) }
        }
        walk(node)
        return found
    }
}

private fun View.formRoot(): SemanticsNode? = formOwner()?.semanticsOwner?.unmergedRootSemanticsNode

private fun View.formOwner(): RootForTest? = when (this) {
    is RootForTest -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).formOwner() }
    else -> null
}
