package com.holyvideo.app.leepark.miuix3

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.holyvideo.app.leepark.LocalParkBackgroundBackdrop
import com.holyvideo.app.shell.MotionPace
import com.holyvideo.app.ui.compose.LocalCatalogPageBackdrop
import com.holyvideo.app.ui.compose.PortraitSheet
import com.holyvideo.app.ui.compose.CatalogWashTone
import com.holyvideo.app.ui.compose.GroupedSurface
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassBottomSheetDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalAutofill
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalAutofillTree
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalSoundEffect
import androidx.compose.ui.platform.LocalTextInputService
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindow
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// ---------- Persistent sheet host + direct dialogs ----------

internal class ParkDialogEntry(
    val id: Long,
    val host: ParkDialogHostState,
) {
    var closing by mutableStateOf(false)
    var mounted by mutableStateOf(false)
    var locals by mutableStateOf<CompositionLocalContext?>(null)
    var onDismiss by mutableStateOf<() -> Unit>({})
    var sheetContainerColor by mutableStateOf(Color.Unspecified)
    var sheetContentColor by mutableStateOf(Color.Unspecified)
    var sheetContent by mutableStateOf<@Composable ColumnScope.() -> Unit>({})
    var sheetPaddedContent: (@Composable (PaddingValues) -> Unit)? by mutableStateOf(null)
    var sheetShow by mutableStateOf(true)
    var sheetPersistent by mutableStateOf(false)
    var sheetProgressiveBlur by mutableStateOf(false)
    var sheetTitle by mutableStateOf<String?>(null)
    var sheetBackdrop by mutableStateOf<Backdrop?>(null)
    var sheetDismissFinished by mutableStateOf<(() -> Unit)?>(null)

    /** 用户点遮罩/返回/下拉：询问父级关闭；父级因 busy 拒绝时保持显示。 */
    fun requestDismiss() {
        if (closing) return
        onDismiss()
    }

    /** 父级把弹层从 composition 移除：保留宿主条目，把宿主 GlassBottomSheet 切到 show=false 播放退场。 */
    fun closeFromParent() {
        if (closing) return
        closing = true
        sheetShow = false
    }

    fun finishDismiss() {
        host.remove(this)
    }
}

internal class ParkDialogHostState(val scope: CoroutineScope) {
    private var next = 1L
    val entries = mutableStateListOf<ParkDialogEntry>()
    fun nextId() = next++
    fun add(entry: ParkDialogEntry) {
        if (entries.none { it === entry }) {
            entry.mounted = true
            entries.add(entry)
        }
    }
    fun remove(entry: ParkDialogEntry) {
        entries.remove(entry)
    }
}

internal val LocalParkDialogHost = compositionLocalOf<ParkDialogHostState?> { null }

@Composable
internal fun ParkDialogHostRenderer(host: ParkDialogHostState) {
    val count = host.entries.size
    val snapshot = ArrayList<ParkDialogEntry>(count)
    for (index in 0 until count) host.entries.getOrNull(index)?.let(snapshot::add)
    val backEntry = snapshot.lastOrNull { it.sheetShow && !it.closing }
    BackHandler(enabled = backEntry != null) {
        backEntry?.requestDismiss()
    }
    snapshot.forEach { entry ->
        key(entry.id) { ParkSheetDialogEntry(entry) }
    }
}

