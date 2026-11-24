package com.holyvideo.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.holyvideo.app.catalog.BundledSeed
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Opens the real repository. A fresh database must stay empty, and an upgrade
 * database must lose only the untouched vendor seeds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class BundledRetirementTest {
    @Test
    fun freshInstallDoesNotCreateBundledCatalogs() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "fresh-no-bundle.db"
        context.deleteDatabase(name)
        val settings = SettingsStore(context)
        settings.setCatalog(BundledSeed.idFor("naimi.json"))
        val repo = LibraryRepository(context, settings, name)
        repo.start()
        withTimeout(20_000) { repo.awaitReady() }

        assertTrue(repo.catalogList().isEmpty())
        assertEquals(SettingsStore.ALL, settings.current().catalogId)
        val visible = context.assets.list("catalogs")?.toList().orEmpty()
        assertTrue("catalog assets were still visible: $visible", visible.none { it.endsWith(".json", true) })
    }

    @Test
    fun upgradeDropsUntouchedSeedsAndKeepsUserCatalogs() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "upgrade-drop-seeds.db"
        context.deleteDatabase(name)
        val naimi = BundledSeed.idFor("naimi.json")
        val fx = BundledSeed.idFor("fxhmrw.json")
        val renamed = "bundled:renamed"
        val refreshed = "bundled:refreshed"
        val filed = "bundled:filed"
        val imported = "import:mine"
        val prep = Room.databaseBuilder(context, HolyVideoDatabase::class.java, name).build()
        prep.catalogs().upsert(catalog(naimi, "bundled", "奶咪"))
        prep.catalogs().upsert(catalog(renamed, "bundled", "奶咪", customName = "我的奶咪"))
        prep.catalogs().upsert(catalog(refreshed, "bundled", "FXHMRW", refreshedAt = 40L))
        prep.catalogs().upsert(catalog(filed, "bundled", "拷贝", storedPath = "/data/imports/copy.json"))
        prep.catalogs().upsert(catalog(imported, "imported", "自己的"))
        prep.clips().upsertAll(
            listOf(
                clip(naimi, "seed-only"),
                clip(naimi, "shared"),
                clip(renamed, "renamed-post"),
                clip(refreshed, "refreshed-post"),
                clip(filed, "filed-post"),
                clip(imported, "shared"),
                clip(imported, "mine-only"),
            ),
        )
        prep.playables().upsertAll(
            listOf(
                playable("seed-only"),
                playable("shared"),
                playable("renamed-post"),
                playable("refreshed-post"),
                playable("filed-post"),
                playable("mine-only"),
            ),
        )
        prep.close()

        val settings = SettingsStore(context)
        settings.setCatalog(renamed)
        val repo = LibraryRepository(context, settings, name)
        repo.start()
        withTimeout(20_000) { repo.awaitReady() }

        val listed = repo.catalogList().associateBy { it.id }
        assertFalse(listed.containsKey(naimi))
        assertTrue(repo.clips(naimi, "").isEmpty())
        assertEquals("imported", listed.getValue(renamed).sourceKind)
        assertEquals("我的奶咪", listed.getValue(renamed).customName)
        assertEquals("renamed-post", repo.clips(renamed, "").single().postId)
        assertEquals("imported", listed.getValue(refreshed).sourceKind)
        assertEquals(40L, listed.getValue(refreshed).refreshedAt)
        assertEquals("refreshed-post", repo.clips(refreshed, "").single().postId)
        assertEquals("imported", listed.getValue(filed).sourceKind)
        assertEquals("/data/imports/copy.json", listed.getValue(filed).storedPath)
        assertEquals("imported", listed.getValue(imported).sourceKind)
        assertEquals(setOf("shared", "mine-only"), repo.clips(imported, "").map { it.postId }.toSet())
        assertEquals(renamed, settings.current().catalogId)

        val raw = SQLiteDatabase.openDatabase(
            context.getDatabasePath(name).path,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        raw.use {
            assertEquals(0, count(it, "seed-only"))
            assertEquals(1, count(it, "shared"))
            assertEquals(1, count(it, "renamed-post"))
            assertEquals(1, count(it, "mine-only"))
        }
    }

    private fun count(db: SQLiteDatabase, postId: String): Int {
        db.rawQuery("SELECT COUNT(*) FROM playables WHERE postId = ?", arrayOf(postId)).use { cursor ->
            cursor.moveToFirst()
            return cursor.getInt(0)
        }
    }

    private fun catalog(
        id: String,
        sourceKind: String,
        name: String,
        customName: String = "",
        refreshedAt: Long = 0L,
        storedPath: String = "",
    ) = CatalogEntity(
        id = id,
        name = name,
        sourceKind = sourceKind,
        fileName = "$name.json",
        storedPath = storedPath,
        importedAt = 5L,
        clipCount = 1,
        playableCount = 1,
        customName = customName,
        refreshedAt = refreshedAt,
    )

    private fun clip(catalogId: String, postId: String) = ClipEntity(
        catalogId = catalogId,
        itemKey = postId,
        postId = postId,
        mediaKey = postId,
        account = "example",
        postUrl = "https://x.com/example/status/$postId",
        caption = postId,
        createdAtShanghai = "2026-01-01 00:00",
        createdAtEpochMs = 1_000L,
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 1_000L,
        durationLabel = "0:01",
        width = 720,
        height = 1280,
        previewImageUrl = "",
        mp4Url = "https://video.example/$postId.mp4",
        bitRate = 1_000_000,
        sortIndex = 0,
    )

    private fun playable(postId: String) = PlayableEntity(
        postId = postId,
        mediaKey = postId,
        account = "example",
        postUrl = "https://x.com/example/status/$postId",
        caption = postId,
        createdAtShanghai = "2026-01-01 00:00",
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 1_000L,
        durationLabel = "0:01",
        width = 720,
        height = 1280,
        previewImageUrl = "",
        mp4Url = "https://video.example/$postId.mp4",
        bitRate = 1_000_000,
        updatedAt = 1L,
    )
}
