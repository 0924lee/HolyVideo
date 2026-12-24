package com.holyvideo.app.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.Leepark.Lee_park.LeeParkThemeSnapshot
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ThemeChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StartupSettingsTest {
    @Test
    fun startupReadsThemeAndCacheTogetherAndGuardsNewerThemeWrite() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val snapshot = LeeParkThemeSnapshot.file(context)
        snapshot.delete()
        val dir = Files.createTempDirectory("hv-startup").toFile()
        try {
            val data = PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                produceFile = { File(dir, "holyvideo.preferences_pb") },
            )
            val store = SettingsStore(data, context)
            store.writePlayer(PlayerSettings(cacheLimitMb = 512))
            val dark = Appearance(choice = ThemeChoice.Dark, monet = true, liquidGlass = true)
            store.writeAppearance(dark)
            val startup = store.readStartup()
            assertEquals(512, startup.cacheLimitMb)
            assertEquals(ThemeChoice.Dark, startup.appearance.choice)
            assertEquals(dark.normalized(), startup.appearance)

            val staleRevision = store.appearanceRevision()
            val light = Appearance(choice = ThemeChoice.Light)
            store.writeAppearance(light)
            val afterUserWrite = snapshot.readText()
            // A startup snapshot read that raced with the user's edit must not overwrite it.
            store.writeStartupThemeSnapshot(startup.appearance, staleRevision)
            assertEquals(afterUserWrite, snapshot.readText())
            assertTrue(snapshot.readText().contains("\"theme\":\"light\""))

            val currentRevision = store.appearanceRevision()
            store.writeStartupThemeSnapshot(dark, currentRevision)
            assertTrue(snapshot.readText().contains("\"theme\":\"dark\""))
            assertFalse(snapshot.readText().isEmpty())
        } finally {
            snapshot.delete()
            dir.deleteRecursively()
        }
    }
}
