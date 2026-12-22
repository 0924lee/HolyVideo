package com.holyvideo.app.leepark.miuix3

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// ---------- Persistent Dialog transition host ----------

internal enum class ParkDialogKind { Center, Sheet }

internal class ParkDialogEntry(
    val id: Long,
    val kind: ParkDialogKind,
    val host: ParkDialogHostState,
) {
    val anim = Animatable(0f)
    var closing by mutableStateOf(false)
        private set
    var mounted by mutableStateOf(false)
    var content by mutableStateOf<@Composable () -> Unit>({})
    var onDismiss by mutableStateOf<() -> Unit>({})
    var properties by mutableStateOf(
        if (kind == ParkDialogKind.Sheet) DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        else DialogProperties(usePlatformDefaultWidth = false)
    )
    var sheetModifier by mutableStateOf<Modifier>(Modifier)
    var sheetContainerColor by mutableStateOf(Color.Unspecified)
    var sheetContentColor by mutableStateOf(Color.Unspecified)
    var sheetScrimColor by mutableStateOf(Color.Black.copy(alpha = 0.32f))
    var sheetContent by mutableStateOf<@Composable ColumnScope.() -> Unit>({})
    var sheetHeight by mutableStateOf(1)
    var sheetThreshold by mutableStateOf(160f)
    var dragOffset by mutableStateOf(0f)
    private var dragJob: Job? = null

    internal fun markClosing(): Boolean {
        if (closing) return false
        closing = true
        return true
    }

    /**
     * 遮罩/返回键/下拉触发：先播放退出滑出/淡出，再调用 onDismissRequest 让父级更新可见状态。
     * 若父级因 busy 保护拒绝关闭（调用后本条目仍处于挂载状态），则恢复显示并回弹拖拽位移。
     */
    fun dismissFromUser() {
        if (!markClosing()) return
        host.scope.launch {
            anim.animateTo(0f, tween(if (kind == ParkDialogKind.Sheet) 240 else 180))
            val callback = onDismiss
            callback()
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            if (mounted) {
                closing = false
                anim.snapTo(1f)
                if (dragOffset > 0f) resetDrag()
            } else {
                host.remove(this@ParkDialogEntry)
            }
        }
    }

    /** 父级条件卸载（例如确认按钮直接改状态）时，仍保留条目播放退出动画。 */
    fun closeFromParent() {
        if (!markClosing()) return
        host.scope.launch {
            anim.animateTo(0f, tween(if (kind == ParkDialogKind.Sheet) 240 else 180))
            host.remove(this@ParkDialogEntry)
        }
    }

    fun resetDrag() {
        dragJob?.cancel()
        val start = dragOffset
        if (start == 0f) return
        dragJob = host.scope.launch {
            animate(
                initialValue = start,
                targetValue = 0f,
                animationSpec = spring(stiffness = 900f, dampingRatio = 0.9f),
            ) { value, _ -> dragOffset = value.coerceAtLeast(0f) }
        }
    }

    fun dragBy(delta: Float) {
        dragJob?.cancel()
        dragOffset = (dragOffset + delta).coerceAtLeast(0f)
    }

    fun finishDrag() {
        if (dragOffset >= sheetThreshold) dismissFromUser() else resetDrag()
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
            scope.launch { entry.anim.animateTo(1f, tween(if (entry.kind == ParkDialogKind.Sheet) 240 else 180)) }
        }
    }
    fun remove(entry: ParkDialogEntry) {
        entries.remove(entry)
    }
}

internal val LocalParkDialogHost = compositionLocalOf<ParkDialogHostState?> { null }

@Composable
internal fun ParkDialogHostRenderer(host: ParkDialogHostState) {
    val snapshot = host.entries.toList()
    snapshot.forEach { entry ->
        key(entry.id) {
            when (entry.kind) {
                ParkDialogKind.Center -> ParkCenteredDialogEntry(entry)
                ParkDialogKind.Sheet -> ParkSheetDialogEntry(entry, host)
            }
        }
    }
}

@Composable
private fun ParkCenteredDialogEntry(entry: ParkDialogEntry) {
    Dialog(
        onDismissRequest = { entry.dismissFromUser() },
        properties = entry.properties,
    ) {
        val f = entry.anim.value
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.graphicsLayer {
                    alpha = f
                    scaleX = 0.92f + 0.08f * f
                    scaleY = 0.92f + 0.08f * f
                },
            ) { entry.content() }
        }
    }
}

