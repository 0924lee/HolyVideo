package com.holyvideo.app.leepark.miuix3

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.holyvideo.app.ui.compose.GroupedSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

// ---------- Surface / Card ----------

@Composable
fun Surface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(0.dp),
    color: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = contentColorFor(color),
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .then(if (shadowElevation > 0.dp) Modifier.shadow(shadowElevation, shape, clip = false) else Modifier)
            .clip(shape)
            .background(color)
            .then(if (border != null) Modifier.border(border, shape) else Modifier),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

@Composable
fun Surface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(0.dp),
    color: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = contentColorFor(color),
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .then(if (shadowElevation > 0.dp) Modifier.shadow(shadowElevation, shape, clip = false) else Modifier)
            .clip(shape)
            .background(color)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

@Composable
fun contentColorFor(backgroundColor: Color): Color {
    val scheme = MaterialTheme.colorScheme
    return when (backgroundColor) {
        scheme.primary -> scheme.onPrimary
        scheme.primaryContainer -> scheme.onPrimaryContainer
        scheme.secondaryContainer -> scheme.onSecondaryContainer
        GroupedSurface.card(MiuixTheme.colorScheme) -> MiuixTheme.colorScheme.onSurfaceContainer
        scheme.surface, scheme.surfaceContainer -> scheme.onSurface
        scheme.surfaceContainerHigh -> scheme.onSurface
        scheme.surfaceContainerHighest -> scheme.onSurface
        scheme.surfaceContainerLow -> scheme.onSurface
        else -> scheme.onSurface
    }
}

data class CardColors(val containerColor: Color, val contentColor: Color)

object CardDefaults {
    @Composable
    fun cardColors(
        containerColor: Color = GroupedSurface.card(MiuixTheme.colorScheme),
        contentColor: Color = MiuixTheme.colorScheme.onSurfaceContainer,
    ) = CardColors(containerColor, contentColor)

    @Composable
    fun cardElevation(
        defaultElevation: Dp = 0.dp,
        pressedElevation: Dp = 0.dp,
        focusedElevation: Dp = 0.dp,
        hoveredElevation: Dp = 0.dp,
        draggedElevation: Dp = 0.dp,
        disabledElevation: Dp = 0.dp,
    ) = defaultElevation
}

@Composable
fun Card(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: CardColors = CardDefaults.cardColors(),
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.containerColor)
            .then(if (border != null) Modifier.border(border, shape) else Modifier),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.contentColor) { content() }
    }
}

@Composable
fun OutlinedCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(shape)
            .border(1.dp, MiuixTheme.colorScheme.dividerLine, shape)
            .background(GroupedSurface.card(MiuixTheme.colorScheme)),
    ) {
        CompositionLocalProvider(LocalContentColor provides MiuixTheme.colorScheme.onSurfaceContainer) { content() }
    }
}

// ---------- ListItem ----------

data class ListItemColors(val containerColor: Color, val contentColor: Color, val supportingColor: Color)

object ListItemDefaults {
    @Composable
    fun colors(
        containerColor: Color = Color.Transparent,
        headlineColor: Color = MaterialTheme.colorScheme.onSurface,
        supportingColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
        leadingIconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
        trailingIconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    ) = ListItemColors(containerColor, headlineColor, supportingColor)

    @Composable
    fun colors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = MaterialTheme.colorScheme.onSurface,
    ) = ListItemColors(containerColor, contentColor, MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun ListItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.colors(),
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (colors.containerColor.alpha > 0f) Modifier.background(colors.containerColor) else Modifier)
            .heightIn(min = if (supportingContent != null) 72.dp else 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingContent != null) {
            CompositionLocalProvider(LocalContentColor provides colors.supportingColor) {
                Box(Modifier.padding(end = 12.dp), contentAlignment = Alignment.Center) { leadingContent() }
            }
        }
        Column(Modifier.weight(1f)) {
            CompositionLocalProvider(
                LocalContentColor provides colors.contentColor,
                LocalTextStyle provides MaterialTheme.typography.bodyLarge,
            ) { headlineContent() }
            if (supportingContent != null) {
                CompositionLocalProvider(LocalContentColor provides colors.supportingColor) {
                    Box(Modifier.padding(top = 2.dp)) {
                        CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodySmall) { supportingContent() }
                    }
                }
            }
        }
        if (trailingContent != null) {
            CompositionLocalProvider(LocalContentColor provides colors.supportingColor) {
                Box(Modifier.padding(start = 12.dp), contentAlignment = Alignment.Center) { trailingContent() }
            }
        }
    }
}

