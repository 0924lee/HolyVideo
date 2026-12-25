package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.business.expectIntValue
import com.holyvideo.app.business.expectJsonArray
import com.holyvideo.app.business.expectStringValue
import com.holyvideo.app.business.invalidShape
import com.holyvideo.app.business.strictMap
import com.holyvideo.app.plugin.PluginRoutes
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.holyvideo.app.business.HostBusinessCaller

/**
 * Search result pages sometimes repeat a vodId that was already on an earlier
 * page. Compose Lazy grids refuse duplicate keys, so load-more must drop those
 * rows and still give every cell a unique key.
 */
object CmsSearchMerge {
    fun stableId(item: CmsItem, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsSearch.stableId", buildJsonObject { put("item", mergeItemJson(item)) })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSearch.stableId") { expectStringValue(it, "cmsSearch.stableId") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return stableIdLegacy(item)
    }

    internal fun stableIdLegacy(item: CmsItem): String {
        val raw = item.vodId.ifBlank { item.name }.trim()
        if (raw.isEmpty()) return raw
        return if (item.kind == PluginRoutes.POST) "post:$raw" else raw
    }

    /** Keep the first occurrence of each stable id; append only unseen rows. */
    fun append(existing: List<CmsItem>, incoming: List<CmsItem>, caller: HostBusinessCaller = HostBusinessNative): List<CmsItem> {
        when (val result = caller.call("cmsSearch.append", buildJsonObject {
            put("existing", buildJsonArray { existing.forEach { add(mergeItemJson(it)) } })
            put("incoming", buildJsonArray { incoming.forEach { add(mergeItemJson(it)) } })
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSearch.append") { data ->
                    val indices = expectJsonArray(data, "cmsSearch.append").mapIndexed { index, element ->
                        expectIntValue(element, "cmsSearch.append[$index]")
                    }
                    val seen = HashSet<Int>()
                    indices.forEach { index ->
                        if (index !in incoming.indices || !seen.add(index)) {
                            invalidShape("cmsSearch.append 索引=$index")
                        }
                    }
                    existing + indices.map { incoming[it] }
                }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return appendLegacy(existing, incoming)
    }

    internal fun appendLegacy(existing: List<CmsItem>, incoming: List<CmsItem>): List<CmsItem> {
        if (incoming.isEmpty()) return existing
        val seen = LinkedHashSet<String>()
        existing.forEach { id ->
            val key = stableIdLegacy(id)
            if (key.isNotBlank()) seen += key
        }
        val out = ArrayList<CmsItem>(existing.size + incoming.size)
        out.addAll(existing)
        incoming.forEach { item ->
            val key = stableIdLegacy(item)
            if (key.isBlank()) {
                out += item
            } else if (key !in seen) {
                seen += key
                out += item
            }
        }
        return out
    }

    /** Unique Lazy key even when two rows somehow share a stable id. */
    fun gridKey(item: CmsItem, index: Int, caller: HostBusinessCaller = HostBusinessNative): String {
        when (val result = caller.call("cmsSearch.gridKey", buildJsonObject {
            put("item", mergeItemJson(item))
            put("index", index)
        })) {
            is HostBusinessResult.Success -> {
                val mapped = result.strictMap("cmsSearch.gridKey") { expectStringValue(it, "cmsSearch.gridKey") }
                if (mapped.isSuccess) return mapped.getOrThrow()
            }
            is HostBusinessResult.Failure -> Unit
            HostBusinessResult.Unavailable -> Unit
        }
        return gridKeyLegacy(item, index)
    }

    internal fun gridKeyLegacy(item: CmsItem, index: Int): String {
        val id = stableIdLegacy(item)
        return if (id.isBlank()) "row-$index" else "$id#$index"
    }
}

private fun mergeItemJson(item: CmsItem) = buildJsonObject {
    put("vodId", item.vodId)
    put("name", item.name)
    put("kind", item.kind)
}
