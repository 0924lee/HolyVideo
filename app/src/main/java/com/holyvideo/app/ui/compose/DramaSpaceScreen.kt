package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.R
import com.holyvideo.app.cms.CmsSessions
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.cms.DramaProgressLabel
import com.holyvideo.app.cms.CmsPosterCopy
import com.holyvideo.app.cms.CmsPosterFrame
import com.holyvideo.app.cms.CmsShelf
import com.holyvideo.app.cms.DramaSpaceStore
import com.holyvideo.app.cms.CmsPlayerActivity
import com.holyvideo.app.data.FavoriteEntity
import com.holyvideo.app.data.WatchHistoryEntity
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.ui.LibraryViewModel
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun DramaSpaceScreen(
    library: LibraryViewModel,
    place: ShellPlace,
    onBack: () -> Unit,
    onOpenDetail: (vodId: String, title: String, pic: String, stream: String) -> Unit,
) {
    val app = LocalContext.current.applicationContext as HolyVideoApp
    val catalogId = place.cmsCatalogId
    val focusFavorites = place.cmsListKind == DramaSpaceStore.FOCUS_FAVORITES
    val history by app.repository.dramaSpace.observeHistory(catalogId).collectAsStateWithLifecycle(emptyList())
    val favorites by app.repository.dramaSpace.observeFavorites(catalogId).collectAsStateWithLifecycle(emptyList())
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var filter by remember { mutableStateOf(0) } // 0 all 1 updating 2 finished
    var panelExpanded by remember { mutableStateOf(focusFavorites) }
    var showAllHistory by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val onSurface = MiuixTheme.colorScheme.onSurface
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary
    // Dark mode: bare blue text actions and tinted filter chips take the catalog
    // glass button used by the detail tag labels. Light mode is unchanged.
    val darkButtons = catalogWashDark()

    val filteredFavorites = remember(favorites, filter, query) {
        favorites.asSequence()
            .filter { row ->
                if (query.isBlank()) true else row.title.contains(query.trim(), ignoreCase = true) ||
                    row.categoryTag.contains(query.trim(), ignoreCase = true)
            }
            .filter { row ->
                when (filter) {
                    1 -> row.finished == 0
                    2 -> row.finished == 1
                    else -> true
                }
            }
            .toList()
    }
    val filteredHistory = remember(history, query) {
        if (query.isBlank()) history
        else history.filter { it.title.contains(query.trim(), ignoreCase = true) }
    }

    fun playHistory(row: WatchHistoryEntity) {
        scope.launch {
            val session = withContext(Dispatchers.IO) {
                resumeSession(app, catalogId, row)
            } ?: run {
                onOpenDetail(row.dramaId, row.title, row.coverUrl, row.stream)
                return@launch
            }
            CmsPlayerActivity.launch(context, session.id)
        }
    }

    val dramaNavBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize()) {
    DramaSpacePagePlate()
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Box(Modifier.align(Alignment.CenterStart)) {
                top.yukonga.miuix.kmp.glass.GlassIconButton(onClick = onBack) {
                    top.yukonga.miuix.kmp.basic.Icon(
                        HolyIcons.Back,
                        contentDescription = "返回",
                        tint = onSurface,
                    )
                }
            }
            if (searching) {
              Row(
                Modifier.fillMaxWidth().padding(start = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MiuixTheme.textStyles.body1.copy(color = onSurface),
                    cursorBrush = SolidColor(primary),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .then(
                            if (darkButtons) {
                                val backdrop = LocalCatalogPageBackdrop.current
                                if (backdrop != null && isRuntimeShaderSupported()) {
                                    Modifier.glassPanel(
                                        backdrop = backdrop,
                                        shape = GlassShape(20.dp),
                                        style = GlassDefaults.style(true),
                                        shadow = null,
                                        shading = true,
                                    )
                                } else {
                                    Modifier.clip(RoundedCornerShape(20.dp)).background(MiuixTheme.colorScheme.surfaceContainer)
                                }
                            } else {
                                Modifier.clip(RoundedCornerShape(20.dp)).background(MiuixTheme.colorScheme.surfaceContainer)
                            },
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text("搜索收藏和历史", color = muted, style = MiuixTheme.textStyles.body1)
                        inner()
                    },
                )
                if (darkButtons) {
                    CmsDarkGlassAction(
                        "取消",
                        modifier = Modifier.padding(start = 10.dp),
                        style = MiuixTheme.textStyles.body1,
                    ) {
                        searching = false
                        query = ""
                    }
                } else {
                    Text(
                        "取消",
                        color = primary,
                        style = MiuixTheme.textStyles.body1,
                        modifier = Modifier.padding(start = 10.dp).clickable {
                            searching = false
                            query = ""
                        },
                    )
                }
              }
            } else {
                Text(
                    "追剧空间",
                    color = onSurface,
                    style = MiuixTheme.textStyles.title3,
                    modifier = Modifier.align(Alignment.Center),
                )
                Row(
                    Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val toggleManage = {
                        managing = !managing
                        if (!managing) selected = emptySet()
                    }
                    if (darkButtons) {
                        CmsDarkGlassAction("搜索", style = MiuixTheme.textStyles.body1) { searching = true }
                        Spacer(Modifier.width(8.dp))
                        CmsDarkGlassAction(if (managing) "完成" else "管理", style = MiuixTheme.textStyles.body1, onClick = toggleManage)
                    } else {
                        Text("搜索", color = primary, style = MiuixTheme.textStyles.body1, modifier = Modifier.clickable { searching = true })
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (managing) "完成" else "管理",
                            color = primary,
                            style = MiuixTheme.textStyles.body1,
                            modifier = Modifier.clickable(onClick = toggleManage),
                        )
                    }
                }
            }
        }

        if (showAllHistory) {
            AllHistoryList(
                rows = filteredHistory,
                managing = managing,
                selected = selected,
                onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
                onPlay = ::playHistory,
                onBack = { showAllHistory = false },
                onDelete = { ids ->
                    scope.launch { app.repository.dramaSpace.removeHistories(catalogId, ids.toList()) }
                    selected = emptySet()
                },
            )
        } else {
            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CmsDoorMark(CmsDoorClock)
                    Text(
                        "最近在看",
                        color = onSurface,
                        style = MiuixTheme.textStyles.body1,
                    )
                }
                if (filteredHistory.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                        Text("暂无观看记录", color = muted, style = MiuixTheme.textStyles.body2)
                    }
                } else {
                    DepthHistoryCarousel(
                        items = filteredHistory.take(20),
                        onClick = ::playHistory,
                        onLongClick = { row ->
                            // simple: open detail
                            onOpenDetail(row.dramaId, row.title, row.coverUrl, row.stream)
                        },
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        if (darkButtons) {
                            CmsDarkGlassAction("全部历史 >", style = MiuixTheme.textStyles.footnote1) { showAllHistory = true }
                        } else {
                            Text(
                                "全部历史 >",
                                color = primary,
                                style = MiuixTheme.textStyles.footnote1,
                                modifier = Modifier.clickable { showAllHistory = true },
                            )
                        }
                    }
                }

                val shape = RoundedCornerShape(topStart = if (panelExpanded) 0.dp else 28.dp, topEnd = if (panelExpanded) 0.dp else 28.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(shape)
                        .border(0.5.dp, MiuixTheme.colorScheme.dividerLine, shape),
                ) {
                    Box(
                        Modifier.fillMaxWidth().padding(top = 8.dp).clickable { panelExpanded = !panelExpanded },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(muted.copy(alpha = 0.35f)))
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CmsDoorMark(HolyIcons.Bookmark)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "我的收藏（" + favorites.size + "）",
                            color = onSurface,
                            style = MiuixTheme.textStyles.body1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("全部", "更新中", "已看完").forEachIndexed { index, label ->
                            val active = filter == index
                            if (darkButtons && active) {
                                // Selected filter: same glass as the source-home labels, light text.
                                CmsDarkGlassAction(
                                    label,
                                    style = MiuixTheme.textStyles.footnote1,
                                    weight = FontWeight.Medium,
                                ) { filter = index }
                            } else if (darkButtons) {
                                // Unselected filter: same glass as selected / source-home chips.
                                CmsDarkGlassAction(
                                    label,
                                    style = MiuixTheme.textStyles.footnote1,
                                ) { filter = index }
                            } else {
                                Text(
                                    label,
                                    color = if (active) primary else muted,
                                    style = MiuixTheme.textStyles.footnote1,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (active) primary.copy(alpha = 0.12f) else MiuixTheme.colorScheme.surfaceContainer)
                                        .clickable { filter = index }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (filteredFavorites.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("还没有收藏，去挑一部短剧吧", color = muted, style = MiuixTheme.textStyles.body2)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 8.dp + dramaNavBottom),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(filteredFavorites, key = { it.dramaId }) { row ->
                                FavoriteCard(
                                    row = row,
                                    managing = managing,
                                    selected = row.dramaId in selected,
                                    onOpen = {
                                        if (managing) {
                                            selected = if (row.dramaId in selected) selected - row.dramaId else selected + row.dramaId
                                        } else {
                                            onOpenDetail(row.dramaId, row.title, row.coverUrl, row.stream)
                                        }
                                    },
                                    onLong = {
                                        managing = true
                                        selected = selected + row.dramaId
                                    },
                                )
                            }
                        }
                    }
                }
            }
            if (managing && selected.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val unfavorite: () -> Unit = {
                        scope.launch {
                            app.repository.dramaSpace.removeFavorites(catalogId, selected.toList())
                            selected = emptySet()
                        }
                    }
                    val dropHistory: () -> Unit = {
                        scope.launch {
                            app.repository.dramaSpace.removeHistories(catalogId, selected.toList())
                            selected = emptySet()
                        }
                    }
                    if (darkButtons) {
                        CmsDarkGlassAction("取消收藏", ink = Color(0xFFF53F3F), style = MiuixTheme.textStyles.body1, onClick = unfavorite)
                        CmsDarkGlassAction("删除历史", ink = Color(0xFFF53F3F), style = MiuixTheme.textStyles.body1, onClick = dropHistory)
                    } else {
                        Text(
                            "取消收藏",
                            color = Color(0xFFF53F3F),
                            style = MiuixTheme.textStyles.body1,
                            modifier = Modifier.clickable(onClick = unfavorite),
                        )
                        Text(
                            "删除历史",
                            color = Color(0xFFF53F3F),
                            style = MiuixTheme.textStyles.body1,
                            modifier = Modifier.clickable(onClick = dropHistory),
                        )
                    }
                }
            }
        }
    }
    }
}


