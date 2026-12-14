package com.holyvideo.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.flow.first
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

/**
 * Opens a database the way an upgrade install does: an existing file, the same
 * migrations, and no destructive fallback. Room's generated DAO has to
 * read the old row, write a new one, and emit it on Flow.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class DatabaseCompatibilityTest {
    @Test
    fun versionOneKeepsItsRowThroughEveryMigration() {
        val context = RuntimeEnvironment.getApplication()
        val name = "migrate-from-v1.db"
        context.deleteDatabase(name)
        writeLegacy(
            context.getDatabasePath(name),
            version = 1,
            catalogColumns = V1_CATALOG_COLUMNS,
            clipColumns = V1_CLIP_COLUMNS,
            playableColumns = V1_PLAYABLE_COLUMNS,
            customName = null,
            variantsJson = null,
        )

        val db = open(context, name)
        try {
            runBlocking {
                val kept = db.catalogs().get("imported:keep")
                assertEquals("保留", kept?.name)
                assertEquals("imported", kept?.sourceKind)
                assertEquals("/data/keep.json", kept?.storedPath)
                assertEquals(1, kept?.clipCount)
                assertEquals("", kept?.customName)
                assertEquals("", kept?.sourcePlatform)
                assertEquals("", kept?.sourceAccounts)
                assertEquals(0L, kept?.refreshedAt)
                assertEquals("", kept?.coverUrl)
                val clip = db.clips().forCatalog("imported:keep").single()
                assertEquals("keep-item", clip.itemKey)
                assertEquals("https://video.example/keep.mp4", clip.mp4Url)
                assertEquals("", clip.variantsJson)
                val playable = db.playables().forPost("keep-post").single()
                assertEquals("keep-media", playable.mediaKey)
                assertEquals("", playable.variantsJson)
                assertEquals(10, db.openHelper.writableDatabase.version)

                val renamed = kept!!.copy(customName = "升级后的名字", clipCount = 2)
                db.catalogs().upsert(renamed)
                db.clips().upsertAll(listOf(clip.copy(itemKey = "added-item", sortIndex = 1, caption = "新增")))
                val listed = db.catalogs().observe().first()
                assertEquals("升级后的名字", listed.single { it.id == "imported:keep" }.customName)
                assertEquals(2, db.clips().forCatalog("imported:keep").size)
            }
        } finally {
            db.close()
        }

        val reopened = open(context, name)
        try {
            runBlocking {
                assertEquals("升级后的名字", reopened.catalogs().get("imported:keep")?.customName)
                assertEquals(2, reopened.clips().forCatalog("imported:keep").size)
                assertEquals(10, reopened.openHelper.writableDatabase.version)
            }
        } finally {
            reopened.close()
        }
    }

    @Test
    fun versionThreeKeepsTheCustomNameAndVariants() {
        val context = RuntimeEnvironment.getApplication()
        val name = "migrate-from-v3.db"
        context.deleteDatabase(name)
        writeLegacy(
            context.getDatabasePath(name),
            version = 3,
            catalogColumns = V1_CATALOG_COLUMNS + ", `customName` TEXT NOT NULL DEFAULT ''",
            clipColumns = V1_CLIP_COLUMNS + ", `variantsJson` TEXT NOT NULL DEFAULT ''",
            playableColumns = V1_PLAYABLE_COLUMNS + ", `variantsJson` TEXT NOT NULL DEFAULT ''",
            customName = "已经改过的名字",
            variantsJson = """[{"tier":"high"}]""",
        )

        val db = open(context, name)
        try {
            runBlocking {
                val kept = db.catalogs().get("imported:keep")
                assertEquals("已经改过的名字", kept?.customName)
                assertEquals("", kept?.sourcePlatform)
                assertEquals(0L, kept?.refreshedAt)
                assertEquals("", kept?.coverUrl)
                assertEquals("""[{"tier":"high"}]""", db.clips().forCatalog("imported:keep").single().variantsJson)
                assertEquals("""[{"tier":"high"}]""", db.playables().forPost("keep-post").single().variantsJson)
                db.catalogs().upsert(kept!!.copy(sourcePlatform = "x", sourceAccounts = "keep", refreshedAt = 42L))
                assertEquals(42L, db.catalogs().get("imported:keep")?.refreshedAt)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun currentDatabaseReopensWithoutRecreatingTheRow() {
        val context = RuntimeEnvironment.getApplication()
        val name = "already-v4.db"
        context.deleteDatabase(name)
        val created = open(context, name)
        try {
            runBlocking {
                created.catalogs().upsert(sampleCatalog(customName = "现用目录"))
                created.clips().upsertAll(listOf(sampleClip()))
                assertEquals(10, created.openHelper.writableDatabase.version)
            }
        } finally {
            created.close()
        }

        val reopened = open(context, name)
        try {
            runBlocking {
                val row = reopened.catalogs().get("imported:keep")
                assertEquals("现用目录", row?.customName)
                assertEquals("", row?.coverUrl)
                assertEquals("keep-item", reopened.clips().forCatalog("imported:keep").single().itemKey)
                val seen = reopened.catalogs().observe().first()
                assertTrue(seen.any { it.id == "imported:keep" && it.customName == "现用目录" })
            }
        } finally {
            reopened.close()
        }
    }

    @Test
    fun versionFourBackfillsOnlyTheNewestHttpPreview() {
        val context = RuntimeEnvironment.getApplication()
        val name = "migrate-from-v4.db"
        context.deleteDatabase(name)
        writeVersionFour(context.getDatabasePath(name))

        val db = open(context, name)
        try {
            runBlocking {
                val first = db.catalogs().get("imported:first")
                val blank = db.catalogs().get("imported:blank")
                assertEquals("甲", first?.customName)
                assertEquals("乙", blank?.customName)
                assertEquals("https://cdn.example/first.jpg?sig=secret", first?.coverUrl)
                assertEquals("", blank?.coverUrl)
                val firstClips = db.clips().forCatalog("imported:first")
                val blankClips = db.clips().forCatalog("imported:blank")
                assertEquals("https://video.example/a.mp4", firstClips.first { it.sortIndex == 0 }.mp4Url)
                assertEquals("https://cdn.example/later.jpg", firstClips.first { it.sortIndex == 1 }.previewImageUrl)
                assertEquals("https://video.example/b.mp4", blankClips.first { it.sortIndex == 0 }.mp4Url)
                assertEquals("https://cdn.example/not-first.jpg", blankClips.first { it.sortIndex == 1 }.previewImageUrl)
                assertEquals(10, db.openHelper.writableDatabase.version)
                val leaked = org.robolectric.shadows.ShadowLog.getLogs().any { it.msg?.contains("sig=secret") == true }
                assertFalse(leaked)
            }
        } finally {
            db.close()
        }

        val reopened = open(context, name)
        try {
            runBlocking {
                assertEquals("https://cdn.example/first.jpg?sig=secret", reopened.catalogs().get("imported:first")?.coverUrl)
                assertEquals("", reopened.catalogs().get("imported:blank")?.coverUrl)
                assertEquals(2, reopened.clips().forCatalog("imported:first").size)
                assertEquals(2, reopened.clips().forCatalog("imported:blank").size)
            }
        } finally {
            reopened.close()
        }
    }

    @Test
    fun versionFiveBackfillsOnlyTheFirstTelegramMessage() {
        val context = RuntimeEnvironment.getApplication()
        val name = "migrate-telegram-v5.db"
        context.deleteDatabase(name)
        writeVersionFive(context.getDatabasePath(name))
        val db = open(context, name)
        try {
            runBlocking {
                assertEquals("https://cdn.example/keep.jpg", db.catalogs().get("imported:http")?.coverUrl)
                assertEquals("tg:100:7", db.catalogs().get("imported:tg")?.coverUrl)
                assertEquals("", db.catalogs().get("imported:empty")?.coverUrl)
                assertEquals("100:9", db.clips().forCatalog("imported:tg").first { it.sortIndex == 1 }.mediaKey)
                assertEquals(10, db.openHelper.writableDatabase.version)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun versionFiveBackfillsListOrderFromTheOldSort() {
        val context = RuntimeEnvironment.getApplication()
        val name = "migrate-order-v5.db"
        context.deleteDatabase(name)
        writeOrderedVersionFive(context.getDatabasePath(name))
        val db = open(context, name)
        try {
            runBlocking {
                val order = db.catalogs().observe().first().map { it.id to it.listOrder }
                assertEquals(
                    listOf("bundled:old" to 0, "imported:new" to 1, "imported:mid" to 2, "imported:a" to 3, "imported:z" to 4),
                    order,
                )
                assertEquals(10, db.openHelper.writableDatabase.version)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun productionOpenPathDoesNotWipeOrSkipMigrations() {
        val repository = source("LibraryRepository.kt")
        val database = source("HolyVideoDatabase.kt")
        assertTrue(database.contains("version = 10"))
        assertTrue(database.contains("exportSchema = false"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_1_2"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_2_3"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_3_4"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_4_5"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_5_6"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_6_7"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_7_8"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_8_9"))
        assertTrue(repository.contains("HolyVideoDatabase.MIGRATION_9_10"))
        assertFalse(repository.contains("fallbackToDestructiveMigration"))
        assertFalse(database.contains("fallbackToDestructiveMigration"))
    }

    @Test
    fun testClasspathResolvesKotlinAndMiuixFromThisUpgrade() {
        // Miuix 0.9.5-rc06 resolves kotlin-stdlib to 2.5.0; KotlinVersion.CURRENT follows stdlib.
        // Compiler pin remains 2.4.21 in the version catalog.
        assertEquals("2.5.0", KotlinVersion.CURRENT.toString())
        assertTrue(versionCatalog().contains("kotlin = \"2.4.21\""))
        val merged = buildReport("manifest-merger-debug-report.txt")
        assertTrue(merged.contains("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc06"))
        assertTrue(merged.contains("top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc06"))
        assertTrue(merged.contains("top.yukonga.miuix.kmp:miuix-material-android:0.9.5-rc06"))
        assertTrue(merged.contains("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc06"))
        assertFalse(merged.contains("miuix-shader-android"))
        assertFalse(merged.contains("miuix-nav"))
        assertFalse(merged.contains("miuix-ui-android:0.9.1"))
    }

    private fun open(context: Context, name: String): HolyVideoDatabase {
        return Room.databaseBuilder(context, HolyVideoDatabase::class.java, name)
            .addMigrations(
                HolyVideoDatabase.MIGRATION_1_2,
                HolyVideoDatabase.MIGRATION_2_3,
                HolyVideoDatabase.MIGRATION_3_4,
                HolyVideoDatabase.MIGRATION_4_5,
                HolyVideoDatabase.MIGRATION_5_6,
                HolyVideoDatabase.MIGRATION_6_7,
                HolyVideoDatabase.MIGRATION_7_8,
                HolyVideoDatabase.MIGRATION_8_9,
                HolyVideoDatabase.MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
    }

    private fun writeLegacy(
        file: File,
        version: Int,
        catalogColumns: String,
        clipColumns: String,
        playableColumns: String,
        customName: String?,
        variantsJson: String?,
    ) {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            raw.execSQL("CREATE TABLE `catalogs` ($catalogColumns, PRIMARY KEY(`id`))")
            raw.execSQL("CREATE TABLE `clips` ($clipColumns, PRIMARY KEY(`catalogId`, `itemKey`))")
            raw.execSQL("CREATE INDEX `index_clips_catalogId` ON `clips` (`catalogId`)")
            raw.execSQL("CREATE INDEX `index_clips_postId` ON `clips` (`postId`)")
            raw.execSQL("CREATE INDEX `index_clips_account` ON `clips` (`account`)")
            raw.execSQL("CREATE TABLE `playables` ($playableColumns, PRIMARY KEY(`postId`, `mediaKey`))")
            val catalogExtra = if (customName == null) "" else ", ?"
            val catalogSql = "INSERT INTO catalogs (id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount" +
                (if (customName == null) "" else ", customName") +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?" + catalogExtra + ")"
            val catalogArgs = mutableListOf<Any>("imported:keep", "保留", "imported", "keep.json", "/data/keep.json", 10L, 1, 1)
            if (customName != null) catalogArgs += customName
            raw.execSQL(catalogSql, catalogArgs.toTypedArray())
            val variantColumn = if (variantsJson == null) "" else ", variantsJson"
            val variantValue = if (variantsJson == null) "" else ", ?"
            val clipArgs = mutableListOf<Any>(
                "imported:keep", "keep-item", "keep-post", "keep-media", "keep",
                "https://example.invalid/post", "旧标题", "2026-01-01 00:00:00", 1L, 0,
                "video", 1000L, "0:01", 16, 9, "", "https://video.example/keep.mp4", 100, 0,
            )
            if (variantsJson != null) clipArgs += variantsJson
            raw.execSQL(
                "INSERT INTO clips (catalogId, itemKey, postId, mediaKey, account, postUrl, caption, createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, sortIndex$variantColumn) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?$variantValue)",
                clipArgs.toTypedArray(),
            )
            val playableArgs = mutableListOf<Any>(
                "keep-post", "keep-media", "keep", "https://example.invalid/post", "旧标题",
                "2026-01-01 00:00:00", 0, "video", 1000L, "0:01", 16, 9, "",
                "https://video.example/keep.mp4", 100, 1L,
            )
            if (variantsJson != null) playableArgs += variantsJson
            raw.execSQL(
                "INSERT INTO playables (postId, mediaKey, account, postUrl, caption, createdAtShanghai, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, updatedAt$variantColumn) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?$variantValue)",
                playableArgs.toTypedArray(),
            )
            raw.version = version
        } finally {
            raw.close()
        }
    }

    private fun writeVersionFour(file: File) {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        val catalogColumns = V1_CATALOG_COLUMNS +
            ", `customName` TEXT NOT NULL DEFAULT ''" +
            ", `sourcePlatform` TEXT NOT NULL DEFAULT ''" +
            ", `sourceAccounts` TEXT NOT NULL DEFAULT ''" +
            ", `refreshedAt` INTEGER NOT NULL DEFAULT 0"
        val clipColumns = V1_CLIP_COLUMNS + ", `variantsJson` TEXT NOT NULL DEFAULT ''"
        val playableColumns = V1_PLAYABLE_COLUMNS + ", `variantsJson` TEXT NOT NULL DEFAULT ''"
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            raw.execSQL("CREATE TABLE `catalogs` ($catalogColumns, PRIMARY KEY(`id`))")
            raw.execSQL("CREATE TABLE `clips` ($clipColumns, PRIMARY KEY(`catalogId`, `itemKey`))")
            raw.execSQL("CREATE INDEX `index_clips_catalogId` ON `clips` (`catalogId`)")
            raw.execSQL("CREATE INDEX `index_clips_postId` ON `clips` (`postId`)")
            raw.execSQL("CREATE INDEX `index_clips_account` ON `clips` (`account`)")
            raw.execSQL("CREATE TABLE `playables` ($playableColumns, PRIMARY KEY(`postId`, `mediaKey`))")
            raw.execSQL(
                "INSERT INTO catalogs (id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount, customName, sourcePlatform, sourceAccounts, refreshedAt) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>("imported:first", "甲目录", "imported", "a.json", "/data/a.json", 10L, 2, 2, "甲", "x", "first", 3L),
            )
            raw.execSQL(
                "INSERT INTO catalogs (id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount, customName, sourcePlatform, sourceAccounts, refreshedAt) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>("imported:blank", "乙目录", "imported", "b.json", "/data/b.json", 11L, 2, 2, "乙", "telegram", "blank", 4L),
            )
            insertClip(raw, "imported:first", "new", 0, "https://cdn.example/first.jpg?sig=secret", "https://video.example/a.mp4")
            insertClip(raw, "imported:first", "old", 1, "https://cdn.example/later.jpg", "https://video.example/old.mp4")
            insertClip(raw, "imported:blank", "head", 0, "", "https://video.example/b.mp4")
            insertClip(raw, "imported:blank", "tail", 1, "https://cdn.example/not-first.jpg", "https://video.example/tail.mp4")
            raw.version = 4
        } finally {
            raw.close()
        }
    }

    private fun writeVersionFive(file: File) {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        val catalogColumns = V1_CATALOG_COLUMNS +
            ", `customName` TEXT NOT NULL DEFAULT ''" +
            ", `sourcePlatform` TEXT NOT NULL DEFAULT ''" +
            ", `sourceAccounts` TEXT NOT NULL DEFAULT ''" +
            ", `refreshedAt` INTEGER NOT NULL DEFAULT 0" +
            ", `coverUrl` TEXT NOT NULL DEFAULT ''"
        val clipColumns = V1_CLIP_COLUMNS + ", `variantsJson` TEXT NOT NULL DEFAULT ''"
        val playableColumns = V1_PLAYABLE_COLUMNS + ", `variantsJson` TEXT NOT NULL DEFAULT ''"
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            raw.execSQL("CREATE TABLE `catalogs` ($catalogColumns, PRIMARY KEY(`id`))")
            raw.execSQL("CREATE TABLE `clips` ($clipColumns, PRIMARY KEY(`catalogId`, `itemKey`))")
            raw.execSQL("CREATE INDEX `index_clips_catalogId` ON `clips` (`catalogId`)")
            raw.execSQL("CREATE INDEX `index_clips_postId` ON `clips` (`postId`)")
            raw.execSQL("CREATE INDEX `index_clips_account` ON `clips` (`account`)")
            raw.execSQL("CREATE TABLE `playables` ($playableColumns, PRIMARY KEY(`postId`, `mediaKey`))")
            fun catalog(id: String, platform: String, cover: String) {
                raw.execSQL(
                    "INSERT INTO catalogs (id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount, customName, sourcePlatform, sourceAccounts, refreshedAt, coverUrl) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any>(id, id, "imported", "$id.json", "/data/$id.json", 10L, 2, 2, id, platform, platform, 1L, cover),
                )
            }
            catalog("imported:http", "x", "https://cdn.example/keep.jpg")
            catalog("imported:tg", "telegram", "")
            catalog("imported:empty", "telegram", "")
            insertClip(raw, "imported:http", "x0", 0, "https://cdn.example/keep.jpg", "https://video.example/x.mp4")
            insertTypedClip(raw, "imported:tg", "first", 0, "telegram", "100:7")
            insertTypedClip(raw, "imported:tg", "later", 1, "telegram", "100:9")
            insertTypedClip(raw, "imported:empty", "blank", 0, "telegram", "")
            raw.version = 5
        } finally {
            raw.close()
        }
    }

    private fun insertTypedClip(raw: SQLiteDatabase, catalogId: String, key: String, sortIndex: Int, mediaType: String, mediaKey: String) {
        raw.execSQL(
            "INSERT INTO clips (catalogId, itemKey, postId, mediaKey, account, postUrl, caption, createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, sortIndex, variantsJson) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf<Any>(
                catalogId, key, key, mediaKey, "acct", "https://example.invalid/$key", "标题",
                "2026-01-01 00:00:00", sortIndex.toLong(), 0, mediaType, 1000L, "0:01", 16, 9,
                "", "https://video.example/t.mp4", 100, sortIndex, "",
            ),
        )
    }

    private fun insertClip(raw: SQLiteDatabase, catalogId: String, key: String, sortIndex: Int, preview: String, mp4: String) {
        raw.execSQL(
            "INSERT INTO clips (catalogId, itemKey, postId, mediaKey, account, postUrl, caption, createdAtShanghai, createdAtEpochMs, possiblySensitive, mediaType, durationMs, durationLabel, width, height, previewImageUrl, mp4Url, bitRate, sortIndex, variantsJson) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf<Any>(
                catalogId, key, key, key, "acct", "https://example.invalid/$key", "标题",
                "2026-01-01 00:00:00", sortIndex.toLong(), 0, "video", 1000L, "0:01", 16, 9,
                preview, mp4, 100, sortIndex, "",
            ),
        )
    }

    private fun writeOrderedVersionFive(file: File) {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        val catalogColumns = V1_CATALOG_COLUMNS +
            ", `customName` TEXT NOT NULL DEFAULT ''" +
            ", `sourcePlatform` TEXT NOT NULL DEFAULT ''" +
            ", `sourceAccounts` TEXT NOT NULL DEFAULT ''" +
            ", `refreshedAt` INTEGER NOT NULL DEFAULT 0" +
            ", `coverUrl` TEXT NOT NULL DEFAULT ''"
        val clipColumns = V1_CLIP_COLUMNS + ", `variantsJson` TEXT NOT NULL DEFAULT ''"
        val playableColumns = V1_PLAYABLE_COLUMNS + ", `variantsJson` TEXT NOT NULL DEFAULT ''"
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            raw.execSQL("CREATE TABLE `catalogs` ($catalogColumns, PRIMARY KEY(`id`))")
            raw.execSQL("CREATE TABLE `clips` ($clipColumns, PRIMARY KEY(`catalogId`, `itemKey`))")
            raw.execSQL("CREATE INDEX `index_clips_catalogId` ON `clips` (`catalogId`)")
            raw.execSQL("CREATE INDEX `index_clips_postId` ON `clips` (`postId`)")
            raw.execSQL("CREATE INDEX `index_clips_account` ON `clips` (`account`)")
            raw.execSQL("CREATE TABLE `playables` ($playableColumns, PRIMARY KEY(`postId`, `mediaKey`))")
            fun row(id: String, kind: String, importedAt: Long) {
                raw.execSQL(
                    "INSERT INTO catalogs (id, name, sourceKind, fileName, storedPath, importedAt, clipCount, playableCount, customName, sourcePlatform, sourceAccounts, refreshedAt, coverUrl) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any>(id, id, kind, "$id.json", "/data/$id.json", importedAt, 0, 0, "", "", "", 0L, ""),
                )
            }
            row("imported:z", "imported", 100L)
            row("bundled:old", "bundled", 50L)
            row("imported:a", "imported", 100L)
            row("imported:new", "imported", 300L)
            row("imported:mid", "imported", 200L)
            raw.version = 5
        } finally {
            raw.close()
        }
    }

    private fun sampleCatalog(customName: String) = CatalogEntity(
        id = "imported:keep",
        name = "保留",
        sourceKind = "imported",
        fileName = "keep.json",
        storedPath = "/data/keep.json",
        importedAt = 10L,
        clipCount = 1,
        playableCount = 1,
        customName = customName,
    )

    private fun sampleClip() = ClipEntity(
        catalogId = "imported:keep",
        itemKey = "keep-item",
        postId = "keep-post",
        mediaKey = "keep-media",
        account = "keep",
        postUrl = "https://example.invalid/post",
        caption = "旧标题",
        createdAtShanghai = "2026-01-01 00:00:00",
        createdAtEpochMs = 1L,
        possiblySensitive = false,
        mediaType = "video",
        durationMs = 1000L,
        durationLabel = "0:01",
        width = 16,
        height = 9,
        previewImageUrl = "",
        mp4Url = "https://video.example/keep.mp4",
        bitRate = 100,
        sortIndex = 0,
    )

    private fun versionCatalog(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, "gradle/libs.versions.toml")
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("gradle/libs.versions.toml not found")
    }

    private fun buildReport(name: String): String {

        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, "app/build/outputs/logs/$name")
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$name was not written by this build")
    }

    private fun source(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, "app/src/main/java").walkTopDown().firstOrNull { it.isFile && it.name == name }
            if (found != null) return found.readText()
            dir = current.parentFile
        }
        error("$name not found")
    }

    private companion object {
        const val V1_CATALOG_COLUMNS =
            "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sourceKind` TEXT NOT NULL, `fileName` TEXT NOT NULL, `storedPath` TEXT NOT NULL, `importedAt` INTEGER NOT NULL, `clipCount` INTEGER NOT NULL, `playableCount` INTEGER NOT NULL"
        const val V1_CLIP_COLUMNS =
            "`catalogId` TEXT NOT NULL, `itemKey` TEXT NOT NULL, `postId` TEXT NOT NULL, `mediaKey` TEXT NOT NULL, `account` TEXT NOT NULL, `postUrl` TEXT NOT NULL, `caption` TEXT NOT NULL, `createdAtShanghai` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `possiblySensitive` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `durationLabel` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `previewImageUrl` TEXT NOT NULL, `mp4Url` TEXT NOT NULL, `bitRate` INTEGER NOT NULL, `sortIndex` INTEGER NOT NULL"
        const val V1_PLAYABLE_COLUMNS =
            "`postId` TEXT NOT NULL, `mediaKey` TEXT NOT NULL, `account` TEXT NOT NULL, `postUrl` TEXT NOT NULL, `caption` TEXT NOT NULL, `createdAtShanghai` TEXT NOT NULL, `possiblySensitive` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `durationLabel` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `previewImageUrl` TEXT NOT NULL, `mp4Url` TEXT NOT NULL, `bitRate` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL"
    }
}
