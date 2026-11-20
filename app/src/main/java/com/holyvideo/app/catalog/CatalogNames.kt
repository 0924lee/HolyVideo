package com.holyvideo.app.catalog

import com.holyvideo.app.data.CatalogEntity

object CatalogNames {
    const val MAX = 40

    fun apply(catalog: CatalogEntity, raw: String): CatalogEntity {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.length > MAX) {
            throw IllegalArgumentException("名称最多 $MAX 个字。")
        }
        val custom = if (cleaned.isBlank() || cleaned == catalog.name) "" else cleaned
        return catalog.copy(customName = custom)
    }
}
