package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.holyvideo.app.leepark.LocalParkBackgroundBackdrop
import com.holyvideo.app.leepark.miuix3.*
import com.holyvideo.app.ui.compose.CatalogGlassPanel
import com.holyvideo.app.ui.compose.CatalogWashTone
import com.holyvideo.app.ui.compose.LocalCatalogPageBackdrop
import com.holyvideo.app.ui.compose.rememberCatalogBackdrop
import com.holyvideo.app.ui.compose.liquid.rememberCombinedBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior as MiuixScrollBehaviorState
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassScrollableTabRow
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import uniffi.park_ffi.LibraryWork
import uniffi.park_ffi.ProgressStore
import uniffi.park_ffi.StorageException

private val discoverLabelFallbacks: Map<String, Map<String, String>> = mapOf(
    "换站" to mapOf(
        "zh-Hans" to "换站", "zh-Hant" to "換站", "en" to "Switch site",
        "ja" to "サイト切替", "ko" to "사이트 변경", "es" to "Cambiar sitio",
        "ru" to "Сменить сайт", "ar" to "تبديل الموقع",
    ),
    "显示设置" to mapOf(
        "zh-Hans" to "显示设置", "zh-Hant" to "顯示設定", "en" to "Display settings",
        "ja" to "表示設定", "ko" to "표시 설정", "es" to "Ajustes de visualización",
        "ru" to "Настройки отображения", "ar" to "إعدادات العرض",
    ),
    "恢复已隐藏站点" to mapOf(
        "zh-Hans" to "恢复已隐藏站点", "zh-Hant" to "恢復已隱藏站點", "en" to "Restore hidden sites",
        "ja" to "非表示のサイトを復元", "ko" to "숨긴 사이트 복원", "es" to "Restaurar sitios ocultos",
        "ru" to "Восстановить скрытые сайты", "ar" to "استعادة المواقع المخفية",
    ),
)

internal fun discoverLabel(prefs: ReaderPreferences, key: String): String {
    val locale = prefs.copy.locale()
    val language = when {
        locale.startsWith("zh", ignoreCase = true) &&
            (locale.contains("Hant", ignoreCase = true) || locale.contains("-TW", ignoreCase = true) ||
                locale.contains("-HK", ignoreCase = true) || locale.contains("-MO", ignoreCase = true)) -> "zh-Hant"
        else -> locale.substringBefore('-').lowercase()
    }
    return discoverLabelFallbacks[key]?.get(language) ?: prefs.tr(key)
}

/**
 * LeePark 发现页（方案 A · 原生玻璃卡片流）。
 * 顶栏使用宿主 GlassTopAppBar + bottomContent 域标签，内容列表单独录制 backdrop 供顶栏采样；
 * 排序：快捷工具玻璃条 → 继续看分组卡片 → 内容域货架分组卡片。
 */
