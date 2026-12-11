package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginCapabilities
import com.holyvideo.app.plugin.PluginChannel
import com.holyvideo.app.plugin.PluginChip
import com.holyvideo.app.plugin.PluginDocument
import com.holyvideo.app.plugin.PluginSort

enum class CmsDoorKind { Latest, Ranking, Topics, Tags, Authors }

/** [channel] set means the door pages through that declared channel or shortcut instead of its own method. */
data class CmsDoor(val kind: CmsDoorKind, val label: String, val channel: String = "")

enum class CmsRailKind { Latest, Ranking, Channel }

data class CmsRail(
    val kind: CmsRailKind,
    val id: String,
    val title: String,
    val posts: Boolean = false,
    val sorts: List<PluginSort> = emptyList(),
    val route: String = "",
    val channel: String = "",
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

    /**
     * A ranking shortcut is a declared category key, so the door and rail page
     * through `category` with that key. The `rank` method is used only when no
     * shortcut covers the ranking.
     */
    fun plugin(document: PluginDocument): CmsHomeLayout {
        val shortcut = rankingShortcut(document)
        val caps = document.capabilities.let { it.copy(rankings = it.rankings || shortcut != null) }
        return CmsHomeLayout(doors(caps, shortcut), rails(caps, document.channels, shortcut))
    }

    fun rankingShortcut(document: PluginDocument): PluginChip? = document.shortcuts.firstOrNull {
        it.label.trim() == RANKING || it.id.trim().lowercase() in rankShortcuts
    }

    private val rankShortcuts = setOf("rank", "ranking", "rankings", "hot", "recommend", "api_rank")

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

    fun doors(caps: PluginCapabilities, rankShortcut: PluginChip? = null): List<CmsDoor> = buildList {
        if (caps.home) add(CmsDoor(CmsDoorKind.Latest, LATEST))
        if (rankShortcut != null) {
            add(CmsDoor(CmsDoorKind.Ranking, rankShortcut.label.ifBlank { RANKING }, rankShortcut.id))
        } else if (caps.rankings) {
            add(CmsDoor(CmsDoorKind.Ranking, RANKING))
        }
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

    /** List kind and id a door opens. */
    fun target(door: CmsDoor): Pair<String, String> {
        if (door.channel.isNotBlank()) return "channel" to door.channel
        return door.kind.name.lowercase() to ""
    }

    /** List kind and id a rail previews and opens. */
    fun target(rail: CmsRail): Pair<String, String> {
        if (rail.channel.isNotBlank()) return "channel" to rail.channel
        return rail.kind.name.lowercase() to rail.id
    }

    fun albumReady(page: CmsPage?): Boolean = page?.items?.any { it.name.isNotBlank() } == true

    /** Arrived rails stay in the planned order. A later rail can show before an earlier one. */
    fun visibleRails(order: List<String>, arrived: Set<String>): List<String> {
        return order.filter { it in arrived }
    }

    fun rails(caps: PluginCapabilities, channels: List<PluginChannel>, rankShortcut: PluginChip? = null): List<CmsRail> = buildList {
        if (caps.home) add(CmsRail(CmsRailKind.Latest, "home", LATEST))
        if (rankShortcut != null) {
            add(
                CmsRail(
                    kind = CmsRailKind.Ranking,
                    id = rankShortcut.id,
                    title = rankShortcut.label.ifBlank { RANKING },
                    sorts = rankShortcut.sorts,
                    channel = rankShortcut.id,
                ),
            )
        } else if (caps.rankings) {
            add(CmsRail(CmsRailKind.Ranking, "rank", RANKING))
        }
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

/** Split the doors into rows of equal-width tiles. */
object CmsDoorLayout {
    fun rows(count: Int): List<Int> {
        if (count <= 0) return emptyList()
        if (count <= 2) return listOf(count)
        if (count == 3) return listOf(2, 1)
        val top = count / 2
        return listOf(top, count - top)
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
 * The cover loses opacity into the actual page wash/glass, including custom
 * backgrounds. It ends inside the information card's vertical extent.
 */
object CmsHeroTone {
    const val SHARP_END = 0.62f
    const val CARD_OVERLAP_DP = 24
    const val DISSOLVE_START = 0.42f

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

/**
 * Wait copy for the shared source home. The spinner is the stock indicator.
 * It stays hidden for a short beat so a fast reply never flashes, then the
 * caption changes if the connection is still open. No glass shader here.
 */
/**
 * Home rail previews: load only near the visible window and cap concurrent fetches.
 */
object CmsHomePreviewGate {
    const val INITIAL = 2
    const val AHEAD = 1
    const val MAX_IN_FLIGHT = 2

    fun want(planned: Int, firstRail: Int, lastRail: Int): Set<Int> {
        if (planned <= 0) return emptySet()
        val out = linkedSetOf<Int>()
        for (i in 0 until minOf(INITIAL, planned)) out.add(i)
        if (firstRail >= 0 && lastRail >= firstRail) {
            val from = firstRail.coerceIn(0, planned - 1)
            val to = (lastRail + AHEAD).coerceIn(0, planned - 1)
            for (i in from..to) out.add(i)
        }
        return out
    }
}

object CmsHomeLoading {
    const val APPEAR_MS = 180L
    const val SLOW_MS = 3_000L
    const val FADE_MS = 200
    const val INDICATOR_DP = 38

    const val BUSY = "正在加载"
    const val SLOW = "连接较慢，请稍候"
    const val EMPTY = "资源来自你导入的站点。"

    fun caption(elapsedMs: Long): String = if (elapsedMs >= SLOW_MS) SLOW else BUSY

    fun showFootnote(busy: Boolean, railsEmpty: Boolean, error: String): Boolean {
        if (busy) return false
        if (railsEmpty && error.isNotBlank()) return false
        return true
    }
}
