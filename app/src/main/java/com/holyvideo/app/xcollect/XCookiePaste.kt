package com.holyvideo.app.xcollect

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toLoginChoice
import com.holyvideo.app.business.toParsedLogin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URLDecoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import com.holyvideo.app.business.HostBusinessCaller

internal data class ParsedLogin(
    val session: XSession,
    val expiresAtMillis: Long?,
)

internal data class LoginChoice(
    val session: XSession,
    val save: Boolean,
    val expiresAtMillis: Long?,
)

/**
 * Pulls auth_token and ct0 out of a pasted cookie string.
 * Other cookies are ignored. A missing Expires field is not turned into a date.
 */
internal object XCookiePaste {
    private val json = Json { ignoreUnknownKeys = true }
    private val kept = setOf("auth_token", "ct0")

    fun parse(text: String, now: Instant, caller: HostBusinessCaller = HostBusinessNative): ParsedLogin {
        when (val result = caller.call("xCookie.parse", buildJsonObject {
            put("text", text)
            put("nowEpochMs", now.toEpochMilli())
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("xCookie.parse") { toParsedLogin(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "xCollect") {
                throw XCollectException(result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return parseLegacy(text, now)
    }

    internal fun parseLegacy(text: String, now: Instant): ParsedLogin {
        val stripped = text.trim().removePrefix("Cookie:").removePrefix("cookie:").trim()
        if (stripped.isEmpty()) {
            throw XCollectException("请贴上 cookie。应用不会读取浏览器。")
        }
        val pieces = if (stripped.startsWith("{") || stripped.startsWith("[")) {
            parseJson(stripped)
        } else {
            parseLines(stripped)
        }
        val token = pieces["auth_token"]
        val csrf = pieces["ct0"]
        val missing = listOfNotNull(
            if (token == null || token.value.isBlank()) "auth_token" else null,
            if (csrf == null || csrf.value.isBlank()) "ct0" else null,
        )
        if (missing.isNotEmpty()) {
            throw XCollectException("cookie 里缺少 ${missing.joinToString(" 和 ")}。请贴完整的登录 cookie。")
        }
        val expires = listOfNotNull(token?.expiresAtMillis, csrf?.expiresAtMillis).minOrNull()
        if (expires != null && now.toEpochMilli() >= expires) {
            throw XCollectException("这段 cookie 里的登录已经过期。请再贴一次新的。")
        }
        val session = XSession(token!!.value, csrf!!.value)
        session.validate()
        return ParsedLogin(session, expires)
    }

    fun choose(
        paste: String,
        authToken: String,
        ct0: String,
        saved: XSession?,
        remember: Boolean,
        now: Instant, caller: HostBusinessCaller = HostBusinessNative
    ): LoginChoice {
        when (val result = caller.call("xCookie.choose", buildJsonObject {
            put("paste", paste)
            put("authToken", authToken)
            put("ct0", ct0)
            put("savedAuthToken", if (saved != null) JsonPrimitive(saved.authToken) else JsonNull)
            put("savedCt0", if (saved != null) JsonPrimitive(saved.ct0) else JsonNull)
            put("remember", remember)
            put("nowEpochMs", now.toEpochMilli())
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("xCookie.choose") { toLoginChoice(it) }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "xCollect") {
                throw XCollectException(result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return chooseLegacy(paste, authToken, ct0, saved, remember, now)
    }

    internal fun chooseLegacy(
        paste: String,
        authToken: String,
        ct0: String,
        saved: XSession?,
        remember: Boolean,
        now: Instant,
    ): LoginChoice {
        val blob = paste.trim().ifEmpty {
            val tokenField = authToken.trim()
            val csrfField = ct0.trim()
            when {
                looksLikeBlob(tokenField) -> tokenField
                looksLikeBlob(csrfField) -> csrfField
                else -> ""
            }
        }
        if (blob.isNotEmpty()) {
            val parsed = parseLegacy(blob, now)
            return LoginChoice(parsed.session, remember, parsed.expiresAtMillis)
        }
        val token = authToken.trim()
        val csrf = ct0.trim()
        if (token.isEmpty() && csrf.isEmpty()) {
            val session = saved ?: throw XCollectException("需要登录 cookie。留空会使用已保存的登录状态；现在还没有。应用不会读取浏览器。")
            return LoginChoice(session, save = false, expiresAtMillis = null)
        }
        if (token.isEmpty() || csrf.isEmpty()) {
            throw XCollectException("cookie 里需要同时有 auth_token 和 ct0。可以贴整段，也可以两个都填。")
        }
        val session = XSession(token, csrf)
        session.validate()
        return LoginChoice(session, remember, null)
    }

    private fun looksLikeBlob(text: String): Boolean {
        if (text.isEmpty()) return false
        return text.startsWith("{") || text.startsWith("[") || text.contains(";") || text.contains("\t") ||
            text.contains("auth_token") || text.contains("ct0=")
    }

    private fun parseLines(text: String): Map<String, Piece> {
        val found = linkedMapOf<String, Piece>()
        for (raw in text.split('\n', '\r')) {
            var line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#HttpOnly_")) {
                line = line.removePrefix("#HttpOnly_")
            } else if (line.startsWith("#")) {
                continue
            }
            if (line.contains('\t')) {
                val parts = line.split('\t')
                if (parts.size >= 7 && parts[5].isNotBlank() && parts[5] in kept) {
                    val expiry = parts[4].toLongOrNull()?.takeIf { it > 0L }?.times(1000L)
                    found[parts[5]] = Piece(decode(parts[6]), expiry)
                }
                continue
            }
            for (piece in line.split(';')) {
                val trimmed = piece.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val name = trimmed.substring(0, eq).trim()
                if (name !in kept) continue
                found[name] = Piece(decode(unquote(trimmed.substring(eq + 1))), null)
            }
        }
        return found
    }

    private fun parseJson(text: String): Map<String, Piece> {
        val element = try {
            json.parseToJsonElement(text)
        } catch (_: Exception) {
            throw XCollectException("cookie JSON 无法解析。")
        }
        val found = linkedMapOf<String, Piece>()
        collect(element, found)
        return found
    }

    private fun collect(element: kotlinx.serialization.json.JsonElement, found: MutableMap<String, Piece>) {
        when (element) {
            is JsonArray -> element.forEach { collect(it, found) }
            is JsonObject -> {
                val name = element.str("name").ifBlank { element.str("Name") }
                if (name.isNotBlank()) {
                    if (name in kept) {
                        val raw = element["value"] ?: element["Value"]
                        found[name] = Piece(decode(primitiveText(raw)), expiryMillis(element))
                    }
                    return
                }
                val nested = element["cookies"] ?: element["Cookies"]
                if (nested is JsonArray) {
                    collect(nested, found)
                    return
                }
                element.forEach { (key, value) ->
                    if (key in kept && value is JsonPrimitive && value.booleanOrNull == null) {
                        found[key] = Piece(decode(value.content), null)
                    }
                }
            }
            else -> Unit
        }
    }

    private fun expiryMillis(obj: JsonObject): Long? {
        for (key in listOf("expirationDate", "expires", "expiry", "expiration")) {
            val value = obj[key] ?: continue
            val millis = when (value) {
                is JsonPrimitive -> expiryPrimitive(value)
                else -> null
            }
            if (millis != null) return millis
        }
        return null
    }

    private fun expiryPrimitive(value: JsonPrimitive): Long? {
        if (value.booleanOrNull != null) return null
        val number = value.longOrNull ?: value.doubleOrNull?.toLong()
        if (number != null) {
            if (number <= 0L) return null
            return if (number < 10_000_000_000L) number * 1000L else number
        }
        val text = value.contentOrNull?.trim().orEmpty()
        if (text.isEmpty()) return null
        return try {
            Instant.parse(text).toEpochMilli()
        } catch (_: DateTimeParseException) {
            try {
                OffsetDateTime.parse(text).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    private fun primitiveText(element: kotlinx.serialization.json.JsonElement?): String {
        val primitive = element as? JsonPrimitive ?: return ""
        if (primitive.booleanOrNull != null) return ""
        return primitive.content
    }

    private fun unquote(value: String): String {
        val trimmed = value.trim()
        if (trimmed.length >= 2 && trimmed.first() == trimmed.last() && (trimmed.first() == '"' || trimmed.first() == '\'')) {
            return trimmed.substring(1, trimmed.length - 1)
        }
        return trimmed
    }

    private fun decode(value: String): String {
        val trimmed = value.trim()
        if (!trimmed.contains('%')) return trimmed
        return try {
            URLDecoder.decode(trimmed.replace("+", "%2B"), Charsets.UTF_8.name()).trim()
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun JsonObject.str(key: String): String = primitiveText(this[key]).trim()

    private data class Piece(
        val value: String,
        val expiresAtMillis: Long?,
    )
}

internal fun Long?.loginStillValid(now: Instant): Boolean {
    val expires = this ?: return true
    if (expires <= 0L) return true
    return now.toEpochMilli() < expires
}
