package com.holyvideo.app.telegram

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class TelegramCollectResult(
    val json: String,
    val title: String,
    val complete: Boolean,
    val kept: Int,
    val blocked: Int,
    val message: String,
)

object TelegramCatalog {
    fun document(
        title: String,
        username: String,
        chatId: Long,
        videos: List<TelegramVideoMessage>,
    ): String {
        val account = refreshTarget(username, chatId)
        val posts = videos.sortedWith(compareByDescending<TelegramVideoMessage> { it.dateUnix }.thenByDescending { it.messageId })
        val root = buildJsonObject {
            put(
                "meta",
                buildJsonObject {
                    put("name", title.ifBlank { account })
                    put("source", "telegram")
                    put("account", account)
                    put("post_count", posts.size)
                    put("note", "换一台设备需要用能看这个频道的 Telegram 账号重新登录。目录里没有登录信息，也没有视频文件。")
                },
            )
            put(
                "posts",
                buildJsonArray {
                    posts.forEach { video -> add(postJson(video, username)) }
                },
            )
        }
        return root.toString() + "\n"
    }

    /**
     * The resource card uses the newest post, the same post [document] puts first.
     * Import asks for that one still so the card does not stay on the blurry mini.
     */
    fun coverMediaKey(videos: List<TelegramVideoMessage>): String {
        val newest = videos.maxWithOrNull(
            compareBy<TelegramVideoMessage> { it.dateUnix }.thenBy { it.messageId },
        ) ?: return ""
        if (newest.messageId <= 0L || newest.chatId == 0L) return ""
        return TelegramRef.mediaKey(newest.chatId, newest.messageId)
    }

    fun refreshTarget(username: String, chatId: Long): String {
        val name = username.trim().removePrefix("@")
        return if (name.isNotBlank()) "@$name" else chatId.toString()
    }

    fun summarize(title: String, kept: Int, blocked: Int, complete: Boolean): String {
        val head = if (complete) "已读完 $kept 条。" else "没有读完，停在 $kept 条。这次不会写入目录。"
        val extra = if (blocked > 0) "另有 $blocked 条开了内容保护，没有收入。" else ""
        return listOf("「$title」", head, extra).filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun postJson(video: TelegramVideoMessage, username: String) = buildJsonObject {
        val account = TelegramLinks.accountLabel(video.username.ifBlank { username }, "", video.chatId)
        put("account", account)
        put("id", TelegramRef.postId(video.chatId, video.messageId))
        put("url", TelegramLinks.watch(video.username.ifBlank { username }, video.chatId, video.messageId))
        put("caption", video.caption)
        put("created_at_shanghai", TelegramTime.shanghai(video.dateUnix))
        put(
            "videos",
            JsonArray(
                listOf(
                    buildJsonObject {
                        put("media_type", "telegram")
                        put("media_key", TelegramRef.mediaKey(video.chatId, video.messageId))
                        put("duration_ms", video.durationSec.coerceAtLeast(0) * 1000L)
                        put("width", video.width.coerceAtLeast(0))
                        put("height", video.height.coerceAtLeast(0))
                        if (video.mime.isNotBlank()) put("mime_type", video.mime)
                        put(
                            "telegram",
                            buildJsonObject {
                                put("chat_id", video.chatId)
                                put("message_id", video.messageId)
                                if (video.albumId != 0L) put("album_id", video.albumId)
                            },
                        )
                        put("variants", JsonArray(emptyList()))
                    },
                ),
            ),
        )
    }
}

object TelegramExportGuard {
    private val forbiddenKeys = listOf(
        "\"api_hash\"",
        "\"api_id\"",
        "\"phone_number\"",
        "\"password\"",
        "\"remote_file_id\"",
        "\"database_encryption_key\"",
        "/data/",
    )

    fun leaks(json: String): List<String> = forbiddenKeys.filter { token -> json.contains(token) }

    fun keepsReference(json: String, chatId: Long, messageId: Long): Boolean {
        return json.contains("\"chat_id\":$chatId") && json.contains("\"message_id\":$messageId") &&
            !json.contains("best_mp4_url")
    }
}
