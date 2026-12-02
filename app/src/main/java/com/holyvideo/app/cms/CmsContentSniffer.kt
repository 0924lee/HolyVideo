package com.holyvideo.app.cms

enum class CmsMediaKind { Hls, Progressive, Unknown }

/**
 * Classifies a play address before a player is built.
 * Extensionless URLs can be decided from a short head: `#EXTM3U` or an MP4 `ftyp` box.
 */
object CmsContentSniffer {
    fun classify(url: String, head: ByteArray? = null): CmsMediaKind {
        val sample = (pathAndQuery(url)).lowercase()
        val path = sample.substringBefore('?')
        when {
            marker(path, "m3u8") -> return CmsMediaKind.Hls
            marker(path, "mp4") -> return CmsMediaKind.Progressive
            marker(sample.substringAfter('?', ""), "m3u8") -> return CmsMediaKind.Hls
            marker(sample.substringAfter('?', ""), "mp4") -> return CmsMediaKind.Progressive
        }
        if (head == null || head.isEmpty()) return CmsMediaKind.Unknown
        if (isPlaylist(head)) return CmsMediaKind.Hls
        if (isMp4(head)) return CmsMediaKind.Progressive
        return CmsMediaKind.Unknown
    }

    fun isPlaylist(head: ByteArray): Boolean {
        val text = head.decodeToString().trimStart('\uFEFF', '\u0000', ' ', '\n', '\r', '\t')
        return text.startsWith("#EXTM3U")
    }

    fun isMp4(head: ByteArray): Boolean {
        if (head.size < 8) return false
        return head[4] == 'f'.code.toByte() &&
            head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() &&
            head[7] == 'p'.code.toByte()
    }

    private fun pathAndQuery(url: String): String {
        val trimmed = url.trim()
        val noFragment = trimmed.substringBefore('#')
        val scheme = noFragment.indexOf("://")
        val start = if (scheme >= 0) noFragment.indexOf('/', scheme + 3).let { if (it < 0) noFragment.length else it } else 0
        return noFragment.substring(start)
    }

    private fun marker(value: String, token: String): Boolean {
        if (value.isBlank()) return false
        return value.contains(".$token") || value.endsWith(token) || value.contains("=$token") || value.contains("$token&")
    }
}