@Composable
internal fun DiscoverPage(
    store: ProgressStore,
    prefs: ReaderPreferences,
    shelves: HomeShelves,
    historyEntries: List<LibraryWork>,
    historyProgress: WorkCardProgress,
    limitedDomains: Set<String>?,
    siteByKey: Map<String, JSONObject>,
    listState: LazyListState,
    domain: String,
    onDomainChange: (String) -> Unit,
    active: Boolean,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    rootBottomInset: Dp,
    onOpenHistoryDomain: () -> Unit,
    onOpenHistoryGlobal: () -> Unit,
    onOpenWork: (LibraryWork, Boolean) -> Unit,
    onOpenExisting: (String, String) -> Unit,
    onOpenShelf: (String, JSONObject?) -> Unit,
    onOpenDirectory: () -> Unit,
    onOpenRankings: () -> Unit,
    onReverseSearch: () -> Unit,
    onSearch: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenTavern: () -> Unit,
    onTranslate: () -> Unit,
    showBlocked: Boolean,
    onToggleBlocked: () -> Unit,
    onOpenDisplaySettings: () -> Unit,
    onChanged: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current
    val snackbarHostState = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }
    var scopeSheetOpen by rememberSaveable { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerCategory by remember { mutableStateOf("") }
    var pickerSites by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var pickingId by remember { mutableStateOf<String?>(null) }
    val menuAnchor = rememberGlassPopupAnchor()
    val scrollBehavior = MiuixScrollBehavior()
    val activeScope = activeScopeFilterText(prefs).isNotEmpty()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val headerHeightPx = remember { mutableIntStateOf(0) }
    var headerMaxPx by remember(
        configuration.screenWidthDp,
        configuration.fontScale,
        density.density,
        prefs.locale,
    ) { mutableIntStateOf(0) }

    val pageBackdrop = LocalParkBackgroundBackdrop.current ?: LocalCatalogPageBackdrop.current
    val discoverContentBackdrop = rememberCatalogBackdrop()
    val headerBackdrop: Backdrop? = when {
        pageBackdrop != null && discoverContentBackdrop != null ->
            rememberCombinedBackdrop(pageBackdrop, discoverContentBackdrop)
        discoverContentBackdrop != null -> discoverContentBackdrop
        else -> pageBackdrop
    }

    val contentScrolled by remember(listState) {
        derivedStateOf { listState.canScrollBackward || scrollBehavior.state.overscrollOffset < -1f }
    }
    var visibleSiteKeys by remember { mutableStateOf<Set<String>?>(null) }
    val scrollingFast by remember(listState) { derivedStateOf { listState.isScrollInProgress } }
    LaunchedEffect(listState) {
        snapshotFlow {
            buildSet {
                for (item in listState.layoutInfo.visibleItemsInfo) {
                    val key = item.key as? String
                    if (key != null && key.startsWith("site/")) add(key)
                }
            }
        }.distinctUntilChanged().collect { keys ->
            if (visibleSiteKeys != keys) visibleSiteKeys = keys
        }
    }
    val decodeTargets = remember(configuration.screenWidthDp, density.density) {
        val rowWidthPx = with(density) { (configuration.screenWidthDp.dp - 48.dp).toPx() }.coerceAtLeast(1f)
        val gapPx = with(density) { 8.dp.toPx() }
        val wideW = ((rowWidthPx - gapPx) / 2f).coerceAtLeast(1f)
        val wideH = wideW / (16f / 9f)
        val tallW = ((rowWidthPx - gapPx * 2f) / 3f).coerceAtLeast(1f)
        val tallH = tallW / 0.7f
        mapOf(
            2 to (bucketDecodePx((wideW * 1.5f).toInt()) to bucketDecodePx((wideH * 1.5f).toInt())),
            3 to (bucketDecodePx((tallW * 1.5f).toInt()) to bucketDecodePx((tallH * 1.5f).toInt())),
        )
    }

    LaunchedEffect(domain) {
        listState.scrollToItem(0)
        scrollBehavior.state.heightOffset = 0f
        scrollBehavior.state.contentOffset = 0f
        scrollBehavior.state.overscrollOffset = 0f
    }

    val recentRows = remember(historyEntries, historyProgress, domain, limitedDomains, siteByKey, prefs.dataSaver) {
        if (prefs.dataSaver) emptyList() else {
            historyEntries.asSequence().filter { row ->
                val rowDomain = row.contentDomain ?: siteByKey[row.source]?.optString("category")
                historyProgress.position(row.source, row.workId) != null &&
                    (domain.isEmpty() || rowDomain == domain) &&
                    (limitedDomains == null || rowDomain in limitedDomains)
            }.take(20).toList()
        }
    }

    fun showStorageError() {
        scope.launch {
            snackbarHostState.showSnackbar(prefs.tr("保存失败，请重试"), duration = SnackbarDuration.Short)
        }
    }

    fun hideSite(site: JSONObject) {
        val id = site.getString("key")
        val name = site.optString("name", id)
        scope.launch {
            try {
                prefs.toggleHomeSection(id, false)
                val result = snackbarHostState.showSnackbar(
                    message = "$name · ${prefs.tr("隐藏该站点的作品并停止自动加载")}",
                    actionLabel = prefs.tr("撤销"),
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    try {
                        prefs.toggleHomeSection(id, false)
                    } catch (_: StorageException) {
                        showStorageError()
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: StorageException) {
                showStorageError()
            }
        }
    }

    fun restoreHiddenSites() {
        val hidden = prefs.hiddenHomeSources.toList()
        if (hidden.isEmpty()) return
        scope.launch {
            try {
                for (id in hidden) prefs.toggleHomeSection(id, false)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: StorageException) {
                showStorageError()
            }
        }
    }

    fun toggleDomain(category: String) {
        scope.launch {
            try {
                prefs.toggleHomeSection(category, true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: StorageException) {
                showStorageError()
            }
        }
    }

    fun openSitePicker(category: String, sites: List<JSONObject>) {
        pickerCategory = category
        pickerSites = sites
        pickerOpen = true
    }

    fun chooseSite(site: JSONObject) {
        if (pickingId != null) return
        val targetId = site.getString("key")
        val first = pickerSites.firstOrNull()?.optString("key") ?: return
        if (targetId == first) {
            pickerOpen = false
            return
        }
        pickingId = targetId
        scope.launch {
            try {
                sourceCall(context) { service, request -> service.movePlugin(targetId, first, false, request) }
                prefs.displayOrder.clear()
                shelves.catalog = null
                shelves.revision++
                onChanged()
                pickerOpen = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                pickerOpen = false
                showStorageError()
            } finally {
                pickingId = null
            }
        }
    }

    val menuEntries = listOf(
        DropdownEntry(
            listOf(
                DropdownItem(
                    text = prefs.tr("订阅更新"),
                    onClick = { menuOpen = false; onOpenSubscriptions() },
                ),
                DropdownItem(
                    text = prefs.tr("图片反搜"),
                    onClick = { menuOpen = false; onReverseSearch() },
                ),
                DropdownItem(
                    text = prefs.tr("浏览历史"),
                    onClick = { menuOpen = false; onOpenHistoryGlobal() },
                ),
                DropdownItem(
                    text = prefs.tr("内容翻译"),
                    onClick = { menuOpen = false; onTranslate() },
                ),
            ),
        ),
        DropdownEntry(
            listOf(
                DropdownItem(
                    text = prefs.tr(if (showBlocked) "隐藏已屏蔽内容" else "显示已屏蔽内容"),
                    onClick = { menuOpen = false; onToggleBlocked() },
                ),
                DropdownItem(
                    text = discoverLabel(prefs, "恢复已隐藏站点"),
                    enabled = prefs.hiddenHomeSources.isNotEmpty(),
                    onClick = { menuOpen = false; restoreHiddenSites() },
                ),
                DropdownItem(
                    text = discoverLabel(prefs, "显示设置"),
                    onClick = { menuOpen = false; onOpenDisplaySettings() },
                ),
                DropdownItem(
                    text = prefs.tr("酒馆"),
                    onClick = { menuOpen = false; onOpenTavern() },
                ),
            ),
        ),
    )

    val contentTop = with(density) { headerMaxPx.toDp() } + if (activeScope) 52.dp else 4.dp
    val scopeGapPx = with(density) { 8.dp.roundToPx() }

    val preparedShelves = remember(
        shelves.catalog,
        prefs.displayOrder.results,
        prefs.hiddenHomeSources,
        prefs.dataSaver,
        domain,
        prefs.homeDomains,
        prefs.homeCategories,
        prefs.expandedDomains,
    ) {
        shelves.catalog?.let { buildDiscoverPreparedShelves(it, prefs, domain) }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (discoverContentBackdrop != null) Modifier.layerBackdrop(discoverContentBackdrop)
                    else Modifier,
                ),
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                com.holyvideo.app.ui.compose.LocalCatalogLightweightPanels provides true,
            ) {
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
                indicatorTopOffset = with(density) { headerMaxPx.toDp() },
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .scrollEndHaptic()
                        .overScrollVertical(onOffsetChanged = { offset -> scrollBehavior.state.overscrollOffset = offset })
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        top = contentTop,
                        bottom = rootBottomInset + 16.dp,
                    ),
                    overscrollEffect = null,
                ) {
                    item(key = "discover-tools", contentType = "tools") {
                        DiscoverQuickTools(
                            prefs = prefs,
                            onRankings = onOpenRankings,
                            onReverseSearch = onReverseSearch,
                            onSubscriptions = onOpenSubscriptions,
                            onAllSites = onOpenDirectory,
                        )
                    }
                    if (prefs.dataSaver) {
                        item(key = "discover-data-saver", contentType = "notice") {
                            DiscoverDataSaverNotice(prefs)
                        }
                    } else if (recentRows.isNotEmpty()) {
                        item(key = "discover-continue", contentType = "continue") {
                            RecentHistoryCards(
                                store = store,
                                prefs = prefs,
                                rows = recentRows,
                                history = historyProgress,
                                sites = siteByKey,
                                translated = shelves.translation.enabled(prefs),
                                changed = onChanged,
                                openExisting = onOpenExisting,
                                open = onOpenWork,
                                onAll = onOpenHistoryDomain,
                            )
                        }
                    }
                    homeShelves(
                        home = shelves, store = store, prefs = prefs,
                        domain = domain, active = active, progress = historyProgress,
                        visibleSiteKeys = visibleSiteKeys,
                        scrollingFast = scrollingFast,
                        decodeTargets = decodeTargets,
                        prepared = preparedShelves,
                        changed = onChanged,
                        enter = onDomainChange,
                        open = onOpenShelf,
                        directory = onOpenDirectory,
                        onOpenScope = { scopeSheetOpen = true },
                        onOpenSitePicker = { category, sites -> openSitePicker(category, sites) },
                        onHideSite = { site -> hideSite(site) },
                        onToggleDomain = { category -> toggleDomain(category) },
                        onPreferenceError = { showStorageError() },
                    )
                }
            }
            }
        }

        DiscoverTopBar(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .testTag("discover-top-bar")
                .onSizeChanged { size ->
                    headerHeightPx.intValue = size.height
                    if (size.height > headerMaxPx) headerMaxPx = size.height
                },
            prefs = prefs,
            domains = prefs.homeDomains,
            selectedDomain = domain,
            contentScrolled = contentScrolled,
            scrollBehavior = scrollBehavior,
            backdrop = headerBackdrop,
            scopeActive = activeScope,
            onOpenScope = { scopeSheetOpen = true },
            onSearch = onSearch,
            menuAnchor = menuAnchor,
            onMenuClick = { menuOpen = !menuOpen },
            onDomainSelect = onDomainChange,
        )

        val scopeMotionMs = if (com.holyvideo.app.ui.compose.rememberAnimatorScale() > 0f) {
            com.holyvideo.app.shell.MotionPace.tweenMs(180)
        } else 0
        androidx.compose.animation.AnimatedVisibility(
            visible = activeScope,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(scopeMotionMs)) +
                androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(scopeMotionMs)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(scopeMotionMs)) +
                androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(scopeMotionMs)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, headerHeightPx.intValue + scopeGapPx) }
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        ) {
            Box(contentAlignment = Alignment.TopStart) {
                ActiveScopeBar(
                    prefs = prefs,
                    current = domain,
                    openSheet = { scopeSheetOpen = true },
                    select = onDomainChange,
                )
            }
        }

        GlassIconDropdownMenu(
            show = menuOpen,
            onDismissRequest = { menuOpen = false },
            anchor = menuAnchor,
            anchorContent = {
                Icon(
                    painterResource(R.drawable.more_action),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = colors.onSurface,
                )
            },
            entries = menuEntries,
            backdrop = headerBackdrop,
            collapseOnSelection = true,
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = rootBottomInset),
        )
    }

    HomeScopeSheet(
        show = scopeSheetOpen,
        prefs = prefs,
        current = domain,
        select = onDomainChange,
        backdrop = headerBackdrop,
        onDismissRequest = { scopeSheetOpen = false },
    )

    DiscoverSitePickerSheet(
        show = pickerOpen,
        prefs = prefs,
        sites = pickerSites,
        selectedKey = pickerSites.firstOrNull()?.optString("key").orEmpty(),
        pickingId = pickingId,
        backdrop = headerBackdrop,
        onDismissRequest = { if (pickingId == null) pickerOpen = false },
        onPick = { site -> chooseSite(site) },
    )
}

