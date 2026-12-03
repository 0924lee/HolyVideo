package com.holyvideo.app.ui.compose

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.plugin.PluginCover
import com.holyvideo.app.plugin.PluginCoverImages
import com.holyvideo.app.cms.CmsCategory
import com.holyvideo.app.cms.CmsListCopy
import com.holyvideo.app.cms.CmsChipReveal
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsItem
import com.holyvideo.app.cms.CmsMotionClock
import com.holyvideo.app.cms.CmsPlayerActivity
import com.holyvideo.app.cms.CmsPlayerGestures
import com.holyvideo.app.cms.CmsEpisodeGrid
import com.holyvideo.app.cms.CmsProbe
import com.holyvideo.app.cms.CmsPosterCopy
import com.holyvideo.app.cms.CmsPosterFrame
import com.holyvideo.app.cms.CmsQuery
import com.holyvideo.app.cms.CmsSessions
import com.holyvideo.app.cms.CmsSheetChrome
import com.holyvideo.app.cms.CmsSourceGrid
import com.holyvideo.app.cms.CmsSourceInset
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.ui.LibraryViewModel
import com.holyvideo.app.ui.PluginSheet
import com.holyvideo.app.ui.PluginPreviewUi
import com.holyvideo.app.ui.SubscriptionPreviewUi
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun CmsSourceScreen(
    library: LibraryViewModel,
    catalogId: String,
    onBack: () -> Unit,
    onOpenDetail: (String, String, String, String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
    val libraryState by library.ui.collectAsStateWithLifecycle()
    val catalog = libraryState.catalogs.firstOrNull { it.id == catalogId }
    val plugin = catalog?.sourcePlatform == "plugin"
    val title = catalog?.displayTitle() ?: "订阅"
    val previews = libraryState.coverPreviews != false
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var categories by remember { mutableStateOf<List<CmsCategory>>(emptyList()) }
    var typeId by remember { mutableStateOf<String?>(null) }
    var rows by remember { mutableStateOf<List<CmsItem>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var pageCount by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var categoryError by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()
    val density = LocalDensity.current
    val motion = CmsMotionClock.contentMs(rememberAnimatorScale())
    val listFade = remember { Animatable(0f) }
    LaunchedEffect(catalogId, typeId, submitted, refresh) {
        listFade.snapTo(0f)
    }
    LaunchedEffect(loading, rows, error) {
        if (loading) return@LaunchedEffect
        if (motion == 0) listFade.snapTo(1f) else listFade.animateTo(1f, tween(motion))
    }
    val sheet by library.pluginSheet.collectAsStateWithLifecycle()
    val updating by library.pluginUpdating.collectAsStateWithLifecycle()
    val openSheet = sheet?.takeIf { it.catalogId == catalogId }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerSeed = with(density) {
        CmsSourceInset.headerSeedDp(statusTop.value, 64f).dp
    }
    fun submitSearch() {
        submitted = CmsQuery.confirmed(query)
    }
    LaunchedEffect(catalogId, refresh, plugin) {
        loading = true
        categoryError = ""
        categories = runCatching {
            if (plugin) app.repository.plugins.categories(catalogId, refresh > 0)
            else app.repository.cms.categories(catalogId, refresh > 0)
        }.getOrElse {
            categoryError = it.message ?: "分类加载失败"
            emptyList()
        }
        loading = false
    }
    LaunchedEffect(catalogId, submitted, typeId, refresh, plugin) {
        page = 1
        loading = true
        error = ""
        val result = runCatching {
            if (submitted.isEmpty()) {
                if (plugin) app.repository.plugins.browse(catalogId, typeId, 1, refresh > 0)
                else app.repository.cms.browse(catalogId, typeId, 1, refresh > 0)
            } else if (plugin) {
                app.repository.plugins.search(catalogId, submitted, 1)
            } else {
                app.repository.cms.search(catalogId, submitted, 1)
            }
        }
        result.onSuccess {
            rows = it.items
            pageCount = it.pageCount
            loading = false
        }.onFailure {
            rows = emptyList()
            error = it.message ?: "加载失败"
            loading = false
        }
    }
    HolyPage(
        title = title,
        pageGlass = true,
        glassHeader = true,
        scrolling = false,
        contentScrolled = grid.canScrollBackward,
        headerSeed = headerSeed,
        navigationIcon = {
            top.yukonga.miuix.kmp.glass.GlassIconButton(onClick = onBack) {
                top.yukonga.miuix.kmp.basic.Icon(HolyIcons.Back, contentDescription = "返回", tint = MiuixTheme.colorScheme.onSurface)
            }
        },
        headerActions = {
            if (plugin) {
                Text(
                    if (openSheet != null && openSheet.kind == "线路" && openSheet.busy) "检测中" else "线路",
                    modifier = Modifier.clickable { library.openPluginLines(catalogId) }.padding(8.dp),
                    color = MiuixTheme.colorScheme.primary,
                    style = MiuixTheme.textStyles.button,
                )
                Text(
                    if (openSheet != null && openSheet.kind == "镜像" && openSheet.busy) "获取中" else "镜像",
                    modifier = Modifier.clickable { library.openPluginMirrors(catalogId) }.padding(8.dp),
                    color = MiuixTheme.colorScheme.primary,
                    style = MiuixTheme.textStyles.button,
                )
                Text(
                    if (updating == catalogId) "更新中" else "更新",
                    modifier = Modifier.clickable { library.updatePlugin(catalogId) }.padding(8.dp),
                    color = MiuixTheme.colorScheme.primary,
                    style = MiuixTheme.textStyles.button,
                )
            }
            Text(
                if (loading && refresh > 0) "刷新中" else "刷新",
                modifier = Modifier.clickable {
                    loading = true
                    error = ""
                    refresh += 1
                }.padding(8.dp),
                color = MiuixTheme.colorScheme.primary,
                style = MiuixTheme.textStyles.button,
            )
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(CmsSourceGrid.MIN_CELL_DP.dp),
            state = grid,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(CmsSourceGrid.SPACING_DP.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    CmsSourceSearch(query, { query = it }, onSubmit = { submitSearch() })
                    CmsChips(
                        labels = listOf("最新") + categories.map { it.typeName },
                        selected = if (typeId == null) 0 else categories.indexOfFirst { it.typeId == typeId }.let { if (it < 0) 0 else it + 1 },
                        onSelect = { index ->
                            typeId = if (index <= 0) null else categories.getOrNull(index - 1)?.typeId
                            submitted = if (query.isBlank()) "" else submitted
                        },
                    )
                    Text(
                        "资源来自你导入的站点。",
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
            }
            if (loading && rows.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        InfiniteProgressIndicator()
                    }
                }
            }
            val failure = when {
                error.isNotBlank() -> error
                !loading && rows.isEmpty() && submitted.isBlank() && categoryError.isNotBlank() -> categoryError
                else -> ""
            }
            if (failure.isNotBlank() && rows.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Text(
                            CmsListCopy.shown(submitted.isNotBlank(), failure),
                            color = MiuixTheme.colorScheme.onSurface,
                            style = MiuixTheme.textStyles.body2,
                        )
                        Text(
                            "重试",
                            modifier = Modifier.clickable { refresh += 1 }.padding(top = 8.dp),
                            color = MiuixTheme.colorScheme.primary,
                            style = MiuixTheme.textStyles.button,
                        )
                    }
                }
            }
            if (!loading && failure.isBlank() && rows.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        CmsListCopy.placeholder(submitted.isNotBlank()),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
            items(rows, key = { it.vodId.ifBlank { it.name } }) { item ->
                CmsCoverCell(
                    item,
                    previews,
                    Modifier.graphicsLayer { alpha = listFade.value },
                    pluginCatalog = if (plugin) catalogId else "",
                    reload = refresh,
                ) {
                    onOpenDetail(item.vodId, item.name, item.pic, item.stream)
                }
            }
            if (page < pageCount) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LaunchedEffect(catalogId, submitted, typeId, page) {
                        if (page >= pageCount) return@LaunchedEffect
                        loadingMore = true
                        val next = page + 1
                        try {
                            val result = runCatching {
                                if (submitted.isEmpty()) {
                                    if (plugin) app.repository.plugins.browse(catalogId, typeId, next, false)
                                    else app.repository.cms.browse(catalogId, typeId, next, false)
                                } else if (plugin) {
                                    app.repository.plugins.search(catalogId, submitted, next)
                                } else {
                                    app.repository.cms.search(catalogId, submitted, next)
                                }
                            }
                            result.onSuccess {
                                page = next
                                pageCount = it.pageCount
                                rows = rows + it.items
                            }
                        } finally {
                            loadingMore = false
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                        if (loadingMore) InfiniteProgressIndicator()
                    }
                }
            }
        }
        if (plugin && openSheet != null) {
            PluginChoicePanel(
                openSheet,
                onChoose = { library.choosePluginSheet(it) },
                onClose = { library.dismissPluginSheet() },
            )
        }
    }
    LaunchedEffect(plugin, rows, grid.layoutInfo.visibleItemsInfo.firstOrNull()?.index, grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index) {
        if (!plugin || rows.isEmpty() || !previews) return@LaunchedEffect
        val keys = grid.layoutInfo.visibleItemsInfo.map { it.key }.toSet()
        val last = rows.indexOfLast { (it.vodId.ifBlank { it.name }) in keys }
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

@Composable
fun CmsDetailScreen(
    library: LibraryViewModel,
    place: ShellPlace,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HolyVideoApp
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
    LaunchedEffect(place.cmsCatalogId, place.cmsVodId, plugin) {
        if (detail == null) loading = true
        error = ""
        runCatching {
            if (plugin) app.repository.plugins.detail(place.cmsCatalogId, place.cmsVodId, place.cmsStream)
            else app.repository.cms.detail(place.cmsCatalogId, place.cmsVodId)
        }
            .onSuccess {
                detail = it
                if (plugin) library.keepPluginDetail(place.cmsCatalogId, place.cmsVodId, it)
                val remembered = CmsSessions.rememberedLine(place.cmsCatalogId, place.cmsVodId)
                line = if (remembered != null && remembered in it.lines.indices) remembered else it.lineIndex
                loading = false
                if (plugin) {
                    val merged = coroutineScope {
                        val tags = async {
                            runCatching { app.repository.plugins.tags(place.cmsCatalogId) }.getOrDefault(emptyList())
                        }
                        val related = async {
                            runCatching { app.repository.plugins.related(place.cmsCatalogId, place.cmsVodId) }.getOrDefault(emptyList())
                        }
                        it.copy(
                            tags = (it.tags + tags.await()).distinct(),
                            related = if (it.related.isNotEmpty()) it.related else related.await(),
                        )
                    }
                    detail = merged
                    library.keepPluginDetail(place.cmsCatalogId, place.cmsVodId, merged)
                }
            }
            .onFailure {
                error = it.message ?: "详情加载失败"
                loading = false
            }
    }
    val shown = detail
    val bodyFade = remember(place.cmsVodId) { Animatable(0f) }
    LaunchedEffect(loading, shown, error) {
        if (loading && shown == null && error.isBlank()) return@LaunchedEffect
        if (motion == 0) bodyFade.snapTo(1f) else bodyFade.animateTo(1f, tween(motion))
    }
    HolyPage(
        title = place.cmsTitle.ifBlank { shown?.item?.name ?: "加载中" },
        pageGlass = true,
        glassHeader = true,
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
        if (plugin && heroCovers.isNotEmpty() && previews) {
            PluginCoverBox(
                place.cmsCatalogId,
                heroCovers,
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)),
            )
        } else if (heroCovers.isNotEmpty() && previews) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp))) {
                CmsStill(heroCovers, Modifier.fillMaxSize())
            }
        } else if (heroTitle.isNotBlank()) {
            CmsLetter(heroTitle, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        }
        if (loading && shown == null) {
            InfiniteProgressIndicator(Modifier.padding(top = 24.dp).align(Alignment.CenterHorizontally))
        }
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = bodyFade.value }) {
        if (error.isNotBlank()) {
            Text(error, modifier = Modifier.padding(top = 12.dp), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body2)
        }
        if (shown != null) {
            val blurb = shown.item.blurb
            if (shown.tags.isNotEmpty()) {
                CmsDetailGroup(title = "标签") {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        shown.tags.forEach { tag ->
                            CmsEpisodeChip(tag, cleartext = false, selected = false) {}
                        }
                    }
                }
            }
            if (blurb.isNotBlank()) {
                CatalogGlassCard {
                    Text(
                        blurb,
                        modifier = Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
            if (plugin && shown.bodyImages.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    shown.bodyImages.forEach { image ->
                        CmsBodyImage(place.cmsCatalogId, image)
                    }
                }
            }
            CmsDetailGroup(
                title = "线路",
                summary = if (shown.lines.getOrNull(line)?.episodes?.any { it.cleartext } == true) "含明文地址" else null,
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    shown.lines.forEachIndexed { index, playLine ->
                        CmsEpisodeChip(playLine.name, cleartext = false, selected = index == line) {
                            line = index
                            CmsSessions.rememberLine(place.cmsCatalogId, place.cmsVodId, index)
                        }
                    }
                }
            }
            val episodes = shown.lines.getOrNull(line)?.episodes.orEmpty()
            if (episodes.isNotEmpty()) {
                CmsDetailGroup(title = "选集") {
                    AnimatedContent(
                        targetState = line,
                        transitionSpec = {
                            fadeIn(tween(motion)) togetherWith fadeOut(tween(motion))
                        },
                        label = "cms-episodes",
                    ) { lineKey ->
                        val shownEpisodes = shown.lines.getOrNull(lineKey)?.episodes.orEmpty()
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            shownEpisodes.chunked(CmsEpisodeGrid.COLUMNS).forEachIndexed { rowIndex, row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEachIndexed { offset, episode ->
                                        val episodeIndex = rowIndex * CmsEpisodeGrid.COLUMNS + offset
                                        CmsEpisodeChip(
                                            CmsPlayerGestures.episodeChipLabel(episodeIndex),
                                            episode.cleartext,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            val origin = CmsUrls.origin(catalog?.sourceAccounts.orEmpty())
                                            val session = CmsSessions.create(
                                                catalogId = place.cmsCatalogId,
                                                vodId = place.cmsVodId,
                                                title = shown.item.name,
                                                poster = shown.item.pic.ifBlank { place.cmsPic },
                                                apiOrigin = origin,
                                                lines = shown.lines,
                                                lineIndex = lineKey,
                                                episodeIndex = episodeIndex,
                                                kind = shown.item.typeName,
                                                lazyPlayback = plugin,
                                                stream = if (plugin) place.cmsStream else "",
                                            )
                                            CmsPlayerActivity.launch(context, session.id)
                                        }
                                    }
                                    repeat(CmsEpisodeGrid.COLUMNS - row.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (shown.related.isNotEmpty()) {
                CmsDetailGroup(title = "相关") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        shown.related.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { related ->
                                    CmsCoverCell(
                                        related,
                                        previews,
                                        Modifier.weight(1f),
                                        pluginCatalog = if (plugin) place.cmsCatalogId else "",
                                    ) {
                                        library.requestPlace(
                                            ShellNavigation.openCmsDetail(
                                                place,
                                                related.vodId,
                                                related.name,
                                                related.pic,
                                                related.stream,
                                            ),
                                        )
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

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
                summary = listOf(item.version, item.summary, probe[item.id].orEmpty(), if (item.installed) "已安装" else "").filter { it.isNotBlank() }.joinToString(" · "),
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
private fun CmsChips(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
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
            .padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val on = index == selected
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
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .onGloballyPositioned { coordinates ->
                        val start = coordinates.positionInParent().x.roundToInt()
                        val width = coordinates.size.width
                        val known = frames[index]
                        if (known == null || known.first != start || known.second != width) {
                            frames[index] = start to width
                        }
                    },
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

@Composable
private fun PluginChoicePanel(
    sheet: PluginSheet,
    onChoose: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val windowCap = PortraitSheet.maxHeightDp(LocalConfiguration.current.screenHeightDp).dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cap = if (maxHeight == Dp.Infinity) windowCap else minOf(maxHeight, windowCap)
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = cap)
                .clip(RoundedCornerShape(CmsSheetChrome.RADIUS_DP.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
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
            if (sheet.note.isNotBlank()) {
                Text(
                    sheet.note,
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
    reload: Int = 0,
    onClick: () -> Unit,
) {
    val badge = CmsPosterCopy.episodeBadge(item.remarks, item.playFrom, item.playUrl)
    val place = CmsPosterCopy.placeLine(item.typeName, item.area)
    val frame = CmsPosterFrame.FRAME_ASPECT
    val covers = item.pics.filter { it.isNotBlank() }.distinct().ifEmpty { listOf(item.pic).filter { it.isNotBlank() } }
    val waiting = previews && covers.isNotEmpty()
    var missed by remember(covers, pluginCatalog, reload) { mutableStateOf(false) }
    val pluginBitmap = rememberPluginBitmap(
        pluginCatalog,
        if (pluginCatalog.isNotBlank() && waiting) covers else emptyList(),
        reload,
        onFailed = { missed = true },
    )
    val cmsBitmap = rememberCmsBitmap(
        if (pluginCatalog.isBlank() && waiting) covers else emptyList(),
        bytes,
        onFailed = { missed = true },
    )
    val bitmap = if (pluginCatalog.isNotBlank()) pluginBitmap else cmsBitmap
    val fade = remember(bitmap) { Animatable(0f) }
    LaunchedEffect(bitmap) {
        if (bitmap != null && pluginCatalog.isNotBlank()) fade.animateTo(1f, tween(180)) else fade.snapTo(1f)
    }
    Column(modifier.cmsPressed(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(frame)
                .clip(RoundedCornerShape(18.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer),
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
            if (!badge.isNullOrBlank() && (bitmap != null || !waiting || missed)) {
                CmsCountBadge(badge, Modifier.align(Alignment.BottomStart))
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
            place.ifBlank { " " },
            modifier = Modifier.padding(top = 2.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
    val fill = if (selected) colors.primary else colors.surfaceContainer
    val ink = when {
        selected -> colors.onPrimary
        cleartext -> colors.primary
        else -> colors.onSurface
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .cmsPressed(onClick = onClick)
            .clip(RoundedCornerShape(16.dp))
            .background(fill)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = ink, style = MiuixTheme.textStyles.button, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CmsSourceSearch(query: String, onQuery: (String) -> Unit, onSubmit: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    fun submit() {
        onSubmit()
        keyboard?.hide()
    }
    ImportGlassField(
        value = query,
        onValueChange = onQuery,
        label = "搜索这个站点",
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
    )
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
internal fun Modifier.cmsPressed(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val motion = CmsMotionClock.pressMs(rememberAnimatorScale())
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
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

@Composable
internal fun CmsShellBack(place: ShellPlace, library: LibraryViewModel): () -> Unit {
    return {
        val next = ShellNavigation.back(place)
        if (next != null) library.requestPlace(next)
    }
}
