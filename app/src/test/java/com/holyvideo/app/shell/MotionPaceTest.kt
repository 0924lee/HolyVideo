package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.sqrt

/**
 * Locks the 1.10 pace and the reason a longer copy of the old ease is not the
 * play-page motion. No view is drawn here.
 */
class MotionPaceTest {
    @Test
    fun paceDividesStiffnessByScaleSquaredAndKeepsTheDampingRatio() {
        assertEquals(1.10f, MotionPace.SCALE, 0f)
        val ratio = MotionPace.CATALOG_DAMPING_NUMERATOR /
            (2f * sqrt(MotionPace.CATALOG_STIFFNESS))
        assertEquals(ratio, MotionPace.CATALOG_DAMPING_RATIO, 1e-6f)
        assertEquals(322.2f, MotionPace.CATALOG_STIFFNESS, 0f)
        val paced = MotionPace.pacedStiffness()
        assertEquals(322.2f / (1.10f * 1.10f), paced, 1e-3f)
        assertTrue("stiffness fell $paced", paced < 322.2f && paced > 250f)
        assertEquals(352, MotionPace.tweenMs(320))
        assertEquals(286, MotionPace.tweenMs(260))
        assertEquals(1.5f, MotionPace.PAGE_FACTOR, 0f)
        assertEquals(528, MotionPace.pageTweenMs(320))
        assertEquals(429, MotionPace.pageTweenMs(260))
        val page = MotionPace.pageStiffness()
        assertEquals(paced / (1.5f * 1.5f), page, 1e-3f)
    }

    @Test
    fun springAt48msIsStillFarBehindTheOldFrontLoadedEase() {
        val spring = MotionPace.catalogSpring(threshold = 0.5f, velocityThreshold = 24f)
        spring.value = 400f
        spring.target = 0f
        spring.step(0.048f)
        val easeLeft = 400f * (1f - pageEase(48f / ShellMotion.ENTER_MS))
        assertTrue("spring ${spring.value} vs ease remainder $easeLeft", spring.value > easeLeft + 40f)
        assertTrue("moved ${spring.value}", spring.value < 390f)
        val later = MotionPace.catalogSpring(threshold = 0.5f, velocityThreshold = 24f)
        later.value = 400f
        later.target = 0f
        later.step(0.048f)
        later.step(0.048f)
        assertTrue("continues ${spring.value} -> ${later.value}", later.value < spring.value)
    }

    @Test
    fun halfTheTimeScaleTakesAboutTwiceAsLong() {
        val fast = MotionPace.catalogSpring(0.5f, 24f)
        val slow = MotionPace.catalogSpring(0.5f, 24f)
        fast.value = 400f
        slow.value = 400f
        fast.target = 0f
        slow.target = 0f
        fast.step(0.096f)
        slow.step(0.048f)
        slow.step(0.048f)
        assertEquals(fast.value, slow.value, 0.5f)
    }

    @Test
    fun playShellSheetsAndPagerUseThePaceAndThePressSpringDoesNot() {
        val driver = source("ShellSlideDriver.kt")
        assertTrue(driver.contains("MotionPace"))
        assertTrue(driver.contains("previous?.cancel()"))
        assertFalse(driver.contains("PathInterpolator"))
        assertFalse(driver.contains("plan.durationMs"))
        val shell = source("AppShell.kt")
        assertTrue(shell.contains("pacedCatalogSpring()"))
        assertTrue(shell.contains("MotionPace.pageTweenMs(320)"))
        assertTrue(shell.contains("MotionPace.pageTweenMs(260)"))
        assertFalse(shell.contains("MotionPace.tweenMs("))
        assertTrue(driver.contains("pageSpring"))
        assertFalse(driver.contains("catalogSpring"))
        assertTrue(source("IndicatorGlide.kt").contains("catalogSpring"))
        assertTrue(source("PanelMotion.kt").contains("catalogSpring"))
        assertFalse(source("IndicatorGlide.kt").contains("pageSpring"))
        assertFalse(source("PanelMotion.kt").contains("pageSpring"))
        val library = source("LibraryActivity.kt")
        assertTrue(library.contains("(320 * 1.5f).toInt()"))
        assertTrue(library.contains("(260 * 1.5f).toInt()"))
        assertFalse(library.contains("pageTweenMs"))
        assertFalse(library.contains("tweenMs("))
        val swipe = source("CatalogPageSwipe.kt")
        assertTrue(swipe.contains("pacedCatalogSpring()"))
        assertFalse(swipe.contains("PagerNavigationSpringSpec"))
        val quality = source("QualitySheet.kt")
        val playlist = source("PlaylistSheet.kt")
        assertTrue(quality.contains("setWindowAnimations(0)"))
        assertTrue(quality.contains("GlassDropdownPopup") || source("QualityScreen.kt").contains("GlassDropdownPopup"))
        assertFalse(quality.contains("PanelMotion"))
        assertFalse(quality.contains("MotionDialog"))
        assertTrue(playlist.contains("PanelMotion"))
        assertTrue(playlist.contains("setWindowAnimations(0)"))
        assertTrue(playlist.contains("MotionSheetDialog"))
        assertFalse(source("DampedDragAnimation.kt").contains("MotionPace"))
    }

    private fun source(name: String): String {
        val root = File(repo(), "app/src/main/java")
        return root.walkTopDown().first { it.isFile && it.name == name }.readText()
    }

    private fun repo(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile && File(dir, "app").isDirectory) return dir
            dir = dir.parentFile
        }
        error("repo root")
    }
}
