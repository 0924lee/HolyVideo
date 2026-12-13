package com.holyvideo.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DramaSpaceDao {
    @Query("SELECT * FROM watch_history WHERE siteKey = :siteKey ORDER BY lastWatchedAt DESC")
    fun observeHistory(siteKey: String): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE siteKey = :siteKey ORDER BY lastWatchedAt DESC")
    suspend fun history(siteKey: String): List<WatchHistoryEntity>

    @Query("SELECT * FROM watch_history WHERE siteKey = :siteKey ORDER BY lastWatchedAt DESC LIMIT 1")
    suspend fun latestHistory(siteKey: String): WatchHistoryEntity?

    @Query("SELECT * FROM watch_history WHERE siteKey = :siteKey AND dramaId = :dramaId LIMIT 1")
    suspend fun historyOf(siteKey: String, dramaId: String): WatchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(row: WatchHistoryEntity)

    @Query("DELETE FROM watch_history WHERE siteKey = :siteKey AND dramaId = :dramaId")
    suspend fun deleteHistory(siteKey: String, dramaId: String)

    @Query("DELETE FROM watch_history WHERE siteKey = :siteKey AND dramaId IN (:dramaIds)")
    suspend fun deleteHistoryMany(siteKey: String, dramaIds: List<String>)

    @Query("DELETE FROM watch_history WHERE siteKey = :siteKey")
    suspend fun clearHistory(siteKey: String)

    @Query(
        """
        DELETE FROM watch_history
        WHERE siteKey = :siteKey
          AND dramaId NOT IN (
            SELECT dramaId FROM watch_history
            WHERE siteKey = :siteKey
            ORDER BY lastWatchedAt DESC
            LIMIT :keep
          )
        """,
    )
    suspend fun trimHistory(siteKey: String, keep: Int)

    @Query("SELECT * FROM favorites WHERE siteKey = :siteKey ORDER BY createdAt DESC")
    fun observeFavorites(siteKey: String): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites WHERE siteKey = :siteKey ORDER BY createdAt DESC")
    suspend fun favorites(siteKey: String): List<FavoriteEntity>

    @Query("SELECT COUNT(*) FROM favorites WHERE siteKey = :siteKey")
    fun observeFavoriteCount(siteKey: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM favorites WHERE siteKey = :siteKey")
    suspend fun favoriteCount(siteKey: String): Int

    @Query("SELECT * FROM favorites WHERE siteKey = :siteKey AND dramaId = :dramaId LIMIT 1")
    suspend fun favoriteOf(siteKey: String, dramaId: String): FavoriteEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE siteKey = :siteKey AND dramaId = :dramaId)")
    fun observeIsFavorite(siteKey: String, dramaId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(row: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE siteKey = :siteKey AND dramaId = :dramaId")
    suspend fun deleteFavorite(siteKey: String, dramaId: String)

    @Query("DELETE FROM favorites WHERE siteKey = :siteKey AND dramaId IN (:dramaIds)")
    suspend fun deleteFavoritesMany(siteKey: String, dramaIds: List<String>)

    @Query("DELETE FROM favorites WHERE siteKey = :siteKey")
    suspend fun clearFavorites(siteKey: String)

    @Query(
        """
        SELECT * FROM watch_history
        WHERE siteKey = :siteKey
          AND (title LIKE '%' || :query || '%')
        ORDER BY lastWatchedAt DESC
        """,
    )
    suspend fun searchHistory(siteKey: String, query: String): List<WatchHistoryEntity>

    @Query(
        """
        SELECT * FROM favorites
        WHERE siteKey = :siteKey
          AND (title LIKE '%' || :query || '%' OR categoryTag LIKE '%' || :query || '%')
        ORDER BY createdAt DESC
        """,
    )
    suspend fun searchFavorites(siteKey: String, query: String): List<FavoriteEntity>
}
