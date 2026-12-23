package com.holyvideo.app.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.holyvideo.app.shell.CmsPane
import com.holyvideo.app.shell.CmsPanes
import com.holyvideo.app.shell.MotionPace
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPage
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.shell.cmsDetailFrames
import com.holyvideo.app.shell.cmsListPlace
import com.holyvideo.app.shell.cmsListRoute
import com.holyvideo.app.ui.LibraryViewModel
import kotlinx.coroutines.flow.first

/**
 * List layers on the existing page slide.
 * Source to a list slides in. Replacing a list slides the new one over the old,
 * then drops the old one so back still returns to the source home.
 * A list opened from a detail appears under the detail's own exit, and a return
 * to that detail is the detail slide, not a second list slide.
 */
@Composable
internal fun CmsListSlides(place: ShellPlace, library: LibraryViewModel) {
    val animator = rememberAnimatorScale()
    var panes by remember { mutableStateOf(emptyList<CmsPane>()) }
    var places by remember { mutableStateOf(mapOf<String, ShellPlace>()) }
    var prior by remember { mutableStateOf(place) }
    var ready by remember { mutableStateOf(false) }
    var composed by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(place) {
        if (!ready) {
            ready = true
            prior = place
            val route = cmsListRoute(place)
            if (route != null) {
                panes = CmsPanes.snap(route)
                places = mapOf(route to cmsListPlace(place))
            }
            return@LaunchedEffect
        }
        val previous = prior
        prior = place
        val nextRoute = cmsListRoute(place)
        val prevRoute = cmsListRoute(previous)
        when {
            nextRoute != null && nextRoute == prevRoute -> {
                if (place.page == ShellPage.CmsList) places = places + (nextRoute to place)
            }
            nextRoute == null && place.page == ShellPage.CmsSource && panes.any { it.visible } -> {
                panes = CmsPanes.dismissAll(panes)
                if (animator > 0f) kotlinx.coroutines.delay(MotionPace.pageTweenMs(260).toLong())
                panes = emptyList()
                places = emptyMap()
                composed = emptySet()
            }
            nextRoute == null -> {
                panes = emptyList()
                places = emptyMap()
                composed = emptySet()
            }
            previous.page == ShellPage.CmsDetail && place.page == ShellPage.CmsList -> {
                panes = CmsPanes.snap(nextRoute)
                places = mapOf(nextRoute to place)
            }
            animator <= 0f -> {
                panes = CmsPanes.snap(nextRoute)
                places = mapOf(nextRoute to cmsListPlace(place))
            }
            else -> {
                val covered = panes.filter { it.visible && it.key != nextRoute }.map { it.key }.toSet()
                places = places + (nextRoute to cmsListPlace(place))
                composed = composed - nextRoute
                panes = CmsPanes.stage(panes.filter { it.visible || it.key == nextRoute }, nextRoute)
                snapshotFlow { composed }.first { nextRoute in it }
                panes = CmsPanes.show(panes, nextRoute)
                if (covered.isNotEmpty()) {
                    kotlinx.coroutines.delay(MotionPace.pageTweenMs(320).toLong())
                    if (cmsListRoute(prior) == nextRoute) {
                        panes = CmsPanes.drop(panes, covered)
                        places = places.filterKeys { it !in covered }
                        composed = composed - covered
                    }
                }
            }
        }
    }
    val top = panes.lastOrNull { it.visible }?.key
    panes.forEach { pane ->
        val shown = places[pane.key] ?: return@forEach
        key(pane.key) {
            CatalogPageSlide(
                visible = pane.visible,
                animate = pane.animate,
                onReady = { if (pane.key !in composed) composed = composed + pane.key },
            ) {
                CmsSourceScreen(
                    library = library,
                    place = shown,
                    showPanels = place.page == ShellPage.CmsList && pane.key == top,
                    onBack = { library.requestPlace(ShellNavigation.back(shown) ?: shown) },
                    onOpenDetail = { vodId, title, pic, stream ->
                        library.requestPlace(ShellNavigation.openCmsDetail(shown, vodId, title, pic, stream))
                    },
                    onOpenList = { kind, id, title ->
                        library.requestPlace(ShellNavigation.openCmsList(shown, kind, id, title))
                    },
                    onOpenFavorites = {
                        library.requestPlace(ShellNavigation.openDramaSpace(shown, com.holyvideo.app.cms.DramaSpaceStore.FOCUS_FAVORITES))
                    },
                    onOpenHistory = {
                        library.requestPlace(ShellNavigation.openDramaSpace(shown, com.holyvideo.app.cms.DramaSpaceStore.FOCUS_HISTORY))
                    },
                    onContinueWatch = {
                        library.requestPlace(ShellNavigation.openDramaSpace(shown, com.holyvideo.app.cms.DramaSpaceStore.FOCUS_HISTORY))
                    },
                )
            }
        }
    }
}

