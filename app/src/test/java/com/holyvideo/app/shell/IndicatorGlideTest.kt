package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Steps [IndicatorGlide] by hand. This is the function the glass pill calls
 * for each frame. It is not a phone, and it does not draw liquid glass.
 */
class IndicatorGlideTest {
    @Test
    fun easeStaysInsideZeroToOneAndDoesNotReverse() {
        var previous = 0f
        for (step in 0..100) {
            val y = pageEase(step / 100f)
            assertTrue("ease $step -> $y", y in 0f..1f)
            assertTrue("ease reversed $previous -> $y", y + 1e-4f >= previous)
            previous = y
        }
        assertEquals(0f, pageEase(0f), 0f)
        assertEquals(1f, pageEase(1f), 0f)
        assertTrue("ease-out ${pageEase(0.3f)}", pageEase(0.3f) > 0.55f)
    }

    @Test
    fun glideToTheNextCellIsContinuousAndDoesNotPassTheTarget() {
        val glide = IndicatorGlide(1f)
        glide.retarget(2f, 0L)
        val samples = frames(glide, startNs = 0L, count = 48)
        assertToward(samples, low = 1f, high = 2f, increasing = true)
        assertTrue("first step ${samples[1]}", samples[1] > 1f && samples[1] < 1.2f)
        assertTrue("still short at 128ms ${samples[8]}", samples[8] < 1.85f)
        assertEquals(2f, samples.last(), 1e-3f)
    }

    @Test
    fun retargetingTheSameCellDoesNotResetThePill() {
        val glide = IndicatorGlide(0f)
        glide.retarget(2f, 0L)
        var now = 0L
        val samples = mutableListOf(glide.position)
        repeat(10) {
            now += 16_000_000L
            samples += glide.frame(now)
            val drawn = glide.position
            glide.retarget(2f, now)
            assertEquals("reset at $now", drawn, glide.position, 1e-4f)
        }
        assertToward(samples, low = 0f, high = 2f, increasing = true)
        assertTrue(samples[1] > 0f)
        assertTrue("still moving ${samples.last()}", samples.last() > samples[1])
        assertTrue(samples.last() <= 2f)
    }

    @Test
    fun rapidTargetsContinueFromTheCurrentPosition() {
        val glide = IndicatorGlide(0f)
        glide.retarget(2f, 0L)
        val past = glide.frame(160_000_000L)
        assertTrue("past the middle $past", past > 1.2f && past < 2f)
        glide.retarget(1f, 160_000_000L)
        assertEquals(past, glide.position, 1e-4f)
        val back = glide.frame(192_000_000L)
        assertTrue("toward 1: $past -> $back", back < past && back >= 1f)
        glide.retarget(2f, 192_000_000L)
        assertEquals(back, glide.position, 1e-4f)
        assertEquals(2f, arrive(glide, 192_000_000L), 1e-3f)
    }

    @Test
    fun dragReleaseGlidesFromTheFingerWithoutABounce() {
        val glide = IndicatorGlide(0f)
        glide.retarget(1f, 0L)
        assertEquals(1f, arrive(glide, 0L), 1e-3f)
        glide.place(1.62f)
        assertEquals(1.62f, glide.position, 1e-4f)
        glide.retarget(2f, 0L)
        val forward = frames(glide, startNs = 0L, count = 48)
        assertToward(forward, low = 1.62f, high = 2f, increasing = true)
        assertEquals(2f, forward.last(), 1e-3f)

        glide.place(1.62f)
        glide.retarget(1f, 0L)
        val back = frames(glide, startNs = 0L, count = 48)
        assertToward(back, low = 1f, high = 1.62f, increasing = false)
        assertEquals(1f, back.last(), 1e-3f)
    }

    @Test
    fun pagerFractionThatReversesIsNotThePillPosition() {
        val noisy = listOf(1f, 1.35f, 1.92f, 2.14f, 1.84f, 2.06f, 1.95f, 2f)
        assertTrue(noisy.zipWithNext().any { (left, right) -> left > 2f && right < left })
        val glide = IndicatorGlide(1f)
        glide.retarget(2f, 0L)
        val drawn = frames(glide, startNs = 0L, count = noisy.size)
        assertToward(drawn, low = 1f, high = 2f, increasing = true)
        assertTrue(drawn.zip(noisy).any { (pill, fraction) -> abs(pill - fraction) > 0.05f })
    }

    @Test
    fun glassBarPlacesThePublishedIndexAndDoesNotCopyThePageSpring() {
        val root = repoRoot()
        val liquid = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/liquid/HolyLiquidBar.kt").readText()
        val shell = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt").readText()
        val bar = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/MainTabBar.kt").readText()
        assertTrue(liquid.contains("driveIndicator"))
        assertTrue(liquid.contains("clock.place"))
        assertFalse(liquid.contains("panelOffset"))
        assertFalse(liquid.contains("else -> indicator"))
        assertFalse(shell.contains("catalogIndicator"))
        assertFalse(liquid.contains("currentPageOffsetFraction"))
        assertTrue(liquid.contains("placeValue"))
        assertTrue(shell.contains("currentPageOffsetFraction"))
        assertTrue(shell.contains("catalogBar?.track(pagerPosition)"))
        assertTrue(shell.contains("pacedCatalogSpring()"))
        assertTrue(File(root, "app/src/main/java/com/holyvideo/app/ui/compose/CatalogFollow.kt").readText().contains("animateScrollToPage"))
        assertFalse(bar.contains("dampingRatio = 0.82"))
        assertTrue(bar.contains("driveIndicator"))
    }

    @Test
    fun animatorScaleZeroSnapsAndASlowerScaleCoversLessGround() {
        val snapped = IndicatorGlide(0f)
        snapped.retarget(1f, 0L)
        assertEquals(1f, snapped.frame(16_000_000L, durationScale = 0f), 0f)

        val normal = IndicatorGlide(0f)
        normal.retarget(1f, 0L)
        val slowed = IndicatorGlide(0f)
        slowed.retarget(1f, 0L)
        val full = normal.frame(64_000_000L, durationScale = 1f)
        val half = slowed.frame(64_000_000L, durationScale = 2f)
        assertTrue("scale 2 should lag, full=$full half=$half", half > 0f && half < full)
    }

    private fun arrive(glide: IndicatorGlide, startNs: Long): Float {
        var now = startNs
        repeat(60) {
            now += 16_000_000L
            glide.frame(now)
            if (glide.settled) return glide.position
        }
        return glide.position
    }

    private fun frames(glide: IndicatorGlide, startNs: Long, count: Int): List<Float> =
        (1..count).map { step -> glide.frame(startNs + step * 16_000_000L) }

    private fun assertToward(samples: List<Float>, low: Float, high: Float, increasing: Boolean) {
        samples.forEach { sample ->
            assertTrue("outside $low..$high: $sample", sample in low..high)
        }
        samples.zipWithNext().forEach { (left, right) ->
            if (increasing) {
                assertTrue("reversed $left -> $right", right + 1e-3f >= left)
            } else {
                assertTrue("reversed $left -> $right", right <= left + 1e-3f)
            }
        }
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile && File(dir, "app").isDirectory) return dir
            dir = dir.parentFile
        }
        error("repo root")
    }
}
