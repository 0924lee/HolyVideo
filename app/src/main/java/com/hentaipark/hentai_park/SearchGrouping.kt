package com.hentaipark.hentai_park

import org.json.JSONArray
import org.json.JSONObject

internal data class FacetTag(val label: String, val count: Int)

internal data class SearchWorkGroup(
    val key: String,
    val code: String?,
    val rows: List<JSONObject>,
) {
    val primary: JSONObject get() = rows.first()
    val versionCount: Int get() = rows.size
}

internal data class SearchClusterSummary(
    val groups: List<SearchWorkGroup>,
    val totalRows: Int,
    val duplicateCount: Int,
    val facets: List<FacetTag>,
)

private val searchCodeRegex = Regex(
    "(?i)(?<![A-Za-z0-9])(FC2[-_ ]?PPV[-_ ]?\\d{2,12}|[A-Z]{2,12}[-_ ]?\\d{2,8}[A-Z]?)(?![A-Za-z0-9])",
)

private val titleNoise = Regex("[\\s\\p{Punct}，。！？、：；（）【】《》“”‘’·]+")

internal fun normalizeWorkCode(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    val match = searchCodeRegex.find(value)?.value ?: value.takeIf { it.any(Char::isDigit) && it.length <= 24 }
        ?: return null
    val normalized = match.uppercase().filter(Char::isLetterOrDigit)
    return normalized.takeIf { it.length >= 3 && it.any(Char::isDigit) }
}

internal fun rowWorkCode(row: JSONObject): String? {
    for (field in listOf("workCode", "code", "work_code", "catalogCode")) {
        val raw = row.optString(field).trim()
        if (raw.isNotEmpty()) normalizeWorkCode(raw)?.let { return it }
    }
    for (field in listOf("id", "workId", "title")) {
        val raw = row.optString(field).trim()
        if (raw.isEmpty()) continue
        searchCodeRegex.find(raw)?.value?.let { found -> normalizeWorkCode(found)?.let { return it } }
    }
    return null
}

internal fun rowWorkCodeLabel(row: JSONObject): String? {
    for (field in listOf("workCode", "code", "work_code", "catalogCode")) {
        val raw = row.optString(field).trim()
        if (raw.isNotEmpty()) return raw.uppercase()
    }
    for (field in listOf("id", "workId", "title")) {
        val raw = row.optString(field).trim()
        if (raw.isEmpty()) continue
        searchCodeRegex.find(raw)?.value?.let { return it.uppercase() }
    }
    return null
}

internal fun normalizeTitle(raw: String): String =
    raw.lowercase().replace(titleNoise, "")

internal fun parseDurationSeconds(raw: String): Int? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val parts = text.split(':')
    if (parts.size in 1..3 && parts.all { it.isNotBlank() && it.all(Char::isDigit) }) {
        return when (parts.size) {
            1 -> parts[0].toIntOrNull()?.takeIf { it > 0 }
            2 -> parts[0].toIntOrNull()?.let { it * 60 + (parts[1].toIntOrNull() ?: return null) }
            else -> parts[0].toIntOrNull()?.let { it * 3600 + (parts[1].toIntOrNull() ?: return null) * 60 + (parts[2].toIntOrNull() ?: return null) }
        }
    }
    val digits = text.filter(Char::isDigit).toIntOrNull() ?: return null
    return digits.takeIf { it > 0 }
}

internal fun rowDurationSeconds(row: JSONObject): Int? {
    for (field in listOf("durationSeconds", "duration", "length", "runtime")) {
        if (!row.has(field) || row.isNull(field)) continue
        val value = row.opt(field)
        when (value) {
            is Number -> value.toInt().takeIf { it > 0 }?.let { return it }
            is String -> parseDurationSeconds(value)?.let { return it }
        }
    }
    return null
}

