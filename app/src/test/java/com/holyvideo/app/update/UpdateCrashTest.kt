package com.holyvideo.app.update

import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.node.RootForTest
import android.view.View
import android.view.ViewGroup
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.UpdateSheet
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Showing a newer offer used to throw while composing the sheet, and a thrown
 * check used to escape the coordinator onto the process handler. Both paths
 * are the ones a published manifest reaches.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class UpdateCrashTest {
    @Test
    fun shownOfferComposesTheSheetWithoutADispatcherOnTheActivity() {
        val activity = Robolectric.buildActivity(UpdateHostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            UpdateSheet(
                state = UpdateUiState(
                    check = UpdateCheck.Available,
                    summary = "有新版本",
                    showSheet = true,
                    offer = sampleOffer(),
                ),
                appearance = Appearance(choice = ThemeChoice.Dark),
                onLater = {},
                onAction = {},
                onDismissFinished = {},
            )
        }
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        page.measure(width, height)
        page.layout(0, 0, 1080, 2400)
        repeat(8) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }
        val text = page.semanticsText()
        assertTrue(text, text.contains("目标版本"))
        assertTrue(text, text.contains("1.7.101"))
        assertTrue(text, text.contains("下载"))
        assertTrue(text, text.contains("稍后"))
    }

    @Test
    fun hiddenSheetStaysComposed() {
        val activity = Robolectric.buildActivity(UpdateHostActivity::class.java).setup().get()
        val page = ComposeView(activity)
        activity.setContentView(page)
        page.setContent {
            UpdateSheet(
                state = UpdateUiState(),
                appearance = Appearance(choice = ThemeChoice.Dark),
                onLater = {},
                onAction = {},
                onDismissFinished = {},
            )
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(page.semanticsText().contains("目标版本"))
    }

    @Test
    fun thrownManualCheckShowsFailureAndDoesNotEscape() {
        val escaped = AtomicBoolean(false)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> escaped.set(true) }
        try {
            val coordinator = UpdateCoordinator(
                RuntimeEnvironment.getApplication(),
                gate = { true },
                readManifest = { throw IllegalStateException("discovery blew up") },
            )
            coordinator.checkFromSettings()
            waitUntil { coordinator.state.value.check == UpdateCheck.Failed }
            val state = coordinator.state.value
            assertEquals(UpdateCheck.Failed, state.check)
            assertEquals("检查失败", state.summary)
            assertFalse(state.showSheet)
            assertFalse(escaped.get())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test
    fun thrownAutomaticCheckLeavesTheSheetHidden() {
        val escaped = AtomicBoolean(false)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> escaped.set(true) }
        try {
            val sawFetch = AtomicBoolean(false)
            val coordinator = UpdateCoordinator(
                RuntimeEnvironment.getApplication(),
                gate = { true },
                readManifest = {
                    sawFetch.set(true)
                    throw IllegalStateException("discovery blew up")
                },
            )
            coordinator.checkAutomatically()
            waitUntil { sawFetch.get() }
            val state = coordinator.state.value
            assertFalse(state.showSheet)
            assertTrue(state.check == UpdateCheck.Idle || state.check == UpdateCheck.Failed)
            assertFalse(state.check == UpdateCheck.Available)
            assertFalse(escaped.get())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test
    fun newerManifestOpensTheSheetFromBothEntryPoints() {
        val json = manifestJson()
        val coordinator = UpdateCoordinator(
            RuntimeEnvironment.getApplication(),
            gate = { true },
            readManifest = { json },
        )
        coordinator.checkAutomatically()
        waitUntil { coordinator.state.value.check == UpdateCheck.Available }
        assertTrue(coordinator.state.value.showSheet)
        assertEquals("9.9.9", coordinator.state.value.offer?.versionName)
        assertEquals(999L, coordinator.state.value.offer?.versionCode)

        coordinator.dismiss()
        assertFalse(coordinator.state.value.showSheet)
        coordinator.checkFromSettings()
        assertTrue(coordinator.state.value.showSheet)
        assertEquals(UpdateCheck.Available, coordinator.state.value.check)
    }

    private fun waitUntil(ready: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!ready()) {
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            if (System.nanoTime() > deadline) break
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sampleOffer() = UpdateManifest(
        schemaVersion = 1,
        versionName = "1.7.101",
        versionCode = 125,
        publishedAt = "2026-11-29T02:10:12Z",
        changelog = "修复检测更新闪退",
        apk = UpdateApk(
            name = "HolyVideo-1.7.101.apk",
            downloadUrl = "https://github.com/0924lee/HolyVideo-release/releases/download/v1.7.101/HolyVideo-1.7.101.apk",
            sizeBytes = 1000,
            sha256 = "ab".repeat(32),
        ),
    )

    private fun manifestJson(): String = """
        {
          "schemaVersion": 1,
          "versionName": "9.9.9",
          "versionCode": 999,
          "publishedAt": "2026-11-29T02:10:12Z",
          "changelog": "修复检测更新闪退",
          "apk": {
            "name": "HolyVideo-1.7.101.apk",
            "downloadUrl": "https://github.com/0924lee/HolyVideo-release/releases/download/v1.7.101/HolyVideo-1.7.101.apk",
            "sizeBytes": 1000,
            "sha256": "${"ab".repeat(32)}"
          }
        }
    """.trimIndent()
}

class UpdateHostActivity : AppCompatActivity()

private fun View.semanticsText(): String {
    val root = findRoot() ?: return ""
    val found = ArrayList<String>()
    fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
        node.config.getOrNull(SemanticsProperties.Text)?.forEach { found += it.text }
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { found += it }
        node.children.forEach { walk(it) }
    }
    walk(root.semanticsOwner.rootSemanticsNode)
    return found.joinToString("\n")
}

private fun View.findRoot(): RootForTest? = when (this) {
    is RootForTest -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
    else -> null
}
