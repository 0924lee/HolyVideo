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
    fun manifestPutsNativeLeeParkInItsProcessWithoutLegacyFlutterComponents() {
        val manifest = repoFile("app/src/main/AndroidManifest.xml")
        val application = manifest.substringBefore("<activity")
        assertFalse(application.contains("android:process"))
        assertFalse(application.contains("enableOnBackInvokedCallback"))
        assertFalse("all :leepark components must be merged into the main process", manifest.contains("android:process=\":leepark\""))
        val native = openingTag(manifest, "com.holyvideo.app.leepark.LeeParkNativeActivity")
        assertFalse(native.contains("android:process"))
        assertTrue(native.contains("android:exported=\"false\""))
        listOf(
            "com.hentaipark.hentai_park.LibraryUpdateJob",
            "com.hentaipark.hentai_park.LiveCaptureService",
            "com.hentaipark.hentai_park.DownloadService",
            "com.hentaipark.hentai_park.VoicePlaybackService",
            "com.hentaipark.hentai_park.UpgradeRecoveryJob",
            "com.hentaipark.hentai_park.UpgradeReceiver",
            "com.hentaipark.hentai_park.ExportFileProvider",
            "com.hentaipark.hentai_park.MainActivity",
        ).forEach { name ->
            assertFalse(name, openingTag(manifest, name).contains("android:process"))
        }
        listOf(
            "com.Leepark.Lee_park.MainActivity",
            "com.Leepark.Lee_park.SubscriptionJob",
            "com.Leepark.Lee_park.DownloadService",
            "com.Leepark.Lee_park.VoicePlaybackService",
            "com.Leepark.Lee_park.LeeParkFileProvider",
            "io.flutter",
        ).forEach { name -> assertFalse(name, manifest.contains(name)) }
        listOf(".ui.FeedActivity", ".challenge.ChallengeActivity", ".ui.LibraryActivity", ".cms.CmsPlayerActivity").forEach { name ->
            assertFalse(name, openingTag(manifest, name).contains("android:process"))
            assertFalse(name, openingTag(manifest, name).contains("enableOnBackInvokedCallback"))
        }
    }

    @Test
    fun leeParkProcessSkipsTheMainStartupAndIsolatesWebViewBeforeIt() {
        val app = repoFile("app/src/main/java/com/holyvideo/app/HolyVideoApp.kt")
        assertFalse(app.contains("isolateLeeParkWebViewDirectory"))
        assertFalse(app.contains("isLeeParkProcess"))
        assertFalse(app.contains("themeSnapshotReady"))
        assertFalse(app.contains("awaitStartupThemeSnapshot"))
        assertTrue(app.contains("NativeCrashLog.install"))
        assertTrue(app.contains("installLoopbackProxyBypass()"))
        assertTrue(app.contains("override fun onTrimMemory("))
        assertTrue(app.contains("DecodedCovers.clearAll()"))
        assertTrue(app.contains("DecodedCovers.trimAll(0.5f)"))
        assertFalse(app.contains("FlutterEngine"))

        val parkApp = repoFile("app/src/main/java/com/hentaipark/hentai_park/ParkApplication.kt")
        assertFalse("must not override global Media3 Log.setLogger", parkApp.contains("Log.setLogger"))
        assertTrue(parkApp.contains("ensureParkRuntimeInitialized"))
        assertTrue(parkApp.contains("loopbackProxyInstalled"))

        val profile = repoFile("app/src/main/java/com/hentaipark/hentai_park/LeeParkWebProfile.kt")
        assertTrue(profile.contains("DEFAULT_PROFILE_NAME = \"leepark_default\""))
        assertTrue(profile.contains("canClearAllCookies()"))

        val theme = repoFile("app/src/main/java/com/holyvideo/app/leepark/ParkTheme.kt")
        assertTrue(theme.contains("collectAsStateWithLifecycle"))
        assertFalse(theme.contains("FileObserver"))
        assertFalse(theme.contains("600L"))

        val entry = repoFile("app/src/main/java/com/holyvideo/app/ui/compose/LeeParkEntry.kt")
        assertFalse(entry.contains("awaitStartupThemeSnapshot"))
        assertTrue(entry.contains("releaseLeeParkPlayers(context)"))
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
        val unload = functionBody(feed, "releasePlayersForBackground")
        assertTrue(unload.contains("GSYVideoManager.releaseAllVideos()"))
        assertTrue(unload.contains("xPlayback.release()"))
        assertTrue(unload.contains("preloader.cancel()"))
        assertTrue(unload.contains("setPlaybackWindow(null, null, null, null)"))
        assertTrue(unload.contains("cancelWarm()"))
        assertTrue(feed.contains("fun restartReleasedPlayback()"))
        val stop = feed.substring(feed.indexOf("override fun onStop"), feed.indexOf("internal fun releasePlayersForBackground"))
        assertTrue(stop.contains("releasePlayersForBackground()"))
        val entry = repoFile("app/src/main/java/com/holyvideo/app/ui/compose/LeeParkEntry.kt")
        assertTrue(entry.contains("releasePlayersForBackground()"))
        assertTrue(feed.contains("if (place.tab == MainTab.Play && !backgroundIoHeld) httpNeighbors.onHostStart()"))
    }

    @Test
    fun legacyFlutterSourcesAndBuildDependenciesAreRemoved() {
        assertFalse(repoExists("leepark"))
        assertFalse(repoExists("leepark/android"))
        assertFalse(repoExists("app/src/main/java/com/Leepark/Lee_park/MainActivity.kt"))
        assertFalse(repoExists("app/src/main/java/com/holyvideo/app/leepark/ParkApp.kt"))
        assertFalse(repoExists("app/src/main/java/com/holyvideo/app/leepark/ParkSubscriptionBackground.kt"))
        assertTrue(repoExists("app/src/main/java/com/Leepark/Lee_park/LeeParkThemeSnapshot.kt"))
        assertTrue(repoExists("app/src/main/java/com/Leepark/Lee_park/NativeCrashLog.kt"))
        assertTrue(repoExists("app/src/main/java/com/holyvideo/app/leepark/LeeParkNativeActivity.kt"))
        val manifest = repoFile("app/src/main/AndroidManifest.xml")
        assertFalse(manifest.contains("io.flutter"))
        assertFalse(manifest.contains("com.Leepark"))
        val gradle = repoFile("app/build.gradle.kts")
        assertFalse(gradle.contains("flutter_debug"))
        assertFalse(gradle.contains("flutter_release"))
        assertFalse(gradle.contains("buildLeeParkAar"))
        assertTrue(gradle.contains("buildLeeParkNative"))
        val settings = repoFile("settings.gradle.kts")
        assertFalse(settings.contains("flutter"))
        assertFalse(settings.contains("leepark/build"))
        val storage = repoFile("app/src/main/java/com/hentaipark/hentai_park/Storage.kt")
        assertFalse(storage.contains("com.it_nomads.fluttersecurestorage"))
        assertTrue(storage.contains("NativeSecureStorage"))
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
        val start = listOf("private fun $name(", "internal fun $name(")
            .map { source.indexOf(it) }
            .filter { it >= 0 }
            .minOrNull() ?: -1
        assertTrue(name, start >= 0)
        val next = listOf("\n    private fun ", "\n    internal fun ")
            .map { source.indexOf(it, start + 1) }
            .filter { it >= 0 }
            .minOrNull() ?: -1
        return source.substring(start, if (next < 0) source.length else next)
    }


    private fun repoExists(path: String): Boolean {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, path).exists()) return true
            dir = current.parentFile
        }
        return false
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
