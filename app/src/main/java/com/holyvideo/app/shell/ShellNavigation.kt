package com.holyvideo.app.shell

/**
 * Which main tab is showing, and whether a subpage covers it.
 * The player view stays attached; this only decides what is drawn above it.
 */
enum class MainTab { Play, Resources, Settings }

enum class ShellPage { Root, Theme, Import, About, CmsSource, CmsList, CmsDetail, CmsDramaSpace }

data class CmsFrame(val vodId: String, val title: String, val pic: String, val stream: String = "")

fun packCmsFrames(frames: List<CmsFrame>): String {
    return frames.joinToString("\u001e") { frame ->
        listOf(frame.vodId, frame.title, frame.pic, frame.stream).joinToString("\u001f") { part ->
            part.replace("\\", "\\\\").replace("\u001f", " ").replace("\u001e", " ")
        }
    }
}

fun unpackCmsFrames(raw: String): List<CmsFrame> {
    if (raw.isBlank()) return emptyList()
    return raw.split('\u001e').mapNotNull { row ->
        val parts = row.split('\u001f')
        if (parts.size < 3 || parts[0].isBlank()) return@mapNotNull null
        CmsFrame(parts[0], parts[1], parts[2], parts.getOrNull(3).orEmpty())
    }
}

data class ShellPlace(
    val tab: MainTab = MainTab.Play,
    val page: ShellPage = ShellPage.Root,
    val cmsCatalogId: String = "",
    val cmsVodId: String = "",
    val cmsTitle: String = "",
    val cmsPic: String = "",
    val cmsBack: List<CmsFrame> = emptyList(),
    val cmsStream: String = "",
    val cmsListKind: String = "",
    val cmsListId: String = "",
    val cmsListTitle: String = "",
)

object ShellNavigation {
    val tabs: List<MainTab> = listOf(MainTab.Play, MainTab.Resources, MainTab.Settings)

    fun label(tab: MainTab): String = when (tab) {
        MainTab.Play -> "播放"
        MainTab.Resources -> "资源"
        MainTab.Settings -> "设置"
    }

    fun select(tab: MainTab): ShellPlace = ShellPlace(tab, ShellPage.Root)

    /**
     * A bar or pager selection on the root.
     * Import and theme own the route until they close. A selection that
     * arrives because the bar was removed must not replace them.
     */
    fun switchTab(place: ShellPlace, tab: MainTab): ShellPlace? {
        if (place.page != ShellPage.Root) return null
        if (place.tab == tab) return null
        return select(tab)
    }

    fun openTheme(): ShellPlace = ShellPlace(MainTab.Settings, ShellPage.Theme)

    fun openImport(): ShellPlace = ShellPlace(MainTab.Resources, ShellPage.Import)

    fun openAbout(): ShellPlace = ShellPlace(MainTab.Settings, ShellPage.About)

    fun openCms(catalogId: String): ShellPlace = ShellPlace(
        tab = MainTab.Resources,
        page = ShellPage.CmsSource,
        cmsCatalogId = catalogId,
    )

    fun openCmsList(place: ShellPlace, kind: String, id: String, title: String): ShellPlace {
        return place.copy(
            tab = MainTab.Resources,
            page = ShellPage.CmsList,
            cmsListKind = kind,
            cmsListId = id,
            cmsListTitle = title,
        )
    }

    fun openDramaSpace(place: ShellPlace, focus: String = "history"): ShellPlace {
        return place.copy(
            tab = MainTab.Resources,
            page = ShellPage.CmsDramaSpace,
            cmsListKind = focus,
            cmsListId = "",
            cmsListTitle = "",
            cmsVodId = "",
            cmsTitle = "",
            cmsPic = "",
            cmsStream = "",
            cmsBack = emptyList(),
        )
    }

    fun openCmsDetail(place: ShellPlace, vodId: String, title: String, pic: String, stream: String = ""): ShellPlace {
        val back = if (place.page == ShellPage.CmsDetail && place.cmsVodId.isNotBlank() && place.cmsVodId != vodId) {
            place.cmsBack + CmsFrame(place.cmsVodId, place.cmsTitle, place.cmsPic, place.cmsStream)
        } else {
            place.cmsBack
        }
        return place.copy(
            tab = MainTab.Resources,
            page = ShellPage.CmsDetail,
            cmsVodId = vodId,
            cmsTitle = title,
            cmsPic = pic,
            cmsBack = back,
            cmsStream = stream,
        )
    }

    /**
     * Switch the current detail to another season in place: the previous detail
     * is not pushed onto the back stack, so repeatedly switching seasons does
     * not stack playback/detail pages.
     */
    fun switchCmsDetail(place: ShellPlace, vodId: String, title: String, pic: String, stream: String = ""): ShellPlace {
        if (place.page != ShellPage.CmsDetail || place.cmsVodId.isBlank()) {
            return openCmsDetail(place, vodId, title, pic, stream)
        }
        return place.copy(
            tab = MainTab.Resources,
            page = ShellPage.CmsDetail,
            cmsVodId = vodId,
            cmsTitle = title,
            cmsPic = pic,
            cmsStream = stream,
        )
    }

