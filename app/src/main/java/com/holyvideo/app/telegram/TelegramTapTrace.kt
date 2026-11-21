package com.holyvideo.app.telegram

import android.os.SystemClock

/**
 * Local timings for the last tap. Each stage is the time since the previous
 * one, and 总计 is the only number counted from the tap. 1.7.8 showed every
 * stage as milliseconds since the tap, so the last one, labeled 首帧, was
 * always the whole wait and was stamped when playback started rather than
 * when a frame was rendered.
 *
 * A mark carries the generation returned by [begin]. A callback from the
 * previous player cannot stamp the tap that replaced it.
 * The line is only stage names and milliseconds. It is not uploaded and it
 * has no file, chat, or account data.
 */
object TelegramTapTrace {
    const val PREPARE = "prepare"
    const val BYTE = "byte"
    const val BUFFER = "buffer"
    const val DECODE = "decode"
    const val FRAME = "frame"

    private val lock = Any()
    private var generation = 0L
    private var origin = 0L
    private val marks = LinkedHashMap<String, Long>()
    private var listener: (() -> Unit)? = null

    var onChanged: (() -> Unit)?
        get() = synchronized(lock) { listener }
        set(value) {
            synchronized(lock) { listener = value }
        }

    fun begin(now: Long = SystemClock.elapsedRealtime()): Long {
        synchronized(lock) {
            generation += 1
            origin = now
            marks.clear()
            marks["tap"] = now
            return generation
        }
    }

    fun current(): Long = synchronized(lock) { generation }

    fun mark(stage: String, generation: Long, now: Long = SystemClock.elapsedRealtime()) {
        val notify = synchronized(lock) {
            if (generation != this.generation || origin == 0L || stage in marks) return
            marks[stage] = now
            listener
        }
        notify?.invoke()
    }

    fun line(): String {
        synchronized(lock) {
            if (origin == 0L) return ""
            return "准备 ${sinceTap(PREPARE)} · 等数据 ${since(PREPARE, BYTE)} · 缓冲 ${sinceLatest(BUFFER, PREPARE, BYTE)} · 解码 ${since(BUFFER, DECODE)} · 首帧 ${since(DECODE, FRAME)} · 总计 ${sinceTap(FRAME)}"
        }
    }

    private fun sinceTap(stage: String): String = since(null, stage)

    /** Duration of [stage] after [prior], or 0 when [stage] was already done. */
    private fun since(prior: String?, stage: String): String {
        val end = marks[stage] ?: return "…"
        val start = if (prior == null) origin else marks[prior] ?: return "…"
        return "${(end - start).coerceAtLeast(0L)}ms"
    }

    /** Duration of [stage] after the later of the priors that have been marked. */
    private fun sinceLatest(stage: String, vararg priors: String): String {
        val end = marks[stage] ?: return "…"
        val start = priors.mapNotNull { marks[it] }.maxOrNull() ?: return "…"
        return "${(end - start).coerceAtLeast(0L)}ms"
    }
}
