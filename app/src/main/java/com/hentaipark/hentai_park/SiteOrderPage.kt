package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.holyvideo.app.leepark.LocalParkBackgroundBackdrop
import com.holyvideo.app.leepark.miuix3.*
import com.holyvideo.app.ui.compose.CatalogGlassPanel
import com.holyvideo.app.ui.compose.CatalogWashTone
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.LocalCatalogPageBackdrop
import com.holyvideo.app.ui.compose.rememberAnimatorScale
import com.holyvideo.app.ui.compose.rememberCatalogBackdrop
import com.holyvideo.app.ui.compose.liquid.rememberCombinedBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior as MiuixScrollBehaviorState
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassScrollableTabRow
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private val siteBadgeColors = listOf(
    Color(0xFF4C7DFF) to Color(0xFFE8F0FF),
    Color(0xFF1E9E72) to Color(0xFFE2F5EC),
    Color(0xFFB56A1F) to Color(0xFFFBEFDF),
    Color(0xFF8A55D8) to Color(0xFFF1E8FC),
    Color(0xFFCC4B63) to Color(0xFFFCE7EC),
    Color(0xFF218B9E) to Color(0xFFE3F4F7),
    Color(0xFF6A7488) to Color(0xFFEDF0F5),
    Color(0xFFB88714) to Color(0xFFFBF3DB),
)

private val easeOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)