    /**
     * Subpages return to their parent. A title detail returns to the source home.
     * Resources and settings return to playback.
     * Playback itself is the root, so the activity can finish.
     */
    fun back(place: ShellPlace): ShellPlace? = when (place.page) {
        ShellPage.CmsDramaSpace -> place.copy(
            page = ShellPage.CmsSource,
            cmsListKind = "",
            cmsListId = "",
            cmsListTitle = "",
            cmsVodId = "",
            cmsTitle = "",
            cmsPic = "",
            cmsStream = "",
            cmsBack = emptyList(),
        )
        ShellPage.CmsDetail -> {
            val previous = place.cmsBack.lastOrNull()
            if (previous != null) {
                place.copy(
                    page = ShellPage.CmsDetail,
                    cmsVodId = previous.vodId,
                    cmsTitle = previous.title,
                    cmsPic = previous.pic,
                    cmsStream = previous.stream,
                    cmsBack = place.cmsBack.dropLast(1),
                )
            } else if (
                place.cmsListKind == "favorites" ||
                place.cmsListKind == "history"
            ) {
                place.copy(
                    page = ShellPage.CmsDramaSpace,
                    cmsVodId = "",
                    cmsTitle = "",
                    cmsPic = "",
                    cmsStream = "",
                    cmsBack = emptyList(),
                )
            } else if (place.cmsListKind.isNotBlank()) {
                place.copy(
                    page = ShellPage.CmsList,
                    cmsVodId = "",
                    cmsTitle = "",
                    cmsPic = "",
                    cmsStream = "",
                    cmsBack = emptyList(),
                )
            } else {
                place.copy(
                    page = ShellPage.CmsSource,
                    cmsVodId = "",
                    cmsTitle = "",
                    cmsPic = "",
                    cmsStream = "",
                    cmsBack = emptyList(),
                )
            }
        }
        ShellPage.CmsList -> if (place.cmsVodId.isNotBlank()) {
            place.copy(
                page = ShellPage.CmsDetail,
                cmsListKind = "",
                cmsListId = "",
                cmsListTitle = "",
            )
        } else {
            place.copy(
                page = ShellPage.CmsSource,
                cmsListKind = "",
                cmsListId = "",
                cmsListTitle = "",
            )
        }
        ShellPage.Root -> if (place.tab != MainTab.Play) ShellPlace(MainTab.Play) else null
        else -> ShellPlace(place.tab)
    }

    fun showBar(
        place: ShellPlace,
        landscape: Boolean,
        chromeVisible: Boolean,
        keyboardOpen: Boolean,
    ): Boolean {
        if (landscape || keyboardOpen) return false
        if (place.page != ShellPage.Root) return false
        if (place.tab == MainTab.Play && !chromeVisible) return false
        return true
    }

    /**
     * Seek bar and the side rail use this as their bottom inset.
     * A visible playback bar already includes the system nav padding, so it
     * replaces that inset instead of being added twice.
     */
    fun playbackBottomInset(systemBottomPx: Int, barHeightPx: Int, barCoversPlayback: Boolean): Int {
        return if (barCoversPlayback && barHeightPx > 0) barHeightPx else systemBottomPx.coerceAtLeast(0)
    }

    fun barCoversPlayback(place: ShellPlace, barVisible: Boolean): Boolean {
        return barVisible && place.tab == MainTab.Play
    }

    /** Content under the bar, in px, after the page has already padded for the system nav. */
    fun pageExtraBottomPx(systemBottomPx: Int, barHeightPx: Int, barVisible: Boolean): Int {
        if (!barVisible || barHeightPx <= 0) return 0
        return (barHeightPx - systemBottomPx.coerceAtLeast(0)).coerceAtLeast(0)
    }

    /**
     * Bottom clearance for Resources/Settings while they stay composed under a
     * slide overlay. Zeroing this when the bar hides for About/Theme/Import
     * shrinks the scroll content and clamps [androidx.compose.foundation.ScrollState],
     * so the list jumps down on return.
     */
    fun rootPagerExtraBottomPx(
        place: ShellPlace,
        barVisible: Boolean,
        measuredPx: Int,
        heldPx: Int,
    ): Int {
        if (place.tab == MainTab.Play) return 0
        if (barVisible) return if (measuredPx > 0) measuredPx else heldPx.coerceAtLeast(0)
        if (place.page != ShellPage.Root) return heldPx.coerceAtLeast(0)
        return 0
    }
}

