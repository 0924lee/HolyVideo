package com.holyvideo.app.cms

data class CmsAuthor(
    val id: String,
    val name: String,
    val fans: String? = null,
    val group: String? = null,
    val username: String = "",
    val avatar: String = "",
    val works: String? = null,
    val bio: String = "",
) {
    val worksKey: String get() = username.ifBlank { name }

    /** Opens the works list: the source id when the payload has one, the name otherwise. */
    val worksRoute: String get() = CmsAuthorRef.pack(if (id == name) "" else id, worksKey)
}

data class CmsAuthorDirectory(
    val people: List<CmsAuthor> = emptyList(),
    val total: Int? = null,
    val videos: List<CmsItem> = emptyList(),
    val missing: Boolean = false,
    val pages: Int = 1,
    /** Later pages are still being requested. The people already here stay on screen. */
    val pending: Boolean = false,
)

object CmsAuthorCopy {
    /** Only the counts the payload carried. */
    fun counts(author: CmsAuthor): String = listOfNotNull(
        author.fans?.takeIf { it.isNotBlank() }?.let { "$it 粉丝" },
        author.works?.takeIf { it.isNotBlank() }?.let { "$it 部" },
    ).joinToString(" · ")

    /**
     * Header count. A reported total that is smaller than the people already
     * shown is wrong for this directory, so the larger of the two is used.
     */
    fun headcount(reported: Int?, loaded: Int): Int? {
        val count = loaded.coerceAtLeast(0)
        val known = reported?.takeIf { it > 0 }
        if (known == null && count == 0) return null
        return maxOf(known ?: 0, count)
    }

    /** Append a later page. Ids already shown stay first. The header never undercounts. */
    fun absorb(current: CmsAuthorDirectory, page: CmsAuthorDirectory): CmsAuthorDirectory {
        val people = LinkedHashMap<String, CmsAuthor>()
        current.people.forEach { people.putIfAbsent(it.id, it) }
        page.people.forEach { people.putIfAbsent(it.id, it) }
        val reported = listOfNotNull(current.total, page.total).maxOrNull()
        return current.copy(
            people = people.values.toList(),
            total = headcount(reported, people.size),
            pages = maxOf(current.pages, page.pages),
            missing = false,
        )
    }
}

object CmsAuthorRef {
    private const val SPLIT = '\u001f'

    fun pack(id: String, key: String): String {
        val source = id.trim()
        val name = key.trim()
        if (source.isBlank() || source == name) return name
        return "$source$SPLIT$name"
    }

    /** Returns the source id (blank when there is none) and the name used for name lookups. */
    fun unpack(raw: String): Pair<String, String> {
        if (SPLIT !in raw) return "" to raw.trim()
        val parts = raw.split(SPLIT, limit = 2)
        return parts[0].trim() to parts[1].trim()
    }
}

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