@Composable
private fun DiscoverTopBar(
    modifier: Modifier,
    prefs: ReaderPreferences,
    domains: List<String>,
    selectedDomain: String,
    contentScrolled: Boolean,
    scrollBehavior: MiuixScrollBehaviorState,
    backdrop: Backdrop?,
    scopeActive: Boolean,
    onOpenScope: () -> Unit,
    onSearch: () -> Unit,
    menuAnchor: top.yukonga.miuix.kmp.glass.GlassPopupAnchor,
    onMenuClick: () -> Unit,
    onDomainSelect: (String) -> Unit,
) {
    val tabs = listOf(prefs.tr("全部")) + domains.map { prefs.tr(domainNames[it] ?: it) }
    val selectedIndex = if (selectedDomain.isEmpty()) 0 else (domains.indexOf(selectedDomain) + 1).coerceAtLeast(0)
    DiscoverTopBarContent(
        title = prefs.tr("发现"),
        tabs = tabs,
        selectedIndex = selectedIndex,
        onSelect = { index ->
            if (index == 0) onDomainSelect("")
            else domains.getOrNull(index - 1)?.let(onDomainSelect)
        },
        contentScrolled = contentScrolled,
        scrollBehavior = scrollBehavior,
        backdrop = backdrop,
        scopeActive = scopeActive,
        onOpenScope = onOpenScope,
        onSearch = onSearch,
        menuAnchor = menuAnchor,
        onMenuClick = onMenuClick,
        modifier = modifier,
        filterDescription = prefs.tr("筛选"),
        searchDescription = prefs.tr("搜索"),
        moreDescription = prefs.tr("更多"),
    )
}