@Composable
private fun SiteBadge(name: String, key: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val (accent, light) = siteBadgeColors[siteBadgePaletteIndex(key, siteBadgeColors.size)]
    val background = if (dark) accent.copy(alpha = 0.28f) else light
    val foreground = if (dark) Color.White.copy(alpha = 0.92f) else accent
    Box(
        modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(background),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            siteBadgeInitials(name, key),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun LatencyCapsule(
    result: SiteDisplayOrder.Result?,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val tier = probeLatencyTier(result)
    val (background, foreground) = when (tier) {
        ProbeLatencyTier.Fast -> Color(0xFF1E9E5A).copy(alpha = 0.16f) to Color(0xFF177A45)
        ProbeLatencyTier.Medium -> Color(0xFFD08A00).copy(alpha = 0.18f) to Color(0xFF9A6200)
        ProbeLatencyTier.Slow -> colors.error.copy(alpha = 0.14f) to colors.error
        ProbeLatencyTier.Unknown -> colors.surfaceContainerHigh to colors.onSurfaceVariantSummary
    }
    Box(
        modifier.clip(CircleShape).background(background).padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            probeLatencyLabel(result),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun SiteBentoSurface(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val backdrop = LocalCatalogPageBackdrop.current
    val shape = RoundedCornerShape(16.dp)
    val cardColor = if (enabled) GroupedSurface.card(MiuixTheme.colorScheme) else colors.surfaceContainer
    val surface = modifier
        .clip(shape)
        .then(
            if (backdrop != null && top.yukonga.miuix.kmp.material.isRuntimeShaderSupported()) {
                Modifier.parkGlassBand(16.dp, cardColor)
            } else {
                Modifier.background(if (enabled) cardColor else cardColor.copy(alpha = 0.78f))
            },
        )
        .border(
            BorderStroke(
                1.dp,
                if (enabled) colors.primary.copy(alpha = 0.30f)
                else colors.dividerLine.copy(alpha = if (dark) 0.42f else 0.7f),
            ),
            shape,
        )
    Box(surface, content = content)
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun SiteOrderPage(prefs: ReaderPreferences, review: (List<uniffi.park_ffi.PluginChange>) -> Unit, leave: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val motionOn = rememberAnimatorScale() > 0f
    val grid = rememberLazyGridState()
    val scrollBehavior = MiuixScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val pageBackdrop = LocalParkBackgroundBackdrop.current ?: LocalCatalogPageBackdrop.current
    val gridBackdrop = rememberCatalogBackdrop()
    val headerBackdrop: Backdrop? = when {
        pageBackdrop != null && gridBackdrop != null -> rememberCombinedBackdrop(pageBackdrop, gridBackdrop)
        gridBackdrop != null -> gridBackdrop
        else -> pageBackdrop
    }
    var headerHeightPx by remember { mutableIntStateOf(0) }
    var sites by remember { mutableStateOf(emptyList<JSONObject>()) }
    var loading by remember { mutableStateOf(true) }
    var bundled by remember { mutableStateOf(emptyMap<String, JSONObject>()) }
    val descriptions = remember { mutableStateMapOf<Pair<String, String>, JSONObject>() }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var optionsSite by rememberSaveable { mutableStateOf<String?>(null) }
    var categories by rememberSaveable { mutableStateOf(false) }
    var detailSite by remember { mutableStateOf<JSONObject?>(null) }
    var detailShow by remember { mutableStateOf(false) }
    var detailMeasuring by remember { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<Job?>(null) }
    var checking by remember { mutableStateOf(false) }
    var updateNotice by remember { mutableStateOf<String?>(null) }
    var sweepTrigger by remember { mutableIntStateOf(0) }
    var sweeping by remember { mutableStateOf(false) }
    var pulseToken by remember { mutableIntStateOf(0) }
    var confirmReset by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var batchBusy by remember { mutableStateOf(false) }
    var batchFailures by remember { mutableStateOf(emptyList<String>()) }
    var batchMoreOpen by remember { mutableStateOf(false) }
    val cardBounds = remember { mutableStateMapOf<String, Rect>() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragPointer by remember { mutableStateOf(Offset.Zero) }
    var dragGrab by remember { mutableStateOf(Offset.Zero) }
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }
    val gridNavBottom = WindowInsets.navigationBars.getBottom(LocalDensity.current)

    val baseDomains = remember(prefs.domainOrder) { uniffi.park_ffi.discoveryDomains(prefs.domainOrder, "all", "all") }
    val order = prefs.displayOrder

    fun identity(site: JSONObject) = site.getString("key") to
        site.optString("sha256").ifEmpty { site.optString("installGeneration", site.optString("version")) }
    fun info(site: JSONObject) = descriptions[identity(site)] ?: bundled[site.getString("key")]
    val extraCategories = sites.mapNotNull { info(it)?.optText("category") }
    val domains = remember(baseDomains, extraCategories) { siteDomainTabs(baseDomains, extraCategories) }
    val baseVisible = if (category == null) sites else sites.filter { (info(it)?.optString("category") ?: siteCategoryFallback(it)) == category }
    val probeSnapshot = order.results
    val orderedSites = remember(baseVisible, probeSnapshot, prefs.displayOrder, revision) { prefs.displayOrder.apply(baseVisible) }
    val displaySites = dragOrder?.let { keys ->
        keys.mapNotNull { key -> orderedSites.firstOrNull { it.getString("key") == key } }
    } ?: orderedSites
    val orderedNow by rememberUpdatedState(orderedSites)

    fun notify(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short) }
    }

    LaunchedEffect(revision) {
        loading = true
        try {
            sites = JSONObject(sourceCall(context) { s, r -> s.pluginRegistry(r) })
                .getJSONArray("sources").objects().sortedBy { it.optLong("order") }
            if (bundled.isEmpty()) bundled = withContext(Dispatchers.IO) {
                context.assets.open("sources/index.json").bufferedReader().use { JSONObject(it.readText()) }
                    .getJSONArray("sources").objects().associateBy { it.getString("key") }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    LaunchedEffect(sites, category) {
        if (dragOrder != null && dragKey == null) dragOrder = null
    }
    LaunchedEffect(sites, category, revision) {
        if (category == null) return@LaunchedEffect
        // 筛选前也要读取屏外第三方站点的分类。
        for (site in sites) {
            val key = identity(site)
            if (key in descriptions) continue
            try {
                descriptions[key] = JSONObject(sourceCall(context) { service, request ->
                    service.pluginDescription(key.first, request)
                })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* 无法加载的站点保留在全部列表中。 */ }
        }
    }

    fun closePage(): Boolean {
        return when {
            batchMoreOpen -> { batchMoreOpen = false; true }
            settingsOpen -> { settingsOpen = false; true }
            managing -> if (!batchBusy) { managing = false; picked = emptyList(); batchFailures = emptyList(); true } else true
            detailShow -> { detailShow = false; true }
            else -> false
        }
    }
    BackHandler {
        if (!closePage()) leave()
    }

    fun write(onFinally: () -> Unit = {}, action: suspend () -> Unit) {
        if (saving || probe != null) return
        saving = true
        scope.launch {
            try {
                action()
                order.clear()
                revision++
                failed = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                failed = true
                notify(prefs.tr("保存失败，请重试"))
            } finally {
                saving = false
                onFinally()
            }
        }
    }

    fun move(id: String, destination: String, after: Boolean? = null) {
        val before = orderedNow.indexOfFirst { it.getString("key") == id }
        val afterIndex = orderedNow.indexOfFirst { it.getString("key") == destination }
        if (before == afterIndex || before < 0 || afterIndex < 0) return
        write { sourceCall(context) { s, r -> s.movePlugin(id, destination, after ?: (afterIndex > before), r) } }
    }

    val canEdit = !saving && probe == null && !batchBusy && !checking && !loading

    fun checkNow() {
        if (checking) return
        checking = true
        updateNotice = null
        scope.launch {
            try {
                val (changes, notice) = checkInstalledPlugins(context, prefs)
                updateNotice = notice
                if (changes.isNotEmpty()) {
                    val result = snackbarHostState.showSnackbar(
                        message = prefs.tr("发现 {count} 个插件更新", mapOf("count" to changes.size.toString())),
                        actionLabel = prefs.tr("查看"),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) review(changes)
                } else {
                    notify(notice?.let(prefs::tr) ?: prefs.tr("站点已是最新版本"))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notify(prefs.tr("部分站点更新失败")) }
            finally { checking = false }
        }
    }

    fun startProbe() {
        if (probe != null || sites.isEmpty()) return
        failed = false
        sweeping = true
        sweepTrigger++
        probe = scope.launch {
            try {
                order.measure(context, prefs.probeConcurrency)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally {
                probe = null
                pulseToken++
            }
        }
    }

    fun batchApply(action: String, categoryChoice: String? = null, keys: List<String> = picked) {
        if (batchBusy || keys.isEmpty()) return
        batchBusy = true
        batchFailures = emptyList()
        scope.launch {
            val failedKeys = mutableListOf<String>()
            try {
                if (action == "remove") {
                    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                    for (site in orderedSites.filter { it.getString("key") in keys && it.optString("origin", "builtin") !in listOf("builtin", "official") }) {
                        try {
                            sourceCall(context) { service, request ->
                                service.previewInstalledPlugin(site.toString(), "uninstall", null, version, request).use {
                                    service.applyPluginChange(context, it, request)
                                }
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failedKeys.add(site.getString("key")) }
                    }
                } else {
                    sourceCall(context) { service, request ->
                        service.editPlugins(keys, action, categoryChoice, request)
                        keys.forEach { HomeSnapshots.invalidate(context, it) }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failedKeys.addAll(keys) }
            finally {
                prefs.displayOrder.clear()
                batchBusy = false
                if (failedKeys.isNotEmpty()) {
                    batchFailures = failedKeys
                    picked = failedKeys
                    notify(prefs.tr("保存失败，请重试") + " · " + failedKeys.joinToString())
                } else {
                    picked = emptyList()
                    if (action == "remove") managing = false
                    descriptions.clear()
                    revision++
                    if (action == "enable" || action == "disable") {
                        notify(prefs.tr(if (action == "enable") "已批量启用" else "已批量停用"))
                    }
                }
            }
        }
    }

    fun singleMeasure(site: JSONObject) {
        if (detailMeasuring) return
        detailMeasuring = true
        scope.launch {
            try { order.measureSite(context, site) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { notify(prefs.tr("测速失败，请稍后重试")) }
            finally { detailMeasuring = false }
        }
    }

    fun uninstallSite(site: JSONObject) {
        val id = site.getString("key")
        if (saving || probe != null) return
        saving = true
        scope.launch {
            try {
                val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                sourceCall(context) { service, request ->
                    service.previewInstalledPlugin(site.toString(), "uninstall", null, version, request).use {
                        service.applyPluginChange(context, it, request)
                    }
                }
                detailShow = false
                descriptions.clear()
                prefs.displayOrder.clear()
                revision++
                notify(prefs.tr("已卸载"))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notify(prefs.tr("保存失败，请重试")) }
            finally { saving = false }
        }
    }

    fun pinSite(site: JSONObject) {
        val id = site.getString("key")
        write(onFinally = { detailShow = false; notify(prefs.tr("已置顶")) }) {
            sourceCall(context) { service, request ->
                service.editPlugins(listOf(id), "first", null, request)
                HomeSnapshots.invalidate(context, id)
            }
        }
    }

    fun openDetail(site: JSONObject) {
        detailSite = site
        detailShow = true
    }

    val selectedOptions = optionsSite
    if (selectedOptions != null) {
        val site = sites.firstOrNull { it.getString("key") == selectedOptions }
        key(selectedOptions) {
            SourceOptions(selectedOptions, prefs, disabled = site?.optBoolean("enabled", true) == false) {
                optionsSite = null
                descriptions.clear()
                revision++
            }
        }
        return
    }
    if (categories) {
        DomainOrderPage(prefs) { categories = false }
        return
    }

    val headerHeightDp = with(LocalDensity.current) { headerHeightPx.toDp() }
    val scrolled by remember {
        derivedStateOf { grid.canScrollBackward || scrollBehavior.state.overscrollOffset < -1f }
    }
    val tabs = listOf(prefs.tr("全部")) + domains.map { prefs.tr(domainNames[it] ?: it) }
    val selectedIndex = category?.let { domains.indexOf(it) + 1 }?.takeIf { it > 0 } ?: 0
    val enabledCount = displaySites.count { it.optBoolean("enabled", true) }
    val windowWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (gridBackdrop != null) Modifier.layerBackdrop(gridBackdrop) else Modifier),
        ) {
            LazyVerticalGrid(
                columns = if (windowWidthDp < 600f) GridCells.Fixed(2) else GridCells.Adaptive(minSize = 168.dp),
                state = grid,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical(onOffsetChanged = { offset -> scrollBehavior.state.overscrollOffset = offset })
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = headerHeightDp + 10.dp,
                    bottom = (if (managing) 108.dp else 28.dp) + with(LocalDensity.current) { gridNavBottom.toDp() },
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                overscrollEffect = null,
            ) {
                item(key = "site-status", span = { GridItemSpan(maxLineSpan) }) {
                    SiteStatusStrip(
                        enabled = enabledCount,
                        total = displaySites.size,
                        probing = probe != null,
                        checking = checking,
                        canEdit = canEdit,
                        onProbe = ::startProbe,
                        onCancelProbe = { probe?.cancel() },
                        onCheck = ::checkNow,
                        onSettings = { settingsOpen = true },
                    )
                }
                if (order.results.isNotEmpty()) {
                    item(key = "probe-order-notice", span = { GridItemSpan(maxLineSpan) }) {
                        SiteProbeOrderNotice(motionOn = motionOn) { order.clear() }
                    }
                }
                if (batchFailures.isNotEmpty()) {
                    item(key = "batch-failures", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            prefs.tr("保存失败，请重试") + " · " + batchFailures.joinToString(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                updateNotice?.let { notice ->
                    item(key = "update-notice", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            prefs.tr(notice),
                            color = colors.onSurfaceVariantSummary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        )
                    }
                }
                if (loading && sites.isEmpty()) {
                    item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                        }
                    }
                } else if (failed && sites.isEmpty()) {
                    item(key = "failed", span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(prefs.tr("站点加载失败，请重试"), color = colors.onSurfaceVariantSummary)
                            TextButton(onClick = { failed = false; revision++ }) { Text(prefs.tr("重试")) }
                        }
                    }
                } else if (displaySites.isEmpty() && !loading) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            prefs.tr("暂无内容"),
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            color = colors.onSurfaceVariantSummary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
                gridItemsIndexed(displaySites, key = { _, site -> site.getString("key") }, contentType = { _, _ -> "site" }) { index, site ->
                    val id = site.getString("key")
                    val siteIdentity = identity(site)
                    LaunchedEffect(siteIdentity, revision) {
                        if (siteIdentity !in descriptions) {
                            try {
                                descriptions[siteIdentity] = JSONObject(sourceCall(context) { service, request ->
                                    service.pluginDescription(id, request)
                                })
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { /* 损坏的站点仍可按登记的标识管理。 */ }
                        }
                    }
                    val info = info(site)
                    val enabled = site.optBoolean("enabled", true)
                    val name = info?.optString("name")?.takeIf { it.isNotBlank() } ?: id
                    val version = site.optText("version")?.let { "v$it" }
                    val originLabel = prefs.tr(siteOriginLabel(site))
                    val meta = listOfNotNull(version, originLabel).joinToString(" · ")
                    val categoryKey = info?.optText("category") ?: siteCategoryFallback(site)
                    val categoryLabel = categoryKey?.let { domainNames[it] ?: it }?.let(prefs::tr)
                    val description = info?.optText("description").orEmpty()
                    val checked = id in picked
                    val dragging = dragKey == id
                    val result = probeSnapshot[id]
                    val placement = if (motionOn) spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.8f, stiffness = 380f)
                        else tween<androidx.compose.ui.unit.IntOffset>(0)
                    val cardModifier = Modifier
                        .fillMaxWidth()
                        .then(if (dragging) Modifier else Modifier.animateItem(placementSpec = placement))
                        .then(if (dragging) Modifier.zIndex(2f).shadow(12.dp, RoundedCornerShape(16.dp)) else Modifier)
                        .graphicsLayer {
                            if (dragging) {
                                val slot = cardBounds[id]
                                val target = dragPointer - dragGrab
                                translationX = if (slot != null) target.x - slot.left else 0f
                                translationY = if (slot != null) target.y - slot.top else 0f
                            } else {
                                translationX = 0f
                                translationY = 0f
                            }
                        }
                        .onGloballyPositioned { coords -> cardBounds[id] = coords.boundsInRoot() }
                        .then(
                            if (managing) {
                                Modifier.toggleable(checked, !batchBusy, Role.Checkbox) {
                                    picked = if (it) picked + id else picked - id
                                }
                            } else {
                                Modifier
                                    .combinedClickable(
                                        enabled = canEdit,
                                        onClick = { openDetail(site) },
                                        onLongClick = null,
                                    )
                                    .pointerInput(id, canEdit, managing) {
                                        if (canEdit && !managing) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { local ->
                                                    val bounds = cardBounds[id]
                                                    if (bounds != null && orderedNow.size > 1) {
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        dragKey = id
                                                        dragOrder = orderedNow.map { it.getString("key") }
                                                        dragGrab = local
                                                        dragPointer = bounds.topLeft + local
                                                    }
                                                },
                                                onDrag = { change, amount ->
                                                    if (dragKey == null) return@detectDragGesturesAfterLongPress
                                                    change.consume()
                                                    val pointer = dragPointer + amount
                                                    dragPointer = pointer
                                                    val keys = dragOrder ?: return@detectDragGesturesAfterLongPress
                                                    val currentIndex = keys.indexOf(id)
                                                    var targetIndex = currentIndex
                                                    var bestDistance = Float.MAX_VALUE
                                                    keys.forEachIndexed { itemIndex, itemKey ->
                                                        val rect = cardBounds[itemKey] ?: return@forEachIndexed
                                                        val distance = if (rect.contains(pointer)) 0f else {
                                                            val dx = pointer.x - rect.center.x
                                                            val dy = pointer.y - rect.center.y
                                                            dx * dx + dy * dy
                                                        }
                                                        if (distance < bestDistance) {
                                                            bestDistance = distance
                                                            targetIndex = itemIndex
                                                        }
                                                    }
                                                    if (targetIndex != currentIndex && targetIndex in keys.indices) {
                                                        dragOrder = moveItem(keys, currentIndex, targetIndex)
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                },
                                                onDragEnd = {
                                                    val dragged = dragKey
                                                    val finalKeys = dragOrder
                                                    val destination = if (dragged != null && finalKeys != null) {
                                                        val from = orderedNow.indexOfFirst { it.getString("key") == dragged }
                                                        val to = finalKeys.indexOf(dragged)
                                                        if (from >= 0 && to >= 0 && to != from) {
                                                            dragMoveRequest(orderedNow.map { it.getString("key") }, dragged, to)
                                                        } else null
                                                    } else null
                                                    dragKey = null
                                                    dragPointer = Offset.Zero
                                                    dragGrab = Offset.Zero
                                                    if (dragged != null && destination != null) {
                                                        write(onFinally = { dragOrder = null }) {
                                                            sourceCall(context) { service, request ->
                                                                service.movePlugin(dragged, destination.destination, destination.after, request)
                                                            }
                                                        }
                                                    } else {
                                                        dragOrder = null
                                                    }
                                                },
                                                onDragCancel = {
                                                    dragKey = null
                                                    dragPointer = Offset.Zero
                                                    dragGrab = Offset.Zero
                                                    dragOrder = null
                                                },
                                            )
                                        }
                                    }
                                    .semantics {
                                        customActions = buildList {
                                            if (canEdit && index > 0) add(CustomAccessibilityAction(prefs.tr("上移")) {
                                                move(id, displaySites[index - 1].getString("key"), false)
                                                true
                                            })
                                            if (canEdit && index + 1 < displaySites.size) add(CustomAccessibilityAction(prefs.tr("下移")) {
                                                move(id, displaySites[index + 1].getString("key"), true)
                                                true
                                            })
                                        }
                                    }
                            },
                        )
                    key(id) {
                        SiteBentoCard(
                            site = site,
                            name = name,
                            meta = meta,
                            categoryLabel = categoryLabel,
                            description = description,
                            enabled = enabled,
                            managing = managing,
                            checked = checked,
                            batchBusy = batchBusy,
                            dragging = dragging,
                            motionOn = motionOn,
                            cardModifier = cardModifier,
                            result = result,
                            pulseIndex = index,
                            pulseToken = pulseToken,
                            canEdit = canEdit,
                            onToggle = { value ->
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                write {
                                    sourceCall(context) { service, request ->
                                        service.setPluginEnabled(id, value, request)
                                        HomeSnapshots.invalidate(context, id)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        // 折叠玻璃顶栏 + 域筛选
        GlassTopAppBar(
            title = prefs.tr("站点管理"),
            isContentScrolled = scrolled,
            scrollBehavior = scrollBehavior,
            expandable = false,
            progressiveBlur = headerBackdrop != null,
            backdrop = headerBackdrop,
            bandOverhang = 10.dp,
            style = GlassDefaults.style(dark),
            defaultWindowInsetsPadding = false,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { headerHeightPx = it.height },
            navigationIcon = {
                GlassIconButton(onClick = leave) {
                    Icon(
                        painterResource(R.drawable.back_action),
                        contentDescription = prefs.tr("返回"),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurface,
                    )
                }
            },
            actions = {
                GlassIconButton(
                    onClick = {
                        if (batchBusy) return@GlassIconButton
                        if (managing) {
                            managing = false
                            picked = emptyList()
                            batchFailures = emptyList()
                        } else {
                            managing = true
                        }
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painterResource(R.drawable.select_action),
                            contentDescription = prefs.tr(if (managing) "完成" else "批量操作"),
                            modifier = Modifier.size(24.dp),
                            tint = if (managing) colors.primary else colors.onSurface,
                        )
                        if (managing) {
                            Box(Modifier.matchParentSize().clip(CircleShape).background(colors.primary.copy(alpha = 0.14f)))
                        }
                    }
                }
                GlassIconButton(onClick = { if (canEdit && !managing) adding = true }) {
                    Icon(
                        painterResource(R.drawable.add_action),
                        contentDescription = prefs.tr("添加站点"),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurface,
                    )
                }
            },
            bottomContent = {
                GlassScrollableTabRow(
                    tabs = tabs,
                    selectedIndex = selectedIndex,
                    onSelect = { index ->
                        val next = if (index == 0) null else domains.getOrNull(index - 1)
                        if (next != category && !batchBusy) {
                            picked = emptyList()
                            batchFailures = emptyList()
                            category = next
                            scope.launch { grid.scrollToItem(0) }
                        }
                    },
                    backdrop = headerBackdrop,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    surfaceAlpha = 1f,
                )
            },
        )

        RadarSpeedSweepOverlay(
            trigger = sweepTrigger,
            modifier = Modifier.fillMaxSize().padding(top = headerHeightDp),
            onFinished = { sweeping = false },
        )

        if (managing) {
            SiteBatchDock(
                modifier = Modifier.align(Alignment.BottomCenter),
                allPicked = displaySites.isNotEmpty() && displaySites.all { it.getString("key") in picked },
                pickedCount = picked.size,
                total = displaySites.size,
                batchBusy = batchBusy,
                motionOn = motionOn,
                backdrop = headerBackdrop,
                onSelectAll = {
                    val keys = displaySites.map { it.getString("key") }
                    val all = keys.isNotEmpty() && keys.all { it in picked }
                    picked = if (all) picked - keys.toSet() else (picked + keys).distinct()
                },
                onEnable = { batchApply("enable") },
                onDisable = { batchApply("disable") },
                onMore = { batchMoreOpen = true },
                onDone = {
                    if (!batchBusy) {
                        managing = false
                        picked = emptyList()
                        batchFailures = emptyList()
                    }
                },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (managing) 84.dp else 8.dp),
        )
    }

    // 常驻组合弹层：全部通过 show 显隐，保证退场动画完整。
    SiteDetailBottomSheet(
        show = detailShow,
        site = detailSite,
        info = detailSite?.let { info(it) },
        prefs = prefs,
        result = detailSite?.let { probeSnapshot[it.getString("key")] },
        measuring = detailMeasuring,
        canEdit = canEdit && !batchBusy,
        onDismissRequest = { detailShow = false },
        onDismissFinished = { if (!detailShow) detailSite = null },
        onMeasure = { detailSite?.let(::singleMeasure) },
        onOpenSettings = { detailShow = false; detailSite?.getString("key")?.let { optionsSite = it } },
        onPin = { detailSite?.let(::pinSite) },
        onUninstall = { detailSite?.let(::uninstallSite) },
    )
    SiteGlobalSettingsSheet(
        show = settingsOpen,
        prefs = prefs,
        checking = checking,
        canEdit = canEdit,
        hasProbeResults = order.results.isNotEmpty(),
        onDismissRequest = { settingsOpen = false },
        onCheckNow = { checkNow() },
        onClearProbe = { order.clear() },
        onOpenCategories = { settingsOpen = false; categories = true },
        onResetOrder = { settingsOpen = false; confirmReset = true },
    )
    SiteBatchMoreSheet(
        show = batchMoreOpen,
        prefs = prefs,
        batchBusy = batchBusy,
        hasPicked = picked.isNotEmpty(),
        onDismissRequest = { if (!batchBusy) batchMoreOpen = false },
        onAction = { action, categoryChoice ->
            batchMoreOpen = false
            batchApply(action, categoryChoice)
        },
    )
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(prefs.tr("恢复站点默认顺序")) },
        text = { Text(prefs.tr("将替换当前手动排列的站点顺序，是否继续？")) },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(prefs.tr("取消")) } },
        confirmButton = {
            TextButton(onClick = {
                confirmReset = false
                write {
                    sourceCall(context) { s, r ->
                        val index = context.assets.open("sources/index.json").bufferedReader().use { JSONObject(it.readText()) }
                        s.resetPluginOrder(index.getJSONArray("sources").objects().map { it.getString("key") }, r)
                    }
                }
            }) { Text(prefs.tr("恢复站点默认顺序")) }
        },
    )
    SiteInstallFlow(prefs, adding, { adding = false }) { changes, notice ->
        adding = false
        descriptions.clear()
        revision++
        updateNotice = notice
        if (changes.isNotEmpty()) review(changes)
    }
}

private fun siteCategoryFallback(site: JSONObject): String? =
    site.optString("category").takeIf { it.isNotBlank() }

@Composable
private fun SiteStatusStrip(
    enabled: Int,
    total: Int,
    probing: Boolean,
    checking: Boolean,
    canEdit: Boolean,
    onProbe: () -> Unit,
    onCancelProbe: () -> Unit,
    onCheck: () -> Unit,
    onSettings: () -> Unit,
) {
    val prefs = LocalParkPreferences.current
    val colors = MiuixTheme.colorScheme
    val motionOn = rememberAnimatorScale() > 0f
    val infinite = rememberInfiniteTransition(label = "siteUpdateSpin")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing)),
        label = "siteUpdateSpinAngle",
    )
    CatalogGlassPanel(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                prefs.tr("已启用 {enabled} / {total} 站", mapOf("enabled" to enabled.toString(), "total" to total.toString())),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SiteStripTool(
                label = prefs.tr(if (probing) "取消测速" else "一键测速"),
                icon = R.drawable.settings_network,
                enabled = !checking && (if (probing) true else canEdit && total > 0),
                onClick = if (probing) onCancelProbe else onProbe,
            )
            SiteStripTool(
                label = prefs.tr("检查更新"),
                icon = R.drawable.refresh_action,
                enabled = canEdit && !checking,
                rotation = if (checking && motionOn) spin else 0f,
                onClick = onCheck,
            )
            SiteStripTool(
                label = prefs.tr("站点设置"),
                icon = R.drawable.tune,
                enabled = true,
                onClick = onSettings,
            )
        }
    }
}

@Composable
private fun SiteStripTool(
    label: String,
    icon: Int,
    enabled: Boolean,
    rotation: Float = 0f,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = colors.primary.copy(alpha = if (enabled) 0.12f else 0.05f),
        contentColor = if (enabled) colors.primary else colors.onSurfaceVariantSummary.copy(alpha = 0.5f),
    ) {
        Row(
            Modifier
                .heightIn(min = 32.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = rotation },
                tint = LocalContentColor.current,
            )
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SiteProbeOrderNotice(motionOn: Boolean, onRestore: () -> Unit) {
    val prefs = LocalParkPreferences.current
    val colors = MiuixTheme.colorScheme
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(if (motionOn) 180 else 0)) + expandVertically(tween(if (motionOn) 220 else 0)),
        exit = fadeOut(tween(if (motionOn) 160 else 0)) + shrinkVertically(tween(if (motionOn) 180 else 0)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.primaryContainer.copy(alpha = 0.75f))
                .clickable(role = Role.Button, onClick = onRestore)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                prefs.tr("当前按测速延迟临时排列 · 恢复原序"),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SiteBentoCard(
    site: JSONObject,
    name: String,
    meta: String,
    categoryLabel: String?,
    description: String,
    enabled: Boolean,
    managing: Boolean,
    checked: Boolean,
    batchBusy: Boolean,
    dragging: Boolean,
    motionOn: Boolean,
    cardModifier: Modifier,
    result: SiteDisplayOrder.Result?,
    pulseIndex: Int,
    pulseToken: Int,
    canEdit: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val cardMotion = if (motionOn) spring<Float>(dampingRatio = 0.72f, stiffness = 420f) else tween(0)
    val scale by animateFloatAsState(if (enabled) 1f else 0.97f, cardMotion, label = "siteCardScale")
    val alpha by animateFloatAsState(if (enabled) 1f else 0.58f, cardMotion, label = "siteCardAlpha")
    val capsuleScale = remember { Animatable(1f) }
    LaunchedEffect(result, pulseToken, motionOn) {
        if (result != null && result.group == 0 && motionOn) {
            capsuleScale.snapTo(0.5f)
            delay(pulseIndex.coerceAtLeast(0) * 35L)
            capsuleScale.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 420f))
        } else {
            capsuleScale.snapTo(1f)
        }
    }
    val morphSpec = if (motionOn) tween<Float>(240, easing = easeOutCubic) else tween(0)
    val finalScale = if (dragging) 1.04f else scale
    SiteBentoSurface(
        enabled = enabled || dragging,
        modifier = cardModifier
            .graphicsLayer {
                scaleX = finalScale
                scaleY = finalScale
                this.alpha = if (dragging) 1f else alpha
            },
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                SiteBadge(name, site.getString("key"))
                Spacer(Modifier.weight(1f))
                AnimatedContent(
                    targetState = managing,
                    transitionSpec = {
                        (fadeIn(morphSpec) + scaleIn(morphSpec, initialScale = 0.72f)) togetherWith
                            (fadeOut(morphSpec) + scaleOut(morphSpec, targetScale = 0.72f))
                    },
                    label = "siteSwitchToRing",
                ) { batch ->
                    if (batch) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(if (checked) colors.primary.copy(alpha = 0.16f) else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(20.dp)
                                    .border(2.dp, if (checked) colors.primary else colors.onSurfaceVariantSummary, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (checked) Box(Modifier.size(10.dp).clip(CircleShape).background(colors.primary))
                            }
                        }
                    } else {
                        Switch(
                            checked = enabled,
                            onCheckedChange = if (canEdit && !batchBusy) onToggle else null,
                            enabled = canEdit && !batchBusy,
                        )
                    }
                }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!categoryLabel.isNullOrBlank()) {
                    Box(
                        Modifier
                            .weight(1f, fill = false)
                            .clip(CircleShape)
                            .background(colors.surfaceContainerHigh)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            categoryLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                LatencyCapsule(result, Modifier.graphicsLayer { scaleX = capsuleScale.value; scaleY = capsuleScale.value })
            }
        }
    }
}

@Composable
private fun SiteBatchDock(
    modifier: Modifier,
    allPicked: Boolean,
    pickedCount: Int,
    total: Int,
    batchBusy: Boolean,
    motionOn: Boolean,
    backdrop: Backdrop?,
    onSelectAll: () -> Unit,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onMore: () -> Unit,
    onDone: () -> Unit,
) {
    val prefs = LocalParkPreferences.current
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val enterSpec = if (motionOn) spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.75f, stiffness = 420f) else tween(0)
    AnimatedVisibility(
        visible = shown,
        enter = slideInVertically(enterSpec) { it / 2 } + fadeIn(tween(if (motionOn) 220 else 0, easing = easeOutCubic)),
        exit = slideOutVertically(tween(if (motionOn) 180 else 0)) { it / 2 } + fadeOut(tween(if (motionOn) 180 else 0)),
        modifier = modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .then(
                    if (backdrop != null && top.yukonga.miuix.kmp.material.isRuntimeShaderSupported()) {
                        Modifier.parkGlassBand(28.dp, GroupedSurface.card(MiuixTheme.colorScheme))
                    } else {
                        Modifier.background(GroupedSurface.card(MiuixTheme.colorScheme))
                    },
                )
                .border(0.8.dp, colors.dividerLine.copy(alpha = 0.7f), RoundedCornerShape(28.dp))
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DockAction(
                    label = prefs.tr(if (allPicked) "取消全选" else "全选") + " ($pickedCount)",
                    enabled = !batchBusy && total > 0,
                    onClick = onSelectAll,
                    modifier = Modifier.weight(1f),
                )
                DockAction(
                    label = prefs.tr("批量启用"),
                    enabled = !batchBusy && pickedCount > 0,
                    onClick = onEnable,
                    modifier = Modifier.weight(1f),
                )
                DockAction(
                    label = prefs.tr("批量停用"),
                    enabled = !batchBusy && pickedCount > 0,
                    onClick = onDisable,
                    modifier = Modifier.weight(1f),
                )
                DockAction(
                    label = prefs.tr("更多"),
                    enabled = !batchBusy && pickedCount > 0,
                    onClick = onMore,
                    modifier = Modifier.weight(0.8f),
                )
                Surface(
                    shape = CircleShape,
                    color = colors.primary,
                    contentColor = colors.onPrimary,
                ) {
                    Box(
                        Modifier
                            .heightIn(min = 40.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !batchBusy, role = Role.Button, onClick = onDone)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(prefs.tr("完成"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun DockAction(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (enabled) colors.primary else colors.onSurfaceVariantSummary.copy(alpha = 0.45f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RadarSpeedSweepOverlay(
    trigger: Int,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit,
) {
    if (trigger <= 0) return
    val motionOn = rememberAnimatorScale() > 0f
    val progress = remember(trigger) { Animatable(if (motionOn) 0f else 1f) }
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(trigger, motionOn) {
        if (motionOn) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(900, easing = EaseInOut))
        } else {
            progress.snapTo(1f)
        }
        finished()
    }
    if (!motionOn) return
    Canvas(modifier.clipToBounds()) {
        val y = size.height * progress.value
        val band = size.height * 0.16f
        val top = (y - band).coerceIn(0f, maxOf(0f, size.height - band * 2))
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0xFF5B8CFF).copy(alpha = 0.26f),
                    Color(0xFF9B6BFF).copy(alpha = 0.32f),
                    Color.Transparent,
                ),
                startY = top,
                endY = top + band * 2,
            ),
            topLeft = Offset(0f, top),
            size = Size(size.width, band * 2),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SiteDetailBottomSheet(
    show: Boolean,
    site: JSONObject?,
    info: JSONObject?,
    prefs: ReaderPreferences,
    result: SiteDisplayOrder.Result?,
    measuring: Boolean,
    canEdit: Boolean,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    onMeasure: () -> Unit,
    onOpenSettings: () -> Unit,
    onPin: () -> Unit,
    onUninstall: () -> Unit,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val colors = MiuixTheme.colorScheme
    PersistentGlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        title = site?.let { info?.optString("name")?.takeIf { n -> n.isNotBlank() } ?: it.getString("key") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (site == null) {
                Box(Modifier.fillMaxWidth().height(80.dp)) {}
                return@Column
            }
            val id = site.getString("key")
            val name = info?.optString("name")?.takeIf { it.isNotBlank() } ?: id
            val description = info?.optText("description")?.takeIf { it.isNotBlank() } ?: prefs.tr("暂无简介")
            val category = info?.optText("category")?.let { domainNames[it] ?: it }?.let(prefs::tr)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SiteBadge(name, id, Modifier.size(42.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            site.optText("version")?.let { "v$it" },
                            prefs.tr(siteOriginLabel(site)),
                            category,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(prefs.tr("延迟状态"), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariantSummary)
                LatencyCapsule(result)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = canEdit && !measuring, onClick = onMeasure) {
                    if (measuring) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(prefs.tr(if (measuring) "正在测速…" else "单站测速"))
                }
                TextButton(enabled = canEdit, onClick = onOpenSettings) { Text(prefs.tr("站点专属设置")) }
                TextButton(enabled = canEdit, onClick = onPin) { Text(prefs.tr("置顶排序")) }
                val personal = site.optString("origin", "builtin") !in listOf("builtin", "official")
                TextButton(enabled = canEdit && personal, onClick = onUninstall) {
                    Text(prefs.tr("卸载"), color = if (personal) colors.error else colors.onSurfaceVariantSummary.copy(alpha = 0.5f))
                }
            }
            if (site.optString("origin", "builtin") in listOf("builtin", "official")) {
                Text(prefs.tr("内置与官方站点不可卸载"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariantSummary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SiteGlobalSettingsSheet(
    show: Boolean,
    prefs: ReaderPreferences,
    checking: Boolean,
    canEdit: Boolean,
    hasProbeResults: Boolean,
    onDismissRequest: () -> Unit,
    onCheckNow: () -> Unit,
    onClearProbe: () -> Unit,
    onOpenCategories: () -> Unit,
    onResetOrder: () -> Unit,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var mirrorDraft by rememberSaveable { mutableStateOf(prefs.pluginMirror) }
    var savingMirror by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    LaunchedEffect(show, prefs.pluginMirror) {
        if (show && !savingMirror) mirrorDraft = prefs.pluginMirror
    }
    PersistentGlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = prefs.tr("站点设置"),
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsGroup(prefs.tr("插件更新")) {
                SettingsSwitch(
                    title = prefs.tr("启动时检查插件更新"),
                    checked = prefs.autoSourceUpdates,
                    enabled = canEdit,
                    detail = prefs.tr("每次启动检查官方插件，有更新时提示，确认后才安装。"),
                ) { enabled ->
                    saveFailed = false
                    scope.launch {
                        try { prefs.updateSourceChecks(enabled) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { saveFailed = true }
                    }
                }
                SettingsDivider()
                SettingsInset {
                    ParkTool(
                        label = prefs.tr(if (checking) "正在检查更新…" else "立即检查更新"),
                        icon = R.drawable.refresh_action,
                        enabled = canEdit && !checking,
                        onClick = onCheckNow,
                    )
                }
            }
            SettingsGroup(prefs.tr("测速并发数")) {
                SettingsInset {
                    Text(prefs.tr("同时探测的站点数量，越高越快但更容易触发站点限流。"),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariantSummary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (value in listOf(4, 8, 12, 16, 24)) {
                            val selected = prefs.probeConcurrency == value
                            Surface(
                                shape = CircleShape,
                                color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
                            ) {
                                Box(
                                    Modifier
                                        .heightIn(min = 36.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = canEdit, role = Role.RadioButton) {
                                            scope.launch {
                                                try { prefs.updateProbeConcurrency(value) }
                                                catch (e: CancellationException) { throw e }
                                                catch (_: Exception) { saveFailed = true }
                                            }
                                        }
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("$value", style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
            SettingsGroup(prefs.tr("镜像配置")) {
                SettingsInset {
                    OutlinedTextField(
                        value = mirrorDraft,
                        onValueChange = { mirrorDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = canEdit && !savingMirror,
                        label = { Text(prefs.tr("插件镜像地址")) },
                        placeholder = { Text(prefs.tr("留空使用默认官方仓库")) },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = canEdit && !savingMirror && mirrorDraft.trim() != prefs.pluginMirror, onClick = {
                            savingMirror = true
                            saveFailed = false
                            scope.launch {
                                try { prefs.updatePluginMirror(mirrorDraft) }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { saveFailed = true }
                                finally { savingMirror = false }
                            }
                        }) { Text(prefs.tr("保存镜像")) }
                        if (prefs.pluginMirror.isNotBlank()) {
                            TextButton(enabled = canEdit && !savingMirror, onClick = {
                                mirrorDraft = ""
                                savingMirror = true
                                saveFailed = false
                                scope.launch {
                                    try { prefs.updatePluginMirror("") }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { saveFailed = true }
                                    finally { savingMirror = false }
                                }
                            }) { Text(prefs.tr("恢复默认")) }
                        }
                    }
                }
            }
            SettingsGroup(prefs.tr("站点排序")) {
                SettingAction(
                    title = prefs.tr("分类顺序"),
                    subtitle = prefs.tr("拖动调整内容域在发现、搜索和分类栏中的顺序。"),
                    enabled = canEdit,
                    icon = R.drawable.swap_vertical,
                    open = onOpenCategories,
                )
                SettingsDivider()
                if (hasProbeResults) {
                    SettingAction(
                        title = prefs.tr("恢复原显示顺序"),
                        subtitle = prefs.tr("清除本次运行中的临时测速排序。"),
                        enabled = true,
                        icon = R.drawable.restore_order,
                        open = onClearProbe,
                    )
                    SettingsDivider()
                }
                SettingAction(
                    title = prefs.tr("恢复站点默认顺序"),
                    subtitle = prefs.tr("按内容质量、站点口碑和接入完整度推荐排列。"),
                    enabled = canEdit,
                    icon = R.drawable.restore_order,
                    open = onResetOrder,
                )
            }
            if (saveFailed) {
                Text(prefs.tr("保存失败，请重试"), color = colors.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SiteBatchMoreSheet(
    show: Boolean,
    prefs: ReaderPreferences,
    batchBusy: Boolean,
    hasPicked: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (String, String?) -> Unit,
) {
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val colors = MiuixTheme.colorScheme
    val domains = remember(prefs.domainOrder) { uniffi.park_ffi.discoveryDomains(prefs.domainOrder, "all", "all") }
    var categoriesOpen by remember { mutableStateOf(false) }
    PersistentGlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = prefs.tr("更多批量操作"),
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !batchBusy && hasPicked, onClick = { onAction("first", null) }) { Text(prefs.tr("置顶")) }
                TextButton(enabled = !batchBusy && hasPicked, onClick = { onAction("last", null) }) { Text(prefs.tr("置底")) }
                TextButton(enabled = !batchBusy && hasPicked, onClick = { categoriesOpen = true }) { Text(prefs.tr("选择分类")) }
                TextButton(enabled = !batchBusy && hasPicked, onClick = { onAction("remove", null) }) {
                    Text(prefs.tr("卸载"), color = colors.error)
                }
            }
            if (categoriesOpen) {
                Text(prefs.tr("选择分类"), style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariantSummary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !batchBusy, onClick = { categoriesOpen = false; onAction("category", null) }) { Text(prefs.tr("默认")) }
                    for (domain in domains) {
                        TextButton(enabled = !batchBusy, onClick = {
                            categoriesOpen = false
                            onAction("category", domain)
                        }) { Text(prefs.tr(domainNames[domain] ?: domain)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DomainOrderPage(prefs: ReaderPreferences, leave: () -> Unit) {
    val defaults = remember { uniffi.park_ffi.discoveryDomains(emptyList(), "all", "all") }
    val domains = remember(prefs.domainOrder) { uniffi.park_ffi.discoveryDomains(prefs.domainOrder, "all", "all") }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var reset by rememberSaveable { mutableStateOf(false) }
    fun save(values: List<String>) {
        if (saving) return
        saving = true
        scope.launch {
            try { prefs.saveDomainOrder(values); failed = false }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { saving = false }
        }
    }
    fun move(from: Int, to: Int) {
        if (from in domains.indices && to in domains.indices && from != to)
            save(domains.toMutableList().apply { add(to, removeAt(from)) })
    }
    BackHandler { if (!saving) leave() }
    SettingsLayout(prefs, prefs.tr("分类顺序"), leave, backEnabled = !saving) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(prefs.tr("拖动调整分类的顺序；发现页、搜索和分类栏都会按这个顺序排列。"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ParkTool(prefs.tr("恢复默认顺序"), R.drawable.restore_order, !saving) { reset = true }
            if (failed) Text(prefs.tr("保存失败，请重试"), color = MaterialTheme.colorScheme.error)
        }
        LazyColumn(state = list) {
            listItemsIndexed(domains, key = { _, domain -> domain }) { i, domain ->
                val label = prefs.tr(domainNames[domain] ?: domain)
                ListItem(headlineContent = { Text(label) }, trailingContent = {
                    OrderHandle(list, domain, !saving, prefs.tr("排序") + " " + label, moving = {}) { target ->
                        move(i, domains.indexOf(target as? String))
                    }
                }, modifier = Modifier.semantics {
                    customActions = buildList {
                        if (!saving && i > 0) add(CustomAccessibilityAction(prefs.tr("上移")) { move(i, i - 1); true })
                        if (!saving && i + 1 < domains.size) add(CustomAccessibilityAction(prefs.tr("下移")) { move(i, i + 1); true })
                    }
                })
            }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text(prefs.tr("恢复默认顺序")) },
        text = { Text(prefs.tr("将替换当前手动排列的分类顺序，是否继续？")) },
        dismissButton = { TextButton(onClick = { reset = false }) { Text(prefs.tr("取消")) } },
        confirmButton = { TextButton(onClick = { reset = false; save(defaults) }) { Text(prefs.tr("恢复")) } })
}
