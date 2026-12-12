package com.holyvideo.app.cms

/**
 * Per-catalog search words kept on disk. Newest first. One catalog's list never
 * mixes with another's.
 */
object CmsSearchHistory {
    const val LIMIT = 20
    const val HOT_PAGE = 8

    fun remember(existing: List<String>, word: String, limit: Int = LIMIT): List<String> {
        val query = word.trim()
        if (query.isBlank() || limit <= 0) return existing
        val next = ArrayList<String>(limit)
        next += query
        existing.forEach { saved ->
            if (next.size >= limit) return@forEach
            if (saved.equals(query, ignoreCase = true)) return@forEach
            if (saved.isBlank()) return@forEach
            next += saved
        }
        return next
    }

    fun clear(): List<String> = emptyList()

    fun wordsFor(map: Map<String, List<String>>, catalogId: String): List<String> {
        if (catalogId.isBlank()) return emptyList()
        return map[catalogId].orEmpty()
    }

    fun put(
        map: Map<String, List<String>>,
        catalogId: String,
        words: List<String>,
    ): Map<String, List<String>> {
        if (catalogId.isBlank()) return map
        val ordered = LinkedHashMap<String, List<String>>()
        if (words.isNotEmpty()) ordered[catalogId] = words
        map.forEach { (key, value) ->
            if (key == catalogId) return@forEach
            ordered[key] = value
        }
        return ordered
    }

    fun encodeMap(entries: Map<String, List<String>>): String {
        return entries.entries.mapNotNull { (key, words) ->
            if (key.isBlank() || '\n' in key || '\t' in key) return@mapNotNull null
            val joined = words.mapNotNull { word ->
                val trimmed = word.trim()
                if (trimmed.isBlank() || '\n' in trimmed || '\t' in trimmed || '\u001f' in trimmed) null
                else trimmed
            }.joinToString("\u001f")
            if (joined.isBlank()) null else "$key\t$joined"
        }.joinToString("\n")
    }

    fun decodeMap(raw: String?): Map<String, List<String>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val ordered = LinkedHashMap<String, List<String>>()
        raw.lineSequence().forEach { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@forEach
            val key = line.substring(0, tab)
            if (key.isBlank()) return@forEach
            val words = line.substring(tab + 1).split('\u001f')
                .map { it.trim() }
                .filter { it.isNotBlank() }
            if (words.isNotEmpty()) ordered[key] = words
        }
        return ordered
    }

    /** Next window of [HOT_PAGE] titles; wraps at the end. */
    fun hotWindow(titles: List<String>, offset: Int, size: Int = HOT_PAGE): List<String> {
        if (titles.isEmpty() || size <= 0) return emptyList()
        if (titles.size <= size) {
            val start = ((offset % titles.size) + titles.size) % titles.size
            return (0 until titles.size).map { titles[(start + it) % titles.size] }
        }
        val start = ((offset % titles.size) + titles.size) % titles.size
        return (0 until size).map { titles[(start + it) % titles.size] }
    }
}
