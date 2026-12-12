package com.holyvideo.app.cms

import com.holyvideo.app.data.DramaSpaceDao
import com.holyvideo.app.data.FavoriteEntity
import com.holyvideo.app.data.WatchHistoryEntity
import java.util.Locale
import kotlinx.coroutines.flow.Flow

/**
 * Local favorites and watch history for plugin / MacCMS sources.
 * siteKey is the catalogId; it survives plugin overwrite updates.
 */
class DramaSpaceStore(
    private val dao: DramaSpaceDao,
) {
    companion object {
        const val HISTORY_LIMIT = 80
        const val FOCUS_FAVORITES = "favorites"
        const val FOCUS_HISTORY = "history"
    }

    fun observeHistory(siteKey: String): Flow<List<WatchHistoryEntity>> = dao.observeHistory(siteKey)

    fun observeFavorites(siteKey: String): Flow<List<FavoriteEntity>> = dao.observeFavorites(siteKey)

    fun observeFavoriteCount(siteKey: String): Flow<Int> = dao.observeFavoriteCount(siteKey)

    fun observeIsFavorite(siteKey: String, dramaId: String): Flow<Boolean> =
        dao.observeIsFavorite(siteKey, dramaId)

    suspend fun latestHistory(siteKey: String): WatchHistoryEntity? = dao.latestHistory(siteKey)

    suspend fun favoriteCount(siteKey: String): Int = dao.favoriteCount(siteKey)

    suspend fun isFavorite(siteKey: String, dramaId: String): Boolean =
        dao.favoriteOf(siteKey, dramaId) != null

    suspend fun historyOf(siteKey: String, dramaId: String): WatchHistoryEntity? =
        dao.historyOf(siteKey, dramaId)

    suspend fun favorites(siteKey: String): List<FavoriteEntity> = dao.favorites(siteKey)

    suspend fun history(siteKey: String): List<WatchHistoryEntity> = dao.history(siteKey)

    suspend fun rememberWatch(
        siteKey: String,
        dramaId: String,
        title: String,
        coverUrl: String,
        episodeIndex: Int,
        episodeTitle: String,
        lineIndex: Int,
        lineName: String,
        totalEpisodes: Int,
        positionMs: Long,
        durationMs: Long,
        stream: String = "",
        score: String = "",
        categoryTag: String = "",
        finished: Int = -1,
    ) {
        if (siteKey.isBlank() || dramaId.isBlank()) return
        val now = System.currentTimeMillis()
        dao.upsertHistory(
            WatchHistoryEntity(
                siteKey = siteKey,
                dramaId = dramaId,
                title = title.trim().ifBlank { "未命名" },
                coverUrl = coverUrl.trim(),
                episodeIndex = episodeIndex.coerceAtLeast(0),
                episodeTitle = episodeTitle.trim(),
                lineIndex = lineIndex.coerceAtLeast(0),
                lineName = lineName.trim(),
                totalEpisodes = totalEpisodes.coerceAtLeast(0),
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                lastWatchedAt = now,
                stream = stream.trim(),
                score = score.trim(),
                categoryTag = categoryTag.trim(),
                finished = finished,
            ),
        )
        dao.trimHistory(siteKey, HISTORY_LIMIT)
    }

    suspend fun toggleFavorite(
        siteKey: String,
        dramaId: String,
        title: String,
        coverUrl: String,
        rating: String = "",
        categoryTag: String = "",
        totalEpisodes: Int = 0,
        finished: Int = -1,
        stream: String = "",
    ): Boolean {
        if (siteKey.isBlank() || dramaId.isBlank()) return false
        val existing = dao.favoriteOf(siteKey, dramaId)
        if (existing != null) {
            dao.deleteFavorite(siteKey, dramaId)
            return false
        }
        dao.upsertFavorite(
            FavoriteEntity(
                siteKey = siteKey,
                dramaId = dramaId,
                title = title.trim().ifBlank { "未命名" },
                coverUrl = coverUrl.trim(),
                rating = rating.trim(),
                categoryTag = categoryTag.trim(),
                totalEpisodes = totalEpisodes.coerceAtLeast(0),
                finished = finished,
                stream = stream.trim(),
                createdAt = System.currentTimeMillis(),
            ),
        )
        return true
    }

    suspend fun removeFavorite(siteKey: String, dramaId: String) {
        dao.deleteFavorite(siteKey, dramaId)
    }

    suspend fun removeHistory(siteKey: String, dramaId: String) {
        dao.deleteHistory(siteKey, dramaId)
    }

    suspend fun removeFavorites(siteKey: String, dramaIds: List<String>) {
        if (dramaIds.isEmpty()) return
        dao.deleteFavoritesMany(siteKey, dramaIds)
    }

    suspend fun removeHistories(siteKey: String, dramaIds: List<String>) {
        if (dramaIds.isEmpty()) return
        dao.deleteHistoryMany(siteKey, dramaIds)
    }

    suspend fun clearHistory(siteKey: String) {
        dao.clearHistory(siteKey)
    }

    suspend fun clearFavorites(siteKey: String) {
        dao.clearFavorites(siteKey)
    }

    suspend fun clearSite(siteKey: String) {
        if (siteKey.isBlank()) return
        dao.clearHistory(siteKey)
        dao.clearFavorites(siteKey)
    }

    suspend fun search(siteKey: String, query: String): Pair<List<WatchHistoryEntity>, List<FavoriteEntity>> {
        val q = query.trim()
        if (q.isEmpty()) {
            return dao.history(siteKey) to dao.favorites(siteKey)
        }
        return dao.searchHistory(siteKey, q) to dao.searchFavorites(siteKey, q)
    }
}

/** Episode-internal progress text: "第18集 · 75%" or just "第18集". */
object DramaProgressLabel {
    fun episodeLine(episodeIndex: Int, positionMs: Long, durationMs: Long): String {
        val epNum = (episodeIndex + 1).coerceAtLeast(1)
        val ep = "第" + epNum + "集"
        if (durationMs <= 0L || positionMs <= 0L) return ep
        val pct = ((positionMs.toDouble() / durationMs.toDouble()) * 100.0).toInt().coerceIn(0, 99)
        if (pct <= 0) return ep
        return ep + " · " + pct + "%"
    }

    fun fraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun formatCount(value: Long): String? {
        if (value <= 0L) return null
        return when {
            value >= 100_000_000L -> {
                val n = value / 100_000_000.0
                String.format(Locale.CHINA, "%.1f亿", n).replace(".0亿", "亿")
            }
            value >= 10_000L -> {
                val n = value / 10_000.0
                String.format(Locale.CHINA, "%.1f万", n).replace(".0万", "万")
            }
            else -> value.toString()
        }
    }
}
