package com.holyvideo.app.cms

data class CmsWatchMark(
    val lineIndex: Int,
    val episodeIndex: Int,
    val positionMs: Long,
    val lineName: String,
)

data class CmsContinue(
    val label: String,
    val episodeLabel: String,
    val lineIndex: Int,
    val episodeIndex: Int,
    val continued: Boolean,
)

/**
 * Last episode for one title. The player already stores a seek point per
 * episode. This map remembers which episode that was, including a visit that
 * never reached the one-second resume threshold.
 */
object CmsWatch {
    private const val LIMIT = 40

    fun key(catalogId: String, vodId: String): String {
        return "cms-watch\u001f${clean(catalogId)}\u001f${clean(vodId)}"
    }

    fun encode(mark: CmsWatchMark): String {
        return listOf(
            mark.lineIndex.coerceAtLeast(0).toString(),
            mark.episodeIndex.coerceAtLeast(0).toString(),
            mark.positionMs.coerceAtLeast(0L).toString(),
            clean(mark.lineName),
        ).joinToString("\u001f")
    }

    fun decode(raw: String): CmsWatchMark? {
        val parts = raw.split('\u001f')
        if (parts.size < 3) return null
        val line = parts[0].toIntOrNull() ?: return null
        val episode = parts[1].toIntOrNull() ?: return null
        val position = parts[2].toLongOrNull() ?: return null
        if (line < 0 || episode < 0 || position < 0L) return null
        return CmsWatchMark(line, episode, position, parts.getOrNull(3).orEmpty())
    }

    fun remember(
        existing: Map<String, String>,
        key: String,
        mark: CmsWatchMark,
        limit: Int = LIMIT,
    ): Map<String, String> {
        if (key.isBlank() || '\n' in key || '\t' in key) return existing
        val ordered = LinkedHashMap<String, String>()
        ordered[key] = encode(mark)
        for ((savedKey, saved) in existing) {
            if (savedKey == key) continue
            if (ordered.size >= limit) break
            ordered[savedKey] = saved
        }
        return ordered
    }

    fun encodeMap(entries: Map<String, String>): String {
        return entries.entries.mapNotNull { (key, value) ->
            if (key.isBlank() || '\n' in key || '\t' in key || '\n' in value || '\t' in value) null
            else "$key\t$value"
        }.joinToString("\n")
    }

    fun decodeMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val ordered = LinkedHashMap<String, String>()
        raw.lineSequence().forEach { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@forEach
            val key = line.substring(0, tab)
            val value = line.substring(tab + 1)
            if (decode(value) != null) ordered[key] = value
        }
        return ordered
    }

    /**
     * Newest resume entry for this title. Keys are
     * `cms catalog vod lineName episode`, newest first.
     */
    fun fromResume(resume: Map<String, Long>, catalogId: String, vodId: String): CmsWatchMark? {
        val prefix = "cms\u001f${clean(catalogId)}\u001f${clean(vodId)}\u001f"
        for ((key, position) in resume) {
            if (!key.startsWith(prefix) || position < 0L) continue
            val tail = key.removePrefix(prefix)
            val split = tail.lastIndexOf('\u001f')
            if (split <= 0) continue
            val lineName = tail.substring(0, split)
            val episode = tail.substring(split + 1).toIntOrNull() ?: continue
            if (episode < 0) continue
            return CmsWatchMark(0, episode, position, lineName)
        }
        return null
    }

    fun choose(
        saved: CmsWatchMark?,
        resume: Map<String, Long>,
        catalogId: String,
        vodId: String,
        lineNames: List<String>,
        episodeCounts: List<Int>,
    ): CmsContinue {
        val mark = resolve(saved, fromResume(resume, catalogId, vodId), lineNames)
        if (mark == null || lineNames.isEmpty()) {
            return CmsContinue("播放", "", 0, 0, false)
        }
        val line = mark.lineIndex.coerceIn(0, lineNames.lastIndex)
        val count = episodeCounts.getOrNull(line) ?: 0
        val episode = if (count <= 0) 0 else mark.episodeIndex.coerceIn(0, count - 1)
        val continued = episode > 0 || mark.positionMs >= 1_000L
        return if (continued) {
            CmsContinue("继续播放", "第${episode + 1}集", line, episode, true)
        } else {
            CmsContinue("播放", "", line, 0, false)
        }
    }

    private fun resolve(saved: CmsWatchMark?, resume: CmsWatchMark?, lineNames: List<String>): CmsWatchMark? {
        val mark = saved ?: resume ?: return null
        if (lineNames.isEmpty()) return mark
        if (saved != null && saved.lineIndex in lineNames.indices) return saved
        val named = resume?.lineName?.let { name -> lineNames.indexOfFirst { it == name } } ?: -1
        val line = when {
            named >= 0 -> named
            mark.lineIndex in lineNames.indices -> mark.lineIndex
            else -> 0
        }
        return mark.copy(lineIndex = line)
    }

    private fun clean(value: String): String {
        return value.replace('\u001f', ' ').replace('\t', ' ').replace('\n', ' ')
    }
}
