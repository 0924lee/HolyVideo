package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holyvideo.app.leepark.miuix3.*
import com.holyvideo.app.ui.compose.CatalogGlassPanel
import com.holyvideo.app.ui.compose.CatalogWashTone
import com.holyvideo.app.ui.compose.rememberAnimatorScale
import com.holyvideo.app.ui.compose.GroupedSurface
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.ProgressStore
import uniffi.park_ffi.SourceImages

/** 搜索页标题翻译缓存：切换 文/A 时不重新请求，也不丢失滚动位置。 */
internal object SearchTranslationCache {
    private val entries = object : LinkedHashMap<Pair<String, String>, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, String>?): Boolean = size > 512
    }

    @Synchronized
    fun get(original: String, target: String): String? = entries[original to target]

    @Synchronized
    fun put(original: String, target: String, value: String) {
        entries[original to target] = value
    }
}

@Composable
internal fun rememberSearchTranslation(original: String, active: Boolean): String? {
    val context = LocalContext.current
    val prefs = LocalParkPreferences.current
    val target = remember(prefs.copy.locale()) { translationCode(prefs.copy.locale()) }
    val translator = LocalRemoteTranslator.current
    val key = original to target
    var result by remember(original, target) { mutableStateOf(SearchTranslationCache.get(original, target)) }
    LaunchedEffect(original, target, active) {
        if (!active || original.isBlank()) return@LaunchedEffect
        val cached = SearchTranslationCache.get(original, target)
        if (cached != null) {
            result = cached
            return@LaunchedEffect
        }
        try {
            val value = translator(context, original, target)
            if (value.isNotBlank()) {
                SearchTranslationCache.put(original, target, value)
                result = value
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* 翻译失败时保留原文，不阻塞搜索结果。 */ }
    }
    return result
}

@Composable
internal fun SearchTitleText(
    original: String,
    translate: Boolean,
    style: TextStyle,
    maxLines: Int,
    modifier: Modifier = Modifier,
) {
    val translated = rememberSearchTranslation(original, translate)
    val shown = if (translate && translated != null) translated else original
    Crossfade(
        targetState = shown,
        animationSpec = tween(180),
        modifier = modifier,
        label = "searchTitleCrossfade",
    ) { text ->
        Text(
            text,
            style = style,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SiteSearchTopBar(
    prefs: ReaderPreferences,
    siteName: String,
    contentScrolled: Boolean,
    scrollBehavior: top.yukonga.miuix.kmp.basic.ScrollBehavior,
    backdrop: top.yukonga.miuix.kmp.blur.Backdrop?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit,
    bottomContent: @Composable ColumnScope.() -> Unit,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val density = LocalDensity.current
    val motionOn = rememberAnimatorScale() > 0f
    val basePlate = CatalogWashTone.plate(dark)
    val tintAlpha by animateFloatAsState(
        targetValue = if (contentScrolled) (if (dark) 0.78f else 0.80f) else (if (dark) 0.90f else 0.92f),
        animationSpec = tween(if (motionOn) 180 else 0),
        label = "searchTopBarTintAlpha",
    )
    val dividerAlpha by animateFloatAsState(
        targetValue = if (contentScrolled) 0.42f else 0f,
        animationSpec = tween(if (motionOn) 180 else 0),
        label = "searchTopBarDividerAlpha",
    )
    val blurPx = with(density) { 18.dp.toPx() }
    val useShaderBlur = backdrop != null && isRuntimeShaderSupported()
    val buttonFill = if (dark) colors.surfaceContainerHigh.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.86f)
    Box(modifier.fillMaxWidth().clipToBounds()) {
        // 受控玻璃底严格裁切在顶栏自身高度内：
        // 1) 避免 0.9.5-rc06 ProgressiveTopAppBarBand 对高 bottomContent 向下溢出 48~60dp 糊掉卡片；
        // 2) 即使某站点 LayerBackdrop 未就绪，仍有柔和同色系底色托住标题、按钮与标签，杜绝全透明叠图。
        Box(
            Modifier
                .matchParentSize()
                .then(
                    if (useShaderBlur) {
                        Modifier.textureBlur(
                            backdrop = backdrop,
                            shape = RectangleShape,
                            blurRadiusX = blurPx,
                            blurRadiusY = blurPx,
                        )
                    } else {
                        Modifier
                    },
                )
                .background(basePlate.copy(alpha = tintAlpha)),
        )
        GlassTopAppBar(
            title = siteName,
            isContentScrolled = contentScrolled,
            scrollBehavior = scrollBehavior,
            expandable = false,
            progressiveBlur = false,
            backdrop = backdrop,
            bandBrush = SolidColor(Color.Transparent),
            bandOverhang = 0.dp,
            style = GlassDefaults.style(dark),
            fill = buttonFill,
            defaultWindowInsetsPadding = false,
            modifier = Modifier.fillMaxWidth(),
            navigationIcon = {
                GlassIconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.back_action),
                        contentDescription = prefs.tr("返回"),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurface,
                    )
                }
            },
            actions = actions,
            bottomContent = {
                Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), content = bottomContent)
            },
        )
        if (dividerAlpha > 0.01f) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.dividerLine.copy(alpha = dividerAlpha)),
            )
        }
    }
}

