package com.holyvideo.app.shell

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarToneTest {
    private val play = Color(0.08f, 0.08f, 0.08f, 0.62f)
    private val catalog = Color(0.96f, 0.96f, 0.96f, 1f)

    @Test
    fun mixFollowsTranslationAndStaysInRange() {
        val travel = 400f
        assertEquals(0f, BarTone.mix(400f, travel), 0.0001f)
        assertEquals(0.25f, BarTone.mix(300f, travel), 0.0001f)
        assertEquals(0.5f, BarTone.mix(200f, travel), 0.0001f)
        assertEquals(0.75f, BarTone.mix(100f, travel), 0.0001f)
        assertEquals(1f, BarTone.mix(0f, travel), 0.0001f)
        assertEquals(0f, BarTone.mix(900f, travel), 0.0001f)
        assertEquals(1f, BarTone.mix(-20f, travel), 0.0001f)
    }

    @Test
    fun blendHitsTheEndsAndMovesContinuously() {
        val steps = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val colors = steps.map { BarTone.blend(play, catalog, it) }
        assertEquals(play.red, colors.first().red, 0.001f)
        assertEquals(play.alpha, colors.first().alpha, 0.001f)
        assertEquals(catalog.red, colors.last().red, 0.001f)
        assertEquals(catalog.alpha, colors.last().alpha, 0.001f)
        colors.zipWithNext().forEach { (left, right) ->
            assertTrue("red ${left.red} -> ${right.red}", right.red + 0.001f >= left.red)
            assertTrue("alpha ${left.alpha} -> ${right.alpha}", right.alpha + 0.001f >= left.alpha)
        }
    }

    @Test
    fun reverseAndInterruptContinueFromTheCurrentMix() {
        val travel = 1080f
        val forward = listOf(1080f, 810f, 540f).map { BarTone.mix(it, travel) }
        val reversed = listOf(540f, 810f, 1080f).map { BarTone.mix(it, travel) }
        assertEquals(forward, listOf(0f, 0.25f, 0.5f).map { it })
        assertEquals(reversed.first(), forward.last())
        assertTrue(reversed.zipWithNext().all { (left, right) -> right < left })
        val interrupted = BarTone.mix(540f, travel)
        val retarget = BarTone.mix(270f, travel)
        assertEquals(0.5f, interrupted, 0.0001f)
        assertEquals(0.75f, retarget, 0.0001f)
        assertTrue(retarget > interrupted)
    }

    @Test
    fun idleFramesDoNotRequestAnotherDraw() {
        assertFalse(BarTone.shouldRedraw(sliding = false, mixChanged = false))
        assertTrue(BarTone.shouldRedraw(sliding = true, mixChanged = false))
        assertTrue(BarTone.shouldRedraw(sliding = false, mixChanged = true))
        assertTrue(BarTone.shouldRedraw(sliding = true, mixChanged = true))
    }

    @Test
    fun materialNamesStayDistinctForTheThreeModes() {
        assertEquals("solid", BarTone.material(glass = false, blur = false, mix = 0f))
        assertEquals("solid", BarTone.material(glass = false, blur = false, mix = 0.5f))
        assertEquals("solid", BarTone.material(glass = false, blur = false, mix = 1f))
        assertEquals("play-glass-look", BarTone.material(glass = false, blur = true, mix = 0f))
        assertEquals("play-glass-look+miuix-blur", BarTone.material(glass = false, blur = true, mix = 0.5f))
        assertEquals("miuix-blur", BarTone.material(glass = false, blur = true, mix = 1f))
        assertEquals("play-glass-look", BarTone.material(glass = true, blur = false, mix = 0f))
        assertEquals("play-glass-look+miuix-glass", BarTone.material(glass = true, blur = false, mix = 0.25f))
        assertEquals("miuix-glass", BarTone.material(glass = true, blur = false, mix = 1f))
    }

    private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue
}
