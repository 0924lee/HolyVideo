package com.holyvideo.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.holyvideo.app.ui.compose.aboutFrameLoopRuns
import com.holyvideo.app.ui.compose.aboutUsesShader
import com.holyvideo.app.ui.compose.developerCardFallback
import com.holyvideo.app.ui.compose.developerCardUsesBlur
import com.holyvideo.app.ui.compose.effect.BgEffectConfig
import com.holyvideo.app.ui.compose.effect.DeviceType
import com.holyvideo.app.ui.compose.effect.OS3_BG_FRAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutEffectTest {
    @Test
    fun shaderPathNeedsApi33SupportAndACreatedShader() {
        assertFalse(aboutUsesShader(32, supported = true, created = true))
        assertFalse(aboutUsesShader(33, supported = false, created = true))
        assertFalse(aboutUsesShader(33, supported = true, created = false))
        assertTrue(aboutUsesShader(33, supported = true, created = true))
        assertTrue(aboutUsesShader(36, supported = true, created = true))
    }

    @Test
    fun removedAnimationsStopTheFrameLoop() {
        assertFalse(aboutFrameLoopRuns(0f))
        assertFalse(aboutFrameLoopRuns(-1f))
        assertTrue(aboutFrameLoopRuns(1f))
        assertTrue(aboutFrameLoopRuns(0.5f))
    }

    @Test
    fun phonePresetIsTheOs3Table() {
        val light = BgEffectConfig.get(DeviceType.PHONE, isDark = false)
        val dark = BgEffectConfig.get(DeviceType.PHONE, isDark = true)
        assertEquals(5f, light.colorInterpPeriod)
        assertEquals(8f, dark.colorInterpPeriod)
        assertEquals(0.2f, light.pointOffset)
        assertEquals(0.4f, dark.pointOffset)
        assertTrue(OS3_BG_FRAG.contains("vec4 main(vec2 fragCoord)"))
        assertTrue(OS3_BG_FRAG.contains("uAnimTime"))
    }

    @Test
    fun cardFallbackStaysTranslucentInBothThemes() {
        val light = developerCardFallback(dark = false)
        val dark = developerCardFallback(dark = true)
        assertTrue(light.alpha < 0.85f)
        assertTrue(dark.alpha < 0.85f)
        assertTrue(light.alpha > 0.2f)
        assertTrue(dark.alpha > 0.2f)
        assertNotEquals(Color.White, light)
        assertNotEquals(Color.Black, dark)
        assertTrue(light.luminance() > 0.4f)
        assertTrue(dark.luminance() < 0.2f)
        assertFalse(developerCardUsesBlur(32, supported = true))
        assertFalse(developerCardUsesBlur(33, supported = false))
        assertTrue(developerCardUsesBlur(33, supported = true))
    }
}