/**
 * One slide layer per detail frame. Opening another detail slides it over the
 * previous one. Back slides the top frame away and leaves the one under it.
 */
@Composable
internal fun CmsDetailSlides(place: ShellPlace, library: LibraryViewModel) {
    val animator = rememberAnimatorScale()
    var panes by remember { mutableStateOf(emptyList<CmsPane>()) }
    var places by remember { mutableStateOf(mapOf<String, ShellPlace>()) }
    var ready by remember { mutableStateOf(false) }
    var composed by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(place) {
        val frames = cmsDetailFrames(place)
        if (!ready) {
            ready = true
            panes = frames.map { (key, _) -> CmsPane(key, visible = true, animate = false) }
            places = frames.toMap()
            return@LaunchedEffect
        }
        if (frames.isEmpty()) {
            if (panes.any { it.visible }) {
                panes = CmsPanes.dismissAll(panes)
                if (animator > 0f) kotlinx.coroutines.delay(MotionPace.pageTweenMs(260).toLong())
                panes = emptyList()
                places = emptyMap()
                composed = emptySet()
            } else {
                panes = emptyList()
                places = emptyMap()
                composed = emptySet()
            }
            return@LaunchedEffect
        }
        val keep = frames.map { it.first }.toSet()
        val known = panes.map { it.key }.toSet()
        val newcomers = frames.map { it.first }.filter { it !in known }
        places = places + frames.toMap()
        panes = panes.map { pane ->
            if (pane.key in keep) pane.copy(visible = true) else pane.copy(visible = false, animate = true)
        }
        if (animator <= 0f) {
            panes = frames.map { (key, _) -> CmsPane(key, visible = true, animate = false) }
            places = frames.toMap()
            return@LaunchedEffect
        }
        composed = composed - newcomers.toSet()
        newcomers.forEach { key -> panes = CmsPanes.stage(panes, key) }
        if (newcomers.isNotEmpty()) {
            snapshotFlow { composed }.first { readyKeys -> newcomers.all { it in readyKeys } }
            newcomers.forEach { key -> panes = CmsPanes.show(panes, key) }
        }
        if (panes.any { !it.visible }) {
            kotlinx.coroutines.delay(MotionPace.pageTweenMs(260).toLong())
            val leaving = panes.filter { !it.visible }.map { it.key }.toSet()
            panes = panes.filter { it.visible }
            places = places.filterKeys { it !in leaving }
            composed = composed - leaving
        }
    }
    panes.forEach { pane ->
        val shown = places[pane.key] ?: return@forEach
        key(pane.key) {
            CatalogPageSlide(
                visible = pane.visible,
                animate = pane.animate,
                onReady = { if (pane.key !in composed) composed = composed + pane.key },
            ) {
                CmsDetailScreen(
                    library = library,
                    place = shown,
                    onBack = { library.requestPlace(ShellNavigation.back(shown) ?: shown) },
                    onOpenTag = { tag ->
                        library.requestPlace(ShellNavigation.openCmsList(shown, "tag", tag, tag))
                    },
                    onOpenDetail = { vodId, title, pic, stream ->
                        library.requestPlace(ShellNavigation.openCmsDetail(shown, vodId, title, pic, stream))
                    },
                    onSwitchSeason = { vodId, title, pic, stream ->
                        library.requestPlace(ShellNavigation.switchCmsDetail(shown, vodId, title, pic, stream))
                    },
                )
            }
        }
    }
}
