package com.holyvideo.app.leepark

import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hentaipark.hentai_park.ParkSearchSurface
import com.holyvideo.app.leepark.miuix3.HostMaterialTheme
import com.holyvideo.app.leepark.miuix3.OutlinedTextField
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.leepark.miuix3.TextButton
import com.holyvideo.app.ui.HostActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Continue18TextFieldHostTest {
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

    /** 状态变化/标签浮动动画后强制重新测量并等待动画完成。 */
    private fun settle(page: ComposeView) {
        repeat(4) {
            page.requestLayout()
            page.forceLayout()
            pump(page)
            shadowOf(Looper.getMainLooper()).idleFor(120, TimeUnit.MILLISECONDS)
        }
        page.requestLayout()
        page.forceLayout()
        pump(page)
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

    private fun textNodes(view: View): List<String> = nodes(view).mapNotNull(::textOf)

    private fun inputNode(view: View): SemanticsNode =
        nodes(view).firstOrNull {
            it.config.getOrNull(SemanticsActions.SetText) != null ||
                it.config.getOrNull(SemanticsProperties.EditableText) != null
        } ?: error("missing editable input node")

    private fun centerY(rect: Rect): Float = (rect.top + rect.bottom) / 2f

    private fun assertCentered(label: String, outer: Rect, inner: Rect) {
        assertTrue(
            "$label: input center ${centerY(inner)} should match field center ${centerY(outer)} (outer=$outer inner=$inner)",
            abs(centerY(inner) - centerY(outer)) <= 2f,
        )
    }

    @Test
    fun outlinedTextFieldCentersSingleLineTextRestAndFloating() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val restingValue = mutableStateOf("")
        val floatingValue = mutableStateOf("HentaiPark")
        var restOuter: Rect? = null
        var floatOuter: Rect? = null
        page.setContent {
            HostMaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = restingValue.value,
                        onValueChange = { restingValue.value = it },
                        label = { Text("名称") },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 18.sp, lineHeight = 30.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .onGloballyPositioned { restOuter = it.boundsInRoot() },
                    )
                    OutlinedTextField(
                        value = floatingValue.value,
                        onValueChange = { floatingValue.value = it },
                        label = { Text("名称") },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 18.sp, lineHeight = 30.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .onGloballyPositioned { floatOuter = it.boundsInRoot() },
                    )
                }
            }
        }
        pump(page)
        val rest = restOuter ?: error("missing resting field bounds")
        val floating = floatOuter ?: error("missing floating field bounds")
        val inputs = nodes(page).filter {
            it.config.getOrNull(SemanticsActions.SetText) != null ||
                it.config.getOrNull(SemanticsProperties.EditableText) != null
        }.sortedBy { it.boundsInRoot.top }
        assertEquals("expected two input nodes", 2, inputs.size)
        assertCentered("resting 16dp symmetric padding", rest, inputs[0].boundsInRoot)
        assertCentered("floating 22dp symmetric padding", floating, inputs[1].boundsInRoot)
        assertTrue("resting label missing: ${textNodes(page)}", textNodes(page).count { it == "名称" } == 2)
    }

    @Test
    fun outlinedTextFieldCentersMultilineTextBlock() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val value = mutableStateOf("第一行内容\n第二行内容\n第三行内容")
        var outer: Rect? = null
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = value.value,
                        onValueChange = { value.value = it },
                        label = { Text("备注") },
                        minLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp)
                            .onGloballyPositioned { outer = it.boundsInRoot() },
                    )
                }
            }
        }
        pump(page)
        val multilineOuter = outer ?: error("missing bounds")
        assertCentered("filled multiline", multilineOuter, inputNode(page).boundsInRoot)
        assertTrue("multiline field should exceed one-line height: $multilineOuter", multilineOuter.height > 168f)
    }

    @Test
    fun outlinedTextFieldShowsCenteredPlaceholderWithoutLabel() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var placeholderOuter: Rect? = null
        page.setContent {
            HostMaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = "",
                        onValueChange = {},
                        placeholder = { Text("请输入地址") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .onGloballyPositioned { placeholderOuter = it.boundsInRoot() },
                    )
                    OutlinedTextField(
                        value = "",
                        onValueChange = {},
                        label = { Text("标签") },
                        placeholder = { Text("有标签占位") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
        }
        pump(page)
        val texts = textNodes(page)
        assertTrue("unlabeled empty field must show placeholder: $texts", "请输入地址" in texts)
        assertTrue("labeled resting field shows label: $texts", "标签" in texts)
        assertTrue("labeled resting field must not show floated placeholder: $texts", "有标签占位" !in texts)
        val outer = placeholderOuter ?: error("missing placeholder field bounds")
        val hint = nodes(page).firstOrNull { textOf(it) == "请输入地址" }?.boundsInRoot
            ?: error("missing placeholder node")
        assertCentered("placeholder", outer, hint)
    }

    @Test
    fun outlinedTextFieldWithTrailingActionKeepsInputCentered() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        val value = mutableStateOf("")
        var outer: Rect? = null
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = value.value,
                        onValueChange = { value.value = it },
                        label = { Text("地址") },
                        singleLine = true,
                        trailingIcon = { TextButton(onClick = {}) { Text("粘贴") } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp)
                            .onGloballyPositioned { outer = it.boundsInRoot() },
                    )
                }
            }
        }
        pump(page)
        assertCentered("trailing rest", outer ?: error("missing bounds"), inputNode(page).boundsInRoot)
        assertTrue("trailing action missing: ${textNodes(page)}", "粘贴" in textNodes(page))
        value.value = "https://example.com/site.json"
        settle(page)
        assertCentered("trailing floating", outer ?: error("missing bounds"), inputNode(page).boundsInRoot)
    }

    @Test
    fun parkSearchSurfaceCentersContentIn46dpCapsule() {
        val activity = activity()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var surface: Rect? = null
        var hint: Rect? = null
        page.setContent {
            HostMaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    ParkSearchSurface(
                        focused = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { surface = it.boundsInRoot() },
                    ) {
                        Text("搜索提示", Modifier.onGloballyPositioned { hint = it.boundsInRoot() })
                    }
                }
            }
        }
        pump(page)
        val capsule = surface ?: error("missing search surface bounds")
        val label = hint ?: error("missing search hint bounds")
        assertNotNull(capsule)
        assertEquals("search capsule should be 46dp tall at xxhdpi", 138f, capsule.height, 2f)
        assertTrue(
            "search content should be vertically centered: capsule=$capsule label=$label",
            abs(centerY(label) - centerY(capsule)) <= 2f,
        )
    }
}
