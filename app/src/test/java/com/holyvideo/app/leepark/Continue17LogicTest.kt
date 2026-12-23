package com.holyvideo.app.leepark

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Continue17LogicTest {
    @Test
    fun upstreamV018AndroidFixesAreMerged() {
        val chapter = source("app/src/main/java/com/hentaipark/hentai_park/ChapterReader.kt")
        assertTrue(chapter.contains("fun removePreload(index: Int)"))
        assertTrue(chapter.contains("job.invokeOnCompletion { req.close() }"))
        assertFalse(chapter.contains("} finally {\n                    req.close()"))

        val voice = source("app/src/main/java/com/hentaipark/hentai_park/VoicePlayer.kt")
        assertTrue(voice.contains("var lineReady by mutableStateOf(false)"))
        assertTrue(voice.contains("var lineFailed by mutableStateOf(false)"))

        val player = source("app/src/main/java/com/hentaipark/hentai_park/ParkPlayer.kt")
        assertTrue(player.contains("fun createParkPlayer(context: Context, pool: Int = 1)"))

        val metadata = source("app/src/main/java/com/hentaipark/hentai_park/DetailMetadata.kt")
        assertTrue(metadata.contains("private fun DetailActionTag("))

        val reverse = source("app/src/main/java/com/hentaipark/hentai_park/ReverseSearch.kt")
        assertTrue(reverse.contains("site.optBoolean(\"vpnHint\")"))
        assertTrue(reverse.contains("R.drawable.crop_action"))
        assertTrue(source("app/src/main/res/drawable/crop_action.xml").contains("pathData"))

        val controls = source("app/src/main/java/com/hentaipark/hentai_park/ParkControls.kt")
        assertTrue(controls.contains("internal fun PageLoading()"))
        assertTrue(controls.contains("internal fun InlineLoading()"))

        val rust = source("leepark-native/native/park-ffi/src/source_service/discovery.rs")
        assertTrue(rust.contains("\"vpnHint\":manifest[\"network\"][\"vpnHint\"]"))
        val so = find("app/build/generated/leepark-native/jniLibs/arm64-v8a/libpark_ffi.so")
            ?: find("build/generated/leepark-native/jniLibs/arm64-v8a/libpark_ffi.so")
        assertNotNull("built libpark_ffi.so not found", so)
        assertTrue("built libpark_ffi.so should contain vpnHint", so!!.readBytes().containsAscii("vpnHint"))
    }

    @Test
    fun rootGlassAndPullRefreshStructureAvoidsStatusBarSeamAndFlingTrigger() {
        val theme = source("app/src/main/java/com/holyvideo/app/leepark/ParkTheme.kt")
        assertTrue(theme.contains("LocalParkBackgroundBackdrop"))
        assertTrue(theme.contains("layerBackdrop(backgroundBackdrop)"))

        val nav = source("app/src/main/java/com/hentaipark/hentai_park/RootNavigation.kt")
        assertTrue(nav.contains("LocalParkBackgroundBackdrop.current"))
        assertTrue(nav.contains("if (selected == 0 || selected == 3) Modifier else Modifier.statusBarsPadding()"))
        assertFalse(nav.contains("padding(bottom = barHeight)"))
        assertFalse(nav.contains("padding(bottom = barInset)"))

        val library = source("app/src/main/java/com/hentaipark/hentai_park/OfflineLibrary.kt")
        assertFalse(library.contains("WindowInsetsSides.Top + WindowInsetsSides.Horizontal"))
        assertTrue(library.contains("statusBarsPadding()"))

        val settings = source("app/src/main/java/com/hentaipark/hentai_park/SettingsPage.kt")
        assertTrue(settings.contains("LocalParkBackgroundBackdrop.current"))
        assertFalse(settings.contains("Modifier.fillMaxSize().systemBarsPadding()"))

        val recent = source("app/src/main/java/com/hentaipark/hentai_park/RecentHistoryCards.kt")
        assertTrue(recent.contains("recentHistoryTitleStyle(width)"))
        assertFalse(recent.contains("MaterialTheme.typography.titleSmall.copy("))

        val overlays = source("app/src/main/java/com/holyvideo/app/leepark/miuix3/Overlays.kt")
        assertTrue(overlays.contains("source != NestedScrollSource.UserInput"))
    }

    private fun ByteArray.containsAscii(text: String): Boolean {
        val needle = text.toByteArray(Charsets.US_ASCII)
        if (needle.isEmpty() || needle.size > size) return false
        outer@ for (i in 0..size - needle.size) {
            for (j in needle.indices) if (this[i + j] != needle[j]) continue@outer
            return true
        }
        return false
    }

    private fun find(relative: String): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return null
            val found = File(current, relative)
            if (found.isFile) return found
            dir = current.parentFile
        }
        return null
    }

    private fun source(relative: String): String =
        find(relative)?.readText() ?: error("$relative not found")
}
