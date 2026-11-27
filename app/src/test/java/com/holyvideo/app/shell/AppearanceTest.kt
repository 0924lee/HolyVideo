package com.holyvideo.app.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceTest {
    @Test
    fun defaultsFollowTheSystemWithAFloatingBarAndNoHeavyEffects() {
        val fresh = Appearance.decode(null, null, null, null, null)
        assertEquals(ThemeChoice.System, fresh.choice)
        assertFalse(fresh.monet)
        assertFalse(fresh.blur)
        assertTrue(fresh.floatingBar)
        assertFalse(fresh.liquidGlass)
        assertEquals(SchemeKind.System, AppearancePolicy.scheme(fresh.choice, monet = false))
    }

    @Test
    fun storedValuesRoundTripAndUnknownModeFollowsTheSystem() {
        val saved = Appearance(ThemeChoice.Light, monet = true, blur = true, floatingBar = false, liquidGlass = true)
        val back = Appearance.decode(saved.choice.stored, saved.monet, saved.blur, saved.floatingBar, saved.liquidGlass)
        assertEquals(saved, back)
        assertEquals(ThemeChoice.System, Appearance.decode("nope", false, false, true, false).choice)
    }

    @Test
    fun qualitySheetStaysOnTheFixedDarkScheme() {
        listOf(
            Appearance(ThemeChoice.Light, monet = true),
            Appearance(ThemeChoice.System, monet = true),
            Appearance(ThemeChoice.Dark, monet = true, blur = true, liquidGlass = true),
        ).forEach { source ->
            val sheet = source.forQualitySheet()
            assertEquals(ThemeChoice.Dark, sheet.choice)
            assertFalse(sheet.monet)
            assertEquals(source.blur, sheet.blur)
            assertEquals(ThemeChoice.Dark, source.forPlaybackChrome().choice)
            val bar = source.forPlayBar()
            assertEquals(ThemeChoice.Dark, bar.choice)
            assertFalse(bar.monet)
            assertEquals(source.blur, bar.blur)
            assertEquals(source.liquidGlass, bar.liquidGlass)
            assertEquals(source.choice, source.choice)
        }
        val catalog = Appearance(ThemeChoice.Light, monet = true)
        assertEquals(ThemeChoice.Light, catalog.choice)
        assertTrue(catalog.monet)
    }

    @Test
    fun monetBlurAndGlassStayOffWhenTheSystemCannotDoThem() {
        val asking = Appearance(ThemeChoice.Dark, monet = true, blur = true, floatingBar = true, liquidGlass = true)
        val old = AppearancePolicy.effective(asking, sdk = 26)
        assertEquals(SchemeKind.Dark, old.scheme)
        assertFalse(old.monet)
        assertFalse(old.blur)
        assertFalse(old.glass)
        assertEquals("需要 Android 12", old.monetNote)
        assertEquals("需要 Android 13", old.blurNote)
        assertEquals("需要 Android 13", old.glassNote)
        assertEquals("fallback-api", AppearancePolicy.barChain(BarSurface.Glass, 31, true))
        assertEquals("fallback-api", AppearancePolicy.barChain(BarSurface.Blur, 26, true))
        assertEquals("solid", AppearancePolicy.barChain(BarSurface.Solid, 33, false))

        val android12 = AppearancePolicy.effective(asking, sdk = 31)
        assertEquals(SchemeKind.MonetDark, android12.scheme)
        assertTrue(android12.monet)
        assertFalse(android12.blur)
        assertFalse(android12.glass)
        assertEquals("需要 Android 13", android12.blurNote)
        assertEquals("需要 Android 13", android12.glassNote)

        val android13 = AppearancePolicy.effective(asking, sdk = 33)
        assertTrue(android13.glass)
        assertNull(android13.glassNote)
        assertEquals(BarSurface.Glass, AppearancePolicy.barSurface(ShellPlace(MainTab.Resources), asking, 33))
        assertEquals("miuix-glass", AppearancePolicy.barChain(BarSurface.Glass, 33, true))
        assertEquals("fallback-solid", AppearancePolicy.barChain(BarSurface.Glass, 33, false))
        assertEquals("miuix-blur", AppearancePolicy.barChain(BarSurface.Blur, 36, true))
        assertTrue(AppearancePolicy.showsVideoThrough(asking, 33))
        assertFalse(AppearancePolicy.showsVideoThrough(asking, 31))
        assertFalse(AppearancePolicy.showsVideoThrough(Appearance(blur = false, liquidGlass = false), 36))
        val dockedBlur = asking.copy(floatingBar = false, liquidGlass = true, blur = true)
        assertTrue(AppearancePolicy.showsVideoThrough(dockedBlur, 33))
        assertTrue(AppearancePolicy.effective(dockedBlur, 33).glass)
        val dockedOnly = asking.copy(floatingBar = false, liquidGlass = true, blur = false)
        assertTrue(AppearancePolicy.showsVideoThrough(dockedOnly, 33))
    }

    @Test
    fun glassRunsOnEveryTabWithoutTheMiniBar() {
        val docked = Appearance(liquidGlass = true, blur = true, floatingBar = false)
        val effect = AppearancePolicy.effective(docked, sdk = 33)
        assertTrue(effect.glass)
        assertNull(effect.glassNote)
        assertTrue(effect.blur)
        assertEquals(BarSurface.Glass, AppearancePolicy.barSurface(ShellPlace(MainTab.Settings), docked, 33))
        assertEquals(BarSurface.Glass, AppearancePolicy.barSurface(ShellPlace(MainTab.Play), docked, 33))
        assertEquals(BarSurface.Glass, AppearancePolicy.barSurface(ShellPlace(MainTab.Resources), docked, 33))
        assertEquals("miuix-glass", AppearancePolicy.barChain(BarSurface.Glass, 33, true))
        assertTrue(AppearancePolicy.recordsBackdrop(BarSurface.Glass))
        assertTrue(AppearancePolicy.recordsBackdrop(BarSurface.Blur))
    }

    @Test
    fun customBackgroundKeepsTheMonetSwitchAndSkipsWallpaperColor() {
        val custom = Appearance(monet = true, customBackground = true)
        val effect = AppearancePolicy.effective(custom, sdk = 33)
        assertTrue(custom.monet)
        assertFalse(effect.monet)
        assertEquals(SchemeKind.System, effect.scheme)
        assertEquals("自定义背景时不用系统色", effect.monetNote)
        val back = Appearance.decode(
            custom.choice.stored,
            custom.monet,
            custom.blur,
            custom.floatingBar,
            custom.liquidGlass,
            custom.customBackground,
        )
        assertEquals(custom, back)
        val plain = AppearancePolicy.effective(custom.copy(customBackground = false), sdk = 33)
        assertTrue(plain.monet)
        assertNull(plain.monetNote)
        assertEquals(SchemeKind.MonetSystem, plain.scheme)
    }

    @Test
    fun backgroundOpacityStartsOpaqueAndStaysCustomAtZero() {
        val missing = Appearance.decode(null, null, null, null, null, true, null)
        assertTrue(missing.customBackground)
        assertEquals(100, missing.backgroundOpacity)
        val stored = Appearance(customBackground = true, backgroundOpacity = 40, monet = true)
        val back = Appearance.decode(
            stored.choice.stored,
            stored.monet,
            stored.blur,
            stored.floatingBar,
            stored.liquidGlass,
            stored.customBackground,
            stored.backgroundOpacity,
        )
        assertEquals(stored, back)
        assertEquals(0, Appearance(backgroundOpacity = -8).normalized().backgroundOpacity)
        assertEquals(100, Appearance(backgroundOpacity = 180).normalized().backgroundOpacity)
        val faded = AppearancePolicy.effective(stored.copy(backgroundOpacity = 0), sdk = 33)
        assertFalse(faded.monet)
        assertEquals("自定义背景时不用系统色", faded.monetNote)
        val merged = Appearance.mergeEdit(
            stored,
            stored.copy(backgroundOpacity = 25),
            stored.copy(choice = ThemeChoice.Dark, backgroundOpacity = 100),
        )
        assertEquals(25, merged.backgroundOpacity)
        assertEquals(ThemeChoice.Dark, merged.choice)
        assertTrue(merged.customBackground)
    }

    @Test
    fun accentStaysTheSameBlueUntilMonetReplacesIt() {
        assertEquals(0xFF3482FF, Appearance.ACCENT)
        assertEquals(SchemeKind.Light, AppearancePolicy.scheme(ThemeChoice.Light, monet = false))
        assertEquals(SchemeKind.MonetLight, AppearancePolicy.scheme(ThemeChoice.Light, monet = true))
        assertEquals(SchemeKind.MonetSystem, AppearancePolicy.scheme(ThemeChoice.System, monet = true))
    }
}
