package com.holyvideo.app.cms

data class CmsAuthor(
    val id: String,
    val name: String,
    val fans: String? = null,
    val group: String? = null,
    val username: String = "",
    val avatar: String = "",
) {
    val worksKey: String get() = username.ifBlank { name }
}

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
         * Hot tags fill in only when the full catalog parsed no groups.
         * A catalog that already has groups is kept as it arrived.
         */
        fun mergeHot(full: CmsTagDirectory, hot: CmsTagDirectory): CmsTagDirectory {
            if (full.names().isNotEmpty()) return full.copy(missing = false)
            val hotTags = hot.groups.flatMap { it.tags }.distinctBy { it.name }
            if (hotTags.isEmpty()) return full
            return CmsTagDirectory(
                groups = listOf(CmsTagGroup("热门", hotTags)),
                total = hot.total ?: full.total,
                groupCount = null,
                missing = false,
            )
        }
    }
}
