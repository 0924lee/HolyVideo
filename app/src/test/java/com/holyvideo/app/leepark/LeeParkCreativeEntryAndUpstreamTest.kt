package com.holyvideo.app.leepark

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeeParkCreativeEntryAndUpstreamTest {
    private fun source(path: String): String {
        val candidates = listOf(File(path), File("..", path))
        val file = candidates.firstOrNull { it.isFile } ?: error("Source file not found: $path")
        return file.readText()
    }

    @Test
    fun creativeEntryImplementsCapsuleOverlayThemeAndFallback() {
        val morph = source("app/src/main/java/com/holyvideo/app/ui/compose/LeeParkMorphEntry.kt")
        val entry = source("app/src/main/java/com/holyvideo/app/ui/compose/LeeParkEntry.kt")
        val library = source("app/src/main/java/com/holyvideo/app/ui/compose/LibraryScreen.kt")
        val activity = source("app/src/main/java/com/holyvideo/app/leepark/LeeParkNativeActivity.kt")
        val manifest = source("app/src/main/AndroidManifest.xml")

        assertTrue(morph.contains("LeeParkMorphCapsule("))
        assertTrue(morph.contains("LeeParkMorphOverlay("))
        assertTrue(morph.contains("releaseLeeParkPlayers(context)"))
        assertTrue(morph.contains("skipDefaultTransition = true"))
        assertTrue(morph.contains("rememberAnimatorScale()"))
        assertTrue(entry.contains("OVERRIDE_TRANSITION_OPEN"))
        assertTrue(library.contains("LeeParkMorphCapsule("))
        assertTrue(library.contains("LeeParkMorphOverlay("))
        assertTrue(library.contains("Lifecycle.Event.ON_RESUME"))
        assertTrue(library.contains("hostTr(\"秘密基地\")"))
        assertTrue(activity.contains("leepark_morph_dark"))
        assertTrue(manifest.contains("Theme.HolyVideo.LeePark"))
    }

    @Test
    fun upstreamFiveImprovementsAreIntegrated() {
        val readerChrome = source("app/src/main/java/com/hentaipark/hentai_park/ReaderChrome.kt")
        val chapterReader = source("app/src/main/java/com/hentaipark/hentai_park/ChapterReader.kt")
        val vertical = source("app/src/main/java/com/hentaipark/hentai_park/VerticalMovies.kt")
        val detail = source("app/src/main/java/com/hentaipark/hentai_park/OnlineDetail.kt")
        val translationKt = source("app/src/main/java/com/hentaipark/hentai_park/Translation.kt")
        val translationRs = source("leepark-native/native/park-ffi/src/source_service/translation.rs")
        val indexJson = source("leepark-native/assets/sources/index.json")

        // f5eab15
        assertFalse(readerChrome.substringAfter("internal fun ReaderChapterEnd(").substringBefore("}\n\n").contains("verticalScroll("))
        assertTrue(chapterReader.contains("modifier = Modifier.verticalScroll(rememberScrollState())"))
        // 08b3442 + fb542f3
        assertTrue(vertical.contains("open || slots[next.identity]?.ready == true"))
        assertTrue(vertical.contains("ShareTouchWithPager(overlayTouch)"))
        assertTrue(vertical.contains("awaitUnclaimedDown(overlayTouch)"))
        // a16e2dd
        assertTrue(detail.contains("private fun RelatedWorkShelf("))
        assertTrue(detail.contains("relatedShelf(series)"))
        // 5a45a5b
        assertTrue(translationKt.contains("微软翻译"))
        assertTrue(translationRs.contains("www.bing.com"))
        // 10 plugins synced
        for (expected in listOf(
            "\"feedheiliao\"", "\"feedmrds\"", "\"feed51cg\"",
            "\"hanime1\"", "\"jm\"", "\"myfans\"",
            "\"pixiv\"", "\"rouvideo\"", "\"rouvideo-drama\"", "\"rule34video\"",
        )) {
            assertTrue("Missing plugin $expected", indexJson.contains(expected))
        }
        assertTrue(indexJson.contains("\"0.0.23\""))
        assertTrue(indexJson.contains("\"0.0.16\""))
        assertTrue(indexJson.contains("\"0.0.14\""))
        assertTrue(indexJson.contains("\"0.0.13\""))
        assertTrue(indexJson.contains("\"0.0.4\""))
    }
}
