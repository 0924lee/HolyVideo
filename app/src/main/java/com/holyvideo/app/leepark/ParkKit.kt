package com.holyvideo.app.leepark

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Miuix 风格页面骨架：状态栏避让 + 56dp 顶栏。 */
@Composable
fun ParkPage(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    ParkIcon("back", colors.onSurface, Modifier.size(24.dp))
                }
            }
            Text(
                title,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = if (onBack != null) 4.dp else 12.dp),
                color = colors.onSurface,
                style = MiuixTheme.textStyles.title2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (actions != null) actions()
        }
        Column(Modifier.fillMaxWidth().weight(1f), content = content)
    }
}

@Composable
fun ParkCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick) else Modifier),
        colors = CardDefaults.defaultColors(
            color = colors.surfaceContainer,
            contentColor = colors.onSurface,
        ),
    ) {
        Column(content = content)
    }
}

@Composable
fun ParkButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = if (primary) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors(),
    ) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ParkTextButton(label: String, onClick: () -> Unit, enabled: Boolean = true, color: Color? = null) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = color ?: colors.primary,
            style = MiuixTheme.textStyles.body2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 仿 Miuix TextField：圆角、容器色底、12dp 内边距，保留 label。 */
@Composable
fun ParkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    maxLines: Int = if (singleLine) 1 else 8,
) {
    val colors = MiuixTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        insideMargin = DpSize(14.dp, 12.dp),
        colors = TextFieldDefaults.textFieldColors(
            backgroundColor = colors.secondaryContainer,
            labelColor = colors.onSecondaryContainer,
            borderColor = colors.secondaryContainer,
        ),
        label = label,
        enabled = enabled,
        singleLine = singleLine,
        maxLines = maxLines,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
    )
}

@Composable
fun ParkChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) colors.primary else colors.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) colors.onPrimary else colors.onSurface,
            style = MiuixTheme.textStyles.body2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ParkSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val offset by animateFloatAsState(if (checked) 1f else 0f, tween(160), label = "park-switch")
    Box(
        modifier
            .width(50.dp)
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(if (checked) colors.primary else colors.surfaceContainerHighest)
            .then(if (onCheckedChange != null) Modifier.clickable { onCheckedChange(!checked) } else Modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(horizontal = 3.dp)
                .offset(x = (24 * offset).dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
fun ParkRow(
    title: String,
    summary: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
                style = MiuixTheme.textStyles.body1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    summary,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) trailing()
        else if (onClick != null) {
            Text("›", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.title3)
        }
    }
}

@Composable
fun ParkSwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    ParkRow(title, summary, enabled = enabled, trailing = {
        ParkSwitch(checked, onCheckedChange, Modifier)
    })
}

@Composable
fun ParkSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp),
        color = MiuixTheme.colorScheme.primary,
        style = MiuixTheme.textStyles.footnote1,
        maxLines = 1,
    )
}

@Composable
fun ParkDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(1.dp)
            .background(MiuixTheme.colorScheme.dividerLine),
    )
}

@Composable
fun ParkSpacer(height: Dp = 8.dp) = Spacer(Modifier.height(height))

/** 自绘封面：远程 URL、本地文件路径或空占位；复用宿主 Coil3 图片管线。 */
@Composable
fun ParkCover(
    source: Any?,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    reloadKey: Any? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    var bitmap by remember(source, reloadKey) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(source, reloadKey) {
        val value: Any? = when (source) {
            null -> null
            is String -> source.takeIf { it.isNotBlank() }?.let {
                if (it.startsWith("/") && !it.contains("://")) java.io.File(it) else it
            }
            else -> source
        } ?: return@LaunchedEffect
        bitmap = null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                SingletonImageLoader.get(context).execute(
                    ImageRequest.Builder(context)
                        .data(value)
                        .size(640)
                        .allowHardware(false)
                        .build(),
                ).image?.asDrawable(context.resources)
            }.getOrNull()
        }
        val loaded = (result as? BitmapDrawable)?.bitmap
        if (loaded != null) bitmap = loaded.asImageBitmap()
    }
    Box(
        modifier.background(MiuixTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        } else if (placeholder.isNotBlank()) {
            Text(
                placeholder.take(1),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.title2,
            )
        }
    }
}

