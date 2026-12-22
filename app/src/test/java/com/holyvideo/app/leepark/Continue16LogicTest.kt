package com.holyvideo.app.leepark

import com.hentaipark.hentai_park.parkBarChain
import com.hentaipark.hentai_park.parkBarSurface
import com.hentaipark.hentai_park.parkTabDirection
import com.hentaipark.hentai_park.rootLabels
import com.holyvideo.app.shell.BarSurface
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Continue16LogicTest {
    @Test
    fun rootBarFollowsHostGlassPolicyForFourEntries() {
        assertEquals(4, rootLabels.size)
        assertEquals(BarSurface.Glass, parkBarSurface(glass = true, blur = true))
        assertEquals(BarSurface.Blur, parkBarSurface(glass = false, blur = true))
        assertEquals(BarSurface.Solid, parkBarSurface(glass = false, blur = false))

        assertEquals("miuix-glass", parkBarChain(glass = true, blur = false, hasBackdrop = true, sdk = 33))
        assertEquals("miuix-blur", parkBarChain(glass = false, blur = true, hasBackdrop = true, sdk = 33))
        assertEquals("fallback-solid", parkBarChain(glass = true, blur = false, hasBackdrop = false, sdk = 33))
        assertEquals("fallback-api", parkBarChain(glass = true, blur = false, hasBackdrop = true, sdk = 32))
        assertEquals("solid", parkBarChain(glass = false, blur = false, hasBackdrop = true, sdk = 33))
    }

    @Test
    fun rootPageTransitionDirectionFollowsTabOrder() {
        assertEquals(1, parkTabDirection(0, 3))
        assertEquals(1, parkTabDirection(1, 2))
        assertEquals(-1, parkTabDirection(3, 0))
        assertEquals(-1, parkTabDirection(2, 1))
        assertEquals(0, parkTabDirection(2, 2))
    }
}
