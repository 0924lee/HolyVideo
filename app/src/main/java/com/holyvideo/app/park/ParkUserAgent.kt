package com.holyvideo.app.park

import android.content.Context
import android.webkit.WebSettings

/**
 * One user agent for the Park stack. Cloudflare ties a clearance cookie to the
 * client that obtained it, so the runtime page, the browser page and later
 * native requests have to present the same string. The system WebView default
 * is that client. The "; wv)" token marks an embedded view and is removed.
 */
object ParkUserAgent {
    @Volatile
    private var value: String = ""

    fun install(context: Context): String {
        val cached = value
        if (cached.isNotBlank()) return cached
        val raw = runCatching { WebSettings.getDefaultUserAgent(context.applicationContext) }.getOrDefault("")
        return remember(raw)
    }

    fun remember(raw: String): String {
        val cleaned = raw.replace("; wv)", ")").trim()
        if (cleaned.isNotBlank()) value = cleaned
        return value
    }

    fun current(): String = value
}