/** 本地已加载页面（Rust PageImage.path()）。 */
@Composable
fun ParkLocalImage(
    path: String?,
    modifier: Modifier = Modifier,
    reloadKey: Any? = null,
    contentScale: ContentScale = ContentScale.Fit,
) {
    ParkCover(
        path?.let { if (it.isNotBlank()) java.io.File(it) else null },
        modifier,
        reloadKey = reloadKey,
        contentScale = contentScale,
    )
}

@Composable
fun ParkLoading(message: String = "加载中…", modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
    }
}

@Composable
fun ParkEmpty(message: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            message,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun ParkError(message: String, onRetry: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            message,
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.body1,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            ParkButton("重试", onRetry, Modifier.width(140.dp))
        }
    }
}

/** 轻量底部面板（Miuix 卡片风格）：用于选集、筛选、操作菜单。 */
@Composable
fun ParkBottomSheet(
    show: Boolean,
    onDismiss: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!show) return
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(onClick = onDismiss),
    )
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            colors = CardDefaults.defaultColors(
                color = MiuixTheme.colorScheme.surfaceContainer,
                contentColor = MiuixTheme.colorScheme.onSurface,
            ),
        ) {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(16.dp)) {
                if (title != null) {
                    Text(
                        title,
                        modifier = Modifier.padding(bottom = 8.dp),
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.title4,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                content()
            }
        }
    }
}

@Composable
fun ParkDialog(
    title: String,
    message: String,
    confirm: String,
    dismiss: String? = "取消",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(
                color = MiuixTheme.colorScheme.surfaceContainer,
                contentColor = MiuixTheme.colorScheme.onSurface,
            ),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(title, color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.title4)
                Text(
                    message,
                    modifier = Modifier.padding(top = 8.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dismiss != null) {
                        ParkTextButton(dismiss, onDismiss, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    ParkTextButton(confirm, onConfirm)
                }
            }
        }
    }
}

@Composable
fun ParkInlineText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MiuixTheme.colorScheme.onSurface,
    style: TextStyle = MiuixTheme.textStyles.body2,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign = TextAlign.Start,
) {
    Text(text, modifier = modifier, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = textAlign)
}

