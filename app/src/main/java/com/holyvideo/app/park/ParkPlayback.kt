package com.holyvideo.app.park

import com.holyvideo.app.cms.CmsEpisode
import com.holyvideo.app.cms.CmsLine
import com.holyvideo.app.cms.PlayUrlParser
import java.util.concurrent.ConcurrentHashMap

/**
 * Park videos become the existing CMS lines. Extra site headers ride along
 * with the request the player already sends, including the browser fallback.
 */
object ParkPlayback {
    private val extra = ConcurrentHashMap<String, Map<String, String>>()

    fun lines(videos: List<ParkVideo>): List<CmsLine> {
        return videos.mapIndexed { index, video ->
            val name = video.label.ifBlank { "线路${index + 1}" }
            CmsLine(name, listOf(CmsEpisode("播放", video.url)))
        }
    }

    fun preferred(videos: List<ParkVideo>, lines: List<CmsLine>): Int {
        val marked = videos.indexOfFirst { it.preferred && it.url.isNotBlank() }
        if (marked >= 0) return marked
        val parsed = PlayUrlParser.preferred(lines)
        return if (parsed >= 0) parsed else 0
    }

    fun remember(source: String, videos: List<ParkVideo>, cookies: ParkCookies) {
        videos.forEach { video ->
            val headers = LinkedHashMap(video.headers)
            val cookie = cookies.header(source, video.url)
            if (cookie.isNotBlank() && headers.keys.none { it.equals("cookie", true) }) {
                headers["Cookie"] = cookie
            }
            extra[video.url] = headers
            if (extra.size > 64) extra.keys.firstOrNull()?.let { extra.remove(it) }
        }
    }

    fun extraHeaders(url: String): Map<String, String> = extra[url].orEmpty()

    fun origin(homepage: String): String {
        val text = homepage.trim()
        if (!text.startsWith("https://") && !text.startsWith("http://")) return ""
        val host = ParkCookies.hostOf(text)
        if (host.isBlank()) return ""
        val scheme = if (text.startsWith("http://")) "http" else "https"
        return "$scheme://$host/"
    }
}
