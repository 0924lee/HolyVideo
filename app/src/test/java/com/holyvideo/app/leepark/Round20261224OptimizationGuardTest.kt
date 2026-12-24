package com.holyvideo.app.leepark

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards the non-visual optimization changes against accidental rollback. */
class Round20261224OptimizationGuardTest {
    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: error("root not found")
            val file = File(current, relative)
            if (file.isFile) return file.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }

    @Test
    fun r8RulesDropBroadLeeParkKeepButKeepReflectiveBoundaries() {
        val keep = source("app/src/main/keepRules/app.keep")
        assertFalse(keep.contains("-keep class com.holyvideo.app.leepark.**"))
        assertFalse(keep.contains("HlsMediaSource\$Factory"))
        assertFalse(keep.contains("ProgressiveMediaSource\$Factory"))
        assertFalse(keep.contains("@android.webkit.JavascriptInterface"))
        for (rule in listOf(
            "-keep class uniffi.** { *; }",
            "-keep class com.sun.jna.** { *; }",
            "-keep class com.holyvideo.app.cms.CmsRustls { *; }",
            "-keep class com.holyvideo.app.plugin.QuickJsNative { *; }",
            "-keep class com.holyvideo.app.player.SafeExoPlayerCacheManager",
        )) {
            assertTrue("missing keep boundary: $rule", keep.contains(rule))
        }
        val build = source("app/build.gradle.kts")
        assertTrue(build.contains("useLegacyPackaging = true"))
        assertTrue(build.contains("Store native libraries compressed to keep the APK small."))
    }

    @Test
    fun nativeBridgesCacheGlobalRefAndReuseReadBuffer() {
        val quickjs = source("native/hv_qjs.c")
        assertTrue(quickjs.contains("JNI_OnLoad"))
        assertTrue(quickjs.contains("NewGlobalRef"))
        assertTrue(quickjs.contains("DeleteLocalRef"))
        assertTrue(quickjs.contains("g_quickjs_class"))
        assertTrue(quickjs.contains("cleanup:"))
        assertFalse(Regex("DeleteGlobalRef\\([^\\n]*g_quickjs_class").containsMatchIn(quickjs))

        val rust = source("rust/cms-tls/src/jni_bridge.rs")
        assertTrue(rust.contains("read_buf: Vec<u8>"))
        assertTrue(rust.contains("bytes_as_i8(&session.read_buf[..size])"))
        assertTrue(rust.contains("env.auto_local(item)"))
        assertFalse(rust.contains("vec![0u8; length as usize]"))
    }

    @Test
    fun startupReadsAndCacheConfigAreOffMainAndRaceSafe() {
        val app = source("app/src/main/java/com/holyvideo/app/HolyVideoApp.kt")
        assertFalse(app.contains("runBlocking"))
        assertTrue(app.contains("settings.readStartup()"))
        assertTrue(app.contains("settings.writeStartupThemeSnapshot"))
        assertTrue(app.contains("playbackCacheConfig.provide"))
        assertTrue(app.contains("awaitStartupThemeSnapshot"))
        val store = source("app/src/main/java/com/holyvideo/app/data/SettingsStore.kt")
        assertTrue(store.contains("fun writeStartupThemeSnapshot"))
        assertTrue(store.contains("appearanceWrites.incrementAndGet()"))
        val entry = source("app/src/main/java/com/holyvideo/app/ui/compose/LeeParkEntry.kt")
        assertTrue(entry.contains("awaitStartupThemeSnapshot()"))
        val config = source("app/src/main/java/com/holyvideo/app/player/PlaybackCacheConfig.kt")
        assertTrue(config.contains("ensureConfigured()"))
        assertTrue(config.contains("SafeExoPlayerCacheManager"))
    }

    @Test
    fun composePhaseAndListOptimizationsStayInPlace() {
        val switch = source("app/src/main/java/com/holyvideo/app/ui/compose/HolyFields.kt")
        assertTrue(switch.contains(".offset {"))
        assertTrue(switch.contains("SwitchTrack.mix(travel.value"))
        val cover = source("app/src/main/java/com/hentaipark/hentai_park/CoverMotion.kt")
        assertTrue(cover.contains("rewind(); addRoundRect"))
        val picture = source("app/src/main/java/com/hentaipark/hentai_park/CoverPicture.kt")
        assertTrue(picture.contains("internal fun boxBlurPass("))
        val adapter = source("app/src/main/java/com/holyvideo/app/ui/FeedAdapter.kt")
        assertTrue(adapter.contains("DiffUtil.calculateDiff"))
        assertFalse(adapter.contains("notifyDataSetChanged()"))
        val discovery = source("app/src/main/java/com/hentaipark/hentai_park/Discovery.kt")
        assertTrue(discovery.contains("contentType = { \"feed-grid-row\" }"))
        assertTrue(discovery.contains("contentType = { \"feed-list-row\" }"))
        val bundle = source("app/src/main/java/com/hentaipark/hentai_park/BundleReader.kt")
        assertTrue(bundle.contains("contentType = { \"bundle-cue\" }"))
        assertTrue(bundle.contains("contentType = { \"bundle-paragraph\" }"))
    }

    @Test
    fun auditFixesStayInPlace() {
        val painter = source("app/src/main/java/com/holyvideo/app/ui/compose/effect/BgEffectPainter.kt")
        assertTrue(painter.contains("val brush: Brush by lazy"))
        val cms = source("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        assertTrue(cms.contains("\"\${item.vodId.ifBlank { item.name }}#\$index\""))
        val offline = source("app/src/main/java/com/hentaipark/hentai_park/OfflineLibrary.kt")
        assertTrue(offline.contains("checkFavorites(store,selectedCategory"))
        assertTrue(offline.contains("ParkSettingsCache.invalidate(context)"))
        val feed = source("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        val clearBody = feed.substringAfter("private fun clearPlaybackCache()").substringBefore("private fun bindUpdateSheet()")
        assertTrue(clearBody.contains("Dispatchers.IO"))
        assertTrue(clearBody.contains("CmsDiskRangeCache.clearAll()"))
        val library = source("app/src/main/java/com/holyvideo/app/ui/compose/LibraryScreen.kt")
        assertTrue(library.contains("emptyLibraryGlyphLock"))
        val rust = source("rust/cms-tls/src/jni_bridge.rs")
        assertTrue(rust.contains("const MAX_READ_BUF: usize = 256 * 1024;"))
        assertTrue(rust.contains("if offset < 0"))
        val qjs = source("native/hv_qjs.c")
        assertTrue(qjs.contains("Never invoke JVM class loading or method lookup while holding g_quickjs_cache_lock."))
    }
}