/** 自绘线性图标（避免依赖额外图标库的版本差异，线条粗细与 Miuix 图标对齐）。 */
@Composable
fun ParkIcon(kind: String, tint: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Canvas(modifier) {
        val s = size.minDimension
        val stroke = s * 0.095f
        fun p(x: Float, y: Float) = Offset(s * x, s * y)
        val line = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun seg(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth = stroke, cap = StrokeCap.Round)
        when (kind) {
            "back" -> {
                seg(0.62f, 0.20f, 0.34f, 0.50f); seg(0.34f, 0.50f, 0.62f, 0.80f)
            }
            "chevron" -> {
                seg(0.36f, 0.20f, 0.66f, 0.50f); seg(0.66f, 0.50f, 0.36f, 0.80f)
            }
            "close" -> { seg(0.22f, 0.22f, 0.78f, 0.78f); seg(0.78f, 0.22f, 0.22f, 0.78f) }
            "check" -> { seg(0.20f, 0.52f, 0.42f, 0.74f); seg(0.42f, 0.74f, 0.82f, 0.28f) }
            "search", "discover" -> {
                drawCircle(tint, s * 0.27f, p(0.44f, 0.44f), style = line)
                seg(0.64f, 0.64f, 0.84f, 0.84f)
            }
            "favorite" -> {
                val path = Path().apply {
                    moveTo(s * 0.50f, s * 0.28f)
                    cubicTo(s * 0.32f, s * 0.12f, s * 0.12f, s * 0.34f, s * 0.50f, s * 0.84f)
                    cubicTo(s * 0.88f, s * 0.34f, s * 0.68f, s * 0.12f, s * 0.50f, s * 0.28f)
                }
                if (filled) drawPath(path, tint) else drawPath(path, tint, style = line)
            }
            "download" -> {
                seg(0.50f, 0.16f, 0.50f, 0.66f)
                seg(0.30f, 0.46f, 0.50f, 0.66f); seg(0.70f, 0.46f, 0.50f, 0.66f)
                seg(0.20f, 0.84f, 0.80f, 0.84f)
            }
            "profile" -> {
                drawCircle(tint, s * 0.17f, p(0.50f, 0.32f), style = line)
                val path = Path().apply {
                    moveTo(s * 0.18f, s * 0.82f)
                    cubicTo(s * 0.18f, s * 0.54f, s * 0.82f, s * 0.54f, s * 0.82f, s * 0.82f)
                }
                drawPath(path, tint, style = line)
            }
            "play" -> {
                val path = Path().apply { moveTo(s * 0.32f, s * 0.20f); lineTo(s * 0.82f, s * 0.50f); lineTo(s * 0.32f, s * 0.80f); close() }
                drawPath(path, tint)
            }
            "pause" -> {
                drawRoundRect(tint, p(0.28f, 0.20f), Size(s * 0.14f, s * 0.60f), CornerRadius(s * 0.05f))
                drawRoundRect(tint, p(0.58f, 0.20f), Size(s * 0.14f, s * 0.60f), CornerRadius(s * 0.05f))
            }
            "fullscreen" -> {
                seg(0.16f, 0.38f, 0.16f, 0.16f); seg(0.16f, 0.16f, 0.38f, 0.16f)
                seg(0.84f, 0.38f, 0.84f, 0.16f); seg(0.84f, 0.16f, 0.62f, 0.16f)
                seg(0.16f, 0.62f, 0.16f, 0.84f); seg(0.16f, 0.84f, 0.38f, 0.84f)
                seg(0.84f, 0.62f, 0.84f, 0.84f); seg(0.84f, 0.84f, 0.62f, 0.84f)
            }
            "more" -> {
                drawCircle(tint, s * 0.075f, p(0.22f, 0.50f))
                drawCircle(tint, s * 0.075f, p(0.50f, 0.50f))
                drawCircle(tint, s * 0.075f, p(0.78f, 0.50f))
            }
            "list" -> {
                seg(0.18f, 0.28f, 0.82f, 0.28f); seg(0.18f, 0.50f, 0.82f, 0.50f); seg(0.18f, 0.72f, 0.82f, 0.72f)
            }
            "gear" -> {
                drawCircle(tint, s * 0.26f, p(0.50f, 0.50f), style = line)
                drawCircle(tint, s * 0.09f, p(0.50f, 0.50f))
                for (i in 0 until 8) {
                    val angle = Math.toRadians(i * 45.0)
                    val dx = kotlin.math.cos(angle).toFloat(); val dy = kotlin.math.sin(angle).toFloat()
                    seg(0.50f + dx * 0.38f, 0.50f + dy * 0.38f, 0.50f + dx * 0.48f, 0.50f + dy * 0.48f)
                }
            }
            "history" -> {
                drawCircle(tint, s * 0.30f, p(0.50f, 0.52f), style = line)
                seg(0.50f, 0.34f, 0.50f, 0.54f); seg(0.50f, 0.54f, 0.64f, 0.64f)
            }
            "audio" -> {
                seg(0.38f, 0.72f, 0.38f, 0.24f)
                val path = Path().apply { moveTo(s * 0.38f, s * 0.24f); lineTo(s * 0.78f, s * 0.16f); lineTo(s * 0.78f, s * 0.62f) }
                drawPath(path, tint, style = line)
                drawCircle(tint, s * 0.10f, p(0.28f, 0.74f))
                drawCircle(tint, s * 0.10f, p(0.68f, 0.64f))
            }
            "game" -> {
                drawRoundRect(tint, p(0.12f, 0.32f), Size(s * 0.76f, s * 0.40f), CornerRadius(s * 0.18f), style = line)
                seg(0.32f, 0.52f, 0.48f, 0.52f); seg(0.40f, 0.42f, 0.40f, 0.62f)
                drawCircle(tint, s * 0.05f, p(0.64f, 0.48f)); drawCircle(tint, s * 0.05f, p(0.72f, 0.58f))
            }
            "image" -> {
                drawRoundRect(tint, p(0.16f, 0.20f), Size(s * 0.68f, s * 0.60f), CornerRadius(s * 0.08f), style = line)
                drawCircle(tint, s * 0.055f, p(0.36f, 0.38f))
                val path = Path().apply { moveTo(s * 0.24f, s * 0.72f); lineTo(s * 0.44f, s * 0.50f); lineTo(s * 0.58f, s * 0.64f); lineTo(s * 0.68f, s * 0.56f); lineTo(s * 0.80f, s * 0.72f) }
                drawPath(path, tint, style = line)
            }
            "book" -> {
                drawRoundRect(tint, p(0.18f, 0.16f), Size(s * 0.64f, s * 0.68f), CornerRadius(s * 0.08f), style = line)
                seg(0.50f, 0.16f, 0.50f, 0.84f)
            }
            "web" -> {
                drawCircle(tint, s * 0.32f, p(0.50f, 0.50f), style = line)
                seg(0.18f, 0.50f, 0.82f, 0.50f)
                val path = Path().apply { moveTo(s * 0.50f, s * 0.18f); cubicTo(s * 0.22f, s * 0.42f, s * 0.22f, s * 0.58f, s * 0.50f, s * 0.82f); cubicTo(s * 0.78f, s * 0.58f, s * 0.78f, s * 0.42f, s * 0.50f, s * 0.18f) }
                drawPath(path, tint, style = line)
            }
            "tavern" -> {
                drawCircle(tint, s * 0.30f, p(0.50f, 0.50f), style = line)
                drawCircle(tint, s * 0.07f, p(0.40f, 0.44f)); drawCircle(tint, s * 0.07f, p(0.60f, 0.44f))
                seg(0.38f, 0.62f, 0.62f, 0.62f)
            }
            "migration" -> {
                seg(0.18f, 0.38f, 0.78f, 0.38f); seg(0.78f, 0.38f, 0.60f, 0.22f)
                seg(0.82f, 0.62f, 0.22f, 0.62f); seg(0.22f, 0.62f, 0.40f, 0.78f)
            }
            else -> drawCircle(tint, s * 0.26f, p(0.50f, 0.50f), style = line)
        }
    }
}