@Composable
private fun DramaSpacePagePlate() {
    if (LocalCatalogBarePage.current) {
        val paint = LocalCatalogWash.current
        CatalogWash(image = paint.image, photo = paint.photo)
        return
    }
    val backdrop = LocalCatalogPageBackdrop.current
    val plate = if (backdrop != null && isRuntimeShaderSupported()) {
        Modifier.catalogPageGlass(backdrop)
    } else {
        Modifier.background(GroupedSurface.page(MiuixTheme.colorScheme))
    }
    Box(Modifier.fillMaxSize()) {
        val paint = LocalCatalogWash.current
        CatalogWash(image = paint.image, photo = paint.photo)
        Box(Modifier.fillMaxSize().then(plate))
    }
}



@Composable
private fun DramaCover(catalogId: String, url: String, modifier: Modifier = Modifier) {
    val bitmap = rememberPluginBitmap(catalogId, url)
    Box(modifier.background(MiuixTheme.colorScheme.surfaceContainer)) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DepthHistoryCarousel(
    items: List<WatchHistoryEntity>,
    onClick: (WatchHistoryEntity) -> Unit,
    onLongClick: (WatchHistoryEntity) -> Unit,
) {
    val pager = rememberPagerState(pageCount = { items.size })
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Match the source homepage shelf: about 2.25 cards across.
        val pageWidth = CmsShelf.cardWidthDp(maxWidth.value, 12f).dp.coerceAtLeast(120.dp)
        val sidePad = ((maxWidth - pageWidth) / 2).coerceAtLeast(0.dp)
        val pageHeight = pageWidth / CmsPosterFrame.FRAME_ASPECT
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(horizontal = sidePad),
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth().height(pageHeight),
        ) { page ->
        val row = items[page]
        val pageOffset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue
        val scale = 1f - (pageOffset.coerceIn(0f, 1f) * 0.14f)
        val alpha = 1f - (pageOffset.coerceIn(0f, 1f) * 0.28f)
        Box(
            Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
                .fillMaxWidth()
                .aspectRatio(CmsPosterFrame.FRAME_ASPECT)
                .clip(RoundedCornerShape(20.dp))
                .combinedClickable(onClick = { onClick(row) }, onLongClick = { onLongClick(row) }),
        ) {
            DramaCover(catalogId = row.siteKey, url = row.coverUrl, modifier = Modifier.fillMaxSize())
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(12.dp),
            ) {
                Column {
                    Text(row.title, color = Color.White, style = MiuixTheme.textStyles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        DramaProgressLabel.episodeLine(row.episodeIndex, row.positionMs, row.durationMs),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MiuixTheme.textStyles.footnote1,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(DramaProgressLabel.fraction(row.positionMs, row.durationMs))
                                .background(MiuixTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
        val count = items.size.coerceAtMost(5)
        repeat(count) { index ->
            val active = pager.currentPage % count == index || (items.size <= 5 && pager.currentPage == index)
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(if (active) 7.dp else 5.dp)
                    .clip(CircleShape)
                    .background(if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f)),
            )
        }
    }
    } // BoxWithConstraints
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoriteCard(
    row: FavoriteEntity,
    managing: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onLong: () -> Unit,
) {
    Column(Modifier.combinedClickable(onClick = onOpen, onLongClick = onLong)) {
        Box {
            DramaCover(
                catalogId = row.siteKey,
                url = row.coverUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(CmsPosterFrame.FRAME_ASPECT)
                    .clip(RoundedCornerShape(14.dp)),
            )
            val score = CmsPosterCopy.scoreText(row.rating)
            if (score != null) {
                Text(
                    "★ " + score,
                    color = Color.White,
                    style = MiuixTheme.textStyles.footnote2,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (managing) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (selected) MiuixTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f))
                        .border(1.dp, MiuixTheme.colorScheme.primary, CircleShape),
                )
            }
        }
        Text(
            row.title,
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.body2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        val meta = listOfNotNull(
            CmsPosterCopy.scoreLine(row.rating),
            row.categoryTag.ifBlank { null },
        ).joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(meta, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 1)
        }
    }
}

