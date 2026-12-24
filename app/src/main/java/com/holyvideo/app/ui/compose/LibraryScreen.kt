package com.holyvideo.app.ui.compose

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.widget.Toast
import com.holyvideo.app.R
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Scale
import com.holyvideo.app.catalog.CatalogCover
import com.holyvideo.app.catalog.CatalogStillSource
import com.holyvideo.app.telegram.TelegramClient
import java.io.File
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.catalog.CatalogNames
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.ui.LibraryPrompt
import com.holyvideo.app.ui.LibraryViewModel
import com.holyvideo.app.xcollect.XCollectCopy
import com.holyvideo.app.xcollect.XCollectException
import com.holyvideo.app.xcollect.XCookiePaste
import java.time.Instant
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.text.KeyboardOptions

@Composable
fun LibraryScreen(
    model: LibraryViewModel,
    onBack: (() -> Unit)? = null,
    onImport: () -> Unit,
    onExportAll: () -> Unit,
    title: String = "资源",
    extraBottom: Dp = 0.dp,
    active: Boolean = true,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    var prompt by remember { mutableStateOf<LibraryDialog?>(null) }
    DisposableEffect(active) {
        model.setResourcesVisible(active)
        onDispose { model.setResourcesVisible(false) }
    }
    LaunchedEffect(Unit) { ScreenLog.open("library") }
    LaunchedEffect(Unit) {
        model.prompts.collect { incoming ->
            prompt = when (incoming) {
                is LibraryPrompt.Login -> LibraryDialog.Login(incoming.message)
                is LibraryPrompt.Configure -> LibraryDialog.Configure(incoming.id, incoming.title, incoming.message)
                is LibraryPrompt.Notice -> LibraryDialog.Notice(incoming.title, incoming.message)
                is LibraryPrompt.PluginManage -> LibraryDialog.PluginManage(
                    incoming.catalogId,
                    incoming.title,
                    incoming.cookieSummary,
                    incoming.accountEnabled,
                    incoming.loggedIn,
                    incoming.loginFields,
                    incoming.submitLabel,
                )
            }
        }
    }
    LibraryBody(
        catalogs = state.catalogs,
        loading = state.loading,
        importing = state.importing,
        refreshing = state.refreshing,
        refreshStatus = state.refreshStatus,
        previews = state.coverPreviews == true,
        cmsCategoryCounts = state.cmsCategoryCounts,
        pluginSummaries = state.pluginSummaries,
        pluginCardCovers = state.pluginCardCovers,
        onCmsCover = model::ensureCmsCover,
        onPluginCover = model::ensurePluginCover,
        onPluginCoverRepair = model::repairPluginCover,
        title = title,
        extraBottom = extraBottom,
        onBack = onBack,
        active = active,
        draggingId = state.draggingId,
        promptOpen = prompt != null,
        onBeginDrag = model::beginCatalogDrag,
        onCommitDrag = model::commitCatalogDrag,
        onCancelDrag = model::cancelCatalogDrag,
        onImport = {
            ScreenLog.action("library", "import")
            onImport()
        },
        onExportAll = onExportAll,
        onUpdateAll = {
            ScreenLog.action("library", "refresh-all")
            model.refreshAll()
        },
        onCancelRefresh = {
            ScreenLog.action("library", "cancel-refresh")
            model.cancelRefresh()
        },
        onPlay = { item ->
            ScreenLog.action("library", "play")
            model.play(item.id)
        },
        onUpdate = { item ->
            ScreenLog.action("library", "refresh-one")
            model.refreshOne(item.id)
        },
        onRename = { item -> prompt = LibraryDialog.Rename(item) },
        onDelete = { item -> prompt = LibraryDialog.Delete(item) },
        onPluginCookie = { item -> model.openPluginManage(item.id) },
    )
    when (val shown = prompt) {
        is LibraryDialog.Login -> LoginDialog(shown.message, onDismiss = { prompt = null }) { paste, rememberLogin ->
            ScreenLog.action("library", "login-submit")
            model.submitLogin(paste, rememberLogin)
            prompt = null
        }
        is LibraryDialog.Configure -> SourceDialog(shown, onDismiss = { prompt = null }) { raw ->
            ScreenLog.action("library", "save-source")
            model.submitSource(shown.id, raw)
            prompt = null
        }
        is LibraryDialog.Notice -> PromptDialog(
            title = shown.title,
            message = shown.message,
            confirm = hostTr("知道了"),
            dismiss = null,
            onConfirm = { prompt = null },
            onDismiss = { prompt = null },
        )
        is LibraryDialog.Rename -> RenameDialog(shown.catalog, onDismiss = { prompt = null }) { raw ->
            ScreenLog.action("library", "rename")
            model.rename(shown.catalog.id, raw)
            prompt = null
        }
        is LibraryDialog.Delete -> {
            val catalog = shown.catalog
            val message = hostTr("只从这台手机删掉这份目录，不会删除原帖。")
            PromptDialog(
                title = hostTr("移除") + "「${catalog.displayTitle()}」",
                message = message,
                confirm = hostTr("移除"),
                destructive = true,
                onConfirm = {
                    ScreenLog.action("library", "delete")
                    model.delete(catalog.id)
                    prompt = null
                },
                onDismiss = { prompt = null },
            )
        }
                is LibraryDialog.PluginManage -> PluginManageDialog(
            title = shown.title,
            cookieSummary = shown.cookieSummary,
            accountEnabled = shown.accountEnabled,
            loggedIn = shown.loggedIn,
            loginFields = shown.loginFields,
            submitLabel = shown.submitLabel,
            onDismiss = { prompt = null },
            onSaveCookie = { paste ->
                ScreenLog.action("library", "plugin-cookie")
                model.submitPluginCookie(shown.catalogId, paste)
            },
            onClearCookie = {
                ScreenLog.action("library", "plugin-cookie-clear")
                model.clearPluginCookies(shown.catalogId)
            },
            onLogin = { fields ->
                ScreenLog.action("library", "plugin-login")
                model.loginPlugin(shown.catalogId, fields)
                prompt = null
            },
            onLogout = {
                ScreenLog.action("library", "plugin-logout")
                model.logoutPlugin(shown.catalogId)
                prompt = null
            },
        )
null -> Unit
    }
}

