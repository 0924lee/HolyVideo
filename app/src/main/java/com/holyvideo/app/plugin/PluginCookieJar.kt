package com.holyvideo.app.plugin

import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Cookie jar for one plugin source.
 * Process memory plus optional durable store for business origins only.
 */
class PluginCookieJar(
    private val sourceId: String = "",
    private val store: PluginCookieStore? = null,
) {
    private val byHost = ConcurrentHashMap<String, LinkedHashMap<String, String>>()

    init {
        store?.load(sourceId)?.forEach { (host, cookies) ->
            if (host.isBlank() || cookies.isEmpty()) return@forEach
            byHost[host] = LinkedHashMap(cookies)
        }
    }

    fun clear() {
        byHost.clear()
        if (sourceId.isNotBlank()) store?.clear(sourceId)
    }

    fun exportByHost(): Map<String, Map<String, String>> =
        synchronized(this) { byHost.mapValues { (_, row) -> row.toMap() } }

    /** Redacted names only — never values — for UI. */
    fun redactedSummary(): String {
        val rows = synchronized(this) {
            byHost.entries.flatMap { (host, cookies) ->
                cookies.keys.map { name -> "$host · $name" }
            }
        }
        if (rows.isEmpty()) return "还没有保存的站点 Cookie"
        val shown = rows.take(6).joinToString("；")
        val more = if (rows.size > 6) " 等 ${rows.size} 条" else "，共 ${rows.size} 条"
        return shown + more
    }

    fun replaceHost(host: String, cookies: Map<String, String>) {
        val key = host.trim().lowercase(Locale.US)
        if (key.isBlank()) return
        synchronized(this) {
            if (cookies.isEmpty()) {
                byHost.remove(key)
            } else {
                val row = linkedMapOf<String, String>()
                cookies.forEach { (name, value) ->
                    val clean = name.trim()
                    if (clean.isEmpty() || clean.length > NAME_LIMIT) return@forEach
                    if (value.isEmpty() || value.length > VALUE_LIMIT) return@forEach
                    if (row.size >= MAX_COOKIES && clean !in row) return@forEach
                    row[clean] = value
                }
                if (row.isEmpty()) byHost.remove(key) else byHost[key] = row
            }
        }
        persist()
    }

    /** Merge named cookies onto [host]; empty values clear. Explicit always wins. */
    fun putAll(host: String, cookies: Map<String, String?>) {
        val key = host.trim().lowercase(Locale.US)
        if (key.isBlank()) return
        synchronized(this) {
            val row = byHost.getOrPut(key) { linkedMapOf() }
            cookies.forEach { (name, value) ->
                val clean = name.trim()
                if (clean.isEmpty() || clean.length > NAME_LIMIT) return@forEach
                if (value == null || value.isEmpty()) {
                    row.remove(clean)
                } else if (value.length <= VALUE_LIMIT) {
                    if (row.size < MAX_COOKIES || row.containsKey(clean)) row[clean] = value
                }
            }
            if (row.isEmpty()) byHost.remove(key)
        }
        persist()
    }

    fun mergeForRequest(host: String, explicit: Map<String, String?>): Map<String, String> {
        val key = host.lowercase(Locale.US)
        val merged = linkedMapOf<String, String>()
        synchronized(this) {
            byHost[key]?.let { merged.putAll(it) }
        }
        explicit.forEach { (name, value) ->
            val clean = name.trim()
            if (clean.isEmpty() || clean.length > NAME_LIMIT) return@forEach
            if (value == null || value.isEmpty()) {
                merged.remove(clean)
            } else if (value.length <= VALUE_LIMIT) {
                merged[clean] = value
            }
        }
        return merged
    }

    fun remember(url: String, setCookieLines: List<String>, allowed: Boolean) {
        if (!allowed) return
        val host = hostOf(url) ?: return
        if (setCookieLines.isEmpty()) return
        synchronized(this) {
            val row = byHost.getOrPut(host) { linkedMapOf() }
            setCookieLines.forEach { line ->
                val parsed = parseSetCookie(line) ?: return@forEach
                if (parsed.second == null || parsed.second!!.isEmpty() || parsed.maxAgeZero) {
                    row.remove(parsed.first)
                } else if (row.size < MAX_COOKIES || row.containsKey(parsed.first)) {
                    row[parsed.first] = parsed.second!!
                }
            }
            if (row.isEmpty()) byHost.remove(host)
        }
        persist()
    }

    fun snapshot(url: String, allowed: Boolean): Pair<Map<String, String>, String> {
        if (!allowed) return emptyMap<String, String>() to ""
        val host = hostOf(url) ?: return emptyMap<String, String>() to ""
        val copy = synchronized(this) { byHost[host]?.toMap().orEmpty() }
        return copy to headerOf(copy)
    }

    fun headerOf(cookies: Map<String, String>): String {
        if (cookies.isEmpty()) return ""
        val built = StringBuilder()
        cookies.forEach { (name, value) ->
            if (built.isNotEmpty()) built.append("; ")
            built.append(name).append('=').append(value)
            if (built.length > HEADER_LIMIT) return built.substring(0, HEADER_LIMIT)
        }
        return built.toString()
    }

    private fun persist() {
        if (sourceId.isBlank() || store == null) return
        store.save(sourceId, exportByHost())
    }

    companion object {
        const val MAX_COOKIES = 32
        const val NAME_LIMIT = 128
        const val VALUE_LIMIT = 4 * 1024
        const val HEADER_LIMIT = 8 * 1024

        fun hostOf(url: String): String? =
            runCatching { URI(url).host }.getOrNull()?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }

        fun originOf(url: String): String? {
            return runCatching {
                val uri = URI(url)
                val host = uri.host?.trim().orEmpty()
                if (host.isBlank()) return null
                val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
                if (scheme != "https" && scheme != "http") return null
                val port = uri.port
                if (port > 0 && port != defaultPort(scheme)) "$scheme://$host:$port" else "$scheme://$host"
            }.getOrNull()
        }

        fun sameOrigin(left: String, right: String): Boolean {
            val a = originOf(left) ?: return false
            val b = originOf(right) ?: return false
            return a.equals(b, ignoreCase = true)
        }

        /**
         * Cloudflare challenge scratch cookies. Keep cf_clearance and ordinary session cookies.
         */
        fun isEphemeralChallengeCookie(name: String): Boolean {
            val n = name.trim().lowercase(Locale.US)
            return n.startsWith("cf_chl_") || n.startsWith("__cf_chl")
        }

        fun parseExplicit(raw: Any?): Map<String, String?> {
            val out = linkedMapOf<String, String?>()
            when (raw) {
                is Map<*, *> -> raw.forEach { (key, value) ->
                    val name = key?.toString()?.trim().orEmpty()
                    if (name.isEmpty() || name.length > NAME_LIMIT) return@forEach
                    val text = value?.toString()
                    out[name] = text
                }
                is String -> {
                    raw.split(';').forEach { part ->
                        val piece = part.trim()
                        if (piece.isEmpty()) return@forEach
                        val eq = piece.indexOf('=')
                        if (eq <= 0) return@forEach
                        val name = piece.substring(0, eq).trim()
                        val value = piece.substring(eq + 1).trim()
                        if (name.isNotEmpty() && name.length <= NAME_LIMIT) out[name] = value
                    }
                }
            }
            return out
        }

        private fun defaultPort(scheme: String) = if (scheme == "https") 443 else 80

        private data class Parsed(val first: String, val second: String?, val maxAgeZero: Boolean)

        private fun parseSetCookie(line: String): Parsed? {
            val first = line.substringBefore(';').trim()
            if (first.isEmpty()) return null
            val eq = first.indexOf('=')
            if (eq <= 0) return null
            val name = first.substring(0, eq).trim()
            val value = first.substring(eq + 1).trim()
            if (name.isEmpty() || name.length > NAME_LIMIT) return null
            if (value.length > VALUE_LIMIT) return null
            var maxAgeZero = false
            line.split(';').drop(1).forEach { attr ->
                val piece = attr.trim()
                val lower = piece.lowercase(Locale.US)
                when {
                    lower.startsWith("max-age=") -> {
                        val n = piece.substringAfter('=').trim().toLongOrNull() ?: return@forEach
                        if (n <= 0L) maxAgeZero = true
                    }
                    lower.startsWith("expires=") -> Unit
                }
            }
            return Parsed(name, value, maxAgeZero || value.isEmpty())
        }
    }
}

/** Shared jars keyed by plugin catalog / source id. */
object PluginCookieJars {
    private val jars = ConcurrentHashMap<String, PluginCookieJar>()
    @Volatile private var store: PluginCookieStore? = null

    fun install(store: PluginCookieStore) {
        this.store = store
    }

    fun of(sourceId: String): PluginCookieJar =
        jars.computeIfAbsent(sourceId) { PluginCookieJar(sourceId, store) }

    fun drop(sourceId: String) {
        jars.remove(sourceId)?.clear()
        store?.clear(sourceId)
    }

    fun forgetMemory(sourceId: String) {
        jars.remove(sourceId)
    }
}
