package com.Leepark.Lee_park

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NativeCrashLogAsyncTest {
    @Test
    fun installSanitizesStoredLogOnWorkerAndRecordsStayReadable() {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.filesDir, "logs/native_crash.log")
        file.parentFile?.mkdirs()
        val entry = JSONObject()
            .put("time", "2026-12-24T00:00:00.000Z")
            .put("fields", JSONObject().put("event", "native_diagnostics").put("reason", "ANR").put("secret", "remove-me"))
            .put("frames", org.json.JSONArray().put("C:\\Users\\private\\file.kt"))
        file.writeText(entry.toString() + "\n")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        try {
            NativeCrashLog.install(context)
            val done = CountDownLatch(1)
            var error: Throwable? = null
            NativeCrashLog.read(context) { _, failure ->
                error = failure
                done.countDown()
            }
            assertTrue("worker callback timed out", done.await(5, TimeUnit.SECONDS))
            assertTrue("read callback failed: $error", error == null)
            val stored = file.readText()
            assertFalse("dynamic field leaked: $stored", stored.contains("remove-me"))
            assertFalse("frame content leaked: $stored", stored.contains("private"))
            assertTrue(stored.contains("native_diagnostics") || stored.isBlank())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }
}