@Composable
internal fun LibraryBody(
    catalogs: List<CatalogEntity>,
    loading: Boolean,
    importing: Boolean,
    refreshing: Boolean,
    refreshStatus: String,
    previews: Boolean,
    title: String = "资源",
    extraBottom: Dp = 0.dp,
    onBack: (() -> Unit)? = null,
    active: Boolean = true,
    onImport: () -> Unit,
    onExportAll: () -> Unit,
    onUpdateAll: () -> Unit,
    onCancelRefresh: () -> Unit,
    onPlay: (CatalogEntity) -> Unit,
    onUpdate: (CatalogEntity) -> Unit,
    onRename: (CatalogEntity) -> Unit,
    onDelete: (CatalogEntity) -> Unit,
    onPluginCookie: (CatalogEntity) -> Unit = {},
    draggingId: String? = null,
    promptOpen: Boolean = false,
    onBeginDrag: (String) -> Boolean = { false },
    onCommitDrag: (List<String>) -> Unit = {},
    onCancelDrag: () -> Unit = {},
    cmsCategoryCounts: Map<String, Int> = emptyMap(),
    pluginSummaries: Map<String, String> = emptyMap(),
    pluginCardCovers: Map<String, String> = emptyMap(),
    onCmsCover: (String) -> Unit = {},
    onPluginCover: (String) -> Unit = {},
    onPluginCoverRepair: (String, String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val busy = refreshing
    val locked = importing
    val noExportText = hostTr("还没有可导出的目录")
    val menuAnchor = rememberGlassPopupAnchor()
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!active) menu = false
    }
    val canUpdate = catalogBatchEnabled(locked, busy, catalogs.isNotEmpty(), "更新")
    val canExport = catalogBatchEnabled(locked, busy, catalogs.isNotEmpty(), "导出")
    val scroll = rememberScrollState()
    var viewportTop by remember { mutableFloatStateOf(0f) }
    var viewportBottom by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    var morphDisguised by remember { mutableStateOf(LeeParkMorphPrefs.readDisguised(context)) }
    var morphAnchor by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var morphing by remember { mutableStateOf(false) }
    var morphProgress by remember { mutableFloatStateOf(0f) }
    val collapsed by remember(scroll, density) {
        androidx.compose.runtime.derivedStateOf {
            scroll.value >= with(density) { 24.dp.toPx() }
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                morphing = false
                morphProgress = 0f
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(morphing) {
        if (morphing) {
            delay(900L)
            morphing = false
            morphProgress = 0f
        }
    }
    val morphPaused = !active || draggingId != null || promptOpen || menu || morphing
    val depthActive = morphProgress > 0.001f
    val listScale = 1f - 0.06f * morphProgress
    val listAlpha = 1f - 0.75f * morphProgress
    HolyPage(
        title = hostTr(title),
        extraBottom = extraBottom,
        canvas = if (catalogPageSamplesGlass()) Color.Transparent else null,
        pageGlass = true,
        glassHeader = true,
        navigationIcon = null,
        scrollState = scroll,
        onScrollViewport = { top, bottom ->
            viewportTop = top
            viewportBottom = bottom
        },
        headerActions = {
            LeeParkMorphCapsule(
                collapsed = collapsed,
                disguised = morphDisguised,
                paused = morphPaused,
                onToggleDisguised = {
                    val next = !morphDisguised
                    morphDisguised = next
                    val firstHint = LeeParkMorphPrefs.saveDisguised(context, next)
                    if (firstHint || !next) showMorphDisguiseToast(context, next)
                },
                onTrigger = {
                    if (!morphing) {
                        menu = false
                        morphing = true
                    }
                },
                onAnchorMeasured = { rect -> morphAnchor = rect },
                modifier = Modifier.padding(end = 6.dp),
            )
            GlassIconButton(
                onClick = { menu = true },
                modifier = Modifier.glassPopupAnchor(menuAnchor, cornerRadius = 22.dp),
            ) {
                Icon(
                    HolyIcons.Menu,
                    contentDescription = hostTr("目录操作"),
                    modifier = Modifier.size(22.dp).glassPopupAnchorContent(menuAnchor),
                    tint = colors.onSurface,
                )
            }
        },
        pageOverlay = {
            GlassTransformPopup(
                show = menu,
                onDismissRequest = { menu = false },
                anchor = menuAnchor,
                sizing = GlassPopupSizing(minWidth = catalogMenuWidth()),
                backdrop = LocalCatalogContentBackdrop.current ?: LocalCatalogPageBackdrop.current,
                anchorContent = {
                    Icon(HolyIcons.Menu, contentDescription = null, modifier = Modifier.size(22.dp), tint = colors.onSurface)
                },
            ) {
                GlassPopupItem(
                    text = hostTr("资源更新"),
                    enabled = canUpdate,
                    onClick = {
                        menu = false
                        onUpdateAll()
                    },
                )
                Hairline()
                GlassPopupItem(
                    text = hostTr("资源导入"),
                    enabled = catalogBatchEnabled(locked, busy, catalogs.isNotEmpty(), "导入"),
                    onClick = {
                        menu = false
                        onImport()
                    },
                )
                Hairline()
                GlassPopupItem(
                    text = hostTr("资源导出"),
                    enabled = canExport,
                    onClick = {
                        menu = false
                        if (catalogs.isEmpty()) {
                            Toast.makeText(context, noExportText, Toast.LENGTH_SHORT).show()
                        } else {
                            onExportAll()
                        }
                    },
                )
                Hairline()
                GlassPopupItem(
                    text = hostTr("秘密基地"),
                    onClick = {
                        menu = false
                        openLeePark(context)
                    },
                )
            }
            LeeParkMorphOverlay(
                active = morphing,
                anchorRect = morphAnchor,
                onProgress = { morphProgress = it },
                onLaunched = {},
            )
        },
    ) {
        if (refreshing || refreshStatus.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    refreshStatus,
                    modifier = Modifier.weight(1f),
                    color = colors.onSurface,
                    style = styles.body2,
                )
                if (refreshing) {
                    TextAction(hostTr("取消"), onClick = onCancelRefresh)
                }
            }
        }
        if (loading || importing) {
            InfiniteProgressIndicator(
                modifier = Modifier
                    .padding(vertical = 16.dp)
                    .align(Alignment.CenterHorizontally)
                    .testTag("library-busy"),
            )
        }
        if (!loading && catalogs.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height((LocalHolyViewport.current - 32.dp).coerceAtLeast(1.dp)),
                contentAlignment = Alignment.Center,
            ) {
                EmptyLibraryMark()
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .then(
                    if (depthActive) {
                        Modifier.graphicsLayer {
                            scaleX = listScale
                            scaleY = listScale
                            alpha = listAlpha
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                val radius = (8f * morphProgress).dp.toPx()
                                if (radius > 0.5f) {
                                    renderEffect = android.graphics.RenderEffect.createBlurEffect(
                                        radius,
                                        radius,
                                        android.graphics.Shader.TileMode.CLAMP,
                                    ).asComposeRenderEffect()
                                }
                            }
                        }
                    } else Modifier,
                ),
        ) {
            CatalogReorderColumn(
                catalogs = catalogs,
                draggingId = draggingId,
                enabled = active && !menu && !importing && !refreshing && !promptOpen && !morphing,
                motionScale = rememberAnimatorScale(),
                scroll = scroll,
                viewportTop = viewportTop,
                viewportBottom = viewportBottom,
                bottomGuard = with(density) { extraBottom.toPx() },
                onBegin = onBeginDrag,
                onCommit = onCommitDrag,
                onCancel = onCancelDrag,
            ) { item, modifier, frame ->
                CatalogCard(
                    item = item,
                    busy = busy,
                    previews = previews,
                    onPlay = { onPlay(item) },
                    onUpdate = { onUpdate(item) },
                    onRename = { onRename(item) },
                    onDelete = { onDelete(item) },
                    onPluginCookie = if (item.sourcePlatform == com.holyvideo.app.plugin.PluginRepository.PLATFORM) ({ onPluginCookie(item) }) else null,
                    cmsCategoryCount = cmsCategoryCounts[item.id] ?: 0,
                    pluginSummary = pluginSummaries[item.id].orEmpty(),
                    pluginCoverHint = pluginCardCovers[item.id].orEmpty(),
                    onCmsCover = { onCmsCover(item.id) },
                    onPluginCover = { onPluginCover(item.id) },
                    onPluginCoverRepair = { url -> onPluginCoverRepair(item.id, url) },
                    actionsEnabled = frame.actionsEnabled,
                    plate = frame.plate,
                    lift = frame.lift,
                    rotation = frame.rotation,
                    receiveTouches = frame.receiveTouches,
                    modifier = modifier,
                )
            }
        }
    }
}

