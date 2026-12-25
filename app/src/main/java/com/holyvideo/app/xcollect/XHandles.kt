package com.holyvideo.app.xcollect

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.strictMap
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URI
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Turns the 「从 X 生成」 field into one screen name.
 * A numeric string that fits a screen name stays a screen name.
 * The separate user-id field is the only place a numeric id is accepted.
 */
object XHandles {
    private val screenName = Regex("[A-Za-z0-9_]{1,15}")
    private val hosts = setOf(
        "x.com",
        "www.x.com",
        "mobile.x.com",
        "twitter.com",
        "www.twitter.com",
        "mobile.twitter.com",
    )
    private val reserved = setOf(
        "about",
        "accessibility",
        "account",
        "ads",
        "announcements",
        "api",
        "articles",
        "blog",
        "bookmarks",
        "brand",
        "branding",
        "business",
        "careers",
        "communities",
        "compose",
        "cookies",
        "creator",
        "creators",
        "display",
        "download",
        "embed",
        "explore",
        "favicon",
        "favicon.ico",
        "flow",
        "followers",
        "following",
        "forms",
        "graphql",
        "hashtag",
        "help",
        "home",
        "i",
        "intent",
        "jobs",
        "keyboard_shortcuts",
        "legal",
        "lists",
        "live",
        "login",
        "logout",
        "manifest",
        "media",
        "messages",
        "moments",
        "more",
        "notifications",
        "oauth",
        "oembed",
        "onboarding",
        "photo",
        "photos",
        "premium",
        "privacy",
        "professionals",
        "robots",
        "rules",
        "safety",
        "search",
        "serviceworker",
        "session",
        "settings",
        "share",
        "signin",
        "signout",
        "signup",
        "spaces",
        "start",
        "status",
        "subscribe",
        "subscriptions",
        "sw",
        "tools",
        "topics",
        "tos",
        "verified",
        "video",
        "videos",
        "welcome",
        "who_to_follow",
        "widget",
        "widgets",
    )

    fun normalize(raw: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("xHandles.normalize", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("xHandles.normalize") {
                    expectStringValue(it, "xHandles.normalize")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "xCollect") {
                throw XCollectException(result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return normalizeLegacy(raw)
    }

    internal fun normalizeLegacy(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) throw XCollectException("请填写用户名或主页链接。")
        if (!looksLikeLink(text)) return screenName(text)
        return profileName(text)
    }

    /** Blank is allowed. Anything else must be digits, including ids longer than a screen name. */
    fun userId(raw: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("xHandles.userId", buildJsonObject { put("raw", raw) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("xHandles.userId") {
                    expectStringValue(it, "xHandles.userId")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> if (result.kind == "xCollect") {
                throw XCollectException(result.message)
            }
            HostBusinessResult.Unavailable -> Unit
        }
        return userIdLegacy(raw)
    }

    internal fun userIdLegacy(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        if (text.any { !it.isDigit() }) throw XCollectException("用户 id 必须是数字。")
        return text
    }

    private fun screenName(raw: String): String {
        val handle = raw.removePrefix("@")
        if (handle.startsWith("@") || !handle.matches(screenName)) {
            throw XCollectException("用户名不符合 X 账号格式。")
        }
        return handle
    }

    private fun looksLikeLink(text: String): Boolean {
        val lower = text.lowercase()
        if ("://" in lower || lower.startsWith("www.")) return true
        return lower.startsWith("x.com/") ||
            lower.startsWith("twitter.com/") ||
            lower.startsWith("mobile.x.com/") ||
            lower.startsWith("mobile.twitter.com/")
    }

    private fun profileName(raw: String): String {
        val withScheme = if ("://" in raw) raw else "https://$raw"
        val uri = try {
            URI(withScheme)
        } catch (_: Exception) {
            throw XCollectException(NOT_PROFILE)
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") throw XCollectException(NOT_PROFILE)
        if (!uri.userInfo.isNullOrBlank()) throw XCollectException(NOT_PROFILE)
        val host = uri.host?.lowercase() ?: throw XCollectException(NOT_PROFILE)
        if (host !in hosts) throw XCollectException(NOT_PROFILE)
        if (uri.port != -1 && uri.port != 80 && uri.port != 443) throw XCollectException(NOT_PROFILE)
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) throw XCollectException("这不是博主主页。请带上用户名，例如 x.com/用户名。")
        if (segments.size != 1) {
            throw XCollectException("这是帖子或其它页面，不是博主主页。请填主页链接或用户名。")
        }
        val name = segments.single()
        if (name.lowercase() in reserved) throw XCollectException("这是 X 的功能页，不是博主主页。")
        if (!name.matches(screenName)) throw XCollectException("用户名不符合 X 账号格式。")
        return name
    }

    private const val NOT_PROFILE = "这不是 X 主页链接。可以填用户名、@用户名，或 x.com/用户名。"
}
