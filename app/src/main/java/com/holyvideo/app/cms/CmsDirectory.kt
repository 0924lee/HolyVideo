package com.holyvideo.app.cms

data class CmsAuthor(
    val id: String,
    val name: String,
    val fans: String? = null,
    val group: String? = null,
)

data class CmsAuthorDirectory(
    val people: List<CmsAuthor> = emptyList(),
    val total: Int? = null,
    val videos: List<CmsItem> = emptyList(),
    val missing: Boolean = false,
)

data class CmsTagChip(
    val name: String,
    val heat: String? = null,
)

data class CmsTagGroup(
    val title: String,
    val tags: List<CmsTagChip>,
)

data class CmsTagDirectory(
    val groups: List<CmsTagGroup> = emptyList(),
    val total: Int? = null,
    val groupCount: Int? = null,
    val missing: Boolean = false,
) {
    fun names(): List<String> = groups.flatMap { group -> group.tags.map { it.name } }

    companion object {
        /**
         * Hot tags are a leading group only. They never replace a fuller catalog,
         * and an identical flat list is not repeated.
         */
        fun mergeHot(full: CmsTagDirectory, hot: CmsTagDirectory): CmsTagDirectory {
            val hotTags = hot.names()
            if (hotTags.isEmpty()) return full
            if (full.missing || full.names().isEmpty()) {
                val group = CmsTagGroup("热门", hot.groups.flatMap { it.tags }.distinctBy { it.name })
                return CmsTagDirectory(
                    groups = listOf(group),
                    total = hot.total ?: full.total,
                    groupCount = null,
                    missing = false,
                )
            }
            val known = full.names().toSet()
            val extra = hot.groups.flatMap { it.tags }.filter { it.name in known }.distinctBy { it.name }
            if (extra.isEmpty()) return full.copy(missing = false)
            if (extra.map { it.name }.toSet() == known) {
                val heat = extra.associate { it.name to it.heat }
                val merged = full.groups.map { group ->
                    group.copy(tags = group.tags.map { tag ->
                        val value = heat[tag.name]
                        if (tag.heat == null && !value.isNullOrBlank()) tag.copy(heat = value) else tag
                    })
                }
                return full.copy(groups = merged, missing = false)
            }
            return full.copy(
                groups = listOf(CmsTagGroup("热门", extra)) + full.groups,
                missing = false,
            )
        }
    }
}
