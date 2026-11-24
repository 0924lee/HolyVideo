package com.holyvideo.app.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CatalogEntity::class, ClipEntity::class, PlayableEntity::class],
    version = 6,
    exportSchema = false,
)
abstract class HolyVideoDatabase : RoomDatabase() {
    abstract fun catalogs(): CatalogDao
    abstract fun clips(): ClipDao
    abstract fun playables(): PlayableDao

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
    }
}
