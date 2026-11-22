package com.holyvideo.app.catalog

import java.net.URLDecoder

/**
 * Playlist export and the debug log both use the system document creator
 * (save to a place the user picks). Neither one opens the share sheet.
 */
internal object DocumentSave {
    const val DELIVERY = "local-document"
    const val PLAYLIST_MIME = "application/zip"
    const val PLAYLIST_NAME = "HolyVideo目录.zip"
    const val DEBUG_LOG_MIME = "text/plain"
    const val DEBUG_LOG_NAME = "holyvideo-debug-log.txt"

    fun locationLabel(documentId: String): String {
        val decoded = try {
            URLDecoder.decode(documentId, Charsets.UTF_8.name())
        } catch (_: Exception) {
            documentId
        }
        val colon = decoded.indexOf(':')
        if (colon >= 0 && colon < decoded.lastIndex) {
            val relative = decoded.substring(colon + 1).trimStart('/')
            if (relative.isNotBlank()) return relative
        }
        return decoded.ifBlank { documentId }
    }

    fun savedMessage(documentId: String): String = "已保存到 ${locationLabel(documentId)}"
}
