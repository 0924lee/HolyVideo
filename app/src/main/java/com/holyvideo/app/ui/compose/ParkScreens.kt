package com.holyvideo.app.ui.compose

import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed as columnItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import kotlinx.coroutines.ensureActive
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.park.ParkCatalog
import com.holyvideo.app.park.ParkLayout
import com.holyvideo.app.park.ParkRepository
import com.holyvideo.app.park.ParkWatch
import com.holyvideo.app.park.ParkLoads
import com.holyvideo.app.park.ParkDecrypt
import com.holyvideo.app.park.ParkDetail
import com.holyvideo.app.park.ParkGroup
import com.holyvideo.app.park.ParkManifest
import com.holyvideo.app.park.ParkPageImage
import com.holyvideo.app.park.ParkPlayback
import com.holyvideo.app.park.ParkSection
import com.holyvideo.app.park.ParkSourceEntry
import com.holyvideo.app.park.ParkWork
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.ui.LibraryViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ParkSitesForm(library: LibraryViewModel) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    val index = remember { runCatching { app.repository.park.catalog }.getOrNull() }
    val groups = remember(index) { index?.groups().orEmpty() }
    val libraryState by library.ui.collectAsStateWithLifecycle()
    val installed = libraryState.catalogs
        .filter { it.sourcePlatform == ParkCatalog.PLATFORM }
        .map { it.sourceAccounts.trim() }
        .toSet()
    var domain by remember { mutableStateOf<String?>(null) }
    var menuKey by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = domain != null || menuKey != null) {
        if (menuKey != null) menuKey = null else domain = null
    }
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val shown = if (domain == null) groups else groups.filter { it.id == domain }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (domain != null) {
            Text(
                "全部分类",
                modifier = Modifier.clickable { domain = null },
                color = colors.primary,
                style = styles.button,
            )
        } else {
            Text(
                "视频和图片站点。点一张卡片，把它放进资源页。",
                color = colors.onSurfaceVariantSummary,
                style = styles.footnote1,
            )
        }
        if (index == null) {
            Text("站点清单没有读出来。", color = colors.onSurface, style = styles.body2)
            return@Column
        }
        shown.forEach { group ->
            ParkSiteGroup(
                group = group,
                domain = domain != null,
                installed = installed,
                menuKey = menuKey,
                onDomain = { domain = group.id },
                onMenu = { menuKey = if (menuKey == it) null else it },
                onAdd = { library.addWebsite(it) },
            )
        }
    }
}

@Composable
private fun ParkSiteGroup(
    group: ParkGroup,
    domain: Boolean,
    installed: Set<String>,
    menuKey: String?,
    onDomain: () -> Unit,
    onMenu: (String) -> Unit,
    onAdd: (String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(group.label, modifier = Modifier.weight(1f), color = colors.onSurface, style = styles.body1)
            if (!domain) {
                Text(
                    "进入域",
                    modifier = Modifier.clickable(onClick = onDomain),
                    color = colors.primary,
                    style = styles.button,
                )
            }
        }
        group.sources.forEach { source ->
            ParkSiteCard(
                source = source,
                installed = source.key in installed,
                menuOpen = menuKey == source.key,
                onMenu = { onMenu(source.key) },
                onAdd = { onAdd(source.key) },
            )
        }
    }
}

@Composable
private fun ParkSiteCard(
    source: ParkSourceEntry,
    installed: Boolean,
    menuOpen: Boolean,
    onMenu: () -> Unit,
    onAdd: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    CatalogGlassCard {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onAdd)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(parkAvatar(source.key)),
                contentAlignment = Alignment.Center,
            ) {
                Text(parkInitials(source.name), color = Color.White, style = styles.button)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(source.name, color = colors.onSurface, style = styles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (source.description.isNotBlank()) {
                    Text(
                        source.description,
                        color = colors.onSurfaceVariantSummary,
                        style = styles.body2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (installed) {
                    Text("已在资源页", color = colors.primary, style = styles.footnote2)
                }
            }
            Box(
                Modifier
                    .size(36.dp)
                    .clickable(onClick = onMenu),
                contentAlignment = Alignment.Center,
            ) {
                Icon(HolyIcons.Menu, contentDescription = "更多", tint = colors.onSurfaceVariantSummary)
            }
        }
        if (menuOpen) {
            Text(
                if (installed) "打开资源页" else "加入资源",
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onAdd)
                    .padding(start = 66.dp, end = 16.dp, bottom = 12.dp),
                color = colors.primary,
                style = styles.button,
            )
        }
    }
}

@Composable
internal fun ParkBrowseScreen(
    library: LibraryViewModel,
    place: ShellPlace,
    onBack: () -> Unit,
    onOpenDetail: (String, String, String) -> Unit,
) {
    val catalogId = place.cmsCatalogId
    val detailOpen = place.page == com.holyvideo.app.shell.ShellPage.CmsDetail && place.cmsVodId.isNotBlank()
    var heldDetail by remember(catalogId) { mutableStateOf(Triple("", "", "")) }
    val currentDetail = Triple(place.cmsVodId, place.cmsTitle, place.cmsPic)
    if (detailOpen && heldDetail != currentDetail) heldDetail = currentDetail
    val detail = if (detailOpen) currentDetail else heldDetail
    Box(Modifier.fillMaxSize()) {
        ParkSourcePage(library, catalogId, onBack, onOpenDetail)
        CatalogPageSlide(visible = detailOpen, animate = true) {
            if (detail.first.isNotBlank()) {
                ParkDetailPage(
                    catalogId = catalogId,
                    workId = detail.first,
                    title = detail.second,
                    cover = detail.third,
                    onBack = onBack,
                    onOpen = onOpenDetail,
                )
            }
        }
    }
}

