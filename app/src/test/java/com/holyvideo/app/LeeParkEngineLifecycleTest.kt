package com.holyvideo.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LeeParkEngineLifecycleTest {
    @Test
    fun leeParkActivityCachesFlutterEngineInsideLeeParkProcess() {
        val activity = repoFile("app/src/main/java/com/Leepark/Lee_park/MainActivity.kt")
        assertTrue(activity.contains("FlutterEngineCache"))
        assertTrue(activity.contains("provideFlutterEngine"))
        assertTrue(activity.contains("shouldDestroyEngineWithHost(): Boolean = false"))
        assertTrue(activity.contains("ENGINE_ID"))
        assertTrue(activity.contains("leepark_cached_engine"))
        assertTrue(activity.contains("override fun cleanUpFlutterEngine"))
        assertTrue(activity.contains("override fun configureFlutterEngine"))
        // 热引擎跳过 super 注册，避免 NSF-155 二次附着。
        assertTrue(activity.contains("pluginsReady"))
        assertTrue(activity.contains("isExecutingDart"))
        val clean = activity.substring(
            activity.indexOf("override fun cleanUpFlutterEngine"),
            activity.indexOf("override fun onNewIntent"),
        )
        assertTrue(clean.contains("setMethodCallHandler(null)"))
        assertTrue(clean.contains("DownloadService.detach"))
        assertTrue(clean.contains("mediaRemuxer?.shutdown()"))
        assertTrue(clean.contains("super.cleanUpFlutterEngine"))
        // 不在 cleanUp 里 destroy / removeAll 插件。
        assertFalse(clean.contains("FlutterEngineCache.getInstance().remove"))
        assertFalse(clean.contains(".destroy()"))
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