@Composable
internal fun SearchGlassIcon(
    active: Boolean,
    onClick: () -> Unit,
    icon: Int,
    description: String,
    dot: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    GlassIconButton(onClick = onClick) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            if (active) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(colors.primary.copy(alpha = 0.14f)))
            }
            Icon(
                painterResource(icon),
                contentDescription = description,
                modifier = Modifier.size(22.dp),
                tint = if (active) colors.primary else colors.onSurface,
            )
            if (dot) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-3).dp, y = 3.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(colors.primary),
                )
            }
        }
    }
}

@Composable
internal fun SiteSearchCapsule(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    hint: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = LocalParkPreferences.current
    val colors = MiuixTheme.colorScheme
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(13.dp))
            .then(
                Modifier.parkGlassBand(13.dp, GroupedSurface.card(MiuixTheme.colorScheme)),
            )
            .border(0.6.dp, colors.dividerLine.copy(alpha = 0.45f), RoundedCornerShape(13.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .semantics { if (value.text.isNotEmpty()) contentDescription = hint },
                singleLine = true,
                textStyle = textStyle,
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focus.clearFocus()
                    onSearch()
                }),
                decorationBox = { field ->
                    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.text.isEmpty()) {
                            Text(
                                hint,
                                style = textStyle,
                                color = colors.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                },
            )
            if (value.text.isNotEmpty()) {
                IconButton(onClick = { onValueChange(TextFieldValue("")) }) {
                    Icon(
                        painterResource(R.drawable.close_action),
                        contentDescription = prefs.tr("清空"),
                        modifier = Modifier.size(18.dp),
                        tint = colors.onSurfaceVariantSummary,
                    )
                }
            }
            IconButton(onClick = {
                focus.clearFocus()
                onSearch()
            }) {
                Icon(
                    painterResource(R.drawable.search_action),
                    contentDescription = prefs.tr("搜索"),
                    modifier = Modifier.size(22.dp),
                    tint = colors.primary,
                )
            }
        }
    }
}