private sealed interface LibraryDialog {
    data class Login(val message: String) : LibraryDialog
    data class Configure(val id: String, val title: String, val message: String) : LibraryDialog
    data class Notice(val title: String, val message: String) : LibraryDialog
    data class Rename(val catalog: CatalogEntity) : LibraryDialog
    data class Delete(val catalog: CatalogEntity) : LibraryDialog
    data class PluginManage(
        val catalogId: String,
        val title: String,
        val cookieSummary: String,
        val accountEnabled: Boolean,
        val loggedIn: Boolean,
        val loginFields: List<com.holyvideo.app.plugin.PluginAccountField>,
        val submitLabel: String,
    ) : LibraryDialog
}

internal const val SourceMarkScale = 0.58f

internal fun catalogCoverSide(cardWidth: Dp): Dp {
    if (cardWidth <= 0.dp) return 0.dp
    val wanted = minOf(cardWidth * 0.38f, 180.dp)
    val textFloor = minOf(168.dp, cardWidth * 0.58f)
    return wanted.coerceAtMost((cardWidth - textFloor).coerceAtLeast(0.dp))
}

/**
 * 四颗键（更新/改名/移除/播放）的单行宽度加间距能否放进按钮行。
 * 放不下时调用方只收起最后一颗「播放」，前三颗始终留下。
 * 插件卡另有「管理」键时调用方直接不显示「播放」，不再走此宽度探测。
 */
internal fun catalogPlayFits(availablePx: Int, buttonWidthsPx: List<Int>, gapPx: Int): Boolean {
    if (buttonWidthsPx.size < 4) return true
    if (availablePx <= 0) return false
    val needed = buttonWidthsPx.sum() + gapPx * buttonWidthsPx.lastIndex
    return needed <= availablePx
}

/** 资源卡实际宽度：窗口宽减去 [HolyPage] 左右沟槽。公式仍按卡宽计算。 */
internal fun catalogCardWidth(windowWidth: Dp): Dp {
    return (windowWidth - (HolyPageGutterDp * 2).dp).coerceAtLeast(0.dp)
}

internal fun sourceMarkSize(cardWidth: Dp): Dp = catalogCoverSide(cardWidth) * SourceMarkScale

internal fun catalogBatchEnabled(
    importing: Boolean,
    refreshing: Boolean,
    hasCatalogs: Boolean,
    action: String,
): Boolean {
    val canUpdate = !importing && !refreshing && hasCatalogs
    return when (action) {
        "更新", "导出" -> canUpdate
        "导入" -> !importing
        else -> false
    }
}

internal fun emptyLibraryMarkSize(cardWidth: Dp): Dp = sourceMarkSize(cardWidth) * 2f

