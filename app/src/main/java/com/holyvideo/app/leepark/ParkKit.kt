package com.holyvideo.app.leepark

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import kotlin.math.abs

/** 页面与卡片层次：与宿主 GroupedSurface 一致，浅色/暗黑/莫奈取色均跟随 MiuixTheme。 */
object ParkSurfaces {
    fun page(scheme: Colors): Color = separated(scheme.background, scheme.surfaceContainer)

    fun card(scheme: Colors): Color = scheme.surfaceContainer

    private fun separated(page: Color, card: Color): Color {
        return if (distance(page, card) >= MIN_DISTANCE) page else stepAway(card)
    }

    private fun distance(a: Color, b: Color): Float =
        abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    private fun stepAway(card: Color): Color {
        val light = card.red + card.green + card.blue > 1.5f
        val delta = if (light) -0.06f else 0.09f
        return Color(
            red = (card.red + delta).coerceIn(0f, 1f),
            green = (card.green + delta).coerceIn(0f, 1f),
            blue = (card.blue + delta).coerceIn(0f, 1f),
            alpha = card.alpha,
        )
    }

    private const val MIN_DISTANCE = 0.06f
}

/** Miuix 标准顶栏页面骨架：SmallTopAppBar（自带顶部系统栏 insets）+ 内容列。 */
@Composable
fun ParkPage(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    scrollBehavior: ScrollBehavior? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val pageColor = ParkSurfaces.page(colors)
    val defaultBehavior = MiuixScrollBehavior()
    val behavior = scrollBehavior ?: defaultBehavior
    Column(
        Modifier
            .fillMaxSize()
            .background(pageColor),
    ) {
        SmallTopAppBar(
            title = title,
            color = pageColor,
            titleColor = colors.onSurface,
            navigationIcon = {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        ParkIcon("back", colors.onSurface, Modifier.size(22.dp))
                    }
                }
            },
            actions = {
                if (actions != null) actions()
            },
            scrollBehavior = behavior,
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).nestedScroll(behavior.nestedScrollConnection),
            content = content,
        )
    }
}

@Composable
fun ParkCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val cardColors = CardDefaults.defaultColors(
        color = ParkSurfaces.card(colors),
        contentColor = colors.onSurface,
    )
    if (onClick != null) {
        Card(
            modifier = modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(0.dp),
            colors = cardColors,
            onClick = onClick,
        ) { content() }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(0.dp),
            colors = cardColors,
        ) { content() }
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

/** Miuix TextButton（透明底适配顶栏/行内紧凑操作，保留文字按钮语义与禁用色）。 */
@Composable
fun ParkTextButton(label: String, onClick: () -> Unit, enabled: Boolean = true, color: Color? = null) {
    val colors = MiuixTheme.colorScheme
    val textColor = color ?: colors.primary
    TextButton(
        text = label,
        onClick = onClick,
        enabled = enabled,
        cornerRadius = 12.dp,
        minWidth = 0.dp,
        minHeight = 36.dp,
        colors = ButtonDefaults.textButtonColors(
            color = Color.Transparent,
            disabledColor = Color.Transparent,
            textColor = textColor,
            disabledTextColor = textColor.copy(alpha = 0.38f),
        ),
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        textStyle = MiuixTheme.textStyles.body2,
    )
}

/** Miuix TextField（0.9.5-rc06 标准输入框，标签/颜色/圆角走主题 token）。 */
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

/** Miuix TextButton 胶囊筛选标签。 */
@Composable
fun ParkChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    TextButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        cornerRadius = 999.dp,
        minWidth = 0.dp,
        minHeight = 32.dp,
        colors = ButtonDefaults.textButtonColors(
            color = if (selected) colors.primary else colors.surfaceContainer,
            disabledColor = colors.surfaceContainer,
            textColor = if (selected) colors.onPrimary else colors.onSurface,
            disabledTextColor = colors.onSurfaceVariantSummary,
        ),
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        textStyle = MiuixTheme.textStyles.body2,
    )
}

/** Miuix Switch 标准开关。 */
@Composable
fun ParkSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = onCheckedChange != null,
    )
}

