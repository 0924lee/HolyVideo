package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginRoutes

/**
 * Same-source season switching metadata from SourceVideoDetail / SourceVideoCard.
 * Only explicit `seasons` and cards carrying the same `series_id` are linked;
 * no manual relationship or cross-source lookup is involved.
 */
object CmsSeasons {
    private val suffix = Regex(
        """(?i)(?:\s*[-–—_:：·.|/]?\s*第\s*[0-9零一二三四五六七八九十百两]+\s*[季部]|(?<![A-Za-z])season\s*\d{1,3}|(?<![A-Za-z])s\s*\d{1,2})\s*$""",
    )

    fun isVideoSeason(item: CmsItem): Boolean {
        return item.kind != PluginRoutes.POST &&
            item.stream != PluginRoutes.POST &&
            item.vodId.isNotBlank() &&
            item.name.isNotBlank()
    }

    fun sameSeries(seriesId: String, item: CmsItem): Boolean {
        val series = seriesId.trim()
        return series.isNotEmpty() && isVideoSeason(item) && item.seriesId.trim() == series
    }

    fun label(item: CmsItem): String {
        val season = item.season
        return if (season > 0) "第${season}季" else item.name.trim()
    }

    /** Search text for discovering same-series cards when only series_id is declared. */
    fun query(title: String): String {
        val text = title.trim()
        if (text.isEmpty()) return ""
        val stripped = suffix.replace(text, "").trim()
            .trimEnd('：', ':', '-', '–', '—', '·', '.', '_', '/', '|', '（', '(', '【', '[', '「')
            .trim()
        return stripped.ifBlank { text }
    }

    fun selectedIndex(options: List<CmsItem>, vodId: String): Int {
        val index = options.indexOfFirst { it.vodId == vodId }
        return index.coerceAtLeast(0)
    }

    /**
     * Ordered season list for the detail page. Returns empty unless at least two
     * usable entries exist, so sources without season metadata keep the old page.
     */
    fun options(detail: CmsDetail, extra: List<CmsItem> = emptyList()): List<CmsItem> {
        val current = detail.item
        if (!isVideoSeason(current)) return emptyList()
        val series = detail.seriesId.ifBlank { current.seriesId }.trim()
        val explicit = detail.seasons.filter(::isVideoSeason)
        val currentSeason = if (detail.season > 0) detail.season else current.season
        if (series.isEmpty() && explicit.isEmpty() && currentSeason <= 0) return emptyList()

        val merged = LinkedHashMap<String, Pair<CmsItem, Int>>()
        var order = 0
        fun add(item: CmsItem) {
            if (!isVideoSeason(item)) return
            val id = item.vodId.trim()
            if (id.isEmpty() || id in merged) return
            merged[id] = item to order++
        }
        explicit.forEach(::add)
        add(if (current.season > 0) current else current.copy(season = currentSeason))
        if (series.isNotEmpty()) {
            detail.related.forEach { item ->
                if (sameSeries(series, item)) add(item)
            }
            extra.forEach { item ->
                if (sameSeries(series, item)) add(item)
            }
        }
        if (merged.size < 2) return emptyList()
        return merged.values
            .sortedWith(
                compareBy(
                    { if (it.first.season > 0) it.first.season else Int.MAX_VALUE },
                    { it.second },
                ),
            )
            .map { it.first }
    }
}