// ---------- Dividers ----------

@Composable
fun HorizontalDivider(
    modifier: Modifier = Modifier,
    thickness: Dp = 1.dp,
    color: Color = MaterialTheme.colorScheme.outlineVariant,
) {
    Box(modifier.fillMaxWidth().height(thickness).background(color))
}

@Composable
fun VerticalDivider(
    modifier: Modifier = Modifier,
    thickness: Dp = 1.dp,
    color: Color = MaterialTheme.colorScheme.outlineVariant,
) {
    Box(modifier.fillMaxHeight().width(thickness).background(color))
}

// ---------- Progress ----------

@Composable
fun CircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 4.dp,
    trackColor: Color = Color.Transparent,
    strokeCap: StrokeCap = StrokeCap.Butt,
    progress: (() -> Float)? = null,
) {
    val transition = rememberInfiniteTransition()
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
    )
    val target = modifier.defaultMinSize(40.dp, 40.dp)
    Canvas(target) {
        val stroke = strokeWidth.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        if (trackColor != Color.Transparent) {
            drawArc(trackColor, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = strokeCap))
        }
        val p = progress?.invoke()
        if (p != null) {
            drawArc(color, -90f, 360f * p.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = strokeCap))
        } else {
            drawArc(color, rotation, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = strokeCap))
        }
    }
}

@Composable
fun LinearProgressIndicator(
    modifier: Modifier = Modifier,
    progress: (() -> Float)? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    strokeCap: StrokeCap = StrokeCap.Butt,
    gapSize: Dp = 0.dp,
    drawStopIndicator: (() -> Unit)? = null,
) {
    val transition = rememberInfiniteTransition()
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
    )
    val p = progress?.invoke()
    Canvas(modifier.fillMaxWidth().height(4.dp)) {
        val radius = 2.dp.toPx()
        val h = 4.dp.toPx()
        drawRoundRect(color = trackColor, cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
        if (p != null) {
            val w = size.width * p.coerceIn(0f, 1f)
            if (w > 0f) drawRoundRect(color = color, size = Size(w, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
        } else {
            val w = size.width * 0.32f
            val x = (size.width + w) * phase - w
            val left = x.coerceIn(-w, size.width)
            val right = (x + w).coerceIn(0f, size.width)
            if (right > left) drawRoundRect(color = color, topLeft = Offset(left, 0f), size = Size(right - left, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
        }
    }
}

// ---------- Badge ----------

@Composable
fun BadgedBox(
    badge: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier) {
        content()
        Box(Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp)) { badge() }
    }
}

@Composable
fun Badge(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.error,
    contentColor: Color = MaterialTheme.colorScheme.onError,
    content: (@Composable () -> Unit)? = null,
) {
    if (content == null) {
        Box(modifier.size(6.dp).clip(CircleShape).background(containerColor))
    } else {
        Row(
            modifier = modifier
                .heightIn(min = 16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(containerColor)
                .padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                val old = LocalTextStyle.current
                CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.labelSmall) { content() }
            }
        }
    }
}

// ---------- Dropdown menu ----------

@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = GroupedSurface.card(MiuixTheme.colorScheme),
    content: @Composable ColumnScope.() -> Unit,
) {
    val alpha = remember { androidx.compose.animation.core.Animatable(if (expanded) 1f else 0f) }
    val scale = remember { androidx.compose.animation.core.Animatable(if (expanded) 1f else 0.94f) }
    var mounted by remember { mutableStateOf(expanded) }
    val motion = com.holyvideo.app.ui.compose.rememberAnimatorScale()
    val duration = if (motion <= 0f) 0 else com.holyvideo.app.shell.MotionPace.tweenMs(140)
    LaunchedEffect(expanded) {
        if (expanded) {
            mounted = true
            if (duration > 0) {
                kotlinx.coroutines.coroutineScope {
                    launch { alpha.animateTo(1f, androidx.compose.animation.core.tween(duration)) }
                    launch { scale.animateTo(1f, androidx.compose.animation.core.tween(duration)) }
                }
            } else {
                alpha.snapTo(1f)
                scale.snapTo(1f)
            }
        } else if (mounted) {
            if (duration > 0) {
                kotlinx.coroutines.coroutineScope {
                    launch { alpha.animateTo(0f, androidx.compose.animation.core.tween(duration)) }
                    launch { scale.animateTo(0.94f, androidx.compose.animation.core.tween(duration)) }
                }
            }
            mounted = false
        }
    }
    if (!expanded && !mounted) return
    val shape = RoundedCornerShape(16.dp)
    androidx.compose.ui.window.Popup(
        onDismissRequest = onDismissRequest,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        Column(
            modifier = modifier
                .graphicsLayer {
                    this.alpha = alpha.value
                    scaleX = scale.value
                    scaleY = scale.value
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
                }
                .widthIn(min = 160.dp, max = 320.dp)
                .heightIn(max = 360.dp)
                .shadow(6.dp, shape)
                .clip(shape)
                .background(containerColor)
                .border(1.dp, MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.6f), shape)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            content = content,
        )
    }
}

