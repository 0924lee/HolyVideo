package com.Leepark.Lee_park

import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LeeParkThemeSnapshotTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun writesAndReadsStoredChoices() {
        val target = folder.newFile(LeeParkThemeSnapshot.FILE_NAME)
        target.delete()
        for (choice in listOf("system", "light", "dark")) {
            LeeParkThemeSnapshot.write(target, choice)
            assertEquals(choice, LeeParkThemeSnapshot.read(target))
        }
    }

    @Test
    fun rejectsInvalidAndMissing() {
        val target = folder.newFile(LeeParkThemeSnapshot.FILE_NAME)
        target.delete()
        assertNull(LeeParkThemeSnapshot.read(target))
        LeeParkThemeSnapshot.write(target, "blue")
        assertNull(LeeParkThemeSnapshot.read(target))
        LeeParkThemeSnapshot.write(target, "DARK")
        assertEquals("dark", LeeParkThemeSnapshot.read(target))
    }

    @Test
    fun writesAndReadsFullAppearance() {
        val target = folder.newFile(LeeParkThemeSnapshot.FILE_NAME)
        target.delete()
        val appearance = Appearance(
            choice = ThemeChoice.Dark,
            monet = true,
            blur = true,
            floatingBar = false,
            liquidGlass = true,
            backgroundOpacity = 80,
        )
        LeeParkThemeSnapshot.write(target, appearance, sdk = 34)
        assertEquals("dark", LeeParkThemeSnapshot.read(target))
        val map = LeeParkThemeSnapshot.readMap(target)!!
        assertEquals("dark", map["theme"])
        assertEquals(true, map["monet"])
        assertEquals(true, map["blur"])
        assertEquals(true, map["glass"])
        assertEquals(false, map["floatingBar"])
        assertEquals(80L, map["backgroundOpacity"])
        assertEquals(Appearance.ACCENT, map["accent"])
    }

    @Test
    fun appliesSdkThresholdsAndRejectsInvalidJson() {
        val target = folder.newFile(LeeParkThemeSnapshot.FILE_NAME)
        target.delete()
        val appearance = Appearance(
            choice = ThemeChoice.Light,
            monet = true,
            blur = true,
            liquidGlass = true,
        )
        LeeParkThemeSnapshot.write(target, appearance, sdk = 32)
        val map = LeeParkThemeSnapshot.readMap(target)!!
        assertTrue(map["monet"] as Boolean)
        assertFalse(map["blur"] as Boolean)
        assertFalse(map["glass"] as Boolean)

        target.writeText("{\"theme\":\"blue\"}")
        assertNull(LeeParkThemeSnapshot.read(target))
        assertNull(LeeParkThemeSnapshot.readMap(target))
    }
}
