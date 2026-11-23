package com.holyvideo.app.catalog

import com.holyvideo.app.data.ClipEntity

/**
 * The card cover is only the newest stored clip (`sortIndex == 0`).
 * An X preview is its http(s) address. A Telegram preview is that same clip's
 * media key, resolved later through the playback thumbnail cache. Later clips
 * are not scanned.
 */
object CatalogCover {
    const val TELEGRAM_PREFIX = "tg:"

    fun httpUrl(raw: String): String {
        val url = raw.trim()
        val scheme = url.lowercase()
        return if (scheme.startsWith("https://") || scheme.startsWith("http://")) url else ""
    }

    fun telegramKey(raw: String): String {
        val value = raw.trim()
        if (!value.startsWith(TELEGRAM_PREFIX)) return ""
        return value.removePrefix(TELEGRAM_PREFIX).trim()
    }

    fun fromFirst(clips: List<ClipEntity>): String {
        val first = clips.firstOrNull { it.sortIndex == 0 } ?: return ""
        if (first.mediaType.equals("telegram", ignoreCase = true)) {
            val key = first.mediaKey.trim()
            if (key.isNotEmpty()) return TELEGRAM_PREFIX + key
        }
        return httpUrl(first.previewImageUrl)
    }
}

/** The playback-list still for one Telegram message. Tests substitute a fake. */
interface CatalogStillSource {
    fun cached(mediaKey: String): String?

    fun watch(mediaKey: String, onReady: (String) -> Unit)

    fun release(mediaKey: String, onReady: (String) -> Unit)
}
