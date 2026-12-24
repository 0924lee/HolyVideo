package com.hentaipark.hentai_park

import org.json.JSONObject

internal enum class ProbeLatencyTier { Unknown, Fast, Medium, Slow }

internal fun probeLatencyTier(result: SiteDisplayOrder.Result?): ProbeLatencyTier = when (result?.group) {
    0 -> when {
        result.elapsed < 100 -> ProbeLatencyTier.Fast
        result.elapsed <= 200 -> ProbeLatencyTier.Medium
        else -> ProbeLatencyTier.Slow
    }
    2 -> ProbeLatencyTier.Slow
    else -> ProbeLatencyTier.Unknown
}

internal fun probeLatencyLabel(result: SiteDisplayOrder.Result?): String = when {
    result == null || result.group == 1 -> "未测速"
    result.group == 2 -> "超时"
    else -> "${result.elapsed}ms"
}

internal fun siteBadgeInitials(name: String, key: String): String {
    val source = name.trim().ifBlank { key.trim() }
    if (source.isEmpty()) return "?"
    val words = source.split(Regex("\\s+")).filter(String::isNotBlank)
    return when {
        words.size >= 2 -> (words[0].take(1) + words[1].take(1)).uppercase()
        source.length == 1 -> source.uppercase()
        source.any { it.code > 127 } -> source.take(2)
        else -> source.take(2).uppercase()
    }
}

internal fun siteBadgePaletteIndex(key: String, size: Int): Int {
    if (size <= 0) return 0
    var hash = 7
    for (ch in key) hash = hash * 31 + ch.code
    return Math.floorMod(hash, size)
}

internal fun moveItem(keys: List<String>, from: Int, to: Int): List<String> {
    if (from == to || from !in keys.indices || to !in keys.indices) return keys
    return keys.toMutableList().apply { add(to, removeAt(from)) }
}

internal data class DragMoveRequest(val destination: String, val after: Boolean)

/**
 * 把最终落点换算成一次原生 movePlugin 请求：向下移动放在目标之后，向上移动放在目标之前。
 */
internal fun dragMoveRequest(originalKeys: List<String>, draggedKey: String, toIndex: Int): DragMoveRequest? {
    val from = originalKeys.indexOf(draggedKey)
    if (from < 0 || originalKeys.size < 2) return null
    val to = toIndex.coerceIn(0, originalKeys.lastIndex)
    if (from == to) return null
    val destination = originalKeys[to]
    return DragMoveRequest(destination, after = to > from)
}

internal fun siteDomainTabs(domains: List<String>, extra: List<String>): List<String> {
    val output = LinkedHashSet<String>()
    output.addAll(domains)
    for (category in extra) if (category.isNotBlank() && category != "all") output.add(category)
    return output.toList()
}

internal fun siteOriginLabel(site: JSONObject): String = when (site.optString("origin")) {
    "builtin" -> "内置"
    "official" -> "官方"
    else -> "第三方"
}

internal fun enabledSiteCount(sites: List<JSONObject>): Int =
    sites.count { it.optBoolean("enabled", true) }
