package com.holyvideo.app.cms

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.node.RootForTest
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.holyvideo.app.ui.compose.CmsSeekLive
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Text

class CmsSeekTickHostActivity : AppCompatActivity()

/**
 * The CMS player (shared by subscriptions and plugins) copies its clock into one
 * remembered [CmsSeekLive]. Chrome that reads the holder must redraw when only
 * the position advances, even though the holder reference stays the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class CmsSeekLiveTickTest {
    private val clock = mutableLongStateOf(0L)

    @Test
    fun clockTicksRedrawSeekBarWithoutTogglingChrome() {
        val activity = Robolectric.buildActivity(CmsSeekTickHostActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val host = ComposeView(activity)
        root.addView(host, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.setContentView(root)
        host.setViewTreeLifecycleOwner(activity)
        host.setViewTreeSavedStateRegistryOwner(activity)
        host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        host.setContent {
            val live = remember { CmsSeekLive() }
            // Mirrors CmsPlayerScreen: copy the screen state into the remembered holder.
            live.sync(clock.longValue, DURATION, playing = true, seekable = true)
            Chrome(live)
        }
        layout(root)
        assertTrue("first frame: ${host.semanticsText()}", host.semanticsText().contains(fractionText(0L)))

        // Only the playback clock moves; chrome visibility and every other argument stay put.
        for (tick in listOf(10_000L, 20_000L, 30_000L)) {
            clock.longValue = tick
            layout(root)
            val text = host.semanticsText()
            assertTrue("seek bar did not follow clock $tick: $text", text.contains(fractionText(tick)))
            assertTrue("chrome clock did not follow clock $tick: $text", text.contains(clockText(tick)))
        }
    }

    /** Stands in for CmsPortrait / CmsLandscape: receives the holder and stable chrome flags. */
    @Composable
    private fun Chrome(live: CmsSeekLive, showChrome: Boolean = true) {
        Text(CmsScrubber.label(live.positionMs, live.durationMs))
        if (showChrome && live.seekable) {
            SeekBar(live)
        }
    }

    /** Stands in for CmsBrassSeek: draws from the holder. */
    @Composable
    private fun SeekBar(live: CmsSeekLive, scrub: CmsScrub = CmsScrub()) {
        val shown = CmsScrubber.shownMs(scrub, live.positionMs)
        val fraction = CmsScrubber.fraction(shown, live.durationMs)
        Text("seek=%.3f".format(java.util.Locale.US, fraction))
    }

    @Test
    fun holderFieldsAreSnapshotStateSoGestureReadsStayFresh() {
        val live = CmsSeekLive()
        live.sync(5_000L, DURATION, playing = true, seekable = true)
        assertEquals(5_000L, live.positionMs)
        assertEquals(0.05f, CmsScrubber.fraction(CmsScrubber.shownMs(CmsScrub(), live.positionMs), live.durationMs), 1e-6f)
        live.sync(25_000L, DURATION, playing = true, seekable = true)
        assertEquals(0.25f, CmsScrubber.fraction(CmsScrubber.shownMs(CmsScrub(), live.positionMs), live.durationMs), 1e-6f)
        // A held scrub still wins over the playback clock.
        val held = CmsScrub(active = true, originMs = 25_000L, previewMs = 50_000L)
        assertEquals(0.5f, CmsScrubber.fraction(CmsScrubber.shownMs(held, live.positionMs), live.durationMs), 1e-6f)
    }

    @Test
    fun screenKeepsHolderSnapshotBacked() {
        val screen = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsPlayerScreen.kt")
        val holder = screen.substringAfter("internal class CmsSeekLive {").substringBefore("\n}")
        assertTrue(holder.contains("var positionMs: Long by mutableLongStateOf(0L)"))
        assertTrue(holder.contains("var durationMs: Long by mutableLongStateOf(0L)"))
        assertTrue(holder.contains("var seekable: Boolean by mutableStateOf(false)"))
        assertTrue(screen.contains("live.sync(state.positionMs, state.durationMs, state.playing, state.seekable)"))
    }

    private fun layout(root: View) {
        val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
            root.measure(width, height)
            root.layout(0, 0, 1080, 2400)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun fractionText(positionMs: Long) =
        "seek=%.3f".format(java.util.Locale.US, CmsScrubber.fraction(positionMs, DURATION))

    private fun clockText(positionMs: Long) = CmsScrubber.label(positionMs, DURATION)

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.exists()) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }

    private companion object {
        const val DURATION = 100_000L
    }
}

private fun View.findRoot(): RootForTest? = when (this) {
    is RootForTest -> this
    is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
    else -> null
}

private fun View.semanticsText(): String {
    val root = findRoot() ?: return ""
    val found = ArrayList<String>()
    fun walk(node: SemanticsNode) {
        node.config.getOrNull(SemanticsProperties.Text)?.forEach { found += it.text }
        node.children.forEach { walk(it) }
    }
    walk(root.semanticsOwner.rootSemanticsNode)
    return found.joinToString(" | ")
}
