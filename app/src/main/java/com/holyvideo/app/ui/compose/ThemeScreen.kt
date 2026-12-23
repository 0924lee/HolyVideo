package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.ThemeChoice
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.glassPopupAnchorRow
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ThemeScreen(
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
    onBack: () -> Unit,
    extraBottom: Dp = 0.dp,
    onPickBackground: () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    var anchorBounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()
    val colors = MiuixTheme.colorScheme
    HolyPage(
        title = hostTr("主题设置"),
        extraBottom = extraBottom,
        pageGlass = true,
        glassHeader = true,
        navigationIcon = {
            GlassIconButton(onClick = onBack) {
                Icon(HolyIcons.Back, contentDescription = hostTr("返回"), tint = colors.onSurface)
            }
        },
        pageOverlay = {
            GlassDropdownPopup(
                show = menu,
                onDismissRequest = { menu = false },
                anchorBounds = anchorBounds,
                anchor = anchor,
                backdrop = LocalCatalogPageBackdrop.current,
                sizing = GlassPopupSizing(minWidth = 112.dp),
            ) {
                GlassPopupItem(
                    text = hostTr("默认"),
                    selected = !appearance.customBackground,
                    onClick = {
                        menu = false
                        onAppearance(appearance.copy(customBackground = false))
                    },
                )
                GlassPopupItem(
                    text = hostTr("自定义"),
                    selected = appearance.customBackground,
                    onClick = {
                        menu = false
                        onPickBackground()
                    },
                )
            }
        },
    ) {
        ThemeSettingsBody(
            appearance = appearance,
            onAppearance = onAppearance,
            backgroundAnchor = anchor,
            onBackgroundBounds = { anchorBounds = it },
            onOpenBackground = { menu = true },
        )
    }
}

