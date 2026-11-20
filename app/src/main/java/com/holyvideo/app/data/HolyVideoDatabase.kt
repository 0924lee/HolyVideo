package com.holyvideo.app.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CatalogEntity::class, ClipEntity::class, PlayableEntity::class],
    version = 4,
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
    }
}