internal fun launcherGlyph(source: Bitmap): Bitmap {
    val copy = source.copy(Bitmap.Config.ARGB_8888, true)
    val pixels = IntArray(copy.width * copy.height)
    copy.getPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
    for (index in pixels.indices) {
        val pixel = pixels[index]
        val light = (
            android.graphics.Color.red(pixel) +
                android.graphics.Color.green(pixel) +
                android.graphics.Color.blue(pixel)
            ) / 3
        pixels[index] = android.graphics.Color.argb(light, 255, 255, 255)
    }
    copy.setPixels(pixels, 0, copy.width, 0, 0, copy.width, copy.height)
    return copy
}

private val emptyLibraryGlyph = java.util.concurrent.atomic.AtomicReference<ImageBitmap?>(null)
private val emptyLibraryGlyphLock = Any()

/** Decode and process once off the main thread; concurrent callers wait for the same result. */
internal fun prewarmEmptyLibraryGlyph(context: android.content.Context): ImageBitmap? {
    emptyLibraryGlyph.get()?.let { return it }
    synchronized(emptyLibraryGlyphLock) {
        emptyLibraryGlyph.get()?.let { return it }
        val prepared = BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_monochrome)
            ?.let { launcherGlyph(it).asImageBitmap() }
        if (prepared != null) emptyLibraryGlyph.set(prepared)
        return emptyLibraryGlyph.get()
    }
}

@Composable
internal fun EmptyLibraryMark() {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val context = LocalContext.current
    val glyph = remember {
        prewarmEmptyLibraryGlyph(context)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wanted = emptyLibraryMarkSize(maxWidth)
        val room = minOf(maxWidth - 32.dp, maxHeight - 48.dp).coerceAtLeast(0.dp)
        val mark = wanted.coerceAtMost(room)
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (glyph != null && mark > 0.dp) {
                Image(
                    glyph,
                    contentDescription = null,
                    modifier = Modifier
                        .size(mark)
                        .testTag("empty-library-mark")
                        .fadedMark(),
                    colorFilter = ColorFilter.tint(colors.onSurface),
                )
            }
            Text(
                hostTr("还没有目录"),
                modifier = Modifier.padding(top = 8.dp),
                color = colors.onSurfaceVariantSummary,
                style = styles.body2,
            )
        }
    }
}

internal fun catalogMark(platform: String): ImageVector = when (platform) {
    "x" -> HolyIcons.SourceX
    "telegram" -> HolyIcons.SourceTelegram
    "pikpak" -> HolyIcons.SourcePikPak
    "maccms" -> HolyIcons.SourceCms
    else -> HolyIcons.Resources
}

/**
 * Title drawn on a resource card.
 * A PikPak catalog whose stored name is still the browse path shows only the
 * selected folder. A custom name is kept as written. Other sources are not split.
 */
internal fun catalogCardTitle(platform: String, name: String, customName: String): String {
    val custom = customName.trim()
    if (custom.isNotEmpty()) return custom
    val stored = name.trim()
    if (platform != "pikpak") return stored
    return pikpakFolderDisplayName(stored)
}

internal fun pikpakFolderDisplayName(stored: String): String {
    val trimmed = stored.trim()
    if (!trimmed.contains('/')) return trimmed
    val leaf = trimmed.split('/').lastOrNull { it.isNotBlank() }?.trim().orEmpty()
    return leaf.ifBlank { trimmed }
}