@Composable
private fun AllHistoryList(
    rows: List<WatchHistoryEntity>,
    managing: Boolean,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onPlay: (WatchHistoryEntity) -> Unit,
    onBack: () -> Unit,
    onDelete: (Set<String>) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (catalogWashDark()) {
                CmsDarkGlassAction("< 返回画廊", style = MiuixTheme.textStyles.body1, onClick = onBack)
            } else {
                Text("< 返回画廊", color = MiuixTheme.colorScheme.primary, modifier = Modifier.clickable(onClick = onBack))
            }
            Spacer(Modifier.weight(1f))
            if (managing && selected.isNotEmpty()) {
                if (catalogWashDark()) {
                    CmsDarkGlassAction("删除", ink = Color(0xFFF53F3F), style = MiuixTheme.textStyles.body1) { onDelete(selected) }
                } else {
                    Text("删除", color = Color(0xFFF53F3F), modifier = Modifier.clickable { onDelete(selected) })
                }
            }
        }
        val groups = remember(rows) { groupHistory(rows) }
        groups.forEach { (label, list) ->
            Text(label, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1, modifier = Modifier.padding(vertical = 8.dp))
            list.forEach { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            if (managing) onToggle(row.dramaId) else onPlay(row)
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (managing) {
                        Box(
                            Modifier
                                .padding(end = 10.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(if (row.dramaId in selected) MiuixTheme.colorScheme.primary else Color.Transparent)
                                .border(1.dp, MiuixTheme.colorScheme.primary, CircleShape),
                        )
                    }
                    DramaCover(
                        catalogId = row.siteKey,
                        url = row.coverUrl,
                        modifier = Modifier.width(48.dp).aspectRatio(CmsPosterFrame.FRAME_ASPECT).clip(RoundedCornerShape(10.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.title, color = MiuixTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            DramaProgressLabel.episodeLine(row.episodeIndex, row.positionMs, row.durationMs),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                    }
                }
            }
        }
    }
}

