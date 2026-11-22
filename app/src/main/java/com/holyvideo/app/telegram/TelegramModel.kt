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

enum class TelegramSlot {
    Current,
    Next,
    Previous,
    Ahead,
}

data class TelegramFileSnapshot(
    val fileId: Int = 0,
    val path: String = "",
    val downloadOffset: Long = 0,
    val prefix: Long = 0,
    val expected: Long = 0,
    val complete: Boolean = false,
)

object TelegramPlayback {
    const val START_PREFIX = 256L * 1024L
    const val PLAY_AHEAD = 8L * 1024L * 1024L
    const val NEIGHBOR_READY = 1L * 1024L * 1024L
    const val NEIGHBOR_PREFIX = 8L * 1024L * 1024L
    const val PRIORITY_CURRENT = 32
    const val PRIORITY_YIELD = 12
    private const val SCHEME = "holyvideo-tg"

    fun streamUrl(fileId: Int): String = "$SCHEME://$fileId"

    fun fileIdOfStream(url: String): Int? {
        val text = url.trim()
        if (!text.startsWith("$SCHEME://")) return null
        return text.removePrefix("$SCHEME://").substringBefore('/').toIntOrNull()?.takeIf { it > 0 }
    }

    fun isStreamUrl(url: String): Boolean = fileIdOfStream(url) != null

    fun localPlaybackUrl(path: String): String? {
        val file = path.trim()
        if (file.startsWith("/") || file.startsWith("file://")) return file
        return null
    }

    /**
     * The current item keeps the download until it has a comfortable prefix.
     * Only then does the next item borrow priority, and only until that next
     * item can start. A short loan avoids stalling the video that is playing.
     */
    fun priority(slot: TelegramSlot, yielding: Boolean = false): Int = when (slot) {
        TelegramSlot.Current -> if (yielding) PRIORITY_YIELD else PRIORITY_CURRENT
        TelegramSlot.Next -> if (yielding) PRIORITY_CURRENT else 30
        TelegramSlot.Previous -> if (yielding) 29 else 27
        TelegramSlot.Ahead -> if (yielding) 28 else 26
    }

    const val GRID_SIDE_PRIORITY = 8

    /** Neighbors step aside while the media grid is open, so visible thumbnails can download. */
    fun slotPriority(slot: TelegramSlot, yielding: Boolean = false, gridOpen: Boolean = false): Int {
        if (gridOpen && slot != TelegramSlot.Current) return GRID_SIDE_PRIORITY
        return priority(slot, yielding)
    }

    /**
     * 0 lets TDLib keep downloading. Once the playing file is comfortable, the
     * grid caps it a little past the bytes already on disk so thumbnails can run.
     */
    fun gridHoldLimit(prefix: Long, expected: Long, holding: Boolean): Long {
        if (!holding) return 0L
        if (expected > 0L && prefix >= expected) return 0L
        if (prefix < PLAY_AHEAD) return 0L
        val cap = prefix + 2L * 1024L * 1024L
        if (expected in 1..cap) return 0L
        return cap
    }

    fun shouldYield(prefix: Long, expected: Long, nextReady: Boolean): Boolean {
        if (nextReady) return false
        if (expected in 1..prefix) return false
        val ahead = if (expected > 0L) minOf(PLAY_AHEAD, expected) else PLAY_AHEAD
        return prefix >= ahead
    }

    fun neighborWarmed(prefix: Long, expected: Long, complete: Boolean): Boolean {
        if (complete) return true
        val need = if (expected > 0L) minOf(NEIGHBOR_READY, expected) else NEIGHBOR_READY
        return prefix >= need
    }

    fun keepCurrentPlayback(
        sameClip: Boolean,
        playerStarted: Boolean,
        resolving: Boolean,
        restoreSeek: Boolean,
    ): Boolean {
        if (restoreSeek || !sameClip) return false
        return playerStarted || resolving
    }