/**
 * 在根部对话框宿主中恢复打开页面处的 CompositionLocal（TranslationPage、WorkUndoHost 等），
 * 但保留对话框自身窗口的 View/WindowInfo/FocusManager/键盘等基础设施 Local，避免输入与弹层失焦。
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ProvideDialogLocals(locals: CompositionLocalContext?, content: @Composable () -> Unit) {
    if (locals == null) {
        content()
        return
    }
    val view = LocalView.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val windowInfo = LocalWindowInfo.current
    val hapticFeedback = LocalHapticFeedback.current
    val clipboardManager = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val viewConfiguration = LocalViewConfiguration.current
    val fontFamilyResolver = LocalFontFamilyResolver.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val savedStateRegistryOwner = LocalSavedStateRegistryOwner.current
    val textToolbar = LocalTextToolbar.current
    val inputModeManager = LocalInputModeManager.current
    val soundEffect = LocalSoundEffect.current
    val accessibilityManager = LocalAccessibilityManager.current
    val textInputService = LocalTextInputService.current
    val graphicsContext = LocalGraphicsContext.current
    val resources = LocalResources.current
    val window = LocalWindow.current
    val autofill = LocalAutofill.current
    val autofillManager = LocalAutofillManager.current
    val autofillTree = LocalAutofillTree.current
    CompositionLocalProvider(locals) {
        CompositionLocalProvider(
            LocalView provides view,
            LocalContext provides context,
            LocalConfiguration provides configuration,
            LocalLayoutDirection provides layoutDirection,
            LocalDensity provides density,
            LocalFocusManager provides focusManager,
            LocalSoftwareKeyboardController provides keyboardController,
            LocalWindowInfo provides windowInfo,
            LocalHapticFeedback provides hapticFeedback,
            LocalClipboardManager provides clipboardManager,
            LocalUriHandler provides uriHandler,
            LocalViewConfiguration provides viewConfiguration,
            LocalFontFamilyResolver provides fontFamilyResolver,
            LocalLifecycleOwner provides lifecycleOwner,
            LocalSavedStateRegistryOwner provides savedStateRegistryOwner,
            LocalTextToolbar provides textToolbar,
            LocalInputModeManager provides inputModeManager,
            LocalSoundEffect provides soundEffect,
            LocalAccessibilityManager provides accessibilityManager,
            LocalTextInputService provides textInputService,
            LocalGraphicsContext provides graphicsContext,
            LocalResources provides resources,
            LocalWindow provides window,
            LocalAutofill provides autofill,
            LocalAutofillManager provides autofillManager,
            LocalAutofillTree provides autofillTree,
        ) { content() }
    }
}

/**
 * 与页面同窗口叠放的宿主 GlassBottomSheet：使用 Miuix 自带的 scrim、拖拽与进退场 Spring，
 * 不再走平台 Dialog 窗口与平台 dim，避免关闭后等待窗口销毁与暗→亮闪一下。
 */
