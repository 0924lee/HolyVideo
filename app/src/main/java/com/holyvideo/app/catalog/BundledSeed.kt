package com.holyvideo.app.catalog

data class SeedPlan(
    val removeIds: Set<String>,
    val upsertIds: Set<String>,
    val purgePlayablesFor: Set<String>,
) {
    val idle: Boolean get() = removeIds.isEmpty() && upsertIds.isEmpty()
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

    fun plan(
        shippedIds: Set<String>,
        existingBundledIds: Set<String>,
        dismissedIds: Set<String>,
        signatureMatches: Boolean,
    ): SeedPlan {
        val wanted = shippedIds - dismissedIds
        if (signatureMatches && existingBundledIds == wanted) {
            return SeedPlan(emptySet(), emptySet(), emptySet())
        }
        val remove = existingBundledIds - wanted
        val upsert = if (signatureMatches) wanted - existingBundledIds else wanted
        val purge = remove.filter { it !in shippedIds }.toSet()
        return SeedPlan(remove, upsert, purge)
    }

    fun preferredId(catalogs: List<CatalogChoice>): String {
        return catalogs.firstOrNull {
            it.name.contains("奶咪") || it.fileName.contains("naimi", true) || it.id.contains("奶咪")
        }?.id
            ?: catalogs.firstOrNull { it.bundled }?.id
            ?: ALL
    }
}
