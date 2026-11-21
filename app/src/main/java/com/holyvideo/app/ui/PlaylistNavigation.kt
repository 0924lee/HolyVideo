package com.holyvideo.app.ui

import com.holyvideo.app.catalog.formatClock
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.canPlay

data class PlaylistEntry(
    val index: Int,
    val itemKey: String,
    val mediaKey: String,
    val mediaType: String,
    val caption: String,
    val durationLabel: String,
    val thumbnailUrl: String,
    val account: String,
    val current: Boolean,
    val playable: Boolean,
)

object PlaylistNavigation {
    fun coerceIndex(count: Int, index: Int): Int {
        if (count <= 0) return 0
        return index.coerceIn(0, count - 1)
    }

    fun entries(clips: List<ClipEntity>, currentIndex: Int): List<PlaylistEntry> {
        if (clips.isEmpty()) return emptyList()
        val current = currentIndex.coerceIn(0, clips.lastIndex)
        return clips.mapIndexed { index, clip ->
            val playable = clip.canPlay()
            val duration = clip.durationLabel.ifBlank {
                formatClock(clip.durationMs).takeIf { clip.durationMs > 0 }.orEmpty()
            }
            PlaylistEntry(
                index = index,
                itemKey = clip.itemKey,
                mediaKey = clip.mediaKey,
                mediaType = clip.mediaType,
                caption = clip.caption.ifBlank { "（无文案）" },
                durationLabel = if (playable) {
                    duration
                } else {
                    listOf(duration, "暂无直链").filter { it.isNotBlank() }.joinToString(" · ")
                },
                thumbnailUrl = clip.previewImageUrl,
                account = clip.account,
                current = index == current,
                playable = playable,
            )
        }
    }
}