/** 兼容现有调用的 Miuix 行：点击行优先 ArrowPreference（含组件自带箭头），自定义尾部走 BasicComponent。 */
@Composable
fun ParkRow(
    title: String,
    summary: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val t = trailing
    if (t == null && onClick != null) {
        ArrowPreference(title = title, summary = summary, onClick = onClick, enabled = enabled)
    } else {
        val endActions: (@Composable RowScope.() -> Unit)? = when {
            t != null -> ({ t() })
            onClick != null -> ({
                Text("›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.title3)
            })
            else -> null
        }
        BasicComponent(
            title = title,
            summary = summary,
            onClick = onClick,
            enabled = enabled,
            endActions = endActions,
        )
    }
}

@Composable
fun ParkSwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    SwitchPreference(
        checked = checked,
        onCheckedChange = onCheckedChange,
        title = title,
        summary = summary,
        enabled = enabled,
        modifier = modifier,
    )
}

/** Miuix WindowDropdownPreference 下拉选择行。 */
@Composable
fun ParkDropdownRow(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    summary: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onSelectedIndexChange: (Int) -> Unit,
) {
    if (items.isEmpty()) return
    WindowDropdownPreference(
        items = items,
        selectedIndex = selectedIndex.coerceIn(0, items.lastIndex),
        title = title,
        modifier = modifier,
        summary = summary,
        enabled = enabled,
        onSelectedIndexChange = onSelectedIndexChange,
    )
}

/** Miuix CheckboxPreference 复选行。 */
@Composable
fun ParkCheckboxRow(
    title: String,
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    summary: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    CheckboxPreference(
        title = title,
        checked = checked,
        onCheckedChange = onCheckedChange,
        summary = summary,
        enabled = enabled,
        modifier = modifier,
    )
}

/** Miuix Slider 标准滑块。 */
@Composable
fun ParkSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    Slider(
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/** Miuix TabRow 标准标签页。 */
@Composable
fun ParkTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    TabRow(
        tabs = tabs,
        selectedTabIndex = selectedIndex.coerceIn(0, tabs.lastIndex),
        onTabSelected = onSelected,
        modifier = modifier,
    )
}

@Composable
fun ParkSectionTitle(text: String, modifier: Modifier = Modifier) {
    SmallTitle(
        text = text,
        modifier = modifier,
        textColor = MiuixTheme.colorScheme.primary,
        insideMargin = PaddingValues(start = 4.dp, top = 14.dp, end = 4.dp, bottom = 6.dp),
    )
}

@Composable
fun ParkDivider() {
    HorizontalDivider(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        thickness = 1.dp,
        color = MiuixTheme.colorScheme.dividerLine,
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(size = 28.dp)
            Spacer(Modifier.height(10.dp))
            Text(message, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
        }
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

/**
 * Miuix OverlayBottomSheet：挂在根 Scaffold 的 Miuix popup host 上（ParkShell 提供），
 * 调用方必须保持组件常驻并用 [show] 切换，这样退出动画与遮罩回收才能完整播放。
 */
@Composable
fun ParkBottomSheet(
    show: Boolean,
    onDismiss: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    OverlayBottomSheet(
        show = show,
        title = title,
        onDismissRequest = onDismiss,
        insideMargin = DpSize(16.dp, 8.dp),
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp), content = content)
    }
}

/**
 * Miuix OverlayDialog：同样依赖根 Scaffold popup host；调用方保持常驻，
 * 用 [show] 切换，避免条件挂载截断退出动画。
 */
@Composable
fun ParkDialog(
    title: String,
    message: String,
    confirm: String,
    dismiss: String? = "取消",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    show: Boolean = true,
) {
    OverlayDialog(
        show = show,
        title = title,
        summary = message,
        onDismissRequest = onDismiss,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dismiss != null) {
                TextButton(
                    text = dismiss,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(),
                )
            }
            TextButton(
                text = confirm,
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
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
            "lock" -> {
                drawRoundRect(tint, p(0.24f, 0.44f), Size(s * 0.52f, s * 0.38f), CornerRadius(s * 0.07f), style = line)
                drawArc(tint, 180f, 180f, false, p(0.34f, 0.26f), Size(s * 0.32f, s * 0.36f), style = line)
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