/**
 * Floating capsule geometry.
 *
 * A four-tab reference bar keeps each item at least [ITEM_DP], plus a fixed
 * [INNER_DP] inset on each side of the capsule and [SIDE_DP] outside it.
 * This app has three tabs. Each tab uses that same item width, the inner
 * inset stays 4dp, and the shorter capsule is centered. Item width shrinks
 * only when the four-tab bar would no longer fit, or when a label is wider
 * than the floor and the screen cannot hold it. The inner inset is not scaled
 * by the tab count.
 */
object FloatingBarSpec {
    const val SIDE_DP = 28
    const val CAPSULE_DP = 64
    const val INNER_DP = 4
    const val ITEM_DP = 76
    const val REFERENCE_TABS = 4
    const val ICON_DP = 24
    const val LABEL_SP = 11
    const val LABEL_LINE_SP = 14
    const val LABEL_GAP_DP = 1
    const val PILL_DP = 56
    const val BOTTOM_GAP_DP = 8
    const val BOTTOM_GAP_WITHOUT_NAV_DP = 28

    fun bottomGapDp(navigationInsetDp: Int): Int {
        return if (navigationInsetDp > 0) BOTTOM_GAP_DP else BOTTOM_GAP_WITHOUT_NAV_DP
    }

    /** Item width of the four-tab reference bar on a screen [availableDp] wide. */
    fun referenceItemDp(availableDp: Float, contentMinDp: Float = 0f): Float {
        val floor = maxOf(ITEM_DP.toFloat(), contentMinDp)
        val reserved = SIDE_DP * 2f + INNER_DP * 2f
        val wanted = floor * REFERENCE_TABS + INNER_DP * 2f + SIDE_DP * 2f
        if (availableDp >= wanted) return floor
        val content = (availableDp - reserved).coerceAtLeast(0f)
        return content / REFERENCE_TABS
    }

    fun metrics(tabCount: Int, availableDp: Float, contentMinDp: Float = 0f): CapsuleMetrics {
        val count = tabCount.coerceAtLeast(1)
        val inner = INNER_DP.toFloat()
        val available = availableDp.coerceAtLeast(0f)
        if (available <= inner * 2f) {
            return CapsuleMetrics(itemDp = 0f, innerDp = inner, capsuleDp = available, sideDp = 0f)
        }
        var item = referenceItemDp(available, contentMinDp)
        var capsule = item * count + inner * 2f
        if (capsule > available) {
            item = ((available - inner * 2f) / count).coerceAtLeast(0f)
            capsule = item * count + inner * 2f
        }
        val side = ((available - capsule) / 2f).coerceAtLeast(0f)
        return CapsuleMetrics(item, inner, capsule, side)
    }
}

data class CapsuleMetrics(
    val itemDp: Float,
    val innerDp: Float,
    val capsuleDp: Float,
    val sideDp: Float,
)

/**
 * Wide capsule used when the mini bar is off.
 * The numbers match the official bar's size and placement: minimum height 54,
 * 12dp outside each side, 8dp inside, a 48dp pill that overhangs its slot by
 * 5dp, a 25dp icon, and an 11dp label (16dp when the font scale is at least 1.6).
 * The motion stays on the self-built bar. This object only picks the geometry.
 */
object DockedBarSpec {
    const val SIDE_DP = 12
    const val CAPSULE_DP = 54
    const val INNER_DP = 8
    const val ICON_DP = 25
    const val LABEL_DP = 11
    const val LARGE_LABEL_DP = 16
    const val LARGE_FONT_SCALE = 1.6f
    const val LABEL_LINE_DP = 14
    const val LARGE_LABEL_LINE_DP = 20

    /** 1.6 以下保持 11dp，达到 1.6 才放大。中间字号不另做冻结。 */
    fun labelDp(fontScale: Float): Int {
        return if (fontScale >= LARGE_FONT_SCALE) LARGE_LABEL_DP else LABEL_DP
    }

    fun labelLineDp(fontScale: Float): Int {
        return if (fontScale >= LARGE_FONT_SCALE) LARGE_LABEL_LINE_DP else LABEL_LINE_DP
    }
    const val LABEL_GAP_DP = 1
    const val PILL_DP = 48
    const val OVERHANG_DP = 5

    fun metrics(tabCount: Int, availableDp: Float): CapsuleMetrics {
        val count = tabCount.coerceAtLeast(1)
        val inner = INNER_DP.toFloat()
        val side = SIDE_DP.toFloat()
        val available = availableDp.coerceAtLeast(0f)
        val capsule = (available - side * 2f).coerceAtLeast(0f)
        val item = if (capsule <= inner * 2f) 0f else ((capsule - inner * 2f) / count).coerceAtLeast(0f)
        return CapsuleMetrics(item, inner, item * count + inner * 2f, side)
    }
}

/**
 * Leaving the playback tab pauses. Coming back resumes only when this tab
 * change was what paused, and the user had not already paused.
 */
object TabPlayback {
    fun pauseForTab(userPaused: Boolean): Boolean = !userPaused

    fun shouldResume(userPaused: Boolean, pausedByTab: Boolean): Boolean = pausedByTab && !userPaused
}
