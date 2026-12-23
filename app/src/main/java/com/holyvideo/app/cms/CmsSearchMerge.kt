package com.holyvideo.app.cms

/**
 * Search result pages sometimes repeat a vodId that was already on an earlier
 * page. Compose Lazy grids refuse duplicate keys, so load-more must drop those
 * rows and still give every cell a unique key.
 */
object CmsSearchMerge {
    fun stableId(item: CmsItem): String {
        val raw = item.vodId.ifBlank { item.name }.trim()
        if (raw.isEmpty()) return raw
        return if (item.kind == com.holyvideo.app.plugin.PluginRoutes.POST) "post:$raw" else raw
    }

    /** Keep the first occurrence of each stable id; append only unseen rows. */
    fun append(existing: List<CmsItem>, incoming: List<CmsItem>): List<CmsItem> {
        if (incoming.isEmpty()) return existing
        val seen = LinkedHashSet<String>()
        existing.forEach { id ->
            val key = stableId(id)
            if (key.isNotBlank()) seen += key
        }
        if (seen.isEmpty() && existing.isEmpty()) {
            val out = ArrayList<CmsItem>(incoming.size)
            incoming.forEach { item ->
                val key = stableId(item)
                if (key.isBlank()) {
                    out += item
                } else if (key !in seen) {
                    seen += key
                    out += item
                }
            }
            return out
        }
        val out = ArrayList<CmsItem>(existing.size + incoming.size)
        out.addAll(existing)
        incoming.forEach { item ->
            val key = stableId(item)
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
    fun gridKey(item: CmsItem, index: Int): String {
        val id = stableId(item)
        return if (id.isBlank()) "row-$index" else "$id#$index"
    }
}
