package com.holyvideo.app.leepark

import android.app.Dialog
import android.os.Looper
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hentaipark.hentai_park.LocalRootContentBottomInset
import com.hentaipark.hentai_park.ParkRootBar
import com.hentaipark.hentai_park.RootGlassHeader
import com.hentaipark.hentai_park.RootNavigation
import com.hentaipark.hentai_park.SettingsGroup
import com.hentaipark.hentai_park.SettingsSwitch
import com.holyvideo.app.leepark.miuix3.AlertDialog
import com.holyvideo.app.leepark.miuix3.Button
import com.holyvideo.app.leepark.miuix3.ButtonDefaults
import com.holyvideo.app.leepark.miuix3.CardDefaults
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.MaterialTheme
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.leepark.miuix3.TextButton
import com.holyvideo.app.ui.HostActivity
import com.holyvideo.app.ui.compose.GroupedSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import top.yukonga.miuix.kmp.basic.ButtonDefaults as HostButtonDefaults
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue16HostTest {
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

    private fun latestDialog(): Dialog? = try {
        val list = Class.forName("org.robolectric.shadows.ShadowDialog")
            .getMethod("getShownDialogs").invoke(null) as? List<*>
        list?.filterIsInstance<Dialog>()?.lastOrNull { it.isShowing }
    } catch (_: Throwable) {
        null
    }

    @Test
    fun rootCardsButtonsAndDividersFollowHostPaletteInDarkAndLight() {
        val activity = activity()
        val file = File(activity.filesDir, "leepark_theme")
        file.writeText(
            """{"theme":"dark","monet":false,"blur":false,"glass":false,"floatingBar":true,"customBackground":false,"backgroundOpacity":100,"accent":-14811137}""",
        )
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostMaterialTheme {
                val host = MiuixTheme.colorScheme
                val card = CardDefaults.cardColors()
                val button = ButtonDefaults.buttonColors()
                val tonal = ButtonDefaults.filledTonalButtonColors()
                Column {
                    Text("card=${card.containerColor == GroupedSurface.card(host) && card.contentColor == host.onSurfaceContainer}")
                    Text("button=${button.containerColor == host.primary && button.contentColor == host.onPrimary}")
                    Text("tonal=${tonal.containerColor == host.secondaryVariant && tonal.contentColor == host.onSecondaryVariant}")
                    Text("divider=${MaterialTheme.colorScheme.outlineVariant == host.dividerLine}")
                    Text("margin=${ButtonDefaults.ContentPadding == HostButtonDefaults.InsideMargin}")
                }
            }
        }
        pump(page)
        var texts = nodes(page).mapNotNull(::textOf)
        listOf("card=true", "button=true", "tonal=true", "divider=true", "margin=true").forEach {
            assertTrue("dark $it missing in $texts", it in texts)
        }

        file.writeText(
            """{"theme":"light","monet":false,"blur":false,"glass":false,"floatingBar":true,"customBackground":false,"backgroundOpacity":100,"accent":-14811137}""",
        )
        shadowOf(Looper.getMainLooper()).idleFor(900, TimeUnit.MILLISECONDS)
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        pump(page)
        texts = nodes(page).mapNotNull(::textOf)
        listOf("card=true", "button=true", "tonal=true", "divider=true", "margin=true").forEach {
            assertTrue("light $it missing in $texts", it in texts)
        }
    }

    @Test
    fun parkThemeLeavesSystemBarColorsToWindowAndWash() {
        val activity = activity()
        activity.window.statusBarColor = 0xFFFF0000.toInt()
        activity.window.navigationBarColor = 0xFF00FF00.toInt()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HostMaterialTheme { Text("系统栏不改底色") }
        }
        pump(page)
        assertEquals(0xFFFF0000.toInt(), activity.window.statusBarColor)
        assertEquals(0xFF00FF00.toInt(), activity.window.navigationBarColor)
    }

    @Test
    fun parkRootBarLiquidGlassPathKeepsFourTabsAndSelection() {
        val activity = activity()
        File(activity.filesDir, "leepark_theme").writeText(
            """{"theme":"dark","monet":false,"blur":false,"glass":true,"floatingBar":true,"customBackground":false,"backgroundOpacity":100,"accent":-14811137}""",
        )
        val page = ComposeView(activity)
        activity.setContentView(page)
        val selected = mutableIntStateOf(0)
        page.setContent {
            HostMaterialTheme {
                val backdrop = rememberLayerBackdrop()
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color(0xFF152033)))
                    ParkRootBar(
                        selected = selected.value,
                        tr = { it },
                        select = { selected.value = it },
                        badges = listOf(0, 4, 0, 0),
                        backdrop = backdrop,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected liquid bar labels in $texts", listOf("发现", "收藏", "下载", "我的").all { it in texts })
        assertTrue("expected badge in $texts", "4" in texts)
        clickLabel(page, "下载")
        pump(page)
        assertEquals(2, selected.value)
    }

    @Test
    fun rootNavigationDrawsContentUnderBarAndProvidesBottomInset() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val selected = mutableIntStateOf(0)
        var contentBounds: Rect? = null
        page.setContent {
            HostMaterialTheme {
                RootNavigation(
                    selected = selected.value,
                    tr = { it },
                    select = { selected.value = it },
                    badges = listOf(0, 2, 0, 0),
                ) {
                    Box(
                        Modifier.fillMaxSize().onGloballyPositioned { contentBounds = it.boundsInRoot() },
                    )
                    Text("根页留白=${LocalRootContentBottomInset.current.value}")
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected four root labels in $texts", listOf("发现", "收藏", "下载", "我的").all { it in texts })
        assertTrue("expected badge in $texts", "2" in texts)
        val insetLine = texts.firstOrNull { it.startsWith("根页留白=") } ?: error("missing inset in $texts")
        val inset = insetLine.substringAfter("=").toFloatOrNull() ?: error("bad inset $insetLine")
        assertTrue("expected positive bar inset, got $inset", inset > 0f)
        val bounds = contentBounds ?: error("content not laid out")
        assertTrue("content should run under the floating bar, bounds=$bounds", bounds.bottom >= 2398f && bounds.height >= 2398f)

        clickLabel(page, "我的")
        pump(page)
        assertEquals(3, selected.value)
    }

    @Test
    fun rootGlassHeaderShowsTitleActionAndReportsHeight() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val headerHeight = mutableStateOf(0.dp)
        page.setContent {
            HostMaterialTheme {
                val backdrop = rememberLayerBackdrop()
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                        Text("滚动卡片")
                    }
                    RootGlassHeader(
                        title = "我的",
                        actionLabel = "HolyVideo",
                        scrolled = false,
                        backdrop = backdrop,
                        modifier = Modifier.align(Alignment.TopCenter),
                        onHeight = { headerHeight.value = it },
                    )
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("title missing in $texts", "我的" in texts)
        assertTrue("action missing in $texts", "HolyVideo" in texts)
        assertTrue("legacy brand must not be shown: $texts", "HentaiPark" !in texts)
        assertTrue("content missing in $texts", "滚动卡片" in texts)
        assertTrue("expected header height, got ${headerHeight.value}", headerHeight.value > 0.dp)
    }

    @Test
    fun settingsGroupHostCardsAndButtonsKeepInteractionAndSwitch() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val checked = mutableStateOf(false)
        var clicks = 0
        page.setContent {
            HostMaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    SettingsGroup(title = "使用") {
                        SettingsSwitch("无痕模式", checked.value, true, "暂停记录历史") { checked.value = it }
                    }
                    Button(onClick = { clicks++ }) { Text("主按钮") }
                    TextButton(onClick = { clicks++ }) { Text("次按钮") }
                }
            }
        }
        pump(page)
        val texts = nodes(page).mapNotNull(::textOf)
        assertTrue("expected settings texts in $texts", "使用" in texts && "无痕模式" in texts && "暂停记录历史" in texts)
        clickLabel(page, "无痕模式")
        assertTrue("row toggle should flip switch", checked.value)
        clickLabel(page, "主按钮")
        clickLabel(page, "次按钮")
        assertEquals(2, clicks)
    }

    @Test
    fun alertDialogSpringEntersAndLeavesBeforeHostEntryRemoves() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(true)
        page.setContent {
            HostMaterialTheme {
                if (open.value) {
                    AlertDialog(
                        onDismissRequest = { open.value = false },
                        title = { Text("宿主弹簧弹层") },
                        text = { Text("关闭后会播放同源退出弹簧。") },
                        confirmButton = { TextButton(onClick = { open.value = false }) { Text("关闭弹层") } },
                    )
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
        val decor = latestDialog()?.window?.decorView
        assertNotNull("alert dialog should be shown", decor)
        assertTrue("dialog title should exist", nodes(decor!!).mapNotNull(::textOf).any { it == "宿主弹簧弹层" })
        clickLabelForDialog(decor, "关闭弹层")
        shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        assertFalse(open.value)
        shadowOf(Looper.getMainLooper()).idleFor(900, TimeUnit.MILLISECONDS)
        assertNull("dialog should be removed after exit motion settles", latestDialog())
    }

    private fun clickLabelForDialog(decor: View, label: String) {
        val root = findComposeRoot(decor) ?: error("missing dialog compose root")
        fun walk(n: SemanticsNode): SemanticsNode? {
            if (textOf(n) == label) {
                var cursor: SemanticsNode? = n
                while (cursor != null) {
                    if (cursor.config.getOrNull(SemanticsActions.OnClick) != null) return cursor
                    cursor = cursor.parent
                }
            }
            n.children.forEach { child -> walk(child)?.let { return it } }
            return null
        }
        val target = walk(root) ?: error("missing dialog label $label")
        target.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
    }

    private fun findComposeRoot(view: View): SemanticsNode? {
        if (view is RootForTest) return view.semanticsOwner.unmergedRootSemanticsNode
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                findComposeRoot(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }
}
