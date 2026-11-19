package com.holyvideo.app.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CatalogEntity::class, ClipEntity::class, PlayableEntity::class],
    version = 2,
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
    }
}