internal fun CatalogEntity.cardTitle(): String = catalogCardTitle(sourcePlatform, name, customName)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogCard(
    item: CatalogEntity,
    busy: Boolean,
    onPlay: () -> Unit,
    onUpdate: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onPluginCookie: (() -> Unit)? = null,
    previews: Boolean = true,
    stills: CatalogStillSource? = null,
    preview: ImageBitmap? = null,
    cmsCategoryCount: Int = 0,
    pluginSummary: String = "",
    pluginCoverHint: String = "",
    onCmsCover: (String) -> Unit = {},
    onPluginCover: (String) -> Unit = {},
    onPluginCoverRepair: (String) -> Unit = {},
    actionsEnabled: Boolean = true,
    plate: Color? = null,
    lift: Float = 1f,
    rotation: Float = 0f,
    receiveTouches: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val context = LocalContext.current
    val plugin = item.sourcePlatform == "plugin"
    val coverForCard = when {
        plugin && com.holyvideo.app.plugin.PluginCover.allowed(pluginCoverHint) -> pluginCoverHint.trim()
        else -> item.coverUrl
    }
    val remote = CatalogCover.httpUrl(coverForCard)
    val cms = item.sourcePlatform == "maccms"
    val park = item.sourcePlatform == "park"
    val telegramKey = CatalogCover.telegramKey(item.coverUrl)
    val source = if (telegramKey.isEmpty()) null else stills ?: remember(context) { TelegramCatalogStills(context) }
    val watched = telegramStill(item.id, telegramKey, previews && telegramKey.isNotEmpty(), source)
    val telegramFile = watched?.file
    var failed by remember(item.id, remote, telegramKey, watched?.generation) { mutableStateOf(false) }
    var pluginReload by remember(item.id, remote) { mutableIntStateOf(0) }
    val showPhoto = previews && !failed && (preview != null || remote.isNotEmpty() || telegramFile != null)
    LaunchedEffect(item.id, remote, previews, cms) {
        if (cms && com.holyvideo.app.cms.CmsCardCopy.needsCover(item.coverUrl, previews)) onCmsCover(item.id)
    }
    LaunchedEffect(item.id, item.coverUrl, pluginCoverHint, previews, plugin) {
        if (plugin && previews && !com.holyvideo.app.plugin.PluginCover.allowed(coverForCard)) onPluginCover(item.id)
    }
    // 插件卡一次拉图失败不要永久灰文件夹：remote 不变时 failed 会钉死；有限重试。
    LaunchedEffect(item.id, remote, failed, plugin, pluginReload) {
        if (!plugin || !failed || remote.isEmpty() || pluginReload >= 3) return@LaunchedEffect
        delay(650)
        failed = false
        pluginReload += 1
    }
    LaunchedEffect(item.id, remote, failed, plugin) {
        if (!plugin || !failed || remote.isEmpty()) return@LaunchedEffect
        onPluginCoverRepair(remote)
    }
    val kind = hostTr("导入")
    val missing = (item.clipCount - item.playableCount).coerceAtLeast(0)
    val detail = if (cms) {
        com.holyvideo.app.cms.CmsCardCopy.subtitle(
            com.holyvideo.app.cms.CmsUrls.host(item.sourceAccounts.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()),
        )
    } else if (plugin) {
        hostTr("插件") + " · " + item.fileName.ifBlank { hostTr("外部源") }
    } else if (park) {
        hostTr("网站") + " · " + item.fileName.ifBlank { hostTr("站点") }
    } else if (missing == 0) {
        "$kind · ${item.clipCount} " + hostTr("条可播放")
    } else {
        "$kind · ${item.clipCount} " + hostTr("条") + " · $missing " + hostTr("条暂无直链")
    }
    val sourceHandles = if (item.sourcePlatform == "pikpak" || cms) {
        item.sourceAccounts.lineSequence().filter { it.isNotBlank() }.map { it.trim() }.toList()
    } else {
        item.sourceHandles()
    }
    val footer = when {
        cms -> com.holyvideo.app.cms.CmsCardCopy.stats(cmsCategoryCount)
        plugin -> pluginSummary.ifBlank { hostTr("外部源插件") }
        park -> hostTr("点按进入站点")
        else -> item.fileName
    }
    val updateLabel = hostTr("更新")
    val renameLabel = hostTr("重命名")
    val manageLabel = hostTr("管理")
    val removeLabel = hostTr("移除")
    val playLabel = hostTr("播放")
    val glass = catalogPageSamplesGlass()
    val playPress = remember { MutableInteractionSource() }
    val actions = !busy && actionsEnabled && receiveTouches
    fun playTarget(): Modifier = if (!receiveTouches) {
        Modifier
    } else if (glass) {
        Modifier.clickable(interactionSource = playPress, indication = null, enabled = actions, onClick = onPlay)
    } else {
        Modifier.clickable(enabled = actions, onClick = onPlay)
    }
    val raised = lift > 1.001f || rotation != 0f
    Column(modifier.padding(top = 12.dp)) {
        Box(
            if (!raised) {
                Modifier
            } else {
                Modifier.graphicsLayer {
                    scaleX = lift
                    scaleY = lift
                    rotationZ = rotation
                    shadowElevation = if (lift > 1.001f) 14.dp.toPx() else 0f
                    shape = RoundedCornerShape(16.dp)
                    clip = false
                }
            },
        ) {
            if (plate != null) {
                Box(Modifier.matchParentSize().background(plate, RoundedCornerShape(16.dp)))
            }
        val actionStyle = styles.body2
        CatalogGlassPanel(press = if (glass && receiveTouches) playPress else null) {
            // 同一轮测量：先看四颗键能不能排成一行，再量左栏，封面高取左栏和边长的较大值。
            SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
                val cardWidth = if (constraints.maxWidth == Constraints.Infinity) constraints.minWidth else constraints.maxWidth
                val side = catalogCoverSide(cardWidth.toDp()).roundToPx().coerceIn(0, cardWidth)
                val textWidth = (cardWidth - side).coerceAtLeast(0)
                val actionInset = (8.dp + 4.dp).roundToPx()
                val gap = 4.dp.roundToPx()
                val actionBudget = (textWidth - actionInset).coerceAtLeast(0)
                val buttonWidths = listOf(updateLabel, renameLabel, removeLabel, playLabel).map { label ->
                    subcompose("probe-$label") {
                        val textWidthPx = rememberTextMeasurer().measure(
                            text = label,
                            style = actionStyle,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                            maxLines = 1,
                        ).size.width
                        val pad = with(LocalDensity.current) { 16.dp.roundToPx() }
                        Spacer(Modifier.width(with(LocalDensity.current) { (textWidthPx + pad).toDp() }).height(1.dp))
                    }.first().measure(Constraints(maxWidth = 4096)).width
                }
                // 有「管理」键时不再显示「播放」，避免五颗键把「播放」挤到下一行。
                val showPlay = onPluginCookie == null && catalogPlayFits(actionBudget, buttonWidths, gap)
                val textPlaceable = subcompose("copy") {
                    Column(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 12.dp, end = 8.dp)
                                .then(playTarget()),
                        ) {
                            Text(
                                item.cardTitle(),
                                color = colors.onSurface,
                                style = styles.body1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(detail, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = styles.footnote1)
                            Text(
                                CatalogSource.label(item.sourcePlatform, sourceHandles),
                                modifier = Modifier.padding(top = 2.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = styles.footnote1,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                footer,
                                modifier = Modifier.padding(top = 2.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = styles.footnote2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TextAction(updateLabel, enabled = if (receiveTouches) actions else true, clicks = receiveTouches, onClick = onUpdate)
                            TextAction(renameLabel, enabled = if (receiveTouches) actions else true, clicks = receiveTouches, onClick = onRename)
                            if (onPluginCookie != null) {
                                TextAction(manageLabel, enabled = if (receiveTouches) actions else true, clicks = receiveTouches, onClick = onPluginCookie)
                            }
                            TextAction(removeLabel, enabled = if (receiveTouches) actions else true, clicks = receiveTouches, destructive = true, onClick = onDelete)
                            if (showPlay) {
                                TextAction(playLabel, enabled = if (receiveTouches) actions else true, clicks = receiveTouches, emphasize = true, onClick = onPlay)
                            }
                        }
                    }
                }.first().measure(Constraints(minWidth = textWidth, maxWidth = textWidth, maxHeight = Constraints.Infinity))
                val coverHeight = maxOf(textPlaceable.height, side)
                val coverPlaceable = subcompose("cover") {
                    CatalogCoverPane(
                        modifier = Modifier
                            .width(side.toDp())
                            .height(coverHeight.toDp())
                            .clip(CatalogCoverEndShape)
                            .clipToBounds()
                            .then(playTarget()),
                        platform = item.sourcePlatform,
                        showPhoto = showPhoto,
                        photo = when {
                            !showPhoto -> null
                            preview != null -> {
                                { FadedCoverImage(preview, "preview:${item.id}:${System.identityHashCode(preview)}") }
                            }
                            telegramFile != null -> {
                                {
                                    CoverImage(
                                        model = telegramFile,
                                        cacheKey = com.holyvideo.app.telegram.TelegramThumbPlan.coilKey(telegramFile),
                                    ) { failed = true }
                                }
                            }
                            remote.isNotEmpty() && plugin -> {
                                { PluginCardCover(item.id, remote, reload = pluginReload) { failed = true } }
                            }
                            remote.isNotEmpty() -> {
                                { CoverImage(model = remote, cacheKey = remote) { failed = true } }
                            }
                            else -> null
                        },
                    )
                }.first().measure(Constraints.fixed(side, coverHeight))
                layout(cardWidth, coverHeight) {
                    textPlaceable.placeRelative(0, 0)
                    coverPlaceable.placeRelative(cardWidth - side, 0)
                }
            }
        }
        }
    }
}

@Composable
private fun CatalogCoverPane(
    platform: String,
    showPhoto: Boolean,
    photo: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        if (showPhoto && photo != null) {
            Box(Modifier.fillMaxSize().clipToBounds()) { photo() }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val mark = minOf(maxWidth, maxHeight) * SourceMarkScale
                Icon(
                    catalogMark(platform),
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(mark)
                        .fadedMark(),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private class WatchedStill(val file: File, val generation: Int)

@Composable
private fun telegramStill(catalogId: String, mediaKey: String, enabled: Boolean, source: CatalogStillSource?): WatchedStill? {
    var path by remember(catalogId, mediaKey) { mutableStateOf("") }
    var generation by remember(catalogId, mediaKey) { mutableIntStateOf(0) }
    DisposableEffect(catalogId, mediaKey, enabled, source) {
        if (!enabled || mediaKey.isBlank() || source == null) {
            path = ""
            generation = 0
            onDispose { }
        } else {
            val alive = java.util.concurrent.atomic.AtomicBoolean(true)
            val cached = source.cached(mediaKey).orEmpty()
            path = cached
            val waiter: (String) -> Unit = { ready ->
                if (alive.get() && ready.isNotBlank()) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (!alive.get()) return@post
                        if (!File(ready).isFile) return@post
                        path = ready
                        generation += 1
                    }
                }
            }
            source.watch(mediaKey, waiter)
            onDispose {
                alive.set(false)
                source.release(mediaKey, waiter)
            }
        }
    }
    val file = path.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile } ?: return null
    return WatchedStill(file, generation)
}

@Composable
private fun PluginCardCover(catalogId: String, url: String, reload: Int = 0, onFailed: () -> Unit) {
    val bitmap = rememberPluginBitmap(catalogId, url, reload = reload, onFailed = onFailed)
    if (bitmap != null) FadedCoverImage(bitmap, "$catalogId:$url:$reload")
}

@Composable
private fun CoverImage(model: Any, cacheKey: String, onFailed: () -> Unit) {
    val context = LocalContext.current
    val failed = rememberUpdatedState(onFailed)
    var image by remember(cacheKey) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(cacheKey, model) {
        image = null
        val result = SingletonImageLoader.get(context).execute(
            ImageRequest.Builder(context)
                .data(model)
                .size(360)
                .scale(Scale.FILL)
                .memoryCacheKey(cacheKey)
                .diskCacheKey(cacheKey)
                // Software pixels: the fade reads them off the composition thread.
                .allowHardware(false)
                .build(),
        )
        if (!isActive) return@LaunchedEffect
        val bitmap = (result.image?.asDrawable(context.resources) as? BitmapDrawable)?.bitmap
        if (!isActive) return@LaunchedEffect
        if (bitmap == null) failed.value() else image = bitmap.asImageBitmap()
    }
    val current = image
    if (current != null) FadedCoverImage(current, cacheKey)
}

/**
 * Center-crops the cover, then fades its own left edge to transparent.
 * Android 13 and above blur that edge first. The card behind the bitmap
 * shows through. This does not sample the page or wash toward a card color.
 */
@Composable
private fun FadedCoverImage(bitmap: ImageBitmap, cacheKey: String) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val heightPx = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        val blurPx = with(density) { CoverBlurRadius.toPx() }
        val key = CoverFade.Key(cacheKey, widthPx, heightPx, (blurPx * 1000f).toInt())
        var shown by remember(key) { mutableStateOf(CoverFade.peek(key)) }
        LaunchedEffect(key, bitmap) {
            CoverFade.peek(key)?.let { cached ->
                shown = cached
                return@LaunchedEffect
            }
            val token = CoverFade.begin(key)
            val faded = withContext(Dispatchers.Default) {
                fadeCoverBitmap(bitmap, widthPx, heightPx, blurPx)
            }
            if (isActive && CoverFade.publish(key, token, faded)) shown = faded
        }
        val paint = shown
        if (paint != null) {
            Image(
                paint,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                // 位图已经按槽位中心裁切过，这里只按目标宽高贴上去，不再拉伸原图。
                contentScale = ContentScale.FillBounds,
            )
        }
    }
}

