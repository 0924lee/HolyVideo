package com.holyvideo.app.player

import com.holyvideo.app.pikpak.PikPakPlayback
import com.holyvideo.app.telegram.TelegramPlayback

/**
 * The address the existing player should open.
 * A PikPak `holyvideo-pp` address is a file reference, not an X post link.
 * An empty result is the X "no direct link" case.
 */
internal object PlaybackAddress {
    fun resolve(forced: String, fallback: String): String? {
        direct(forced)?.let { return it }
        return direct(fallback)
    }

    private fun direct(url: String): String? {
        if (url.isBlank()) return null
        TelegramPlayback.localPlaybackUrl(url)?.let { return it }
        if (TelegramPlayback.isStreamUrl(url) || PikPakPlayback.isStreamUrl(url)) return url
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        return null
    }
}
