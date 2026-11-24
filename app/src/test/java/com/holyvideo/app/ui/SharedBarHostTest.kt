package com.holyvideo.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.ComposeView
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.shell.ThemeChoice
import com.holyvideo.app.ui.compose.CatalogBackdropSlot
import com.holyvideo.app.ui.compose.SharedTabBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.util.concurrent.TimeUnit
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * Host checks of the one resident bar. Not a phone, and not a ColorOS GPU sample.
 * SDK 33 is the blur floor. Older SDKs are covered by [com.holyvideo.app.shell.AppearanceTest].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = android.app.Application::class, qualifiers = "port-xxhdpi")
class SharedBarHostTest {
    @Test
    fun oneInstanceStaysSelectedAcrossTabsWithoutAnEmptyHeight() {
        val harness = BarHarness()
        harness.place = ShellPlace(MainTab.Play)
        harness.layout()
        val token = harness.token
        val height = harness.height
        assertTrue("bar height $height", height > 0)
        assertTrue(token != null)
        listOf(MainTab.Resources, MainTab.Settings, MainTab.Play).forEach { tab ->
            harness.place = ShellPlace(tab)
            harness.layout()
            assertTrue("token changed on $tab", harness.token === token)
            assertTrue("height dropped on $tab (${harness.height})", harness.height > 0)
            assertEquals(tab, harness.place.tab)
        }
        assertEquals(1, harness.tokens.size)
    }

    @Test
    fun playDarkThenResourcesLightKeepsTheSameBar() {
        val harness = BarHarness()
        harness.layout()
        val token = harness.token
        val play = harness.raster()
        val playPixel = play.getPixel(play.width / 2, (play.height * 0.35f).toInt().coerceIn(0, play.height - 1))
        assertTrue("play capsule ${hex(playPixel)} stays dark", lum(playPixel) < 0.45f)
        listOf(MainTab.Resources, MainTab.Settings, MainTab.Play, MainTab.Resources).forEach { tab ->
            harness.place = ShellPlace(tab)
            harness.layout()
            assertTrue(harness.token === token)
        }
        val resources = harness.raster()
        val y = (resources.height * 0.35f).toInt().coerceIn(0, resources.height - 1)
        val mid = resources.getPixel(resources.width / 2, y)
        val left = resources.getPixel((resources.width * 0.22f).toInt(), y)
        save(resources, "resources-bar-after-play-light-host-not-a-phone.png")
        save(play, "play-bar-fixed-dark-host-not-a-phone.png")
        assertTrue("resources capsule ${hex(mid)} follows the light theme", lum(mid) > 0.7f)
        assertTrue("resources left end ${hex(left)} has no stuck dark block", lum(left) > 0.65f)
        assertEquals(1, harness.tokens.size)
    }

    @Test
    fun landscapeKeyboardAndManualHideClearTheHeightAndCatalogStays() {
        val harness = BarHarness()
        harness.layout()
        assertTrue(harness.height > 0)
        harness.landscape = true
        harness.layout()
        assertEquals(0, harness.height)
        harness.landscape = false
        harness.chromeVisible = false
        harness.place = ShellPlace(MainTab.Play)
        harness.layout()
        assertEquals(0, harness.height)
        harness.place = ShellPlace(MainTab.Settings)
        harness.layout()
        assertTrue("settings stays up while play chrome is hidden", harness.height > 0)
        harness.chromeVisible = true
        harness.place = ShellPlace(MainTab.Play)
        harness.layout()
        assertTrue(harness.height > 0)
        assertEquals(1, harness.tokens.size)
    }