/** 悬浮胶囊底栏：对齐宿主 FloatingBarSpec（高 64、内边距 4、滑块 56、侧留白 28、底边距 8）。 */
@Composable
fun ParkFloatingBar(
    items: List<Pair<String, String>>,
    selected: Int,
    badges: List<Int> = emptyList(),
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 28.dp, end = 28.dp, bottom = 8.dp)
            .height(64.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(colors.surfaceContainer)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, (label, icon) ->
            val active = selected == index
            Box(
                Modifier
                    .weight(1f)
                    .height(56.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(if (active) colors.secondaryContainer else Color.Transparent)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box {
                        ParkIcon(
                            icon,
                            if (active) colors.primary else colors.onSurfaceVariantSummary,
                            Modifier.size(23.dp),
                            filled = active && icon == "favorite",
                        )
                        val badge = badges.getOrNull(index) ?: 0
                        if (badge > 0) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 8.dp, y = (-5).dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.error)
                                    .padding(horizontal = 4.dp),
                            ) {
                                Text(
                                    if (badge > 99) "99+" else badge.toString(),
                                    color = Color.White,
                                    style = TextStyle(fontSize = 9.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Text(
                        label,
                        modifier = Modifier.padding(top = 1.dp),
                        color = if (active) colors.primary else colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote2,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 轻量圆角信息徽标。 */
@Composable
fun ParkBadge(text: String, color: Color = MiuixTheme.colorScheme.primary, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text, color = color, style = MiuixTheme.textStyles.footnote2, maxLines = 1)
    }
}

@Composable
fun ParkFilledSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
) = ParkSwitchRow(title, summary, checked, onCheckedChange = onCheckedChange)
