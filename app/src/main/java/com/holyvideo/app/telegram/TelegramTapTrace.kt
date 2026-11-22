package com.holyvideo.app.telegram

import android.os.SystemClock

/**
 * Local timings for the last tap. The line is only stage names and
 * milliseconds. It is not uploaded and it has no file, chat, or account data.
 */
object TelegramTapTrace {
    private val lock = Any()
    private var origin = 0L
    private val marks = LinkedHashMap<String, Long>()

    fun begin(now: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            origin = now
            marks.clear()
            marks["tap"] = now
        }
    }

    fun mark(stage: String, now: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            if (origin == 0L || stage in marks) return
            marks[stage] = now
        }
    }

    fun line(): String {
        synchronized(lock) {
            if (origin == 0L) return ""
            return "会话 ${gap("ready")} · 消息 ${gap("message")} · 请求 ${gap("request")} · 首字节 ${gap("byte")} · 首帧 ${gap("frame")}"
        }
    }

    private fun gap(stage: String): String {
        val at = marks[stage] ?: return "…"
        return "${(at - origin).coerceAtLeast(0L)}ms"
    }
}