private fun fadeCoverBitmap(source: ImageBitmap, destW: Int, destH: Int, blurPx: Float): ImageBitmap {
    val raw = source.asAndroidBitmap()
    val src = if (raw.config == Bitmap.Config.HARDWARE) {
        raw.copy(Bitmap.Config.ARGB_8888, false) ?: return source
    } else {
        raw
    }
    val out = Bitmap.createBitmap(destW, destH, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    val srcW = src.width.toFloat().coerceAtLeast(1f)
    val srcH = src.height.toFloat().coerceAtLeast(1f)
    val scale = maxOf(destW / srcW, destH / srcH)
    val matrix = android.graphics.Matrix().apply {
        setScale(scale, scale)
        postTranslate((destW - srcW * scale) / 2f, (destH - srcH * scale) / 2f)
    }
    canvas.drawBitmap(
        src,
        matrix,
        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG),
    )
    if (Build.VERSION.SDK_INT >= 33 && blurPx >= 0.6f) blurCoverLeft(out, blurPx)
    fadeCoverLeft(out)
    return out.asImageBitmap()
}

private fun blurCoverLeft(bitmap: Bitmap, maxRadiusPx: Float) {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 1 || height <= 1) return
    val src = IntArray(width * height)
    bitmap.getPixels(src, 0, width, 0, 0, width, height)
    val dst = src.copyOf()
    val fadePx = (width * CoverBlurEnd).coerceAtLeast(1f)
    val weights = floatArrayOf(0.10f, 0.22f, 0.36f, 0.22f, 0.10f)
    val offsets = floatArrayOf(-1f, -0.5f, 0f, 0.5f, 1f)
    for (y in 0 until height) {
        val row = y * width
        for (x in 0 until width) {
            val radius = maxRadiusPx * (1f - x / fadePx).coerceIn(0f, 1f)
            if (radius < 0.6f) break
            var alpha = 0f
            var red = 0f
            var green = 0f
            var blue = 0f
            for (tap in weights.indices) {
                val sx = (x + offsets[tap] * radius).toInt().coerceIn(0, width - 1)
                val color = src[row + sx]
                val weight = weights[tap]
                alpha += ((color ushr 24) and 0xFF) * weight
                red += ((color ushr 16) and 0xFF) * weight
                green += ((color ushr 8) and 0xFF) * weight
                blue += (color and 0xFF) * weight
            }
            dst[row + x] = (alpha.toInt().coerceIn(0, 255) shl 24) or
                (red.toInt().coerceIn(0, 255) shl 16) or
                (green.toInt().coerceIn(0, 255) shl 8) or
                blue.toInt().coerceIn(0, 255)
        }
    }
    bitmap.setPixels(dst, 0, width, 0, 0, width, height)
}

