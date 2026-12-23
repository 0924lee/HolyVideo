package com.hentaipark.hentai_park

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import com.holyvideo.app.leepark.miuix3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import com.holyvideo.app.ui.compose.CatalogGlassCard
import com.holyvideo.app.ui.compose.HolySwitch
import com.holyvideo.app.ui.compose.catalogPageSamplesGlass

@Composable
internal fun settingsGroupColor(): Color {
    val palette = MaterialTheme.colorScheme
    return if (palette.surface.luminance() < palette.onSurface.luminance()) {
        palette.surfaceContainer
    } else palette.surfaceContainerLowest
}

// The page owns the outer gutter. Only content without ListItem's own insets needs SettingsInset.
@Composable
internal fun SettingsGroup(
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ParkGap.s)) {
        if (title != null) {
            Text(title, Modifier.padding(start = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)
        }
        // 宿主 CatalogGlassCard：有页面玻璃时是 20dp 玻璃卡片，否则退回 GroupCard（Miuix Card
        // 16dp、surfaceContainer / onSurfaceContainer），与宿主设置卡片同源。
        CatalogGlassCard(Modifier.fillMaxWidth()) { content() }
        if (footer != null) {
            Text(footer, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SettingsDivider() {
    top.yukonga.miuix.kmp.basic.HorizontalDivider(Modifier.padding(horizontal = ParkGap.l))
}

@Composable
internal fun SettingsInset(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = ParkGap.l, vertical = ParkGap.m),
        verticalArrangement = Arrangement.spacedBy(ParkGap.xs), content = content)
}

/**
 * 设置行与宿主 SettingsScreen 的 ToggleRow / NavRow 保持同一套尺寸、字阶、图标与内边距：
 * 24dp 无底图标、body1 标题、footnote1 说明、宿主 HolySwitch 与右侧 chevron。
 */
@Composable
private fun SettingsIcon(icon: Int) {
    Icon(
        painterResource(icon),
        contentDescription = null,
        modifier = Modifier.size(24.dp),
        tint = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
internal fun SettingsSwitch(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    detail: String? = null,
    icon: Int? = null,
    change: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.padding(end = 12.dp)) { SettingsIcon(icon) }
        }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                color = colors.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HolySwitch(
            checked = checked,
            onCheckedChange = if (enabled) change else null,
            enabled = enabled,
        )
    }
}

@Composable
internal fun SettingAction(
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    icon: Int? = null,
    open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = open)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.padding(end = 12.dp)) { SettingsIcon(icon) }
        }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SettingChevron()
    }
}

@Composable
internal fun SettingsSliderLabel(label: String, value: Int) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(
            value.toString(),
            modifier = Modifier.padding(start = 12.dp),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
