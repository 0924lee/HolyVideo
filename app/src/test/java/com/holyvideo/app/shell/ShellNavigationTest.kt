package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellNavigationTest {
    @Test
    fun tabsArePlaybackResourcesAndSettings() {
        assertEquals(listOf("播放", "资源", "设置"), ShellNavigation.tabs.map(ShellNavigation::label))
    }

    @Test
    fun backWalksThemeThenSettingsThenPlayback() {
        val theme = ShellNavigation.openTheme()
        assertEquals(ShellPlace(MainTab.Settings), ShellNavigation.back(theme))
        assertEquals(ShellPlace(MainTab.Play), ShellNavigation.back(ShellPlace(MainTab.Settings)))
        assertEquals(ShellPlace(MainTab.Play), ShellNavigation.back(ShellPlace(MainTab.Resources)))
        assertEquals(ShellPlace(MainTab.Resources), ShellNavigation.back(ShellNavigation.openImport()))
        assertNull(ShellNavigation.back(ShellPlace(MainTab.Play)))
        val source = ShellNavigation.openCms("maccms.example.com")
        val detail = ShellNavigation.openCmsDetail(source, "7", "示例", "https://cdn.example/a.jpg")
        assertEquals(ShellPage.CmsSource, ShellNavigation.back(detail)?.page)
        assertEquals("", ShellNavigation.back(detail)?.cmsVodId)
        assertEquals(ShellPlace(MainTab.Resources), ShellNavigation.back(source))
        assertFalse(ShellNavigation.showBar(source, landscape = false, chromeVisible = true, keyboardOpen = false))
        assertFalse(ShellNavigation.showBar(detail, landscape = false, chromeVisible = true, keyboardOpen = false))
        val next = ShellNavigation.openCmsDetail(detail, "8", "下一集", "https://cdn.example/b.jpg")
        val restored = ShellNavigation.back(next)
        assertEquals(ShellPage.CmsDetail, restored?.page)
        assertEquals("7", restored?.cmsVodId)
        assertEquals("示例", restored?.cmsTitle)
        assertEquals("https://cdn.example/a.jpg", restored?.cmsPic)
        val posted = ShellNavigation.openCmsDetail(source, "9", "帖子", "https://cdn.example/c.jpg", "post")
        val nested = ShellNavigation.openCmsDetail(posted, "10", "下一条", "https://cdn.example/d.jpg", "post")
        val backPost = ShellNavigation.back(nested)
        assertEquals("post", backPost?.cmsStream)
        assertEquals("9", backPost?.cmsVodId)
        val packed = packCmsFrames(listOf(CmsFrame("7", "示例", "https://cdn.example/a.jpg")))
        assertEquals("示例", unpackCmsFrames(packed).single().title)
        assertEquals("https://cdn.example/a.jpg", unpackCmsFrames(packed).single().pic)
    }

    @Test
    fun selectingATabDropsTheSubpage() {
        assertEquals(ShellPlace(MainTab.Play), ShellNavigation.select(MainTab.Play))
        assertEquals(ShellPage.Root, ShellNavigation.select(MainTab.Resources).page)
    }

    @Test
    fun miniOffUsesTheWideCapsuleAndMiniKeepsTheShortOne() {
        val wide = DockedBarSpec.metrics(3, 360f)
        assertEquals(12f, wide.sideDp, 0.01f)
        assertEquals(336f, wide.capsuleDp, 0.01f)
        assertEquals(8f, wide.innerDp, 0.01f)
        assertEquals(54, DockedBarSpec.CAPSULE_DP)
        assertEquals(48, DockedBarSpec.PILL_DP)
        assertEquals(5, DockedBarSpec.OVERHANG_DP)
        assertEquals(25, DockedBarSpec.ICON_DP)
        assertEquals(11, DockedBarSpec.LABEL_DP)
        assertEquals(16, DockedBarSpec.LARGE_LABEL_DP)
        val mini = FloatingBarSpec.metrics(3, 360f)
        assertTrue(mini.capsuleDp < wide.capsuleDp)
        assertTrue(mini.sideDp > wide.sideDp)
        assertTrue(ShellNavigation.showBar(ShellPlace(MainTab.Resources), false, true, false))
        assertTrue(ShellNavigation.showBar(ShellPlace(MainTab.Play), false, true, false))
    }

    @Test
    fun barHidesForLandscapeKeyboardSubpagesAndHiddenChrome() {
        val play = ShellPlace(MainTab.Play)
        val resources = ShellPlace(MainTab.Resources)
        val theme = ShellNavigation.openTheme()
        assertTrue(ShellNavigation.showBar(play, landscape = false, chromeVisible = true, keyboardOpen = false))
        assertFalse(ShellNavigation.showBar(play, landscape = true, chromeVisible = true, keyboardOpen = false))
        assertFalse(ShellNavigation.showBar(play, landscape = false, chromeVisible = false, keyboardOpen = false))
        assertFalse(ShellNavigation.showBar(resources, landscape = false, chromeVisible = true, keyboardOpen = true))
        assertFalse(ShellNavigation.showBar(theme, landscape = false, chromeVisible = true, keyboardOpen = false))
        assertFalse(ShellNavigation.showBar(ShellNavigation.openImport(), landscape = false, chromeVisible = true, keyboardOpen = false))
        assertFalse(ShellNavigation.showBar(ShellNavigation.openAbout(), landscape = false, chromeVisible = true, keyboardOpen = false))
        assertTrue(ShellNavigation.showBar(resources, landscape = false, chromeVisible = false, keyboardOpen = false))
    }

    @Test
    fun playbackInsetClearsTheBarWithoutAddingTheNavInsetTwice() {
        assertEquals(120, ShellNavigation.playbackBottomInset(48, 120, barCoversPlayback = true))
        assertEquals(48, ShellNavigation.playbackBottomInset(48, 120, barCoversPlayback = false))
        assertEquals(48, ShellNavigation.playbackBottomInset(48, 0, barCoversPlayback = true))
        assertEquals(72, ShellNavigation.pageExtraBottomPx(48, 120, barVisible = true))
        assertEquals(0, ShellNavigation.pageExtraBottomPx(48, 120, barVisible = false))
        assertEquals(
            72,
            ShellNavigation.rootPagerExtraBottomPx(
                ShellPlace(MainTab.Settings),
                barVisible = true,
                measuredPx = 72,
                heldPx = 72,
            ),
        )
        assertEquals(
            72,
            ShellNavigation.rootPagerExtraBottomPx(
                ShellNavigation.openAbout(),
                barVisible = false,
                measuredPx = 0,
                heldPx = 72,
            ),
        )
        assertEquals(
            72,
            ShellNavigation.rootPagerExtraBottomPx(
                ShellNavigation.openTheme(),
                barVisible = false,
                measuredPx = 0,
                heldPx = 72,
            ),
        )
        assertEquals(
            0,
            ShellNavigation.rootPagerExtraBottomPx(
                ShellPlace(MainTab.Settings),
                barVisible = false,
                measuredPx = 0,
                heldPx = 72,
            ),
        )
        assertEquals(
            0,
            ShellNavigation.rootPagerExtraBottomPx(
                ShellPlace(MainTab.Play),
                barVisible = true,
                measuredPx = 72,
                heldPx = 72,
            ),
        )
        assertEquals(
            72,
            ShellNavigation.rootPagerExtraBottomPx(
                ShellPlace(MainTab.Settings),
                barVisible = true,
                measuredPx = 0,
                heldPx = 72,
            ),
        )
        assertTrue(ShellNavigation.barCoversPlayback(ShellPlace(MainTab.Play), barVisible = true))
        assertFalse(ShellNavigation.barCoversPlayback(ShellPlace(MainTab.Resources), barVisible = true))
        assertFalse(ShellNavigation.barCoversPlayback(ShellPlace(MainTab.Play), barVisible = false))
    }

    @Test
    fun leavingTheTabPausesAndReturnDoesNotAutoplayAUserPause() {
        assertTrue(TabPlayback.pauseForTab(userPaused = false))
        assertFalse(TabPlayback.pauseForTab(userPaused = true))
        assertTrue(TabPlayback.shouldResume(userPaused = false, pausedByTab = true))
        assertFalse(TabPlayback.shouldResume(userPaused = true, pausedByTab = true))
        assertFalse(TabPlayback.shouldResume(userPaused = false, pausedByTab = false))
    }

    @Test
    fun reducedMotionTurnsAnimationOff() {
        assertFalse(ShellMotion.animates(0f))
        assertTrue(ShellMotion.animates(1f))
        assertFalse(ShellMotion.animates(-1f))
    }

    @Test
    fun playbackChromeForcesADarkSchemeAndLeavesCatalogFlags() {
        val light = Appearance(
            choice = ThemeChoice.Light,
            monet = true,
            blur = true,
            floatingBar = false,
            liquidGlass = true,
        )
        val play = light.forPlaybackChrome()
        assertEquals(ThemeChoice.Dark, play.choice)
        assertEquals(ThemeChoice.Light, light.choice)
        assertTrue(play.monet && play.blur && play.liquidGlass)
        assertFalse(play.floatingBar)
        assertEquals(SchemeKind.MonetDark, AppearancePolicy.scheme(play.choice, monet = true))
        assertEquals(SchemeKind.Dark, AppearancePolicy.scheme(ThemeChoice.Dark, monet = false))
        assertEquals(SchemeKind.Light, AppearancePolicy.scheme(light.choice, monet = false))
    }

    @Test
    fun catalogCoversThePlayerByAFullSlideAndRapidTapsReverse() {
        val width = 1080
        var x = ShellMotion.travelPx(width)
        var visible = false
        var plan = ShellMotion.slide(true, true, 1f, width, x, visible)
        assertEquals(width.toFloat(), plan.translationX)
        assertEquals(ShellPresence.Cover, plan.presence)
        assertEquals(0f, plan.animateToX)
        assertEquals(ShellMotion.ENTER_MS, plan.durationMs)
        x = width / 2f
        visible = true
        plan = ShellMotion.slide(false, true, 1f, width, x, visible)
        assertEquals(x, plan.translationX)
        assertEquals(width.toFloat(), plan.animateToX)
        assertEquals(ShellMotion.EXIT_MS, plan.durationMs)
        assertEquals(ShellPresence.Cover, plan.presence)
        x = width * 0.8f
        plan = ShellMotion.slide(true, true, 1f, width, x, true)
        assertEquals(x, plan.translationX)
        assertEquals(0f, plan.animateToX)
        plan = ShellMotion.slide(true, true, 0f, width, x, true)
        assertNull(plan.animateToX)
        assertEquals(0f, plan.translationX)
        val parked = ShellMotion.park(width)
        assertEquals(ShellPresence.Parked, parked.presence)
        assertEquals(width.toFloat(), parked.translationX)
        assertTrue(ShellMotion.travelPx(width) > width * 0.9f)
        val half = ShellMotion.slide(false, true, 0.5f, width, 10f, true)
        assertEquals(130L, half.durationMs)
        val snapPlay = ShellMotion.slide(false, false, 1f, width, 0f, true)
        assertEquals(ShellPresence.Parked, snapPlay.presence)
        assertEquals(width.toFloat(), snapPlay.translationX)
    }

    @Test
    fun aSubpageIgnoresATabSelection() {
        val import = ShellNavigation.openImport()
        assertNull(ShellNavigation.switchTab(import, MainTab.Play))
        assertNull(ShellNavigation.switchTab(import, MainTab.Settings))
        assertNull(ShellNavigation.switchTab(import, MainTab.Resources))
        val theme = ShellNavigation.openTheme()
        assertNull(ShellNavigation.switchTab(theme, MainTab.Play))
        val about = ShellNavigation.openAbout()
        assertNull(ShellNavigation.switchTab(about, MainTab.Play))
        assertEquals(ShellPlace(MainTab.Settings), ShellNavigation.back(about))
    }

    @Test
    fun theRootStillSwitchesAndIgnoresTheSameTab() {
        val resources = ShellPlace(MainTab.Resources)
        assertEquals(ShellPlace(MainTab.Play), ShellNavigation.switchTab(resources, MainTab.Play))
        assertEquals(ShellPlace(MainTab.Settings), ShellNavigation.switchTab(resources, MainTab.Settings))
        assertNull(ShellNavigation.switchTab(resources, MainTab.Resources))
    }
}
