package com.holyvideo.app.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [CatalogEntity::class, ClipEntity::class, PlayableEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class HolyVideoDatabase : RoomDatabase() {
    abstract fun catalogs(): CatalogDao
    abstract fun clips(): ClipDao
    abstract fun playables(): PlayableDao
}
