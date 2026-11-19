package com.holyvideo.app.catalog

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object ShanghaiTime {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val patterns = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy/MM/dd HH:mm:ss",
        "yyyy/MM/dd HH:mm",
        "yyyy.MM.dd HH:mm:ss",
        "yyyy.MM.dd HH:mm",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ss.SSS",
    ).map { DateTimeFormatter.ofPattern(it) }

    fun parseEpochMillis(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty()) return 0L
        if (text.endsWith("Z") || Regex("""[+-]\d{2}:?\d{2}$""").containsMatchIn(text)) {
            try {
                return OffsetDateTime.parse(text).toInstant().toEpochMilli()
            } catch (_: Exception) {
                // Fall through to Shanghai local patterns.
            }
        }
        for (pattern in patterns) {
            try {
                return LocalDateTime.parse(text, pattern).atZone(zone).toInstant().toEpochMilli()
            } catch (_: Exception) {
                // Try the next pattern.
            }
        }
        return 0L
    }
}

fun durationLabelToMillis(label: String): Long {
    val parts = label.trim().split(":")
    if (parts.size !in 2..3) return 0L
    val numbers = parts.map { it.toLongOrNull() ?: return 0L }
    val seconds = when (numbers.size) {
        2 -> numbers[0] * 60 + numbers[1]
        else -> numbers[0] * 3600 + numbers[1] * 60 + numbers[2]
    }
    return seconds * 1000L
}

fun formatClock(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val total = ms / 1000
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
