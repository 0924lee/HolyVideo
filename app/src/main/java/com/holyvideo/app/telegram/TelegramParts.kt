package com.holyvideo.app.telegram

/**
 * Contiguous downloaded pieces of one TDLib file. TDLib keeps every piece
 * it has already written; [TelegramFileSnapshot.prefix] only describes the
 * piece it is writing now.
 */
class TelegramParts {
    private val spans = ArrayList<LongArray>()

    fun add(offset: Long, size: Long) {
        if (offset < 0L || size <= 0L) return
        var start = offset
        var end = offset + size
        val kept = ArrayList<LongArray>(spans.size + 1)
        for (span in spans) {
            if (span[1] < start || span[0] > end) {
                kept.add(span)
            } else {
                start = minOf(start, span[0])
                end = maxOf(end, span[1])
            }
        }
        kept.add(longArrayOf(start, end))
        kept.sortBy { it[0] }
        spans.clear()
        spans.addAll(kept)
    }

    /** Bytes that can be read from [offset] without crossing a hole. */
    fun available(offset: Long): Long {
        if (offset < 0L) return 0L
        for (span in spans) {
            if (offset >= span[0] && offset < span[1]) return span[1] - offset
        }
        return 0L
    }
}
