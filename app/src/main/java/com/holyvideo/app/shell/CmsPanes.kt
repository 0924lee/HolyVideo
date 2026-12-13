package com.holyvideo.app.shell

/**
 * Visual layers for the catalog page slide. This does not change [ShellNavigation].
 * A pane is composed hidden first so the existing enter transition can run,
 * then shown. Dropping a pane removes it without an exit.
 */
internal data class CmsPane(
    val key: String,
    val visible: Boolean,
    val animate: Boolean,
)

internal object CmsPanes {
    fun stage(panes: List<CmsPane>, key: String): List<CmsPane> {
        if (panes.any { it.key == key }) return panes
        return panes + CmsPane(key, visible = false, animate = true)
    }

    fun show(panes: List<CmsPane>, key: String): List<CmsPane> {
        return panes.map { pane ->
            if (pane.key == key) pane.copy(visible = true, animate = true) else pane
        }
    }

    fun snap(key: String): List<CmsPane> = listOf(CmsPane(key, visible = true, animate = false))

    fun drop(panes: List<CmsPane>, keys: Set<String>): List<CmsPane> {
        if (keys.isEmpty()) return panes
        return panes.filterNot { it.key in keys }
    }

    fun dismissAll(panes: List<CmsPane>): List<CmsPane> {
        return panes.map { it.copy(visible = false, animate = true) }
    }
}

/** List route while that list is on screen or sitting under a detail opened from it. */
internal fun cmsListRoute(place: ShellPlace): String? {
    val dramaFocus = place.cmsListKind == "favorites" || place.cmsListKind == "history"
    val listed = place.page == ShellPage.CmsList ||
        (place.page == ShellPage.CmsDetail && place.cmsListKind.isNotBlank() && !dramaFocus)
    if (!listed) return null
    return listOf(place.cmsCatalogId, place.cmsListKind, place.cmsListId, place.cmsListTitle)
        .joinToString("\u0001")
}

/** The list screen's own place. Detail fields that belong to a covered detail stay for back. */
internal fun cmsListPlace(place: ShellPlace): ShellPlace {
    return if (place.page == ShellPage.CmsList) place else place.copy(page = ShellPage.CmsList)
}

/** Source home kept under a list or detail so those layers can slide off it. */
internal fun cmsHomePlace(place: ShellPlace): ShellPlace = place.copy(
    page = ShellPage.CmsSource,
    cmsVodId = "",
    cmsTitle = "",
    cmsPic = "",
    cmsStream = "",
    cmsBack = emptyList(),
    cmsListKind = "",
    cmsListId = "",
    cmsListTitle = "",
)

/**
 * The source layer stays up while it slides away.
 * Back has already switched to the resource root and cleared the catalog id,
 * so the exit keeps the place it is leaving.
 */
internal fun cmsSourceLayerPlace(open: Boolean, current: ShellPlace, held: ShellPlace): ShellPlace {
    return if (open) current else held
}

/**
 * A reload needs the catalog row. An empty id, or a missing row that would
 * make a plugin look like a subscription, must not start a request.
 */
internal fun cmsSourceCanLoad(catalogId: String, catalogPresent: Boolean): Boolean {
    return catalogId.isNotBlank() && catalogPresent
}

/** Oldest frame first, then the detail that is open. Each place is frozen for that frame. */
internal fun cmsDetailFrames(place: ShellPlace): List<Pair<String, ShellPlace>> {
    if (place.page != ShellPage.CmsDetail || place.cmsVodId.isBlank()) return emptyList()
    val frames = place.cmsBack + CmsFrame(place.cmsVodId, place.cmsTitle, place.cmsPic, place.cmsStream)
    return frames.mapIndexed { index, frame ->
        val key = "$index\u0000${frame.vodId}\u0000${frame.stream}"
        key to place.copy(
            page = ShellPage.CmsDetail,
            cmsVodId = frame.vodId,
            cmsTitle = frame.title,
            cmsPic = frame.pic,
            cmsStream = frame.stream,
            cmsBack = frames.take(index),
        )
    }
}
