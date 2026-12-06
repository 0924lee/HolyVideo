package com.holyvideo.app.ui.compose

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.cms.CmsPlayerActivity
import com.holyvideo.app.cms.CmsSessions
import com.holyvideo.app.park.ParkCatalog
import com.holyvideo.app.park.ParkLoads
import com.holyvideo.app.park.ParkDecrypt
import com.holyvideo.app.park.ParkDetail
import com.holyvideo.app.park.ParkGroup
import com.holyvideo.app.park.ParkManifest
import com.holyvideo.app.park.ParkPageImage
import com.holyvideo.app.park.ParkPlayback
import com.holyvideo.app.park.ParkSourceEntry
import com.holyvideo.app.park.ParkWork
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.ui.LibraryViewModel
import kotlinx.coroutines.launch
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
    Box(Modifier.fillMaxSize()) {
        ParkSourcePage(library, catalogId, onBack, onOpenDetail)
        CatalogPageSlide(visible = place.page == com.holyvideo.app.shell.ShellPage.CmsDetail && place.cmsVodId.isNotBlank(), animate = true) {
            ParkDetailPage(
                catalogId = catalogId,
                workId = place.cmsVodId,
                title = place.cmsTitle,
                cover = place.cmsPic,
                onBack = onBack,
            )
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
    var items by remember(catalogId) { mutableStateOf<List<ParkWork>>(emptyList()) }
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
    LaunchedEffect(catalogId, feed, submitted, reload, manifest) {
        val current = manifest ?: return@LaunchedEffect
        if (submitted.isBlank() && feed.isBlank()) return@LaunchedEffect
        val ticket = ++loadTicket
        loading = true
        error = ""
        items = emptyList()
        page = 1
        cursor = null
        try {
            val loaded = if (submitted.isNotBlank()) {
                app.repository.park.search(catalogId, submitted, 1, null)
            } else {
                app.repository.park.feed(catalogId, feed, 1, null)
            }
            ensureActive()
            if (loadTicket != ticket) return@LaunchedEffect
            items = loaded.items
            page = loaded.page
            cursor = loaded.cursor
            hasNext = loaded.hasNext
        } catch (failure: Throwable) {
            if (loadTicket != ticket) throw failure
            val message = ParkLoads.failureMessage(failure, "加载失败") ?: throw failure
            items = emptyList()
            error = message
        } finally {
            if (loadTicket == ticket) loading = false
        }
        if (current.key.isBlank()) return@LaunchedEffect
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
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(top = bar, start = HolyPageGutterDp.dp, end = HolyPageGutterDp.dp)) {
                if (manifest?.canSearch == true) {
                    ImportGlassField(
                        value = query,
                        onValueChange = { query = it },
                        label = "搜索这个站点",
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onSearch = { submitted = query.trim() },
                            onDone = { submitted = query.trim() },
                        ),
                    )
                }
                val feeds = manifest?.feeds.orEmpty()
                if (submitted.isBlank() && feeds.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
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
                                        feed = item.key
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                style = MiuixTheme.textStyles.button,
                            )
                        }
                    }
                }
            }
            when {
                loading && items.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 28.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator()
                }
                error.isNotBlank() && items.isEmpty() -> Text(
                    error,
                    modifier = Modifier.padding(HolyPageGutterDp.dp),
                    color = MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.body2,
                )
                items.isEmpty() && !loading -> Text(
                    "这里还没有内容。",
                    modifier = Modifier.padding(HolyPageGutterDp.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(148.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = HolyPageGutterDp.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(items, key = { index, item -> "$index:${item.id}" }) { index, item ->
                        if (index >= items.lastIndex - 2 && hasNext && !loading) {
                            LaunchedEffect(page, cursor, index) {
                                val ticket = ++loadTicket
                                loading = true
                                val next = page + 1
                                try {
                                    val loaded = if (submitted.isNotBlank()) {
                                        app.repository.park.search(catalogId, submitted, next, cursor)
                                    } else {
                                        app.repository.park.feed(catalogId, feed, next, cursor)
                                    }
                                    ensureActive()
                                    if (loadTicket != ticket) return@LaunchedEffect
                                    items = items + loaded.items
                                    page = loaded.page
                                    cursor = loaded.cursor
                                    hasNext = loaded.hasNext
                                } catch (failure: Throwable) {
                                    if (ParkLoads.failureMessage(failure, "加载失败") == null || loadTicket != ticket) throw failure
                                } finally {
                                    if (loadTicket == ticket) loading = false
                                }
                            }
                        }
                        ParkWorkCard(item, manifest, catalogId) {
                            val current = manifest
                            if (current?.category == "shortvideo") {
                                scope.launch {
                                    try {
                                        playPark(context, app, catalogId, item.id, "_", item.title, item.cover, current.homepage)
                                    } catch (failure: Throwable) {
                                        error = ParkLoads.failureMessage(failure, "没有播放地址") ?: throw failure
                                    }
                                }
                            } else {
                                onOpenDetail(item.id, item.title, item.cover)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParkWorkCard(work: ParkWork, manifest: ParkManifest?, catalogId: String, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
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
            modifier = Modifier.fillMaxWidth().height(196.dp).clip(RoundedCornerShape(16.dp)),
            scale = ContentScale.Crop,
        )
        Text(
            work.title,
            modifier = Modifier.padding(top = 6.dp),
            color = colors.onSurface,
            style = styles.body2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ParkDetailPage(
    catalogId: String,
    workId: String,
    title: String,
    cover: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    var detail by remember(catalogId, workId) { mutableStateOf<ParkDetail?>(null) }
    var manifest by remember(catalogId) { mutableStateOf<ParkManifest?>(null) }
    var error by remember(catalogId, workId) { mutableStateOf("") }
    var loading by remember(catalogId, workId) { mutableStateOf(true) }
    var reading by remember(catalogId, workId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = reading != null) { reading = null }
    LaunchedEffect(catalogId, workId) {
        loading = true
        error = ""
        try {
            val loadedManifest = app.repository.park.manifestFor(catalogId)
            val loadedDetail = app.repository.park.detail(catalogId, workId)
            ensureActive()
            manifest = loadedManifest
            detail = loadedDetail
        } catch (failure: Throwable) {
            error = ParkLoads.failureMessage(failure, "详情没有打开") ?: throw failure
        }
        loading = false
    }
    val shown = detail
    val name = shown?.title?.ifBlank { title } ?: title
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
            if (loading && shown == null) {
                InfiniteProgressIndicator(Modifier.padding(top = 24.dp).align(Alignment.CenterHorizontally))
            }
            if (error.isNotBlank()) {
                Text(error, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
            }
            if (shown != null) {
                val image = shown.imageSource(manifest)
                ParkRemoteImage(
                    catalogId = catalogId,
                    url = shown.cover.ifBlank { cover },
                    headers = manifest?.imageHeaders.orEmpty(),
                    decrypt = manifest?.imageDecrypt,
                    segments = 0,
                    maxEdge = 1080,
                    browserImages = manifest?.imageBrowser == true,
                    imageOrigin = manifest?.imageOrigin.orEmpty(),
                    homepage = manifest?.homepage.orEmpty(),
                    modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp)),
                    scale = ContentScale.Crop,
                )
                if (shown.description.isNotBlank()) {
                    Text(
                        shown.description,
                        modifier = Modifier.padding(top = 12.dp),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
                if (shown.tags.isNotEmpty()) {
                    Text(
                        shown.tags.joinToString("  "),
                        modifier = Modifier.padding(top = 8.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
                val action = if (image) "阅读" else "播放"
                Text(
                    action,
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.16f))
                        .clickable {
                            if (image) {
                                reading = shown.readId()
                            } else if (manifest?.canVideos == true) {
                                scope.launch {
                                    try {
                                        playPark(context, app, catalogId, shown.id, shown.readId(), shown.title, shown.cover, manifest?.homepage.orEmpty())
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
                    color = MiuixTheme.colorScheme.primary,
                    style = MiuixTheme.textStyles.button,
                )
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
                                            playPark(context, app, catalogId, shown.id, chapter.id, shown.title, shown.cover, manifest?.homepage.orEmpty())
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
            }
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

private suspend fun playPark(
    context: android.content.Context,
    app: HolyVideoApp,
    catalogId: String,
    workId: String,
    episodeId: String,
    title: String,
    cover: String,
    homepage: String,
) {
    val videos = app.repository.park.videos(catalogId, workId, episodeId)
    if (videos.isEmpty()) throw IllegalStateException("没有播放地址")
    val lines = ParkPlayback.lines(videos)
    val session = CmsSessions.create(
        catalogId = catalogId,
        vodId = workId,
        title = title,
        poster = cover,
        apiOrigin = ParkPlayback.origin(homepage),
        lines = lines,
        lineIndex = ParkPlayback.preferred(videos, lines),
        episodeIndex = 0,
        kind = "park",
        lazyPlayback = false,
        attachSite = true,
    )
    CmsPlayerActivity.launch(context, session.id)
}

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