private fun fadeCoverLeft(bitmap: Bitmap) {
    val width = bitmap.width
    val end = (width * CoverFadeEnd).toInt().coerceIn(1, width)
    val pixels = IntArray(width)
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
        for (x in 0 until end) {
            val factor = x / end.toFloat()
            val alpha = ((pixels[x] ushr 24) and 0xFF)
            val faded = (alpha * factor).toInt().coerceIn(0, 255)
            pixels[x] = (pixels[x] and 0x00FFFFFF) or (faded shl 24)
        }
        bitmap.setPixels(pixels, 0, width, 0, y, width, 1)
    }
}

private class TelegramCatalogStills(context: android.content.Context) : CatalogStillSource {
    private val appContext = context.applicationContext
    private val client get() = TelegramClient.get(appContext)

    override fun cached(mediaKey: String): String? = client.cachedPreview(mediaKey)

    override fun watch(mediaKey: String, onReady: (String) -> Unit) = client.watchCover(mediaKey, onReady)

    override fun release(mediaKey: String, onReady: (String) -> Unit) = client.releaseCover(mediaKey, onReady)
}

/** Where the cover's own alpha reaches opaque, as a fraction of the slot width. */
private const val CoverFadeEnd = 0.24f

/** 封面只切右上、右下，左缘渐隐保持直边。 */
private val CatalogCoverEndShape = RoundedCornerShape(
    topStart = 0.dp,
    topEnd = 16.dp,
    bottomEnd = 16.dp,
    bottomStart = 0.dp,
)

/** Blur is strongest at the left and gone by here. API 33+ only. */
private const val CoverBlurEnd = 0.28f

private val CoverBlurRadius = 10.dp

private fun Modifier.fadedMark(): Modifier = this
    .graphicsLayer {
        alpha = 0.16f
        compositingStrategy = CompositingStrategy.Offscreen
    }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Black,
                0.55f to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }


