package com.holyvideo.app.ui.compose

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.ThemeChoice
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ThemeScreen(
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
    onBack: () -> Unit,
    extraBottom: Dp = 0.dp,
) {
    HolyPage(title = "主题设置", onBack = onBack, extraBottom = extraBottom, pageGlass = true) {
        ThemeSettingsBody(appearance, onAppearance)
    }
}

@Composable
internal fun ThemeSettingsBody(
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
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
                ToggleRow(
                    title = "Monet 颜色",
                    summary = effect.monetNote ?: "用系统强调色",
                    checked = appearance.monet,
                    enabled = effect.monetNote == null,
                    icon = HolyIcons.Palette,
                ) { onAppearance(appearance.copy(monet = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = "模糊",
                    summary = effect.blurNote ?: "资源和设置模糊底栏后面的页面。播放页是深色玻璃外观，透出视频，不折射画面",
                    checked = appearance.blur,
                    enabled = effect.blurNote == null,
                    icon = HolyIcons.Blur,
                ) { onAppearance(appearance.copy(blur = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = "悬浮底栏",
                    summary = "底栏收成圆角胶囊",
                    checked = appearance.floatingBar,
                    icon = HolyIcons.Capsule,
                ) { onAppearance(appearance.copy(floatingBar = it)) }
            }
            CatalogGlassCard {
                ToggleRow(
                    title = "液态玻璃",
                    summary = effect.glassNote ?: "资源和设置折射底栏后面的页面。播放页是深色玻璃外观，透出视频，不折射画面",
                    checked = appearance.liquidGlass,
                    enabled = effect.glassNote == null,
                    icon = HolyIcons.Droplet,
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
        val shape = if (floating) RoundedCornerShape(20.dp) else RoundedCornerShape(8.dp)
        Row(
            Modifier
                .padding(top = 10.dp)
                .padding(horizontal = if (floating) 18.dp else 0.dp)
                .fillMaxWidth()
                .height(28.dp)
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
