package com.holyvideo.app.catalog

data class InstalledCatalog(
    val id: String,
    val sourceKind: String,
    val customName: String,
    val refreshedAt: Long,
    val storedPath: String,
)

data class Retirement(
    val removeIds: Set<String>,
    val adoptIds: Set<String>,
) {
    val idle: Boolean get() = removeIds.isEmpty() && adoptIds.isEmpty()
}

data class CatalogChoice(
    val id: String,
    val name: String,
    val fileName: String,
    val bundled: Boolean,
)

object BundledSeed {
    const val ALL = "all"

    fun idFor(fileName: String): String {
        val base = fileName.substringBeforeLast('.').lowercase()
        val group = when (base) {
            "naimi" -> "奶咪"
            "fxhmrw" -> "fxhmrw"
            else -> base
        }
        return "bundled:$group"
    }

    /**
     * A vendor seed is still the untouched preinstall: bundled, never renamed,
     * never refreshed, and with no file of its own. Anything the user imported,
     * collected, renamed, or updated is kept and stops counting as built-in.
     */
    fun stillVendorSeed(row: InstalledCatalog): Boolean {
        return row.sourceKind == "bundled" &&
            row.customName.isBlank() &&
            row.refreshedAt <= 0L &&
            row.storedPath.isBlank()
    }

    fun retire(rows: List<InstalledCatalog>): Retirement {
        val bundled = rows.filter { it.sourceKind == "bundled" }
        val remove = bundled.filter { stillVendorSeed(it) }.map { it.id }.toSet()
        val adopt = bundled.filter { !stillVendorSeed(it) }.map { it.id }.toSet()
        return Retirement(remove, adopt)
    }

    fun preferredId(catalogs: List<CatalogChoice>): String {
        return catalogs.firstOrNull {
            it.name.contains("奶咪") || it.fileName.contains("naimi", true) || it.id.contains("奶咪")
        }?.id
            ?: catalogs.firstOrNull { it.bundled }?.id
            ?: ALL
    }
}
