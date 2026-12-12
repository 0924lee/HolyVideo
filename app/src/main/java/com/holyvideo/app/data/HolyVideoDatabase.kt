package com.holyvideo.app.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CatalogEntity::class,
        ClipEntity::class,
        PlayableEntity::class,
        CmsSourceEntity::class,
        CmsCategoryEntity::class,
        CmsListingCacheEntity::class,
        CmsDetailCacheEntity::class,
        PluginSourceEntity::class,
        PluginStorageEntity::class,
        PluginListingCacheEntity::class,
        PluginDetailCacheEntity::class,
        WatchHistoryEntity::class,
        FavoriteEntity::class,
    ],
    version = 10,
    exportSchema = false,
)
abstract class HolyVideoDatabase : RoomDatabase() {
    abstract fun catalogs(): CatalogDao
    abstract fun clips(): ClipDao
    abstract fun playables(): PlayableDao
    abstract fun cms(): CmsDao
    abstract fun plugins(): PluginDao
    abstract fun dramaSpace(): DramaSpaceDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clips ADD COLUMN variantsJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE playables ADD COLUMN variantsJson TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE catalogs ADD COLUMN customName TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE catalogs ADD COLUMN sourcePlatform TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE catalogs ADD COLUMN sourceAccounts TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE catalogs ADD COLUMN refreshedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE catalogs ADD COLUMN coverUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    UPDATE catalogs SET coverUrl = COALESCE((
                        SELECT CASE
                            WHEN lower(substr(trim(previewImageUrl), 1, 8)) = 'https://'
                              OR lower(substr(trim(previewImageUrl), 1, 7)) = 'http://'
                            THEN trim(previewImageUrl)
                            ELSE ''
                        END
                        FROM clips
                        WHERE catalogId = catalogs.id AND sortIndex = 0
                        LIMIT 1
                    ), '')
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    UPDATE catalogs
                    SET coverUrl = (
                        SELECT 'tg:' || trim(mediaKey)
                        FROM clips
                        WHERE clips.catalogId = catalogs.id
                          AND clips.sortIndex = 0
                          AND lower(clips.mediaType) = 'telegram'
                          AND trim(clips.mediaKey) != ''
                        LIMIT 1
                    )
                    WHERE trim(coverUrl) = ''
                      AND EXISTS (
                        SELECT 1 FROM clips
                        WHERE clips.catalogId = catalogs.id
                          AND clips.sortIndex = 0
                          AND lower(clips.mediaType) = 'telegram'
                          AND trim(clips.mediaKey) != ''
                      )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cms_sources` (
                      `catalogId` TEXT NOT NULL,
                      `apiUrl` TEXT NOT NULL,
                      `host` TEXT NOT NULL,
                      `probeStatus` TEXT NOT NULL,
                      `probedAt` INTEGER NOT NULL,
                      `batchId` TEXT NOT NULL,
                      PRIMARY KEY(`catalogId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cms_categories` (
                      `catalogId` TEXT NOT NULL,
                      `typeId` TEXT NOT NULL,
                      `typeName` TEXT NOT NULL,
                      `sortIndex` INTEGER NOT NULL,
                      `fetchedAt` INTEGER NOT NULL,
                      PRIMARY KEY(`catalogId`, `typeId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cms_listing_cache` (
                      `catalogId` TEXT NOT NULL,
                      `kind` TEXT NOT NULL,
                      `query` TEXT NOT NULL,
                      `page` INTEGER NOT NULL,
                      `payload` TEXT NOT NULL,
                      `fetchedAt` INTEGER NOT NULL,
                      PRIMARY KEY(`catalogId`, `kind`, `query`, `page`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cms_detail_cache` (
                      `catalogId` TEXT NOT NULL,
                      `vodId` TEXT NOT NULL,
                      `payload` TEXT NOT NULL,
                      `fetchedAt` INTEGER NOT NULL,
                      PRIMARY KEY(`catalogId`, `vodId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `plugin_sources` (
                      `catalogId` TEXT NOT NULL,
                      `manifestId` TEXT NOT NULL,
                      `version` TEXT NOT NULL,
                      `apiVersion` TEXT NOT NULL,
                      `capabilities` TEXT NOT NULL,
                      `origins` TEXT NOT NULL,
                      `mediaOrigins` TEXT NOT NULL,
                      `publishOrigins` TEXT NOT NULL,
                      `updateUrls` TEXT NOT NULL,
                      `installedAt` INTEGER NOT NULL,
                      `sourceUrl` TEXT NOT NULL,
                      `previousVersion` TEXT NOT NULL,
                      `activeOrigin` TEXT NOT NULL,
                      `coverAlgorithm` TEXT NOT NULL,
                      `coverKey` TEXT NOT NULL,
                      `coverIv` TEXT NOT NULL,
                      PRIMARY KEY(`catalogId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `plugin_storage` (
                      `pluginId` TEXT NOT NULL,
                      `key` TEXT NOT NULL,
                      `value` TEXT NOT NULL,
                      PRIMARY KEY(`pluginId`, `key`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `plugin_listing_cache` (
                      `catalogId` TEXT NOT NULL,
                      `kind` TEXT NOT NULL,
                      `query` TEXT NOT NULL,
                      `page` INTEGER NOT NULL,
                      `payload` TEXT NOT NULL,
                      `fetchedAt` INTEGER NOT NULL,
                      PRIMARY KEY(`catalogId`, `kind`, `query`, `page`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `plugin_detail_cache` (
                      `catalogId` TEXT NOT NULL,
                      `vodId` TEXT NOT NULL,
                      `payload` TEXT NOT NULL,
                      `fetchedAt` INTEGER NOT NULL,
                      PRIMARY KEY(`catalogId`, `vodId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE catalogs ADD COLUMN listOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE catalogs
                    SET listOrder = (
                        SELECT COUNT(*)
                        FROM catalogs AS older
                        WHERE CASE WHEN older.sourceKind = 'bundled' THEN 0 ELSE 1 END
                                < CASE WHEN catalogs.sourceKind = 'bundled' THEN 0 ELSE 1 END
                            OR (
                                CASE WHEN older.sourceKind = 'bundled' THEN 0 ELSE 1 END
                                    = CASE WHEN catalogs.sourceKind = 'bundled' THEN 0 ELSE 1 END
                                AND (
                                    older.importedAt > catalogs.importedAt
                                    OR (
                                        older.importedAt = catalogs.importedAt
                                        AND older.id < catalogs.id
                                    )
                                )
                            )
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watch_history` (
                      `siteKey` TEXT NOT NULL,
                      `dramaId` TEXT NOT NULL,
                      `title` TEXT NOT NULL,
                      `coverUrl` TEXT NOT NULL,
                      `episodeIndex` INTEGER NOT NULL,
                      `episodeTitle` TEXT NOT NULL,
                      `lineIndex` INTEGER NOT NULL,
                      `lineName` TEXT NOT NULL,
                      `totalEpisodes` INTEGER NOT NULL,
                      `positionMs` INTEGER NOT NULL,
                      `durationMs` INTEGER NOT NULL,
                      `lastWatchedAt` INTEGER NOT NULL,
                      `stream` TEXT NOT NULL,
                      `score` TEXT NOT NULL,
                      `categoryTag` TEXT NOT NULL,
                      `finished` INTEGER NOT NULL,
                      PRIMARY KEY(`siteKey`, `dramaId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `favorites` (
                      `siteKey` TEXT NOT NULL,
                      `dramaId` TEXT NOT NULL,
                      `title` TEXT NOT NULL,
                      `coverUrl` TEXT NOT NULL,
                      `rating` TEXT NOT NULL,
                      `categoryTag` TEXT NOT NULL,
                      `totalEpisodes` INTEGER NOT NULL,
                      `finished` INTEGER NOT NULL,
                      `stream` TEXT NOT NULL,
                      `createdAt` INTEGER NOT NULL,
                      PRIMARY KEY(`siteKey`, `dramaId`)
                    )
                    """.trimIndent(),
                )
            }
        }
    }
}