@Composable
internal fun DiscoverTopBarContent(
    title: String,
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    contentScrolled: Boolean,
    scrollBehavior: MiuixScrollBehaviorState,
    backdrop: Backdrop?,
    scopeActive: Boolean,
    onOpenScope: () -> Unit,
    onSearch: () -> Unit,
    menuAnchor: top.yukonga.miuix.kmp.glass.GlassPopupAnchor,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    filterDescription: String = "筛选",
    searchDescription: String = "搜索",
    moreDescription: String = "更多",
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    GlassTopAppBar(
        title = title,
        largeTitle = title,
        isContentScrolled = contentScrolled,
        scrollBehavior = scrollBehavior,
        expandable = true,
        progressiveBlur = backdrop != null,
        backdrop = backdrop,
        bandOverhang = 10.dp,
        style = GlassDefaults.style(dark),
        defaultWindowInsetsPadding = false,
        modifier = modifier,
        actions = {
            GlassIconButton(
                onClick = onOpenScope,
                modifier = Modifier.testTag("discover-filter-button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(R.drawable.tune),
                        contentDescription = filterDescription,
                        modifier = Modifier.size(28.dp),
                        tint = colors.onSurface,
                    )
                    if (scopeActive) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 1.dp, y = (-1).dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(colors.primary)
                                .testTag("discover-scope-dot"),
                        )
                    }
                }
            }
            GlassIconButton(
                onClick = onSearch,
                modifier = Modifier.testTag("discover-search-button"),
            ) {
                Icon(
                    painterResource(R.drawable.search_action),
                    contentDescription = searchDescription,
                    modifier = Modifier.size(28.dp),
                    tint = colors.onSurface,
                )
            }
            GlassIconButton(
                onClick = onMenuClick,
                modifier = Modifier
                    .testTag("discover-menu-button")
                    .glassPopupAnchor(
                        anchor = menuAnchor,
                        cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
                        floating = true,
                    ),
            ) {
                Icon(
                    painterResource(R.drawable.more_action),
                    contentDescription = moreDescription,
                    modifier = Modifier
                        .size(28.dp)
                        .glassPopupAnchorContent(menuAnchor),
                    tint = colors.onSurface,
                )
            }
        },
        bottomContent = {
            GlassScrollableTabRow(
                tabs = tabs,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                // 始终采样玻璃材质，让未选中的胶囊保持通透而不是静止时变成不透明白底。
                surfaceAlpha = 1f,
            )
        },
    )
}

