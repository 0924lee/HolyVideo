package com.holyvideo.app.leepark

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.window.Popup
import com.holyvideo.app.leepark.miuix3.DropdownMenu
import com.holyvideo.app.leepark.miuix3.DropdownMenuItem
import com.holyvideo.app.leepark.miuix3.rememberSwipeToDismissBoxState
import com.holyvideo.app.leepark.miuix3.SwipeToDismissBox
import com.holyvideo.app.leepark.miuix3.SwipeToDismissBoxState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import com.hentaipark.hentai_park.TranslationPage
import com.hentaipark.hentai_park.translationRetry
import com.holyvideo.app.leepark.miuix3.AlertDialog
import com.holyvideo.app.leepark.miuix3.Button
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.ListItem
import com.holyvideo.app.leepark.miuix3.ModalBottomSheet
import com.holyvideo.app.leepark.miuix3.DatePickerDialog
import com.holyvideo.app.leepark.miuix3.DateRangePicker
import com.holyvideo.app.leepark.miuix3.rememberDateRangePickerState
import com.holyvideo.app.leepark.miuix3.OutlinedTextField
import com.holyvideo.app.leepark.miuix3.Switch
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.leepark.miuix3.TextButton
import com.holyvideo.app.ui.HostActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue13HostTest {
    @Before
    fun resetChoreographer() {
        // 宿主其他测试曾将 ShadowChoreographer 全局置为 paused，单独运行与全量同 JVM 运行都需恢复。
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

    private fun latestDialog(): Dialog? = try {
        val list = Class.forName("org.robolectric.shadows.ShadowDialog")
            .getMethod("getShownDialogs").invoke(null) as? List<*>
        list?.filterIsInstance<Dialog>()?.lastOrNull { it.isShowing }
    } catch (_: Throwable) {
        null
    }

    private fun dialogDecor(): View? {
        val dialog = latestDialog() ?: return null
        if (!dialog.isShowing) return null
        return dialog.window?.decorView
    }

    private fun layoutDialog(): View? {
        val decor = dialogDecor() ?: return null
        layout(decor, 1080, 2400)
        shadowOf(Looper.getMainLooper()).idle()
        layout(decor, 1080, 2400)
        return decor
    }

    private fun findCompose(view: View): View? {
        if (view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findCompose(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun View.composeRoot(): SemanticsNode? {
        val owner = when (this) {
            is RootForTest -> this
            is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
            else -> null
        }
        return owner?.semanticsOwner?.unmergedRootSemanticsNode
    }

    private fun View.rootOwner(): RootForTest? = when (this) {
        is RootForTest -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
        else -> null
    }

    private fun nodes(view: View): List<SemanticsNode> {
        val root = view.composeRoot() ?: return emptyList()
        val out = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            out.add(n)
            n.children.forEach { walk(it) }
        }
        walk(root)
        return out
    }

    private fun allRootViews(host: View): List<View> {
        val roots = ArrayList<View>()
        fun add(v: View?) {
            if (v == null) return
            roots.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) add(v.getChildAt(i))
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
            val list = Class.forName("org.robolectric.shadows.ShadowDialog")
                .getMethod("getShownDialogs").invoke(null) as? List<*>
            list?.filterIsInstance<Dialog>()?.filter { it.isShowing }?.forEach { add(it.window?.decorView) }
        }
        return roots
    }

    private fun allTexts(host: View): List<String> = allRootViews(host).flatMap { texts(it) }

    private fun clickLabeledInAnyWindow(host: View, label: String) {
        for (v in allRootViews(host)) {
            val root = v.composeRoot() ?: continue
            fun find(node: SemanticsNode): SemanticsNode? {
                if (textOf(node) == label) {
                    var cursor: SemanticsNode? = node
                    while (cursor != null) {
                        if (cursor.config.getOrNull(SemanticsActions.OnClick) != null) return cursor
                        cursor = cursor.parent
                    }
                }
                node.children.forEach { child -> find(child)?.let { return it } }
                return null
            }
            find(root)?.let { target ->
                target.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
        }
        error("missing clickable label $label in any window")
    }

    private fun textOf(node: SemanticsNode): String? {
        val c = node.config
        return c.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }?.ifBlank { null }
            ?: c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
    }

    private fun texts(view: View): List<String> = nodes(view).mapNotNull { textOf(it) }

    private fun clickLabeled(view: View, label: String) {
        val root = view.composeRoot() ?: error("no compose root")
        fun find(node: SemanticsNode): SemanticsNode? {
            if (textOf(node) == label) {
                var cursor: SemanticsNode? = node
                while (cursor != null) {
                    if (cursor.config.getOrNull(SemanticsActions.OnClick) != null) return cursor
                    cursor = cursor.parent
                }
            }
            node.children.forEach { child -> find(child)?.let { return it } }
            return null
        }
        val target = find(root) ?: error("missing clickable label $label, texts=${texts(view)}")
        target.config.getOrNull(SemanticsActions.OnClick)!!.action!!.invoke()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun pageTranslationSheetReadsPageCompositionLocal() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(false)
        page.setContent {
            HostMaterialTheme {
                TranslationPage("test-page") {
                    Button(onClick = { open.value = true }) { Text("打开翻译") }
                    if (open.value) {
                        ModalBottomSheet(onDismissRequest = { open.value = false }) {
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                                Text("翻译重试=${translationRetry()}")
                                TextButton(onClick = { open.value = false }) { Text("关闭面板") }
                            }
                        }
                    }
                }
            }
        }
        pump(page)
        clickLabeled(page, "打开翻译")
        assertTrue("clicking 打开翻译 should set open", open.value)
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        // GlassBottomSheet 内部是 Subcompose 布局，Robolectric 需强制测量新增的根 overlay。
        page.requestLayout()
        page.forceLayout()
        pump(page)
        // ModalBottomSheet 现在是主窗口根部宿主 GlassBottomSheet（不再占独立 Dialog 窗口）。
        val shown = texts(page)
        assertTrue("expected translation local text in $shown (open=${open.value})", shown.any { it == "翻译重试=0" })
        // 关闭按钮可点击，并触发退出动画（不崩溃）
        clickLabeled(page, "关闭面板")
        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertFalse(open.value)
    }

    @Test
    fun updateAllAlertDialogWithInternalScrollAndPageLocalDoesNotCrash() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(true)
        val confirmed = mutableStateOf(0)
        page.setContent {
            HostMaterialTheme {
                TranslationPage("update-all") {
                    if (open.value) {
                        AlertDialog(
                            onDismissRequest = { open.value = false },
                            title = { Text("更新全部") },
                            text = {
                                Column(Modifier.verticalScroll(rememberScrollState())) {
                                    Text("翻译重试=${translationRetry()}")
                                    Text("确认前请核对插件来源和版本。")
                                    repeat(40) { Text("插件行 $it") }
                                }
                            },
                            dismissButton = { TextButton(onClick = { open.value = false }) { Text("取消") } },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmed.value++
                                    open.value = false
                                }) { Text("确认更新") }
                            },
                        )
                    }
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        val decor = layoutDialog() ?: error("alert dialog was not shown")
        val shown = texts(decor)
        assertTrue("expected page local in dialog: $shown", shown.any { it == "翻译重试=0" })
        assertTrue("expected scroll content in dialog: $shown", shown.any { it == "确认前请核对插件来源和版本。" })
        clickLabeled(decor, "确认更新")
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        assertEquals(1, confirmed.value)
        assertFalse(open.value)
    }

    @Test
    fun alertDialogWithLazyColumnTextDoesNotCrash() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(true)
        page.setContent {
            HostMaterialTheme {
                if (open.value) {
                    AlertDialog(
                        onDismissRequest = { open.value = false },
                        title = { Text("列表") },
                        text = {
                            androidx.compose.foundation.lazy.LazyColumn {
                                items(30) { Text("条目 $it") }
                            }
                        },
                        confirmButton = { TextButton(onClick = { open.value = false }) { Text("好") } },
                    )
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        val decor = layoutDialog() ?: error("alert dialog was not shown")
        assertTrue(texts(decor).any { it == "列表" })
    }

    @Test
    fun outlinedTextFieldFocusRequesterFocusesInnerFieldWithoutCrash() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val requester = FocusRequester()
        page.setContent {
            HostMaterialTheme {
                OutlinedTextField(
                    value = "",
                    onValueChange = {},
                    modifier = Modifier.focusRequester(requester),
                    label = { Text("分类名称") },
                    singleLine = true,
                )
                LaunchedEffect(Unit) { requester.requestFocus() }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        val focusNodes = nodes(page).filter { it.config.getOrNull(SemanticsProperties.Focused) == true }
        assertTrue("expected focused text field, focusedNodes=${focusNodes.size}", focusNodes.isNotEmpty())
    }

    @Test
    fun rowToggleWithSwitchNullCallbackStillToggles() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val checked = mutableStateOf(false)
        page.setContent {
            HostMaterialTheme {
                ListItem(
                    headlineContent = { Text("自动翻译") },
                    trailingContent = { Switch(checked.value, onCheckedChange = null) },
                    modifier = Modifier.toggleable(value = checked.value, role = Role.Switch) { checked.value = it },
                )
            }
        }
        pump(page)
        clickLabeled(page, "自动翻译")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(checked.value)
    }

    @Test
    fun arbitraryPageCompositionLocalSurvivesBothDialogAndSheet() {
        val PageLocal = staticCompositionLocalOf<String> { error("Missing page local") }
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val sheetOpen = mutableStateOf(true)
        val dialogOpen = mutableStateOf(true)
        page.setContent {
            HostMaterialTheme {
                CompositionLocalProvider(PageLocal provides "page-local-value") {
                    if (sheetOpen.value) {
                        ModalBottomSheet(onDismissRequest = { sheetOpen.value = false }) {
                            Text("面板读取=${PageLocal.current}")
                            TextButton(onClick = { sheetOpen.value = false }) { Text("关闭面板2") }
                        }
                    }
                    if (dialogOpen.value) {
                        AlertDialog(
                            onDismissRequest = { dialogOpen.value = false },
                            title = { Text("读取页面本地值") },
                            text = { Text("对话框读取=${PageLocal.current}") },
                            confirmButton = { TextButton(onClick = { dialogOpen.value = false }) { Text("好") } },
                        )
                    }
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        val decor = layoutDialog() ?: error("sheet/dialog missing")
        val shown = allTexts(page)
        assertTrue("expected sheet page local in $shown", shown.any { it == "面板读取=page-local-value" })
        // 同一位置可能叠加两个窗口，逐个窗口查找对话框/面板内容
        for (v in allRootViews(page)) {
            val rootTexts = texts(v)
            if (rootTexts.contains("读取页面本地值")) {
                assertTrue("dialog page local missing in $rootTexts", rootTexts.any { it == "对话框读取=page-local-value" })
            }
        }
        clickLabeledInAnyWindow(page, "关闭面板2")
        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertFalse(sheetOpen.value)
        // 关闭 sheet 后再关闭 dialog，确认不会崩
        clickLabeledInAnyWindow(page, "好")
        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertFalse(dialogOpen.value)
    }

    @Test
    fun dropdownMenuOpensAndItemClickRuns() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val expanded = mutableStateOf(false)
        val clicked = mutableStateOf(0)
        page.setContent {
            HostMaterialTheme {
                Column(Modifier.fillMaxWidth()) {
                    Button(onClick = { expanded.value = true }) { Text("打开菜单") }
                    DropdownMenu(expanded = expanded.value, onDismissRequest = { expanded.value = false }) {
                        DropdownMenuItem(text = { Text("菜单项一") }, onClick = {
                            clicked.value++
                            expanded.value = false
                        })
                        DropdownMenuItem(text = { Text("菜单项二") }, onClick = {
                            expanded.value = false
                        })
                    }
                }
            }
        }
        pump(page)
        clickLabeled(page, "打开菜单")
        pump(page)
        assertTrue("menu item not shown, texts=${allTexts(page)}", allTexts(page).contains("菜单项一"))
        clickLabeledInAnyWindow(page, "菜单项一")
        pump(page)
        assertEquals(1, clicked.value)
        assertFalse(expanded.value)
    }

    @Test
    fun swipeStateRemainsStableAcrossRecomposition() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var captured: SwipeToDismissBoxState? = null
        val tick = mutableStateOf(0)
        page.setContent {
            HostMaterialTheme {
                val t = tick.value
                val state = rememberSwipeToDismissBoxState(confirmValueChange = { value -> value != com.holyvideo.app.leepark.miuix3.SwipeToDismissBoxValue.Settled })
                if (t == 0) captured = state
                SwipeToDismissBox(state = state, backgroundContent = {}, content = { Text("滑动行 $t") })
            }
        }
        pump(page)
        val first = captured ?: error("no state")
        tick.value = 1
        pump(page)
        assertTrue("rememberSwipeToDismissBoxState must not recreate state on recomposition", first === captured)
    }

    @Test
    fun dateRangePickerDialogGridSelectsStartEndAndConfirms() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(true)
        val start = mutableStateOf<Long?>(null)
        val end = mutableStateOf<Long?>(null)
        val feb1 = java.time.LocalDate.of(2024, 2, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        page.setContent {
            HostMaterialTheme {
                if (open.value) {
                    val picker = rememberDateRangePickerState(initialDisplayedMonthMillis = feb1, yearRange = 2020..2030)
                    DatePickerDialog(
                        onDismissRequest = { open.value = false },
                        confirmButton = {
                            TextButton(enabled = picker.selectedEndDateMillis != null, onClick = {
                                start.value = picker.selectedStartDateMillis
                                end.value = picker.selectedEndDateMillis
                                open.value = false
                            }) { Text("确定") }
                        },
                        dismissButton = { TextButton(onClick = { open.value = false }) { Text("取消") } },
                    ) { DateRangePicker(picker) }
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        val decor = layoutDialog() ?: error("date picker dialog missing")
        val shown = texts(decor)
        assertTrue("expected month header in $shown", shown.any { it == "2024年2月" })
        clickLabeled(decor, "3")
        shadowOf(Looper.getMainLooper()).idleFor(120, TimeUnit.MILLISECONDS)
        clickLabeled(decor, "5")
        shadowOf(Looper.getMainLooper()).idleFor(120, TimeUnit.MILLISECONDS)
        clickLabeled(decor, "确定")
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        assertEquals(java.time.LocalDate.of(2024, 2, 3).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), start.value)
        assertEquals(java.time.LocalDate.of(2024, 2, 5).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), end.value)
        assertFalse(open.value)
    }

    @Test
    fun alertDialogFocusRequesterTextFieldLikeCategoryRename() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val open = mutableStateOf(true)
        val name = mutableStateOf("")
        val done = mutableStateOf(false)
        page.setContent {
            HostMaterialTheme {
                if (open.value) {
                    val focus = remember { FocusRequester() }
                    AlertDialog(
                        onDismissRequest = { open.value = false },
                        title = { Text("新建分类") },
                        text = {
                            Column {
                                OutlinedTextField(
                                    value = name.value,
                                    onValueChange = { name.value = it },
                                    modifier = Modifier.focusRequester(focus),
                                    label = { Text("名称") },
                                    singleLine = true,
                                )
                                LaunchedEffect(focus) { focus.requestFocus() }
                            }
                        },
                        dismissButton = { TextButton(onClick = { open.value = false }) { Text("取消") } },
                        confirmButton = {
                            TextButton(onClick = {
                                done.value = true
                                open.value = false
                            }) { Text("确定") }
                        },
                    )
                }
            }
        }
        pump(page)
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        val decor = layoutDialog() ?: error("dialog missing")
        assertTrue(texts(decor).contains("名称"))
        clickLabeled(decor, "确定")
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        assertTrue(done.value)
        assertFalse(open.value)
    }
}