@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                Box(Modifier.padding(end = 12.dp)) { leadingIcon() }
            }
        }
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
            LocalTextStyle provides MaterialTheme.typography.bodyLarge,
        ) { Box(Modifier.weight(1f)) { text() } }
        if (trailingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                Box(Modifier.padding(start = 12.dp)) { trailingIcon() }
            }
        }
    }
}

// ---------- Snackbar / Scaffold ----------

enum class SnackbarDuration { Short, Long, Indefinite }
enum class SnackbarResult { Dismissed, ActionPerformed }

class SnackbarData internal constructor(
    val message: String,
    val actionLabel: String?,
    val withDismissAction: Boolean,
    val duration: SnackbarDuration,
    internal val completion: kotlinx.coroutines.CompletableDeferred<SnackbarResult>,
) {
    fun dismiss() {
        activeHost?.dismiss()
    }
    internal var activeHost: SnackbarHostState? = null
    fun performAction() {
        activeHost?.dismiss(SnackbarResult.ActionPerformed)
    }
}

class SnackbarHostState {
    private var current by mutableStateOf<SnackbarData?>(null)
    val currentSnackbarData: SnackbarData?
        get() = current
    private val mutex = Mutex()

    suspend fun showSnackbar(
        message: String,
        actionLabel: String? = null,
        withDismissAction: Boolean = false,
        duration: SnackbarDuration = if (actionLabel == null) SnackbarDuration.Short else SnackbarDuration.Indefinite,
    ): SnackbarResult = mutex.withLock {
        val completion = kotlinx.coroutines.CompletableDeferred<SnackbarResult>()
        val data = SnackbarData(message, actionLabel, withDismissAction, duration, completion).also { it.activeHost = this }
        current = data
        completion.await()
    }

    internal fun dismiss(result: SnackbarResult = SnackbarResult.Dismissed) {
        val data = current ?: return
        current = null
        data.completion.complete(result)
    }
}

@Composable
fun SnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    val data = hostState.currentSnackbarData ?: return
    LaunchedEffect(data) {
        when (data.duration) {
            SnackbarDuration.Short -> {
                delay(4000)
                if (hostState.currentSnackbarData === data) hostState.dismiss()
            }
            SnackbarDuration.Long -> {
                delay(10000)
                if (hostState.currentSnackbarData === data) hostState.dismiss()
            }
            SnackbarDuration.Indefinite -> Unit
        }
    }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.inverseSurface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides colors.inverseOnSurface,
            LocalTextStyle provides MaterialTheme.typography.bodyMedium,
        ) { Text(data.message, Modifier.weight(1f)) }
        if (data.actionLabel != null) {
            TextButton(onClick = { hostState.dismiss(SnackbarResult.ActionPerformed) }) {
                Text(data.actionLabel, color = colors.inversePrimary)
            }
        }
        if (data.withDismissAction) {
            IconButton(onClick = { hostState.dismiss() }, modifier = Modifier.size(36.dp)) {
                Text("×", style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
fun Scaffold(
    modifier: Modifier = Modifier,
    contentWindowInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        content(PaddingValues(0.dp))
        Box(Modifier.align(Alignment.BottomCenter)) { snackbarHost() }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { floatingActionButton() }
    }
}