@Composable
private fun DiscoverQuickTools(
    prefs: ReaderPreferences,
    onRankings: () -> Unit,
    onReverseSearch: () -> Unit,
    onSubscriptions: () -> Unit,
    onAllSites: () -> Unit,
) {
    DiscoverQuickToolsContent(
        labels = listOf(
            prefs.tr("排行榜"),
            prefs.tr("图片反搜"),
            prefs.tr("订阅"),
            prefs.tr("全部站点"),
        ),
        icons = listOf(
            R.drawable.ranking_action,
            R.drawable.image_search_action,
            R.drawable.subscription_alert,
            R.drawable.nav_discovery,
        ),
        onClick = { index ->
            when (index) {
                0 -> onRankings()
                1 -> onReverseSearch()
                2 -> onSubscriptions()
                3 -> onAllSites()
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp)
            .testTag("discover-quick-tools"),
    )
}

@Composable
internal fun DiscoverQuickToolsContent(
    labels: List<String>,
    icons: List<Int>,
    onClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    CatalogGlassPanel(modifier = modifier, cornerRadius = CardDefaults.CornerRadius) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { onClick(index) }
                        .testTag("discover-quick-tool-$index")
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        painterResource(icons.getOrElse(index) { R.drawable.nav_discovery }),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = colors.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        label,
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverDataSaverNotice(prefs: ReaderPreferences) {
    CatalogGlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        cornerRadius = CardDefaults.CornerRadius,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                prefs.tr("省流量模式"),
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                prefs.tr(
                    if (prefs.dataSavingMode == "super") "主页和域页仅显示站点入口；站点页不自动加载作品，只响应搜索"
                    else "主页和域页仅显示站点入口，进入站点后再加载作品",
                ),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun DiscoverSitePickerSheet(
    show: Boolean,
    prefs: ReaderPreferences,
    sites: List<JSONObject>,
    selectedKey: String,
    pickingId: String?,
    backdrop: Backdrop?,
    onDismissRequest: () -> Unit,
    onPick: (JSONObject) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    PersistentGlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = prefs.tr("选择展示站点"),
        backdrop = backdrop,
        progressiveBlur = true,
        containerColor = CatalogWashTone.plate(dark),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    sites.forEach { site ->
                        val id = site.getString("key")
                        val name = site.optString("name", id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable(enabled = pickingId == null, role = Role.Button) { onPick(site) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SiteMark(id, site, prefs, 24.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                name,
                                modifier = Modifier.weight(1f),
                                style = MiuixTheme.textStyles.body1,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (pickingId == id) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else if (id == selectedKey) {
                                Icon(
                                    painterResource(R.drawable.check_action),
                                    contentDescription = prefs.tr("已选"),
                                    modifier = Modifier.size(20.dp),
                                    tint = colors.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
