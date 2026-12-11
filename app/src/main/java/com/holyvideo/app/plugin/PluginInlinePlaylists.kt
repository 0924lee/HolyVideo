package com.holyvideo.app.plugin

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory host for plugin-supplied HLS playlists.
 * Never written to disk or logs. Cleared when the source is dropped.
 */
object PluginInlinePlaylists {
    const val PATH_MARK = "/__holyvideo_inline__/"
    const val MAX_MAIN_BYTES = 1 * 1024 * 1024
    const val MAX_CHILD_BYTES = 512 * 1024
    const val MAX_CHILDREN = 16
    const val MAX_TOTAL_BYTES = 2 * 1024 * 1024

    data class Entry(val sourceId: String, val body: ByteArray, val contentType: String = "application/vnd.apple.mpegurl")

    private val entries = ConcurrentHashMap<String, Entry>()

    fun get(url: String): Entry? = entries[url]

    fun dropSource(sourceId: String) {
        if (sourceId.isBlank()) return
        entries.entries.removeIf { it.value.sourceId == sourceId }
    }

    fun clear() {
        entries.clear()
    }

    fun isInlineUrl(url: String): Boolean = url.contains(PATH_MARK)

    /**
     * Register [playlist] (and optional [children]) under a synthetic HTTPS URL on [baseUrl]'s origin.
     * Relative URIs inside the playlist are resolved against [baseUrl].
     * Child keys referenced as whole lines or URI="key" are rewritten to child synthetic URLs.
     */
    fun register(
        sourceId: String,
        playlist: String,
        baseUrl: String,
        children: Map<String, String> = emptyMap(),
    ): String {
        val origin = PluginCookieJar.originOf(baseUrl)?.takeIf { it.startsWith("https://") }
            ?: throw PluginInputException("内联播放列表需要 HTTPS 基址。")
        val main = playlist.trim()
        if (!main.startsWith("#EXTM3U")) throw PluginInputException("内联播放列表必须以 #EXTM3U 开头。")
        val mainBytes = main.toByteArray(Charsets.UTF_8)
        if (mainBytes.size > MAX_MAIN_BYTES) throw PluginInputException("内联播放列表太大。")
        if (children.size > MAX_CHILDREN) throw PluginInputException("内联子清单太多。")
        var total = mainBytes.size
        val childUrls = linkedMapOf<String, String>()
        val scope = UUID.randomUUID().toString().replace("-", "").take(16)
        children.forEach { (key, value) ->
            val cleanKey = key.trim()
            if (!cleanKey.matches(Regex("^[A-Za-z0-9._-]{1,64}$"))) {
                throw PluginInputException("内联子清单键无效。")
            }
            val body = value.trim()
            if (!body.startsWith("#EXTM3U")) throw PluginInputException("内联子清单必须以 #EXTM3U 开头。")
            val bytes = body.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_CHILD_BYTES) throw PluginInputException("内联子清单太大。")
            total += bytes.size
            if (total > MAX_TOTAL_BYTES) throw PluginInputException("内联播放列表合计太大。")
            val childUrl = origin + PATH_MARK + scope + "/" + cleanKey + ".m3u8"
            childUrls[cleanKey] = childUrl
            entries[childUrl] = Entry(sourceId, rewrite(body, baseUrl, emptyMap()).toByteArray(Charsets.UTF_8))
        }
        val rewritten = rewrite(main, baseUrl, childUrls)
        val url = origin + PATH_MARK + scope + "/index.m3u8"
        entries[url] = Entry(sourceId, rewritten.toByteArray(Charsets.UTF_8))
        return url
    }

    private fun rewrite(playlist: String, baseUrl: String, childUrls: Map<String, String>): String {
        val lines = playlist.replace("\uFEFF", "").split('\n', '\r')
        val out = ArrayList<String>(lines.size)
        for (raw in lines) {
            val line = raw.trimEnd()
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                out += line
                continue
            }
            if (childUrls.isNotEmpty() && childUrls.containsKey(trimmed)) {
                out += childUrls.getValue(trimmed)
                continue
            }
            if (trimmed.startsWith("#") && trimmed.contains("URI=\"")) {
                var next = line
                childUrls.forEach { (key, url) ->
                    next = next.replace("URI=\"$key\"", "URI=\"$url\"")
                }
                // Also absolute-ify URI="relative" when not a child key.
                val uriMatch = Regex("URI=\"([^\"]+)\"").find(next)
                if (uriMatch != null) {
                    val target = uriMatch.groupValues[1]
                    if (!childUrls.containsValue(target) && !target.startsWith("https://") && !target.startsWith("http://") && !target.startsWith("data:")) {
                        val abs = resolve(baseUrl, target)
                        if (abs != null) next = next.replace("URI=\"$target\"", "URI=\"$abs\"")
                    }
                }
                out += next
                continue
            }
            if (!trimmed.startsWith("#")) {
                if (trimmed.startsWith("https://") || trimmed.startsWith("http://") || trimmed.startsWith("data:")) {
                    out += trimmed
                } else {
                    out += resolve(baseUrl, trimmed) ?: trimmed
                }
                continue
            }
            out += line
        }
        return out.joinToString("\n")
    }

    private fun resolve(baseUrl: String, relative: String): String? {
        return try {
            val base = java.net.URI(baseUrl)
            base.resolve(relative).toString()
        } catch (_: Exception) {
            null
        }
    }
}