@Composable
internal fun SiteSearchSortBar(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    filterCount: Int,
    onFilter: () -> Unit,
    modifier: Modifier = Modifier,
    extraActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val prefs = LocalParkPreferences.current
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val selectedBg = lerp(colors.surface, colors.primary, if (dark) 0.24f else 0.14f)
    val unselectedBg = colors.surfaceContainerHigh
    val filterBg = if (filterCount > 0) selectedBg else unselectedBg
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.weight(1f).clipToBounds()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tabs.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(if (selected) selectedBg else unselectedBg)
                            .then(
                                if (selected) Modifier.border(1.dp, colors.primary.copy(alpha = 0.42f), CircleShape)
                                else Modifier,
                            )
                            .clickable(role = Role.Tab) { onSelect(index) }
                            .padding(horizontal = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) colors.primary else colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                extraActions?.invoke(this)
            }
        }
        // 右侧固定过滤胶囊，使用不透明高对比度实底，和可横滑排序区保持清晰间距。
        Surface(
            shape = CircleShape,
            color = filterBg,
            contentColor = if (filterCount > 0) colors.primary else colors.onSurface,
        ) {
            Row(
                Modifier
                    .height(34.dp)
                    .clip(CircleShape)
                    .then(
                        if (filterCount > 0) Modifier.border(1.dp, colors.primary.copy(alpha = 0.35f), CircleShape)
                        else Modifier,
                    )
                    .clickable(role = Role.Button, onClick = onFilter)
                    .padding(start = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    prefs.tr("过滤") + if (filterCount > 0) " $filterCount" else "",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (filterCount > 0) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
                Icon(
                    painterResource(R.drawable.dropdown_arrow),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = LocalContentColor.current,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmartFacetGlassCard(
    summary: SearchClusterSummary,
    selectedTags: Set<String>,
    onToggleTag: (String) -> Unit,
    onClearTags: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = LocalParkPreferences.current
    val colors = MiuixTheme.colorScheme
    CatalogGlassPanel(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        cornerRadius = 16.dp,
        lightweight = true,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    prefs.tr(
                        "智能聚类 · 命中 {groups} 组（已折叠 {dup} 条重复项）",
                        mapOf("groups" to summary.groups.size.toString(), "dup" to summary.duplicateCount.toString()),
                    ),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (selectedTags.isNotEmpty()) {
                    Text(
                        prefs.tr("清除标签") + " ×",
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onClearTags)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                        maxLines = 1,
                    )
                }
            }
            if (summary.facets.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (facet in summary.facets) {
                        val selected = facet.label in selectedTags
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(if (selected) colors.primaryContainer else colors.surfaceContainerHigh)
                                .border(
                                    0.8.dp,
                                    if (selected) colors.primary.copy(alpha = 0.55f) else colors.dividerLine.copy(alpha = 0.4f),
                                    CircleShape,
                                )
                                .clickable(role = Role.Checkbox) { onToggleTag(facet.label) }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        ) {
                            Text(
                                "# ${facet.label}" + if (facet.count > 1) " ${facet.count}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SearchResultCard(
    group: SearchWorkGroup,
    store: ProgressStore,
    prefs: ReaderPreferences,
    source: String,
    images: SourceImages?,
    catalog: List<JSONObject>,
    translated: Boolean,
    favorite: Boolean,
    onFavoriteChanged: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val row = group.primary
    val id = row.optString("id")
    val title = row.optString("title").ifBlank { row.optString("name") }
    val cover = row.optString("cover")
    val authorLine = remember(row, prefs.locale) { rowAuthorLine(row) }
    val codeLabel = remember(row) { rowWorkCodeLabel(row) }
    val qualityLabel = remember(row) { rowQualityLabel(row) }
    CatalogGlassPanel(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        cornerRadius = 16.dp,
        lightweight = true,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .width(124.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceContainerHigh),
            ) {
                if (cover.startsWith("https://")) {
                    OnlinePicture(
                        images = images,
                        url = cover,
                        title = title,
                        prefs = prefs,
                        cover = true,
                        sourceBlurred = row.optBoolean("coverBlurred"),
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CoverPlaceholder("video", title, Modifier.fillMaxSize(), subdued = true)
                }
                val duration = remember(row) { rowDurationLabel(row) }
                if (duration.isNotBlank()) {
                    CoverTagPill(
                        duration,
                        Modifier.align(Alignment.BottomEnd).padding(4.dp),
                    )
                }
                if (id.isNotBlank()) {
                    Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                        WorkFavoriteAction(
                            store = store,
                            prefs = prefs,
                            source = source,
                            id = id,
                            summary = row,
                            favorite = favorite,
                            catalog = catalog,
                            changed = { onFavoriteChanged() },
                            navigate = {},
                        ) { enabled, toggle ->
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.44f))
                                    .clickable(enabled = enabled, role = Role.Button, onClick = toggle),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painterResource(if (favorite) R.drawable.discover_heart_filled else R.drawable.discover_heart),
                                    contentDescription = prefs.tr(if (favorite) "取消收藏" else "收藏"),
                                    modifier = Modifier.size(15.dp),
                                    tint = if (favorite) Color(0xFFFF6B81) else Color.White,
                                )
                            }
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val badgeDark = colors.background.luminance() < 0.5f
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!codeLabel.isNullOrBlank()) SearchBadge(codeLabel, colors.primary.copy(alpha = 0.14f), colors.primary)
                    if (!qualityLabel.isNullOrBlank()) SearchBadge(
                        qualityLabel,
                        Color(if (badgeDark) 0xFF2ED573 else 0xFF1E9E5A).copy(alpha = 0.16f),
                        Color(if (badgeDark) 0xFF69E79E else 0xFF177A45),
                    )
                    if (group.versionCount > 1) SearchBadge(
                        "${group.versionCount} 版本",
                        Color(if (badgeDark) 0xFFB084FF else 0xFF8A55D8).copy(alpha = 0.16f),
                        Color(if (badgeDark) 0xFFCFAFFF else 0xFF6E3FB5),
                    )
                }
                SearchTitleText(
                    original = title,
                    translate = translated,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 18.sp),
                    maxLines = 2,
                )
                if (authorLine.isNotBlank()) {
                    Text(
                        authorLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchBadge(label: String, background: Color, foreground: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchResultDetailSheet(
    show: Boolean,
    group: SearchWorkGroup?,
    prefs: ReaderPreferences,
    images: SourceImages?,
    translated: Boolean,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    onPlay: (JSONObject) -> Unit,
    onOpenDetail: (JSONObject) -> Unit,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val colors = MiuixTheme.colorScheme
    var selectedIndex by remember(group?.key) { mutableIntStateOf(0) }
    PersistentGlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        title = prefs.tr("作品详情"),
        progressiveBlur = true,
        containerColor = CatalogWashTone.plate(dark),
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val activeGroup = group
            if (activeGroup == null) {
                Box(Modifier.fillMaxWidth().height(80.dp)) {}
                return@Column
            }
            val selectedRow = activeGroup.rows.getOrNull(selectedIndex.coerceIn(0, activeGroup.rows.lastIndex)) ?: activeGroup.primary
            val title = selectedRow.optString("title").ifBlank { selectedRow.optString("name") }
            val originalTitle = activeGroup.rows.mapNotNull { it.optText("title") }.firstOrNull { it != title } ?: title
            val translatedTitle = rememberSearchTranslation(title, translated)
            val cover = selectedRow.optString("cover")
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceContainerHigh),
            ) {
                if (cover.startsWith("https://")) {
                    OnlinePicture(images = images, url = cover, title = title, prefs = prefs, cover = true,
                        sourceBlurred = selectedRow.optBoolean("coverBlurred"), modifier = Modifier.fillMaxSize())
                } else {
                    CoverPlaceholder("video", title, Modifier.fillMaxSize(), subdued = true)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                rowWorkCodeLabel(selectedRow)?.let { SearchBadge(it, colors.primary.copy(alpha = 0.14f), colors.primary) }
                rowQualityLabel(selectedRow)?.let {
                    SearchBadge(
                        it,
                        Color(if (dark) 0xFF2ED573 else 0xFF1E9E5A).copy(alpha = 0.16f),
                        Color(if (dark) 0xFF69E79E else 0xFF177A45),
                    )
                }
                rowDurationLabel(selectedRow).takeIf { it.isNotBlank() }?.let {
                    SearchBadge(it, colors.surfaceContainerHigh, colors.onSurfaceVariantSummary)
                }
                if (activeGroup.versionCount > 1) {
                    SearchBadge(
                        "${activeGroup.versionCount} 版本",
                        Color(if (dark) 0xFFB084FF else 0xFF8A55D8).copy(alpha = 0.16f),
                        Color(if (dark) 0xFFCFAFFF else 0xFF6E3FB5),
                    )
                }
            }
            if (translatedTitle != null && translatedTitle != title) {
                Text(prefs.tr("译文"), style = MaterialTheme.typography.labelSmall, color = colors.primary)
                Text(translatedTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(prefs.tr("原文"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariantSummary)
                Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariantSummary)
                if (originalTitle != title) {
                    Text(originalTitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariantSummary)
                }
            } else {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            }
            val description = remember(selectedRow) { rowDescription(selectedRow) }
            if (description.isNotBlank()) {
                val translatedDescription = rememberSearchTranslation(description, translated)
                Text(
                    translatedDescription ?: description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                )
            }
            if (activeGroup.versionCount > 1 || activeGroup.rows.size == 1) {
                Text(prefs.tr("版本"), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariantSummary)
                activeGroup.rows.forEachIndexed { index, row ->
                    val selected = index == selectedIndex
                    val label = listOfNotNull(
                        prefs.tr("版本 {n}", mapOf("n" to (index + 1).toString())),
                        rowQualityLabel(row),
                        rowDurationLabel(row).takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) colors.secondaryContainer else Color.Transparent)
                            .clickable(role = Role.RadioButton) { selectedIndex = index }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioButton(selected = selected, onClick = { selectedIndex = index })
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val rowTitle = row.optString("title")
                            if (rowTitle.isNotBlank() && rowTitle != title) {
                                Text(rowTitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                    enabled = selectedRow.optString("id").isNotBlank(),
                    onClick = { onPlay(selectedRow) },
                ) {
                    Icon(painterResource(R.drawable.play_action), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(prefs.tr("播放"), maxLines = 1)
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                    enabled = selectedRow.optString("id").isNotBlank(),
                    onClick = { onOpenDetail(selectedRow) },
                ) {
                    Text(prefs.tr("查看详情"), maxLines = 1)
                }
            }
        }
    }
}
