package com.holyvideo.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "catalogs")
data class CatalogEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sourceKind: String,
    val fileName: String,
    val storedPath: String,
    val importedAt: Long,
    val clipCount: Int,
    val playableCount: Int,
    @ColumnInfo(defaultValue = "''")
    val customName: String = "",
) {
    fun displayTitle(): String = customName.trim().ifBlank { name }
}

@Entity(
    tableName = "clips",
    primaryKeys = ["catalogId", "itemKey"],
    indices = [
        Index("catalogId"),
        Index("postId"),
        Index("account"),
    ],
)
data class ClipEntity(
    val catalogId: String,
    val itemKey: String,
    val postId: String,
    val mediaKey: String,
    val account: String,
    val postUrl: String,
    val caption: String,
    val createdAtShanghai: String,
    val createdAtEpochMs: Long,
    val possiblySensitive: Boolean,
    val mediaType: String,
    val durationMs: Long,
    val durationLabel: String,
    val width: Int,
    val height: Int,
    val previewImageUrl: String,
    val mp4Url: String,
    val bitRate: Int,
    val sortIndex: Int,
    @ColumnInfo(defaultValue = "''")
    val variantsJson: String = "",
)

@Entity(
    tableName = "playables",
    primaryKeys = ["postId", "mediaKey"],
)
data class PlayableEntity(
    val postId: String,
    val mediaKey: String,
    val account: String,
    val postUrl: String,
    val caption: String,
    val createdAtShanghai: String,
    val possiblySensitive: Boolean,
    val mediaType: String,
    val durationMs: Long,
    val durationLabel: String,
    val width: Int,
    val height: Int,
    val previewImageUrl: String,
    val mp4Url: String,
    val bitRate: Int,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "''")
    val variantsJson: String = "",
)