@Composable
private fun ParkSheetDialogEntry(entry: ParkDialogEntry, host: ParkDialogHostState) {
    Dialog(
        onDismissRequest = { entry.dismissFromUser() },
        properties = entry.properties,
    ) {
        val f = entry.anim.value
        val interaction = remember { MutableInteractionSource() }
        val connection = remember(entry, host) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && entry.dragOffset > 0f) {
                        val before = entry.dragOffset
                        entry.dragOffset = (entry.dragOffset + available.y).coerceAtLeast(0f)
                        return Offset(0f, entry.dragOffset - before)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (entry.closing) return Offset.Zero
                    if (available.y > 0f) {
                        entry.dragBy(available.y)
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (entry.dragOffset > 0f) {
                        if (entry.dragOffset >= entry.sheetThreshold || available.y > 1200f) {
                            entry.dismissFromUser()
                        } else {
                            entry.resetDrag()
                        }
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(entry.sheetScrimColor.copy(alpha = entry.sheetScrimColor.alpha * f))
                    .clickable(interactionSource = interaction, indication = null) { entry.dismissFromUser() },
            )
            Column(
                modifier = entry.sheetModifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged {
                        entry.sheetHeight = it.height
                        entry.sheetThreshold = maxOf(it.height * 0.28f, 80f)
                    }
                    .graphicsLayer {
                        val height = entry.sheetHeight.toFloat().coerceAtLeast(1f)
                        translationY = (1f - f) * height + entry.dragOffset * f
                    }
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(entry.sheetContainerColor)
                    .navigationBarsPadding()
                    .heightIn(max = 680.dp)
                    .nestedScroll(connection)
                    .padding(bottom = 12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .fillMaxWidth()
                        .height(28.dp)
                        .pointerInput(entry, host) {
                            val tracker = VelocityTracker()
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                tracker.resetTracking()
                                tracker.addPosition(down.uptimeMillis, down.position)
                                var dragging = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    val totalDy = change.position.y - down.position.y
                                    if (!dragging && abs(totalDy) > viewConfiguration.touchSlop) dragging = true
                                    if (dragging) {
                                        val dy = change.positionChange().y
                                        if (dy > 0f || entry.dragOffset > 0f) {
                                            change.consume()
                                            entry.dragBy(dy)
                                        }
                                    }
                                }
                                if (dragging) {
                                    val velocity = tracker.calculateVelocity().y
                                    if (entry.dragOffset >= entry.sheetThreshold || velocity > 1200f) entry.dismissFromUser()
                                    else entry.resetDrag()
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(width = 40.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                }
                CompositionLocalProvider(LocalContentColor provides entry.sheetContentColor) {
                    entry.sheetContent.invoke(this)
                }
            }
        }
    }
}

@Composable
private fun rememberParkDialogEntry(
    host: ParkDialogHostState,
    kind: ParkDialogKind,
    configure: (ParkDialogEntry) -> Unit,
): ParkDialogEntry {
    val entry = remember(host) { ParkDialogEntry(host.nextId(), kind, host) }
    SideEffect { configure(entry) }
    DisposableEffect(host, entry) {
        host.add(entry)
        onDispose {
            entry.mounted = false
            entry.closeFromParent()
        }
    }
    return entry
}

@Composable
private fun CenteredDialogFallback(
    onDismissRequest: () -> Unit,
    properties: DialogProperties,
    content: @Composable () -> Unit,
) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) { anim.animateTo(1f, tween(180)) }
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.graphicsLayer {
                    alpha = anim.value
                    scaleX = 0.92f + 0.08f * anim.value
                    scaleY = 0.92f + 0.08f * anim.value
                },
            ) { content() }
        }
    }
}

