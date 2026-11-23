package com.holyvideo.app.catalog

import com.holyvideo.app.data.ClipEntity

/**
 * The card cover is the newest stored clip (sortIndex 0) when that clip has an
 * http(s) preview. A missing image stops there; later clips are not scanned.
 */
object CatalogCover {
    fun httpUrl(raw: String): String {
        val url = raw.trim()
        val scheme = url.lowercase()
        return if (scheme.startsWith("https://") || scheme.startsWith("http://")) url else ""
    }

    fun fromFirst(clips: List<ClipEntity>): String {
        val first = clips.firstOrNull { it.sortIndex == 0 } ?: return ""
        return httpUrl(first.previewImageUrl)
    }
}
