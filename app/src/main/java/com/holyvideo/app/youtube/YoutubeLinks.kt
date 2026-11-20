package com.holyvideo.app.youtube

data class YoutubeTarget(
    val kind: Kind,
    val id: String,
    val url: String,
) {
    enum class Kind { Video, Playlist, Channel, Live }
}

object YoutubeLinks {
    private val videoId = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val hosts = setOf(
        "youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtube-nocookie.com",
        "youtu.be",
    )

    fun normalizeInput(raw: String): String {
        val text = raw.trim()
        if (text.startsWith("//")) {
            val rest = text.removePrefix("//")
            if (looksLikeYoutubeHost(rest)) return "https://$rest"
            return text
        }
        if (text.startsWith("/")) {
            val rest = text.trimStart('/')
            if (looksLikeYoutubeHost(rest)) return "https://$rest"
        }
        return text
    }

    fun verificationPage(raw: String): String = parse(raw)?.url.orEmpty()

    fun parse(raw: String): YoutubeTarget? {
        val text = normalizeInput(raw)
        if (text.isBlank()) return null
        val withScheme = if (text.startsWith("http://") || text.startsWith("https://")) text else "https://$text"
        val uri = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
        if (host !in hosts && host != "youtu.be") return null
        val path = uri.path.orEmpty()
        val query = query(uri.rawQuery)
        if (path.startsWith("/live/") || path.startsWith("/embed/live")) {
            val id = path.substringAfter("/live/").substringBefore("/").substringBefore("?")
            if (id.matches(videoId)) return YoutubeTarget(YoutubeTarget.Kind.Live, id, withScheme)
        }
        if (host == "youtu.be") {
            val id = path.trim('/').substringBefore("/")
            if (!id.matches(videoId)) return null
            return YoutubeTarget(YoutubeTarget.Kind.Video, id, watchUrl(id))
        }
        query["list"]?.takeIf { it.isNotBlank() && query["v"].isNullOrBlank() && !path.startsWith("/shorts/") }?.let { list ->
            return YoutubeTarget(YoutubeTarget.Kind.Playlist, list, "https://www.youtube.com/playlist?list=$list")
        }
        val shorts = path.substringAfter("/shorts/", "").substringBefore("/").substringBefore("?")
        if (path.contains("/shorts/") && shorts.matches(videoId)) {
            return YoutubeTarget(YoutubeTarget.Kind.Video, shorts, watchUrl(shorts))
        }
        query["v"]?.takeIf { it.matches(videoId) }?.let { id ->
            return YoutubeTarget(YoutubeTarget.Kind.Video, id, watchUrl(id))
        }
        val embed = path.substringAfter("/embed/", "").substringBefore("/").substringBefore("?")
        if (path.contains("/embed/") && embed.matches(videoId)) {
            return YoutubeTarget(YoutubeTarget.Kind.Video, embed, watchUrl(embed))
        }
        if (path.startsWith("/playlist")) {
            val list = query["list"].orEmpty()
            if (list.isBlank()) return null
            return YoutubeTarget(YoutubeTarget.Kind.Playlist, list, "https://www.youtube.com/playlist?list=$list")
        }
        if (path.startsWith("/channel/") || path.startsWith("/c/") || path.startsWith("/user/") || path.startsWith("/@")) {
            val id = path.trim('/').substringAfterLast("/")
            if (id.isBlank()) return null
            return YoutubeTarget(YoutubeTarget.Kind.Channel, id, "https://www.youtube.com$path")
        }
        return null
    }

    fun videoIdOf(raw: String): String? = parse(raw)?.takeIf { it.kind == YoutubeTarget.Kind.Video }?.id

    fun isYoutubePage(raw: String): Boolean = parse(raw) != null

    fun watchUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

    fun canonicalWatch(raw: String): String? = videoIdOf(raw)?.let(::watchUrl)

    private fun looksLikeYoutubeHost(value: String): Boolean {
        val host = value.substringBefore('/').substringBefore('?').lowercase().removePrefix("www.")
        return host == "youtu.be" || host.endsWith(".youtu.be") ||
            host == "youtube.com" || host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com")
    }

    private fun query(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split("&").mapNotNull { piece ->
            val key = piece.substringBefore("=")
            if (key.isBlank()) return@mapNotNull null
            key to java.net.URLDecoder.decode(piece.substringAfter("=", ""), Charsets.UTF_8.name())
        }.toMap()
    }
}