private fun groupHistory(rows: List<WatchHistoryEntity>): List<Pair<String, List<WatchHistoryEntity>>> {
    val now = System.currentTimeMillis()
    val day = 86_400_000L
    val today = mutableListOf<WatchHistoryEntity>()
    val week = mutableListOf<WatchHistoryEntity>()
    val earlier = mutableListOf<WatchHistoryEntity>()
    rows.forEach { row ->
        val age = now - row.lastWatchedAt
        when {
            age < day -> today += row
            age < day * 7 -> week += row
            else -> earlier += row
        }
    }
    return buildList {
        if (today.isNotEmpty()) add("今天" to today)
        if (week.isNotEmpty()) add("本周" to week)
        if (earlier.isNotEmpty()) add("更早" to earlier)
    }
}

private suspend fun resumeSession(
    app: HolyVideoApp,
    catalogId: String,
    row: WatchHistoryEntity,
): com.holyvideo.app.cms.CmsPlaybackSession? {
    val plugin = catalogId.startsWith("plugin.")
    val detail = runCatching {
        if (plugin) app.repository.plugins.detail(catalogId, row.dramaId, row.stream)
        else app.repository.cms.detail(catalogId, row.dramaId)
    }.getOrNull() ?: return null
    val accountsOrigin = ""
    return CmsSessions.create(
        catalogId = catalogId,
        vodId = row.dramaId,
        title = detail.item.name.ifBlank { row.title },
        poster = detail.item.pic.ifBlank { row.coverUrl },
        apiOrigin = accountsOrigin,
        lines = detail.lines,
        lineIndex = row.lineIndex,
        episodeIndex = row.episodeIndex,
        kind = detail.item.typeName,
        lazyPlayback = plugin,
        startPositionMs = row.positionMs,
        stream = row.stream,
    )
}


