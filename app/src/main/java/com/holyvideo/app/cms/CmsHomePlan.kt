package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginCapabilities
import com.holyvideo.app.plugin.PluginChannel
import com.holyvideo.app.plugin.PluginDocument
import com.holyvideo.app.plugin.PluginSort

enum class CmsDoorKind { Latest, Ranking, Topics, Tags, Authors }

data class CmsDoor(val kind: CmsDoorKind, val label: String)

enum class CmsRailKind { Latest, Ranking, Channel }

data class CmsRail(
    val kind: CmsRailKind,
    val id: String,
    val title: String,
    val posts: Boolean = false,
    val sorts: List<PluginSort> = emptyList(),
    val route: String = "",
)

data class CmsHomeLayout(val doors: List<CmsDoor>, val rails: List<CmsRail>)

/**
 * Source-home entries. A door or rail is added only when that source can
 * actually serve it. Subscription sites keep the latest list and their
 * categories. They do not grow topic, tag, author, or ranking doors.
 */
object CmsHomePlan {
    const val LATEST = "最近上新"
    const val RANKING = "热门推荐"
    const val TOPICS = "专题"
    const val TAGS = "标签"
    const val AUTHORS = "作者"

    fun plugin(document: PluginDocument): CmsHomeLayout {
        val caps = document.capabilities
        return CmsHomeLayout(doors(caps), rails(caps, document.channels))
    }

    fun subscription(categories: List<CmsCategory>): CmsHomeLayout {
        val rails = buildList {
            add(CmsRail(CmsRailKind.Latest, "home", LATEST))
            categories.forEach { category ->
                if (category.typeId.isBlank() || category.typeName.isBlank()) return@forEach
                add(CmsRail(CmsRailKind.Channel, category.typeId, category.typeName))
            }
        }
        return CmsHomeLayout(listOf(CmsDoor(CmsDoorKind.Latest, LATEST)), rails)
    }

    fun doors(caps: PluginCapabilities): List<CmsDoor> = buildList {
        if (caps.home) add(CmsDoor(CmsDoorKind.Latest, LATEST))
        if (caps.rankings) add(CmsDoor(CmsDoorKind.Ranking, RANKING))
        if (caps.topics) add(CmsDoor(CmsDoorKind.Topics, TOPICS))
        if (caps.tags) add(CmsDoor(CmsDoorKind.Tags, TAGS))
        if (caps.authors) add(CmsDoor(CmsDoorKind.Authors, AUTHORS))
    }

    /**
     * Topics is shown when the manifest says so. When the flag is omitted and
     * categories exist, the home may probe the topic list and add the door only
     * if albums come back. An explicit false does not probe.
     */
    fun topicsProbe(caps: PluginCapabilities): Boolean {
        return caps.categories && !caps.topics && !caps.topicsDeclared
    }

    fun withTopics(doors: List<CmsDoor>): List<CmsDoor> {
        if (doors.any { it.kind == CmsDoorKind.Topics }) return doors
        val door = CmsDoor(CmsDoorKind.Topics, TOPICS)
        val at = doors.indexOfFirst { it.kind == CmsDoorKind.Tags || it.kind == CmsDoorKind.Authors }
        if (at < 0) return doors + door
        return doors.toMutableList().apply { add(at, door) }
    }

    fun albumReady(page: CmsPage?): Boolean = page?.items?.any { it.name.isNotBlank() } == true

    fun rails(caps: PluginCapabilities, channels: List<PluginChannel>): List<CmsRail> = buildList {
        if (caps.home) add(CmsRail(CmsRailKind.Latest, "home", LATEST))
        if (caps.rankings) add(CmsRail(CmsRailKind.Ranking, "rank", RANKING))
        channels.forEach { channel ->
            if (channel.id.isBlank() || channel.label.isBlank()) return@forEach
            add(
                CmsRail(
                    kind = CmsRailKind.Channel,
                    id = channel.id,
                    title = channel.label,
                    posts = channel.posts,
                    sorts = channel.sorts,
                    route = channel.route,
                ),
            )
        }
    }