internal fun rowDurationLabel(row: JSONObject): String {
    for (field in listOf("duration", "length")) {
        val text = row.optString(field).trim()
        if (text.isNotEmpty()) return text
    }
    val seconds = rowDurationSeconds(row) ?: return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

internal fun rowQualityLabels(row: JSONObject): List<String> {
    val labels = LinkedHashSet<String>()
    fun add(value: Any?) {
        when (value) {
            is Number -> labels.add("${value.toInt()}P")
            is String -> value.trim().takeIf { it.isNotEmpty() }?.let(labels::add)
            is JSONObject -> listOf("label", "title", "name", "version", "quality").firstNotNullOfOrNull { k ->
                value.optString(k).trim().takeIf { it.isNotEmpty() }
            }?.let(labels::add)
            is JSONArray -> for (i in 0 until value.length()) add(value.opt(i))
        }
    }
    add(row.opt("quality"))
    add(row.opt("qualities"))
    row.optText("badge")?.let(labels::add)
    return labels.toList()
}

internal fun rowTagLabels(row: JSONObject): List<String> {
    val labels = LinkedHashSet<String>()
    fun add(value: Any?) {
        when (value) {
            is String -> value.trim().takeIf { it.isNotEmpty() && it.length <= 24 }?.let(labels::add)
            is JSONObject -> listOf("label", "title", "name", "lastKnownValue").firstNotNullOfOrNull { k ->
                (value.opt(k) as? String)?.trim()?.takeIf { it.isNotEmpty() && it.length <= 24 }
            }?.let(labels::add)
            is JSONArray -> for (i in 0 until value.length()) add(value.opt(i))
        }
    }
    for (field in listOf("editions", "edition", "quality", "qualities", "tags", "badge")) {
        add(row.opt(field))
    }
    return labels.toList()
}

internal fun rowQualityLabel(row: JSONObject): String? =
    rowQualityLabels(row).firstOrNull { label -> rowTagLabels(row).contains(label) || row.optString("quality").isNotBlank() }
        ?: rowQualityLabels(row).firstOrNull()
        ?: rowTagLabels(row).firstOrNull()

internal fun rowDescription(row: JSONObject): String =
    row.optText("description") ?: row.optText("summary") ?: row.optText("text")?.lineSequence()?.take(4)?.joinToString(" ") ?: ""

internal fun rowAuthorLine(row: JSONObject): String {
    val parts = LinkedHashSet<String>()
    val authors = row.optJSONArray("authors")
    if (authors != null) {
        for (i in 0 until authors.length()) {
            val value = authors.opt(i)
            val text = when (value) {
                is String -> value.trim()
                is JSONObject -> value.optString("name").trim().ifEmpty { value.optString("title").trim() }
                else -> ""
            }
            if (text.isNotEmpty()) parts.add(text)
        }
    }
    for (field in listOf("author", "uploader", "creator", "studio", "uploaded", "published", "date")) {
        row.optText(field)?.takeIf { it.isNotBlank() }?.let(parts::add)
    }
    return parts.joinToString(" · ")
}

internal fun rowHasTag(row: JSONObject, tag: String): Boolean = tag in rowTagLabels(row)

internal fun groupSearchRows(rows: List<JSONObject>): List<SearchWorkGroup> {
    data class Pending(
        val key: String,
        val code: String?,
        val title: String,
        val duration: Int?,
        val rows: MutableList<JSONObject>,
    )
    val pending = mutableListOf<Pending>()
    for (row in rows) {
        val code = rowWorkCode(row)
        val titleKey = normalizeTitle(row.optString("title").ifBlank { row.optString("name") })
        val duration = rowDurationSeconds(row)
        val found: Pending? = if (code != null) {
            pending.firstOrNull { it.code == code }
        } else if (titleKey.isNotEmpty()) {
            pending.firstOrNull { item ->
                item.code == null && item.title == titleKey && durationsClose(item.duration, duration)
            }
        } else null
        if (found != null) {
            found.rows.add(row)
        } else {
            val key = when {
                code != null -> "code:$code"
                titleKey.isNotEmpty() -> "title:$titleKey:${duration ?: "-"}"
                else -> "row:${row.optString("id").ifBlank { pending.size.toString() }}"
            }
            pending.add(Pending(key, code, titleKey, duration, mutableListOf(row)))
        }
    }
    return pending.map { SearchWorkGroup(it.key, it.code, it.rows) }
}

private fun durationsClose(a: Int?, b: Int?): Boolean = when {
    a == null && b == null -> true
    a == null || b == null -> false
    else -> kotlin.math.abs(a - b) <= 10
}

internal fun facetTags(groups: List<SearchWorkGroup>): List<FacetTag> {
    val counts = LinkedHashMap<String, Int>()
    for (group in groups) {
        val inGroup = LinkedHashSet<String>()
        for (row in group.rows) inGroup.addAll(rowTagLabels(row))
        for (tag in inGroup) counts[tag] = (counts[tag] ?: 0) + 1
    }
    return counts.map { FacetTag(it.key, it.value) }
        .sortedWith(compareByDescending<FacetTag> { it.count }.thenBy { it.label })
        .take(8)
}

internal fun applyTagFilter(groups: List<SearchWorkGroup>, selectedTags: Set<String>): List<SearchWorkGroup> {
    if (selectedTags.isEmpty()) return groups
    return groups.mapNotNull { group ->
        val kept = group.rows.filter { row -> selectedTags.all { tag -> rowHasTag(row, tag) } }
        if (kept.isEmpty()) null else group.copy(rows = kept)
    }
}

internal fun summarizeSearchRows(rows: List<JSONObject>, selectedTags: Set<String>): SearchClusterSummary {
    val allGroups = groupSearchRows(rows)
    val groups = applyTagFilter(allGroups, selectedTags)
    val keptRows = groups.sumOf { it.rows.size }
    return SearchClusterSummary(
        groups = groups,
        totalRows = keptRows,
        duplicateCount = (keptRows - groups.size).coerceAtLeast(0),
        facets = facetTags(allGroups),
    )
}