@Composable
internal fun ThemeSettingsBody(
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
    backgroundAnchor: GlassPopupAnchor = rememberGlassPopupAnchor(),
    onBackgroundBounds: (Rect) -> Unit = {},
    onOpenBackground: () -> Unit = {},
) {
    val effect = AppearancePolicy.effective(appearance, Build.VERSION.SDK_INT)
    val colors = MiuixTheme.colorScheme
    val followSystem = appearance.choice == ThemeChoice.System
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (appearance.choice) {
        ThemeChoice.Dark -> true
        ThemeChoice.Light -> false
        ThemeChoice.System -> systemDark
    }
    Column(Modifier.fillMaxWidth()) {
        ThemeModePreviews(
            effectiveDark = effectiveDark,
            onSelectLight = { onAppearance(appearance.copy(choice = ThemeChoice.Light)) },
            onSelectDark = { onAppearance(appearance.copy(choice = ThemeChoice.Dark)) },
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CatalogGlassCard {
                ToggleRow(
                    title = hostTr("跟随系统"),
                    summary = "",
                    checked = followSystem,
                    icon = HolyIcons.Sun,
                    summaryMaxLines = 1,
                ) { follow ->
                    val next = if (follow) {
                        ThemeChoice.System
                    } else if (systemDark) {
                        ThemeChoice.Dark
                    } else {
                        ThemeChoice.Light
                    }
                    onAppearance(appearance.copy(choice = next))
                }
            }
            CatalogGlassCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .glassPopupAnchorRow(backgroundAnchor)
                        .onGloballyPositioned { onBackgroundBounds(it.boundsInWindow()) }
                        .clickable(onClick = onOpenBackground)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(HolyIcons.Frame, contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.onSurface)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            hostTr("背景"),
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.body1,
                        )
                        Text(
                            hostTr("仅用于目录和设置页"),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.body2,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        if (appearance.customBackground) hostTr("自定义") else hostTr("默认"),
                        modifier = Modifier.glassPopupAnchorValue(backgroundAnchor),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
                if (appearance.customBackground) {
                    SettingSliderRow(
                        title = hostTr("透明度"),
                        summary = hostTr("0 默认渐变，100 铺满照片"),
                        summaryMaxLines = 1,
                        value = appearance.backgroundOpacity.coerceIn(0, 100).toString(),
                        icon = HolyIcons.Frame,
                        index = appearance.backgroundOpacity.coerceIn(0, 100),
                        count = 101,
                        ticks = false,
                        onIndex = { next ->
                            if (next != appearance.backgroundOpacity) {
                                onAppearance(appearance.copy(backgroundOpacity = next))
                            }
                        },
                    )
                }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = hostTr("Monet 颜色"),
                    summary = hostTr(effect.monetNote ?: hostTr("用系统强调色")),
                    checked = appearance.monet,
                    enabled = effect.monetNote == null,
                    icon = HolyIcons.Palette,
                    summaryMaxLines = 1,
                ) { onAppearance(appearance.copy(monet = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = hostTr("模糊"),
                    summary = hostTr(effect.blurNote ?: hostTr("模糊目录和设置，播放页透出视频")),
                    checked = appearance.blur,
                    enabled = effect.blurNote == null,
                    icon = HolyIcons.Blur,
                    summaryMaxLines = 1,
                ) { onAppearance(appearance.copy(blur = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = hostTr("迷你底栏"),
                    summary = hostTr("开启为短胶囊，关闭为宽扁底栏"),
                    checked = appearance.floatingBar,
                    icon = HolyIcons.Capsule,
                    summaryMaxLines = 1,
                ) { onAppearance(appearance.copy(floatingBar = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = hostTr("液态玻璃"),
                    summary = hostTr(effect.glassNote ?: hostTr("折射目录和设置，播放页透出视频")),
                    checked = appearance.liquidGlass,
                    enabled = effect.glassNote == null,
                    icon = HolyIcons.Droplet,
                    summaryMaxLines = 1,
                ) { onAppearance(appearance.copy(liquidGlass = it)) }
            }
        }
    }
}

@Composable
internal fun ThemeModePreviews(
    effectiveDark: Boolean,
    onSelectLight: () -> Unit,
    onSelectDark: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 12.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ThemeModeCard(
            title = hostTr("浅色"),
            dark = false,
            selected = !effectiveDark,
            onClick = onSelectLight,
            modifier = Modifier.weight(1f),
        )
        ThemeModeCard(
            title = hostTr("深色"),
            dark = true,
            selected = effectiveDark,
            onClick = onSelectDark,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun ThemeModeCard(
    title: String,
    dark: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MiuixTheme.colorScheme.primary
    val colors = MiuixTheme.colorScheme
    Column(
        modifier
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ThemeModeIllustration(
            dark = dark,
            modifier = Modifier
                .fillMaxWidth()
                .border(3.dp, if (selected) accent else Color.Transparent, RoundedCornerShape(26.dp))
                .padding(6.dp)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp)),
        )
        Text(
            title,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            color = if (selected) accent else colors.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 独立绘制的浅色/深色示意块。观感参考常见主题页的两块面板示意，
 * 几何用固定比例手写，不复用其他项目的源码或资源。
 */
@Composable
internal fun ThemeModeIllustration(
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val gradient = remember {
        Brush.verticalGradient(listOf(Color(0xFF406EFF), Color(0xFF55B9FA)))
    }
    val panelColor = if (dark) Color.Black.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.2f)
    val lineColor = if (dark) Color.White.copy(alpha = 0.35f) else Color(0xFF285ABC).copy(alpha = 0.6f)
    Canvas(modifier = modifier.background(gradient)) {
        val unitX = size.width / 680f
        val unitY = size.height / 680f
        val cornerUnit = minOf(unitX, unitY)
        repeat(2) { panel ->
            val top = 148f + 208f * panel
            drawRoundRect(
                color = panelColor,
                topLeft = Offset(48f * unitX, top * unitY),
                size = Size(584f * unitX, 176f * unitY),
                cornerRadius = CornerRadius(44f * cornerUnit),
            )
            repeat(2) { line ->
                drawRoundRect(
                    color = lineColor,
                    topLeft = Offset(112f * unitX, (top + 52f + 48f * line) * unitY),
                    size = Size((if (line == 0) 460f else 312f) * unitX, 24f * unitY),
                    cornerRadius = CornerRadius(12f * cornerUnit),
                )
            }
        }
    }
}
