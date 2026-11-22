package com.holyvideo.app.player

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class DebugExportInfo(
    val versionName: String,
    val versionCode: Long,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
)

/**
 * In-memory playback notes. [enabled] defaults to false and [note] returns
 * before it touches the buffer, so a closed switch does not store event lines.
 * Export is a plain-text snapshot with a version header. Secrets, query
 * strings, and Telegram stream URLs are stripped.
 */
class PlaybackDebugLog(
    private val clock: () -> String = { formatShanghai(System.currentTimeMillis()) },
    private val maxLines: Int = MAX_LINES,
) {
    var enabled: Boolean = false

    private val lines = ArrayDeque<String>()

    fun note(event: String, vararg fields: Pair<String, String>) {
        if (!enabled) return
        val safeEvent = sanitize(event).ifBlank { "event" }
        val body = fields.joinToString(" ") { (key, value) ->
            "${sanitizeKey(key)}=${sanitize(value)}"
        }
        val line = if (body.isEmpty()) "${clock()} $safeEvent" else "${clock()} $safeEvent $body"
        lines.addLast(scrubLine(line))
        while (lines.size > maxLines) lines.removeFirst()
        var chars = 0
        for (saved in lines) chars += saved.length + 1
        while (lines.size > 1 && chars > MAX_CHARS) {
            chars -= lines.removeFirst().length + 1
        }
    }

    fun lineCount(): Int = lines.size

    fun snapshot(): List<String> = lines.toList()

    fun export(info: DebugExportInfo): String {
        val header = buildString {
            appendLine("HolyVideo debug log")
            appendLine("version: ${sanitize(info.versionName)} (${info.versionCode})")
            appendLine("device: ${sanitize(info.manufacturer)} ${sanitize(info.model)}")
            appendLine("android: ${sanitize(info.androidRelease)}")
            appendLine("timezone: Asia/Shanghai")
            appendLine("logging: ${if (enabled) "on" else "off"}")
            if (lines.isEmpty()) appendLine("events: none")
        }
        val body = if (lines.isEmpty()) "" else lines.joinToString("\n")
        return (header + body).lineSequence().map { scrubLine(it) }.joinToString("\n")
    }

    companion object {
        const val MAX_LINES = 400
        const val MAX_CHARS = 120_000
        private val SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")
        private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
        private val SECRET = Regex(
            "(?i)(api[_-]?hash|auth[_-]?token|access[_-]?token|ct0|session[_-]?id)[=:]?\\S*|bearer\\s+\\S+|\\b1[3-9]\\d{9}\\b",
        )
        private val USERINFO = Regex("(?i)(https?://)[^/\\s@]+@")

        fun formatShanghai(epochMs: Long): String {
            return FORMAT.format(Instant.ofEpochMilli(epochMs).atZone(SHANGHAI))
        }

        fun sanitize(value: String): String {
            var text = value.replace('\n', ' ').replace('\r', ' ').trim()
            if (text.startsWith("holyvideo-tg:") || text.startsWith("holyvideo-tg://")) return "redacted"
            text = USERINFO.replace(text, "$1")
            val query = text.indexOf('?')
            val fragment = text.indexOf('#')
            val cut = listOf(query, fragment).filter { it >= 0 }.minOrNull()
            if (cut != null && (text.startsWith("http://") || text.startsWith("https://"))) {
                text = text.substring(0, cut)
            }
            text = SECRET.replace(text, "redacted")
            return text.take(180)
        }

        private fun sanitizeKey(key: String): String {
            val clean = key.replace(Regex("[^A-Za-z0-9_-]"), "")
            return clean.ifBlank { "field" }
        }

        private fun scrubLine(line: String): String {
            if (!SECRET.containsMatchIn(line) && !line.contains("holyvideo-tg:")) return line
            return SECRET.replace(line.replace("holyvideo-tg:", "redacted:"), "redacted")
        }
    }
}

object PlaybackDebug {
    val log = PlaybackDebugLog()

    fun note(event: String, vararg fields: Pair<String, String>) {
        log.note(event, *fields)
    }
}
