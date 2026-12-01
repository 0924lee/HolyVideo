package com.holyvideo.app.cms

import androidx.media3.common.MediaLibraryInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CmsIsolationTest {
    @Test
    fun media3StaysPinnedAtTheHlsVersion() {
        assertEquals("1.10.1", MediaLibraryInfo.VERSION)
        val gradle = text("app/build.gradle.kts")
        val catalog = text("gradle/libs.versions.toml")
        assertTrue(gradle.contains("resolutionStrategy.eachDependency"))
        assertTrue(gradle.contains("androidx.media3"))
        assertTrue(catalog.contains("media3 = \"1.10.1\""))
        assertTrue(catalog.contains("media3-exoplayer-hls"))
    }

    @Test
    fun cmsPlaybackDoesNotTouchTheExistingPlayer() {
        val root = sourceRoot()
        val cms = File(root, "com/holyvideo/app/cms")
        val banned = listOf("GSYVideoManager", "TwimgHttpFactory", "Exo2PlayerManager", "https://x.com", "https://twitter.com")
        cms.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            banned.forEach { token ->
                assertFalse("${file.name} mentions $token", text.contains(token))
            }
        }
        val headers = File(root, "com/holyvideo/app/player/MediaHeaders.kt").readText()
        assertTrue(headers.contains("https://x.com/"))
        val play = File(root, "com/holyvideo/app/ui/LibraryViewModel.kt").readText()
        val branch = play.substringAfter("fun play(catalogId: String)")
        val cmsGate = branch.indexOf("CmsPlayRoute.opensSource")
        val setCatalog = branch.indexOf("settings.setCatalog")
        assertTrue(cmsGate >= 0)
        assertTrue(setCatalog > cmsGate)
        assertTrue(play.contains("订阅源请在卡内刷新分类，或重新导入清单"))
        val repository = File(root, "com/holyvideo/app/data/LibraryRepository.kt").readText()
        assertTrue(repository.contains("SubscriptionParser.looksLike"))
        assertTrue(repository.contains("订阅源不会放进片单压缩包"))
        val keep = text("app/src/main/keepRules/app.keep")
        assertTrue(keep.contains("org.drinkless.tdlib.Client"))
        assertTrue(keep.contains("Exo2PlayerManager"))
        assertTrue(keep.contains("HlsMediaSource\$Factory"))
        assertTrue(keep.contains("com.holyvideo.app.cms.CmsRustls"))
    }

    private fun text(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }

    private fun sourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, "app/src/main/java")
            if (found.isDirectory) return found
            dir = current.parentFile
        }
        error("source root not found")
    }
}
