package com.holyvideo.app.cms

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Site-reported engagement counts from plugin detail. Zero means missing or empty. */
data class CmsCounts(
    val like: Long = 0L,
    val collect: Long = 0L,
    val comment: Long = 0L,
)

data class CmsComment(
    val id: String,
    val nickname: String,
    val avatar: String = "",
    val text: String,
    val time: String = "",
    val likeCount: Long = 0L,
    val pinned: Boolean = false,
)

data class CmsCommentPage(
    val ep: Int,
    val items: List<CmsComment>,
    val page: Int,
    val pages: Int,
    val total: Int,
)

/**
 * Comment timestamps from plugins may be unix seconds, millis, or an already
 * formatted string. Display as local Shanghai wall time: yyyy-MM-dd HH:mm.
 */
internal object CmsCommentTime {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val stamped = Regex("""^\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}""")

    fun display(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        if (stamped.containsMatchIn(text)) {
            return text.replace('T', ' ').take(16)
        }
        val epoch = text.toLongOrNull() ?: return text
        val instant = when {
            epoch >= 1_000_000_000_000L -> Instant.ofEpochMilli(epoch)
            epoch >= 1_000_000_000L -> Instant.ofEpochSecond(epoch)
            else -> return text
        }
        return instant.atZone(zone).format(format)
    }
}
