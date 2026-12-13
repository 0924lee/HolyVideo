package com.holyvideo.app.data

import androidx.room.Entity

/**
 * Per-source watch history for the 追剧空间. Kept separate from [CmsWatch]
 * resume marks so episode duration and ordering stay independent of the
 * "记忆播放进度" switch.
 */
@Entity(
    tableName = "watch_history",
    primaryKeys = ["siteKey", "dramaId"],
)
data class WatchHistoryEntity(
    val siteKey: String,
    val dramaId: String,
    val title: String,
    val coverUrl: String,
    val episodeIndex: Int,
    val episodeTitle: String,
    val lineIndex: Int,
    val lineName: String,
    val totalEpisodes: Int,
    val positionMs: Long,
    val durationMs: Long,
    val lastWatchedAt: Long,
    val stream: String = "",
    val score: String = "",
    val categoryTag: String = "",
    val finished: Int = -1,
)

/**
 * Local-only favorites for plugin / MacCMS sources. Never written to a site.
 */
@Entity(
    tableName = "favorites",
    primaryKeys = ["siteKey", "dramaId"],
)
data class FavoriteEntity(
    val siteKey: String,
    val dramaId: String,
    val title: String,
    val coverUrl: String,
    val rating: String,
    val categoryTag: String,
    val totalEpisodes: Int,
    val finished: Int = -1,
    val stream: String = "",
    val createdAt: Long,
)
