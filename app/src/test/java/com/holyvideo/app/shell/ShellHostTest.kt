package com.holyvideo.app.shell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShellHostTest {
    @Test
    fun leavingPlaybackDoesNotRestartTheDecoder() {
        val feed = source("FeedActivity.kt")
        val pause = functionBody(feed, "pauseForTab")
        assertTrue(pause.contains("GSYVideoManager.onPause()"))
        assertTrue(pause.contains("xPlayback.quiesce()"))
        assertTrue(pause.contains("httpNeighbors.onHostStop()"))
        assertFalse(pause.contains("playPosition"))
        assertFalse(pause.contains("releaseAllVideos"))
        val resume = functionBody(feed, "resumeFromTab")
        assertFalse(resume.contains("playPosition"))
        assertFalse(resume.contains("releaseAllVideos"))
        assertTrue(functionBody(feed, "playPosition").contains("place.tab != MainTab.Play"))
        assertTrue(feed.contains("onPlayCatalog()"))
        assertFalse(feed.contains("HorizontalPager"))
        val shell = source("AppShell.kt")
        assertTrue(shell.contains("HorizontalPager"))
        assertTrue(shell.contains("pacedCatalogSpring()"))
        assertTrue(shell.contains("animateScrollToPage"))
    }

    @Test
    fun themeCopyAndEffectsStayHonest() {
        val theme = source("ThemeScreen.kt")
        listOf("主题设置", "跟随系统", "浅色", "深色", "Monet 颜色", "模糊", "悬浮底栏", "液态玻璃").forEach {
            assertTrue(it, theme.contains(it))
        }
        assertTrue(theme.contains("资源和设置模糊底栏后面的页面。播放页是深色玻璃外观，透出视频，不折射画面"))
        assertTrue(theme.contains("资源和设置折射底栏后面的页面。播放页是深色玻璃外观，透出视频，不折射画面"))
        assertFalse(theme.contains("三页同一套"))
        assertFalse(theme.contains("播放画面用半透明底"))
        assertFalse(theme.contains("播放画面不做折射"))
        assertTrue(source("AppShell.kt").contains("layerBackdrop"))
        assertTrue(source("AppShell.kt").contains("slot.backdrop"))
        assertFalse(source("AppShell.kt").contains("rememberPlayerBackdrop"))
        assertFalse(source("AppShell.kt").contains("forPlaybackChrome"))
        assertFalse(source("AppShell.kt").contains("MainTabBar("))
        assertTrue(source("SharedTabBar.kt").contains("catalogMix"))
        assertTrue(source("SharedTabBar.kt").contains("BarTone"))
        assertFalse(source("SharedTabBar.kt").contains("HolyTheme(shown)"))
        assertTrue(source("SharedTabBar.kt").contains("forPlayBar()"))
        assertTrue(source("SharedTabBar.kt").contains("showsVideoThrough"))
        assertTrue(source("SharedTabBar.kt").contains("SyncSystemBars"))
        assertTrue(source("SharedTabBar.kt").contains("play-clear"))
        assertFalse(source("SharedTabBar.kt").contains("forPlaybackChrome"))
        val feed = source("FeedActivity.kt")
        assertTrue(feed.contains("shellSlide.sync"))
        assertTrue(feed.contains("onShellFrame"))
        assertTrue(feed.contains("playBar.invalidate()"))
        assertTrue(source("ShellSlideDriver.kt").contains("ShellMotion.slide"))
        assertTrue(feed.contains("warmCatalogShell"))
        assertFalse(feed.contains("* 0.22f"))
        assertTrue(feed.contains("setBackgroundColor(0)"))
        val warm = functionBody(feed, "warmCatalogShell")
        assertFalse(warm.contains("onPause"))
        assertFalse(warm.contains("playPosition"))
        assertFalse(warm.contains("postDelayed"))
        val slide = functionBody(feed, "syncShellVisibility")
        assertTrue(slide.contains("shellSlide.sync"))
        assertFalse(slide.contains("playPosition"))
        assertFalse(slide.contains("seekTo"))
        assertTrue(feed.contains("clipChildren = false"))
        assertTrue(functionBody(feed, "warmCatalogShell").contains("warmParkAllowed"))
        val driver = source("ShellSlideDriver.kt")
        assertTrue(driver.contains("pullFrame"))
        assertTrue(driver.contains("if (!slide && sliding) return"))
        assertTrue(driver.contains("previous?.cancel()"))
        val show = functionBody(feed, "showPlace")
        assertTrue(show.contains("pauseForTab()"))
        assertTrue(show.contains("resumeFromTab()"))
        assertFalse(show.contains("playPosition"))
        assertTrue(source("PlayerSample.kt").contains("samplesVideoFrames = false"))
        assertFalse(source("PlayerSample.kt").contains("PixelCopy"))
        assertFalse(source("PlayerSample.kt").contains("MediaProjection"))
        assertFalse(source("FeedActivity.kt").contains("PlayerSample"))
        assertFalse(source("FeedActivity.kt").contains("PixelCopy"))
        assertFalse(source("FeedActivity.kt").contains("getBitmap"))
        assertFalse(source("FeedActivity.kt").contains("AndroidView"))
        assertTrue(source("FeedActivity.kt").contains("advanceSample"))
        assertTrue(source("FeedActivity.kt").contains("shell.invalidate()"))
        assertTrue(source("CatalogBackdrop.kt").contains("sampleEpoch"))
        val plate = source("HolyLiquidBar.kt")
        val plateFn = plate.substring(plate.indexOf("fun Modifier.playGlassPlate"))
        assertFalse(plateFn.contains("Stroke"))
        assertFalse(plateFn.contains("drawBehind"))
        assertTrue(plate.contains("observeSample()"))
        assertFalse(plate.contains("InteractiveHighlight"))
        assertFalse(plate.contains("BlendMode.Plus"))
        assertFalse(plate.contains("graphicsLayer { alpha = catalog }"))
        assertFalse(plate.contains("graphicsLayer { alpha = paint.catalog }"))
        assertFalse(source("MainTabBar.kt").contains("graphicsLayer { alpha = paint.catalog }"))
        assertTrue(plate.contains("paint.pill.copy(alpha = paint.pill.alpha * pillAlpha)"))
        assertTrue(plate.contains("dampedDrag.modifier"))
        assertTrue(plate.contains("pressProgress"))
        assertTrue(source("FeedActivity.kt").contains("CatalogBackdropSlot"))
        assertTrue(source("FeedActivity.kt").contains("SharedTabBar("))
        assertFalse(functionBody(source("FeedActivity.kt"), "syncShellVisibility").contains("!pages && bar"))
        val bar = source("MainTabBar.kt")
        assertTrue(bar.contains("if (glassOn) {"))
        assertTrue(bar.contains("HolyLiquidCapsule"))
        assertTrue(bar.contains("catalogBlur"))
        assertTrue(bar.contains("play-clear"))
        assertTrue(bar.contains("videoUnderlay"))
        assertFalse(bar.contains("PlayerSample"))
        assertFalse(bar.contains("getBitmap"))
        assertFalse(bar.contains("PixelCopy"))
        assertTrue(bar.contains("videoSample"))
        assertTrue(bar.contains("PlayBarVideoPlate"))
        assertTrue(bar.contains("backdrop = if (record) local else null"))
        assertTrue(bar.contains("CatalogWash()"))
        val playVideo = source("PlayBarVideo.kt")
        assertTrue(playVideo.contains("getBitmap"))
        assertTrue(playVideo.contains("TextureView"))
        assertFalse(playVideo.contains("PixelCopy"))
        assertFalse(playVideo.contains("layerBackdrop"))
        assertFalse(source("HolyLiquidBar.kt").contains("PlayBarVideo"))
        assertFalse(source("HolyLiquidBar.kt").contains("getBitmap"))
        assertTrue(bar.contains("ANIMATOR_DURATION_SCALE"))
        assertFalse(bar.contains("GLASS_SHADER"))
        assertFalse(bar.contains("RuntimeShader"))
        val liquid = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/liquid")
        val joined = liquid.walkTopDown().filter { it.isFile }.joinToString("\n") { it.readText() }
        assertTrue(joined.contains("fun BackdropEffectScope.lens"))
        assertTrue(joined.contains("fun BackdropEffectScope.vibrancy"))
        assertTrue(joined.contains("fun Modifier.innerShadow"))
        assertTrue(joined.contains("class DampedDragAnimation"))
        assertTrue(joined.contains("drawBackdrop"))
        assertTrue(joined.contains("SPDX-License-Identifier: Apache-2.0"))
        assertTrue(joined.contains("Kyant0/AndroidLiquidGlass"))
        assertTrue(joined.contains("top.yukonga.miuix.kmp.material.EdgeStroke"))
        assertTrue(joined.contains("drawEdgeStroke"))
        assertFalse(joined.contains("kernelsu", ignoreCase = true))
        assertFalse(joined.contains("tiann"))
        assertFalse(joined.contains("me.weishu"))
        assertFalse(joined.contains("GLASS_SHADER"))
        val shell = File(repoRoot(), "app/src/main/java/com/holyvideo/app/shell/Appearance.kt").readText()
        assertTrue(shell.contains("需要 Android 12"))
        assertTrue(shell.contains("需要 Android 13"))
        assertTrue(shell.contains("先打开悬浮底栏"))
        assertTrue(shell.contains("0xFF3482FF"))
        assertTrue(shell.contains("BLUR_SDK = 33"))
        assertTrue(shell.contains("fallback-api"))
    }

    private fun functionBody(source: String, name: String): String {
        val start = source.indexOf("private fun $name(")
        assertTrue(name, start >= 0)
        val next = source.indexOf("\n    private fun ", start + 1)
        return source.substring(start, if (next < 0) source.length else next)
    }

    private fun source(name: String): String {
        val root = File(repoRoot(), "app/src/main/java")
        return root.walkTopDown().first { it.isFile && it.name == name }.readText()
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found from ${System.getProperty("user.dir")}")
    }
}
