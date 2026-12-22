package com.holyvideo.app.leepark

import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.hentaipark.hentai_park.ParkRootBar
import com.hentaipark.hentai_park.LocalRemoteTranslator
import com.hentaipark.hentai_park.RemoteTextContent
import com.hentaipark.hentai_park.TranslationPage
import com.holyvideo.app.leepark.miuix3.MaterialTheme
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.ui.HostActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue15HostTest {
    @Before
    fun resetChoreographer() {
        ShadowChoreographer.setPaused(false)
    }

    private fun activity(): HostActivity =
        Robolectric.buildActivity(HostActivity::class.java).setup().get()

    private fun layout(view: View, width: Int = 1080, height: Int = 2400, idleMs: Long = 16) {
        val ws = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val hs = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        repeat(3) {
            view.measure(ws, hs)
            view.layout(0, 0, width, height)
            shadowOf(Looper.getMainLooper()).idleFor(idleMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun pump(page: ComposeView) {
        layout(page)
        shadowOf(Looper.getMainLooper()).idle()
        layout(page)
    }

    private fun nodes(view: View): List<SemanticsNode> {
        val root = view.rootOwner()?.semanticsOwner?.unmergedRootSemanticsNode ?: return emptyList()
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            out.add(n)
            n.children.forEach { walk(it) }
        }
        walk(root)
        return out
    }

    private fun View.rootOwner(): RootForTest? = when (this) {
        is RootForTest -> this
        is android.view.ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
        else -> null
    }

    private fun textOf(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }

    private fun clickLabel(view: View, label: String) {
        val node = nodes(view).firstOrNull { textOf(it) == label } ?: error("missing $label")
        var cursor: SemanticsNode? = node
        while (cursor != null) {
            val action = cursor.config.getOrNull(SemanticsActions.OnClick)
            if (action != null) {
                action.action?.invoke()
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
            cursor = cursor.parent
        }
        error("no click action for $label")
    }

    @Test
    fun hostRootBarShowsFourEntriesAndSwitchesSelection() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val selected = mutableIntStateOf(0)
        var clicks = 0
        page.setContent {
            HostMaterialTheme {
                ParkRootBar(
                    selected = selected.value,
                    tr = { it },
                    select = { selected.value = it; clicks++ },
                    badges = listOf(0, 3, 0, 0),
                    backdrop = null,
                )
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected four tab labels in $texts", listOf("发现", "收藏", "下载", "我的").all { it in texts })
        assertTrue("expected badge count", "3" in texts)
        clickLabel(page, "下载")
        assertEquals(2, selected.value)
        assertEquals(1, clicks)
    }

    @Test
    fun hostAppearanceSnapshotIsReadAndUpdatesLive() {
        val activity = activity()
        val file = File(activity.filesDir, "leepark_theme")
        file.writeText(
            """{"theme":"dark","monet":false,"blur":true,"glass":true,"floatingBar":false,"customBackground":false,"backgroundOpacity":100,"accent":-14811137}""",
        )
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostMaterialTheme {
                val appearance = LocalParkAppearance.current
                Column {
                    Text("theme=${appearance.theme}")
                    Text("floating=${appearance.floatingBar}")
                    Text("blur=${appearance.blur},glass=${appearance.glass}")
                    ParkRootBar(
                        selected = 0,
                        tr = { it },
                        select = {},
                        badges = emptyList(),
                        backdrop = null,
                    )
                }
            }
        }
        pump(page)
        var texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected dark snapshot in $texts", "theme=dark" in texts)
        assertTrue("expected docked floatingBar=false in $texts", "floating=false" in texts)
        assertTrue("expected glass/blur in $texts", "blur=true,glass=true" in texts)

        // 宿主修改设置写入同名快照，LeePark 进程无需重启即可跟随。
        file.writeText(
            """{"theme":"light","monet":false,"blur":false,"glass":false,"floatingBar":true,"customBackground":false,"backgroundOpacity":70,"accent":-14811137}""",
        )
        shadowOf(Looper.getMainLooper()).idleFor(900, TimeUnit.MILLISECONDS)
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        pump(page)
        texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected refreshed light snapshot in $texts", "theme=light" in texts)
        assertTrue("expected refreshed floatingBar=true in $texts", "floating=true" in texts)
        assertTrue("expected refreshed blur/glass off in $texts", "blur=false,glass=false" in texts)
    }

    @Test
    fun autoTranslationSwitchShowsTranslationAndRestoresOriginal() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val active = mutableStateOf(false)
        var calls = 0
        val translator: suspend (android.content.Context, String, String) -> String = { _, original, target ->
            calls++
            if (target == "zh-CN") "译文:$original" else original
        }
        page.setContent {
            HostMaterialTheme {
                TranslationPage("detail") {
                    CompositionLocalProvider(LocalRemoteTranslator provides translator) {
                        RemoteTextContent(
                            original = "Hello world",
                            active = active.value,
                            target = "zh-CN",
                            tr = { it },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
        pump(page)
        var texts = nodes(page).mapNotNull(::textOf)
        assertTrue("auto off should keep original in $texts", "Hello world" in texts)
        assertEquals(0, calls)

        active.value = true
        pump(page)
        texts = nodes(page).mapNotNull(::textOf)
        assertTrue("auto on should show translation in $texts", "译文:Hello world" in texts)
        assertEquals(1, calls)

        active.value = false
        pump(page)
        texts = nodes(page).mapNotNull(::textOf)
        assertTrue("auto off should restore original in $texts", "Hello world" in texts)
    }

    @Test
    fun autoTranslationRetriesOnceAfterTransientFailure() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var calls = 0
        val translator: suspend (android.content.Context, String, String) -> String = { _, original, _ ->
            calls++
            if (calls == 1) throw java.io.IOException("temporary offline")
            "恢复:$original"
        }
        page.setContent {
            HostMaterialTheme {
                TranslationPage("detail-retry") {
                    CompositionLocalProvider(LocalRemoteTranslator provides translator) {
                        RemoteTextContent(
                            original = "Title",
                            active = true,
                            target = "zh-CN",
                            tr = { it },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(1_000, TimeUnit.MILLISECONDS)
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected retry result in $texts (calls=$calls)", "恢复:Title" in texts)
        assertEquals(2, calls)
    }
}
