package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.ThemeChoice
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Surface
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
        title = "主题设置",
        extraBottom = extraBottom,
        pageGlass = true,
        glassHeader = true,
        navigationIcon = {
            GlassIconButton(onClick = onBack) {
                Icon(HolyIcons.Back, contentDescription = "返回", tint = colors.onSurface)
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
                    text = "默认",
                    selected = !appearance.customBackground,
                    onClick = {
                        menu = false
                        onAppearance(appearance.copy(customBackground = false))
                    },
                )
                GlassPopupItem(
                    text = "自定义",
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
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            ThemePreview(floating = appearance.floatingBar, frosted = effect.blur || effect.glass)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemeChoice.entries.forEach { choice ->
                val selected = appearance.choice == choice
                Surface(
                    onClick = { onAppearance(appearance.copy(choice = choice)) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = if (selected) colors.onSurface else colors.onSurface.copy(alpha = 0.12f),
                ) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text(
                            when (choice) {
                                ThemeChoice.System -> "跟随系统"
                                ThemeChoice.Light -> "浅色"
                                ThemeChoice.Dark -> "深色"
                            },
                            color = if (selected) colors.surface else colors.onSurface,
                            style = MiuixTheme.textStyles.button,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            "背景",
                            color = colors.onSurface,
                            style = MiuixTheme.textStyles.body1,
                        )
                        Text(
                            "仅用于目录和设置页",
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.body2,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        if (appearance.customBackground) "自定义" else "默认",
                        modifier = Modifier.glassPopupAnchorValue(backgroundAnchor),
                        color = colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
                if (appearance.customBackground) {
                    SettingSliderRow(
                        title = "透明度",
                        summary = "0 默认渐变，100 铺满照片",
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
                    title = "Monet 颜色",
                    summary = effect.monetNote ?: "用系统强调色",
                    checked = appearance.monet,
                    enabled = effect.monetNote == null,
                    icon = HolyIcons.Palette,
                    summaryMaxLines = 1,
                ) { onAppearance(appearance.copy(monet = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = "模糊",
                    summary = effect.blurNote ?: "模糊目录和设置，播放页透出视频",
                    checked = appearance.blur,
                    enabled = effect.blurNote == null,
                    icon = HolyIcons.Blur,
                    summaryMaxLines = 1,
                ) { onAppearance(appearance.copy(blur = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = "迷你底栏",
                    summary = "开启为短胶囊，关闭为宽扁底栏",
                    checked = appearance.floatingBar,
                    icon = HolyIcons.Capsule,
                    summaryMaxLines = 1,
                ) { onAppearance(appearance.copy(floatingBar = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = "液态玻璃",
                    summary = effect.glassNote ?: "折射目录和设置，播放页透出视频",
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
internal fun ThemePreview(floating: Boolean, frosted: Boolean) {
    val colors = MiuixTheme.colorScheme
    Column(
        Modifier
            .width(200.dp)
            .height(268.dp)
            .clip(RoundedCornerShape(28.dp))
            .border(1.dp, colors.dividerLine, RoundedCornerShape(28.dp))
            .background(GroupedSurface.page(colors))
            .padding(14.dp),
    ) {
        Text(
            "HolyVideo",
            color = colors.onBackground,
            style = MiuixTheme.textStyles.footnote1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier
                .padding(top = 10.dp)
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.primaryContainer),
        )
        Box(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(GroupedSurface.card(colors)),
        )
        val bar = GroupedSurface.card(colors)
        val barColor = if (frosted) bar.copy(alpha = 0.72f) else bar
        val shape = CircleShape
        Row(
            Modifier
                .padding(top = 10.dp)
                .padding(horizontal = if (floating) 18.dp else 6.dp)
                .fillMaxWidth()
                .height(if (floating) 28.dp else 22.dp)
                .clip(shape)
                .background(barColor)
                .then(if (frosted) Modifier.border(1.dp, colors.onSurface.copy(alpha = 0.16f), shape) else Modifier),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(3) { index ->
                Box(
                    Modifier
                        .size(if (index == 0) 10.dp else 8.dp)
                        .background(if (index == 0) colors.primary else colors.onSurface.copy(alpha = 0.35f), CircleShape),
                )
            }
        }
    }
}
