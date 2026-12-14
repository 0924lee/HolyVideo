package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsUrls
import java.util.concurrent.ConcurrentHashMap

/**
 * Hosts whose media belongs to a plugin source and therefore connects directly
 * (no system / Wi-Fi / JVM proxy), matching how HGhubX's Android build sends all
 * plugin traffic. Filled from the plugin's declared network origins and media
 * origins plus the hosts in each resolved play result, when playback is resolved.
 *
 * Only media call sites consult this (via CmsProxy.forMedia); subscription and
 * CMS API traffic never does, so their proxy behaviour is unchanged.
 */
object PluginDirectRoutes {
    private const val MAX_PATTERNS = 512
    private val exact = ConcurrentHashMap.newKeySet<String>()
    private val suffixes = ConcurrentHashMap.newKeySet<String>()

    /** Accepts origins (with a leading wildcard label too), full URLs or bare hosts. */
    fun remember(values: Collection<String>) {
        for (value in values) {
            val pattern = patternOf(value) ?: continue
            if (exact.size + suffixes.size >= MAX_PATTERNS) return
            if (pattern.startsWith("*.")) suffixes += pattern.removePrefix("*.") else exact += pattern
        }
    }

    fun covers(url: String): Boolean {
        if (exact.isEmpty() && suffixes.isEmpty()) return false
        val host = hostOf(url) ?: return false
        if (host in exact) return true
        return suffixes.any { suffix -> host == suffix || host.endsWith(".$suffix") }
    }

    fun clear() {
        exact.clear()
        suffixes.clear()
    }

    internal fun patternOf(value: String): String? {
        val text = value.trim()
        if (text.isEmpty()) return null
        val withoutScheme = text.substringAfter("://", text)
        val hostPart = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').lowercase()
        val host = if (hostPart.startsWith("[")) hostPart.substringBefore(']') + "]" else hostPart.substringBefore(':')
        if (host.isBlank()) return null
        if (host.startsWith("*.")) {
            val suffix = host.removePrefix("*.")
            // A wildcard over a bare TLD would make everything direct; refuse it.
            if (!suffix.contains('.')) return null
            return "*.$suffix"
        }
        if (host.contains('*')) return null
        return host
    }

    private fun hostOf(url: String): String? {
        val host = CmsUrls.host(url).trim().lowercase().removePrefix("[").removeSuffix("]")
        return host.ifBlank { null }
    }
}
