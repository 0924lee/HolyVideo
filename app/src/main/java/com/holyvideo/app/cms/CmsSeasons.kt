package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.cmsDetailJson
import com.holyvideo.app.business.cmsItemJson
import com.holyvideo.app.business.expectBooleanValue
import com.holyvideo.app.business.expectIntValue
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.business.toCmsItem
import com.holyvideo.app.plugin.PluginRoutes
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Same-source season switching metadata from SourceVideoDetail / SourceVideoCard.
 * Only explicit `seasons` and cards carrying the same `series_id` are linked;
 * no manual relationship or cross-source lookup is involved.
 */
object CmsSeasons {
    private val suffix = Regex(
        """(?i)(?:\s*[-–—_:：·.|/]?\s*第\s*[0-9零一二三四五六七八九十百两]+\s*[季部]|(?<![A-Za-z])season\s*\d{1,3}|(?<![A-Za-z])s\s*\d{1,2})\s*$""",
    )

    fun isVideoSeason(item: CmsItem, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        when (val result = caller.call("cmsSeasons.isVideoSeason", buildJsonObject {
            put("item", cmsItemJson(item))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSeasons.isVideoSeason") {
                    expectBooleanValue(it, "cmsSeasons.isVideoSeason")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return isVideoSeasonLegacy(item)
    }

    internal fun isVideoSeasonLegacy(item: CmsItem): Boolean {
        return item.kind != PluginRoutes.POST &&
            item.stream != PluginRoutes.POST &&
            item.vodId.isNotBlank() &&
            item.name.isNotBlank()
    }

    fun sameSeries(seriesId: String, item: CmsItem, caller: HostBusinessCaller = HostBusinessNative): Boolean {
        when (val result = caller.call("cmsSeasons.sameSeries", buildJsonObject {
            put("seriesId", seriesId)
            put("item", cmsItemJson(item))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSeasons.sameSeries") {
                    expectBooleanValue(it, "cmsSeasons.sameSeries")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return sameSeriesLegacy(seriesId, item)
    }

    internal fun sameSeriesLegacy(seriesId: String, item: CmsItem): Boolean {
        val series = seriesId.trim()
        return series.isNotEmpty() && isVideoSeasonLegacy(item) && item.seriesId.trim() == series
    }

    fun label(item: CmsItem, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsSeasons.label", buildJsonObject {
            put("item", cmsItemJson(item))
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSeasons.label") {
                    expectStringValue(it, "cmsSeasons.label")
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return labelLegacy(item)
    }

    internal fun labelLegacy(item: CmsItem): String {
        val season = item.season
        return if (season > 0) "第${season}季" else item.name.trim()
    }

    /** Search text for discovering same-series cards when only series_id is declared. */
    fun query(title: String, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsSeasons.query", buildJsonObject { put("title", title) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSeasons.query") { expectStringValue(it, "cmsSeasons.query") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return queryLegacy(title)
    }

    internal fun queryLegacy(title: String): String {
        val text = title.trim()
        if (text.isEmpty()) return ""
        val stripped = suffix.replace(text, "").trim()
            .trimEnd('：', ':', '-', '–', '—', '·', '.', '_', '/', '|', '（', '(', '【', '[', '「')
            .trim()
        return stripped.ifBlank { text }
    }

    fun selectedIndex(options: List<CmsItem>, vodId: String, caller: HostBusinessCaller = HostBusinessNative): Int {
        when (val result = caller.call("cmsSeasons.selectedIndex", buildJsonObject {
            put("vodIds", buildJsonArray { options.forEach { add(JsonPrimitive(it.vodId)) } })
            put("vodId", vodId)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSeasons.selectedIndex") { data ->
                    val index = expectIntValue(data, "cmsSeasons.selectedIndex")
                    if (index < 0 || (options.isNotEmpty() && index >= options.size)) {
                        invalidShape("cmsSeasons.selectedIndex=$index")
                    }
                    index
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return selectedIndexLegacy(options, vodId)
    }

    internal fun selectedIndexLegacy(options: List<CmsItem>, vodId: String): Int {
        val index = options.indexOfFirst { it.vodId == vodId }
        return index.coerceAtLeast(0)
    }

    /**
     * Ordered season list for the detail page. Returns empty unless at least two
     * usable entries exist, so sources without season metadata keep the old page.
     */
    fun options(detail: CmsDetail, extra: List<CmsItem> = emptyList(), caller: HostBusinessCaller = HostBusinessNative): List<CmsItem> {
        when (val result = caller.call("cmsSeasons.options", buildJsonObject {
            put("detail", cmsDetailJson(detail))
            put("extra", buildJsonArray { extra.forEach { add(cmsItemJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSeasons.options") { data ->
                    expectJsonArray(data, "cmsSeasons.options").mapIndexed { index, item ->
                        toCmsItem(item)
                    }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return optionsLegacy(detail, extra)
    }

    internal fun optionsLegacy(detail: CmsDetail, extra: List<CmsItem> = emptyList()): List<CmsItem> {
        val current = detail.item
        if (!isVideoSeasonLegacy(current)) return emptyList()
        val series = detail.seriesId.ifBlank { current.seriesId }.trim()
        val explicit = detail.seasons.filter(::isVideoSeasonLegacy)
        val currentSeason = if (detail.season > 0) detail.season else current.season
        if (series.isEmpty() && explicit.isEmpty() && currentSeason <= 0) return emptyList()

        val merged = LinkedHashMap<String, Pair<CmsItem, Int>>()
        var order = 0
        fun add(item: CmsItem) {
            if (!isVideoSeasonLegacy(item)) return
            val id = item.vodId.trim()
            if (id.isEmpty() || id in merged) return
            merged[id] = item to order++
        }
        explicit.forEach(::add)
        add(if (current.season > 0) current else current.copy(season = currentSeason))
        if (series.isNotEmpty()) {
            detail.related.forEach { item ->
                if (sameSeriesLegacy(series, item)) add(item)
            }
            extra.forEach { item ->
                if (sameSeriesLegacy(series, item)) add(item)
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
