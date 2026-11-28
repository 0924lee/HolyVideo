package com.holyvideo.app.ui.compose

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class CoverFadeTest {
    @Test
    fun anOlderFadeCannotReplaceTheNewerOne() {
        val key = CoverFade.Key("cover-${System.nanoTime()}", 120, 80, 10_000)
        val older = CoverFade.begin(key)
        val newer = CoverFade.begin(key)
        val first = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()
        val second = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()
        assertFalse(CoverFade.publish(key, older, first))
        assertNull(CoverFade.peek(key))
        assertTrue(CoverFade.publish(key, newer, second))
        assertTrue(CoverFade.peek(key) === second)
        assertTrue(CoverFade.peek(key) === second)
    }
}
