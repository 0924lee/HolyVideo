package com.holyvideo.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {
    @Query("SELECT * FROM catalogs ORDER BY listOrder ASC, importedAt DESC, id ASC")
    fun observe(): Flow<List<CatalogEntity>>

    @Query("SELECT * FROM catalogs")
    suspend fun all(): List<CatalogEntity>

    @Query("SELECT * FROM catalogs WHERE id = :id")
    suspend fun get(id: String): CatalogEntity?

    @Query("SELECT * FROM catalogs WHERE name = :name LIMIT 1")
    suspend fun byName(name: String): CatalogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(catalog: CatalogEntity)

    @Query("DELETE FROM catalogs WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM catalogs WHERE sourceKind = 'bundled'")
    suspend fun deleteBundled()
}

@Dao
interface ClipDao {
    @Query("SELECT * FROM clips WHERE catalogId = :catalogId ORDER BY sortIndex ASC")
    suspend fun forCatalog(catalogId: String): List<ClipEntity>

    @Query("SELECT * FROM clips ORDER BY createdAtEpochMs DESC, sortIndex ASC")
    suspend fun all(): List<ClipEntity>

    @Query("SELECT * FROM clips WHERE mp4Url = ''")
    suspend fun unresolved(): List<ClipEntity>

    @Query("DELETE FROM clips WHERE catalogId = :catalogId")
    suspend fun deleteCatalog(catalogId: String)

    @Query("DELETE FROM clips WHERE catalogId = :catalogId AND postId = :postId AND mp4Url = ''")
    suspend fun deleteUnresolved(catalogId: String, postId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(clips: List<ClipEntity>)

    @Query("SELECT DISTINCT account FROM clips WHERE account != '' AND (:catalogId = '' OR catalogId = :catalogId) ORDER BY account")
    suspend fun accounts(catalogId: String): List<String>

    @Query("SELECT COUNT(*) FROM clips WHERE postId = :postId")
    suspend fun countForPost(postId: String): Int
}

@Dao
interface PlayableDao {
    @Query("SELECT * FROM playables")
    suspend fun all(): List<PlayableEntity>

    @Query("SELECT * FROM playables WHERE postId = :postId")
    suspend fun forPost(postId: String): List<PlayableEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<PlayableEntity>)

    @Query("DELETE FROM playables WHERE postId = :postId")
    suspend fun deleteForPost(postId: String)
}

@Dao
interface CmsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSource(row: CmsSourceEntity)

    @Query("SELECT * FROM cms_sources WHERE catalogId = :id")
    suspend fun source(id: String): CmsSourceEntity?

    @Query("SELECT * FROM cms_sources")
    suspend fun sources(): List<CmsSourceEntity>

    @Query("DELETE FROM cms_sources WHERE catalogId = :id")
    suspend fun deleteSource(id: String)

    @Query("DELETE FROM cms_categories WHERE catalogId = :id")
    suspend fun deleteCategories(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategories(rows: List<CmsCategoryEntity>)

    @Query("SELECT * FROM cms_categories WHERE catalogId = :id ORDER BY sortIndex ASC")
    suspend fun categories(id: String): List<CmsCategoryEntity>

    @Query("SELECT catalogId AS catalogId, COUNT(*) AS n FROM cms_categories GROUP BY catalogId")
    suspend fun categoryCounts(): List<CmsCategoryCount>

    @Query("SELECT * FROM cms_listing_cache WHERE catalogId = :catalogId AND kind = :kind AND query = :query AND page = :page")
    suspend fun listing(catalogId: String, kind: String, query: String, page: Int): CmsListingCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertListing(row: CmsListingCacheEntity)

    @Query("DELETE FROM cms_listing_cache WHERE catalogId = :id")
    suspend fun deleteListings(id: String)

    @Query("SELECT * FROM cms_detail_cache WHERE catalogId = :catalogId AND vodId = :vodId")
    suspend fun detail(catalogId: String, vodId: String): CmsDetailCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDetail(row: CmsDetailCacheEntity)

    @Query("SELECT vodId FROM cms_detail_cache WHERE catalogId = :catalogId ORDER BY fetchedAt ASC")
    suspend fun detailOrder(catalogId: String): List<String>

    @Query("DELETE FROM cms_detail_cache WHERE catalogId = :catalogId AND vodId = :vodId")
    suspend fun deleteDetail(catalogId: String, vodId: String)

    @Query("DELETE FROM cms_detail_cache WHERE catalogId = :id")
    suspend fun deleteDetails(id: String)
}

@Dao
interface PluginDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSource(row: PluginSourceEntity)

    @Query("SELECT * FROM plugin_sources WHERE catalogId = :id")
    suspend fun source(id: String): PluginSourceEntity?

    @Query("SELECT * FROM plugin_sources")
    suspend fun sources(): List<PluginSourceEntity>

    @Query("DELETE FROM plugin_sources WHERE catalogId = :id")
    suspend fun deleteSource(id: String)

    @Query("SELECT * FROM plugin_storage WHERE pluginId = :pluginId AND `key` = :key")
    suspend fun storage(pluginId: String, key: String): PluginStorageEntity?

    @Query("SELECT `key` FROM plugin_storage WHERE pluginId = :pluginId")
    suspend fun storageKeys(pluginId: String): List<String>

    @Query("SELECT * FROM plugin_storage WHERE pluginId = :pluginId")
    suspend fun storageAll(pluginId: String): List<PluginStorageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStorage(row: PluginStorageEntity)

    @Query("DELETE FROM plugin_storage WHERE pluginId = :pluginId AND `key` = :key")
    suspend fun deleteStorageKey(pluginId: String, key: String)

    @Query("DELETE FROM plugin_storage WHERE pluginId = :pluginId")
    suspend fun deleteStorage(pluginId: String)

    @Query("SELECT * FROM plugin_listing_cache WHERE catalogId = :catalogId AND kind = :kind AND query = :query AND page = :page")
    suspend fun listing(catalogId: String, kind: String, query: String, page: Int): PluginListingCacheEntity?

    /** 资源页插件卡片补封面：读这个插件已缓存的列表（首页优先），不跑脚本、不联网。 */
    @Query("SELECT * FROM plugin_listing_cache WHERE catalogId = :catalogId ORDER BY CASE WHEN kind = 'home' THEN 0 ELSE 1 END, fetchedAt DESC LIMIT 12")
    suspend fun listingsForCover(catalogId: String): List<PluginListingCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertListing(row: PluginListingCacheEntity)

    @Query("DELETE FROM plugin_listing_cache WHERE catalogId = :id")
    suspend fun deleteListings(id: String)

    @Query("SELECT * FROM plugin_detail_cache WHERE catalogId = :catalogId AND vodId = :vodId")
    suspend fun detail(catalogId: String, vodId: String): PluginDetailCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDetail(row: PluginDetailCacheEntity)

    @Query("SELECT vodId FROM plugin_detail_cache WHERE catalogId = :catalogId ORDER BY fetchedAt ASC")
    suspend fun detailOrder(catalogId: String): List<String>

    @Query("DELETE FROM plugin_detail_cache WHERE catalogId = :catalogId AND vodId = :vodId")
    suspend fun deleteDetail(catalogId: String, vodId: String)

    @Query("DELETE FROM plugin_detail_cache WHERE catalogId = :id")
    suspend fun deleteDetails(id: String)
}
