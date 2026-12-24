package com.holyvideo.app.leepark

import android.content.pm.ActivityInfo
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import com.hentaipark.hentai_park.VideoDisplay
import com.hentaipark.hentai_park.VideoOrientationKeeper
import com.hentaipark.hentai_park.videoOrientationRequest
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 2026-12-24 横屏调节按钮闪回竖屏回归：
 * 方向只跟随 displayMode，窗口焦点变化（弹层关闭）不得还原方向；退出播放器恢复进入前方向。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class Round20261224VideoOrientationTest {
    @Before
    fun resetChoreographer() {
        ShadowChoreographer.setPaused(false)
        shadowOf(Looper.getMainLooper()).idle()
        repairStaleComposeUiDispatcher()
    }

    /**
     * Robolectric 会在用例之间重置主线程 Looper/Choreographer 队列，但 Compose 的
     * AndroidUiDispatcher.Main 是跨用例共享的静态单例。若上一个用例写入全局 Snapshot 状态后
     * 未消费其主线程调度消息（例如 GlobalSnapshotManager），Robolectric 清空队列后会遗留
     * scheduledTrampolineDispatch/scheduledFrameDispatch=true，后续组合的 LaunchedEffect
     * 再也无法被调度。这里在新建组合前修复滞留的调度状态。
     */
    private fun repairStaleComposeUiDispatcher() {
        runCatching {
            val cls = Class.forName("androidx.compose.ui.platform.AndroidUiDispatcher")
            val delegate = cls.getDeclaredField("Main\$delegate").apply { isAccessible = true }
                .get(null) as Lazy<*>
            val ctx = delegate.value as kotlin.coroutines.CoroutineContext
            val dispatcher = ctx.fold(null as Any?) { acc, el ->
                if (el.javaClass.name == cls.name) el else acc
            } ?: return
            fun field(name: String) = cls.getDeclaredField(name).apply { isAccessible = true }
            val trampolineScheduled = field("scheduledTrampolineDispatch").getBoolean(dispatcher)
            val frameScheduled = field("scheduledFrameDispatch").getBoolean(dispatcher)
            val trampoline = field("toRunTrampolined").get(dispatcher) as ArrayDeque<*>
            val frames = field("toRunOnFrame").get(dispatcher) as MutableList<*>
            if (!trampolineScheduled && !frameScheduled && trampoline.isEmpty() && frames.isEmpty()) return

            val choreographer = field("choreographer").get(dispatcher) as android.view.Choreographer
            val callback = field("dispatchCallback").get(dispatcher)
            if (callback is android.view.Choreographer.FrameCallback) {
                choreographer.removeFrameCallback(callback)
            }
            frames.clear()
            // 直接排空滞留的 trampoline 任务，让 GlobalSnapshotManager 等续体归位并复位标志。
            if (trampoline.isNotEmpty()) {
                runCatching {
                    cls.getDeclaredMethod("performTrampolineDispatch").apply { isAccessible = true }
                        .invoke(dispatcher)
                }
                if (trampoline.isNotEmpty()) trampoline.clear()
            }
            field("scheduledTrampolineDispatch").setBoolean(dispatcher, false)
            field("scheduledFrameDispatch").setBoolean(dispatcher, false)
        }
    }

    @Test
    fun orientationRequestKeepsInlineBaselineAndRotatesOnlyByDisplayMode() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, videoOrientationRequest(VideoDisplay.Inline))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, videoOrientationRequest(VideoDisplay.Inline, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, videoOrientationRequest(VideoDisplay.Portrait))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, videoOrientationRequest(VideoDisplay.Landscape))
    }

    @Test
    fun allPlayerEntryPointsUseSharedOrientationKeeperWithoutFocusRestore() {
        val root = repoRoot()
        val names = listOf("VideoReader.kt", "LivePlayer.kt", "OnlineDetail.kt", "VoicePlayer.kt")
        for (name in names) {
            val source = File(root, "app/src/main/java/com/hentaipark/hentai_park/$name").readText()
            assertTrue("$name must use VideoOrientationKeeper", source.contains("VideoOrientationKeeper("))
            assertFalse("$name must not restore previous orientation on focus change", source.contains("requestedOrientation = orientation"))
            assertFalse("$name must not call requestedOrientation directly", Regex("requestedOrientation\\s*=").containsMatchIn(source))
        }
        val stage = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/ParkStage.kt").readText()
        assertTrue(stage.contains("VideoOrientationKeeper("))
        assertFalse(stage.contains("ActivityInfo.SCREEN_ORIENTATION_PORTRAIT"))
        assertFalse(stage.contains("ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE"))
        val keeper = File(root, "app/src/main/java/com/hentaipark/hentai_park/VideoOrientation.kt").readText()
        assertTrue(keeper.contains("LaunchedEffect(activity, display, enabled)"))
        val keeperCode = keeper.lines().filterNot { line ->
            val trimmed = line.trim()
            trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("//")
        }.joinToString("\n")
        assertFalse(keeperCode.contains("windowFocusCount"))
        assertFalse("keeper must not early-return before remember/effects", keeperCode.contains("if (activity == null || !enabled) return"))
        assertTrue(keeperCode.indexOf("remember(activity)") in 0 until keeperCode.lastIndexOf("LaunchedEffect(activity"))
    }

    @Test
    fun keeperStaysLandscapeAcrossRecompositionAndFocusChangeThenRestoresOnLeave() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val page = ComposeView(activity)
        activity.setContentView(page)
        val display = mutableStateOf(VideoDisplay.Landscape)
        val keep = mutableStateOf(true)
        val unrelated = mutableIntStateOf(0)
        page.setContent {
            // 读取无关状态以触发重组，验证方向 effect 不会在普通重组时还原方向。
            @Suppress("UNUSED_VARIABLE")
            val tick = unrelated.intValue
            if (keep.value) {
                VideoOrientationKeeper(activity, display.value, enabled = true)
            }
        }
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)

        // 模拟关闭清晰度/倍速/更多弹层后 Activity 重新获得焦点。
        activity.onWindowFocusChanged(true)
        unrelated.intValue++
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)

        display.value = VideoDisplay.Portrait
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, activity.requestedOrientation)

        display.value = VideoDisplay.Landscape
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)

        activity.onWindowFocusChanged(true)
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)

        keep.value = false
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    @Test
    fun keeperEnabledToggleKeepsCompositionStableAndRestoresWithoutRegression() {
        val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val page = ComposeView(activity)
        activity.setContentView(page)
        val display = mutableStateOf(VideoDisplay.Landscape)
        val enabled = mutableStateOf(true)
        val unrelated = mutableIntStateOf(0)
        page.setContent {
            @Suppress("UNUSED_VARIABLE")
            val tick = unrelated.intValue
            VideoOrientationKeeper(activity, display.value, enabled = enabled.value)
        }
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)

        enabled.value = false
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)

        enabled.value = true
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)

        display.value = VideoDisplay.Portrait
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, activity.requestedOrientation)

        enabled.value = false
        pump(page)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    private fun pump(view: View) {
        val ws = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val hs = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        repeat(3) {
            view.measure(ws, hs)
            view.layout(0, 0, 1080, 2400)
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun View.rootOwner(): RootForTest? = when (this) {
        is RootForTest -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).rootOwner() }
        else -> null
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: error("root not found")
            if (File(current, "settings.gradle.kts").isFile) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }
}
