package com.holyvideo.app.ui.compose

import android.graphics.Bitmap
import android.graphics.Shader
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.plugin.PluginCover
import com.holyvideo.app.plugin.PluginCoverImages
import com.holyvideo.app.cms.CmsCategory
import com.holyvideo.app.cms.CmsDetailPrefetch
import com.holyvideo.app.cms.CmsDoor
import com.holyvideo.app.cms.CmsDoorKind
import com.holyvideo.app.cms.CmsEpisodeWindows
import com.holyvideo.app.cms.CmsHeroTone
import com.holyvideo.app.cms.CmsAuthor
import com.holyvideo.app.cms.CmsAuthorDirectory
import com.holyvideo.app.cms.CmsDoorLayout
import com.holyvideo.app.cms.CmsHomeLayout
import com.holyvideo.app.cms.CmsHomeLoading
import com.holyvideo.app.cms.CmsHomePlan
import com.holyvideo.app.cms.CmsHomePreviewGate
import com.holyvideo.app.cms.CmsTagDirectory
import com.holyvideo.app.cms.CmsListCopy
import com.holyvideo.app.cms.CmsPage
import com.holyvideo.app.cms.CmsRail
import com.holyvideo.app.cms.CmsRailKind
import com.holyvideo.app.cms.CmsShelf
import com.holyvideo.app.cms.CmsWatch
import com.holyvideo.app.plugin.PluginChannel
import com.holyvideo.app.plugin.PluginRoutes
import com.holyvideo.app.plugin.PluginSort
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.ShellPage
import com.holyvideo.app.cms.CmsChipReveal
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsItem
import com.holyvideo.app.cms.CmsMotionClock
import com.holyvideo.app.cms.CmsPlayPreheat
import com.holyvideo.app.cms.CmsPlaybackSession
import com.holyvideo.app.cms.CmsPlayerActivity
import com.holyvideo.app.cms.CmsPlayerGestures
import com.holyvideo.app.cms.CmsEpisodeGrid
import com.holyvideo.app.cms.CmsProbe
import com.holyvideo.app.cms.CmsPosterCopy
import com.holyvideo.app.cms.CmsPosterFrame
import com.holyvideo.app.cms.CmsQuery
import com.holyvideo.app.cms.CmsSeasons
import com.holyvideo.app.cms.CmsSortChoice
import com.holyvideo.app.cms.CmsSearchHistory
import com.holyvideo.app.cms.CmsSearchMerge
import com.holyvideo.app.cms.CmsSessions
import com.holyvideo.app.cms.CmsSheetChrome
import com.holyvideo.app.cms.CmsSourceGrid
import com.holyvideo.app.cms.CmsSourceInset
import com.holyvideo.app.cms.CmsSourceMenu
import com.holyvideo.app.cms.CmsTopicRef
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.shell.cmsSourceCanLoad
import com.holyvideo.app.ui.LibraryViewModel
import com.holyvideo.app.ui.PluginSheet
import com.holyvideo.app.ui.PluginPreviewUi
import com.holyvideo.app.ui.SubscriptionPreviewUi
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRenderEffectSupported
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun CmsSourceScreen(
    library: LibraryViewModel,
    place: ShellPlace,
    onBack: () -> Unit,
    onOpenDetail: (String, String, String, String) -> Unit,
    onOpenList: (String, String, String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    onContinueWatch: () -> Unit,
    showPanels: Boolean = true,
) {
    val catalogId = place.cmsCatalogId
    val listing = place.page == ShellPage.CmsList ||
        (place.page == ShellPage.CmsDetail && place.cmsListKind.isNotBlank())
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    val libraryState by library.ui.collectAsStateWithLifecycle()
    val catalog = libraryState.catalogs.firstOrNull { it.id == catalogId }
    val catalogReady = catalog != null
    val plugin = catalog?.sourcePlatform == "plugin"
    val title = catalog?.displayTitle() ?: "订阅"
    val previews = libraryState.coverPreviews != false
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var searchFocused by remember { mutableStateOf(false) }
    // False until this search's page-1 flow finishes, including the network refresh after a cache hit.
    var searchSettled by remember { mutableStateOf(true) }
    var historyWords by remember(catalogId) { mutableStateOf<List<String>>(emptyList()) }
    var hotTitles by remember(catalogId) { mutableStateOf<List<String>>(emptyList()) }
    var hotOffset by remember(catalogId) { mutableIntStateOf(0) }
    var doors by remember { mutableStateOf<List<CmsDoor>>(emptyList()) }
    var rails by remember { mutableStateOf<List<CmsRailRow>>(emptyList()) }
    var rows by remember { mutableStateOf<List<CmsItem>>(emptyList()) }
    var names by remember { mutableStateOf<List<String>>(emptyList()) }
    var sorts by remember { mutableStateOf<List<PluginSort>>(emptyList()) }
    var sortKey by remember(catalogId, place.cmsListKind, place.cmsListId) { mutableStateOf("") }
    var page by remember { mutableIntStateOf(1) }
    var pageCount by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var plannedRails by remember { mutableStateOf<List<CmsRail>>(emptyList()) }
    var homeVerifyHalt by remember { mutableStateOf(false) }
    val homePreviewHalt = remember(catalogId, refresh) { java.util.concurrent.atomic.AtomicBoolean(false) }
    var sourceMenu by remember { mutableStateOf(false) }
    val sourceMenuAnchor = rememberGlassPopupAnchor()
    var searchFallback by remember { mutableStateOf(false) }
    var authorCatalog by remember { mutableStateOf(CmsAuthorDirectory()) }
    var tagCatalog by remember { mutableStateOf(CmsTagDirectory()) }
    var directoryQuery by remember { mutableStateOf("") }
    // Tag directory: the tag opened last keeps the design's selected capsule when the user comes back.
    var openedTag by remember(catalogId) { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val homeList = rememberLazyListState()
    val authorList = rememberLazyListState()
    val tagList = rememberLazyListState()
    val density = LocalDensity.current
    val motion = CmsMotionClock.contentMs(rememberAnimatorScale())
    val listFade = remember { Animatable(0f) }
    val homeScope = rememberCoroutineScope()
    LaunchedEffect(catalogId, submitted, place.cmsListKind, refresh) {
        listFade.snapTo(0f)
    }
    LaunchedEffect(loading, rows, error) {
        if (loading) return@LaunchedEffect
        if (motion == 0) listFade.snapTo(1f) else listFade.animateTo(1f, tween(motion))
    }
    val sheet by library.pluginSheet.collectAsStateWithLifecycle()
    val updating by library.pluginUpdating.collectAsStateWithLifecycle()
    LaunchedEffect(catalogId) {
        library.pluginUpdated.collect { id ->
            if (id != catalogId) return@collect
            loading = true
            error = ""
            refresh += 1
        }
    }
    val openSheet = sheet?.takeIf { it.catalogId == catalogId }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerSeed = with(density) {
        CmsSourceInset.headerSeedDp(statusTop.value, 64f).dp
    }
    fun submitSearch(raw: String = query) {
        val confirmed = CmsQuery.confirmed(raw)
        if (confirmed.isBlank()) return
        query = confirmed
        submitted = confirmed
        searchFocused = false
        searchSettled = false
        homeScope.launch {
            runCatching { app.settings.rememberSearch(catalogId, confirmed) }
            historyWords = CmsSearchHistory.remember(historyWords, confirmed)
        }
    }

    LaunchedEffect(catalogId) {
        historyWords = runCatching { app.settings.searchHistory(catalogId) }.getOrDefault(emptyList())
        hotTitles = emptyList()
        hotOffset = 0
        searchFocused = false
    }
    LaunchedEffect(catalogId, plugin, searchFocused) {
        if (!plugin || !searchFocused || hotTitles.isNotEmpty()) return@LaunchedEffect
        val loaded = runCatching { app.repository.plugins.searchHot(catalogId) }.getOrDefault(emptyList())
        hotTitles = loaded.map { it.title.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val latestDoors by rememberUpdatedState(doors)
    val latestRails by rememberUpdatedState(rails)
    DisposableEffect(catalogId) {
        onDispose { CmsHomeMemory.keep(catalogId, latestDoors, latestRails) }
    }
    // Leaving or switching this source aborts its in-flight plugin script/HTTP.
    // The source home stays composed under its lists, and a covered list is dropped
    // after the next list has started loading. Only abort when the last screen of
    // this source is gone, otherwise opening a tag cancels that tag's own request.
    DisposableEffect(catalogId, plugin) {
        if (plugin) com.holyvideo.app.plugin.PluginSessionCancel.retain(catalogId)
        onDispose {
            if (plugin && com.holyvideo.app.plugin.PluginSessionCancel.release(catalogId)) {
                runCatching { app.repository.plugins.cancelInFlight(catalogId) }
            }
        }
    }
    LaunchedEffect(catalogId, refresh, plugin, listing, catalogReady) {
        if (listing || submitted.isNotEmpty()) return@LaunchedEffect
        if (!cmsSourceCanLoad(catalogId, catalogReady)) return@LaunchedEffect
        homePreviewHalt.set(false)
        homeVerifyHalt = false
        val remembered = if (refresh == 0) CmsHomeMemory.recall(catalogId) else null
        if (remembered != null) {
            doors = remembered.doors
            rails = remembered.rails
            loading = remembered.rails.isEmpty()
        } else {
            loading = true
            doors = emptyList()
            rails = emptyList()
        }
        error = ""
        val force = refresh > 0
        val document = if (plugin) {
            runCatching { app.repository.plugins.document(catalogId) }.getOrElse {
                error = it.message ?: error
                null
            }
        } else {
            null
        }
        if (plugin) {
            val plan = if (document != null) CmsHomePlan.plugin(document) else CmsHomeLayout(emptyList(), emptyList())
            plannedRails = plan.rails
            doors = plan.doors.ifEmpty { doors }
            val want = CmsHomePreviewGate.want(plan.rails.size, firstRail = 0, lastRail = CmsHomePreviewGate.INITIAL - 1)
            publishHome(app, plugin, catalogId, force, document, plan, rails, want, homePreviewHalt) { nextDoors, nextRails, busy, verifyError ->
                doors = nextDoors
                rails = nextRails
                loading = busy
                if (!verifyError.isNullOrBlank()) {
                    error = verifyError
                    homeVerifyHalt = true
                }
            }
        } else {
            plannedRails = emptyList()
            var seen: List<String>? = null
            app.repository.cms.categoriesFlow(catalogId, force).collect { categories ->
                val ids = categories.map { it.typeId }
                if (seen == ids) return@collect
                seen = ids
                val plan = CmsHomePlan.subscription(categories)
                plannedRails = plan.rails
                val want = CmsHomePreviewGate.want(plan.rails.size, firstRail = 0, lastRail = CmsHomePreviewGate.INITIAL - 1)
                publishHome(app, false, catalogId, force, null, plan, rails, want, homePreviewHalt) { nextDoors, nextRails, busy, verifyError ->
                    doors = nextDoors
                    rails = nextRails
                    loading = busy
                    if (!verifyError.isNullOrBlank()) {
                        error = verifyError
                        homeVerifyHalt = true
                    }
                }
            }
        }
        CmsHomeMemory.keep(catalogId, doors, rails)
        loading = false
    }
    // Load more home rails as the user scrolls near them.
    LaunchedEffect(
        catalogId,
        refresh,
        plugin,
        listing,
        plannedRails,
        homeVerifyHalt,
        homeList.firstVisibleItemIndex,
        homeList.layoutInfo.visibleItemsInfo.lastOrNull()?.index,
        rails.size,
    ) {
        if (listing || submitted.isNotEmpty()) return@LaunchedEffect
        if (!cmsSourceCanLoad(catalogId, catalogReady)) return@LaunchedEffect
        if (homeVerifyHalt || homePreviewHalt.get()) return@LaunchedEffect
        if (plannedRails.isEmpty()) return@LaunchedEffect
        val firstVisible = homeList.firstVisibleItemIndex
        val lastVisible = homeList.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: firstVisible
        // Item 0 is search/doors chrome; rail rows follow.
        val firstRail = (firstVisible - 1).coerceAtLeast(0)
        val lastRail = (lastVisible - 1).coerceAtLeast(0)
        val want = CmsHomePreviewGate.want(plannedRails.size, firstRail, lastRail)
        val missing = want.any { index ->
            val rail = plannedRails.getOrNull(index) ?: return@any false
            rails.none { it.rail.kind == rail.kind && it.rail.id == rail.id }
        }
        if (!missing) return@LaunchedEffect
        val document = if (plugin) runCatching { app.repository.plugins.document(catalogId) }.getOrNull() else null
        val plan = if (plugin) {
            if (document != null) CmsHomePlan.plugin(document) else CmsHomeLayout(doors, plannedRails)
        } else {
            CmsHomeLayout(doors, plannedRails)
        }
        publishHome(app, plugin, catalogId, force = false, document, plan, rails, want, homePreviewHalt) { nextDoors, nextRails, busy, verifyError ->
            doors = nextDoors
            rails = nextRails
            if (busy && rails.isEmpty()) loading = true
            if (!verifyError.isNullOrBlank()) {
                error = verifyError
                homeVerifyHalt = true
            }
        }
        CmsHomeMemory.keep(catalogId, doors, rails)
        if (rails.isNotEmpty()) loading = false
    }
    val authorDirectory = listing && place.cmsListKind == "authors" && place.cmsListId.isBlank()
    val tagDirectory = listing && place.cmsListKind == "tags" && place.cmsListId.isBlank()
    LaunchedEffect(catalogId, submitted, listing, place.cmsListKind, place.cmsListId, sortKey, refresh, plugin, catalogReady) {
        if (!cmsSourceCanLoad(catalogId, catalogReady)) return@LaunchedEffect
        if (authorDirectory) {
            page = 1
            loading = true
            error = ""
            searchFallback = false
            names = emptyList()
            rows = emptyList()
            authorCatalog = CmsAuthorDirectory()
            var kept = false
            try {
                app.repository.plugins.authorDirectoryFlow(catalogId, refresh > 0).collect { directory ->
                    authorCatalog = directory
                    if (directory.people.isEmpty() && directory.videos.isNotEmpty()) rows = directory.videos
                    kept = directory.people.isNotEmpty() || directory.videos.isNotEmpty() || directory.missing
                    loading = false
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (!kept) error = failure.message ?: "作者目录加载失败"
            }
            loading = false
            return@LaunchedEffect
        }
        if (tagDirectory) {
            page = 1
            loading = true
            error = ""
            searchFallback = false
            names = emptyList()
            rows = emptyList()
            tagCatalog = CmsTagDirectory()
            runCatching {
                app.repository.plugins.tagDirectoryFlow(catalogId, refresh > 0).collect {
                    tagCatalog = it
                    loading = false
                }
            }.onFailure {
                if (tagCatalog.names().isEmpty()) error = it.message ?: "标签目录加载失败"
                loading = false
            }
            return@LaunchedEffect
        }
        if (listing) {
            page = 1
            loading = true
            error = ""
            searchFallback = false
            names = emptyList()
            rows = emptyList()
            val kind = place.cmsListKind
            // Opening a tag often fails once with "请求已取消" and succeeds on retry.
            // Keep the loading state and retry up to 5 times before showing the error.
            val tagRetries = if (plugin && kind == "tag") 5 else 0
            var retries = 0
            while (true) {
                var failure: Exception? = null
                try {
                    cmsDirectoryFlow(app, plugin, catalogId, kind, place.cmsListId, sortKey, refresh > 0 || retries > 0).collect { directory ->
                        sorts = directory.sorts
                        when {
                            directory.fallback -> searchFallback = true
                            directory.names.isNotEmpty() && directory.rows.isEmpty() -> names = directory.names
                            else -> {
                                rows = directory.rows
                                pageCount = directory.pageCount
                            }
                        }
                        loading = false
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: Exception) {
                    failure = failed
                }
                if (failure == null) break
                val empty = rows.isEmpty() && names.isEmpty()
                val message = failure.message.orEmpty()
                val verify = message.contains("验证") || message.contains("SRC_SITE_VERIFY")
                if (tagRetries > 0 && retries < tagRetries && empty && !verify) {
                    retries += 1
                    loading = true
                    error = ""
                    delay(300)
                    continue
                }
                if (empty) error = failure.message ?: "加载失败"
                loading = false
                break
            }
            return@LaunchedEffect
        }
        if (submitted.isEmpty()) return@LaunchedEffect
        page = 1
        loading = true
        error = ""
        searchSettled = false
        try {
            runCatching {
                val pages = if (plugin) {
                    app.repository.plugins.searchFlow(catalogId, submitted, 1, refresh > 0)
                } else {
                    app.repository.cms.searchFlow(catalogId, submitted, 1, refresh > 0)
                }
                pages.collect {
                    // A cached page 1 is shown first. The network refresh follows.
                    // If load-more already appended later pages, that refresh must not
                    // replace them with page 1 again.
                    if (page <= 1) {
                        rows = it.items
                        pageCount = it.pageCount
                    }
                    loading = false
                }
            }.onFailure {
                if (rows.isEmpty()) {
                    rows = emptyList()
                    error = it.message ?: "加载失败"
                }
                loading = false
            }
        } finally {
            searchSettled = true
        }
    }
    val sourcePoster: @Composable (Modifier) -> Unit = { modifier ->
        val ranking = place.cmsListKind == "ranking"
        val visibleRows = if (ranking && submitted.isNotEmpty()) {
            rows.filter { it.name.contains(submitted, ignoreCase = true) }
        } else {
            rows
        }
        CmsPosterGrid(
            modifier = modifier,
            grid = grid,
            rows = visibleRows,
            names = names,
            sorts = sorts,
            sortIndex = CmsSortChoice.index(sorts, sortKey),
            previews = previews,
            pluginCatalog = if (plugin) catalogId else "",
            warmCatalog = catalogId,
            reload = refresh,
            loading = loading,
            loadingMore = loadingMore,
            error = error,
            searching = (!listing && submitted.isNotEmpty()) || (ranking && submitted.isNotEmpty()),
            finder = ranking,
            searchFallback = searchFallback,
            hasMore = page < pageCount && rows.isNotEmpty(),
            loadMoreEpoch = if (!listing && submitted.isNotEmpty() && !searchSettled) 0 else 1,
            fade = listFade.value,
            query = query,
            onQuery = { query = it },
            onSubmit = { submitSearch() },
            onSort = { index -> sortKey = sorts.getOrNull(index)?.key.orEmpty() },
            onName = { name ->
                val next = when (place.cmsListKind) {
                    "topics" -> "topic"
                    "authors" -> "author"
                    else -> "tag"
                }
                onOpenList(next, name, name)
            },
            onRetry = { refresh += 1 },
            onVerify = {
                homeScope.launch {
                    val ok = runCatching { app.repository.plugins.requestSiteVerify(catalogId) }.getOrDefault(false)
                    if (ok) {
                        error = ""
                        homeVerifyHalt = false
                        homePreviewHalt.set(false)
                        refresh += 1
                    }
                }
            },
            onOpen = { item ->
                if (place.cmsListKind == "topics") {
                    val key = CmsTopicRef.pack(item.vodId.ifBlank { item.name }, item.slug.ifBlank { item.name })
                    onOpenList("topic", key, item.name)
                } else {
                    onOpenDetail(item.vodId, item.name, item.pic, item.stream)
                }
            },
            onTag = { tag -> onOpenList("tag", tag, tag) },
            onLoadMore = {
                val waitingForSearch = !listing && submitted.isNotEmpty() && !searchSettled
                if (page < pageCount && !loadingMore && !waitingForSearch) {
                    loadingMore = true
                    val next = page + 1
                    try {
                        val searching = !listing || (submitted.isNotEmpty() && place.cmsListKind == "authors")
                        val loaded = runCatching {
                            if (searching) {
                                if (plugin) app.repository.plugins.search(catalogId, submitted, next)
                                else app.repository.cms.search(catalogId, submitted, next)
                            } else {
                                cmsPage(
                                    app,
                                    plugin,
                                    catalogId,
                                    place.cmsListKind,
                                    place.cmsListId,
                                    CmsSortChoice.selected(sorts, sortKey)?.key.orEmpty(),
                                    next,
                                    false,
                                )
                            }
                        }.getOrNull()
                        if (loaded != null) {
                            page = next
                            pageCount = loaded.pageCount
                            rows = CmsSearchMerge.append(rows, loaded.items)
                        }
                    } finally {
                        loadingMore = false
                    }
                }
            },
        )
    }
    val authorBoard = authorDirectory && (authorCatalog.people.isNotEmpty() || rows.isEmpty())
    val homeOpen = !listing && submitted.isEmpty()
    val searchResultsOpen = !listing && submitted.isNotEmpty()
    fun returnToSearchPage() {
        submitted = ""
        searchFocused = true
    }
    BackHandler(enabled = searchResultsOpen && showPanels) { returnToSearchPage() }
    // Lazy pages do not scroll the HolyPage column. Bleed lets each list draw
    // under the shared glass bar; the bar height is that list's top padding.
    val contentScrolled = when {
        authorBoard -> authorList.canScrollBackward
        tagDirectory -> tagList.canScrollBackward
        homeOpen -> homeList.canScrollBackward
        else -> grid.canScrollBackward
    }
    // Tag and author directories follow the plain design: bare icons and a horizontal "⋯".
    val directoryPage = authorDirectory || tagDirectory
    HolyPage(
        title = if (listing) place.cmsListTitle.ifBlank { title } else title,
        pageGlass = true,
        glassHeader = true,
        scrolling = false,
        contentScrolled = contentScrolled,
        headerSeed = headerSeed,
        contentBleed = true,
        navigationIcon = {
            if (directoryPage) {
                IconButton(onClick = onBack) {
                    top.yukonga.miuix.kmp.basic.Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
                }
            } else {
                top.yukonga.miuix.kmp.glass.GlassIconButton(onClick = {
                    if (searchResultsOpen) returnToSearchPage() else onBack()
                }) {
                    top.yukonga.miuix.kmp.basic.Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
                }
            }
        },
        headerActions = {
            if (directoryPage) {
                IconButton(
                    onClick = { sourceMenu = true },
                    modifier = Modifier.glassPopupAnchor(sourceMenuAnchor, cornerRadius = 22.dp),
                ) {
                    Icon(
                        CmsMoreAcrossGlyph,
                        contentDescription = "更多",
                        modifier = Modifier.size(24.dp).glassPopupAnchorContent(sourceMenuAnchor),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                }
            } else {
                GlassIconButton(
                    onClick = { sourceMenu = true },
                    modifier = Modifier.glassPopupAnchor(sourceMenuAnchor, cornerRadius = 22.dp),
                ) {
                    Icon(
                        HolyIcons.Menu,
                        contentDescription = "更多",
                        modifier = Modifier.size(22.dp).glassPopupAnchorContent(sourceMenuAnchor),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        },
        pageOverlay = {
            val labels = CmsSourceMenu.labels(plugin, place.cmsListKind, authorDirectory, tagDirectory)
            val colors = MiuixTheme.colorScheme
            GlassTransformPopup(
                show = sourceMenu,
                onDismissRequest = { sourceMenu = false },
                anchor = sourceMenuAnchor,
                sizing = GlassPopupSizing(minWidth = catalogMenuWidth(labels)),
                backdrop = LocalCatalogContentBackdrop.current ?: LocalCatalogPageBackdrop.current,
                anchorContent = {
                    if (directoryPage) {
                        Icon(CmsMoreAcrossGlyph, contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.onSurface)
                    } else {
                        Icon(HolyIcons.Menu, contentDescription = null, modifier = Modifier.size(22.dp), tint = colors.onSurface)
                    }
                },
            ) {
                labels.forEachIndexed { index, label ->
                    if (index > 0) Hairline()
                    GlassPopupItem(
                        text = label,
                        enabled = sourceActionEnabled(
                            label,
                            openSheet,
                            updating == catalogId,
                            loading && refresh > 0,
                        ),
                        onClick = {
                            sourceMenu = false
                            when (label) {
                                "线路" -> library.openPluginLines(catalogId)
                                "镜像" -> library.openPluginMirrors(catalogId)
                                "更新" -> library.updatePlugin(catalogId)
                                "刷新" -> {
                                    loading = true
                                    error = ""
                                    refresh += 1
                                }
                            }
                        },
                    )
                }
            }
        },
    ) {
        if (authorBoard) {
            CmsAuthorBoard(
                directory = authorCatalog,
                avatarCatalog = catalogId.takeIf { previews && plugin }.orEmpty(),
                query = directoryQuery,
                loading = loading,
                error = error,
                onQuery = { directoryQuery = it },
                onRetry = { refresh += 1 },
                onVerify = {
                    homeScope.launch {
                        val ok = runCatching { app.repository.plugins.requestSiteVerify(catalogId) }.getOrDefault(false)
                        if (ok) {
                            error = ""
                            homeVerifyHalt = false
                            homePreviewHalt.set(false)
                            refresh += 1
                        }
                    }
                },
                onOpen = { person -> onOpenList("author", person.worksRoute, person.name) },
                listState = authorList,
            )
        } else if (tagDirectory) {
            CmsTagBoard(
                directory = tagCatalog,
                query = directoryQuery,
                loading = loading,
                error = error,
                onQuery = { directoryQuery = it },
                onRetry = { refresh += 1 },
                onVerify = {
                    homeScope.launch {
                        val ok = runCatching { app.repository.plugins.requestSiteVerify(catalogId) }.getOrDefault(false)
                        if (ok) {
                            error = ""
                            homeVerifyHalt = false
                            homePreviewHalt.set(false)
                            refresh += 1
                        }
                    }
                },
                selected = openedTag,
                onOpen = { name ->
                    openedTag = name
                    onOpenList("tag", name, name)
                },
                listState = tagList,
            )
        } else if (!listing) {
            AnimatedContent(
                targetState = submitted.isNotEmpty(),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    if (motion == 0) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        (fadeIn(tween(motion)) + slideInVertically(tween(motion)) { it / 8 }) togetherWith
                            (fadeOut(tween(motion)) + slideOutVertically(tween(motion)) { it / 8 })
                    }
                },
                label = "cms-source-search",
            ) { searching ->
                if (searching) {
                    sourcePoster(Modifier.fillMaxSize())
                } else {
                    CmsSourceHome(
                        listState = homeList,
                        query = query,
                        doors = doors,
                        rails = rails,
                        previews = previews,
                        pluginCatalog = if (plugin) catalogId else "",
                        warmCatalog = catalogId,
                        reload = refresh,
                        loading = loading && rails.isEmpty(),
                        error = error,
                        searchFocused = searchFocused,
                        historyWords = historyWords,
                        hotTitles = hotTitles,
                        hotOffset = hotOffset,
                        onQuery = { query = it },
                        onFocusChange = { searchFocused = it },
                        onSubmit = { submitSearch() },
                        onPickWord = { word -> submitSearch(word) },
                        onClearHistory = {
                            historyWords = emptyList()
                            homeScope.launch { runCatching { app.settings.clearSearchHistory(catalogId) } }
                        },
                        onSwapHot = {
                            if (hotTitles.isNotEmpty()) {
                                hotOffset = (hotOffset + CmsSearchHistory.HOT_PAGE) % hotTitles.size
                            }
                        },
                        onRetry = { refresh += 1 },
                        onVerify = {
                            homeScope.launch {
                                val ok = runCatching { app.repository.plugins.requestSiteVerify(catalogId) }.getOrDefault(false)
                                if (ok) {
                                    error = ""
                                    homeVerifyHalt = false
                                    homePreviewHalt.set(false)
                                    refresh += 1
                                }
                            }
                        },
                        onOpenDoor = { door ->
                            val (kind, id) = CmsHomePlan.target(door)
                            onOpenList(kind, id, door.label)
                        },
                        onOpenRail = { rail ->
                            val (kind, id) = CmsHomePlan.target(rail)
                            onOpenList(kind, id, rail.title)
                        },
                        onOpenDetail = onOpenDetail,
                        onOpenTag = { tag -> onOpenList("tag", tag, tag) },
                        onOpenFavorites = onOpenFavorites,
                        onOpenHistory = onOpenHistory,
                        onContinueWatch = onContinueWatch,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        } else {
            sourcePoster(Modifier.weight(1f))
        }
        if (showPanels) {
            PluginChoiceLayer(
                plugin,
                openSheet,
                library,
                modifier = Modifier.padding(horizontal = if (homeOpen) 0.dp else HolyPageGutterDp.dp),
            )
        }
    }
    LaunchedEffect(plugin, rows, grid.layoutInfo.visibleItemsInfo.firstOrNull()?.index, grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index) {
        if (!plugin || rows.isEmpty() || !previews) return@LaunchedEffect
        val keys = grid.layoutInfo.visibleItemsInfo.map { it.key }.toSet()
        val last = rows.indexOfLast { item ->
            keys.any { key ->
                val textKey = key as? String ?: return@any false
                textKey == CmsSearchMerge.stableId(item) || textKey.startsWith(CmsSearchMerge.stableId(item) + "#")
            }
        }
        val ahead = if (last < 0) rows.take(8) else rows.drop(last + 1).take(2)
        if (ahead.isEmpty()) return@LaunchedEffect
        val generation = app.repository.plugins.coverGeneration(catalogId)
        val loader = PluginCoverImages.loader(context)
        ahead.forEach { item ->
            currentCoroutineContext().ensureActive()
            if (!PluginCover.allowed(item.pic)) return@forEach
            loader.execute(pluginCoverRequest(context, catalogId, item.pic, generation))
        }
    }
}

internal data class CmsRailRow(val rail: CmsRail, val items: List<CmsItem>)

private data class CmsDirectory(
    val rows: List<CmsItem> = emptyList(),
    val names: List<String> = emptyList(),
    val sorts: List<PluginSort> = emptyList(),
    val pageCount: Int = 1,
    val fallback: Boolean = false,
)

private fun sourceActionEnabled(label: String, sheet: PluginSheet?, updating: Boolean, refreshing: Boolean): Boolean {
    return when (label) {
        "线路" -> !(sheet != null && sheet.kind == "线路" && sheet.busy)
        "镜像" -> !(sheet != null && sheet.kind == "镜像" && sheet.busy)
        "更新" -> !updating
        "刷新" -> !refreshing
        else -> true
    }
}

private suspend fun publishHome(
    app: HolyVideoApp,
    plugin: Boolean,
    catalogId: String,
    force: Boolean,
    document: com.holyvideo.app.plugin.PluginDocument?,
    plan: CmsHomeLayout,
    seed: List<CmsRailRow>,
    want: Set<Int>,
    halt: java.util.concurrent.atomic.AtomicBoolean,
    publish: (List<CmsDoor>, List<CmsRailRow>, Boolean, String?) -> Unit,
) {
    var nextDoors = plan.doors
    val slots = arrayOfNulls<CmsRailRow>(plan.rails.size)
    plan.rails.forEachIndexed { index, rail ->
        slots[index] = seed.firstOrNull { it.rail.kind == rail.kind && it.rail.id == rail.id }
    }
    fun paint(busy: Boolean, err: String? = null) {
        val rows = slots.filterNotNull().filter { it.items.isNotEmpty() }
        publish(nextDoors, rows, busy && rows.isEmpty(), err)
    }
    paint(busy = true)
    val gate = kotlinx.coroutines.sync.Semaphore(CmsHomePreviewGate.MAX_IN_FLIGHT)
    coroutineScope {
        if (document != null && CmsHomePlan.topicsProbe(document.capabilities)) {
            launch {
                runCatching {
                    app.repository.plugins.topicsFlow(catalogId, 1, force).collect { page ->
                        if (!CmsHomePlan.albumReady(page)) return@collect
                        nextDoors = CmsHomePlan.withTopics(nextDoors)
                        paint(busy = true)
                    }
                }.onFailure { failure ->
                    if (cmsNeedsSiteVerify(failure.message)) {
                        halt.set(true)
                        paint(busy = false, err = failure.message)
                    }
                }
            }
        }
        val targets = want.filter { it in plan.rails.indices }.sorted()
        targets.map { index ->
            async {
                if (halt.get()) return@async
                val existing = slots[index]
                if (existing != null && existing.items.isNotEmpty() && !force) return@async
                gate.acquire()
                try {
                    if (halt.get()) return@async
                    val rail = plan.rails[index]
                    val (kind, id) = CmsHomePlan.target(rail)
                    runCatching {
                        cmsPageFlow(app, plugin, catalogId, kind, id, "", 1, force).collect { page ->
                            if (halt.get()) return@collect
                            val items = page?.items.orEmpty().take(CmsShelf.PREVIEW)
                            if (items.isEmpty()) return@collect
                            slots[index] = CmsRailRow(rail, items)
                            paint(busy = true)
                        }
                    }.onFailure { failure ->
                        if (cmsNeedsSiteVerify(failure.message)) {
                            halt.set(true)
                            paint(busy = false, err = failure.message)
                        }
                    }
                } finally {
                    gate.release()
                }
            }
        }.forEach { it.await() }
    }
    paint(busy = false)
}

/** Display copy without the internal site-signal prefixes. Button checks still read the raw text. */
private fun cmsShownError(message: String): String =
    com.holyvideo.app.plugin.PluginSiteSignals.displayText(message)

private fun cmsNeedsSiteVerify(message: String?): Boolean {
    val text = message.orEmpty()
    if (text.isBlank()) return false
    val signal = com.holyvideo.app.plugin.PluginSiteSignals.parse(text)
    if (signal?.kind == com.holyvideo.app.plugin.PluginSiteSignalKind.SiteVerify) return true
    return text.contains("人机验证") || text.contains("站点验证") || text.contains("仍在拦截")
}


private fun cmsDirectoryFlow(
    app: HolyVideoApp,
    plugin: Boolean,
    catalogId: String,
    kind: String,
    id: String,
    sortKey: String,
    force: Boolean,
): Flow<CmsDirectory> = flow {
    if (!plugin && kind != "latest" && kind != "channel" && kind != "search") {
        emit(CmsDirectory())
        return@flow
    }
    if (!plugin) {
        cmsPageFlow(app, false, catalogId, kind, id, "", 1, force).collect { loaded ->
            emit(if (loaded == null) CmsDirectory() else CmsDirectory(rows = loaded.items, pageCount = loaded.pageCount))
        }
        return@flow
    }
    val plugins = app.repository.plugins
    when (kind) {
        "tags" -> {
            emit(CmsDirectory(names = plugins.hotTags(catalogId)))
            return@flow
        }
        "topics" -> {
            plugins.topicsFlow(catalogId, 1, force).collect { loaded ->
                emit(if (loaded == null) CmsDirectory() else CmsDirectory(rows = loaded.items, pageCount = loaded.pageCount))
            }
            return@flow
        }
        "authors" -> {
            plugins.authorsFlow(catalogId, 1, force).collect { loaded ->
                emit(
                    when {
                        loaded == null -> CmsDirectory(fallback = true)
                        CmsHomePlan.videoList(loaded) -> CmsDirectory(rows = loaded.items, pageCount = loaded.pageCount)
                        else -> CmsDirectory(names = loaded.items.map { it.name }.filter { it.isNotBlank() }.distinct())
                    },
                )
            }
            return@flow
        }
    }
    val sorts = runCatching {
        val document = plugins.document(catalogId)
        when (kind) {
            "channel" -> document.channel(id)?.sorts.orEmpty()
            "tag", "author", "topic" -> document.catalogSorts
            else -> emptyList()
        }
    }.getOrDefault(emptyList())
    val sort = CmsSortChoice.selected(sorts, sortKey)?.key.orEmpty()
    cmsPageFlow(app, true, catalogId, kind, id, sort, 1, force).collect { loaded ->
        emit(
            if (loaded == null) CmsDirectory(sorts = sorts)
            else CmsDirectory(rows = loaded.items, pageCount = loaded.pageCount, sorts = sorts),
        )
    }
}

private fun cmsPageFlow(
    app: HolyVideoApp,
    plugin: Boolean,
    catalogId: String,
    kind: String,
    id: String,
    sortKey: String,
    page: Int,
    force: Boolean,
): Flow<CmsPage?> = flow {
    if (!plugin) {
        when (kind) {
            "latest" -> app.repository.cms.browseFlow(catalogId, null, page, force).collect { emit(it) }
            "channel" -> app.repository.cms.browseFlow(catalogId, id.ifBlank { null }, page, force).collect { emit(it) }
            "search" -> app.repository.cms.searchFlow(catalogId, id, page, force).collect { emit(it) }
            else -> emit(null)
        }
        return@flow
    }
    val plugins = app.repository.plugins
    when (kind) {
        "latest" -> plugins.browseFlow(catalogId, null, page, force).collect { emit(it) }
        "ranking" -> plugins.rankingsFlow(catalogId, page, force).collect { emit(it) }
        "search" -> plugins.searchFlow(catalogId, id, page, force).collect { emit(it) }
        "tag" -> plugins.tagVideosFlow(catalogId, id, page, force, sortKey).collect { emit(it) }
        "topic" -> plugins.topicVideosFlow(catalogId, id, page, force, sortKey).collect { emit(it) }
        "author" -> plugins.authorVideosFlow(catalogId, id, page, force, sortKey).collect { emit(it) }
        "channel" -> {
            val channel = runCatching { plugins.document(catalogId).channel(id) }.getOrNull()
            val typeId = if (channel == null) id else PluginRoutes.chip(channel, sortKey)
            plugins.browseFlow(catalogId, typeId, page, force).collect { emit(it) }
        }
        else -> emit(null)
    }
}

private suspend fun cmsPage(
    app: HolyVideoApp,
    plugin: Boolean,
    catalogId: String,
    kind: String,
    id: String,
    sortKey: String,
    page: Int,
    force: Boolean,
): CmsPage? = cmsPageFlow(app, plugin, catalogId, kind, id, sortKey, page, force).first()

@Composable
private fun CmsSourceHome(
    listState: LazyListState,
    query: String,
    doors: List<CmsDoor>,
    rails: List<CmsRailRow>,
    previews: Boolean,
    pluginCatalog: String,
    warmCatalog: String,
    reload: Int,
    loading: Boolean,
    error: String,
    searchFocused: Boolean,
    historyWords: List<String>,
    hotTitles: List<String>,
    hotOffset: Int,
    onQuery: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    onPickWord: (String) -> Unit,
    onClearHistory: () -> Unit,
    onSwapHot: () -> Unit,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
    onOpenDoor: (CmsDoor) -> Unit,
    onOpenRail: (CmsRail) -> Unit,
    onOpenDetail: (String, String, String, String) -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    onContinueWatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bar = LocalHolyBarHeight.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    var chromeHeight by remember { mutableStateOf(0.dp) }
    val suggesting = searchFocused
    val phase = rememberCmsHomeLoadPhase(loading && !suggesting)
    val showFootnote = !suggesting && CmsHomeLoading.showFootnote(loading, rails.isEmpty(), error)
    val hotWindow = remember(hotTitles, hotOffset) {
        CmsSearchHistory.hotWindow(hotTitles, hotOffset)
    }
    Box(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = bar, bottom = 20.dp + navBottom),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "cms-home-header", contentType = "cms-home-header") {
                Column(Modifier.padding(horizontal = HolyPageGutterDp.dp)) {
                    Column(
                        Modifier.onSizeChanged { size ->
                            chromeHeight = with(density) { size.height.toDp() }
                        },
                    ) {
                        CmsSourceSearch(query, onQuery, onSubmit, onFocusChange = onFocusChange)
                        if (suggesting) {
                            CmsSearchSuggestPanel(
                                historyWords = historyWords,
                                hotTitles = hotWindow,
                                showHot = hotTitles.isNotEmpty(),
                                onClearHistory = onClearHistory,
                                onPickWord = onPickWord,
                                onSwapHot = onSwapHot,
                            )
                        } else if (doors.isNotEmpty()) {
                            CmsDoorBoard(doors, onOpenDoor)
                        }
                    }
                    if (!suggesting) {
                        CmsHomeDramaWidget(
                            catalogId = warmCatalog.ifBlank { pluginCatalog },
                            onOpenFavorites = onOpenFavorites,
                            onOpenHistory = onOpenHistory,
                            onContinue = onContinueWatch,
                        )
                    }
                    if (showFootnote) {
                        Text(
                            CmsHomeLoading.EMPTY,
                            modifier = Modifier.padding(top = 8.dp),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                }
            }
            if (!suggesting && error.isNotBlank() && rails.isEmpty() && !loading) {
                item(key = "cms-home-error", contentType = "cms-home-error") {
                    CmsVerifyErrorCard(error = error, onRetry = onRetry, onVerify = onVerify)
                }
            }
            if (!suggesting) {
                rails.forEach { row ->
                    item(key = row.rail.kind.name + row.rail.id, contentType = "cms-home-rail") {
                        CmsRailBlock(row, previews, pluginCatalog, warmCatalog, reload, onOpenRail, onOpenDetail, onOpenTag)
                    }
                }
            }
        }
        if (phase.shown) {
            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = phase.alpha },
            ) {
                Spacer(Modifier.height(bar + chromeHeight))
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        InfiniteProgressIndicator(
                            color = MiuixTheme.colorScheme.primary,
                            size = CmsHomeLoading.INDICATOR_DP.dp,
                        )
                        Text(
                            phase.caption,
                            modifier = Modifier.padding(top = 10.dp),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.body2,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private data class CmsHomeLoadPhase(val shown: Boolean, val caption: String, val alpha: Float)

@Composable
private fun rememberCmsHomeLoadPhase(busy: Boolean): CmsHomeLoadPhase {
    var shown by remember { mutableStateOf(false) }
    var caption by remember { mutableStateOf(CmsHomeLoading.BUSY) }
    val alpha = remember { Animatable(0f) }
    val scale = rememberAnimatorScale()
    LaunchedEffect(busy) {
        if (!busy) {
            if (alpha.value > 0f && scale > 0f) {
                alpha.animateTo(0f, tween(CmsHomeLoading.FADE_MS))
            } else {
                alpha.snapTo(0f)
            }
            shown = false
            caption = CmsHomeLoading.BUSY
            return@LaunchedEffect
        }
        caption = CmsHomeLoading.BUSY
        alpha.snapTo(0f)
        shown = false
        delay(CmsHomeLoading.APPEAR_MS)
        shown = true
        if (scale > 0f) {
            alpha.animateTo(1f, tween(CmsHomeLoading.FADE_MS))
        } else {
            alpha.snapTo(1f)
        }
    }
    LaunchedEffect(busy) {
        if (!busy) return@LaunchedEffect
        delay(CmsHomeLoading.SLOW_MS)
        caption = CmsHomeLoading.caption(CmsHomeLoading.SLOW_MS)
    }
    val visible = shown && (busy || alpha.value > 0f)
    return CmsHomeLoadPhase(visible, caption, alpha.value)
}

@Composable
private fun cmsUnderBarPadding(): PaddingValues {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(
        start = HolyPageGutterDp.dp,
        top = LocalHolyBarHeight.current,
        end = HolyPageGutterDp.dp,
        bottom = 20.dp + nav,
    )
}

@Composable
private fun CmsRailBlock(
    row: CmsRailRow,
    previews: Boolean,
    pluginCatalog: String,
    warmCatalog: String,
    reload: Int,
    onOpenRail: (CmsRail) -> Unit,
    onOpenDetail: (String, String, String, String) -> Unit,
    onOpenTag: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = HolyPageGutterDp.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CmsDoorMark(railIcon(row.rail))
            Text(
                row.rail.title,
                modifier = Modifier.weight(1f),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.body1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "全部 >",
                modifier = Modifier.cmsPressed(onClick = { onOpenRail(row.rail) }).padding(vertical = 8.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.button,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds()) {
            val card = CmsShelf.cardWidthDp(maxWidth.value, CmsSourceGrid.SPACING_DP.toFloat()).dp
            LazyRow(
                contentPadding = PaddingValues(horizontal = HolyPageGutterDp.dp),
                horizontalArrangement = Arrangement.spacedBy(CmsSourceGrid.SPACING_DP.dp),
            ) {
                items(row.items.size, key = { index ->
                    val item = row.items[index]
                    "${item.vodId.ifBlank { item.name }}#$index"
                }, contentType = { "cms-shelf-card" }) { index ->
                    val item = row.items[index]
                    CmsCoverCell(
                        item,
                        previews,
                        Modifier.width(card),
                        pluginCatalog = pluginCatalog,
                        warmCatalog = warmCatalog,
                        reload = reload,
                        onTag = onOpenTag,
                    ) {
                        onOpenDetail(item.vodId, item.name, item.pic, item.stream)
                    }
                }
            }
        }
    }
}

@Composable
private fun CmsPosterGrid(
    modifier: Modifier = Modifier,
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
    rows: List<CmsItem>,
    names: List<String>,
    sorts: List<PluginSort>,
    sortIndex: Int,
    previews: Boolean,
    pluginCatalog: String,
    warmCatalog: String,
    reload: Int,
    loading: Boolean,
    loadingMore: Boolean,
    error: String,
    searching: Boolean,
    finder: Boolean = false,
    searchFallback: Boolean,
    hasMore: Boolean,
    loadMoreEpoch: Int = 1,
    fade: Float,
    query: String,
    onQuery: (String) -> Unit,
    onSubmit: () -> Unit,
    onSort: (Int) -> Unit,
    onName: (String) -> Unit,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
    onOpen: (CmsItem) -> Unit,
    onTag: (String) -> Unit,
    onLoadMore: suspend () -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CmsSourceGrid.MIN_CELL_DP.dp),
        state = grid,
        modifier = modifier,
        contentPadding = cmsUnderBarPadding(),
        horizontalArrangement = Arrangement.spacedBy(CmsSourceGrid.SPACING_DP.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                if (searching || searchFallback || finder) {
                    CmsSourceSearch(query, onQuery, onSubmit)
                }
                if (sorts.size > 1) {
                    CmsChips(
                        labels = sorts.map { it.name },
                        selected = sortIndex.coerceIn(0, sorts.lastIndex),
                        onSelect = onSort,
                    )
                }
                if (names.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        names.forEach { name ->
                            CmsEpisodeChip(name, cleartext = false, selected = false) { onName(name) }
                        }
                    }
                }
                if (searchFallback && !searching) {
                    Text(
                        "这个列表没有单独接口，用站内搜索打开。",
                        modifier = Modifier.padding(top = 8.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
            }
        }
        if (loading && rows.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator()
                }
            }
        }
        if (error.isNotBlank() && rows.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(
                        CmsListCopy.shown(searching, cmsShownError(error)),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body2,
                    )
                    Row(
                        Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (catalogWashDark()) 8.dp else 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (catalogWashDark()) {
                            CmsDarkGlassAction("重试", onClick = onRetry)
                            if (cmsNeedsSiteVerify(error)) {
                                CmsDarkGlassAction("去验证", onClick = onVerify)
                            }
                        } else {
                            Text(
                                "重试",
                                modifier = Modifier.clickable(onClick = onRetry),
                                color = MiuixTheme.colorScheme.primary,
                                style = MiuixTheme.textStyles.button,
                            )
                            if (cmsNeedsSiteVerify(error)) {
                                Text(
                                    "去验证",
                                    modifier = Modifier.clickable(onClick = onVerify),
                                    color = MiuixTheme.colorScheme.primary,
                                    style = MiuixTheme.textStyles.button,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (!loading && error.isBlank() && rows.isEmpty() && names.isEmpty() && !searchFallback) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    CmsListCopy.placeholder(searching),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
            }
        }
        itemsIndexed(
            rows,
            key = { index, item -> CmsSearchMerge.gridKey(item, index) },
            contentType = { _, _ -> "cms-poster-card" },
        ) { _, item ->
            CmsCoverCell(
                item,
                previews,
                Modifier.graphicsLayer { alpha = fade },
                pluginCatalog = pluginCatalog,
                warmCatalog = warmCatalog,
                reload = reload,
                onTag = onTag,
            ) { onOpen(item) }
        }
        if (hasMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                LaunchedEffect(rows.size, loadMoreEpoch) { if (loadMoreEpoch != 0) onLoadMore() }
                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    if (loadingMore) InfiniteProgressIndicator()
                }
            }
        }
    }
}

/** Palette of the 1.7.214 tag and author directory redesign (light values from the design). */
private class CmsDirectoryPalette(
    val dark: Boolean,
    val card: Color,
    val chip: Color,
    val searchFill: Color,
    val searchHint: Color,
    val muted: Color,
    val divider: Color,
    val chevron: Color,
    val accent: Color,
    val accentFill: Color,
    val accentBorder: Color,
    val accentMuted: Color,
)

@Composable
private fun cmsDirectoryPalette(): CmsDirectoryPalette {
    val dark = catalogWashDark()
    val accent = if (dark) Color(0xFF6FB0FF) else Color(0xFF4A8FE0)
    return CmsDirectoryPalette(
        dark = dark,
        card = if (dark) Color(0xFF1C1D20) else Color.White,
        chip = if (dark) Color(0xFF2B2D31) else Color(0xFFF1F2F4),
        searchFill = if (dark) Color.White.copy(alpha = 0.08f) else Color(0xFFE6E7E9),
        searchHint = if (dark) Color(0xFF8E8E93) else Color(0xFFA3A3A3),
        muted = if (dark) Color(0xFF9A9AA0) else Color(0xFF9C9C9C),
        divider = if (dark) Color.White.copy(alpha = 0.08f) else Color(0xFFEDEDED),
        chevron = if (dark) Color(0xFF6E6E73) else Color(0xFFC4C4C4),
        accent = accent,
        accentFill = if (dark) accent.copy(alpha = 0.18f) else Color(0xFFE2EFFD),
        accentBorder = if (dark) accent.copy(alpha = 0.9f) else Color(0xFF6C9FD6),
        accentMuted = accent.copy(alpha = 0.72f),
    )
}

private val CmsDirectoryDots = listOf(
    Color(0xFF3B93FD),
    Color(0xFFF77D62),
    Color(0xFF9369F1),
    Color(0xFF817DFC),
)

/** Plain search pill for the tag and author directories: magnifier on the left, no glass. */
@Composable
private fun CmsDirectorySearch(query: String, onQuery: (String) -> Unit, palette: CmsDirectoryPalette) {
    val keyboard = LocalSoftwareKeyboardController.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ink = MiuixTheme.colorScheme.onSurface
    val textStyle = MiuixTheme.textStyles.body1.copy(color = ink)
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .cmsDarkGlassFill(fallback = palette.searchFill, corner = 23.dp)
            .then(
                if (focused) Modifier.border(1.dp, palette.accentBorder.copy(alpha = 0.6f), CircleShape) else Modifier,
            )
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            CmsSearchGlyph,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = palette.searchHint,
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.weight(1f),
            textStyle = textStyle,
            singleLine = true,
            cursorBrush = SolidColor(palette.accent),
            interactionSource = interaction,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }, onDone = { keyboard?.hide() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text("搜索", color = palette.searchHint, style = MiuixTheme.textStyles.body1, maxLines = 1)
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
private fun CmsDirectoryCard(
    palette: CmsDirectoryPalette,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Dark: source-home label glass. Light keeps the white card from the design.
    if (palette.dark) {
        CatalogGlassPanel(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            content = content,
        )
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(palette.card),
            content = content,
        )
    }
}

@Composable
private fun ColumnScope.CmsAuthorBoard(
    directory: CmsAuthorDirectory,
    avatarCatalog: String,
    query: String,
    loading: Boolean,
    error: String,
    onQuery: (String) -> Unit,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
    onOpen: (CmsAuthor) -> Unit,
    listState: LazyListState,
) {
    val palette = cmsDirectoryPalette()
    val needle = query.trim()
    // Local only: reorders the authors already loaded. No request and no load change.
    var byFans by remember { mutableStateOf(false) }
    val people = directory.people.filter {
        needle.isEmpty() || it.name.contains(needle, ignoreCase = true) || it.username.contains(needle, ignoreCase = true)
    }
    val sections = people.groupBy { it.group.orEmpty() }.entries.map { (title, rows) ->
        title to if (byFans) CmsAuthorFans.byFans(rows) else rows
    }
    val sortable = directory.people.any { CmsAuthorFans.parse(it.fans) != null }
    LazyColumn(
        modifier = Modifier.weight(1f),
        state = listState,
        contentPadding = cmsUnderBarPadding(),
    ) {
        item {
            Column {
                CmsDirectorySearch(query, onQuery, palette)
                if (directory.total != null || (sortable && people.isNotEmpty())) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp, top = 12.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (directory.total != null) "共 ${directory.total} 人" else "",
                            modifier = Modifier.weight(1f),
                            color = palette.muted,
                            style = MiuixTheme.textStyles.body2,
                        )
                        if (sortable && people.isNotEmpty()) {
                            CmsAuthorSortChip(active = byFans, palette = palette) { byFans = !byFans }
                        }
                    }
                }
            }
        }
        when {
            people.isNotEmpty() -> sections.forEachIndexed { sectionIndex, (title, rows) ->
                item(key = "author-section\u0001$sectionIndex\u0001$title", contentType = "cms-author-section") {
                    CmsDirectoryCard(palette) {
                        // Group names come from the payload. An ungrouped list gets the design's "全部作者",
                        // even when the page also has named groups.
                        val heading = title.ifBlank { "全部作者" }
                        if (heading.isNotBlank()) {
                            Text(
                                heading,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                                color = MiuixTheme.colorScheme.onSurface,
                                style = MiuixTheme.textStyles.title3,
                                fontWeight = FontWeight.SemiBold,
                            )
                        } else {
                            Spacer(Modifier.height(6.dp))
                        }
                        rows.forEachIndexed { index, person ->
                            CmsAuthorRow(
                                catalogId = avatarCatalog,
                                person = person,
                                palette = palette,
                                divider = index < rows.lastIndex,
                                onClick = { onOpen(person) },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
            loading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator()
                }
            }
            error.isNotBlank() -> item { CmsDirectoryMessage(error, onRetry, onVerify) }
            directory.missing -> item { CmsDirectoryMessage("这个源没有作者目录。", onRetry) }
            else -> item { CmsDirectoryMessage("这里还没有作者。", onRetry) }
        }
        if (directory.pending && people.isNotEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun CmsAuthorRow(
    catalogId: String,
    person: CmsAuthor,
    palette: CmsDirectoryPalette,
    divider: Boolean,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().cmsPressed(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CmsAuthorMark(catalogId, person, palette)
            Column(Modifier.weight(1f)) {
                Text(
                    person.name,
                    color = MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.body1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Design shows only "N 粉丝". Without a fan count, keep the works count instead of a blank.
            val counts = person.fans?.takeIf { it.isNotBlank() }?.let { "$it 粉丝" }
                ?: person.works?.takeIf { it.isNotBlank() }?.let { "$it 部" }
                ?: ""
            if (counts.isNotBlank()) {
                Text(
                    counts,
                    modifier = Modifier.padding(start = 8.dp),
                    color = palette.muted,
                    style = MiuixTheme.textStyles.body2,
                    maxLines = 1,
                )
            }
            Icon(
                HolyIcons.Chevron,
                contentDescription = null,
                modifier = Modifier.padding(start = 4.dp).size(18.dp),
                tint = palette.chevron,
            )
        }
        if (divider) {
            Box(
                Modifier
                    .padding(start = 72.dp, end = 16.dp)
                    .fillMaxWidth()
                    .height(0.7.dp)
                    .background(palette.divider),
            )
        }
    }
}

private val CmsAuthorLetterFills = listOf(
    Color(0xFFBFD9F7),
    Color(0xFFB5E6D3),
    Color(0xFFFBE0B8),
    Color(0xFFD6C6F7),
    Color(0xFFF9C3BC),
)

private val CmsAuthorLetterInks = listOf(
    Color(0xFF4F7FB5),
    Color(0xFF3E9A78),
    Color(0xFFC8903A),
    Color(0xFF7C62C4),
    Color(0xFFD8604F),
)

@Composable
private fun CmsAuthorMark(catalogId: String, person: CmsAuthor, palette: CmsDirectoryPalette) {
    val mark = person.name.trim().take(1).ifBlank { "作" }
    val slot = (person.name.hashCode() and 0x7fffffff) % CmsAuthorLetterFills.size
    val fill = if (palette.dark) CmsAuthorLetterFills[slot].copy(alpha = 0.28f) else CmsAuthorLetterFills[slot]
    val ink = if (palette.dark) CmsAuthorLetterFills[slot] else CmsAuthorLetterInks[slot]
    Box(
        Modifier.padding(end = 12.dp).size(44.dp).clip(CircleShape).background(fill),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            mark,
            color = ink,
            style = MiuixTheme.textStyles.title3,
            maxLines = 1,
        )
        if (catalogId.isNotBlank() && person.avatar.isNotBlank()) {
            val avatarPx = with(LocalDensity.current) { 44.dp.roundToPx() }
            val avatar = rememberPluginBitmap(catalogId, person.avatar, size = CoverDecode.box(avatarPx, 1f))
            if (avatar != null) {
                Image(
                    avatar,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.CmsTagBoard(
    directory: CmsTagDirectory,
    query: String,
    loading: Boolean,
    error: String,
    selected: String,
    onQuery: (String) -> Unit,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
    onOpen: (String) -> Unit,
    listState: LazyListState,
) {
    val palette = cmsDirectoryPalette()
    val needle = query.trim()
    val groups = directory.groups.mapNotNull { group ->
        val tags = group.tags.filter { needle.isEmpty() || needle in it.name }
        if (tags.isEmpty()) null else group.copy(tags = tags)
    }
    LazyColumn(
        modifier = Modifier.weight(1f),
        state = listState,
        contentPadding = cmsUnderBarPadding(),
    ) {
        item {
            Column {
                CmsDirectorySearch(query, onQuery, palette)
                val summary = when {
                    directory.groupCount != null && directory.groups.size > 1 -> "共 ${directory.groupCount} 组"
                    directory.total != null -> "共 ${directory.total} 个"
                    directory.groupCount != null -> "共 ${directory.groupCount} 组"
                    else -> ""
                }
                if (summary.isNotBlank()) {
                    Text(
                        summary,
                        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp),
                        color = palette.muted,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
        }
        when {
            loading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator()
                }
            }
            error.isNotBlank() -> item { CmsDirectoryMessage(error, onRetry, onVerify) }
            directory.missing && groups.isEmpty() -> item { CmsDirectoryMessage("这个源没有标签目录。", onRetry) }
            groups.isEmpty() -> item { CmsDirectoryMessage("这里还没有标签。", onRetry) }
            else -> groups.forEachIndexed { groupIndex, group ->
                item(key = "tag-group\u0001$groupIndex\u0001${group.title}", contentType = "cms-tag-group") {
                    CmsDirectoryCard(palette) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 18.dp, top = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(CmsDirectoryDots[groupIndex % CmsDirectoryDots.size]),
                            )
                            Text(
                                group.title.ifBlank { "标签" },
                                modifier = Modifier.padding(start = 8.dp).weight(1f),
                                color = MiuixTheme.colorScheme.onSurface,
                                style = MiuixTheme.textStyles.title3,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                group.tags.size.toString(),
                                modifier = Modifier.padding(start = 8.dp),
                                color = palette.muted,
                                style = MiuixTheme.textStyles.body1,
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            group.tags.forEach { tag ->
                                CmsPlainTagChip(
                                    name = tag.name,
                                    heat = tag.heat,
                                    selected = selected.isNotEmpty() && selected == tag.name,
                                    palette = palette,
                                ) { onOpen(tag.name) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Ordinary (non-glass) capsule. The selected look is the design's blue outline and blue text. */
@Composable
private fun CmsPlainTagChip(
    name: String,
    heat: String?,
    selected: Boolean,
    palette: CmsDirectoryPalette,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val active = selected || pressed
    val shape = CircleShape
    // Active keeps the blue outline fill. Idle dark uses a light veil close to the
    // previous glass fill, plus a thin edge so the capsule stays visible. Light stays chip gray.
    val shell = if (active) {
        Modifier
            .clip(shape)
            .background(palette.accentFill)
            .border(1.5.dp, palette.accentBorder, shape)
    } else if (palette.dark) {
        Modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
    } else {
        Modifier.clip(shape).background(palette.chip)
    }
    Row(
        Modifier
            .height(40.dp)
            .then(shell)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            color = if (active) palette.accent else MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.body1,
            maxLines = 1,
        )
        if (!heat.isNullOrBlank()) {
            Text(
                heat,
                modifier = Modifier.padding(start = 6.dp),
                color = if (active) palette.accentMuted else palette.muted,
                style = MiuixTheme.textStyles.body2,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CmsVerifyErrorCard(error: String, onRetry: () -> Unit, onVerify: () -> Unit) {
    Column(Modifier.padding(horizontal = HolyPageGutterDp.dp)) {
        Text(cmsShownError(error), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
        Row(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(if (catalogWashDark()) 8.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (catalogWashDark()) {
                CmsDarkGlassAction("重试", onClick = onRetry)
                if (cmsNeedsSiteVerify(error)) {
                    CmsDarkGlassAction("去验证", onClick = onVerify)
                }
            } else {
                Text(
                    "重试",
                    modifier = Modifier.clickable(onClick = onRetry),
                    color = MiuixTheme.colorScheme.primary,
                    style = MiuixTheme.textStyles.button,
                )
                if (cmsNeedsSiteVerify(error)) {
                    Text(
                        "去验证",
                        modifier = Modifier.clickable(onClick = onVerify),
                        color = MiuixTheme.colorScheme.primary,
                        style = MiuixTheme.textStyles.button,
                    )
                }
            }
        }
    }
}

@Composable
private fun CmsDirectoryMessage(text: String, onRetry: () -> Unit, onVerify: (() -> Unit)? = null) {
    Column(Modifier.padding(vertical = 12.dp)) {
        Text(cmsShownError(text), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
        Row(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(if (catalogWashDark()) 8.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (catalogWashDark()) {
                CmsDarkGlassAction("重试", onClick = onRetry)
                if (onVerify != null && cmsNeedsSiteVerify(text)) {
                    CmsDarkGlassAction("去验证") { onVerify() }
                }
            } else {
                Text(
                    "重试",
                    modifier = Modifier.clickable(onClick = onRetry),
                    color = MiuixTheme.colorScheme.primary,
                    style = MiuixTheme.textStyles.button,
                )
                if (onVerify != null && cmsNeedsSiteVerify(text)) {
                    Text(
                        "去验证",
                        modifier = Modifier.clickable(onClick = onVerify),
                        color = MiuixTheme.colorScheme.primary,
                        style = MiuixTheme.textStyles.button,
                    )
                }
            }
        }
    }
}

@Composable
private fun CmsDoorBoard(doors: List<CmsDoor>, onOpen: (CmsDoor) -> Unit) {
    val measurer = rememberTextMeasurer()
    val textStyle = MiuixTheme.textStyles.button
    val density = LocalDensity.current
    var cursor = 0
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CmsDoorLayout.rows(doors.size).forEach { count ->
            val row = doors.subList(cursor, cursor + count)
            cursor += count
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cellWidth = (maxWidth - 8.dp * (count - 1)) / count
                val inline = with(density) {
                    row.all { door ->
                        val textWidth = measurer.measure(door.label, style = textStyle, maxLines = 1).size.width.toDp()
                        textWidth + 46.dp <= cellWidth
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { door ->
                        CmsDoorChip(door, Modifier.weight(1f), inline) { onOpen(door) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CmsDoorChip(door: CmsDoor, modifier: Modifier, inline: Boolean, onClick: () -> Unit) {
    val label = @Composable {
        Text(
            door.label,
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.button,
            textAlign = TextAlign.Center,
        )
    }
    CatalogGlassPanel(modifier = modifier.cmsPressed(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (inline) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CmsDoorMark(cmsDoorIcon(door.kind))
                    label()
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CmsDoorMark(cmsDoorIcon(door.kind))
                    label()
                }
            }
        }
    }
}

@Composable
private fun CmsGlassLabel(text: String, onClick: () -> Unit) {
    val dark = catalogWashDark()
    val backdrop = LocalCatalogPageBackdrop.current
    val shape = RoundedCornerShape(16.dp)
    val label = @Composable {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 14.dp),
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.button,
            maxLines = 1,
        )
    }
    if (backdrop != null && isRuntimeShaderSupported()) {
        Box(
            Modifier.heightIn(min = 48.dp).glassPanel(
                backdrop = backdrop,
                shape = GlassShape(16.dp),
                style = GlassDefaults.style(dark),
                shadow = null,
                shading = true,
            ).cmsPressed(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { label() }
    } else {
        Surface(onClick = onClick, shape = shape, color = MiuixTheme.colorScheme.surfaceContainer) {
            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) { label() }
        }
    }
}

/**
 * Dark-mode stand-in for a bare blue text action on the catalog glass pages.
 * Same glass button as the detail tag labels ([CmsGlassLabel]): glassPanel over the
 * page backdrop with the dark glass style, onSurface text. Without a backdrop it
 * falls back to the surfaceContainer pill, like the label's fallback.
 */
@Composable
internal fun CmsDarkGlassAction(
    label: String,
    modifier: Modifier = Modifier,
    ink: Color = MiuixTheme.colorScheme.onSurface,
    style: androidx.compose.ui.text.TextStyle = MiuixTheme.textStyles.button,
    weight: FontWeight? = null,
    onClick: () -> Unit,
) {
    val dark = catalogWashDark()
    val backdrop = LocalCatalogPageBackdrop.current
    val text = @Composable {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            color = ink,
            style = style,
            fontWeight = weight,
            maxLines = 1,
        )
    }
    if (backdrop != null && isRuntimeShaderSupported()) {
        Box(
            modifier.glassPanel(
                backdrop = backdrop,
                shape = GlassShape(16.dp),
                style = GlassDefaults.style(dark),
                shadow = null,
                shading = true,
            ).cmsPressed(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { text() }
    } else {
        Box(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .cmsPressed(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { text() }
    }
}

/**
 * Dark glass fill for pills, search shells, and small cards on catalog wash pages.
 * Same glass as [CmsDoorChip] / [CmsDarkGlassAction]. Light and no-backdrop keep [fallback].
 */
@Composable
internal fun Modifier.cmsDarkGlassFill(
    fallback: Color,
    corner: Dp = 16.dp,
): Modifier {
    val dark = catalogWashDark()
    val backdrop = LocalCatalogPageBackdrop.current
    return if (dark && backdrop != null && isRuntimeShaderSupported()) {
        this.glassPanel(
            backdrop = backdrop,
            shape = GlassShape(corner),
            style = GlassDefaults.style(true),
            shadow = null,
            shading = true,
        )
    } else {
        this.clip(RoundedCornerShape(corner)).background(fallback)
    }
}

@Composable
internal fun CmsDoorMark(icon: ImageVector) {
    Box(
        Modifier.size(28.dp).clip(CircleShape).background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        top.yukonga.miuix.kmp.basic.Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.primary,
        )
    }
}

@Composable
fun CmsDetailScreen(
    library: LibraryViewModel,
    place: ShellPlace,
    onBack: () -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenDetail: (String, String, String, String) -> Unit,
    onSwitchSeason: (String, String, String, String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    val playScope = rememberCoroutineScope()
    val libraryState by library.ui.collectAsStateWithLifecycle()
    val previews = libraryState.coverPreviews != false
    val motion = CmsMotionClock.contentMs(rememberAnimatorScale())
    val catalog = libraryState.catalogs.firstOrNull { it.id == place.cmsCatalogId }
    val plugin = catalog?.sourcePlatform == "plugin"
    val rememberedDetail = if (plugin) library.cachedPluginDetail(place.cmsCatalogId, place.cmsVodId) else null
    var detail by remember(place.cmsVodId) { mutableStateOf(rememberedDetail) }
    var line by remember(place.cmsVodId) { mutableIntStateOf(0) }
    var error by remember(place.cmsVodId) { mutableStateOf("") }
    var loading by remember(place.cmsVodId) { mutableStateOf(rememberedDetail == null) }
    var linesOpen by remember(place.cmsVodId) { mutableStateOf(false) }
    var tab by remember(place.cmsVodId) { mutableStateOf(CmsDetailTab.Episodes) }
    var expanded by remember(place.cmsVodId) { mutableStateOf(false) }
    var blurbOverflow by remember(place.cmsVodId) { mutableStateOf(false) }
    var windowIndex by remember(place.cmsVodId) { mutableIntStateOf(0) }
    var showAll by remember(place.cmsVodId) { mutableStateOf(false) }
    var seasonExtra by remember(place.cmsCatalogId, place.cmsVodId) { mutableStateOf<List<CmsItem>>(emptyList()) }
    var continued by remember(place.cmsVodId) { mutableStateOf(CmsWatch.choose(null, emptyMap(), "", "", emptyList(), emptyList())) }
    LaunchedEffect(place.cmsCatalogId, place.cmsVodId, plugin) {
        if (detail == null) loading = true
        error = ""
        val pages = if (plugin) {
            app.repository.plugins.detailFlow(place.cmsCatalogId, place.cmsVodId, place.cmsStream)
        } else {
            app.repository.cms.detailFlow(place.cmsCatalogId, place.cmsVodId)
        }
        runCatching {
            coroutineScope {
                val scope = this
                launch {
                    var extras = false
                    pages.collect { incoming ->
                        val previous = detail
                        val merged = if (previous == null) {
                            incoming
                        } else {
                            incoming.copy(
                                tags = incoming.tags.ifEmpty { previous.tags },
                                related = incoming.related.ifEmpty { previous.related },
                                seasons = incoming.seasons.ifEmpty { previous.seasons },
                                seriesId = incoming.seriesId.ifBlank { previous.seriesId },
                                season = if (incoming.season > 0) incoming.season else previous.season,
                            )
                        }
                        detail = merged
                        if (plugin) library.keepPluginDetail(place.cmsCatalogId, place.cmsVodId, merged)
                        val remembered = CmsSessions.rememberedLine(place.cmsCatalogId, place.cmsVodId)
                        line = if (remembered != null && remembered in merged.lines.indices) remembered else merged.lineIndex
                        loading = false
                        if (plugin && !extras) {
                            extras = true
                            scope.launch {
                                runCatching {
                                    app.repository.plugins.relatedFlow(place.cmsCatalogId, place.cmsVodId).collect { related ->
                                        if (related.isEmpty()) return@collect
                                        val current = detail ?: return@collect
                                        val next = current.copy(related = related)
                                        detail = next
                                        library.keepPluginDetail(place.cmsCatalogId, place.cmsVodId, next)
                                    }
                                }
                            }
                            if (merged.tags.isEmpty()) {
                                scope.launch {
                                    runCatching {
                                        app.repository.plugins.tagsFlow(place.cmsCatalogId).collect { tags ->
                                            if (tags.isEmpty()) return@collect
                                            val current = detail ?: return@collect
                                            val next = current.copy(tags = (current.tags + tags).distinct())
                                            detail = next
                                            library.keepPluginDetail(place.cmsCatalogId, place.cmsVodId, next)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }.onFailure {
            if (detail == null) error = it.message ?: "详情加载失败"
            loading = false
        }
    }
    val shown = detail
    val seasonChoices = remember(
        shown?.item?.vodId,
        shown?.item?.name,
        shown?.seriesId,
        shown?.season,
        shown?.seasons,
        shown?.related,
        seasonExtra,
    ) {
        if (shown == null) emptyList() else CmsSeasons.options(shown, seasonExtra)
    }
    val currentVodId = shown?.item?.vodId.orEmpty()
    // A source that declares series_id discovers same-series cards through its
    // own search; explicit seasons already present need no extra request.
    LaunchedEffect(
        place.cmsCatalogId,
        place.cmsVodId,
        place.cmsStream,
        shown?.item?.vodId,
        shown?.seriesId,
        shown?.seasons?.size,
        plugin,
    ) {
        seasonExtra = emptyList()
        val current = shown ?: return@LaunchedEffect
        if (!plugin || place.cmsStream == PluginRoutes.POST) return@LaunchedEffect
        if (current.item.kind == PluginRoutes.POST) return@LaunchedEffect
        val series = current.seriesId.ifBlank { current.item.seriesId }.trim()
        if (series.isEmpty() || current.seasons.size >= 2) return@LaunchedEffect
        val query = CmsSeasons.query(current.item.name)
        if (query.isEmpty()) return@LaunchedEffect
        val found = LinkedHashMap<String, CmsItem>()
        try {
            var page = 1
            while (page <= 2) {
                var pageCount = 1
                app.repository.plugins.searchFlow(place.cmsCatalogId, query, page, false).collect { pageData ->
                    pageCount = pageData.pageCount
                    pageData.items.forEach { item ->
                        if (CmsSeasons.sameSeries(series, item)) found.putIfAbsent(item.vodId, item)
                    }
                    if (found.isNotEmpty()) seasonExtra = found.values.toList()
                }
                if (page >= pageCount.coerceAtMost(2)) break
                page += 1
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }
    LaunchedEffect(shown, place.cmsCatalogId, place.cmsVodId) {
        val current = shown ?: return@LaunchedEffect
        val saved = app.settings.readCmsWatch()[CmsWatch.key(place.cmsCatalogId, place.cmsVodId)]?.let(CmsWatch::decode)
        val resume = app.settings.readResumeMap()
        val counts = current.lines.map { it.episodes.size }
        val next = CmsWatch.choose(saved, resume, place.cmsCatalogId, place.cmsVodId, current.lines.map { it.name }, counts)
        continued = next
        if (next.continued) {
            line = next.lineIndex
            windowIndex = CmsEpisodeWindows.indexFor(next.episodeIndex, counts.getOrNull(next.lineIndex) ?: 0)
        }
    }
    // Warm the continue-play (or first) episode address + head bytes before the user taps.
    // Must stay off Main: warmMedia does sync HTTP; running it here freezes CatalogPageSlide
    // and stalls Coil cover resumes (blank hero until the jump). Keep the warm, move the thread.
    LaunchedEffect(shown, continued, line, plugin, catalog) {
        val current = shown ?: return@LaunchedEffect
        val lines = current.lines
        if (lines.isEmpty()) return@LaunchedEffect
        val lineIndex = if (continued.continued) continued.lineIndex else line
        val episodeIndex = if (continued.continued) continued.episodeIndex else 0
        val origin = CmsUrls.origin(catalog?.sourceAccounts.orEmpty())
        val session = CmsPlaybackSession(
            id = "preheat",
            catalogId = place.cmsCatalogId,
            vodId = place.cmsVodId,
            title = current.item.name,
            poster = current.item.pic,
            apiOrigin = origin,
            lines = lines,
            lineIndex = lineIndex.coerceIn(0, lines.lastIndex),
            episodeIndex = episodeIndex.coerceAtLeast(0),
            kind = current.item.typeName,
            lazyPlayback = plugin,
            stream = if (plugin) place.cmsStream else "",
        )
        withContext(Dispatchers.IO) {
            runCatching {
                CmsPlayPreheat.preheatEpisode(app, app.repository.plugins, session)
            }
        }
    }
    val tabFade = remember(place.cmsVodId) { Animatable(1f) }
    var tabPlaced by remember(place.cmsVodId) { mutableStateOf(false) }
    LaunchedEffect(tab) {
        if (!tabPlaced) {
            tabPlaced = true
            tabFade.snapTo(1f)
            return@LaunchedEffect
        }
        if (motion == 0) tabFade.snapTo(1f) else {
            tabFade.snapTo(0f)
            tabFade.animateTo(1f, tween(motion))
        }
    }
    val detailList = androidx.compose.foundation.lazy.rememberLazyListState()
    val detailNavBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    HolyPage(
        title = "",
        pageGlass = true,
        glassHeader = true,
        scrolling = false,
        contentScrolled = detailList.canScrollBackward,
        contentBleed = true,
        navigationIcon = {
            top.yukonga.miuix.kmp.glass.GlassIconButton(onClick = onBack) {
                top.yukonga.miuix.kmp.basic.Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
            }
        },
    ) {
        val hero = place.cmsPic.ifBlank { shown?.item?.pic.orEmpty() }
        val heroCovers = shown?.item?.pics?.filter { it.isNotBlank() }?.distinct()?.takeIf { it.isNotEmpty() }
            ?: listOf(hero).filter { it.isNotBlank() }
        val heroTitle = place.cmsTitle.ifBlank { shown?.item?.name.orEmpty() }
        val cardTop = (LocalConfiguration.current.screenHeightDp * 0.52f).dp.coerceAtLeast(320.dp) * CmsHeroTone.SHARP_END
        val heroHeight = cardTop + CmsHeroTone.CARD_OVERLAP_DP.dp
        LazyColumn(
            state = detailList,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp + detailNavBottom),
        ) {
            item {
                Box(Modifier.fillMaxWidth()) {
                    CmsHeroCover(
                        plugin = plugin && previews,
                        catalogId = place.cmsCatalogId,
                        covers = if (previews) heroCovers else emptyList(),
                        title = heroTitle,
                        sharpFraction = cardTop / heroHeight,
                        modifier = Modifier.fillMaxWidth().height(heroHeight),
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = cardTop),
                    ) {
                        if (loading && shown == null) {
                            val pendingTitle = place.cmsTitle.trim()
                            if (pendingTitle.isNotBlank()) {
                                CatalogGlassCard(modifier = Modifier.padding(horizontal = HolyPageGutterDp.dp)) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(
                                            pendingTitle,
                                            modifier = Modifier.fillMaxWidth(),
                                            color = MiuixTheme.colorScheme.onSurface,
                                            style = MiuixTheme.textStyles.title2,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        InfiniteProgressIndicator(
                                            color = MiuixTheme.colorScheme.primary,
                                            size = 28.dp,
                                        )
                                    }
                                }
                            } else {
                                InfiniteProgressIndicator(
                                    Modifier.padding(top = 24.dp).padding(horizontal = HolyPageGutterDp.dp).align(Alignment.CenterHorizontally),
                                )
                            }
                        }
                        if (error.isNotBlank()) {
                            Text(
                                cmsShownError(error),
                                modifier = Modifier.padding(horizontal = HolyPageGutterDp.dp),
                                color = MiuixTheme.colorScheme.onSurface,
                                style = MiuixTheme.textStyles.body2,
                            )
                        }
                        if (shown != null) {
                            CmsDetailCard(
                                shown = shown,
                                line = line,
                                linesOpen = linesOpen,
                                continued = continued,
                                expanded = expanded,
                                blurbOverflow = blurbOverflow,
                                onExpanded = { expanded = it },
                                onOverflow = { blurbOverflow = it },
                                onLines = { linesOpen = !linesOpen },
                                onLine = { index ->
                                    line = index
                                    linesOpen = false
                                    showAll = false
                                    CmsSessions.rememberLine(place.cmsCatalogId, place.cmsVodId, index)
                                },
                                onTag = onOpenTag,
                                onPlay = { episode ->
                                    val origin = CmsUrls.origin(catalog?.sourceAccounts.orEmpty())
                                    CmsSessions.rememberLine(place.cmsCatalogId, place.cmsVodId, line)
                                    val session = CmsSessions.create(
                                        catalogId = place.cmsCatalogId,
                                        vodId = place.cmsVodId,
                                        title = shown.item.name,
                                        poster = shown.item.pic.ifBlank { place.cmsPic },
                                        apiOrigin = origin,
                                        lines = shown.lines,
                                        lineIndex = line,
                                        episodeIndex = episode,
                                        kind = shown.item.typeName,
                                        lazyPlayback = plugin,
                                        stream = if (plugin) place.cmsStream else "",
                                    )
                                    playScope.launch(Dispatchers.IO) {
                                        runCatching { CmsPlayPreheat.preheatEpisode(app, app.repository.plugins, session) }
                                    }
                                    CmsPlayerActivity.launch(context, session.id)
                                },
                            )
                        }
                    }
                }
            }
            if (seasonChoices.size > 1) {
                item(key = "cms-seasons") {
                    CmsChips(
                        labels = seasonChoices.map(CmsSeasons::label),
                        selected = CmsSeasons.selectedIndex(seasonChoices, currentVodId),
                        gutter = HolyPageGutterDp.dp,
                    ) { index ->
                        val target = seasonChoices.getOrNull(index)
                        if (target != null && target.vodId != currentVodId) {
                            onSwitchSeason(target.vodId, target.name, target.pic, "")
                        }
                    }
                }
            }
            if (shown != null) {
                val episodes = shown.lines.getOrNull(line)?.episodes.orEmpty()
                val tags = (shown.tags + CmsPosterCopy.tagParts(shown.item.tag)).filter { it.isNotBlank() }.distinct()
                val tabs = buildList {
                    if (shown.item.blurb.isNotBlank() || tags.isNotEmpty() || shown.bodyImages.isNotEmpty()) add(CmsDetailTab.Intro)
                    if (episodes.isNotEmpty()) add(CmsDetailTab.Episodes)
                    if (shown.related.isNotEmpty()) add(CmsDetailTab.Related)
                }
                val shownTab = if (tab in tabs) tab else tabs.firstOrNull()
                if (shownTab != null) {
                    item {
                        CmsDetailTabs(tabs, shownTab, Modifier.padding(horizontal = HolyPageGutterDp.dp, vertical = 12.dp)) { tab = it }
                    }
                }
                when (shownTab) {
                    CmsDetailTab.Intro -> {
                        if (shown.item.blurb.isNotBlank()) {
                            item {
                                Text(
                                    shown.item.blurb,
                                    modifier = Modifier.graphicsLayer { alpha = tabFade.value }.padding(horizontal = HolyPageGutterDp.dp, vertical = 8.dp),
                                    color = MiuixTheme.colorScheme.onSurface,
                                    style = MiuixTheme.textStyles.body2,
                                )
                            }
                        }
                        if (plugin && shown.bodyImages.isNotEmpty()) {
                            items(
                                shown.bodyImages.size,
                                key = { index -> "cms-body-image/$index" },
                                contentType = { "cms-body-image" },
                            ) { index ->
                                Box(Modifier.graphicsLayer { alpha = tabFade.value }.padding(horizontal = HolyPageGutterDp.dp, vertical = 8.dp)) {
                                    CmsBodyImage(place.cmsCatalogId, shown.bodyImages[index])
                                }
                            }
                        }
                    }
                    CmsDetailTab.Episodes -> {
                        val ranges = CmsEpisodeWindows.ranges(episodes.size)
                        val active = ranges.getOrNull(windowIndex) ?: ranges.firstOrNull()
                        item {
                            Row(
                                Modifier.graphicsLayer { alpha = tabFade.value }.fillMaxWidth().padding(horizontal = HolyPageGutterDp.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (catalogWashDark()) {
                                    CmsDarkGlassAction("全部 ${episodes.size} 集 >") { showAll = !showAll }
                                } else {
                                    Text(
                                        "全部 ${episodes.size} 集 >",
                                        modifier = Modifier.cmsPressed(onClick = { showAll = !showAll }),
                                        color = MiuixTheme.colorScheme.primary,
                                        style = MiuixTheme.textStyles.button,
                                    )
                                }
                            }
                        }
                        if (ranges.size > 1) {
                            item {
                                Box(Modifier.graphicsLayer { alpha = tabFade.value }) {
                                CmsChips(
                                    labels = ranges.map(CmsEpisodeWindows::label),
                                    selected = windowIndex.coerceIn(0, ranges.lastIndex),
                                    gutter = HolyPageGutterDp.dp,
                                    onSelect = {
                                        windowIndex = it
                                        showAll = false
                                    },
                                )
                                }
                            }
                        }
                        val span = if (showAll || active == null) 0 until episodes.size else active
                        val rowCount = (span.count() + CmsEpisodeGrid.COLUMNS - 1) / CmsEpisodeGrid.COLUMNS
                        items(
                            rowCount,
                            key = { row -> "cms-episode-row/$line/${span.first}-${span.last}/$row" },
                            contentType = { "cms-episode-row" },
                        ) { row ->
                            Row(
                                Modifier.graphicsLayer { alpha = tabFade.value }.fillMaxWidth().padding(horizontal = HolyPageGutterDp.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                repeat(CmsEpisodeGrid.COLUMNS) { column ->
                                    val episodeIndex = span.first + row * CmsEpisodeGrid.COLUMNS + column
                                    if (episodeIndex <= span.last) {
                                        CmsEpisodeChip(
                                            CmsPlayerGestures.episodeChipLabel(episodeIndex),
                                            episodes[episodeIndex].cleartext,
                                            selected = continued.continued && episodeIndex == continued.episodeIndex && line == continued.lineIndex,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            val origin = CmsUrls.origin(catalog?.sourceAccounts.orEmpty())
                                            CmsSessions.rememberLine(place.cmsCatalogId, place.cmsVodId, line)
                                            val session = CmsSessions.create(
                                                catalogId = place.cmsCatalogId,
                                                vodId = place.cmsVodId,
                                                title = shown.item.name,
                                                poster = shown.item.pic.ifBlank { place.cmsPic },
                                                apiOrigin = origin,
                                                lines = shown.lines,
                                                lineIndex = line,
                                                episodeIndex = episodeIndex,
                                                kind = shown.item.typeName,
                                                lazyPlayback = plugin,
                                                stream = if (plugin) place.cmsStream else "",
                                            )
                                            playScope.launch(Dispatchers.IO) {
                                                runCatching { CmsPlayPreheat.preheatEpisode(app, app.repository.plugins, session) }
                                            }
                                            CmsPlayerActivity.launch(context, session.id)
                                        }
                                    } else {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    CmsDetailTab.Related -> {
                        val relatedRows = shown.related.chunked(2)
                        items(
                            relatedRows.size,
                            key = { index -> "cms-related-row/$index/${relatedRows[index].joinToString("|") { it.vodId.ifBlank { it.name } }}" },
                            contentType = { "cms-related-row" },
                        ) { index ->
                            val pair = relatedRows[index]
                            Row(
                                Modifier.graphicsLayer { alpha = tabFade.value }.fillMaxWidth().padding(horizontal = HolyPageGutterDp.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(CmsSourceGrid.SPACING_DP.dp),
                            ) {
                                pair.forEach { related ->
                                    CmsCoverCell(
                                        related,
                                        previews,
                                        Modifier.weight(1f),
                                        pluginCatalog = if (plugin) place.cmsCatalogId else "",
                                        warmCatalog = place.cmsCatalogId,
                                        onTag = onOpenTag,
                                    ) {
                                        onOpenDetail(related.vodId, related.name, related.pic, related.stream)
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    null -> Unit
                }
            }
        }
    }
}

private enum class CmsDetailTab { Intro, Episodes, Related }

@Composable
private fun CmsDetailTabs(
    tabs: List<CmsDetailTab>,
    selected: CmsDetailTab,
    modifier: Modifier,
    onSelect: (CmsDetailTab) -> Unit,
) {
    CatalogGlassCard(modifier) {
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tabs.forEach { item ->
                val on = item == selected
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (on) MiuixTheme.colorScheme.surface else Color.Transparent)
                        .cmsPressed(onClick = { onSelect(item) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when (item) {
                            CmsDetailTab.Intro -> "简介"
                            CmsDetailTab.Episodes -> "选集"
                            CmsDetailTab.Related -> "相关"
                        },
                        color = if (on) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.button,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun CmsDetailCard(
    shown: CmsDetail,
    line: Int,
    linesOpen: Boolean,
    continued: com.holyvideo.app.cms.CmsContinue,
    expanded: Boolean,
    blurbOverflow: Boolean,
    onExpanded: (Boolean) -> Unit,
    onOverflow: (Boolean) -> Unit,
    onLines: () -> Unit,
    onLine: (Int) -> Unit,
    onTag: (String) -> Unit,
    onPlay: (Int) -> Unit,
) {
    val tags = (shown.tags + CmsPosterCopy.tagParts(shown.item.tag)).filter { it.isNotBlank() }.distinct()
    val blurb = shown.item.blurb
    Column(Modifier.fillMaxWidth()) {
    CatalogGlassCard(Modifier.padding(horizontal = HolyPageGutterDp.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                shown.item.name,
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.title2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (tags.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tags.forEach { tag ->
                        CmsGlassLabel(tag) { onTag(tag) }
                    }
                }
            }
            if (blurb.isNotBlank()) {
                Text(
                    blurb,
                    color = MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.body2,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { layout -> if (!expanded) onOverflow(layout.hasVisualOverflow) },
                )
                if (expanded || blurbOverflow) {
                    if (catalogWashDark()) {
                        CmsDarkGlassAction(if (expanded) "收起" else "展开") { onExpanded(!expanded) }
                    } else {
                        Text(
                            if (expanded) "收起" else "展开",
                            modifier = Modifier.cmsPressed(onClick = { onExpanded(!expanded) }),
                            color = MiuixTheme.colorScheme.primary,
                            style = MiuixTheme.textStyles.button,
                        )
                    }
                }
            }
        }
    }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = HolyPageGutterDp.dp).padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MiuixTheme.colorScheme.primary)
                        .cmsPressed(onClick = { onPlay(if (continued.continued) continued.episodeIndex else 0) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("▶", color = MiuixTheme.colorScheme.onPrimary, style = MiuixTheme.textStyles.button)
                        Text(continued.label, color = MiuixTheme.colorScheme.onPrimary, style = MiuixTheme.textStyles.button, maxLines = 1)
                        if (continued.episodeLabel.isNotBlank()) {
                            Text(continued.episodeLabel, color = MiuixTheme.colorScheme.onPrimary, style = MiuixTheme.textStyles.button, maxLines = 1)
                        }
                    }
                }
                if (shown.lines.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .cmsDarkGlassFill(fallback = MiuixTheme.colorScheme.surface, corner = 16.dp)
                            .cmsPressed(onClick = onLines),
                        contentAlignment = Alignment.Center,
                    ) {
                        top.yukonga.miuix.kmp.basic.Icon(
                            CmsLineGlyph,
                            contentDescription = "线路",
                            modifier = Modifier.size(22.dp),
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            val lineMotion = CmsMotionClock.contentMs(rememberAnimatorScale())
            AnimatedVisibility(
                visible = linesOpen,
                enter = if (lineMotion == 0) {
                    EnterTransition.None
                } else {
                    fadeIn(tween(lineMotion)) + expandVertically(tween(lineMotion))
                },
                exit = if (lineMotion == 0) {
                    ExitTransition.None
                } else {
                    fadeOut(tween(lineMotion)) + shrinkVertically(tween(lineMotion))
                },
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.lines.forEachIndexed { index, playLine ->
                        CmsEpisodeChip(playLine.name, cleartext = false, selected = index == line) { onLine(index) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CmsHeroCover(
    plugin: Boolean,
    catalogId: String,
    covers: List<String>,
    title: String,
    sharpFraction: Float,
    modifier: Modifier,
) {
    var missed by remember(covers, catalogId) { mutableStateOf(false) }
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
    val widthPx = if (maxWidth == Dp.Infinity) {
        CoverDecode.MAX_PX
    } else {
        with(density) { maxWidth.roundToPx() }
    }
    val heightPx = if (maxHeight == Dp.Infinity) {
        widthPx
    } else {
        with(density) { maxHeight.roundToPx() }
    }
    val aspect = if (heightPx <= 0) 1f else widthPx.toFloat() / heightPx.toFloat()
    val box = CoverDecode.box(widthPx, aspect)
    val bitmap = if (plugin) {
        rememberPluginBitmap(catalogId, covers, onFailed = { missed = true }, size = box)
    } else {
        rememberCmsBitmap(covers, onFailed = { missed = true }, size = box)
    }
    val live = CmsHeroTone.usesLiveBlur(isRenderEffectSupported())
    // Soft blur used to run inside remember() on the composition thread; when the cover
    // landed mid-slide that hitch stacked with any other Main work. Compute off Main.
    var softened by remember(bitmap) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(bitmap, live) {
        if (bitmap == null || live) {
            softened = null
            return@LaunchedEffect
        }
        val source = bitmap.asAndroidBitmap()
        softened = withContext(Dispatchers.Default) {
            cmsSoftBitmap(source).asImageBitmap()
        }
    }
    // Drop the cover's alpha over the existing HolyPage plate. The fixed wash
    // (or custom photo) remains continuous while the cover scrolls away.
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .cmsHeroMask(
                0f to Color.Black,
                CmsHeroTone.DISSOLVE_START to Color.Black,
                1f to Color.Transparent,
            ),
    ) {
        if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
            Image(
                bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(sharpFraction),
                contentScale = ContentScale.Crop,
            )
            val blurModifier = if (live) {
                Modifier.graphicsLayer {
                    renderEffect = android.graphics.RenderEffect.createBlurEffect(36f, 36f, Shader.TileMode.CLAMP).asComposeRenderEffect()
                    compositingStrategy = CompositingStrategy.Offscreen
                }
            } else {
                Modifier
            }
            val blurred = if (live) bitmap else softened
            if (blurred != null) {
                Image(
                    blurred,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .cmsHeroMask(
                            0f to Color.Transparent,
                            0.32f to Color.Transparent,
                            0.72f to Color.Black,
                            1f to Color.Black,
                        )
                        .then(blurModifier),
                    contentScale = ContentScale.Crop,
                )
            }
        } else if (covers.isEmpty() || missed) {
            CmsLetter(title, Modifier.fillMaxSize())
        }
    }
    }
}

private fun Modifier.cmsHeroMask(vararg stops: Pair<Float, Color>): Modifier = drawWithCache {
    val mask = Brush.verticalGradient(*stops)
    onDrawWithContent {
        drawContent()
        drawRect(brush = mask, blendMode = BlendMode.DstIn)
    }
}

private fun cmsSoftBitmap(source: Bitmap): Bitmap {
    val width = 64
    val height = (width.toFloat() * source.height / source.width.coerceAtLeast(1)).toInt().coerceIn(1, 96)
    val small = Bitmap.createScaledBitmap(source, width, height, true)
    val pixels = IntArray(width * height)
    small.getPixels(pixels, 0, width, 0, 0, width, height)
    val out = IntArray(pixels.size)
    val radius = 2
    for (y in 0 until height) {
        for (x in 0 until width) {
            var alpha = 0
            var red = 0
            var green = 0
            var blue = 0
            var count = 0
            for (ky in -radius..radius) {
                val yy = (y + ky).coerceIn(0, height - 1)
                for (kx in -radius..radius) {
                    val xx = (x + kx).coerceIn(0, width - 1)
                    val color = pixels[yy * width + xx]
                    alpha += (color ushr 24) and 0xFF
                    red += (color ushr 16) and 0xFF
                    green += (color ushr 8) and 0xFF
                    blue += color and 0xFF
                    count += 1
                }
            }
            out[y * width + x] = ((alpha / count) shl 24) or ((red / count) shl 16) or ((green / count) shl 8) or (blue / count)
        }
    }
    val blurred = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    blurred.setPixels(out, 0, width, 0, 0, width, height)
    return blurred
}

private fun railIcon(rail: CmsRail): ImageVector = when (rail.kind) {
    CmsRailKind.Latest -> CmsDoorClock
    CmsRailKind.Ranking -> CmsDoorStar
    CmsRailKind.Channel -> CmsDoorCategory
}

private fun cmsDoorIcon(kind: CmsDoorKind): ImageVector = when (kind) {
    CmsDoorKind.Latest -> CmsDoorClock
    CmsDoorKind.Ranking -> CmsDoorStar
    CmsDoorKind.Topics -> CmsDoorLayers
    CmsDoorKind.Tags -> CmsDoorTag
    CmsDoorKind.Authors -> CmsDoorPerson
}

internal val CmsDoorClock: ImageVector = cmsGlyph(
    "M12,4a8,8 0,1 0,0 16a8,8 0,0 0,0 -16zM12.8,8v4.2l3.2,1.9l-0.8,1.3l-4,-2.4V8z",
)
private val CmsDoorStar: ImageVector = cmsGlyph(
    "M12,3.2l2.4,4.9l5.4,0.8l-3.9,3.8l0.9,5.4L12,15.8L7.2,18.1l0.9,-5.4L4.2,8.9l5.4,-0.8z",
)
private val CmsDoorLayers: ImageVector = cmsGlyph(
    "M4,8l8,-4l8,4l-8,4zM4,12l8,4l8,-4M4,16l8,4l8,-4",
)
private val CmsDoorTag: ImageVector = cmsGlyph(
    "M4,12l8,-8h6v6l-8,8zM15.5,8.5a1.2,1.2 0,1 1,0 -0.1z",
)
private val CmsDoorCategory: ImageVector = cmsGlyph(
    "M5,5h6v6H5zM13,5h6v6h-6zM5,13h6v6H5zM13,13h6v6h-6z",
)
private val CmsDoorPerson: ImageVector = cmsGlyph(
    "M12,5.2a2.6,2.6 0,1 1,0 5.2a2.6,2.6 0,0 1,0 -5.2zM6,18.2c0.6,-3 2.8,-4.4 6,-4.4s5.4,1.4 6,4.4z",
)
private val CmsLineGlyph: ImageVector = cmsGlyph(
    "M5,7h14v2H5zM5,11h14v2H5zM5,15h10v2H5z",
)

@Composable
private fun CmsMarkBadge(label: String) {
    val fill = when (label) {
        "新片" -> Color(Appearance.ACCENT)
        "原创" -> Color(0xFFE6A23C)
        "热播" -> Color(0xFFE85D4C)
        else -> Color(0xFF5C6B82)
    }
    Text(
        label,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(fill)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = Color.White,
        style = MiuixTheme.textStyles.footnote2,
        maxLines = 1,
    )
}

@Composable
private fun CmsScoreBadge(score: String, modifier: Modifier) {
    Row(
        modifier
            .padding(8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        top.yukonga.miuix.kmp.basic.Icon(
            CmsDoorStar,
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = Color(0xFFFFC14D),
        )
        Text(score, color = Color.White, style = MiuixTheme.textStyles.footnote2, maxLines = 1)
    }
}

private fun cmsGlyph(path: String): ImageVector = ImageVector.Builder(
    name = "Door",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(pathData = PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black))
}.build()

@Composable
internal fun SubscriptionImportForm(library: LibraryViewModel) {
    val preview by library.subscription.collectAsStateWithLifecycle()
    val error by library.subscriptionError.collectAsStateWithLifecycle()
    val busy by library.subscriptionBusy.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) library.previewSubscriptionFile(uri)
    }
    val motion = CmsMotionClock.contentMs(rememberAnimatorScale())
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).animateContentSize(tween(motion))) {
        Text(
            "粘贴 JSON、分享码、选择 .json / .txt，或粘贴 HTTPS 清单或插件包地址。资源来自你导入的站点。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote1,
        )
        ImportGlassField(
            value = text,
            onValueChange = { text = it },
            label = "订阅 JSON 或分享码",
            modifier = Modifier.padding(top = 12.dp),
        )
        Box(Modifier.padding(top = 12.dp)) {
            FullButton(
                label = "解析文本",
                enabled = !busy && text.isNotBlank(),
                onClick = { library.previewSubscriptionText(text) },
            )
        }
        ImportGlassField(
            value = url,
            onValueChange = { url = it },
            label = "订阅清单地址",
            modifier = Modifier.padding(top = 12.dp),
            singleLine = true,
        )
        Box(Modifier.padding(top = 12.dp)) {
            FullButton(
                label = if (busy) "正在拉取" else "拉取清单",
                enabled = !busy && url.isNotBlank(),
                onClick = { library.previewSubscriptionUrl(url) },
            )
        }
        Box(Modifier.padding(top = 12.dp)) {
            FullButton(
                label = "选择文件",
                enabled = !busy,
                primary = true,
                onClick = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) },
            )
        }
        if (error.isNotBlank()) {
            Text(error, modifier = Modifier.padding(top = 12.dp), color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.body2)
        }
        if (preview != null) SubscriptionPreview(preview!!, busy, library)
        val plugins by library.pluginPreview.collectAsStateWithLifecycle()
        if (plugins != null) PluginPreview(plugins!!, busy, library)
    }
}

@Composable
private fun PluginPreview(
    preview: PluginPreviewUi,
    busy: Boolean,
    library: LibraryViewModel,
) {
    val probe by library.pluginProbe.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        SectionLabel("插件预览")
        Text(
            "默认不勾选。确认后写入资源页，不会自动播放。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote1,
        )
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("全选", modifier = Modifier.clickable { library.selectAllPlugins() }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
            Text("全不选", modifier = Modifier.clickable { library.selectNonePlugins() }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
            Text("只选可用", modifier = Modifier.clickable { library.selectAvailablePlugins() }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
        }
        preview.items.forEach { item ->
            ToggleRow(
                title = item.name,
                summary = listOf(item.version, item.summary, cmsShownError(probe[item.id].orEmpty()), if (item.installed) "已安装" else "").filter { it.isNotBlank() }.joinToString(" · "),
                checked = item.id in preview.selected,
                extra = {
                    Text(
                        "单源再检",
                        modifier = Modifier.clickable { library.retestPlugin(item.id) }.padding(8.dp),
                        color = MiuixTheme.colorScheme.primary,
                        style = MiuixTheme.textStyles.button,
                    )
                },
                onCheckedChange = { library.togglePlugin(item.id) },
            )
        }
        Box(Modifier.padding(top = 12.dp)) {
            FullButton(
                label = if (busy) "正在导入" else "导入所选",
                enabled = !busy && preview.selected.isNotEmpty(),
                primary = true,
                onClick = { library.confirmPlugins() },
            )
        }
    }
}

@Composable
private fun SubscriptionPreview(
    preview: SubscriptionPreviewUi,
    busy: Boolean,
    library: LibraryViewModel,
) {
    var filter by remember { mutableStateOf("") }
    val visible = preview.items.filter { filter.isBlank() || filter.trim() in it.name || filter.trim() in it.host }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        if (preview.notice.isNotBlank()) {
            Text(preview.notice, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
        }
        SectionLabel("预览")
        CatalogGlassCard {
            Text(
                "可选 ${preview.items.size} · 已装 ${preview.items.count { it.installed }} · 跳过 HTTP ${preview.httpSkipped} · 去重 ${preview.deduped}",
                modifier = Modifier.padding(16.dp),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.body2,
            )
            if (preview.rejected > 0 || preview.overLimit > 0) {
                Text(
                    "拒绝 ${preview.rejected} · 超出上限 ${preview.overLimit}",
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                )
            }
        }
        ImportGlassField(
            value = filter,
            onValueChange = { filter = it },
            label = "按名称筛选",
            modifier = Modifier.padding(top = 12.dp),
            singleLine = true,
        )
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("全选", modifier = Modifier.clickable { library.selectAllSubscriptions() }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
            Text("全不选", modifier = Modifier.clickable { library.selectNoneSubscriptions() }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
            Text("只选未安装", modifier = Modifier.clickable { library.selectNewSubscriptions() }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
            Text("一键选可用", modifier = Modifier.clickable { library.selectAvailableSubscriptions() }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
        }
        val probe by library.subscriptionProbe.collectAsStateWithLifecycle()
        val missing by library.subscriptionMissing.collectAsStateWithLifecycle()
        val passed = probe.values.count { it.ok }
        val failed = probe.values.count { !it.ok }
        Text(
            CmsProbe.progress(probe.size, preview.items.size, passed, failed),
            modifier = Modifier.padding(start = 8.dp, top = 4.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote1,
        )
        visible.forEach { site ->
            val mark = probe[site.api]
            val state = when {
                site.cleartext -> "明文 HTTP"
                mark == null -> "探测中"
                else -> mark.detail
            }
            ToggleRow(
                title = site.name,
                summary = listOf(site.host, state, if (site.installed) "已导入" else "").filter { it.isNotBlank() }.joinToString(" · "),
                checked = site.api in preview.selected,
                extra = {
                    Text(
                        "检测",
                        modifier = Modifier.cmsPressed(onClick = { library.retestSubscription(site.api) }).padding(8.dp),
                        color = MiuixTheme.colorScheme.primary,
                        style = MiuixTheme.textStyles.button,
                    )
                },
                onCheckedChange = { library.toggleSubscription(site.api) },
            )
        }
        if (missing.isNotEmpty()) {
            CatalogGlassCard(Modifier.padding(top = 12.dp)) {
                Text(
                    "清单里已没有，要删掉吗",
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
                    color = MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.body1,
                )
                Text(
                    missing.joinToString("、") { seed ->
                        val host = com.holyvideo.app.cms.CmsUrls.host(seed.api)
                        if (host.isBlank()) seed.name else "${seed.name}（$host）"
                    },
                    modifier = Modifier.padding(16.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                )
                Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("保留", modifier = Modifier.clickable { library.confirmSubscription(removeMissing = false) }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
                    Text("删掉", modifier = Modifier.clickable { library.confirmSubscription(removeMissing = true) }.padding(8.dp), color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
                }
            }
        }
        Box(Modifier.padding(top = 12.dp)) {
            FullButton(
                label = if (busy) "正在导入" else "导入所选",
                enabled = !busy && preview.selected.isNotEmpty(),
                primary = true,
                onClick = { library.confirmSubscription() },
            )
        }
    }
}

@Composable
private fun CmsChips(
    labels: List<String>,
    selected: Int,
    gutter: Dp = 4.dp,
    onSelect: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val frames = remember { mutableStateMapOf<Int, Pair<Int, Int>>() }
    val motion = CmsMotionClock.contentMs(rememberAnimatorScale())
    LaunchedEffect(selected, labels, frames[selected], scroll.viewportSize, scroll.maxValue) {
        val frame = frames[selected] ?: return@LaunchedEffect
        val margin = with(density) { 8.dp.roundToPx() }
        val target = CmsChipReveal.offset(
            viewport = scroll.viewportSize,
            content = scroll.maxValue + scroll.viewportSize,
            chipStart = frame.first,
            chipWidth = frame.second,
            current = scroll.value,
            margin = margin,
        )
        if (target != scroll.value) scroll.animateScrollTo(target, tween(motion))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(start = gutter, end = gutter, top = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val darkGlass = catalogWashDark()
        labels.forEachIndexed { index, label ->
            val on = index == selected
            val position = Modifier
                .heightIn(min = 48.dp)
                .onGloballyPositioned { coordinates ->
                    val start = coordinates.positionInParent().x.roundToInt()
                    val width = coordinates.size.width
                    val known = frames[index]
                    if (known == null || known.first != start || known.second != width) {
                        frames[index] = start to width
                    }
                }
            if (darkGlass && !on) {
                // Idle dark filter: source-home glass. Selected stays primary below.
                Box(
                    position
                        .cmsDarkGlassFill(fallback = colors.surfaceContainer, corner = 16.dp)
                        .clickable { onSelect(index) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = colors.onSurface,
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                    )
                }
            } else {
                val fill by animateColorAsState(
                    if (on) colors.primary else colors.surfaceContainer,
                    tween(motion),
                    label = "cms-chip",
                )
                val ink by animateColorAsState(
                    if (on) colors.onPrimary else colors.onSurface,
                    tween(motion),
                    label = "cms-chip-ink",
                )
                Surface(
                    onClick = { onSelect(index) },
                    modifier = position,
                    shape = RoundedCornerShape(16.dp),
                    color = fill,
                ) {
                    Box(
                        Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = ink,
                            style = MiuixTheme.textStyles.button,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginChoiceLayer(
    plugin: Boolean,
    sheet: PluginSheet?,
    library: LibraryViewModel,
    modifier: Modifier = Modifier,
) {
    var held by remember { mutableStateOf<PluginSheet?>(null) }
    val shown = sheet ?: held
    androidx.compose.runtime.SideEffect {
        if (sheet != null) held = sheet
    }
    val motion = rememberAnimatorScale() > 0f
    AnimatedVisibility(
        visible = plugin && sheet != null && shown != null,
        modifier = modifier,
        enter = if (motion) {
            fadeIn(GlassMotion.transformContentMaterial(true)) +
                scaleIn(GlassMotion.transformBounds(true), initialScale = GlassMotion.POPUP_ENTER_SCALE)
        } else {
            EnterTransition.None
        },
        exit = if (motion) {
            fadeOut(GlassMotion.transformContentMaterial(false)) +
                scaleOut(GlassMotion.transformBounds(false), targetScale = GlassMotion.POPUP_EXIT_SCALE)
        } else {
            ExitTransition.None
        },
    ) {
        if (shown != null) {
            PluginChoicePanel(
                shown,
                onChoose = { library.choosePluginSheet(it) },
                onClose = { library.dismissPluginSheet() },
            )
        }
    }
}

@Composable
private fun PluginChoicePanel(
    sheet: PluginSheet,
    onChoose: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val windowCap = PortraitSheet.maxHeightDp(LocalConfiguration.current.screenHeightDp).dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cap = if (maxHeight == Dp.Infinity) windowCap else minOf(maxHeight, windowCap)
        val sheetCorner = CmsSheetChrome.RADIUS_DP.dp
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = cap)
                .cmsDarkGlassFill(fallback = MiuixTheme.colorScheme.surfaceContainer, corner = sheetCorner)
                .padding(16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    sheet.kind,
                    modifier = Modifier.weight(1f),
                    color = MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.body1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (catalogWashDark()) {
                    CmsDarkGlassAction("关闭", onClick = onClose)
                } else {
                    Box(
                        Modifier.heightIn(min = 48.dp).clickable(onClick = onClose).padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "关闭",
                            color = MiuixTheme.colorScheme.primary,
                            style = MiuixTheme.textStyles.button,
                        )
                    }
                }
            }
            if (sheet.note.isNotBlank()) {
                Text(
                    cmsShownError(sheet.note),
                    modifier = Modifier.padding(top = 4.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (sheet.busy && sheet.rows.isEmpty()) {
                    InfiniteProgressIndicator(Modifier.padding(top = 12.dp))
                }
                sheet.rows.forEachIndexed { index, row ->
                    val timing = when {
                        row.latencyMs >= 0 -> "${row.latencyMs}ms"
                        sheet.busy -> "检测中"
                        else -> "不可用"
                    }
                    val mark = if (row.selected) " · 当前" else ""
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onChoose(index) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            "${row.label} · $timing$mark",
                            color = MiuixTheme.colorScheme.onSurface,
                            style = MiuixTheme.textStyles.body2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CmsCoverCell(
    item: CmsItem,
    previews: Boolean,
    modifier: Modifier = Modifier,
    bytes: (suspend (String) -> ByteArray?)? = null,
    pluginCatalog: String = "",
    warmCatalog: String = "",
    reload: Int = 0,
    onTag: ((String) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val post = item.kind == PluginRoutes.POST
    val badge = if (post) "帖子" else CmsPosterCopy.episodeBadge(item.remarks, item.playFrom, item.playUrl)
    val meta = CmsPosterCopy.metaLine(if (post) "" else item.score, item.tag, item.typeName, item.area)
    val score = if (post) null else CmsPosterCopy.scoreText(item.score)
    val hits = CmsPosterCopy.hitsText(item.hits) ?: CmsPosterCopy.durationText(item.duration)
    val marks = CmsPosterCopy.marks(item.marks)
    val tag = CmsPosterCopy.tagParts(item.tag).firstOrNull()
    val frame = CmsPosterFrame.FRAME_ASPECT
    val covers = item.pics.filter { it.isNotBlank() }.distinct().ifEmpty { listOf(item.pic).filter { it.isNotBlank() } }
    val waiting = previews && covers.isNotEmpty()
    var missed by remember(covers, pluginCatalog, reload) { mutableStateOf(false) }
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier) {
    val widthPx = if (maxWidth == Dp.Infinity) 360 else with(density) { maxWidth.roundToPx() }
    val box = CoverDecode.box(widthPx, frame)
    val painted = rememberPluginPaint(
        pluginCatalog,
        if (pluginCatalog.isNotBlank() && waiting) covers else emptyList(),
        reload,
        onFailed = { missed = true },
        size = box,
    )
    val cmsBitmap = rememberCmsBitmap(
        if (pluginCatalog.isBlank() && waiting) covers else emptyList(),
        bytes,
        onFailed = { missed = true },
        size = box,
    )
    val bitmap = if (pluginCatalog.isNotBlank()) painted?.bitmap else cmsBitmap
    val fromMemory = pluginCatalog.isNotBlank() && painted?.fromMemory == true
    val fade = remember(bitmap) { Animatable(0f) }
    LaunchedEffect(bitmap, fromMemory) {
        when {
            bitmap == null -> fade.snapTo(0f)
            pluginCatalog.isBlank() || fromMemory -> fade.snapTo(1f)
            else -> fade.animateTo(1f, tween(180))
        }
    }
    LaunchedEffect(warmCatalog, pluginCatalog, item.vodId, item.stream) {
        val catalog = warmCatalog.ifBlank { pluginCatalog }
        val vodId = item.vodId
        if (catalog.isBlank() || vodId.isBlank()) return@LaunchedEffect
        try {
            CmsDetailPrefetch.runVisible {
                if (pluginCatalog.isNotBlank()) {
                    app.repository.plugins.warmDetail(catalog, vodId, item.stream)
                } else {
                    app.repository.cms.warmDetail(catalog, vodId)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }
    Column(
        Modifier.fillMaxWidth().cmsPressed(
            onPress = {
                val catalog = warmCatalog.ifBlank { pluginCatalog }
                val vodId = item.vodId
                if (catalog.isBlank() || vodId.isBlank()) return@cmsPressed
                scope.launch {
                    runCatching {
                        if (pluginCatalog.isNotBlank()) {
                            app.repository.plugins.prefetchDetail(catalog, vodId, item.stream)
                        } else {
                            app.repository.cms.prefetchDetail(catalog, vodId)
                        }
                    }
                }
            },
            onClick = onClick,
        ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(frame)
                .clip(RoundedCornerShape(18.dp)),
        ) {
            if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
                Image(
                    bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = if (pluginCatalog.isBlank()) 1f else fade.value
                    },
                    contentScale = ContentScale.Crop,
                )
            } else if (!waiting || missed) {
                CmsLetter(item.name, Modifier.fillMaxSize())
            }
            if (marks.isNotEmpty() && (bitmap != null || !waiting || missed)) {
                Column(Modifier.align(Alignment.TopStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    marks.forEach { mark -> CmsMarkBadge(mark) }
                }
            }
            if (score != null && (bitmap != null || !waiting || missed)) {
                CmsScoreBadge(score, Modifier.align(Alignment.TopEnd))
            }
            if (!badge.isNullOrBlank() && (bitmap != null || !waiting || missed)) {
                CmsCountBadge(badge, Modifier.align(Alignment.BottomStart))
            }
            if (hits != null && (bitmap != null || !waiting || missed)) {
                CmsCountBadge(hits, Modifier.align(Alignment.BottomEnd))
            }
        }
        Text(
            item.name,
            modifier = Modifier.padding(top = 8.dp),
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.body2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            meta.ifBlank { " " },
            modifier = Modifier
                .padding(top = 2.dp)
                .then(
                    if (tag != null && onTag != null) {
                        Modifier.clickable { onTag(tag) }
                    } else {
                        Modifier
                    },
                ),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    }
}

@Composable
private fun CmsCountBadge(label: String, modifier: Modifier) {
    Text(
        label,
        modifier = modifier
            .padding(8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = androidx.compose.ui.graphics.Color.White,
        style = MiuixTheme.textStyles.footnote2,
        maxLines = 1,
    )
}

@Composable
private fun CmsDetailGroup(title: String, summary: String? = null, content: @Composable () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(title, color = colors.onSurface, style = styles.body1, maxLines = 1)
        if (!summary.isNullOrBlank()) {
            Text(
                summary,
                modifier = Modifier.padding(top = 2.dp),
                color = colors.onSurfaceVariantSummary,
                style = styles.footnote1,
                maxLines = 2,
            )
        }
        Box(Modifier.fillMaxWidth().padding(top = 10.dp)) { content() }
    }
}

@Composable
internal fun CmsEpisodeChip(
    label: String,
    cleartext: Boolean,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ink = when {
        selected -> colors.onPrimary
        cleartext -> colors.primary
        else -> colors.onSurface
    }
    // Selected stays primary. Idle dark uses source-home glass; light keeps surfaceContainer.
    val shell = if (selected) {
        Modifier.clip(RoundedCornerShape(16.dp)).background(colors.primary)
    } else {
        Modifier.cmsDarkGlassFill(fallback = colors.surfaceContainer, corner = 16.dp)
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .then(shell)
            .cmsPressed(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = ink, style = MiuixTheme.textStyles.button, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CmsSourceSearch(
    query: String,
    onQuery: (String) -> Unit,
    onSubmit: () -> Unit,
    label: String = "搜索这个站点",
    onFocusChange: (Boolean) -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    fun submit() {
        onSubmit()
        keyboard?.hide()
    }
    ImportGlassField(
        value = query,
        onValueChange = onQuery,
        label = label,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(
            onSearch = { submit() },
            onDone = { submit() },
            onGo = { submit() },
            onSend = { submit() },
        ),
        trailingIcon = {
            Box(
                Modifier.size(40.dp).cmsPressed(onClick = { submit() }),
                contentAlignment = Alignment.Center,
            ) {
                top.yukonga.miuix.kmp.basic.Icon(
                    CmsSearchGlyph,
                    contentDescription = "搜索",
                    modifier = Modifier.size(22.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        },
        onFocusChange = onFocusChange,
    )
}

@Composable
private fun CmsSearchSuggestPanel(
    historyWords: List<String>,
    hotTitles: List<String>,
    showHot: Boolean,
    onClearHistory: () -> Unit,
    onPickWord: (String) -> Unit,
    onSwapHot: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (historyWords.isNotEmpty()) {
            CmsSearchHistoryBlock(historyWords, onClearHistory, onPickWord)
        }
        if (showHot && hotTitles.isNotEmpty()) {
            CmsSearchHotCard(hotTitles, onPickWord, onSwapHot)
        }
    }
}

@Composable
private fun CmsSearchHistoryBlock(
    words: List<String>,
    onClear: () -> Unit,
    onPick: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "搜索历史",
                modifier = Modifier.weight(1f),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.subtitle,
                maxLines = 1,
            )
            Box(
                Modifier
                    .size(36.dp)
                    .cmsPressed(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                top.yukonga.miuix.kmp.basic.Icon(
                    HolyIcons.Trash,
                    contentDescription = "清空搜索历史",
                    modifier = Modifier.size(20.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 4.dp),
        ) {
            items(words, key = { it }, contentType = { "cms-history-word" }) { word ->
                CmsSearchHistoryChip(word) { onPick(word) }
            }
        }
    }
}

@Composable
private fun CmsSearchHistoryChip(label: String, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = 36.dp)
            .cmsDarkGlassFill(fallback = colors.surfaceContainer, corner = 999.dp)
            .cmsPressed(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = colors.onSurface,
            style = MiuixTheme.textStyles.body2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CmsSearchHotCard(
    titles: List<String>,
    onPick: (String) -> Unit,
    onSwap: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val left = titles.take(4)
    val right = titles.drop(4).take(4)
    // Light keeps the white card from the design. Dark uses the source-home label
    // glass (CatalogGlassPanel) so the light onSurface text stays readable.
    val panel: @Composable (@Composable ColumnScope.() -> Unit) -> Unit = if (catalogWashDark()) {
        { body -> CatalogGlassPanel(content = body) }
    } else {
        { body ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                modifier = Modifier.fillMaxWidth(),
            ) { Column(content = body) }
        }
    }
    panel {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                top.yukonga.miuix.kmp.basic.Icon(
                    CmsHotFlameGlyph,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = colors.primary,
                )
                Text(
                    "热搜榜",
                    modifier = Modifier.padding(start = 6.dp).weight(1f),
                    color = colors.onSurface,
                    style = MiuixTheme.textStyles.subtitle,
                    maxLines = 1,
                )
                Row(
                    Modifier.cmsPressed(onClick = onSwap),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    top.yukonga.miuix.kmp.basic.Icon(
                        HolyIcons.Rotate,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = colors.onSurfaceVariantSummary,
                    )
                    Text(
                        "换一换",
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    left.forEachIndexed { index, title ->
                        CmsSearchHotRow(rank = index + 1, title = title) { onPick(title) }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    right.forEachIndexed { index, title ->
                        CmsSearchHotRow(rank = index + 5, title = title) { onPick(title) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CmsSearchHotRow(rank: Int, title: String, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val rankColor = if (rank <= 3) colors.primary else colors.onSurfaceVariantSummary
    Row(
        Modifier
            .fillMaxWidth()
            .cmsPressed(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            rank.toString(),
            modifier = Modifier.width(18.dp),
            color = rankColor,
            style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
        )
        Text(
            title,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            color = colors.onSurface,
            style = MiuixTheme.textStyles.body2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val CmsHotFlameGlyph: ImageVector = ImageVector.Builder(
    name = "HotFlame",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = PathParser().parsePathString(
            "M12,2c0,0 5,5.2 5,10.2C17,15.8 14.8,18 12,18s-5,-2.2 -5,-5.8C7,7.2 12,2 12,2z" +
                "M12,18c2.2,0 4,1.6 4,3.5S14.2,23 12,23s-4,-0.9 -4,-2.5S9.8,18 12,18z",
        ).toNodes(),
        fill = SolidColor(Color.Black),
    )
}.build()

/** Horizontal ellipsis for the tag and author directory headers. */
private val CmsMoreAcrossGlyph: ImageVector = ImageVector.Builder(
    name = "MoreAcross",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = PathParser().parsePathString(
            "M6.4,12a1.6,1.6 0,1 1,-3.2 0a1.6,1.6 0,1 1,3.2 0z" +
                "M13.6,12a1.6,1.6 0,1 1,-3.2 0a1.6,1.6 0,1 1,3.2 0z" +
                "M20.8,12a1.6,1.6 0,1 1,-3.2 0a1.6,1.6 0,1 1,3.2 0z",
        ).toNodes(),
        fill = SolidColor(Color.Black),
    )
}.build()

/** Fan counts as the plugins write them: "2029", "1,234", "1.3万", "2亿". */
internal object CmsAuthorFans {
    private val PATTERN = Regex("""^(\d+(?:\.\d+)?)\s*(万|萬|亿|億|[wWkK])?$""")

    fun parse(raw: String?): Double? {
        var text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        text = text.replace(",", "").replace("，", "").removeSuffix("粉丝").removeSuffix("粉絲").trim()
        val match = PATTERN.matchEntire(text) ?: return null
        val base = match.groupValues[1].toDoubleOrNull() ?: return null
        val scale = when (match.groupValues[2]) {
            "万", "萬", "w", "W" -> 10_000.0
            "亿", "億" -> 100_000_000.0
            "k", "K" -> 1_000.0
            else -> 1.0
        }
        return base * scale
    }

    /** Most fans first. Authors without a readable fan count go last and keep their original order. */
    fun byFans(people: List<CmsAuthor>): List<CmsAuthor> {
        val (known, unknown) = people.partition { parse(it.fans) != null }
        return known.sortedByDescending { parse(it.fans) } + unknown
    }
}

/** Design's "按粉丝排序" entry: plain gray text with a small downward triangle, no pill. Tap toggles. */
@Composable
private fun CmsAuthorSortChip(active: Boolean, palette: CmsDirectoryPalette, onClick: () -> Unit) {
    val ink = if (active) palette.accent else if (palette.dark) Color(0xFFB0B0B6) else Color(0xFF6B6B6B)
    Row(
        Modifier
            .clickable(onClick = onClick)
            .padding(start = 4.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "按粉丝排序",
            color = ink,
            style = MiuixTheme.textStyles.body2,
            maxLines = 1,
        )
        Spacer(Modifier.width(4.dp))
        androidx.compose.foundation.Canvas(Modifier.size(width = 9.dp, height = 6.dp)) {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width / 2f, size.height)
                close()
            }
            drawPath(path, ink)
        }
    }
}

private val CmsSearchGlyph: ImageVector = ImageVector.Builder(
    name = "Search",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = PathParser().parsePathString(
            "M15.5,14h-0.79l-0.28,-0.27A6.47,6.47 0,0 0,16 9.5 6.5,6.5 0,1 0,9.5 16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
        ).toNodes(),
        fill = SolidColor(androidx.compose.ui.graphics.Color.Black),
    )
}.build()

@Composable
private fun CmsBodyImage(catalogId: String, url: String) {
    var missed by remember(catalogId, url) { mutableStateOf(false) }
    val bitmap = rememberPluginBitmap(catalogId, url, onFailed = { missed = true })
    val ratio = if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
        bitmap.width.toFloat() / bitmap.height.toFloat()
    } else {
        16f / 9f
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer),
    ) {
        if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
            Image(
                bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else if (missed) {
            CmsLetter("图", Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun CmsLetter(name: String, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(MiuixTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).ifBlank { "订" }, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.title2)
    }
}

@Composable
internal fun Modifier.cmsPressed(
    enabled: Boolean = true,
    onPress: () -> Unit = {},
    onClick: () -> Unit,
): Modifier {
    val motion = CmsMotionClock.pressMs(rememberAnimatorScale())
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressAction by rememberUpdatedState(onPress)
    LaunchedEffect(pressed) {
        if (pressed && enabled) pressAction()
    }
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = tween(motion),
        label = "cms-press",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(
        enabled = enabled,
        interactionSource = interaction,
        indication = null,
        onClick = onClick,
    )
}

internal object CmsHomeMemory {
    private const val CAP = 4
    private val order = ArrayDeque<String>()
    private val pages = LinkedHashMap<String, Snapshot>()

    data class Snapshot(val doors: List<CmsDoor>, val rails: List<CmsRailRow>)

    fun recall(catalogId: String): Snapshot? = synchronized(pages) { pages[catalogId] }

    fun keep(catalogId: String, doors: List<CmsDoor>, rails: List<CmsRailRow>) {
        if (catalogId.isBlank() || (doors.isEmpty() && rails.isEmpty())) return
        synchronized(pages) {
            pages[catalogId] = Snapshot(doors, rails)
            order.remove(catalogId)
            order.addLast(catalogId)
            while (order.size > CAP) pages.remove(order.removeFirst())
        }
    }

    fun forget(catalogId: String) {
        if (catalogId.isBlank()) return
        synchronized(pages) {
            pages.remove(catalogId)
            order.remove(catalogId)
        }
    }
}

@Composable
internal fun CmsShellBack(place: ShellPlace, library: LibraryViewModel): () -> Unit {
    return {
        val next = ShellNavigation.back(place)
        if (next != null) library.requestPlace(next)
    }
}


@Composable
private fun CmsHomeDramaWidget(
    catalogId: String,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    onContinue: () -> Unit,
) {
    if (catalogId.isBlank()) return
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    val history by app.repository.dramaSpace.observeHistory(catalogId).collectAsStateWithLifecycle(emptyList())
    val favorites by app.repository.dramaSpace.observeFavorites(catalogId).collectAsStateWithLifecycle(emptyList())
    val latest = history.firstOrNull()
    val latestFavorite = favorites.firstOrNull()
    val scope = rememberCoroutineScope()
    HomeDramaWidgetCard(
        catalogId = catalogId,
        latest = latest,
        latestFavorite = latestFavorite,
        favoriteCount = favorites.size,
        onContinue = {
            val row = latest
            if (row == null) {
                val fav = latestFavorite
                if (fav != null) onContinue()
                else onContinue()
                return@HomeDramaWidgetCard
            }
            scope.launch {
                val plugin = catalogId.startsWith("plugin.")
                val detail = withContext(Dispatchers.IO) {
                    runCatching {
                        if (plugin) app.repository.plugins.detail(catalogId, row.dramaId, row.stream)
                        else app.repository.cms.detail(catalogId, row.dramaId)
                    }.getOrNull()
                }
                if (detail == null) {
                    onContinue()
                    return@launch
                }
                val session = CmsSessions.create(
                    catalogId = catalogId,
                    vodId = row.dramaId,
                    title = detail.item.name.ifBlank { row.title },
                    poster = detail.item.pic.ifBlank { row.coverUrl },
                    apiOrigin = "",
                    lines = detail.lines,
                    lineIndex = row.lineIndex,
                    episodeIndex = row.episodeIndex,
                    kind = detail.item.typeName,
                    lazyPlayback = plugin,
                    stream = row.stream,
                    startPositionMs = row.positionMs,
                )
                CmsPlayerActivity.launch(context, session.id)
            }
        },
        onOpenFavorites = onOpenFavorites,
        onOpenHistory = onOpenHistory,
        modifier = Modifier.padding(top = 12.dp),
    )
}
