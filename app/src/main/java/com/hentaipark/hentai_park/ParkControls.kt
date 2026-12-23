package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.holyvideo.app.leepark.miuix3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.holyvideo.app.leepark.LocalParkBackgroundBackdrop
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.LocalCatalogPageBackdrop
import com.holyvideo.app.ui.compose.catalogPageGlass
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalParkPreferences = staticCompositionLocalOf<ReaderPreferences> { error("Missing Park preferences") }


/** 可选覆盖状态栏高度（px），默认从根窗口读取；便于在 Robolectric 中验证非零状态栏 inset 下顶栏不参与布局增长。 */
internal val LocalParkStatusBarInsetPx = compositionLocalOf<Int?> { null }

/**
 * 发现/收藏/下载根页顶栏的宿主玻璃带：保持各页原有标题、按钮与搜索框结构和功能，
 * 仅把顶栏背景换成宿主 CatalogGlassHeader 同款 GlassPanel 材质，并向状态栏后方延伸，
 * 无 backdrop 或设备不支持 runtime shader 时回退宿主卡片底色。
 *
 * 背景层只做绘制：它按「顶栏高度 + 状态栏高度」测量并整体上移到状态栏后方，
 * 但向父布局报告 0 高度，绝不参与 ParkHeaderGlass 的高度测量；否则在真实设备上
 * 顶栏高度会把状态栏高度再累加进外层 Box，形成每帧增长的反馈循环并把页面主体顶出屏幕。
 */
@Composable
internal fun ParkHeaderGlass(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val backdrop = LocalParkBackgroundBackdrop.current ?: LocalCatalogPageBackdrop.current
    val view = LocalView.current
    val statusBarPx = LocalParkStatusBarInsetPx.current
        ?: ViewCompat.getRootWindowInsets(view)
            ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top
        ?: 0
    var heightPx by remember { mutableIntStateOf(0) }
    val card = GroupedSurface.card(colors)
    val backgroundHeightPx = heightPx + statusBarPx
    Box(modifier.fillMaxWidth().onSizeChanged { heightPx = it.height }) {
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
                    val bgHeight = backgroundHeightPx.coerceAtLeast(0)
                    val placeable = if (width > 0 && bgHeight > 0) {
                        measurable.measure(Constraints.fixed(width, bgHeight))
                    } else {
                        null
                    }
                    // 上报高度 0：背景不占用兄弟/父 Column 的布局空间，只负责向上绘制玻璃。
                    layout(width, 0) {
                        placeable?.place(0, -statusBarPx)
                    }
                }
                .then(
                    if (backdrop != null && isRuntimeShaderSupported()) {
                        Modifier.catalogPageGlass(backdrop)
                    } else {
                        Modifier.background(card)
                    },
                ),
        )
        content()
    }
}

// 仅用于有明确高度的页面或内容区，分页和缩略图保留局部进度。
@Composable
internal fun PageLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(36.dp), strokeWidth = 3.dp)
    }
}

@Composable
internal fun InlineLoading() {
    Box(Modifier.fillMaxWidth().padding(vertical = ParkGap.m), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

@Composable
internal fun RowScope.ParkBarTitle(title: String, modifier: Modifier = Modifier) {
    // 与宿主 HolyPage / GlassTopAppBar 标题同一字阶（Miuix title2），不再叠加旧版衬线字体与额外字重。
    Text(
        title,
        modifier.weight(1f).semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun ParkBackButton(prefs: ReaderPreferences, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(R.drawable.back_action), prefs.tr("返回"))
    }
}

@Composable
internal fun ParkTab(
    label: String, selected: Boolean, enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motionOn = com.holyvideo.app.ui.compose.rememberAnimatorScale() > 0f
    val animMs = if (motionOn) com.holyvideo.app.shell.MotionPace.tweenMs(160) else 0
    val textColor by androidx.compose.animation.animateColorAsState(
        targetValue = when {
            !enabled -> colors.onSurface.copy(alpha = 0.38f)
            selected -> colors.primary
            else -> colors.onSurfaceVariant
        },
        animationSpec = androidx.compose.animation.core.tween(animMs),
        label = "parkTabColor",
    )
    val indicatorWidth by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (selected) 24.dp else 0.dp,
        animationSpec = androidx.compose.animation.core.tween(animMs),
        label = "parkTabIndicator",
    )
    val indicatorAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(animMs),
        label = "parkTabIndicatorAlpha",
    )
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .combinedClickable(enabled = enabled, role = Role.Tab, onClick = onClick, onLongClick = onLongClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, Modifier.padding(horizontal = ParkGap.xs, vertical = ParkGap.s),
            color = textColor,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (indicatorWidth > 0.dp) Box(
            Modifier.align(Alignment.BottomCenter)
                .width(indicatorWidth)
                .height(3.dp)
                .background(colors.primary.copy(alpha = indicatorAlpha), RoundedCornerShape(2.dp)),
        )
    }
}

@Composable
internal fun ParkTool(label: String, icon: Int? = null, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 6.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), null, Modifier.size(17.dp))
            Spacer(Modifier.width(ParkGap.xs))
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun ParkSearchSurface(
    focused: Boolean, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motionOn = com.holyvideo.app.ui.compose.rememberAnimatorScale() > 0f
    val borderColor by androidx.compose.animation.animateColorAsState(
        targetValue = if (focused) colors.primary.copy(alpha = 0.6f) else androidx.compose.ui.graphics.Color.Transparent,
        animationSpec = androidx.compose.animation.core.tween(
            if (motionOn) com.holyvideo.app.shell.MotionPace.tweenMs(160) else 0,
        ),
        label = "parkSearchBorder",
    )
    // 宿主搜索/输入控件：46dp 全圆角胶囊、secondaryContainer 填充，仅聚焦时描主色细边。
    Surface(
        modifier = modifier.heightIn(min = 46.dp), shape = CircleShape,
        color = colors.secondaryContainer,
        border = if (borderColor.alpha > 0.01f) BorderStroke(1.dp, borderColor) else null,
    ) {
        // Row 自身撑到与胶囊相同的 46dp 最小高度并垂直居中，避免外层 Surface 被 heightIn 撑高时内容贴顶偏上。
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
internal fun ParkSearchInput(
    value: String, onValueChange: (String) -> Unit, hint: String,
    modifier: Modifier = Modifier, onSearch: (() -> Unit)? = null,
) {
    val prefs = LocalParkPreferences.current
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val submit = { focus.clearFocus(); onSearch?.invoke(); Unit }
    ParkSearchSurface(focused, modifier.fillMaxWidth()) {
        if (onSearch == null) {
            Icon(painterResource(R.drawable.search_action), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(ParkGap.s))
        }
        BasicTextField(value, onValueChange, Modifier.weight(1f).padding(vertical = 10.dp)
            .semantics { if (value.isNotEmpty()) contentDescription = hint }
            .onFocusChanged { focused = it.isFocused },
            singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            },
        )
        if (value.isNotEmpty()) IconButton(onClick = { onValueChange("") }) {
            Icon(painterResource(R.drawable.close_action), prefs.tr("清空"), Modifier.size(18.dp))
        }
        if (onSearch != null) IconButton(onClick = submit) {
            Icon(painterResource(R.drawable.search_action), prefs.tr("搜索"), Modifier.size(22.dp), tint = colors.primary)
        }
    }
}