    /** 0 means TDLib keeps downloading. Neighbors stop after a short prefix. */
    fun downloadLimit(slot: TelegramSlot, expected: Long): Long = when (slot) {
        TelegramSlot.Current -> 0L
        TelegramSlot.Next, TelegramSlot.Previous, TelegramSlot.Ahead -> neighborLimit(expected)
    }

    fun neighborLimit(expected: Long): Long {
        if (expected <= 0L) return NEIGHBOR_PREFIX
        return minOf(NEIGHBOR_PREFIX, expected)
    }

    fun startPrefix(expected: Long): Long {
        if (expected <= 0L) return START_PREFIX
        return minOf(START_PREFIX, expected)
    }

    fun canStart(snapshot: TelegramFileSnapshot, allowPartial: Boolean = true): Boolean {
        if (snapshot.path.isBlank() && !snapshot.complete) return false
        if (snapshot.complete && (snapshot.path.isNotBlank() || snapshot.fileId > 0)) return true
        if (!allowPartial) return false
        val fromCursor = if (snapshot.downloadOffset == 0L) snapshot.prefix else 0L
        val fromParts = if (snapshot.fileId > 0) TelegramFiles.localBytes(snapshot.fileId, 0L) else 0L
        val atZero = maxOf(fromCursor, fromParts)
        if (snapshot.expected > 0L && atZero >= snapshot.expected) return true
        return atZero >= startPrefix(snapshot.expected) && atZero > 0L
    }

    fun knownLength(snapshot: TelegramFileSnapshot): Long {
        if (snapshot.expected > 0L) return snapshot.expected
        if (snapshot.complete) return snapshot.downloadOffset + snapshot.prefix
        return -1L
    }

    fun readableBytes(snapshot: TelegramFileSnapshot, position: Long): Long {
        if (position < snapshot.downloadOffset) return 0L
        val end = when {
            snapshot.complete -> snapshot.downloadOffset + snapshot.prefix
            snapshot.expected > 0L && snapshot.prefix >= snapshot.expected -> knownLength(snapshot)
            else -> snapshot.downloadOffset + snapshot.prefix
        }
        return (end - position).coerceAtLeast(0L)
    }

    fun isExhausted(snapshot: TelegramFileSnapshot, position: Long): Boolean {
        if (snapshot.prefix <= 0L) return false
        val realEnd = snapshot.downloadOffset + snapshot.prefix
        if (snapshot.complete && position >= realEnd) return true
        if (snapshot.expected > 0L && snapshot.prefix >= snapshot.expected && position >= snapshot.expected) return true
        return false
    }

    fun bufferLabel(prefix: Long, expected: Long, strict: Boolean): String {
        val pct = if (expected > 0L) (prefix * 100 / expected).toInt().coerceIn(0, 99) else null
        val head = if (strict) "正在缓冲完再播" else "正在缓冲"
        return if (pct == null) head else "$head $pct%"
    }

    fun neighborIndexes(count: Int, current: Int): List<Int> {
        if (count <= 0 || current !in 0 until count) return emptyList()
        return listOf(current - 1, current + 1, current + 2).filter { it in 0 until count }
    }

    /** Visible playlist rows plus a small margin. Never the whole catalog. */
    fun previewRows(count: Int, firstVisible: Int, lastVisible: Int, extra: Int = 4): List<Int> {
        if (count <= 0 || extra < 0) return emptyList()
        val first = firstVisible.coerceIn(0, count - 1)
        val last = lastVisible.coerceIn(first, count - 1)
        val start = (first - extra).coerceAtLeast(0)
        val end = (last + extra).coerceAtMost(count - 1)
        return (start..end).toList()
    }

    fun previewSource(catalogUrl: String, cachedPath: String?): String? {
        if (catalogUrl.startsWith("http://") || catalogUrl.startsWith("https://")) return catalogUrl
        return cachedPath?.takeIf { it.isNotBlank() }
    }

    fun seekAfterBuffer(seekMs: Long): Long = seekMs.coerceAtLeast(0L)
}
