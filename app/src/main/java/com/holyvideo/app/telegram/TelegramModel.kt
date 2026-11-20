package com.holyvideo.app.telegram

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class TelegramVideoMessage(
    val chatId: Long,
    val messageId: Long,
    val dateUnix: Long,
    val caption: String,
    val width: Int,
    val height: Int,
    val durationSec: Int,
    val mime: String,
    val albumId: Long,
    val protectedContent: Boolean,
    val username: String,
)

data class TelegramTarget(
    val username: String = "",
    val invite: String = "",
    val chatId: Long = 0L,
) {
    val needsExplicitJoin: Boolean get() = invite.isNotBlank()
}

data class TelegramChatChoice(
    val chatId: Long,
    val title: String,
    val username: String,
)

object TelegramLinks {
    fun parseTarget(raw: String): TelegramTarget? {
        val text = raw.trim()
        if (text.isBlank()) return null
        text.toLongOrNull()?.let { id -> if (id != 0L) return TelegramTarget(chatId = id) }
        val invite = inviteHash(text)
        if (invite != null) return TelegramTarget(invite = invite)
        val privateMessage = Regex("""(?i)(?:https?://)?t\.me/c/(\d+)/(\d+)""").find(text)
        if (privateMessage != null) {
            val internal = privateMessage.groupValues[1].toLongOrNull() ?: return null
            return TelegramTarget(chatId = -(1_000_000_000_000L + internal))
        }
        val publicMessage = Regex("""(?i)(?:https?://)?t\.me/([A-Za-z0-9_]{4,})/(\d+)""").find(text)
        if (publicMessage != null) {
            return TelegramTarget(username = publicMessage.groupValues[1])
        }
        val public = Regex("""(?i)(?:https?://)?(?:t\.me|telegram\.me)/([A-Za-z0-9_]{4,})/?$""").find(text)
        if (public != null) return TelegramTarget(username = public.groupValues[1])
        val at = text.removePrefix("@").trim()
        if (at.matches(Regex("""[A-Za-z0-9_]{4,}"""))) return TelegramTarget(username = at)
        return null
    }

    fun watch(username: String, chatId: Long, messageId: Long): String {
        val name = username.trim().removePrefix("@")
        if (name.isNotBlank() && !name.all { it.isDigit() }) return "https://t.me/$name/$messageId"
        val internal = when {
            chatId <= -1_000_000_000_000L -> (-chatId - 1_000_000_000_000L).toString()
            chatId < 0 -> (-chatId).toString()
            else -> chatId.toString()
        }
        return "https://t.me/c/$internal/$messageId"
    }

    fun accountLabel(username: String, title: String, chatId: Long): String {
        val name = username.trim().removePrefix("@")
        if (name.isNotBlank()) return "@$name"
        if (title.isNotBlank()) return title
        return chatId.toString()
    }

    private fun inviteHash(raw: String): String? {
        val match = Regex("""(?i)(?:https?://)?t\.me/(?:\+|joinchat/)([A-Za-z0-9_-]+)""").find(raw.trim())
            ?: return null
        return match.groupValues[1]
    }
}

object TelegramRef {
    fun mediaKey(chatId: Long, messageId: Long): String = "$chatId:$messageId"

    fun postId(chatId: Long, messageId: Long): String = "${chatId}_$messageId"

    fun parseMediaKey(raw: String): Pair<Long, Long>? {
        val parts = raw.split(':')
        if (parts.size != 2) return null
        val chat = parts[0].toLongOrNull() ?: return null
        val message = parts[1].toLongOrNull() ?: return null
        if (message <= 0L) return null
        return chat to message
    }
}

object TelegramTime {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun shanghai(epochSeconds: Long): String {
        if (epochSeconds <= 0L) return ""
        return Instant.ofEpochSecond(epochSeconds).atZone(zone).format(format)
    }
}

object TelegramFlood {
    fun seconds(code: Int, message: String): Int? {
        val text = message.trim()
        val flood = code == 429 || code == 420 ||
            text.contains("FLOOD_WAIT", ignoreCase = true) ||
            text.contains("retry after", ignoreCase = true)
        if (!flood) return null
        return Regex("""(\d+)""").findAll(text).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
    }

