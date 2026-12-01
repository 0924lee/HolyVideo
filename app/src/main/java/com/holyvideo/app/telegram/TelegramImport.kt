package com.holyvideo.app.telegram

/**
 * Paging and failure rules for a Telegram catalog read. The catalog stores
 * chat and message ids. This does not download video files.
 */
object TelegramImport {
    const val PAGE_LIMIT = 100
    const val OPEN_TIMEOUT_MS = 20_000L
    const val PAGE_TIMEOUT_MS = 30_000L
    const val FLOOD_BUDGET_SEC = 60

    fun nextCursor(previous: Long, nextFromMessageId: Long): Long? {
        if (nextFromMessageId <= 0L || nextFromMessageId == previous) return null
        return nextFromMessageId
    }

    fun allowFlood(seconds: Int, spentSec: Int): Boolean {
        if (!TelegramFlood.canWait(seconds)) return false
        return spentSec + seconds <= FLOOD_BUDGET_SEC
    }

    /** No video messages means the channel may store clips as documents, so history is read once. */
    fun historyFallback(videoMessages: Int): Boolean = videoMessages == 0

    fun reading(kept: Int): String = if (kept <= 0) "正在读取" else "正在读取，已有 $kept 条"

    fun counted(kept: Int): String = "已有 $kept 条"

    fun flood(seconds: Int): String = "Telegram 要求等待 $seconds 秒"

    fun openTimeout(): String = "打开频道超时。可以再试。没有改目录。"

    fun pageTimeout(kept: Int): String = "读取停住了，已有 $kept 条。可以再试。没有改目录。"

    fun floodStop(kept: Int): String = "Telegram 要求等待更久，停在 $kept 条。可以再试。没有改目录。"
}

/** Cover stays up for a Telegram stream until a real frame size is known. */
object TelegramSurface {
    fun hideCover(stream: Boolean, keepCover: Boolean, rendered: Boolean): Boolean {
        if (!stream || !keepCover) return true
        return rendered
    }

    /**
     * A still that arrives after the first frame must not cover the surface.
     * Opening the current list delivers the cached still again; playback keeps going.
     */
    fun revealCover(frameVisible: Boolean): Boolean = !frameVisible

    /** Reveal the cover only while the surface has not shown a frame. A later still stays underneath. */
    fun showIncoming(cover: android.view.View, frameVisible: Boolean): Boolean {
        val reveal = revealCover(frameVisible)
        if (reveal) cover.visibility = android.view.View.VISIBLE
        return reveal
    }

    /** The playback waiter is finished once the sharp still is on disk. Later list opens must not call it again. */
    fun retainPlaybackWaiter(stillReady: Boolean): Boolean = !stillReady

    fun sameCover(current: String?, next: String?): Boolean {
        return !next.isNullOrBlank() && current == next
    }
}

object DebugOverlay {
    fun visible(enabled: Boolean, line: String): Boolean = enabled && line.isNotBlank()
}