    /** A page of named records with no picture is a directory, not a poster rail. */
    fun videoList(page: CmsPage): Boolean {
        return page.items.any { item ->
            item.pic.isNotBlank() || item.pics.isNotEmpty() || item.playUrl.isNotBlank() || item.playFrom.isNotBlank()
        }
    }
}

/**
 * Door tiles. Five doors use two equal tiles, then one equal tile beside two half tiles.
 * Any smaller set is split into even rows so a missing door does not leave a narrow tile on the left.
 */
object CmsDoorLayout {
    fun rows(count: Int): List<List<Int>> {
        if (count <= 0) return emptyList()
        if (count == 5) return listOf(listOf(1, 1), listOf(2, 1, 1))
        if (count <= 2) return listOf(List(count) { 1 })
        if (count == 3) return listOf(listOf(1, 1), listOf(1))
        val top = count / 2
        return listOf(List(top) { 1 }, List(count - top) { 1 })
    }
}

/** Horizontal preview rail. About 2.25 cards stay in the viewport. */
object CmsShelf {
    const val VISIBLE = 2.25f
    const val PREVIEW = 12

    fun cardWidthDp(viewportDp: Float, spacingDp: Float): Float {
        if (viewportDp <= 0f) return 0f
        return ((viewportDp - spacingDp.coerceAtLeast(0f)) / VISIBLE).coerceAtLeast(1f)
    }
}

/**
 * Detail cover dissolves into the theme page color supplied by the caller.
 * The sharp cover ends where the glass card begins. Live blur is the
 * render-effect path only. Glass sampling is a different API and is not used here.
 */
object CmsHeroTone {
    const val SHARP_END = 0.62f
    const val LIGHT: Int = 0xFFF3F5F8.toInt()
    const val DARK: Int = 0xFF07080C.toInt()

    fun argb(dark: Boolean): Int = if (dark) DARK else LIGHT

    fun usesLiveBlur(renderEffectSupported: Boolean): Boolean = renderEffectSupported
}

/** Episode ranges on the detail page. One window is twenty episodes. */
object CmsEpisodeWindows {
    const val SIZE = 20

    fun ranges(count: Int): List<IntRange> {
        if (count <= 0) return emptyList()
        val out = ArrayList<IntRange>()
        var start = 0
        while (start < count) {
            val end = (start + SIZE - 1).coerceAtMost(count - 1)
            out += start..end
            start += SIZE
        }
        return out
    }

    fun indexFor(episodeIndex: Int, count: Int): Int {
        if (count <= 0) return 0
        return episodeIndex.coerceIn(0, count - 1) / SIZE
    }

    fun label(range: IntRange): String = "${range.first + 1}-${range.last + 1}"
}

/** Toolbar actions for a source page. Busy states disable an item; they do not rename it. */
object CmsSourceMenu {
    val sourceActions: List<String> = listOf("线路", "镜像", "更新", "刷新")
    val refreshOnly: List<String> = listOf("刷新")

    fun labels(plugin: Boolean, kind: String, authorDirectory: Boolean, tagDirectory: Boolean): List<String> {
        val narrow = !plugin || kind == "ranking" || authorDirectory || tagDirectory
        return if (narrow) refreshOnly else sourceActions
    }
}

/** One route id carries both topic fields when they differ. */
object CmsTopicRef {
    private const val SPLIT = '\u001f'

    fun pack(id: String, slug: String): String {
        val topic = id.trim()
        val alias = slug.trim()
        if (topic.isBlank()) return alias
        if (alias.isBlank() || alias == topic) return topic
        return "$topic$SPLIT$alias"
    }

    fun unpack(raw: String): Pair<String, String> {
        val parts = raw.split(SPLIT, limit = 2)
        val topic = parts[0].trim()
        val slug = parts.getOrNull(1)?.trim().orEmpty().ifBlank { topic }
        return topic to slug
    }
}
