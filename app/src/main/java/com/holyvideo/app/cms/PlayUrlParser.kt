package com.holyvideo.app.cms

data class CmsEpisode(
    val title: String,
    val url: String,
    val token: String = "",
) {
    val cleartext: Boolean get() = url.trim().lowercase().startsWith("http://")
}

data class CmsLine(
    val name: String,
    val episodes: List<CmsEpisode>,
)

/**
 * Splits the public MacCMS play fields.
 * `$$$` separates lines, `#` separates episodes, and the first `$` separates a title from a URL.
 * The preferred line is the one with a playable m3u8, then an HTTPS direct link.
 */
object PlayUrlParser {
    fun parse(from: String, urls: String): List<CmsLine> {
        val names = splitGroups(from)
        val groups = splitGroups(urls)
        val count = maxOf(names.size, groups.size)
        if (count == 0) return emptyList()
        return (0 until count).mapNotNull { index ->
            val episodes = episodes(groups.getOrNull(index).orEmpty())
            if (episodes.isEmpty()) return@mapNotNull null
            val name = names.getOrNull(index)?.trim().orEmpty().ifBlank { "线路${index + 1}" }
            CmsLine(name, episodes)
        }
    }

    fun preferred(lines: List<CmsLine>): Int {
        if (lines.isEmpty()) return -1
        return lines.indices.maxBy { score(lines[it]) }
    }

    fun score(line: CmsLine): Int {
        val playable = line.episodes.filter { playable(it.url) }
        if (playable.isEmpty()) return 0
        var score = 1
        if (playable.any { m3u8(it.url) && it.url.trim().lowercase().startsWith("https://") }) score += 100
        else if (playable.any { m3u8(it.url) }) score += 80
        if (playable.any { it.url.trim().lowercase().startsWith("https://") && !m3u8(it.url) }) score += 10
        return score
    }

    fun playable(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("https://") || lower.startsWith("http://")
    }

    fun m3u8(url: String): Boolean = CmsContentSniffer.classify(url) == CmsMediaKind.Hls

    private fun episodes(group: String): List<CmsEpisode> {
        if (group.isBlank()) return emptyList()
        return group.split('#').mapIndexedNotNull { index, piece ->
            val raw = piece.trim()
            if (raw.isEmpty()) return@mapIndexedNotNull null
            val dollar = raw.indexOf('$')
            val title: String
            val url: String
            if (dollar >= 0) {
                title = raw.substring(0, dollar).trim().ifBlank { "第${index + 1}集" }
                url = raw.substring(dollar + 1).trim()
            } else {
                title = "第${index + 1}集"
                url = raw
            }
            if (!playable(url)) return@mapIndexedNotNull null
            CmsEpisode(title, url)
        }
    }

    private fun splitGroups(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split("$$$")
    }
}
