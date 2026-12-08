package com.holyvideo.app

import com.Leepark.Lee_park.RefreshMode
import com.Leepark.Lee_park.pickRefreshMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LeeParkRefreshTest {
    private val panel = listOf(
        RefreshMode(1, 1440, 3168, 60f),
        RefreshMode(2, 1440, 3168, 120f),
        RefreshMode(3, 1080, 2376, 144f),
    )

    @Test
    fun highestStaysOnTheCurrentResolution() {
        val picked = pickRefreshMode(panel, 1440, 3168, 0.0)
        assertEquals(2, picked?.id)
        assertEquals(120f, picked?.refreshRate)
    }

    @Test
    fun explicitRateUsesTheSameResolution() {
        assertEquals(60f, pickRefreshMode(panel, 1440, 3168, 60.0)?.refreshRate)
        assertEquals(120f, pickRefreshMode(panel, 1440, 3168, 119.2)?.refreshRate)
    }

    @Test
    fun tiePrefersTheHigherRate() {
        val modes = listOf(
            RefreshMode(1, 100, 200, 60f),
            RefreshMode(2, 100, 200, 120f),
        )
        assertEquals(120f, pickRefreshMode(modes, 100, 200, 90.0)?.refreshRate)
    }

    @Test
    fun missingResolutionDoesNotSwitchSize() {
        assertNull(pickRefreshMode(panel, 720, 1600, 0.0))
        assertNull(pickRefreshMode(emptyList(), 1440, 3168, 0.0))
        assertNull(pickRefreshMode(panel, 0, 0, 0.0))
    }

    @Test
    fun highRefreshIsRequestedBeforeFlutterStartsAndOnTheSurface() {
        val activity = repoFile("app/src/main/java/com/Leepark/Lee_park/MainActivity.kt")
        val onCreate = functionBody(activity, "onCreate")
        val beforeSuper = onCreate.substringBefore("super.onCreate")
        val afterSuper = onCreate.substringAfter("super.onCreate")
        assertTrue(beforeSuper.contains("applyRefreshRate(includeSurfaces = false)"))
        assertTrue(afterSuper.contains("applyRefreshRate()"))
        val onStart = functionBody(activity, "onStart")
        assertTrue(onStart.indexOf("applyRefreshRate()") < onStart.indexOf("super.onStart()"))
        assertTrue(activity.contains("Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE"))
        assertTrue(activity.contains("FRAME_RATE_COMPATIBILITY_AT_LEAST"))
        assertTrue(activity.contains("fixedSourceFrameRate"))
        assertTrue(activity.contains("setFrameRateStrategy"))
        assertTrue(activity.contains("Surface.CHANGE_FRAME_RATE_ALWAYS"))
        assertTrue(activity.contains("surfaceControl"))
        assertTrue(activity.contains("applyTransactionToFrame"))
        assertTrue(activity.contains("\"fixed-source\""))
        assertTrue(activity.contains("frameRateStrategyLabel"))
        assertTrue(activity.contains("strategy=clear"))
        assertTrue(activity.contains("reapply"))
        val onStop = functionBody(activity, "onStop")
        assertTrue(onStop.contains("clearFrameRateVotes()"))
        assertTrue(activity.contains("setRequestedFrameRate"))
        assertTrue(activity.contains("setFrameRatePowerSavingsBalanced(false)"))
        assertTrue(activity.contains("setFrameRateBoostOnTouchEnabled(true)"))
        assertTrue(activity.contains("FlutterJNI().setRefreshRateFPS"))
        assertTrue(activity.contains("FlutterEngineCache"))
        assertTrue(activity.contains("provideFlutterEngine"))
        assertTrue(activity.contains("shouldDestroyEngineWithHost(): Boolean = false"))
        assertTrue(activity.contains("ENGINE_ID"))
        assertTrue(activity.contains("pluginsReady"))
        assertTrue(activity.contains("preferredMinDisplayRefreshRate"))
        assertTrue(activity.contains("windowManager.defaultDisplay"))
        val configure = functionBody(activity, "configureFlutterEngine")
        assertTrue(configure.indexOf("engineReady = true") < configure.indexOf("super.configureFlutterEngine"))
        assertTrue(configure.contains("applyRefreshRate()"))
        assertTrue(activity.contains("\"setRefreshRate\""))
    }

    private fun functionBody(source: String, name: String): String {
        val start = source.indexOf("fun $name(")
        assertTrue(name, start >= 0)
        val next = source.indexOf("\n    override fun ", start + 1).let { if (it < 0) source.indexOf("\n    private fun ", start + 1) else it }
        return source.substring(start, if (next < 0) source.length else next)
    }

    private fun repoFile(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val file = File(current, path)
            if (file.isFile) return file.readText()
            dir = current.parentFile
        }
        error("$path not found")
    }
}
