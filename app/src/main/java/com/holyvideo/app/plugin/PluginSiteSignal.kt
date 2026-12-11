package com.holyvideo.app.plugin

/**
 * Plugin script errors that ask the host for site Cookie or an interactive check.
 * Independent of HGhubX; same public prefixes so shared plugins can signal either host.
 */
internal enum class PluginSiteSignalKind {
    CookieRequired,
    SiteVerify,
}

internal data class PluginSiteSignal(
    val kind: PluginSiteSignalKind,
    val reason: String,
    val raw: String,
) {
    val userMessage: String
        get() = reason.ifBlank {
            when (kind) {
                PluginSiteSignalKind.CookieRequired -> "这个源需要站点 Cookie。"
                PluginSiteSignalKind.SiteVerify -> "这个源需要先完成站点验证。"
            }
        }
}

internal object PluginSiteSignals {
    const val COOKIE_PREFIX = "SRC_COOKIE_REQUIRED:"
    const val VERIFY_PREFIX = "SRC_SITE_VERIFY:"

    fun parse(message: String?): PluginSiteSignal? {
        val text = message?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (text.isEmpty()) return null
        val bare = text.removePrefix("脚本：").trim()
        return when {
            bare.startsWith(COOKIE_PREFIX, ignoreCase = true) ->
                PluginSiteSignal(
                    PluginSiteSignalKind.CookieRequired,
                    bare.substring(COOKIE_PREFIX.length).trim().trimStart(':').trim(),
                    bare,
                )
            bare.startsWith(VERIFY_PREFIX, ignoreCase = true) ->
                PluginSiteSignal(
                    PluginSiteSignalKind.SiteVerify,
                    bare.substring(VERIFY_PREFIX.length).trim().trimStart(':').trim(),
                    bare,
                )
            else -> null
        }
    }

    fun stripForDisplay(message: String): String {
        val signal = parse(message) ?: return message
        return signal.userMessage
    }

    private val embeddedPrefix = Regex(
        "(?:" + Regex.escape(COOKIE_PREFIX) + "|" + Regex.escape(VERIFY_PREFIX) + ")\\s*",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Text for the screen only. Drops the internal SRC_SITE_VERIFY: / SRC_COOKIE_REQUIRED:
     * markers wherever they sit (for example after "失败："). Stored error strings keep the
     * marker so the "去验证" check is unchanged.
     */
    fun displayText(message: String): String {
        val shown = stripForDisplay(message)
        if (!embeddedPrefix.containsMatchIn(shown)) return shown
        return embeddedPrefix.replace(shown, "").trim()
    }
}
