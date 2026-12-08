package com.Leepark.Lee_park

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
