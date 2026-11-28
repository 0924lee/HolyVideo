package com.holyvideo.app.shell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ShellFrameLogTest {
    @Test
    fun stopsAfterTheSlideCapAndWritesOnlyTimes() {
        val file = File.createTempFile("shell-frames", ".txt")
        val log = ShellFrameLog(file)
        repeat(ShellFrameLog.MAX_SLIDES) { log.onSlide() }
        log.onSlide()
        log.onFrame(
            ShellFrameSample(
                uptimeMs = 1L,
                idealMs = 8.3f,
                actualMs = 8.3f,
                lateMs = 0.4f,
                stepMs = 8L,
                droppedMs = 0L,
                x = 120.5f,
            ),
        )
        log.close()
        val text = file.readText()
        assertTrue(text.contains("slide ${ShellFrameLog.MAX_SLIDES}"))
        assertFalse(text.contains("slide ${ShellFrameLog.MAX_SLIDES + 1}"))
        assertFalse(text.contains("uptimeMs="))
        assertFalse(text.contains("@"))
        assertFalse(text.contains("com.holyvideo"))
    }
}
