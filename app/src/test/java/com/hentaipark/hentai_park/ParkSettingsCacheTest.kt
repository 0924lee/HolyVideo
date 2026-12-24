package com.hentaipark.hentai_park

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ParkSettingsCacheTest {
    @Test
    fun cacheDetectsDiskReplacementAndHonorsExplicitInvalidation() {
        val dir = Files.createTempDirectory("park-settings-cache").toFile()
        try {
            val file = File(dir, "settings.json")
            file.writeText("""{"lastLibraryUpdate":100,"other":"a"}""")
            assertEquals(100L, ParkSettingsCache.read(file).optLong("lastLibraryUpdate"))

            // External writer changes length/mtime: next read sees it without restart.
            file.writeText("""{"lastLibraryUpdate":250,"other":"longer"}""")
            assertEquals(250L, ParkSettingsCache.read(file).optLong("lastLibraryUpdate"))

            // Simulate same millisecond + same length write; explicit invalidation is the safety net
            // used after Kotlin/native preference writes.
            val stamp = file.lastModified()
            file.writeText("""{"lastLibraryUpdate":251,"other":"longe1"}""")
            file.setLastModified(stamp)
            ParkSettingsCache.invalidate(file)
            assertEquals(251L, ParkSettingsCache.read(file).optLong("lastLibraryUpdate"))

            // Mutating the returned JSONObject must not pollute the shared cache.
            val copy = ParkSettingsCache.read(file)
            copy.put("lastLibraryUpdate", 999L)
            assertEquals(251L, ParkSettingsCache.read(file).optLong("lastLibraryUpdate"))
            assertEquals(251L, ParkSettingsCache.readLong(file, "lastLibraryUpdate"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