    /** One short wait is honored. A long wait stops the read instead of looping. */
    fun canWait(seconds: Int): Boolean = seconds in 1..20
}

enum class TelegramPhase {
    NeedCredentials,
    NeedPhone,
    NeedCode,
    NeedEmail,
    NeedEmailCode,
    NeedPassword,
    NeedOtherDevice,
    NeedRegistration,
    Ready,
    LoggingOut,
    Closed,
    Unsupported,
}

object TelegramAuth {
    fun phase(updateName: String): TelegramPhase? = when (updateName) {
        "authorizationStateWaitTdlibParameters" -> null
        "authorizationStateWaitPhoneNumber" -> TelegramPhase.NeedPhone
        "authorizationStateWaitCode" -> TelegramPhase.NeedCode
        "authorizationStateWaitEmailAddress" -> TelegramPhase.NeedEmail
        "authorizationStateWaitEmailCode" -> TelegramPhase.NeedEmailCode
        "authorizationStateWaitPassword" -> TelegramPhase.NeedPassword
        "authorizationStateWaitOtherDeviceConfirmation" -> TelegramPhase.NeedOtherDevice
        "authorizationStateWaitRegistration" -> TelegramPhase.NeedRegistration
        "authorizationStateReady" -> TelegramPhase.Ready
        "authorizationStateLoggingOut",
        "authorizationStateClosing",
        -> TelegramPhase.LoggingOut
        "authorizationStateClosed" -> TelegramPhase.Closed
        else -> null
    }

    fun prompt(phase: TelegramPhase): String = when (phase) {
        TelegramPhase.NeedCredentials -> "先填写你自己在 my.telegram.org 申请的 api_id 和 api_hash。"
        TelegramPhase.NeedPhone -> "输入带国际区号的手机号。验证码不一定是短信。"
        TelegramPhase.NeedCode -> "输入 Telegram 发来的验证码。"
        TelegramPhase.NeedEmail -> "Telegram 要求邮箱。这里不会替你跳过。"
        TelegramPhase.NeedEmailCode -> "输入邮箱验证码。"
        TelegramPhase.NeedPassword -> "这个账号开了两步验证。输入密码。"
        TelegramPhase.NeedOtherDevice -> "请在已经登录的设备上确认。"
        TelegramPhase.NeedRegistration -> "这个号码还没有 Telegram 账号。这里不会替你注册。"
        TelegramPhase.Ready -> "已登录。"
        TelegramPhase.LoggingOut -> "正在退出。"
        TelegramPhase.Closed -> "已退出。"
        TelegramPhase.Unsupported -> "Telegram 还要求这一步，这个版本先停在这里。"
    }
}

object TelegramHistory {
    fun nextFrom(previousFrom: Long, oldestId: Long, rawCount: Int): Long? {
        if (rawCount <= 0) return null
        if (oldestId == 0L || oldestId == previousFrom) return null
        return oldestId
    }

    fun accept(existing: List<TelegramVideoMessage>, page: List<TelegramVideoMessage>): Pair<List<TelegramVideoMessage>, Int> {
        val seen = existing.map { it.chatId to it.messageId }.toMutableSet()
        val kept = existing.toMutableList()
        var blocked = 0
        for (item in page) {
            if (item.protectedContent) {
                blocked++
                continue
            }
            if (item.messageId <= 0L) continue
            if (seen.add(item.chatId to item.messageId)) kept += item
        }
        return kept to blocked
    }
}

object TelegramPlayback {
    const val BUFFER_NOTE = "这一条会先完整缓存到本机再播放，不会下载整个频道。拖动要等这一条缓存完。"

    fun ready(path: String, complete: Boolean): Boolean = complete && localPlaybackUrl(path) != null

    fun localPlaybackUrl(path: String): String? {
        val file = path.trim()
        if (file.startsWith("/") || file.startsWith("file://")) return file
        return null
    }

    fun seekAfterBuffer(seekMs: Long): Long = seekMs.coerceAtLeast(0L)
}