@Composable
private fun PluginManageDialog(
    title: String,
    cookieSummary: String,
    accountEnabled: Boolean,
    loggedIn: Boolean,
    loginFields: List<com.holyvideo.app.plugin.PluginAccountField>,
    submitLabel: String,
    onDismiss: () -> Unit,
    onSaveCookie: (String) -> Unit,
    onClearCookie: () -> Unit,
    onLogin: (Map<String, String>) -> Unit,
    onLogout: () -> Unit,
) {
    var paste by remember { mutableStateOf("") }
    var cookieError by remember { mutableStateOf<String?>(null) }
    val emptyCookieText = hostTr("尚未保存本源 Cookie")
    val pasteErrorText = hostTr("请粘贴 Cookie 文本")
    var loginError by remember { mutableStateOf<String?>(null) }
    var values by remember(loginFields) {
        mutableStateOf(loginFields.associate { it.name to "" })
    }
    val dark = catalogWashDark()
    val plate = CatalogWashTone.plate(dark)
    PromptDialog(
        title = hostTr("管理") + " · " + title,
        message = "",
        confirm = hostTr("完成"),
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        panelColor = plate,
    ) {
        Text(
            "Cookie",
            modifier = Modifier.padding(top = 12.dp),
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.body1,
        )
        Text(
            cookieSummary.ifBlank { emptyCookieText },
            modifier = Modifier.padding(top = 4.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote1,
        )
        ImportGlassField(
            value = paste,
            onValueChange = {
                paste = it
                cookieError = null
            },
            label = stripHintParens("Cookie 文本（k=v; / JSON / cookies.txt）"),
            modifier = Modifier.padding(top = 8.dp),
            error = cookieError,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextAction(
                hostTr("保存 Cookie"),
                onClick = {
                    if (paste.isBlank()) cookieError = pasteErrorText
                    else onSaveCookie(paste)
                },
            )
            TextAction(hostTr("清除 Cookie"), onClick = onClearCookie, destructive = true)
        }
        if (accountEnabled) {
            Text(
                hostTr("账号"),
                modifier = Modifier.padding(top = 16.dp),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.body1,
            )
            Text(
                if (loggedIn) hostTr("已登录") else hostTr("未登录"),
                modifier = Modifier.padding(top = 4.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            if (!loggedIn) {
                loginFields.forEach { field ->
                    val isPassword = field.type.equals("password", ignoreCase = true)
                    ImportGlassField(
                        value = values[field.name].orEmpty(),
                        onValueChange = { next ->
                            val clipped = if (field.maxLength > 0) next.take(field.maxLength) else next
                            values = values + (field.name to clipped)
                            loginError = null
                        },
                        label = stripHintParens(field.placeholder.ifBlank { field.label }),
                        modifier = Modifier.padding(top = 8.dp),
                        singleLine = true,
                        visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = when (field.type.lowercase()) {
                                "email" -> KeyboardType.Email
                                "phone" -> KeyboardType.Phone
                                "password" -> KeyboardType.Password
                                else -> KeyboardType.Text
                            },
                        ),
                    )
                }
                if (!loginError.isNullOrBlank()) {
                    Text(
                        loginError!!,
                        modifier = Modifier.padding(top = 4.dp),
                        color = MiuixTheme.colorScheme.error,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
                Box(Modifier.padding(top = 8.dp)) {
                    TextAction(
                    submitLabel.ifBlank { "登录" },
                    emphasize = true,
                    onClick = {
                        val missing = loginFields.firstOrNull { it.required && values[it.name].orEmpty().isBlank() }
                        if (missing != null) {
                            loginError = "请填写" + missing.label
                            return@TextAction
                        }
                        val short = loginFields.firstOrNull {
                            val textValue = values[it.name].orEmpty()
                            it.minLength > 0 && textValue.isNotBlank() && textValue.length < it.minLength
                        }
                        if (short != null) {
                            loginError = short.label + "至少 " + short.minLength + " 位"
                            return@TextAction
                        }
                        onLogin(values)
                    },
                )
                }
            } else {
                Box(Modifier.padding(top = 8.dp)) {
                    TextAction(
                    hostTr("退出登录"),
                    destructive = true,
                    onClick = onLogout,
                )
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(catalog: CatalogEntity, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(catalog.id) { mutableStateOf(catalog.displayTitle()) }
    var error by remember(catalog.id) { mutableStateOf<String?>(null) }
    val invalidNameText = hostTr("名称不符合要求。")
    var shake by remember(catalog.id) { mutableIntStateOf(0) }
    PromptDialog(
        title = hostTr("重命名"),
        message = "",
        confirm = hostTr("保存"),
        onConfirm = {
            val problem = try {
                CatalogNames.apply(catalog, name)
                null
            } catch (invalid: IllegalArgumentException) {
                invalid.message ?: invalidNameText
            }
            if (problem != null) {
                error = problem
                shake += 1
            } else {
                onSave(name)
            }
        },
        onDismiss = onDismiss,
    ) {
        HolyTextField(
            value = name,
            onValueChange = {
                name = it.take(CatalogNames.MAX)
                error = null
            },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = hostTr("显示名称"),
            error = error,
            shakeToken = shake,
            singleLine = true,
        )
    }
}

@Composable
private fun LoginDialog(message: String, onDismiss: () -> Unit, onContinue: (String, Boolean) -> Unit) {
    var paste by remember { mutableStateOf("") }
    var rememberLogin by remember { mutableStateOf(true) }
    var help by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var shake by remember { mutableIntStateOf(0) }
    PromptDialog(
        title = hostTr("X 登录"),
        message = message,
        confirm = hostTr("继续"),
        onConfirm = {
            val problem = try {
                XCookiePaste.choose(paste, "", "", null, rememberLogin, Instant.now())
                null
            } catch (invalid: XCollectException) {
                invalid.message ?: "需要登录 cookie。"
            }
            if (problem != null) {
                error = problem
                shake += 1
            } else {
                onContinue(paste, rememberLogin)
            }
        },
        onDismiss = onDismiss,
    ) {
        HolyTextField(
            value = paste,
            onValueChange = {
                paste = it
                error = null
            },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = XCollectCopy.cookieHint,
            error = error,
            shakeToken = shake,
            visualTransformation = PasswordVisualTransformation(),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(XCollectCopy.remember, modifier = Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
            HolySwitch(checked = rememberLogin, onCheckedChange = { rememberLogin = it })
        }
        TextAction(XCollectCopy.helpButton, emphasize = true, onClick = { help = true })
    }
    if (help) {
        PromptDialog(
            title = XCollectCopy.helpTitle,
            message = "",
            notes = XCollectCopy.helpSections,
            confirm = hostTr("知道了"),
            dismiss = null,
            onConfirm = { help = false },
            onDismiss = { help = false },
        )
    }
}

@Composable
private fun SourceDialog(prompt: LibraryDialog.Configure, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var handles by remember(prompt.id) { mutableStateOf("") }
    var error by remember(prompt.id) { mutableStateOf<String?>(null) }
    val invalidUserText = hostTr("用户名不符合 X 账号格式。")
    var shake by remember(prompt.id) { mutableIntStateOf(0) }
    PromptDialog(
        title = hostTr("设置") + " · " + prompt.title,
        message = prompt.message,
        confirm = hostTr("保存并更新"),
        onConfirm = {
            val problem = try {
                CatalogSource.configure(handles)
                null
            } catch (invalid: IllegalArgumentException) {
                invalid.message ?: invalidUserText
            }
            if (problem != null) {
                error = problem
                shake += 1
            } else {
                onSave(handles)
            }
        },
        onDismiss = onDismiss,
    ) {
        HolyTextField(
            value = handles,
            onValueChange = {
                handles = it
                error = null
            },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = hostTr("X 用户名，多个用空格"),
            error = error,
            shakeToken = shake,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )
    }
}
