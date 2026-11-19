package com.holyvideo.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {
    @Query("SELECT * FROM catalogs ORDER BY CASE sourceKind WHEN 'bundled' THEN 0 ELSE 1 END, importedAt DESC")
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
