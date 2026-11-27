package com.holyvideo.app.ui

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SettingsScreen
import com.holyvideo.app.ui.compose.ThemeSettingsBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The settings page used to remember the first composition. A later disk read
 * updated the parent and the controls stayed on the defaults. This checks the
 * recomposed tree. It does not restart a process.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class SettingsSyncHostTest {
    @Test
    fun settingsAndThemeFollowALaterSnapshot() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        var player by mutableStateOf(PlayerSettings())
        var theme by mutableStateOf(Appearance())
        activity.setContent {
            HolyTheme(theme) {
                SettingsScreen(
                    settings = player,
                    muted = false,
                    onSettings = {},
                    onMuted = {},
                    onClearCache = {},
                    onExportDebug = {},
                )
                ThemeSettingsBody(appearance = theme, onAppearance = {})
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        val before = activity.window.decorView.semantics()
        assertNotNull(before.findText("256 MB"))
        assertEquals(ToggleableState.On, before.toggleNear("循环当前"))
        assertEquals(ToggleableState.Off, before.toggleNear("液态玻璃"))
        player = PlayerSettings(cacheLimitMb = 1024, loop = false, speed = 1.5f)
        theme = Appearance(choice = ThemeChoice.Dark, liquidGlass = true, floatingBar = true)
        shadowOf(Looper.getMainLooper()).idle()
        val after = activity.window.decorView.semantics()
        assertNull(after.findText("256 MB"))
        assertNotNull(after.findText("1 GB"))
        assertNotNull(after.findText("1.5×"))
        assertEquals(ToggleableState.Off, after.toggleNear("循环当前"))
        assertEquals(ToggleableState.On, after.toggleNear("液态玻璃"))
        assertEquals(ToggleableState.On, after.toggleNear("迷你底栏"))
    }

    private fun View.semantics(): SemanticsNode {
        return findRoot()?.semanticsOwner?.unmergedRootSemanticsNode ?: error("settings did not compose")
    }

    private fun View.findRoot(): RootForTest? = when (this) {
        is RootForTest -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }

    private fun SemanticsNode.findText(label: String): SemanticsNode? {
        val text = config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
        if (text == label) return this
        children.forEach { child -> child.findText(label)?.let { return it } }
        return null
    }

    private fun SemanticsNode.toggleNear(label: String): ToggleableState {
        var node = findText(label) ?: error("missing $label")
        while (true) {
            node.findToggle()?.let { return it }
            node = node.parent ?: error("missing switch $label")
        }
    }

    private fun SemanticsNode.findToggle(): ToggleableState? {
        config.getOrNull(SemanticsProperties.ToggleableState)?.let { return it }
        children.forEach { child -> child.findToggle()?.let { return it } }
        return null
    }
}