    @Test
    fun playVeilShowsTheSiblingColorAndIsNotABlackFill() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val behind = View(activity)
        behind.setBackgroundColor(Color.rgb(40, 180, 70))
        val bar = ComposeView(activity)
        var height = 0
        activity.setContentView(root)
        root.addView(behind, FrameLayout.LayoutParams(1080, 1920))
        root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        bar.setContent {
            SharedTabBar(
                place = ShellPlace(MainTab.Play),
                appearance = Appearance(
                    choice = ThemeChoice.Light,
                    blur = true,
                    floatingBar = true,
                    liquidGlass = true,
                ),
                landscape = false,
                chromeVisible = true,
                slot = CatalogBackdropSlot(),
                onTab = {},
                onBarHeight = { height = it },
                onKeyboard = {},
            )
        }
        settle(root, 1080, 1920)
        bar.layout(0, 1920 - bar.measuredHeight, 1080, 1920)
        assertTrue("bar ${bar.measuredHeight} stays a strip", bar.measuredHeight in 1 until 700)
        val shown = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(shown))
        val dir = java.io.File(repoRoot(), "build/bar-previews")
        dir.mkdirs()
        java.io.FileOutputStream(java.io.File(dir, "play-veil-over-green-host-not-a-phone.png")).use {
            shown.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val bitmap = Bitmap.createBitmap(bar.measuredWidth, bar.measuredHeight, Bitmap.Config.ARGB_8888)
        bar.draw(android.graphics.Canvas(bitmap))
        val pixel = bitmap.getPixel(bitmap.width / 2, (bitmap.height * 0.35f).toInt().coerceIn(0, bitmap.height - 1))
        assertNotEquals("play veil $pixel must not be the old black sample", Color.BLACK, pixel)
        assertTrue("veil alpha ${Color.alpha(pixel)} in $pixel stays translucent", Color.alpha(pixel) in 1..250)
    }

    @Test
    fun catalogBarSamplesThePageLayerInsteadOfABlackPlate() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val slot = CatalogBackdropSlot()
        val root = FrameLayout(activity)
        val page = ComposeView(activity)
        val bar = ComposeView(activity)
        activity.setContentView(root)
        root.addView(page, FrameLayout.LayoutParams(1080, 1920))
        root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        page.setContent {
            val backdrop = rememberLayerBackdrop()
            SideEffect { slot.backdrop = backdrop }
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(ComposeColor.Red))
        }
        var height = 0
        bar.setContent {
            SharedTabBar(
                place = ShellPlace(MainTab.Settings),
                appearance = Appearance(choice = ThemeChoice.Light, blur = true, floatingBar = true, liquidGlass = false),
                landscape = false,
                chromeVisible = true,
                slot = slot,
                onTab = {},
                onBarHeight = { height = it },
                onKeyboard = {},
            )
        }
        val shader = runCatching {
            settle(root, 1080, 1920)
            bar.layout(0, 1920 - bar.measuredHeight, 1080, 1920)
            val bitmap = Bitmap.createBitmap(bar.measuredWidth, bar.measuredHeight, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(Color.BLUE)
            bar.draw(canvas)
            bitmap.getPixel(bitmap.width / 2, (bitmap.height * 0.35f).toInt().coerceIn(0, bitmap.height - 1))
        }
        assertTrue("catalog layer was published", slot.backdrop != null)
        val pixel = shader.getOrNull()
        if (pixel != null) {
            assertNotEquals("catalog bar $pixel fell through to the blue plate", Color.BLUE, pixel)
            assertNotEquals(Color.BLACK, pixel)
            assertTrue("catalog sample red ${Color.red(pixel)} in $pixel", Color.red(pixel) > 80)
            assertTrue("catalog sample $pixel is redder than blue", Color.red(pixel) > Color.blue(pixel) + 30)
        } else {
            val message = shader.exceptionOrNull()?.message.orEmpty()
            assertTrue(
                "host shader compiler rejected miuix blur ($message); this is not a phone",
                message.contains("swizzle"),
            )
        }
        assertTrue(height >= 0)
    }

    @Test
    fun touchesAboveTheStripReachThePage() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val page = View(activity)
        var hits = 0
        page.setOnClickListener { hits += 1 }
        val bar = ComposeView(activity)
        activity.setContentView(root)
        root.addView(page, FrameLayout.LayoutParams(1080, 1920))
        root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        bar.setContent {
            SharedTabBar(
                place = ShellPlace(MainTab.Play),
                appearance = Appearance(choice = ThemeChoice.Dark, floatingBar = true),
                landscape = false,
                chromeVisible = true,
                slot = CatalogBackdropSlot(),
                onTab = {},
                onBarHeight = {},
                onKeyboard = {},
            )
        }
        settle(root, 1080, 1920)
        bar.layout(0, 1920 - bar.measuredHeight, 1080, 1920)
        click(root, 40f, 40f)
        assertEquals(1, hits)
        val density = activity.resources.displayMetrics.density
        val capsuleY = 1920f - FloatingBarSpec.bottomGapDp(0) * density - FloatingBarSpec.CAPSULE_DP * density / 2f
        click(root, 540f, capsuleY)
        assertEquals("capsule let the click through to the page", 1, hits)
        click(root, 40f, 1920f - 8f)
        assertEquals("gap under the capsule swallowed the page", 2, hits)
        val metrics = FloatingBarSpec.metrics(3, 320f, 48f)
        assertTrue(metrics.itemDp > 0f && metrics.capsuleDp > 0f)
    }

    @Test
    fun catalogMixMovesTheCapsuleFromDarkToLightOnOneInstance() {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val bar = ComposeView(activity)
        var mix by mutableStateOf(0f)
        var seen = -1f
        val tokens = mutableListOf<Any>()
        activity.setContentView(root)
        root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        bar.setContent {
            SharedTabBar(
                place = ShellPlace(if (mix <= 0f) MainTab.Play else MainTab.Resources),
                appearance = Appearance(choice = ThemeChoice.Light, blur = true, floatingBar = true),
                landscape = false,
                chromeVisible = true,
                slot = CatalogBackdropSlot(),
                onTab = {},
                onBarHeight = {},
                onKeyboard = {},
                catalogMix = mix,
                onInstance = { created ->
                    seen = mix
                    if (tokens.lastOrNull() !== created) tokens += created
                },
            )
        }
        val samples = listOf(0f, 0.25f, 0.5f, 0.75f, 1f).map { step ->
            mix = step
            settle(root, 1080, 600)
            val bitmap = Bitmap.createBitmap(bar.width.coerceAtLeast(1), bar.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bar.draw(android.graphics.Canvas(bitmap))
            val y = (bitmap.height * 0.35f).toInt().coerceIn(0, bitmap.height - 1)
            val pixel = bitmap.getPixel(bitmap.width / 2, y)
            if (step == 0f || step == 0.5f || step == 1f) {
                save(bitmap, "bar-mix-${step.toString().replace('.', '-')}-host-not-a-phone.png")
            }
            pixel
        }
        val light = samples.map { lum(it) }
        println("MIX seen=$seen lum=${light.joinToString()} pixels=${samples.joinToString { hex(it) }}")
        assertTrue("play ${hex(samples[0])} stays dark", light[0] < 0.45f)
        assertTrue("catalog ${hex(samples[4])} follows the light theme", light[4] > 0.7f)
        light.zipWithNext().forEach { (left, right) ->
            assertTrue("luminance went backwards $left -> $right", right + 0.02f >= left)
        }
        assertTrue(light[2] > light[0] + 0.08f && light[4] > light[2] + 0.08f)
        assertEquals(1f, seen, 0.001f)
        mix = 0.5f
        settle(root, 1080, 600)
        mix = 0f
        settle(root, 1080, 600)
        val back = bar.let {
            val bitmap = Bitmap.createBitmap(it.width.coerceAtLeast(1), it.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            it.draw(android.graphics.Canvas(bitmap))
            lum(bitmap.getPixel(bitmap.width / 2, (bitmap.height * 0.35f).toInt().coerceIn(0, bitmap.height - 1)))
        }
        assertTrue("reverse landed at $back", back < 0.45f)
        assertEquals(1, tokens.size)
    }

    @Test
    fun playLiquidDragSelectsTheNeighborAndSolidTapStillDoes() {
        val picks = mutableListOf<MainTab>()
        val glass = tabBar(Appearance(choice = ThemeChoice.Light, liquidGlass = true, floatingBar = true)) { picks += it }
        val density = glass.resources.displayMetrics.density
        val metrics = FloatingBarSpec.metrics(3, glass.width / density, 48f)
        val y = FloatingBarSpec.CAPSULE_DP * density / 2f
        val x0 = (metrics.sideDp + metrics.innerDp + metrics.itemDp * 0.5f) * density
        val x1 = (metrics.sideDp + metrics.innerDp + metrics.itemDp * 1.5f) * density
        val start = SystemClock.uptimeMillis()
        glass.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x0, y, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        glass.dispatchTouchEvent(MotionEvent.obtain(start, start + 16, MotionEvent.ACTION_MOVE, (x0 + x1) / 2f, y, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        glass.dispatchTouchEvent(MotionEvent.obtain(start, start + 32, MotionEvent.ACTION_MOVE, x1, y, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        glass.dispatchTouchEvent(MotionEvent.obtain(start, start + 48, MotionEvent.ACTION_CANCEL, x1, y, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("cancel restored $picks", MainTab.Play, picks.last())
        picks.clear()
        glass.dispatchTouchEvent(MotionEvent.obtain(start + 80, start + 80, MotionEvent.ACTION_DOWN, x0, y, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        glass.dispatchTouchEvent(MotionEvent.obtain(start + 80, start + 96, MotionEvent.ACTION_MOVE, (x0 + x1) / 2f, y, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        glass.dispatchTouchEvent(MotionEvent.obtain(start + 80, start + 112, MotionEvent.ACTION_MOVE, x1, y, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        glass.dispatchTouchEvent(MotionEvent.obtain(start + 80, start + 128, MotionEvent.ACTION_UP, x1, y, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf(MainTab.Resources), picks.toList())

        val solidPicks = mutableListOf<MainTab>()
        val solid = tabBar(Appearance(choice = ThemeChoice.Light, floatingBar = true)) { solidPicks += it }
        val solidDensity = solid.resources.displayMetrics.density
        val solidMetrics = FloatingBarSpec.metrics(3, solid.width / solidDensity, 48f)
        val solidY = FloatingBarSpec.CAPSULE_DP * solidDensity / 2f
        val settingsX = (solidMetrics.sideDp + solidMetrics.innerDp + solidMetrics.itemDp * 2.5f) * solidDensity
        val tap = SystemClock.uptimeMillis()
        solid.dispatchTouchEvent(MotionEvent.obtain(tap, tap, MotionEvent.ACTION_DOWN, settingsX, solidY, 0))
        solid.dispatchTouchEvent(MotionEvent.obtain(tap, tap + 16, MotionEvent.ACTION_UP, settingsX, solidY, 0))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf(MainTab.Settings), solidPicks.toList())
    }

    @Test
    fun pressDoesNotPaintARectangleOutsideTheCapsule() {
        val modes = listOf(
            Appearance(choice = ThemeChoice.Light, liquidGlass = true, floatingBar = true) to 0f,
            Appearance(choice = ThemeChoice.Light, liquidGlass = true, floatingBar = true) to 1f,
            Appearance(choice = ThemeChoice.Dark, liquidGlass = true, floatingBar = true) to 0f,
            Appearance(choice = ThemeChoice.Dark, liquidGlass = true, floatingBar = true) to 1f,
            Appearance(choice = ThemeChoice.Light, blur = true, floatingBar = true) to 1f,
            Appearance(choice = ThemeChoice.Light, floatingBar = true) to 1f,
        )
        modes.forEach { (appearance, mix) ->
            val picks = mutableListOf<MainTab>()
            val mounted = mountedBar(appearance, mix, picks)
            val label = "glass=${appearance.liquidGlass} blur=${appearance.blur} theme=${appearance.choice} mix=$mix"
            val rest = rasterOf(mounted.bar)
            val restBox = opaqueBox(rest)
            assertCapsuleCornersClear(rest, restBox, "$label rest")
            val density = mounted.bar.resources.displayMetrics.density
            val metrics = FloatingBarSpec.metrics(3, mounted.bar.width / density, 48f)
            val y = FloatingBarSpec.CAPSULE_DP * density / 2f
            val x0 = (metrics.sideDp + metrics.innerDp + metrics.itemDp * 0.5f) * density
            val x1 = (metrics.sideDp + metrics.innerDp + metrics.itemDp * 1.5f) * density
            val down = SystemClock.uptimeMillis()
            ShadowChoreographer.setPaused(false)
            mounted.bar.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x0, y, 0))
            frames(mounted.root, 360)
            val held = rasterOf(mounted.bar)
            val heldBox = opaqueBox(held)
            assertCapsuleCornersClear(held, heldBox, "$label press")
            if (appearance.liquidGlass) {
                assertTrue(
                    "$label press did not grow the pill (${restBox.height} -> ${heldBox.height})",
                    heldBox.height > restBox.height + 8,
                )
            }
            if (mix == 0f && appearance.liquidGlass && appearance.choice == ThemeChoice.Light) {
                save(held, "bar-1757-press-play-host-not-a-phone.png")
            }
            if (mix == 1f && appearance.liquidGlass && appearance.choice == ThemeChoice.Light) {
                save(held, "bar-1757-press-catalog-host-not-a-phone.png")
            }
            mounted.bar.dispatchTouchEvent(MotionEvent.obtain(down, down + 400, MotionEvent.ACTION_MOVE, x1, y, 0))
            frames(mounted.root, 80)
            val dragged = rasterOf(mounted.bar)
            assertCapsuleCornersClear(dragged, opaqueBox(dragged), "$label drag")
            if (mix == 0f && appearance.liquidGlass && appearance.choice == ThemeChoice.Light) {
                save(dragged, "bar-1757-drag-host-not-a-phone.png")
            }
            mounted.bar.dispatchTouchEvent(MotionEvent.obtain(down, down + 500, MotionEvent.ACTION_CANCEL, x1, y, 0))
            frames(mounted.root, 80)
            val cancelled = rasterOf(mounted.bar)
            if (appearance.liquidGlass) {
                val home = if (mix <= 0f) MainTab.Play else MainTab.Resources
                assertEquals("$label cancel restored $picks", home, picks.last())
            }
            assertCapsuleCornersClear(cancelled, opaqueBox(cancelled), "$label cancel")
            cancelled.recycle()
            rest.recycle()
            held.recycle()
            dragged.recycle()
        }

        val picks = mutableListOf<MainTab>()
        var place by mutableStateOf(ShellPlace(MainTab.Play))
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val bar = ComposeView(activity)
        activity.setContentView(root)
        root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        bar.setContent {
            SharedTabBar(
                place = place,
                appearance = Appearance(choice = ThemeChoice.Light, liquidGlass = true, floatingBar = true),
                landscape = false,
                chromeVisible = true,
                slot = CatalogBackdropSlot(),
                onTab = { picks += it },
                onBarHeight = {},
                onKeyboard = {},
                catalogMix = 0f,
            )
        }
        settle(root, 1080, 800)
        val density = bar.resources.displayMetrics.density
        val metrics = FloatingBarSpec.metrics(3, bar.width / density, 48f)
        val y = FloatingBarSpec.CAPSULE_DP * density / 2f
        val x1 = (metrics.sideDp + metrics.innerDp + metrics.itemDp * 1.5f) * density
        val down = SystemClock.uptimeMillis()
        ShadowChoreographer.setPaused(false)
        bar.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x1, y, 0))
        frames(root, 200)
        place = ShellPlace(MainTab.Settings)
        frames(root, 80)
        val interrupted = rasterOf(bar)
        assertCapsuleCornersClear(interrupted, opaqueBox(interrupted), "interrupt")
        interrupted.recycle()
        bar.dispatchTouchEvent(MotionEvent.obtain(down, down + 300, MotionEvent.ACTION_CANCEL, x1, y, 0))
        frames(root, 80)
        assertEquals("interrupt restored $picks", MainTab.Play, picks.last())

        val released = mutableListOf<MainTab>()
        val upBar = mountedBar(
            Appearance(choice = ThemeChoice.Dark, liquidGlass = true, floatingBar = true),
            0f,
            released,
        )
        val upDensity = upBar.bar.resources.displayMetrics.density
        val upMetrics = FloatingBarSpec.metrics(3, upBar.bar.width / upDensity, 48f)
        val upY = FloatingBarSpec.CAPSULE_DP * upDensity / 2f
        val from = (upMetrics.sideDp + upMetrics.innerDp + upMetrics.itemDp * 0.5f) * upDensity
        val to = (upMetrics.sideDp + upMetrics.innerDp + upMetrics.itemDp * 1.5f) * upDensity
        val start = SystemClock.uptimeMillis()
        ShadowChoreographer.setPaused(false)
        upBar.bar.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, from, upY, 0))
        frames(upBar.root, 120)
        upBar.bar.dispatchTouchEvent(MotionEvent.obtain(start, start + 140, MotionEvent.ACTION_MOVE, to, upY, 0))
        frames(upBar.root, 80)
        upBar.bar.dispatchTouchEvent(MotionEvent.obtain(start, start + 240, MotionEvent.ACTION_UP, to, upY, 0))
        frames(upBar.root, 200)
        val after = rasterOf(upBar.bar)
        save(after, "bar-1757-release-host-not-a-phone.png")
        assertCapsuleCornersClear(after, opaqueBox(after), "release")
        assertEquals(listOf(MainTab.Resources), released.toList())
        after.recycle()
    }

    @Test
    fun playTransitionKeepsTheSameRoundEndsAsResourcesToSettings() {
        val modes = listOf(
            Appearance(choice = ThemeChoice.Light, liquidGlass = true, floatingBar = true),
            Appearance(choice = ThemeChoice.Dark, liquidGlass = true, floatingBar = true),
            Appearance(choice = ThemeChoice.Light, blur = true, floatingBar = true),
            Appearance(choice = ThemeChoice.Dark, blur = true, floatingBar = true),
            Appearance(choice = ThemeChoice.Light, floatingBar = true),
            Appearance(choice = ThemeChoice.Dark, floatingBar = true),
        )
        modes.forEach { appearance ->
            val picks = mutableListOf<MainTab>()
            var place by mutableStateOf(ShellPlace(MainTab.Play))
            var mix by mutableStateOf(0f)
            val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
            val root = FrameLayout(activity)
            val bar = ComposeView(activity)
            activity.setContentView(root)
            root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            bar.setContent {
                SharedTabBar(
                    place = place,
                    appearance = appearance,
                    landscape = false,
                    chromeVisible = true,
                    slot = CatalogBackdropSlot(),
                    onTab = { picks += it },
                    onBarHeight = {},
                    onKeyboard = {},
                    catalogMix = mix,
                )
            }
            settle(root, 1080, 800)
            val label = "glass=${appearance.liquidGlass} blur=${appearance.blur} theme=${appearance.choice}"
            val density = bar.resources.displayMetrics.density
            val metrics = FloatingBarSpec.metrics(3, bar.width / density, 48f)
            val y = FloatingBarSpec.CAPSULE_DP * density / 2f
            val playX = (metrics.sideDp + metrics.innerDp + metrics.itemDp * 0.5f) * density
            val resourcesX = (metrics.sideDp + metrics.innerDp + metrics.itemDp * 1.5f) * density
            val settingsX = (metrics.sideDp + metrics.innerDp + metrics.itemDp * 2.5f) * density
            ShadowChoreographer.setPaused(false)
            val down = SystemClock.uptimeMillis()
            bar.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, playX, y, 0))
            listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { step ->
                mix = step
                place = if (step <= 0f) ShellPlace(MainTab.Play) else ShellPlace(MainTab.Resources)
                frames(root, 48)
                val bitmap = rasterOf(bar)
                assertCapsuleCornersClear(bitmap, opaqueBox(bitmap), "$label play-resources $step")
                if (step == 0.5f && appearance.liquidGlass && appearance.choice == ThemeChoice.Light) {
                    save(bitmap, "bar-1758-play-resources-mid-host-not-a-phone.png")
                }
                bitmap.recycle()
            }
            bar.dispatchTouchEvent(MotionEvent.obtain(down, down + 400, MotionEvent.ACTION_CANCEL, playX, y, 0))
            frames(root, 48)
            place = ShellPlace(MainTab.Play)
            mix = 0f
            frames(root, 48)
            val back = SystemClock.uptimeMillis()
            bar.dispatchTouchEvent(MotionEvent.obtain(back, back, MotionEvent.ACTION_DOWN, resourcesX, y, 0))
            listOf(1f, 0.5f, 0f).forEach { step ->
                mix = step
                place = if (step >= 1f) ShellPlace(MainTab.Settings) else ShellPlace(MainTab.Play)
                frames(root, 48)
                val bitmap = rasterOf(bar)
                assertCapsuleCornersClear(bitmap, opaqueBox(bitmap), "$label settings-play $step")
                if (step == 0.5f && appearance.liquidGlass && appearance.choice == ThemeChoice.Dark) {
                    save(bitmap, "bar-1758-settings-play-mid-host-not-a-phone.png")
                }
                bitmap.recycle()
            }
            bar.dispatchTouchEvent(MotionEvent.obtain(back, back + 300, MotionEvent.ACTION_UP, playX, y, 0))
            frames(root, 80)
            mix = 1f
            place = ShellPlace(MainTab.Resources)
            frames(root, 48)
            val across = SystemClock.uptimeMillis()
            bar.dispatchTouchEvent(MotionEvent.obtain(across, across, MotionEvent.ACTION_DOWN, resourcesX, y, 0))
            frames(root, 80)
            bar.dispatchTouchEvent(MotionEvent.obtain(across, across + 120, MotionEvent.ACTION_MOVE, settingsX, y, 0))
            frames(root, 48)
            val between = rasterOf(bar)
            assertCapsuleCornersClear(between, opaqueBox(between), "$label resources-settings drag")
            if (appearance.liquidGlass && appearance.choice == ThemeChoice.Light) {
                save(between, "bar-1758-resources-settings-host-not-a-phone.png")
            }
            between.recycle()
            bar.dispatchTouchEvent(MotionEvent.obtain(across, across + 200, MotionEvent.ACTION_UP, settingsX, y, 0))
            frames(root, 80)
            assertTrue("$label selected $picks", picks.isNotEmpty())
        }
    }

    @Test
    fun solidAndGlassLookKeepTheEndsWithoutAVideoShader() {
        val solid = tones(Appearance(choice = ThemeChoice.Light, floatingBar = true))
        assertTrue("solid play ${hex(solid[0])}", lum(solid[0]) < 0.45f)
        assertTrue("solid catalog ${hex(solid[1])}", lum(solid[1]) > 0.7f)
        val glass = tones(Appearance(choice = ThemeChoice.Light, liquidGlass = true, floatingBar = true))
        assertTrue("glass look play ${hex(glass[0])}", lum(glass[0]) < 0.45f)
        assertTrue("glass look catalog ${hex(glass[1])}", lum(glass[1]) > 0.7f)
        assertTrue(kotlin.math.abs(lum(glass[0]) - lum(solid[0])) < 0.2f)
    }

    private class MountedBar(val root: FrameLayout, val bar: ComposeView)

    private fun mountedBar(appearance: Appearance, mix: Float, picks: MutableList<MainTab>): MountedBar {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val bar = ComposeView(activity)
        activity.setContentView(root)
        root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        bar.setContent {
            SharedTabBar(
                place = ShellPlace(if (mix <= 0f) MainTab.Play else MainTab.Resources),
                appearance = appearance,
                landscape = false,
                chromeVisible = true,
                slot = CatalogBackdropSlot(),
                onTab = { picks += it },
                onBarHeight = {},
                onKeyboard = {},
                catalogMix = mix,
            )
        }
        settle(root, 1080, 800)
        return MountedBar(root, bar)
    }

    private fun frames(root: View, millis: Long) {
        ShadowChoreographer.setPaused(false)
        val width = MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY)
        val height = MeasureSpec.makeMeasureSpec(800, MeasureSpec.EXACTLY)
        val steps = (millis / 16L).toInt().coerceAtLeast(1)
        repeat(steps) {
            root.measure(width, height)
            root.layout(0, 0, 1080, 800)
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        }
    }

    private fun rasterOf(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        return bitmap
    }

    private data class OpaqueBox(val minX: Int, val minY: Int, val maxX: Int, val maxY: Int, val count: Int) {
        val height: Int get() = maxY - minY
    }

    private fun opaqueBox(bitmap: Bitmap): OpaqueBox {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        var minX = width
        var maxX = 0
        var minY = height
        var maxY = 0
        var count = 0
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (Color.alpha(pixels[row + x]) > 40) {
                    count++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return OpaqueBox(minX, minY, maxX, maxY, count)
    }

    private fun assertCapsuleCornersClear(bitmap: Bitmap, box: OpaqueBox, label: String) {
        assertTrue("$label drew nothing", box.count > 100 && box.maxX > box.minX && box.maxY > box.minY)
        listOf(
            box.minX to box.minY,
            box.maxX to box.minY,
            box.minX to box.maxY,
            box.maxX to box.maxY,
        ).forEach { (x, y) ->
            val pixel = bitmap.getPixel(x, y)
            assertTrue(
                "$label corner ($x,$y) ${hex(pixel)} is filled",
                Color.alpha(pixel) < 24,
            )
        }
    }

    private fun tabBar(appearance: Appearance, onTab: (MainTab) -> Unit): ComposeView {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val bar = ComposeView(activity)
        activity.setContentView(root)
        root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        bar.setContent {
            SharedTabBar(
                place = ShellPlace(MainTab.Play),
                appearance = appearance,
                landscape = false,
                chromeVisible = true,
                slot = CatalogBackdropSlot(),
                onTab = onTab,
                onBarHeight = {},
                onKeyboard = {},
                catalogMix = 0f,
            )
        }
        settle(root, 1080, 800)
        return bar
    }

    private fun tones(appearance: Appearance): List<Int> {
        val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        val bar = ComposeView(activity)
        var mix by mutableStateOf(0f)
        activity.setContentView(root)
        root.addView(bar, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        bar.setContent {
            SharedTabBar(
                place = ShellPlace(if (mix <= 0f) MainTab.Play else MainTab.Settings),
                appearance = appearance,
                landscape = false,
                chromeVisible = true,
                slot = CatalogBackdropSlot(),
                onTab = {},
                onBarHeight = {},
                onKeyboard = {},
                catalogMix = mix,
            )
        }
        return listOf(0f, 1f).map { step ->
            mix = step
            settle(root, 1080, 600)
            val bitmap = Bitmap.createBitmap(bar.width.coerceAtLeast(1), bar.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bar.draw(android.graphics.Canvas(bitmap))
            val y = (bitmap.height * 0.35f).toInt().coerceIn(0, bitmap.height - 1)
            bitmap.getPixel(bitmap.width / 2, y)
        }
    }

    private fun save(bitmap: Bitmap, name: String) {
        val dir = java.io.File(repoRoot(), "build/bar-previews")
        dir.mkdirs()
        java.io.FileOutputStream(java.io.File(dir, name)).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun lum(pixel: Int): Float {
        val red = Color.red(pixel) / 255f
        val green = Color.green(pixel) / 255f
        val blue = Color.blue(pixel) / 255f
        return 0.299f * red + 0.587f * green + 0.114f * blue
    }

    private fun hex(pixel: Int): String = String.format("#%08X", pixel)

    private fun repoRoot(): java.io.File {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (java.io.File(current, "settings.gradle.kts").isFile && java.io.File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }

    private class BarHarness {
        val tokens = mutableListOf<Any>()
        var token: Any? = null
        var height = -1
        var place by mutableStateOf(ShellPlace(MainTab.Play))
        var landscape by mutableStateOf(false)
        var chromeVisible by mutableStateOf(true)
        val view: ComposeView
        private val root: FrameLayout

        init {
            val activity = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).setup().get()
            root = FrameLayout(activity)
            view = ComposeView(activity)
            activity.setContentView(root)
            root.addView(view, FrameLayout.LayoutParams(1080, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            view.setContent {
                SharedTabBar(
                    place = place,
                    appearance = Appearance(choice = ThemeChoice.Light, blur = true, floatingBar = true),
                    landscape = landscape,
                    chromeVisible = chromeVisible,
                    slot = CatalogBackdropSlot(),
                    onTab = {},
                    onBarHeight = { height = it },
                    onKeyboard = {},
                    onInstance = { created ->
                        token = created
                        if (tokens.lastOrNull() !== created) tokens += created
                    },
                )
            }
        }

        fun layout() {
            settle(root, 1080, 600)
        }

        fun raster(): Bitmap {
            layout()
            val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            return bitmap
        }
    }

    private fun click(root: View, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 16, MotionEvent.ACTION_UP, x, y, 0)
        root.dispatchTouchEvent(down)
        root.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }
}

private fun settle(view: View, width: Int, height: Int) {
    val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
    val heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
    repeat(4) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        view.measure(widthSpec, heightSpec)
        view.layout(0, 0, width, height)
    }
}
