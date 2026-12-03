package com.holyvideo.app.data

/**
 * Resource-card order. New ids in [frontIds] keep that sequence and sit above
 * everyone else. Everyone else keeps the previous [listOrder].
 */
object CatalogListOrder {
    val ORDER: Comparator<CatalogEntity> = compareBy<CatalogEntity> { it.listOrder }
        .thenByDescending { it.importedAt }
        .thenBy { it.id }

    fun dense(rows: List<CatalogEntity>, frontIds: List<String> = emptyList()): List<CatalogEntity> {
        val byId = rows.associateBy { it.id }
        val front = frontIds.distinct().mapNotNull { byId[it] }
        val frontSet = front.map { it.id }.toSet()
        val rest = rows.filter { it.id !in frontSet }.sortedWith(ORDER)
        return (front + rest).mapIndexed { index, row -> row.copy(listOrder = index) }
    }

    /**
     * [requested] is the order the finger settled on.
     * Ids that are gone are dropped. Ids in the table but not in [requested]
     * keep their previous relative order and move to the front, which is where
     * a source imported during the drag belongs.
     */
    fun arrange(rows: List<CatalogEntity>, requested: List<String>): List<CatalogEntity> {
        val byId = rows.associateBy { it.id }
        val kept = requested.distinct().mapNotNull { byId[it] }
        val keptIds = kept.map { it.id }.toSet()
        val extra = rows.filter { it.id !in keptIds }.sortedWith(ORDER)
        return (extra + kept).mapIndexed { index, row -> row.copy(listOrder = index) }
    }
}

suspend fun HolyVideoDatabase.writeListOrder(ordered: List<CatalogEntity>) {
    val current = catalogs().all().associateBy { it.id }
    for (row in ordered) {
        val previous = current[row.id] ?: continue
        if (previous.listOrder != row.listOrder) catalogs().upsert(previous.copy(listOrder = row.listOrder))
    }
}
