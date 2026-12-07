package com.holyvideo.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LeeParkEngineLifecycleTest {
    @Test
    fun leeParkActivityDoesNotCacheFlutterEngineAcrossHosts() {
        val activity = repoFile("app/src/main/java/com/Leepark/Lee_park/MainActivity.kt")
        assertFalse(activity.contains("FlutterEngineCache"))
        assertFalse(activity.contains("provideFlutterEngine"))
        assertFalse(activity.contains("shouldDestroyEngineWithHost(): Boolean = false"))
        assertFalse(activity.contains("ENGINE_ID"))
        assertTrue(activity.contains("override fun cleanUpFlutterEngine"))
        assertTrue(activity.contains("override fun configureFlutterEngine"))
        // cleanUp still detaches channels; default host destroys the engine with the activity.
        val clean = activity.substring(activity.indexOf("override fun cleanUpFlutterEngine"), activity.indexOf("override fun onNewIntent"))
        assertTrue(clean.contains("DownloadService.detach"))
        assertTrue(clean.contains("mediaRemuxer?.shutdown()"))
        assertTrue(clean.contains("super.cleanUpFlutterEngine"))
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
