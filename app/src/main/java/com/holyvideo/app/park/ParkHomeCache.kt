package com.holyvideo.app.park

import java.util.concurrent.ConcurrentHashMap

/**
 * Short memory of a source page, matching LeePark HomeCache.
 * A fresh page is returned without another load. A network or timeout
 * failure can still show the last good page. Login, auth and not-found
 * drop that page. An empty page is not stored, so a first failure cannot
 * look like a successful home.
 */
internal object ParkHomeCache {
    const val FRESH_MS = 15 * 60 * 1000L

    private data class Hit(val page: ParkPage, val at: Long)

    private val pages = ConcurrentHashMap<String, Hit>()

    fun key(
        catalogId: String,
        kind: String,
        name: String,
        page: Int,
        cursor: String?,
        extra: Map<String, String> = emptyMap(),
    ): String {
        val tail = extra.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
        return "$catalogId|$kind|$name|$page|${cursor.orEmpty()}|$tail"
    }

    fun fresh(key: String, now: Long = System.currentTimeMillis()): ParkPage? {
        val hit = pages[key] ?: return null
        if (now - hit.at > FRESH_MS) return null
        return hit.page
    }

    fun any(key: String): ParkPage? = pages[key]?.page

    fun save(key: String, page: ParkPage, now: Long = System.currentTimeMillis()) {
        if (page.items.isEmpty() && page.sections.isEmpty()) return
        pages[key] = Hit(page, now)
    }

    fun drop(key: String) {
        pages.remove(key)
    }
}
