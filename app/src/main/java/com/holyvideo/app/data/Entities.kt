package com.holyvideo.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.holyvideo.app.catalog.CatalogSource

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
    @ColumnInfo(defaultValue = "''")
    val sourcePlatform: String = "",
    @ColumnInfo(defaultValue = "''")
    val sourceAccounts: String = "",
    @ColumnInfo(defaultValue = "0")
    val refreshedAt: Long = 0L,
    @ColumnInfo(defaultValue = "''")
    val coverUrl: String = "",
    @ColumnInfo(defaultValue = "0")
    val listOrder: Int = 0,
) {
    fun displayTitle(): String = customName.trim().ifBlank { name }

    fun sourceHandles(): List<String> = CatalogSource.decodeAccounts(sourceAccounts)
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

@Entity(tableName = "cms_sources")
data class CmsSourceEntity(
    @PrimaryKey val catalogId: String,
    val apiUrl: String,
    val host: String,
    val probeStatus: String,
    val probedAt: Long,
    val batchId: String,
)

@Entity(
    tableName = "cms_categories",
    primaryKeys = ["catalogId", "typeId"],
)
data class CmsCategoryEntity(
    val catalogId: String,
    val typeId: String,
    val typeName: String,
    val sortIndex: Int,
    val fetchedAt: Long,
)

@Entity(
    tableName = "cms_listing_cache",
    primaryKeys = ["catalogId", "kind", "query", "page"],
)
data class CmsListingCacheEntity(
    val catalogId: String,
    val kind: String,
    val query: String,
    val page: Int,
    val payload: String,
    val fetchedAt: Long,
)

@Entity(
    tableName = "cms_detail_cache",
    primaryKeys = ["catalogId", "vodId"],
)
data class CmsDetailCacheEntity(
    val catalogId: String,
    val vodId: String,
    val payload: String,
    val fetchedAt: Long,
)

data class CmsCategoryCount(
    val catalogId: String,
    val n: Int,
)

@Entity(tableName = "plugin_sources")
data class PluginSourceEntity(
    @PrimaryKey val catalogId: String,
    val manifestId: String,
    val version: String,
    val apiVersion: String,
    val capabilities: String,
    val origins: String,
    val mediaOrigins: String,
    val publishOrigins: String,
    val updateUrls: String,
    val installedAt: Long,
    val sourceUrl: String,
    val previousVersion: String,
    val activeOrigin: String,
    val coverAlgorithm: String,
    val coverKey: String,
    val coverIv: String,
)

@Entity(
    tableName = "plugin_storage",
    primaryKeys = ["pluginId", "key"],
)
data class PluginStorageEntity(
    val pluginId: String,
    val key: String,
    val value: String,
)

@Entity(
    tableName = "plugin_listing_cache",
    primaryKeys = ["catalogId", "kind", "query", "page"],
)
data class PluginListingCacheEntity(
    val catalogId: String,
    val kind: String,
    val query: String,
    val page: Int,
    val payload: String,
    val fetchedAt: Long,
)

@Entity(
    tableName = "plugin_detail_cache",
    primaryKeys = ["catalogId", "vodId"],
)
data class PluginDetailCacheEntity(
    val catalogId: String,
    val vodId: String,
    val payload: String,
    val fetchedAt: Long,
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