@Composable
private fun ParkSourcePage(
    library: LibraryViewModel,
    catalogId: String,
    onBack: () -> Unit,
    onOpenDetail: (String, String, String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    val libraryState by library.ui.collectAsStateWithLifecycle()
    val title = libraryState.catalogs.firstOrNull { it.id == catalogId }?.displayTitle() ?: "网站"
    var manifest by remember(catalogId) { mutableStateOf<ParkManifest?>(null) }
    var feed by remember(catalogId) { mutableStateOf("") }
    var query by remember(catalogId) { mutableStateOf("") }
    var submitted by remember(catalogId) { mutableStateOf("") }
    var searchOpen by remember(catalogId) { mutableStateOf(false) }
    var rows by remember(catalogId) { mutableStateOf<Boolean?>(null) }
    var optionValues by remember(catalogId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var picking by remember(catalogId) { mutableStateOf("") }
    var searchFilter by remember(catalogId) { mutableStateOf("") }
    var items by remember(catalogId) { mutableStateOf<List<ParkWork>>(emptyList()) }
    var sections by remember(catalogId) { mutableStateOf<List<ParkSection>>(emptyList()) }
    var playback by remember(catalogId) { mutableStateOf<ParkShow?>(null) }
    var page by remember(catalogId) { mutableIntStateOf(1) }
    var cursor by remember(catalogId) { mutableStateOf<String?>(null) }
    var hasNext by remember(catalogId) { mutableStateOf(false) }
    var loading by remember(catalogId) { mutableStateOf(true) }
    var error by remember(catalogId) { mutableStateOf("") }
    var reload by remember(catalogId) { mutableIntStateOf(0) }
    var loadTicket by remember(catalogId) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(catalogId, reload) {
        val ticket = ++loadTicket
        loading = true
        error = ""
        try {
            val loaded = app.repository.park.manifestFor(catalogId)
            ensureActive()
            manifest = loaded
            if (feed.isBlank()) feed = loaded.openingFeed()
        } catch (failure: Throwable) {
            if (loadTicket != ticket) throw failure
            error = ParkLoads.failureMessage(failure, "站点没有打开") ?: throw failure
        } finally {
            if (loadTicket == ticket) loading = false
        }
    }
    BackHandler(enabled = searchOpen || picking.isNotBlank()) {
        if (picking.isNotBlank()) picking = ""
        else {
            searchOpen = false
            submitted = ""
            query = ""
        }
    }
    LaunchedEffect(catalogId, feed, submitted, reload, manifest, optionValues, searchFilter, searchOpen) {
        val current = manifest ?: return@LaunchedEffect
        if (searchOpen && submitted.isBlank()) {
            loadTicket++
            items = emptyList()
            sections = emptyList()
            loading = false
            error = ""
            return@LaunchedEffect
        }
        if (submitted.isBlank() && feed.isBlank()) return@LaunchedEffect
        val ticket = ++loadTicket
        loading = true
        error = ""
        items = emptyList()
        sections = emptyList()
        page = 1
        cursor = null
        val filters = if (searchFilter.isBlank()) emptyMap() else mapOf("sort" to searchFilter)
        try {
            val loaded = if (submitted.isNotBlank()) {
                app.repository.park.search(catalogId, submitted, 1, null, filters)
            } else {
                app.repository.park.feed(catalogId, feed, 1, null, optionValues)
            }
            ensureActive()
            if (loadTicket != ticket) return@LaunchedEffect
            items = loaded.items
            sections = loaded.sections
            page = loaded.page
            cursor = loaded.cursor
            hasNext = loaded.hasNext
        } catch (failure: Throwable) {
            if (loadTicket != ticket) throw failure
            val message = ParkLoads.failureMessage(failure, "加载失败") ?: throw failure
            items = emptyList()
            sections = emptyList()
            error = message
        } finally {
            if (loadTicket == ticket) loading = false
        }
        if (current.key.isBlank()) return@LaunchedEffect
    }
    val declared = ParkLayout.kind(
        manifest?.type.orEmpty(),
        manifest?.browseLayout.orEmpty(),
        items.map { it.presentation },
        sections.size,
    )
    val kind = when {
        declared == ParkLayout.Kind.Posts -> ParkLayout.Kind.Posts
        rows == true -> ParkLayout.Kind.List
        rows == false && declared != ParkLayout.Kind.Sections -> ParkLayout.Kind.Grid
        else -> declared
    }
    val playable = manifest?.canVideos == true || manifest?.type == "video"
    val imageOnly = manifest?.category == "live"
    Box(Modifier.fillMaxSize()) {
    HolyPage(
        title = title,
        pageGlass = true,
        glassHeader = true,
        scrolling = false,
        contentBleed = true,
        navigationIcon = {
            GlassIconButton(onClick = onBack) {
                Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
            }
        },
        headerActions = {
            if (manifest?.canSearch == true) {
                Text(
                    "搜索",
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            searchOpen = !searchOpen
                            if (!searchOpen) {
                                submitted = ""
                                query = ""
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    color = if (searchOpen) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.button,
                )
            }
        },
    ) {
        val bar = LocalHolyBarHeight.current
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(top = bar, start = HolyPageGutterDp.dp, end = HolyPageGutterDp.dp)) {
                if (manifest?.hasAccount == true && !searchOpen) {
                    ParkAccountStrip(manifest?.accountRequired == true, manifest?.accountLoginUrl.orEmpty())
                }
                if (searchOpen) {
                    ImportGlassField(
                        value = query,
                        onValueChange = { query = it },
                        label = manifest?.searchHint?.ifBlank { null } ?: "搜索这个站点",
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onSearch = { submitted = query.trim() },
                            onDone = { submitted = query.trim() },
                        ),
                    )
                    val filters = manifest?.searchFilters.orEmpty()
                    if (filters.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            filters.forEach { option ->
                                option.values.forEach { choice ->
                                    val selected = searchFilter.ifBlank { option.values.firstOrNull()?.value.orEmpty() } == choice.value
                                    Text(
                                        choice.label,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable { searchFilter = choice.value }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                        style = MiuixTheme.textStyles.button,
                                    )
                                }
                            }
                        }
                    }
                }
                val feeds = manifest?.feeds.orEmpty()
                if (!searchOpen && feeds.isNotEmpty()) {
                    val currentFeed = feeds.firstOrNull { it.key == feed }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            feeds.forEach { item ->
                                val selected = item.key == feed
                                Text(
                                    item.label,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            submitted = ""
                                            query = ""
                                            optionValues = emptyMap()
                                            picking = ""
                                            feed = item.key
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                    style = MiuixTheme.textStyles.button,
                                )
                            }
                        }
                        if (currentFeed?.options?.isNotEmpty() == true) {
                            Text(
                                "筛选",
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { picking = currentFeed.options.first().key }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                color = if (optionValues.isNotEmpty()) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                style = MiuixTheme.textStyles.button,
                            )
                        }
                        if (declared != ParkLayout.Kind.Posts) {
                            Text(
                                if (kind == ParkLayout.Kind.List) "网格" else "列表",
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { rows = kind != ParkLayout.Kind.List }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                color = MiuixTheme.colorScheme.onSurface,
                                style = MiuixTheme.textStyles.button,
                            )
                        }
                    }
                }
            }
            when {
                loading && items.isEmpty() && sections.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 28.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator()
                }
                error.isNotBlank() && items.isEmpty() && sections.isEmpty() -> Column(Modifier.padding(HolyPageGutterDp.dp)) {
                    Text(error, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
                    Text(
                        "重试",
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { reload++ }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        color = MiuixTheme.colorScheme.primary,
                        style = MiuixTheme.textStyles.button,
                    )
                }
                items.isEmpty() && sections.isEmpty() && !loading -> Text(
                    if (searchOpen && submitted.isBlank()) "输入关键词后再搜索。" else "这里还没有内容。",
                    modifier = Modifier.padding(HolyPageGutterDp.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
                else -> {
                    val openWork: (ParkWork) -> Unit = { item ->
                        if (manifest?.category == "shortvideo") {
                            scope.launch {
                                try {
                                    playback = openParkShow(context, app, catalogId, item.id, "_", item.title)
                                } catch (failure: Throwable) {
                                    error = ParkLoads.failureMessage(failure, "没有播放地址") ?: throw failure
                                }
                            }
                        } else {
                            onOpenDetail(item.id, item.title, item.cover)
                        }
                    }
                    when (kind) {
                        ParkLayout.Kind.Sections -> LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = HolyPageGutterDp.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            columnItemsIndexed(sections, key = { index, section -> "$index:${section.title}" }) { index, section ->
                                if (index >= sections.lastIndex && hasNext && !loading) {
                                    ParkAppend(app, catalogId, submitted, feed, page, cursor, optionValues, searchFilter, { loadTicket }, { loadTicket = it }, { loading = it }) { loaded ->
                                        items = items + loaded.items
                                        sections = sections + loaded.sections
                                        page = loaded.page
                                        cursor = loaded.cursor
                                        hasNext = loaded.hasNext
                                    }
                                }
                                val rowAspect = ParkLayout.aspect(section.items.mapNotNull { it.coverAspect }, playable)
                                Text(section.title.ifBlank { "分组" }, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                                    columnItemsIndexed(section.items, key = { index, item -> "$index:${item.id}" }) { _, item ->
                                        val cardWidth = if (rowAspect >= 1f) 196.dp else 132.dp
                                        ParkWorkCard(item, manifest, catalogId, ParkLayout.Kind.Grid, Modifier.width(cardWidth), rowAspect, imageOnly) { openWork(item) }
                                    }
                                }
                            }
                        }
                        ParkLayout.Kind.List, ParkLayout.Kind.Posts -> LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = HolyPageGutterDp.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            columnItemsIndexed(items, key = { index, item -> "$index:${item.id}" }) { index, item ->
                                if (index >= items.lastIndex - 2 && hasNext && !loading) {
                                    ParkAppend(app, catalogId, submitted, feed, page, cursor, optionValues, searchFilter, { loadTicket }, { loadTicket = it }, { loading = it }) { loaded ->
                                        items = items + loaded.items
                                        sections = sections + loaded.sections
                                        page = loaded.page
                                        cursor = loaded.cursor
                                        hasNext = loaded.hasNext
                                    }
                                }
                                ParkWorkCard(item, manifest, catalogId, kind, Modifier.fillMaxWidth(), imageOnly = imageOnly) { openWork(item) }
                            }
                            if (submitted.isNotBlank() && !hasNext && items.isNotEmpty()) {
                                item {
                                    Text(
                                        "已经到底了 · 共 ${items.size} 部",
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote1,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                        else -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                            val columns = ParkLayout.columns(maxWidth.value)
                            val aspect = ParkLayout.aspect(items.mapNotNull { it.coverAspect }, playable)
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = HolyPageGutterDp.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(items, key = { index, item -> "$index:${item.id}" }) { index, item ->
                                    if (index >= items.lastIndex - 2 && hasNext && !loading) {
                                        ParkAppend(app, catalogId, submitted, feed, page, cursor, optionValues, searchFilter, { loadTicket }, { loadTicket = it }, { loading = it }) { loaded ->
                                            items = items + loaded.items
                                            sections = sections + loaded.sections
                                            page = loaded.page
                                            cursor = loaded.cursor
                                            hasNext = loaded.hasNext
                                        }
                                    }
                                    ParkWorkCard(item, manifest, catalogId, ParkLayout.Kind.Grid, Modifier.fillMaxWidth(), aspect, imageOnly) { openWork(item) }
                                }
                                if (submitted.isNotBlank() && !hasNext && items.isNotEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Text(
                                            "已经到底了 · 共 ${items.size} 部",
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            style = MiuixTheme.textStyles.footnote1,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (picking.isNotBlank()) {
        val option = manifest?.feeds?.firstOrNull { it.key == feed }?.options?.firstOrNull { it.key == picking }
        if (option != null) {
            ParkFilterSheet(
                catalogId = catalogId,
                feed = feed,
                option = option,
                canLoad = manifest?.canFilterOptions == true,
                onPick = { value ->
                    optionValues = if (value.isBlank()) optionValues - option.key else optionValues + (option.key to value)
                    picking = ""
                },
                onClose = { picking = "" },
            )
        }
    }
    playback?.let { playing ->
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ParkStage(
                show = playing,
                closeOnBack = true,
                onClose = { playback = null },
                onQuality = { index -> playback = switchParkShow(context, app, playing, index) },
                onProgress = { position -> ParkWatch.mark(catalogId, playing.workId, position) },
            )
        }
    }
    }
}

@Composable
private fun ParkAppend(
    app: HolyVideoApp,
    catalogId: String,
    submitted: String,
    feed: String,
    page: Int,
    cursor: String?,
    options: Map<String, String>,
    searchFilter: String,
    ticket: () -> Int,
    setTicket: (Int) -> Unit,
    setLoading: (Boolean) -> Unit,
    onLoaded: (com.holyvideo.app.park.ParkPage) -> Unit,
) {
    LaunchedEffect(page, cursor) {
        val mine = ticket() + 1
        setTicket(mine)
        setLoading(true)
        val next = page + 1
        val filters = if (searchFilter.isBlank()) emptyMap() else mapOf("sort" to searchFilter)
        try {
            val loaded = if (submitted.isNotBlank()) {
                app.repository.park.search(catalogId, submitted, next, cursor, filters)
            } else {
                app.repository.park.feed(catalogId, feed, next, cursor, options)
            }
            ensureActive()
            if (ticket() != mine) return@LaunchedEffect
            onLoaded(loaded)
        } catch (failure: Throwable) {
            if (ParkLoads.failureMessage(failure, "加载失败") == null || ticket() != mine) throw failure
        } finally {
            if (ticket() == mine) setLoading(false)
        }
    }
}

@Composable
private fun ParkWorkCard(
    work: ParkWork,
    manifest: ParkManifest?,
    catalogId: String,
    kind: ParkLayout.Kind,
    modifier: Modifier,
    aspect: Float = 16f / 9f,
    imageOnly: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    if (kind == ParkLayout.Kind.Posts) {
        Column(modifier.clickable(onClick = onClick)) {
            if (work.cover.isNotBlank()) {
                ParkPoster(work, manifest, catalogId, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)))
            }
            Text(work.title, modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = styles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (work.subtitle.isNotBlank()) {
                Text(work.subtitle, modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = styles.footnote1, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    } else if (kind == ParkLayout.Kind.List) {
        Row(modifier.clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            ParkPoster(work, manifest, catalogId, Modifier.width(112.dp).height(84.dp).clip(RoundedCornerShape(14.dp)))
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(work.title, color = colors.onSurface, style = styles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOf(work.duration, work.subtitle, work.badge).filter { it.isNotBlank() }.joinToString("  ")
                if (meta.isNotBlank()) {
                    Text(meta, modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = styles.footnote1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    } else {
        Column(modifier.clickable(onClick = onClick)) {
            ParkPoster(work, manifest, catalogId, Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(16.dp)))
            if (!imageOnly) {
                Text(work.title, modifier = Modifier.padding(top = 6.dp), color = colors.onSurface, style = styles.body2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ParkPoster(work: ParkWork, manifest: ParkManifest?, catalogId: String, modifier: Modifier) {
    Box(modifier) {
        if (work.cover.isBlank()) {
            Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
                Icon(
                    if (manifest?.imageSource() == true || work.presentation == "media") HolyIcons.Resources else HolyIcons.Play,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        } else {
            ParkRemoteImage(
                catalogId = catalogId,
                url = work.cover,
                headers = manifest?.imageHeaders.orEmpty(),
                decrypt = manifest?.imageDecrypt,
                segments = 0,
                maxEdge = 480,
                browserImages = manifest?.imageBrowser == true,
                imageOrigin = manifest?.imageOrigin.orEmpty(),
                homepage = manifest?.homepage.orEmpty(),
                modifier = Modifier.fillMaxSize(),
                scale = ContentScale.Crop,
            )
        }
        if (work.badge.isNotBlank()) {
            Text(
                work.badge,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Color.White,
                style = MiuixTheme.textStyles.footnote2,
            )
        }
        if (work.duration.isNotBlank()) {
            Text(
                work.duration,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Color.White,
                style = MiuixTheme.textStyles.footnote2,
            )
        }
    }
}

@Composable
private fun ParkDetailPage(
    catalogId: String,
    workId: String,
    title: String,
    cover: String,
    onBack: () -> Unit,
    onOpen: (String, String, String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var detail by remember(catalogId, workId) { mutableStateOf<ParkDetail?>(null) }
    var manifest by remember(catalogId) { mutableStateOf<ParkManifest?>(null) }
    var related by remember(catalogId, workId) { mutableStateOf<List<ParkWork>>(emptyList()) }
    var relatedSections by remember(catalogId, workId) { mutableStateOf<List<ParkSection>>(emptyList()) }
    var error by remember(catalogId, workId) { mutableStateOf("") }
    var loading by remember(catalogId, workId) { mutableStateOf(true) }
    var reading by remember(catalogId, workId) { mutableStateOf<String?>(null) }
    var playback by remember(catalogId, workId) { mutableStateOf<ParkShow?>(null) }
    var attempt by remember(catalogId, workId) { mutableIntStateOf(0) }
    var continued by remember(catalogId, workId) { mutableStateOf(ParkWatch.resumed(catalogId, workId)) }
    var lookup by remember(catalogId, workId) { mutableStateOf("") }
    var cross by remember(catalogId, workId) { mutableStateOf("") }
    var hop by remember(catalogId, workId) { mutableStateOf<ParkHop?>(null) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = reading != null) { reading = null }
    LaunchedEffect(catalogId, workId, attempt) {
        if (workId.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = ""
        try {
            val loadedManifest = app.repository.park.manifestFor(catalogId)
            val loadedDetail = app.repository.park.detail(catalogId, workId)
            ensureActive()
            manifest = loadedManifest
            detail = loadedDetail
            related = loadedDetail.related
            relatedSections = loadedDetail.relatedSections
        } catch (failure: Throwable) {
            error = ParkLoads.failureMessage(failure, "详情没有打开") ?: throw failure
        } finally {
            loading = false
        }
    }
    LaunchedEffect(detail?.id, manifest?.canRelated) {
        val shown = detail ?: return@LaunchedEffect
        if (shown.related.isNotEmpty() || shown.relatedSections.isNotEmpty() || manifest?.canRelated != true) return@LaunchedEffect
        try {
            val page = app.repository.park.related(catalogId, shown.id)
            ensureActive()
            related = page.items
            relatedSections = page.sections
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Throwable) {
        }
    }
    val shown = detail
    val name = shown?.title?.ifBlank { null } ?: title.ifBlank { "详情" }
    Box(Modifier.fillMaxSize()) {
        HolyPage(
            title = name,
            pageGlass = true,
            glassHeader = true,
            scrolling = true,
            navigationIcon = {
                GlassIconButton(onClick = onBack) {
                    Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
                }
            },
        ) {
            playback?.let { playing ->
                ParkStage(
                    show = playing,
                    closeOnBack = false,
                    onClose = { playback = null },
                    onQuality = { index -> playback = switchParkShow(context, app, playing, index) },
                    onProgress = { position ->
                        ParkWatch.mark(catalogId, playing.workId, position)
                        if (position > 5_000L) continued = true
                    },
                )
            }
            if (loading && shown == null) {
                InfiniteProgressIndicator(Modifier.padding(top = 24.dp).align(Alignment.CenterHorizontally))
            }
            if (error.isNotBlank()) {
                Text(error, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
                Text(
                    "重试",
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { attempt++ }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    color = MiuixTheme.colorScheme.primary,
                    style = MiuixTheme.textStyles.button,
                )
            }
            if (shown != null) {
                val image = shown.imageSource(manifest)
                val playable = manifest?.canVideos == true || manifest?.type == "video"
                if (playback == null) {
                    ParkPoster(
                        shown.toWork(cover),
                        manifest,
                        catalogId,
                        Modifier.fillMaxWidth().aspectRatio(ParkLayout.aspect(listOfNotNull(shown.toWork(cover).coverAspect), playable)).clip(RoundedCornerShape(18.dp)),
                    )
                }
                Text(name, modifier = Modifier.padding(top = 12.dp), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.title2)
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(parkAvatar(manifest?.key.orEmpty())),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(parkInitials(manifest?.name?.ifBlank { null } ?: title), color = Color.White, style = MiuixTheme.textStyles.footnote2)
                    }
                    Text(
                        manifest?.name?.ifBlank { null } ?: "网站",
                        modifier = Modifier.padding(start = 8.dp),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body2,
                    )
                    if (shown.uploaded.isNotBlank()) {
                        Text(
                            shown.uploaded,
                            modifier = Modifier.padding(start = 10.dp),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                }
                if (shown.description.isNotBlank()) {
                    Text(
                        shown.description,
                        modifier = Modifier.padding(top = 12.dp),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
                val action = when {
                    image -> "阅读"
                    continued -> "继续播放"
                    else -> "立即播放"
                }
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        action,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(MiuixTheme.colorScheme.primary)
                            .clickable {
                                if (image) {
                                    reading = shown.readId()
                                } else if (manifest?.canVideos == true) {
                                    scope.launch {
                                        try {
                                            playback = openParkShow(
                                                context,
                                                app,
                                                catalogId,
                                                shown.id,
                                                shown.readId(),
                                                shown.title,
                                                ParkWatch.position(catalogId, shown.id),
                                            )
                                        } catch (failure: Throwable) {
                                            error = ParkLoads.failureMessage(failure, "没有播放地址") ?: throw failure
                                        }
                                    }
                                } else if (shown.pageUrl.startsWith("http")) {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(shown.pageUrl)))
                                } else {
                                    error = "这个站点没有直接播放地址。"
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        color = MiuixTheme.colorScheme.onPrimary,
                        style = MiuixTheme.textStyles.button,
                    )
                    if (manifest?.canInteraction == true && !image) {
                        Text(
                            "收藏",
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    scope.launch {
                                        try {
                                            app.repository.park.interaction(catalogId, shown.id, true)
                                        } catch (failure: Throwable) {
                                            error = ParkLoads.failureMessage(failure, "收藏没有写上") ?: throw failure
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            color = MiuixTheme.colorScheme.onSurface,
                            style = MiuixTheme.textStyles.button,
                        )
                    }
                    if (!image && manifest?.canVideos == true && manifest?.category != "live") {
                        Text(
                            "下载",
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    scope.launch {
                                        try {
                                            parkDownload(context, app, catalogId, shown.id, shown.readId(), shown.title)
                                        } catch (failure: Throwable) {
                                            error = ParkLoads.failureMessage(failure, "下载没有开始") ?: throw failure
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            color = MiuixTheme.colorScheme.onSurface,
                            style = MiuixTheme.textStyles.button,
                        )
                    }
                    if (shown.pageUrl.startsWith("http")) {
                        Text(
                            "更多",
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(shown.pageUrl))) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            color = MiuixTheme.colorScheme.onSurface,
                            style = MiuixTheme.textStyles.button,
                        )
                    }
                }
                if (shown.variants.isNotEmpty() || shown.workCode.isNotBlank()) {
                    Text("其他版本", modifier = Modifier.padding(top = 18.dp), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
                    ParkChipRow(Modifier.padding(top = 8.dp)) {
                        shown.variants.forEach { variant ->
                            val label = variant.editions.firstOrNull()?.ifBlank { null } ?: variant.title
                            ParkChip(label) { onOpen(variant.id, variant.title.ifBlank { label }, variant.cover.ifBlank { cover }) }
                        }
                        if (shown.workCode.isNotBlank() && manifest?.canSearch == true) {
                            ParkChip("站内查找版本") { lookup = shown.workCode }
                        }
                        if (shown.workCode.isNotBlank() && manifest != null) {
                            ParkChip("跨站查找版本") { cross = shown.workCode }
                        }
                    }
                }
                if (shown.editions.isNotEmpty() || shown.tags.isNotEmpty()) {
                    Text("标签", modifier = Modifier.padding(top = 16.dp), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
                    ParkChipRow(Modifier.padding(top = 8.dp)) {
                        shown.editions.forEach { edition -> ParkChip(edition) {} }
                        shown.tags.forEach { tag -> ParkChip(tag) {} }
                    }
                }
                if (shown.chapters.size > 1) {
                    Text(
                        if (image) "章节" else "分集",
                        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body1,
                    )
                    shown.chapters.forEach { chapter ->
                        Text(
                            chapter.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (image) reading = chapter.id
                                    else scope.launch {
                                        try {
                                            playback = openParkShow(context, app, catalogId, shown.id, chapter.id, shown.title)
                                        } catch (failure: Throwable) {
                                            error = ParkLoads.failureMessage(failure, "没有播放地址") ?: throw failure
                                        }
                                    }
                                }
                                .padding(vertical = 8.dp),
                            color = MiuixTheme.colorScheme.onSurface,
                            style = MiuixTheme.textStyles.body1,
                        )
                    }
                }
                val relatedItems = relatedSections.ifEmpty {
                    if (related.isEmpty()) emptyList() else listOf(ParkSection("相关推荐", related))
                }
                relatedItems.forEach { section ->
                    val rowAspect = ParkLayout.aspect(section.items.mapNotNull { it.coverAspect }, playable)
                    Text(
                        section.title.ifBlank { "相关推荐" },
                        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body1,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        columnItemsIndexed(section.items, key = { index, item -> "$index:${item.id}" }) { _, item ->
                            val cardWidth = if (rowAspect >= 1f) 196.dp else 132.dp
                            ParkWorkCard(item, manifest, catalogId, ParkLayout.Kind.Grid, Modifier.width(cardWidth), rowAspect, manifest?.category == "live") {
                                onOpen(item.id, item.title, item.cover)
                            }
                        }
                    }
                }
            }
        }
        if (lookup.isNotBlank()) {
            ParkLookup(
                catalogId = catalogId,
                initial = lookup,
                title = "站内查找版本",
                onBack = { lookup = "" },
                onOpen = { item ->
                    lookup = ""
                    onOpen(item.id, item.title, item.cover)
                },
            )
        }
        if (cross.isNotBlank() && manifest != null) {
            ParkCrossSite(
                keyword = cross,
                category = manifest?.category.orEmpty(),
                onBack = { cross = "" },
                onOpen = { target, item ->
                    cross = ""
                    if (target == catalogId) onOpen(item.id, item.title, item.cover)
                    else hop = ParkHop(target, item.id, item.title, item.cover)
                },
            )
        }
        hop?.let { target ->
            ParkDetailPage(
                catalogId = target.catalogId,
                workId = target.workId,
                title = target.title,
                cover = target.cover,
                onBack = { hop = null },
                onOpen = { id, hopTitle, hopCover ->
                    hop = target.copy(workId = id, title = hopTitle, cover = hopCover)
                },
            )
        }
        if (reading != null && shown != null) {
            ParkReader(
                catalogId = catalogId,
                workId = shown.id,
                chapterId = reading.orEmpty(),
                title = shown.title,
                manifest = manifest,
                onBack = { reading = null },
            )
        }
    }
}

@Composable
private fun ParkReader(
    catalogId: String,
    workId: String,
    chapterId: String,
    title: String,
    manifest: ParkManifest?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var pages by remember(catalogId, workId, chapterId) { mutableStateOf<List<ParkPageImage>>(emptyList()) }
    var error by remember(catalogId, workId, chapterId) { mutableStateOf("") }
    var loading by remember(catalogId, workId, chapterId) { mutableStateOf(true) }
    LaunchedEffect(catalogId, workId, chapterId) {
        loading = true
        error = ""
        try {
            val loaded = app.repository.park.chapter(catalogId, workId, chapterId).pages
            ensureActive()
            pages = loaded
        } catch (failure: Throwable) {
            error = ParkLoads.failureMessage(failure, "读不了这一话") ?: throw failure
        }
        loading = false
    }
    HolyPage(
        title = if (pages.isEmpty()) title else "$title  ${pages.size} 页",
        pageGlass = true,
        glassHeader = true,
        scrolling = false,
        contentBleed = true,
        navigationIcon = {
            GlassIconButton(onClick = onBack) {
                Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
            }
        },
    ) {
        val bar = LocalHolyBarHeight.current
        when {
            loading && pages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                InfiniteProgressIndicator()
            }
            error.isNotBlank() && pages.isEmpty() -> Text(
                error,
                modifier = Modifier.padding(top = bar, start = HolyPageGutterDp.dp, end = HolyPageGutterDp.dp),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.body2,
            )
            pages.isEmpty() -> Text(
                "这一话没有图片。",
                modifier = Modifier.padding(top = bar, start = HolyPageGutterDp.dp, end = HolyPageGutterDp.dp),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.body2,
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = bar, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(pages.size) { index ->
                    val page = pages[index]
                    val headers = manifest?.imageHeaders.orEmpty() + page.headers
                    ParkRemoteImage(
                        catalogId = catalogId,
                        url = page.url,
                        headers = headers,
                        decrypt = manifest?.imageDecrypt,
                        segments = page.segments,
                        maxEdge = 1600,
                        workId = workId,
                        chapterId = chapterId,
                        index = index,
                        token = page.token,
                        fallbacks = page.fallbacks,
                        browserImages = manifest?.imageBrowser == true,
                        imageOrigin = manifest?.imageOrigin.orEmpty(),
                        homepage = manifest?.homepage.orEmpty(),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        scale = ContentScale.FillWidth,
                    )
                }
            }
        }
    }
}

@Composable
private fun ParkRemoteImage(
    catalogId: String,
    url: String,
    headers: Map<String, String>,
    decrypt: ParkDecrypt?,
    segments: Int,
    maxEdge: Int,
    modifier: Modifier,
    scale: ContentScale,
    workId: String = "",
    chapterId: String = "",
    index: Int = 0,
    token: String = "",
    fallbacks: List<String> = emptyList(),
    browserImages: Boolean = false,
    imageOrigin: String = "",
    homepage: String = "",
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var image by remember(url, token, segments) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(url, token, segments) { mutableStateOf(false) }
    LaunchedEffect(url, token, segments, decrypt, index) {
        image = null
        failed = false
        try {
            var page = ParkPageImage(url, headers, token, segments, fallbacks)
            if (page.url.isBlank() && token.isNotBlank() && workId.isNotBlank()) {
                page = try {
                    app.repository.park.resolveImage(catalogId, workId, chapterId, index, token, 0)
                } catch (failure: Throwable) {
                    if (ParkLoads.failureMessage(failure, "图片没有打开") == null) throw failure
                    try {
                        app.repository.park.resolveImage(catalogId, workId, chapterId, index, token, 1)
                    } catch (again: Throwable) {
                        if (ParkLoads.failureMessage(again, "图片没有打开") == null) throw again
                        page
                    }
                }
            }
            val candidates = (listOf(page.url) + page.fallbacks + fallbacks).map { absoluteParkUrl(it, homepage) }.filter { it.startsWith("http") }.distinct()
            val pageHeaders = headers + page.headers
            val bitmap = candidates.firstNotNullOfOrNull { candidate ->
                try {
                    app.repository.park.bitmap(
                        catalogId,
                        candidate,
                        pageHeaders,
                        decrypt,
                        page.segments,
                        maxEdge,
                        browserImages,
                        imageOrigin,
                    )
                } catch (failure: Throwable) {
                    if (ParkLoads.failureMessage(failure, "图片没有打开") == null) throw failure
                    null
                }
            }
            ensureActive()
            if (bitmap == null) failed = candidates.isNotEmpty() || token.isNotBlank()
            image = bitmap?.asImageBitmap()
        } catch (failure: Throwable) {
            if (ParkLoads.failureMessage(failure, "图片没有打开") == null) throw failure
            failed = true
        }
    }
    val shown = image
    when {
        shown != null -> Image(shown, contentDescription = null, modifier = modifier, contentScale = scale)
        failed -> Box(modifier.background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            Text("图片没有打开", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
        }
        else -> Box(modifier.background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)))
    }
}

private fun absoluteParkUrl(url: String, homepage: String): String {
    if (url.startsWith("https://") || url.startsWith("http://")) return url
    if (url.startsWith("//")) return "https:$url"
    if (url.startsWith("/") && (homepage.startsWith("https://") || homepage.startsWith("http://"))) {
        return ParkPlayback.origin(homepage).trimEnd('/') + url
    }
    return url
}

private fun ParkDetail.imageSource(manifest: ParkManifest?): Boolean {
    val type = manifest?.type ?: return ParkCatalog.imageSource("", "")
    return manifest.imageSource() || type == "comic"
}

private data class ParkHop(val catalogId: String, val workId: String, val title: String, val cover: String)

private data class ParkSiteSlot(
    val key: String,
    val name: String,
    val catalogId: String,
    val loading: Boolean,
    val items: List<ParkWork>,
    val error: String,
)

@Composable
private fun ParkAccountStrip(required: Boolean, loginUrl: String) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (required) "这个站点需要登录后才能浏览" else "登录后可使用原站账号功能",
            modifier = Modifier.weight(1f),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote1,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "登录",
            modifier = Modifier
                .clip(RoundedCornerShape(18.dp))
                .background(MiuixTheme.colorScheme.primary)
                .clickable {
                    if (loginUrl.startsWith("http")) context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(loginUrl)))
                }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            color = MiuixTheme.colorScheme.onPrimary,
            style = MiuixTheme.textStyles.button,
        )
    }
}

@Composable
private fun ParkFilterSheet(
    catalogId: String,
    feed: String,
    option: com.holyvideo.app.park.ParkOption,
    canLoad: Boolean,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var choices by remember(option.key, feed) { mutableStateOf(option.values) }
    var error by remember(option.key, feed) { mutableStateOf("") }
    var loading by remember(option.key, feed) { mutableStateOf(option.dynamic && canLoad) }
    var attempt by remember(option.key, feed) { mutableIntStateOf(0) }
    LaunchedEffect(option.key, feed, attempt) {
        if (!option.dynamic || !canLoad) {
            choices = option.values
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = ""
        try {
            val loaded = app.repository.park.filterOptions(catalogId, "feed", option.key, feed, emptyMap())
            ensureActive()
            choices = loaded
        } catch (failure: Throwable) {
            error = ParkLoads.failureMessage(failure, "筛选项没有打开") ?: throw failure
        } finally {
            loading = false
        }
    }
    BackHandler(onBack = onClose)
    HolyPage(
        title = option.label,
        pageGlass = true,
        glassHeader = true,
        scrolling = true,
        navigationIcon = {
            GlassIconButton(onClick = onClose) {
                Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
            }
        },
    ) {
        if (loading && choices.isEmpty()) InfiniteProgressIndicator(Modifier.padding(top = 24.dp))
        if (error.isNotBlank()) {
            Text(error, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
            Text(
                "重试",
                modifier = Modifier.padding(top = 12.dp).clickable { attempt++ },
                color = MiuixTheme.colorScheme.primary,
                style = MiuixTheme.textStyles.button,
            )
        }
        choices.forEach { choice ->
            Text(
                choice.label,
                modifier = Modifier.fillMaxWidth().clickable { onPick(choice.value) }.padding(vertical = 12.dp),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.body1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParkChipRow(modifier: Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

@Composable
private fun ParkChip(label: String, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        color = MiuixTheme.colorScheme.onSurface,
        style = MiuixTheme.textStyles.footnote1,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ParkLookup(
    catalogId: String,
    initial: String,
    title: String,
    onBack: () -> Unit,
    onOpen: (ParkWork) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var query by remember(initial) { mutableStateOf(initial) }
    var submitted by remember(initial) { mutableStateOf(initial) }
    var items by remember(initial) { mutableStateOf<List<ParkWork>>(emptyList()) }
    var error by remember(initial) { mutableStateOf("") }
    var loading by remember(initial) { mutableStateOf(true) }
    var attempt by remember(initial) { mutableIntStateOf(0) }
    var manifest by remember(catalogId) { mutableStateOf<ParkManifest?>(null) }
    LaunchedEffect(catalogId, submitted, attempt) {
        if (submitted.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = ""
        try {
            manifest = app.repository.park.manifestFor(catalogId)
            val page = app.repository.park.search(catalogId, submitted, 1, null)
            ensureActive()
            items = page.items
        } catch (failure: Throwable) {
            items = emptyList()
            error = ParkLoads.failureMessage(failure, "搜索没有结果") ?: throw failure
        } finally {
            loading = false
        }
    }
    HolyPage(
        title = title,
        pageGlass = true,
        glassHeader = true,
        scrolling = false,
        contentBleed = true,
        navigationIcon = {
            GlassIconButton(onClick = onBack) {
                Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
            }
        },
    ) {
        val bar = LocalHolyBarHeight.current
        Column(Modifier.fillMaxSize().padding(top = bar)) {
            ImportGlassField(
                value = query,
                onValueChange = { query = it },
                label = "搜索这个站点",
                modifier = Modifier.padding(horizontal = HolyPageGutterDp.dp),
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { submitted = query.trim() }),
            )
            when {
                loading && items.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) { InfiniteProgressIndicator() }
                error.isNotBlank() && items.isEmpty() -> Column(Modifier.padding(HolyPageGutterDp.dp)) {
                    Text(error, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
                    Text("重试", modifier = Modifier.padding(top = 12.dp).clickable { attempt++ }, color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.button)
                }
                else -> LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = HolyPageGutterDp.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    columnItemsIndexed(items, key = { index, item -> "$index:${item.id}" }) { _, item ->
                        ParkWorkCard(item, manifest, catalogId, ParkLayout.Kind.List, Modifier.fillMaxWidth()) { onOpen(item) }
                    }
                    if (!loading && items.isNotEmpty()) {
                        item {
                            Text(
                                "已经到底了 · 共 ${items.size} 部",
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote1,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParkCrossSite(
    keyword: String,
    category: String,
    onBack: () -> Unit,
    onOpen: (String, ParkWork) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var slots by remember(keyword, category) { mutableStateOf<List<ParkSiteSlot>>(emptyList()) }
    LaunchedEffect(keyword, category) {
        val peers = app.repository.park.catalog.sources.filter { it.category == category && ParkCatalog.enabled(it.category) }
        slots = peers.map { ParkSiteSlot(it.key, it.name, ParkRepository.catalogId(it.key), true, emptyList(), "") }
        val gate = Semaphore(4)
        val lock = Mutex()
        coroutineScope {
            peers.forEach { entry ->
                launch {
                    gate.withPermit {
                        try {
                            val id = ParkRepository.catalogId(entry.key)
                            val info = app.repository.park.manifestFor(id)
                            if (!info.canSearch) {
                                lock.withLock { slots = slots.filter { it.key != entry.key } }
                                return@withPermit
                            }
                            val page = app.repository.park.search(id, keyword, 1, null)
                            lock.withLock {
                                slots = slots.map { slot ->
                                    if (slot.key == entry.key) slot.copy(loading = false, items = page.items) else slot
                                }
                            }
                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                            throw cancel
                        } catch (failure: Throwable) {
                            val message = ParkLoads.failureMessage(failure, "没有结果") ?: throw failure
                            lock.withLock {
                                slots = slots.map { slot ->
                                    if (slot.key == entry.key) slot.copy(loading = false, error = message) else slot
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    HolyPage(
        title = "跨站查找版本",
        pageGlass = true,
        glassHeader = true,
        scrolling = true,
        navigationIcon = {
            GlassIconButton(onClick = onBack) {
                Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
            }
        },
    ) {
        Text("全部站点 · ${slots.size}", color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
        slots.forEach { slot ->
            Text(slot.name, modifier = Modifier.padding(top = 16.dp), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
            when {
                slot.loading && slot.items.isEmpty() -> Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(2) {
                        Box(
                            Modifier.width(148.dp).height(84.dp).clip(RoundedCornerShape(12.dp)).background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                        )
                    }
                }
                slot.error.isNotBlank() && slot.items.isEmpty() -> Text(
                    slot.error,
                    modifier = Modifier.padding(top = 8.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                )
                else -> LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    columnItemsIndexed(slot.items, key = { index, item -> "$index:${item.id}" }) { _, item ->
                        ParkWorkCard(item, null, slot.catalogId, ParkLayout.Kind.Grid, Modifier.width(196.dp), 16f / 9f) {
                            onOpen(slot.catalogId, item)
                        }
                    }
                }
            }
        }
    }
}

private suspend fun parkDownload(
    context: android.content.Context,
    app: HolyVideoApp,
    catalogId: String,
    workId: String,
    episodeId: String,
    title: String,
) {
    val videos = app.repository.park.videos(catalogId, workId, episodeId)
    val file = videos.firstOrNull { video ->
        val format = video.format.lowercase()
        format != "hls" && !video.url.contains(".m3u8", ignoreCase = true)
    }
    if (file == null) throw IllegalStateException("这个片源是分段清单，下载中心还没接入")
    val safe = title.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifBlank { workId }.take(80)
    val request = DownloadManager.Request(Uri.parse(file.url))
        .setTitle(safe)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "$safe.mp4")
    file.headers.forEach { (key, value) ->
        if (!key.equals("cookie", true)) request.addRequestHeader(key, value)
    }
    val manager = context.getSystemService(DownloadManager::class.java) ?: throw IllegalStateException("下载没有开始")
    manager.enqueue(request)
}

private suspend fun openParkShow(
    context: android.content.Context,
    app: HolyVideoApp,
    catalogId: String,
    workId: String,
    episodeId: String,
    title: String,
    startMs: Long = 0L,
): ParkShow {
    val videos = app.repository.park.videos(catalogId, workId, episodeId)
    if (videos.isEmpty()) throw IllegalStateException("没有播放地址")
    val document = app.repository.park.manifestDocument(catalogId)
    val index = videos.indexOfFirst { it.preferred }.let { if (it < 0) 0 else it }
    val session = com.holyvideo.app.park.ParkMediaSessions.open(
        context.applicationContext,
        document,
        videos,
        title,
        videos[index],
    )
    return ParkShow(session, title, videos, index, catalogId, workId, episodeId, startMs)
}

private suspend fun switchParkShow(
    context: android.content.Context,
    app: HolyVideoApp,
    show: ParkShow,
    index: Int,
): ParkShow {
    val video = show.videos.getOrNull(index) ?: return show
    val document = app.repository.park.manifestDocument(show.catalogId)
    val session = com.holyvideo.app.park.ParkMediaSessions.open(
        context.applicationContext,
        document,
        show.videos,
        show.title,
        video,
    )
    return show.copy(session = session, index = index)
}

private fun ParkDetail.toWork(fallbackCover: String): ParkWork = ParkWork(
    id = id,
    title = title,
    cover = cover.ifBlank { fallbackCover },
    subtitle = "",
    duration = duration,
    uploaded = uploaded,
    workCode = workCode,
    editions = editions,
)

private fun parkInitials(name: String): String {
    val letters = name.filter { !it.isWhitespace() }
    val latin = letters.filter { it.code < 128 && it.isLetterOrDigit() }
    return when {
        latin.length >= 2 -> latin.take(2).uppercase()
        letters.isNotEmpty() -> letters.take(1)
        else -> "?"
    }
}

private fun parkAvatar(key: String): Color {
    val palette = intArrayOf(
        0xFF3DDC97.toInt(),
        0xFF4C8DFF.toInt(),
        0xFFF5A623.toInt(),
        0xFFE85D75.toInt(),
        0xFFB388FF.toInt(),
        0xFF26C6DA.toInt(),
        0xFF8D6E63.toInt(),
    )
    val index = key.fold(0) { acc, char -> acc + char.code } % palette.size
    return Color(palette[index])
}
