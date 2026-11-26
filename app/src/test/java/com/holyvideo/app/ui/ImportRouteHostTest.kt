package com.holyvideo.app.ui

import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.BarSurface
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPage
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.FooterButton
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.MainTabBar
import com.holyvideo.app.ui.compose.liquid.HolyLiquidCapsule
import com.holyvideo.app.ui.compose.liquid.pillDrawGutterDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import java.util.concurrent.TimeUnit

/**
 * Presses the real import button through the same two-view stack as the
 * activity: the page under the bar. Opening import hides the bar. That must
 * not select playback or settings, including after a bar press has already
 * moved the pill off the page where the finger first went down.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class ImportRouteHostTest {
    @Test
    fun importPressOpensTheSubpageAndHidesTheLiquidBar() {
        val harness = Harness(liquid = true)
        try {
            harness.pressBar(MainTab.Resources)
            assertEquals(ShellPlace(MainTab.Resources), harness.route.place)
            harness.settle()
            assertTrue("导入 was not laid out ${harness.spot}", harness.spot.ready())
            val before = harness.picks.size
            harness.hit(harness.spot.centerX(), harness.spot.centerY(), moveX = 0f, holdMs = 60L)
            assertEquals(ShellPlace(MainTab.Resources, ShellPage.Import), harness.route.place)
            assertEquals(1, harness.imports)
            assertEquals(emptyList<MainTab>(), harness.picks.drop(before))
            assertTrue(harness.barHidden())

            harness.pressBack()
            assertEquals(ShellPlace(MainTab.Resources), harness.route.place)
            harness.settle()
            harness.hit(harness.spot.left + 4f, harness.spot.centerY(), moveX = 6f, holdMs = 40L)
            assertEquals(ShellPlace(MainTab.Resources, ShellPage.Import), harness.route.place)
            harness.pressBack()
            harness.settle()
            harness.hit(harness.spot.right - 4f, harness.spot.centerY(), moveX = 0f, holdMs = 500L)
            assertEquals(ShellPlace(MainTab.Resources, ShellPage.Import), harness.route.place)
            harness.pressBack()
            harness.settle()
            harness.hit(harness.spot.centerX(), harness.spot.bottom - 2f, moveX = 0f, holdMs = 40L)
            assertEquals(
                "bottom of 导入 place=${harness.route.place}",
                ShellPlace(MainTab.Resources, ShellPage.Import),
                harness.route.place,
            )
            harness.pressBack()
            harness.settle()
            val again = harness.picks.size
            harness.hit(harness.spot.centerX(), harness.spot.centerY(), moveX = 0f, holdMs = 30L)
            harness.pressBack()
            harness.settle()
            harness.hit(harness.spot.centerX(), harness.spot.centerY(), moveX = 0f, holdMs = 30L)
            assertEquals(ShellPlace(MainTab.Resources, ShellPage.Import), harness.route.place)
            assertEquals(emptyList<MainTab>(), harness.picks.drop(again))
        } finally {
            harness.close()
        }
    }

    @Test
    fun plainBarImportPressDoesNotSwitchTabs() {
        val harness = Harness(liquid = false)
        try {
            harness.pressBar(MainTab.Resources)
            assertEquals(ShellPlace(MainTab.Resources), harness.route.place)
            harness.settle()
            assertTrue(harness.reportedHeight() > 0)
            val before = harness.picks.size
            harness.hit(harness.spot.centerX(), harness.spot.centerY(), moveX = 8f, holdMs = 80L)
            assertEquals(ShellPlace(MainTab.Resources, ShellPage.Import), harness.route.place)
            assertEquals(emptyList<MainTab>(), harness.picks.drop(before))
            harness.pressBack()
            harness.settle()
            harness.hit(harness.spot.centerX(), harness.spot.bottom - 2f, moveX = 0f, holdMs = 40L)
            assertEquals(ShellPlace(MainTab.Resources, ShellPage.Import), harness.route.place)
        } finally {
            harness.close()
        }
    }

    @Test
    fun updateExportAndBarCellsKeepTheirOwnTargets() {
        val harness = Harness(liquid = true)
        try {
            harness.pressBar(MainTab.Resources)
            harness.settle()
            harness.hit(harness.update.centerX(), harness.update.centerY(), 0f, 40L)
            assertEquals(1, harness.updates)
            assertEquals(ShellPlace(MainTab.Resources), harness.route.place)
            harness.hit(harness.export.centerX(), harness.export.centerY(), 0f, 40L)
            assertEquals(1, harness.exports)
            assertEquals(ShellPlace(MainTab.Resources), harness.route.place)
            harness.pressBar(MainTab.Settings)
            assertEquals(ShellPlace(MainTab.Settings), harness.route.place)
            harness.pressBar(MainTab.Play)
            assertEquals(ShellPlace(MainTab.Play), harness.route.place)
            harness.pressBar(MainTab.Resources)
            assertEquals(ShellPlace(MainTab.Resources), harness.route.place)
        } finally {
            harness.close()
        }
    }

    @Test
    fun cancelDuringABarPressReturnsToThePageWhereThePressBegan() {
        val harness = Harness(liquid = true)
        try {
            harness.pressBar(MainTab.Resources)
            assertEquals(ShellPlace(MainTab.Resources), harness.route.place)
            val y = harness.cellY()
            val settings = harness.cellX(MainTab.Settings)
            val start = SystemClock.uptimeMillis()
            harness.frame.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, settings, y, 0))
            harness.idle()
            assertEquals(ShellPlace(MainTab.Settings), harness.route.place)
            harness.frame.dispatchTouchEvent(
                MotionEvent.obtain(start, start + 40, MotionEvent.ACTION_CANCEL, settings, y, 0),
            )
            harness.idle()
            assertEquals(ShellPlace(MainTab.Resources), harness.route.place)
        } finally {
            harness.close()
        }
    }

    private class Harness(liquid: Boolean) {
        val route = Route()
        val picks = mutableListOf<MainTab>()
        var imports = 0
        var updates = 0
        var exports = 0
        val spot = Spot()
        val update = Spot()
        val export = Spot()
        val back = Spot()
        val frame: FrameLayout
        private val page: ComposeView
        private val bar: ComposeView
        private val density: Float
        private val gutterDp = if (liquid) pillDrawGutterDp() else 0f
        private val reportedDp = FloatingBarSpec.CAPSULE_DP + if (liquid) 0 else FloatingBarSpec.BOTTOM_GAP_WITHOUT_NAV_DP
        private var barReported = 0

        init {
            val activity = Robolectric.buildActivity(HostActivity::class.java).setup().get()
            density = activity.resources.displayMetrics.density
            frame = FrameLayout(activity)
            page = ComposeView(activity)
            bar = ComposeView(activity)
            activity.setContentView(frame)
            frame.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            val barHeight = ((gutterDp + reportedDp) * density).toInt()
            frame.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, barHeight, Gravity.BOTTOM))
            bar.setBackgroundColor(0)
            page.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light, floatingBar = true)) {
                    Page(
                        place = route.place,
                        extraDp = 12f + reportedDp,
                        importSpot = spot,
                        updateSpot = update,
                        exportSpot = export,
                        backSpot = back,
                        onImport = {
                            imports += 1
                            route.place = ShellNavigation.openImport()
                        },
                        onUpdate = { updates += 1 },
                        onExport = { exports += 1 },
                        onBack = { route.place = ShellPlace(MainTab.Resources) },
                    )
                }
            }
            bar.setContent {
                HolyTheme(Appearance(choice = ThemeChoice.Light, floatingBar = true, liquidGlass = liquid)) {
                    val place = route.place
                    val show = ShellNavigation.showBar(place, landscape = false, chromeVisible = true, keyboardOpen = false)
                    val onSelect: (MainTab) -> Unit = { tab ->
                        picks += tab
                        val next = ShellNavigation.switchTab(route.place, tab)
                        if (next != null) route.place = next
                    }
                    if (show && liquid) {
                        Column(Modifier.fillMaxSize()) {
                            Spacer(Modifier.height(gutterDp.dp))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                HolyLiquidCapsule(
                                    selected = place.tab,
                                    backdrop = EmptyBackdrop,
                                    motion = true,
                                    onSelect = onSelect,
                                    modifier = Modifier.width(capsuleDp().dp),
                                )
                            }
                        }
                    } else if (show) {
                        MainTabBar(
                            selected = place.tab,
                            floating = true,
                            surface = BarSurface.Solid,
                            backdrop = null,
                            onSelect = onSelect,
                            onHeight = { height -> barReported = height },
                        )
                    }
                }
            }
            bar.isClickable = false
            settle()
        }

        fun pressBar(tab: MainTab) {
            press(cellX(tab), cellY(), moveX = 0f, holdMs = 40L)
        }

        fun hit(x: Float, y: Float, moveX: Float, holdMs: Long) {
            val loc = IntArray(2)
            frame.getLocationInWindow(loc)
            press(x - loc[0], y - loc[1], moveX, holdMs)
        }

        fun press(x: Float, y: Float, moveX: Float, holdMs: Long) {
            val start = SystemClock.uptimeMillis()
            frame.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0))
            idle()
            if (moveX != 0f) {
                frame.dispatchTouchEvent(
                    MotionEvent.obtain(start, start + 16, MotionEvent.ACTION_MOVE, x + moveX, y, 0),
                )
                idle()
            }
            if (holdMs > 40L) shadowOf(Looper.getMainLooper()).idleFor(holdMs, TimeUnit.MILLISECONDS)
            frame.dispatchTouchEvent(
                MotionEvent.obtain(start, start + holdMs, MotionEvent.ACTION_UP, x + moveX, y, 0),
            )
            idle()
        }

        fun pressBack() {
            assertTrue("返回 was not laid out", back.ready())
            hit(back.centerX(), back.centerY(), 0f, 40L)
        }

        fun cellX(tab: MainTab): Float {
            val metrics = FloatingBarSpec.metrics(3, frame.width / density, 0f)
            val left = (frame.width - metrics.capsuleDp * density) / 2f
            val item = metrics.itemDp * density
            val inner = FloatingBarSpec.INNER_DP * density
            val index = when (tab) {
                MainTab.Play -> 0
                MainTab.Resources -> 1
                MainTab.Settings -> 2
            }
            return left + inner + item * (index + 0.5f)
        }

        fun cellY(): Float = bar.top + gutterDp * density + FloatingBarSpec.CAPSULE_DP * density / 2f

        fun barHidden(): Boolean {
            return !ShellNavigation.showBar(route.place, landscape = false, chromeVisible = true, keyboardOpen = false)
        }

        fun reportedHeight(): Int = barReported

        fun settle() {
            repeat(4) {
                idle()
                frame.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                )
                frame.layout(0, 0, 1080, 1920)
            }
        }

        fun idle() {
            shadowOf(Looper.getMainLooper()).idle()
        }

        fun close() {
            page.setContent { }
            bar.setContent { }
            (frame.context as? android.app.Activity)?.finish()
            shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)
        }

        private fun capsuleDp(): Float = FloatingBarSpec.metrics(3, 1080f / density, 0f).capsuleDp
    }
}

private class Route {
    var place by mutableStateOf(ShellPlace(MainTab.Play))
}

private class Spot {
    var left = 0f
    var top = 0f
    var right = 0f
    var bottom = 0f
    override fun toString() = "($left,$top,$right,$bottom)"
    fun ready() = right > left && bottom > top
    fun centerX() = (left + right) / 2f
    fun centerY() = (top + bottom) / 2f
    fun place(coords: LayoutCoordinates) {
        val origin = coords.positionInWindow()
        left = origin.x
        top = origin.y
        right = origin.x + coords.size.width
        bottom = origin.y + coords.size.height
    }
}

@Composable
private fun Page(
    place: ShellPlace,
    extraDp: Float,
    importSpot: Spot,
    updateSpot: Spot,
    exportSpot: Spot,
    backSpot: Spot,
    onImport: () -> Unit,
    onUpdate: () -> Unit,
    onExport: () -> Unit,
    onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = extraDp.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FooterButton(
                    "更新",
                    primary = true,
                    onClick = onUpdate,
                    modifier = Modifier.onGloballyPositioned { updateSpot.place(it) },
                )
                FooterButton(
                    "导入",
                    primary = true,
                    onClick = onImport,
                    modifier = Modifier.onGloballyPositioned { importSpot.place(it) },
                )
                FooterButton(
                    "导出",
                    primary = true,
                    onClick = onExport,
                    modifier = Modifier.onGloballyPositioned { exportSpot.place(it) },
                )
            }
        }
        if (place.page == ShellPage.Import) {
            Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.TopCenter) {
                Button(onClick = onBack, modifier = Modifier.onGloballyPositioned { backSpot.place(it) }) {
                    Text("返回")
                }
            }
        }
    }
}

private object EmptyBackdrop : Backdrop {
    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) = Unit
}
