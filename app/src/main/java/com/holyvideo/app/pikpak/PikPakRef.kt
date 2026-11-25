package com.holyvideo.app.pikpak

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Identity of one PikPak video. The signed CDN address is not part of this.
 * [mediaId] null means the original file. [gcid] is the content hash that
 * survives a deleted file id.
 */
data class PikPakRef(
    val gcid: String,
    val fileId: String,
    val mediaId: String?,
    val folderId: String,
) {
    fun mediaKey(): String = listOf(
        VERSION,
        enc(gcid),
        enc(fileId),
        enc(mediaId ?: ORIGIN),
        enc(folderId),
    ).joinToString(".")

    companion object {
        const val VERSION = "pp1"
        const val ORIGIN = "-"

        fun parse(raw: String): PikPakRef? {
            val parts = raw.trim().split('.')
            if (parts.size != 5 || parts[0] != VERSION) return null
            val gcid = dec(parts[1])
            val fileId = dec(parts[2])
            val media = dec(parts[3])
            val folder = dec(parts[4])
            if (gcid.isBlank() || fileId.isBlank()) return null
            return PikPakRef(
                gcid = gcid,
                fileId = fileId,
                mediaId = media.takeIf { it.isNotBlank() && it != ORIGIN },
                folderId = folder,
            )
        }

        private fun enc(value: String): String =
            URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

        private fun dec(value: String): String =
            URLDecoder.decode(value, Charsets.UTF_8)
    }
}

/** Player address for one variant. It never carries a CDN signature. */
object PikPakPlayback {
    const val SCHEME = "holyvideo-pp"

    fun streamUrl(gcid: String, fileId: String, mediaId: String?): String {
        return "$SCHEME://${enc(gcid)}/${enc(fileId)}/${enc(mediaId ?: PikPakRef.ORIGIN)}"
    }

    fun parse(url: String): Triple<String, String, String?>? {
        val text = url.trim()
        if (!text.startsWith("$SCHEME://")) return null
        val body = text.removePrefix("$SCHEME://")
        val parts = body.split('/')
        if (parts.size != 3) return null
        val gcid = dec(parts[0])
        val fileId = dec(parts[1])
        val media = dec(parts[2])
        if (gcid.isBlank() || fileId.isBlank()) return null
        return Triple(gcid, fileId, media.takeIf { it.isNotBlank() && it != PikPakRef.ORIGIN })
    }

    fun isStreamUrl(url: String): Boolean = parse(url) != null

    fun keep(
        sameClip: Boolean,
        playerStarted: Boolean,
        resolving: Boolean,
        restoreSeek: Boolean,
    ): Boolean {
        if (restoreSeek || !sameClip) return false
        return playerStarted || resolving
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

    private fun dec(value: String): String =
        URLDecoder.decode(value, Charsets.UTF_8)
}

object PikPakLinks {
    /** True when the thumbnail URL itself says it is already past expiry. */
    fun expired(url: String, nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean {
        val text = url.trim()
        if (text.isBlank()) return true
        val query = text.substringAfter('?', "")
        if (query.isEmpty()) return false
        val raw = query.split('&').firstNotNullOfOrNull { pair ->
            val name = pair.substringBefore('=').lowercase()
            val value = pair.substringAfter('=', "")
            if (name == "expire" || name == "expires" || name == "e") value else null
        } ?: return false
        val epoch = raw.toLongOrNull() ?: return false
        val seconds = if (epoch > 10_000_000_000L) epoch / 1000L else epoch
        return seconds <= nowEpochSec
    }
}
