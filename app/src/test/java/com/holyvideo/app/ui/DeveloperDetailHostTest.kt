package com.holyvideo.app.ui

import android.content.Intent
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.AboutScreen
import com.holyvideo.app.ui.compose.DeveloperSectionContent
import com.holyvideo.app.ui.compose.Developers
import com.holyvideo.app.ui.compose.HolyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Opens the real settings dialog and the developer detail through the first
 * frame. The 1.7.21 crash happened after Dialog.show returned, when Compose attached.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class DeveloperDetailHostTest {
    @Test
    fun avatarOpensTheOwnerProfileAndCanOpenAgain() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                AboutScreen(onBack = {})
            }
        }
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        page.measure(width, height)
        page.layout(0, 0, 1080, 2400)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(clickLabeled(page, "0924lee"))
        shadowOf(Looper.getMainLooper()).idle()
        val detail = DeveloperDetailSheet.showing
        assertNotNull(detail)
        assertTrue(detail!!.isShowing)
        assertTrue(clickLabeled(detail.window!!.decorView, "在 GitHub 上查看"))
        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://github.com/0924lee", intent.dataString)
        assertTrue(clickLabeled(detail.window!!.decorView, "关闭"))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(detail.isShowing)

        assertTrue(clickLabeled(page, "0924lee"))
        shadowOf(Looper.getMainLooper()).idle()
        val again = DeveloperDetailSheet.showing
        assertNotNull(again)
        assertTrue(again!!.isShowing)
        again.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(clickLabeled(page, "0924lee"))
        page.setContent { }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun detailSheetSurvivesTheFirstFrameAndASecondOpen() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        repeat(2) {
            val dialog = DeveloperDetailSheet.show(activity, Developers.bundled)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.isShowing)
        val background = dialog.window?.decorView?.background as? android.graphics.drawable.GradientDrawable
        val sheetColor = background?.color?.defaultColor ?: 0
        assertTrue(
            "api 33 sheet ${Integer.toHexString(sheetColor)}",
            sheetColor != 0 && sheetColor != Color.parseColor("#FF121212"),
        )
        val sheet = dialog.window?.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)
                ?: error("detail has no content")
            sheet.measure(
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("height=${sheet.measuredHeight}", sheet.measuredHeight in 1..1599)
            assertTrue(clickLabeled(dialog.window!!.decorView, "在 GitHub 上查看"))
            assertEquals("https://github.com/0924lee", shadowOf(activity).nextStartedActivity.dataString)
            dialog.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(dialog.isShowing)
        }
    }

    @Test
    @Config(fontScale = 1.8f, qualifiers = "land-xxhdpi")
    fun landscapeLargeTypeStillOpensTheDetail() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val dialog = DeveloperDetailSheet.show(activity, Developers.bundled)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.isShowing)
        assertTrue(clickLabeled(dialog.window!!.decorView, "关闭"))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
    }

    @Test
    fun emptyDirectoryStaysAShortNote() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        activity.setContent {
            HolyTheme {
                DeveloperSectionContent(emptyList()) {}
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        val root = activity.window.decorView.findRoot()?.semanticsOwner?.unmergedRootSemanticsNode
            ?: error("empty section did not compose")
        assertNotNull(root.findLabeled("还没有可核对的开发者。"))
        assertNotNull(root.findLabeled("开发者"))
        assertNotNull(root.findLabeled("0"))
    }
}

private fun clickLabeled(root: View, label: String): Boolean {
    val node = root.findRoot()?.semanticsOwner?.unmergedRootSemanticsNode?.findClickable(label) ?: return false
    node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: return false
    return true
}

private fun View.findRoot(): RootForTest? = when (this) {
    is RootForTest -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
    else -> null
}

private fun SemanticsNode.findClickable(label: String): SemanticsNode? {
    if (matches(label)) {
        var cursor: SemanticsNode? = this
        while (cursor != null) {
            if (cursor.config.getOrNull(SemanticsActions.OnClick) != null) return cursor
            cursor = cursor.parent
        }
    }
    children.forEach { child -> child.findClickable(label)?.let { return it } }
    return null
}

private fun SemanticsNode.findLabeled(label: String): SemanticsNode? {
    if (matches(label)) return this
    children.forEach { child -> child.findLabeled(label)?.let { return it } }
    return null
}

private fun SemanticsNode.matches(label: String): Boolean {
    val text = config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
    val description = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString()
    return label == text || label == description || (label.length > 1 && (text.contains(label) || description.contains(label)))
}