@Composable
internal fun AnimatedCenteredDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties,
    content: @Composable () -> Unit,
) {
    val host = LocalParkDialogHost.current
    if (host == null) {
        CenteredDialogFallback(onDismissRequest, properties, content)
        return
    }
    rememberParkDialogEntry(host, ParkDialogKind.Center) { entry ->
        entry.onDismiss = onDismissRequest
        entry.properties = properties
        entry.content = content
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
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(24.dp),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    tone: Color = containerColor,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
) {
    AnimatedCenteredDialog(onDismissRequest, properties) {
        Column(
            modifier = modifier
                .widthIn(min = 280.dp, max = 560.dp)
                .padding(horizontal = 24.dp)
                .clip(shape)
                .background(containerColor)
                .padding(24.dp),
        ) {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                LocalTextStyle provides MaterialTheme.typography.bodyMedium,
            ) {
                if (icon != null) Box(Modifier.padding(bottom = 16.dp)) { icon() }
                if (title != null) {
                    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.headlineSmall) {
                        Box(Modifier.padding(bottom = 16.dp)) { title() }
                    }
                }
                if (text != null) {
                    Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { text() }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.labelLarge) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

// ---------- ModalBottomSheet ----------

class SheetState internal constructor(val skipPartiallyExpanded: Boolean)

@Composable
fun rememberModalBottomSheetState(skipPartiallyExpanded: Boolean = false): SheetState =
    remember(skipPartiallyExpanded) { SheetState(skipPartiallyExpanded) }

@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = Color.Black.copy(alpha = 0.32f),
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalParkDialogHost.current
    if (host == null) {
        val anim = remember { Animatable(0f) }
        LaunchedEffect(Unit) { anim.animateTo(1f, tween(240)) }
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxSize().background(scrimColor.copy(alpha = scrimColor.alpha * anim.value))
                        .clickable(onClick = onDismissRequest),
                )
                Column(
                    modifier = modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .graphicsLayer { translationY = (1f - anim.value) * 360f }
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(containerColor).navigationBarsPadding().heightIn(max = 680.dp)
                        .padding(bottom = 12.dp),
                ) {
                    Box(
                        Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 4.dp)
                            .size(width = 40.dp, height = 4.dp).clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                    CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
                }
            }
        }
        return
    }
    rememberParkDialogEntry(host, ParkDialogKind.Sheet) { entry ->
        entry.onDismiss = onDismissRequest
        entry.sheetModifier = modifier
        entry.sheetContainerColor = containerColor
        entry.sheetContentColor = contentColor
        entry.sheetScrimColor = scrimColor
        entry.sheetContent = content
    }
}

// ---------- PullToRefreshBox ----------

@Composable
fun PullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val threshold = with(density) { 80.dp.toPx() }
    var pull by remember { mutableStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val latestRefreshing by rememberUpdatedState(isRefreshing)
    val latestOnRefresh by rememberUpdatedState(onRefresh)

    fun animatePullTo(target: Float) {
        settleJob?.cancel()
        val start = pull
        if (start == target) return
        settleJob = scope.launch {
            animate(
                initialValue = start,
                targetValue = target,
                animationSpec = tween(180),
            ) { value, _ -> pull = value }
        }
    }

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            animatePullTo(threshold)
        } else if (pull > 0f) {
            animatePullTo(0f)
        }
    }

    val connection = remember(threshold, scope) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (latestRefreshing) return Offset.Zero
                if (available.y < 0f && pull > 0f) {
                    settleJob?.cancel()
                    val before = pull
                    pull = (pull + available.y).coerceAtLeast(0f)
                    return Offset(0f, pull - before)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (latestRefreshing) return Offset.Zero
                if (available.y > 0f) {
                    settleJob?.cancel()
                    val resist = if (pull < threshold) 0.85f else 0.45f
                    pull = (pull + available.y * resist).coerceIn(0f, threshold * 2.2f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (latestRefreshing) return Velocity.Zero
                if (pull >= threshold) {
                    pull = threshold
                    settleJob?.cancel()
                    latestOnRefresh()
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

    Box(modifier.nestedScroll(connection)) {
        content()
        val fraction = (pull / threshold).coerceIn(0f, 1.6f)
        if (fraction > 0.001f || isRefreshing) {
            val visible = fraction.coerceIn(0f, 1f)
            val alpha = (fraction / 0.35f).coerceIn(0f, 1f)
            val scale = 0.55f + 0.45f * visible
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, (-44f * (1f - visible) + 10f).dp.toPx().roundToInt()) }
                    .size(40.dp)
                    .graphicsLayer {
                        this.alpha = alpha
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
                    val ringProgress = visible
                    Canvas(Modifier.size(22.dp)) {
                        val stroke = 2.4.dp.toPx()
                        drawArc(
                            color = colors.surfaceVariant,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = if (ringProgress >= 1f) colors.primary else colors.primary,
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
                            // 小箭头提示尚未达到松手刷新阈值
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