@Composable
fun HomeDramaWidgetCard(
    catalogId: String,
    latest: WatchHistoryEntity?,
    latestFavorite: FavoriteEntity?,
    @Suppress("UNUSED_PARAMETER") favoriteCount: Int,
    onContinue: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val onSurface = MiuixTheme.colorScheme.onSurface
    val primary = MiuixTheme.colorScheme.primary
    val subtle = MiuixTheme.colorScheme.surfaceContainer
    val left = latest ?: latestFavorite?.let { fav ->
        WatchHistoryEntity(
            siteKey = fav.siteKey,
            dramaId = fav.dramaId,
            title = fav.title,
            coverUrl = fav.coverUrl,
            episodeIndex = 0,
            episodeTitle = "",
            lineIndex = 0,
            lineName = "",
            totalEpisodes = fav.totalEpisodes,
            positionMs = 0L,
            durationMs = 0L,
            lastWatchedAt = fav.createdAt,
            stream = fav.stream,
            score = fav.rating,
            categoryTag = fav.categoryTag,
            finished = fav.finished,
        )
    }
    CatalogGlassPanel(
        modifier = modifier
            .fillMaxWidth()
            .height(80.dp),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = left != null, onClick = onContinue)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DramaCover(
                    catalogId = catalogId,
                    url = left?.coverUrl.orEmpty(),
                    modifier = Modifier.size(width = 44.dp, height = 58.dp).clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(
                        left?.title ?: "暂无追剧记录",
                        color = onSurface,
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    val subtitle = when {
                        latest != null -> DramaProgressLabel.episodeLine(latest.episodeIndex, latest.positionMs, latest.durationMs)
                        latestFavorite != null -> "未观看 · 点击开播"
                        else -> "去挑一部短剧吧"
                    }
                    Text(subtitle, color = muted, style = MiuixTheme.textStyles.footnote1, maxLines = 1)
                    if (latest != null) {
                        Spacer(Modifier.height(5.dp))
                        Box(Modifier.fillMaxWidth(0.85f).height(2.5.dp).clip(CircleShape).background(primary.copy(alpha = 0.18f))) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(DramaProgressLabel.fraction(latest.positionMs, latest.durationMs))
                                    .background(primary),
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WidgetSquare(
                    label = "收藏",
                    icon = R.drawable.ic_bookmark,
                    onClick = onOpenFavorites,
                    subtle = subtle,
                    onSurface = onSurface,
                )
                WidgetSquare(
                    label = "历史",
                    icon = R.drawable.ic_history_clock,
                    onClick = onOpenHistory,
                    subtle = subtle,
                    onSurface = onSurface,
                )
            }
        }
    }
}

@Composable
private fun WidgetSquare(
    label: String,
    icon: Int,
    onClick: () -> Unit,
    subtle: Color,
    onSurface: Color,
) {
    // Dark: same glass as source-home label chips. Light keeps the solid fill.
    val dark = catalogWashDark()
    val backdrop = LocalCatalogPageBackdrop.current
    val shell = Modifier.size(56.dp).then(
        if (dark && backdrop != null && isRuntimeShaderSupported()) {
            Modifier.glassPanel(
                backdrop = backdrop,
                shape = GlassShape(14.dp),
                style = GlassDefaults.style(true),
                shadow = null,
                shading = true,
            )
        } else {
            Modifier.clip(RoundedCornerShape(14.dp)).background(subtle)
        },
    ).clickable(onClick = onClick)
    Column(
        shell,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(onSurface),
        )
        Spacer(Modifier.height(4.dp))
        Text(label, color = onSurface, style = MiuixTheme.textStyles.footnote2, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
