package com.holyvideo.app.telegram

/**
 * Which playlist cells to thumbnail, in the same order a channel media grid
 * would: the cells on screen, then the nearer rows. Nothing outside that window.
 */
object TelegramMediaGrid {
    const val SPAN = 3
    const val EXTRA_ROWS = 2

    data class Window(val visible: List<Int>, val nearby: List<Int>) {
        fun ordered(): List<Int> = visible + nearby
    }

    fun usesGrid(mediaTypes: Collection<String>): Boolean {
        return mediaTypes.isNotEmpty() && mediaTypes.all { it == "telegram" }
    }

    fun focus(
        count: Int,
        firstVisible: Int,
        lastVisible: Int,
        span: Int = SPAN,
        extraRows: Int = EXTRA_ROWS,
    ): Window {
        if (count <= 0 || span <= 0 || extraRows < 0) return Window(emptyList(), emptyList())
        val first = firstVisible.coerceIn(0, count - 1)
        val last = lastVisible.coerceIn(first, count - 1)
        val visible = (first..last).toList()
        val extra = span * extraRows
        val start = (first - extra).coerceAtLeast(0)
        val end = (last + extra).coerceAtMost(count - 1)
        val center = (first + last) / 2
        val nearby = ((start until first).toList() + ((last + 1)..end).toList())
            .sortedWith(compareBy({ kotlin.math.abs(it - center) }, { it }))
        return Window(visible, nearby)
    }

    /**
     * Below the playing file. While that file still has no readable byte,
     * visible thumbnails stay at the bottom so they do not take the next chunk.
     */
    fun thumbPriority(onScreen: Boolean, playbackHeld: Boolean, playbackHungry: Boolean = false): Int {
        if (playbackHungry) return if (onScreen) 4 else 1
        return when {
            onScreen && playbackHeld -> 31
            onScreen -> 10
            playbackHeld -> 14
            else -> 4
        }
    }
}
