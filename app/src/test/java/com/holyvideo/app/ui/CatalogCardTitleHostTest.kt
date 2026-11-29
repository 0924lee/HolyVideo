package com.holyvideo.app.ui

import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.CatalogCard
import com.holyvideo.app.ui.compose.HolyTheme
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
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

/**
 * Resource-card titles: PikPak paths show the selected folder, and every title stays on one line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], application = android.app.Application::class, qualifiers = "sw320dp-port-xxhdpi")
class CatalogCardTitleHostTest {
    @After
    fun finishLeakedActivities() {
        val thread = Class.forName("android.app.ActivityThread").getMethod("currentActivityThread").invoke(null)
            ?: return
        val field = thread.javaClass.getDeclaredField("mActivities")
        field.isAccessible = true
        val records = (field.get(thread) as Map<*, *>).values.toList()
        records.forEach { record ->
            if (record == null) return@forEach
            val activityField = record.javaClass.getDeclaredField("activity")
            activityField.isAccessible = true
            val activity = activityField.get(record) as? android.app.Activity ?: return@forEach
            if (!activity.isFinishing) activity.finish()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun cardsShowTheFolderNameAndLeaveOtherSourcesAlone() {
        val page = host()
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Column(Modifier.fillMaxWidth()) {
                    CatalogCard(
                        item = sample("pikpak-old", "pikpak", "Shared/Selected", ""),
                        busy = false,
                        onPlay = {},
                        onUpdate = {},
                        onRename = {},
                        onDelete = {},
                        previews = false,
                    )
                    CatalogCard(
                        item = sample("pikpak-named", "pikpak", "Shared/Selected", "我的目录"),
                        busy = false,
                        onPlay = {},
                        onUpdate = {},
                        onRename = {},
                        onDelete = {},
                        previews = false,
                    )
                    CatalogCard(
                        item = sample("x-path", "x", "Shared/Selected", ""),
                        busy = false,
                        onPlay = {},
                        onUpdate = {},
                        onRename = {},
                        onDelete = {},
                        previews = false,
                    )
                }
            }
        }
        layout(page)
        val texts = nodes(page).mapNotNull { textOf(it) }
        assertTrue(texts.joinToString("\n"), texts.any { it == "Selected" })
        assertTrue(texts.joinToString("\n"), texts.any { it == "我的目录" })
        assertTrue(texts.joinToString("\n"), texts.any { it == "Shared/Selected" })
        assertEquals(1, texts.count { it == "Shared/Selected" })
        assertTrue(texts.any { it == "来源 PikPak account" })
        assertTrue(texts.any { it == "来源 @example" })
        listOf("更新", "改名", "移除", "播放").forEach { label ->
            assertTrue(label, texts.any { it == label })
        }
    }

    @Test
    fun longTitleStaysOneLine() {
        val shortTitle = "目录"
        val longTitle = "M".repeat(800)
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        var fullWidth = 0
        page.setContent {
            HolyTheme(Appearance(choice = ThemeChoice.Light)) {
                Column(Modifier.fillMaxWidth()) {
                    CatalogCard(
                        item = sample("short", "telegram", shortTitle, ""),
                        busy = false,
                        onPlay = {},
                        onUpdate = {},
                        onRename = {},
                        onDelete = {},
                        previews = false,
                    )
                    CatalogCard(
                        item = sample("long", "x", longTitle, ""),
                        busy = false,
                        onPlay = {},
                        onUpdate = {},
                        onRename = {},
                        onDelete = {},
                        previews = false,
                    )
                    val measurer = rememberTextMeasurer()
                    val style = MiuixTheme.textStyles.body1
                    val open = measurer.measure(
                        text = longTitle,
                        style = style,
                        overflow = TextOverflow.Visible,
                        softWrap = false,
                        maxLines = 1,
                    )
                    SideEffect { fullWidth = open.size.width }
                }
            }
        }
        layout(page)
        val shortBox = nodes(page).first { textOf(it) == shortTitle }
        val longBox = nodes(page).first { textOf(it) == longTitle }
        val shortHeight = heightOf(shortBox)
        val longHeight = heightOf(longBox)
        val slot = widthOf(longBox)
        assertTrue("short=$shortHeight long=$longHeight", shortHeight > 0f)
        assertTrue("title wrapped short=$shortHeight long=$longHeight", abs(longHeight - shortHeight) <= 2f)
        assertTrue("full=$fullWidth slot=$slot", fullWidth > slot)
    }

    private fun host(): ComposeView {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        return page
    }

    private fun layout(page: ComposeView) {
        val density = page.resources.displayMetrics.density
        val width = (320f * density).toInt()
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            page.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(2400, MeasureSpec.EXACTLY),
            )
            page.layout(0, 0, width, 2400)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sample(id: String, platform: String, name: String, customName: String) = CatalogEntity(
        id = id,
        name = name,
        sourceKind = "imported",
        fileName = "notes.json",
        storedPath = "/data/notes.json",
        importedAt = 1L,
        clipCount = 2,
        playableCount = 2,
        customName = customName,
        sourcePlatform = platform,
        sourceAccounts = if (platform == "x") "example" else "account",
    )

    private fun heightOf(node: Any): Float {
        val bounds = node.javaClass.getMethod("getBoundsInRoot").invoke(node)
        return bounds.javaClass.getMethod("getHeight").invoke(bounds) as Float
    }

    private fun widthOf(node: Any): Float {
        val bounds = node.javaClass.getMethod("getBoundsInRoot").invoke(node)
        return bounds.javaClass.getMethod("getWidth").invoke(bounds) as Float
    }

    private fun textOf(node: Any): String? {
        val config = node.javaClass.getMethod("getConfig").invoke(node) as SemanticsConfiguration
        return config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }?.ifBlank { null }
    }

    private fun nodes(host: View): List<Any> {
        val android = findComposeView(host) ?: return emptyList()
        val owner = android.javaClass.methods.first { it.name == "getSemanticsOwner" && it.parameterCount == 0 }.invoke(android)
        val root = owner.javaClass.methods.first { it.name == "getUnmergedRootSemanticsNode" && it.parameterCount == 0 }.invoke(owner)
        val all = mutableListOf<Any>()
        fun walk(node: Any) {
            all += node
            val children = node.javaClass.methods.first { it.name == "getChildren" && it.parameterCount == 0 }.invoke(node) as List<*>
            children.filterNotNull().forEach { child -> walk(child) }
        }
        walk(root)
        return all
    }

    private fun findComposeView(view: View): View? {
        if (view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return view
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) {
                findComposeView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }
}
