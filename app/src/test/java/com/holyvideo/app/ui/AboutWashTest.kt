package com.holyvideo.app.ui

import androidx.compose.ui.graphics.luminance
import com.holyvideo.app.ui.compose.aboutWashColor
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutWashTest {
    @Test
    fun twoPhasesDifferAndStayReadable() {
        val lightEarly = aboutWashColor(0f, dark = false)
        val lightLate = aboutWashColor(0.45f, dark = false)
        val darkEarly = aboutWashColor(0.1f, dark = true)
        val darkLate = aboutWashColor(0.7f, dark = true)
        assertNotEquals(lightEarly, lightLate)
        assertNotEquals(darkEarly, darkLate)
        assertTrue(lightEarly.luminance() > 0.75f)
        assertTrue(lightLate.luminance() > 0.75f)
        assertTrue(darkEarly.luminance() < 0.28f)
        assertTrue(darkLate.luminance() < 0.28f)
    }
}