@Composable
private fun ParkGlassSheetOverlay(
    show: Boolean,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    locals: CompositionLocalContext?,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    progressiveBlur: Boolean = false,
    title: String? = null,
    backdrop: Backdrop? = null,
    paddedContent: (@Composable (PaddingValues) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val plate = if (containerColor.isSpecified) {
        containerColor
    } else {
        CatalogWashTone.plate(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    }
    val sheetContentColor = if (contentColor.isSpecified) contentColor else colors.onSurface
    val sample = backdrop ?: LocalParkBackgroundBackdrop.current ?: LocalCatalogPageBackdrop.current
    Box(Modifier.fillMaxSize()) {
        MiuixScaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { _ ->
            GlassBottomSheet(
                onDismissRequest = onDismissRequest,
                show = show,
                backdrop = sample,
                progressiveBlur = progressiveBlur,
                title = title,
                insideMargin = DpSize(16.dp, 0.dp),
                material = GlassBottomSheetDefaults.material(),
                stroke = GlassBottomSheetDefaults.stroke(),
                containerColor = plate,
                onDismissFinished = onDismissFinished,
            ) { innerPadding ->
                ProvideDialogLocals(locals) {
                    CompositionLocalProvider(LocalContentColor provides sheetContentColor) {
                        if (paddedContent != null) paddedContent(innerPadding)
                        else Column(Modifier.fillMaxWidth()) { content() }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParkSheetDialogEntry(entry: ParkDialogEntry) {
    ParkGlassSheetOverlay(
        show = entry.sheetShow,
        onDismissRequest = { entry.requestDismiss() },
        onDismissFinished = {
            if (entry.sheetPersistent) {
                entry.sheetDismissFinished?.invoke()
                entry.mounted = false
                entry.sheetShow = false
                entry.host.remove(entry)
            } else entry.finishDismiss()
        },
        locals = entry.locals,
        containerColor = entry.sheetContainerColor,
        contentColor = entry.sheetContentColor,
        progressiveBlur = entry.sheetProgressiveBlur,
        title = entry.sheetTitle,
        backdrop = entry.sheetBackdrop,
        paddedContent = entry.sheetPaddedContent,
    ) { entry.sheetContent.invoke(this) }
}

@Composable
private fun rememberParkDialogEntry(
    host: ParkDialogHostState,
    configure: (ParkDialogEntry) -> Unit,
): ParkDialogEntry {
    val locals = currentCompositionLocalContext
    val entry = remember(host) { ParkDialogEntry(host.nextId(), host) }
    SideEffect {
        entry.locals = locals
        configure(entry)
    }
    DisposableEffect(host, entry) {
        host.add(entry)
        onDispose {
            entry.mounted = false
            entry.closeFromParent()
        }
    }
    return entry
}

/** 兼容旧调用：直接显示宿主风格 Dialog，不再经根部延迟退场，关闭立即释放窗口与遮罩。 */
@Composable
internal fun AnimatedCenteredDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
    }
}

// ---------- AlertDialog ----------

@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(16.dp),
    containerColor: Color = GroupedSurface.card(MiuixTheme.colorScheme),
    tone: Color = containerColor,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
) {
    val colors = MiuixTheme.colorScheme
    val motionOn = com.holyvideo.app.ui.compose.rememberAnimatorScale() > 0f
    val dialogAlpha = remember { Animatable(if (motionOn) 0f else 1f) }
    val dialogScale = remember { Animatable(if (motionOn) 0.94f else 1f) }
    LaunchedEffect(motionOn) {
        if (motionOn) {
            val ms = MotionPace.tweenMs(180)
            kotlinx.coroutines.coroutineScope {
                launch { dialogAlpha.animateTo(1f, tween(ms, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
                launch { dialogScale.animateTo(1f, tween(ms, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            }
        } else {
            dialogAlpha.snapTo(1f)
            dialogScale.snapTo(1f)
        }
    }
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val cap = PortraitSheet.capDp(
                availableDp = maxHeight.value.toInt(),
                chromeDp = PortraitSheet.PROMPT_CHROME_DP,
            ).dp
            MiuixCard(
                modifier = modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = dialogAlpha.value
                        scaleX = dialogScale.value
                        scaleY = dialogScale.value
                    },
                colors = MiuixCardDefaults.defaultColors(
                    color = containerColor,
                    contentColor = colors.onSurface,
                ),
            ) {
                Column(
                    Modifier.heightIn(max = cap).padding(horizontal = 20.dp, vertical = 16.dp),
                ) {
                    if (icon != null) {
                        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                            Box(Modifier.padding(bottom = 12.dp)) { icon() }
                        }
                    }
                    if (title != null) {
                        CompositionLocalProvider(
                            LocalContentColor provides colors.onSurface,
                            LocalTextStyle provides MaterialTheme.typography.titleSmall,
                        ) {
                            Box(Modifier.padding(bottom = 8.dp)) { title() }
                        }
                    }
                    if (text != null) {
                        // 上游对话框内容自己负责 verticalScroll/LazyColumn；外层不能再套纵向滚动，
                        // 否则会给内部滚动组件传入无限高度约束并在测量时崩溃。
                        CompositionLocalProvider(
                            LocalContentColor provides colors.onSurfaceVariantSummary,
                            LocalTextStyle provides MaterialTheme.typography.bodyMedium,
                        ) {
                            Box(Modifier.weight(1f, fill = false)) { text() }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (dismissButton != null) {
                            CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                                dismissButton()
                            }
                        }
                        CompositionLocalProvider(LocalContentColor provides colors.primary) {
                            confirmButton()
                        }
                    }
                }
            }
        }
    }
}

// ---------- Persistent GlassBottomSheet (kept composed across show changes) ----------

/**
 * 常驻组合的宿主 GlassBottomSheet：通过 [show] 切换显隐，关闭时仍保留组合以完整播放
 * 退场动画；[progressiveBlur] 为 true 时头部渐进模糊，内容必须消费 [PaddingValues]。
 */
@Composable
internal fun PersistentGlassBottomSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit = {},
    title: String? = null,
    backdrop: Backdrop? = null,
    progressiveBlur: Boolean = true,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    content: @Composable (PaddingValues) -> Unit,
) {
    val host = LocalParkDialogHost.current
    val locals = currentCompositionLocalContext
    if (host == null) {
        if (!show) return
        val colors = MiuixTheme.colorScheme
        val plate = if (containerColor.isSpecified) {
            containerColor
        } else {
            CatalogWashTone.plate(colors.background.luminance() < 0.5f)
        }
        val sheetContentColor = if (contentColor.isSpecified) contentColor else colors.onSurface
        val sample = backdrop ?: LocalParkBackgroundBackdrop.current ?: LocalCatalogPageBackdrop.current
        Box(Modifier.fillMaxSize()) {
            MiuixScaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { _ ->
                GlassBottomSheet(
                    onDismissRequest = onDismissRequest,
                    show = show,
                    backdrop = sample,
                    progressiveBlur = progressiveBlur,
                    title = title,
                    insideMargin = DpSize(16.dp, 0.dp),
                    material = GlassBottomSheetDefaults.material(),
                    stroke = GlassBottomSheetDefaults.stroke(),
                    containerColor = plate,
                    onDismissFinished = onDismissFinished,
                ) { innerPadding ->
                    CompositionLocalProvider(LocalContentColor provides sheetContentColor) {
                        content(innerPadding)
                    }
                }
            }
        }
        return
    }
    val entry = remember(host) {
        ParkDialogEntry(host.nextId(), host).apply {
            sheetPersistent = true
        }
    }
    SideEffect {
        entry.locals = locals
        entry.onDismiss = onDismissRequest
        entry.sheetContainerColor = containerColor
        entry.sheetContentColor = contentColor
        entry.sheetProgressiveBlur = progressiveBlur
        entry.sheetTitle = title
        entry.sheetBackdrop = backdrop
        entry.sheetPaddedContent = content
        entry.sheetDismissFinished = onDismissFinished
        if (show) {
            entry.closing = false
            entry.mounted = true
            entry.sheetShow = true
            if (host.entries.none { it === entry }) host.add(entry)
        } else if (entry.sheetShow) {
            // 仅触发退场动画；等 GlassBottomSheet 动画结束回调再移出宿主，避免隐藏弹层挡住页面触控。
            entry.sheetShow = false
        }
    }
    LaunchedEffect(host, entry, show) {
        if (!show) {
            // 兜底：退场动画若因系统关闭动画/异常未回调 onDismissFinished，也必须把隐藏弹层移出宿主，
            // 不能留下透明全屏 overlay 拦截页面触控。
            delay(700)
            if (!entry.sheetShow && entry.sheetPersistent) {
                entry.mounted = false
                host.remove(entry)
            }
        }
    }
    DisposableEffect(host, entry) {
        onDispose {
            entry.sheetPersistent = false
            entry.sheetDismissFinished = null
            entry.sheetPaddedContent = null
            entry.mounted = false
            entry.closing = true
            entry.sheetShow = false
            host.remove(entry)
        }
    }
}

// ---------- ModalBottomSheet (host GlassBottomSheet) ----------

class SheetState internal constructor(val skipPartiallyExpanded: Boolean)

@Composable
fun rememberModalBottomSheetState(skipPartiallyExpanded: Boolean = false): SheetState =
    remember(skipPartiallyExpanded) { SheetState(skipPartiallyExpanded) }

@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    containerColor: Color = CatalogWashTone.plate(MaterialTheme.colorScheme.background.luminance() < 0.5f),
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = Color.Black.copy(alpha = 0.32f),
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalParkDialogHost.current
    if (host == null) {
        ParkGlassSheetOverlay(
            show = true,
            onDismissRequest = onDismissRequest,
            onDismissFinished = {},
            locals = null,
            containerColor = containerColor,
            contentColor = contentColor,
            content = content,
        )
        return
    }
    rememberParkDialogEntry(host) { entry ->
        entry.onDismiss = onDismissRequest
        entry.sheetContainerColor = containerColor
        entry.sheetContentColor = contentColor
        entry.sheetContent = content
    }
}

// ---------- PullToRefreshBox ----------

@Composable
fun PullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    indicatorTopOffset: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val threshold = with(density) { 80.dp.toPx() }
    val indicatorTop = with(density) { indicatorTopOffset.toPx() }
    val settle = with(density) { 58.dp.toPx() }
    val maxPull = threshold * 1.7f
    val indicatorHalf = with(density) { 20.dp.toPx() }
    val topGap = with(density) { 0.5.dp.toPx() }
    var pull by remember { mutableStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var triggerSerial by remember { mutableIntStateOf(0) }
    var wasRefreshing by remember { mutableStateOf(isRefreshing) }
    var completed by remember { mutableStateOf(false) }
    var indicatorPresent by remember { mutableStateOf(false) }
    val presence = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val latestRefreshing by rememberUpdatedState(isRefreshing)
    val latestOnRefresh by rememberUpdatedState(onRefresh)

    fun cancelSettle() {
        settleJob?.cancel()
        settleJob = null
    }

    fun animatePullTo(target: Float) {
        cancelSettle()
        val start = pull
        if (start == target) return
        settleJob = scope.launch {
            try {
                animate(
                    initialValue = start,
                    targetValue = target,
                    animationSpec = tween(MotionPace.tweenMs(220)),
                ) { value, _ -> pull = value }
            } finally {
                if (pull == target) settleJob = null
            }
        }
    }

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            wasRefreshing = true
            completed = false
            // 松手后内容回弹到固定露出高度，让指示器在顶部转圈。
            animatePullTo(settle)
        } else if (wasRefreshing) {
            wasRefreshing = false
            completed = true
            // 结束动效：画出完成态后随内容一起收回顶部，指示器淡出移除。
            animatePullTo(0f)
        }
    }

    // 回调没有把 isRefreshing 置为 true（例如数据模式禁止刷新）时自动回落，圆圈不残留。
    LaunchedEffect(triggerSerial) {
        if (triggerSerial == 0) return@LaunchedEffect
        if (!latestRefreshing) {
            completed = false
            animatePullTo(0f)
        }
    }

    val pulledPastGap = remember { derivedStateOf { pull > topGap } }
    val indicatorWanted = isRefreshing || pulledPastGap.value
    LaunchedEffect(indicatorWanted) {
        if (indicatorWanted) {
            indicatorPresent = true
            presence.animateTo(1f, tween(MotionPace.tweenMs(140)))
        } else {
            if (presence.value > 0.001f) {
                presence.animateTo(0f, tween(MotionPace.tweenMs(150)))
            }
            if (!latestRefreshing && pull <= topGap) {
                completed = false
                indicatorPresent = false
            }
        }
    }

    val connection = remember(threshold, scope) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (latestRefreshing) return Offset.Zero
                if (available.y < 0f && pull > 0f) {
                    cancelSettle()
                    val before = pull
                    pull = (pull + available.y).coerceIn(0f, maxPull)
                    return Offset(0f, pull - before)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // 只有手指拖动（UserInput）滑到顶后继续下拉才累计刷新距离；
                // 惯性/程序滚动（SideEffect）从下方滑回顶部时剩余位移不得误触发刷新圆圈。
                if (latestRefreshing || source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y > 0f) {
                    cancelSettle()
                    if (pull <= topGap) completed = false
                    val resist = if (pull < threshold) 0.85f else 0.45f
                    pull = (pull + available.y * resist).coerceIn(0f, maxPull)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (latestRefreshing) return Velocity.Zero
                if (pull >= threshold) {
                    cancelSettle()
                    pull = threshold
                    latestOnRefresh()
                    triggerSerial++
                    return available
                }
                if (pull > 0f) {
                    animatePullTo(0f)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    Box(modifier.nestedScroll(connection).clipToBounds()) {
        Box(Modifier.graphicsLayer { translationY = pull }, content = content)
        if (indicatorPresent) {
            Box(
                modifier = Modifier
                    .testTag("parkPullRefreshIndicator")
                    .align(Alignment.TopCenter)
                    .size(40.dp)
                    .graphicsLayer {
                        translationY = pull * 0.5f - indicatorHalf + indicatorTop
                        val p = presence.value
                        val fraction = (pull / threshold).coerceIn(0f, 1.6f)
                        alpha = (p * (fraction / 0.35f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                        val grow = if (isRefreshing) 1f else fraction.coerceIn(0f, 1f)
                        val scale = p * (0.55f + 0.45f * grow)
                        scaleX = scale
                        scaleY = scale
                    }
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                val colors = MaterialTheme.colorScheme
                if (isRefreshing) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                } else {
                    Canvas(Modifier.size(22.dp)) {
                        val fraction = (pull / threshold).coerceIn(0f, 1.6f)
                        val done = completed
                        val ringProgress = if (done) 1f else fraction.coerceIn(0f, 1f)
                        val stroke = 2.4.dp.toPx()
                        drawArc(
                            color = colors.surfaceVariant,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = colors.primary,
                            startAngle = -90f - 90f * ringProgress,
                            sweepAngle = 360f * ringProgress,
                            useCenter = false,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                        if (ringProgress >= 1f) {
                            val w = size.width
                            val h = size.height
                            drawLine(
                                color = colors.primary,
                                start = Offset(w * 0.30f, h * 0.53f),
                                end = Offset(w * 0.46f, h * 0.69f),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = colors.primary,
                                start = Offset(w * 0.46f, h * 0.69f),
                                end = Offset(w * 0.73f, h * 0.34f),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                        } else if (ringProgress > 0.05f) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val r = size.minDimension * 0.13f
                            drawLine(
                                color = colors.onSurfaceVariant,
                                start = Offset(cx, cy - r),
                                end = Offset(cx, cy + r),
                                strokeWidth = stroke * 0.85f,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = colors.onSurfaceVariant,
                                start = Offset(cx - r, cy + r * 0.1f),
                                end = Offset(cx, cy + r),
                                strokeWidth = stroke * 0.85f,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = colors.onSurfaceVariant,
                                start = Offset(cx + r, cy + r * 0.1f),
                                end = Offset(cx, cy + r),
                                strokeWidth = stroke * 0.85f,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }
        }
    }
}
