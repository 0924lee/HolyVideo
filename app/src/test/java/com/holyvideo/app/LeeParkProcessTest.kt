package com.holyvideo.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LeeParkProcessTest {
    @Test
    fun processNameOnlyMatchesTheLeeParkSuffix() {
        assertTrue(isLeeParkProcess("com.holyvideo.app:leepark"))
        assertFalse(isLeeParkProcess("com.holyvideo.app"))
        assertFalse(isLeeParkProcess("com.holyvideo.app:leepark:extra"))
        assertFalse(isLeeParkProcess(""))
        assertEquals(":leepark", LEEPARK_PROCESS_SUFFIX)
        assertEquals("leepark", LEEPARK_WEBVIEW_SUFFIX)
        assertTrue(LEEPARK_WEBVIEW_SUFFIX.all { it.isLetterOrDigit() })
    }

    @Test
    fun manifestPutsLeeParkAloneInItsProcessAndOptsOutOfPredictiveBack() {
        val manifest = repoFile("app/src/main/AndroidManifest.xml")
        val application = manifest.substringBefore("<activity")
        assertFalse(application.contains("android:process"))
        assertFalse(application.contains("enableOnBackInvokedCallback"))
        listOf(
            "com.Leepark.Lee_park.MainActivity",
            "com.Leepark.Lee_park.SubscriptionJob",
            "com.Leepark.Lee_park.DownloadService",
            "com.Leepark.Lee_park.VoicePlaybackService",
            "com.Leepark.Lee_park.LeeParkFileProvider",
        ).forEach { name ->
            assertTrue(name, openingTag(manifest, name).contains("android:process=\":leepark\""))
        }
        val activity = openingTag(manifest, "com.Leepark.Lee_park.MainActivity")
        assertTrue(activity.contains("android:enableOnBackInvokedCallback=\"false\""))
        assertEquals(1, Regex("enableOnBackInvokedCallback").findAll(manifest).count())
        listOf(".ui.FeedActivity", ".challenge.ChallengeActivity", ".ui.LibraryActivity", ".cms.CmsPlayerActivity").forEach { name ->
            assertFalse(name, openingTag(manifest, name).contains("android:process"))
            assertFalse(name, openingTag(manifest, name).contains("enableOnBackInvokedCallback"))
        }
    }

    @Test
    fun leeParkProcessSkipsTheMainStartupAndIsolatesWebViewBeforeIt() {
        val app = repoFile("app/src/main/java/com/holyvideo/app/HolyVideoApp.kt")
        val attach = app.substring(app.indexOf("override fun attachBaseContext"), app.indexOf("override fun onCreate"))
        assertTrue(attach.contains("isLeeParkProcess(currentProcessName())"))
        assertTrue(attach.contains("isolateLeeParkWebViewDirectory()"))
        val onCreate = app.substring(app.indexOf("override fun onCreate"), app.indexOf("private fun savedCacheBytes"))
        val branch = onCreate.indexOf("isLeeParkProcess(currentProcessName())")
        val library = onCreate.indexOf("LibraryRepository")
        assertTrue(branch in 0 until library)
        assertTrue(onCreate.substring(branch, library).contains("return"))
        assertTrue(onCreate.contains("NativeCrashLog.install"))
        assertFalse(app.contains("FlutterEngine"))
        val process = repoFile("app/src/main/java/com/holyvideo/app/HolyVideoProcess.kt")
        assertTrue(process.contains("Application.getProcessName()"))
        assertTrue(process.contains("WebView.setDataDirectorySuffix(LEEPARK_WEBVIEW_SUFFIX)"))
        assertTrue(process.contains("Build.VERSION.SDK_INT >= 28"))
    }

    @Test
    fun feedPausesNeighborIoWhileCoveredAndRestoresItOnThePlayTab() {
        val feed = repoFile("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        val pause = feed.substring(feed.indexOf("override fun onPause"), feed.indexOf("private fun holdBackgroundIo"))
        assertTrue(pause.contains("xPlayback.quiesce()"))
        assertTrue(pause.contains("GSYVideoManager.onPause()"))
        assertTrue(pause.contains("holdBackgroundIo()"))
        val hold = functionBody(feed, "holdBackgroundIo")
        assertTrue(hold.contains("httpNeighbors.onHostStop()"))
        assertTrue(hold.contains("telegramPreload?.cancel()"))
        assertTrue(hold.contains("setPlaybackWindow(telegramCurrentKey, null, null, null)"))
        assertTrue(hold.contains("cancelWarm()"))
        val release = functionBody(feed, "releaseBackgroundIo")
        assertTrue(release.contains("httpNeighbors.onHostStart()"))
        assertTrue(release.contains("restoreNeighborWarm()"))
        val restore = functionBody(feed, "restoreNeighborWarm")
        assertTrue(restore.contains("warmTelegram"))
        assertTrue(restore.contains("warmPikPak"))
        assertTrue(feed.contains("if (place.tab == MainTab.Play && !backgroundIoHeld) httpNeighbors.onHostStart()"))
        val activity = repoFile("app/src/main/java/com/Leepark/Lee_park/MainActivity.kt")
        assertTrue(activity.contains("applyRefreshRate()"))
        assertTrue(activity.substring(activity.indexOf("override fun onCreate"), activity.indexOf("override fun onResume")).contains("applyRefreshRate()"))
        assertTrue(activity.substring(activity.indexOf("override fun onResume"), activity.indexOf("override fun onPostResume")).contains("applyRefreshRate()"))
    }

    @Test
    fun androidPageTransitionsAreNotPredictive() {
        val theme = repoFile("leepark/lib/ui/theme.dart")
        assertTrue(theme.contains("TargetPlatform.android: ZoomPageTransitionsBuilder()"))
        assertFalse(theme.contains("PredictiveBackPageTransitionsBuilder"))
        assertTrue(theme.contains("再按一次"))
    }

    private fun openingTag(manifest: String, name: String): String {
        val marker = "android:name=\"$name\""
        val at = manifest.indexOf(marker)
        assertTrue(name, at >= 0)
        val start = manifest.lastIndexOf("<", at)
        val end = manifest.indexOf(">", at)
        return manifest.substring(start, end + 1)
    }

    private fun functionBody(source: String, name: String): String {
        val start = source.indexOf("private fun $name(")
        assertTrue(name, start >= 0)
        val next = source.indexOf("\n    private fun ", start + 1)
        return source.substring(start, if (next < 0) source.length else next)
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
