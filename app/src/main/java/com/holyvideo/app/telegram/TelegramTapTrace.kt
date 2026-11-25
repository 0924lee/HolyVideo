package com.holyvideo.app.telegram

import android.os.SystemClock

/**
 * Local timings for the last tap, in milliseconds from the tap. Stages:
 * ready (TDLib session), message, request (download asked), byte (TDLib has
 * a local prefix), play (player handed the url), open (first DataSource open),
 * read (first byte the player read), size (video size known), frame (first
 * frame rendered). The log line adds where the first open started, how many
 * bytes were already local at the first read, the container, and the video
 * size. It is not uploaded and it has no file, chat, or account data.
 */
object TelegramTapTrace {
    private val lock = Any()
    private var origin = 0L
    private var fileId = 0
    private var reported = false
    private var opens = 0
    private var farOpens = 0
    private val marks = LinkedHashMap<String, Long>()
    private val details = LinkedHashMap<String, String>()

    private val shown = listOf(
        "ready" to "会话",
        "message" to "消息",
        "request" to "请求",
        "byte" to "首字节",
        "open" to "开流",
        "read" to "读取",
        "size" to "尺寸",
        "frame" to "首帧",
    )
    private val logged = listOf("ready", "message", "request", "byte", "play", "open", "read", "size", "frame")

    fun begin(now: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            origin = now
            fileId = 0
            reported = false
            opens = 0
            farOpens = 0
            marks.clear()
            details.clear()
            marks["tap"] = now
        }
    }

    /** The file this tap plays. Opens and reads of any other file are ignored. */
    fun bind(fileId: Int) {
        synchronized(lock) {
            if (origin != 0L && this.fileId == 0) this.fileId = fileId
        }
    }

    fun mark(stage: String, now: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            if (origin == 0L || stage in marks) return
            marks[stage] = now
        }
    }

    fun detail(key: String, value: String) {
        synchronized(lock) {
            if (origin == 0L || key in details) return
            details[key] = value
        }
    }

    fun opened(fileId: Int, position: Long, fileSize: Long, now: Long = SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            if (!bound(fileId) || "frame" in marks) return
            opens += 1
            if (fileSize > TelegramStreamPlan.TAIL && position >= fileSize - TelegramStreamPlan.TAIL) farOpens += 1
            if ("open" !in marks) {
                marks["open"] = now
                details["offset"] = kb(position)
            }
        }
    }

    fun awaitingRead(fileId: Int): Boolean = synchronized(lock) { bound(fileId) && "read" !in marks }

    fun read(
        fileId: Int,
        position: Long,
        localAtPosition: Long,
        buffer: ByteArray,
        offset: Int,
        count: Int,
        now: Long = SystemClock.elapsedRealtime(),
    ) {
        synchronized(lock) {
            if (!bound(fileId) || "read" in marks) return
            marks["read"] = now
            details["local"] = kb(localAtPosition)
            details["fmt"] = if (position == 0L) container(buffer, offset, count) else "mid"
        }
    }

    fun line(): String {
        synchronized(lock) {
            if (origin == 0L) return ""
            return shown.joinToString(" · ") { (stage, label) -> "$label ${gap(stage)}" } + " (ms)"
        }
    }

    /** Fields for one debug-log line per tap. Null once this tap has been reported. */
    fun takeReport(end: String): List<Pair<String, String>>? {
        synchronized(lock) {
            if (origin == 0L || reported) return null
            reported = true
            val out = mutableListOf("end" to end)
            logged.forEach { stage -> out += stage to (marks[stage]?.let { (it - origin).coerceAtLeast(0L).toString() } ?: "-") }
            out += "offset" to (details["offset"] ?: "-")
            out += "local" to (details["local"] ?: "-")
            out += "fmt" to (details["fmt"] ?: "-")
            out += "dim" to (details["dim"] ?: "-")
            out += "opens" to opens.toString()
            out += "tail" to farOpens.toString()
            details["path"]?.let { out += "path" to it }
            return out
        }
    }

    /** The first bytes of a file: MP4 has `ftyp` at 4, Matroska/WebM starts 1A45DFA3, MPEG-TS starts 0x47. */
    fun container(buffer: ByteArray, offset: Int, count: Int): String {
        if (count <= 0 || offset < 0 || offset + count > buffer.size) return "other"
        fun at(index: Int): Int = buffer[offset + index].toInt() and 0xFF
        if (count >= 8 && at(4) == 'f'.code && at(5) == 't'.code && at(6) == 'y'.code && at(7) == 'p'.code) return "mp4"
        if (count >= 4 && at(0) == 0x1A && at(1) == 0x45 && at(2) == 0xDF && at(3) == 0xA3) return "mkv"
        if (at(0) == 0x47) return "ts"
        return "other"
    }

    private fun bound(fileId: Int): Boolean = origin != 0L && this.fileId != 0 && this.fileId == fileId

    private fun gap(stage: String): String {
        val at = marks[stage] ?: return "…"
        return (at - origin).coerceAtLeast(0L).toString()
    }

    private fun kb(bytes: Long): String = "${(bytes.coerceAtLeast(0L) + 1023L) / 1024L}K"
}
