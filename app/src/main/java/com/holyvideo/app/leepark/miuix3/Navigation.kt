package com.holyvideo.app.leepark.miuix3

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun NavigationBar(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    tonalElevation: Dp = 0.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth().height(80.dp).background(containerColor),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun RowScope.NavigationBarItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null,
    alwaysShowLabel: Boolean = true,
    colors: NavigationBarItemColors = NavigationBarItemDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) {
    val contentColor = when {
        !enabled -> colors.disabledIconColor
        selected -> colors.selectedIconColor
        else -> colors.unselectedIconColor
    }
    val textColor = when {
        !enabled -> colors.disabledTextColor
        selected -> colors.selectedTextColor
        else -> colors.unselectedTextColor
    }
    Column(
        modifier = modifier.weight(1f).fillMaxHeight()
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 64.dp, height = 32.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) colors.indicatorColor else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { icon() }
        }
        if (label != null && (alwaysShowLabel || selected)) {
            Spacer(Modifier.height(4.dp))
            CompositionLocalProvider(
                LocalContentColor provides textColor,
                LocalTextStyle provides MaterialTheme.typography.labelMedium,
            ) { Box(Modifier.padding(horizontal = 4.dp)) { label() } }
        }
    }
}

data class NavigationBarItemColors(
    val selectedIconColor: Color,
    val selectedTextColor: Color,
    val indicatorColor: Color,
    val unselectedIconColor: Color,
    val unselectedTextColor: Color,
    val disabledIconColor: Color,
    val disabledTextColor: Color,
)

object NavigationBarItemDefaults {
    @Composable
    fun colors(
        selectedIconColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedTextColor: Color = MaterialTheme.colorScheme.onSurface,
        indicatorColor: Color = MaterialTheme.colorScheme.secondaryContainer,
        unselectedIconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
        disabledIconColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        disabledTextColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
    ) = NavigationBarItemColors(
        selectedIconColor, selectedTextColor, indicatorColor,
        unselectedIconColor, unselectedTextColor, disabledIconColor, disabledTextColor,
    )
}

@Composable
fun NavigationRail(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = contentColorFor(containerColor),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxHeight().width(80.dp).background(containerColor).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
fun NavigationRailItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null,
    alwaysShowLabel: Boolean = true,
    colors: NavigationBarItemColors = NavigationBarItemDefaults.colors(),
) {
    val contentColor = when {
        !enabled -> colors.disabledIconColor
        selected -> colors.selectedIconColor
        else -> colors.unselectedIconColor
    }
    val textColor = when {
        !enabled -> colors.disabledTextColor
        selected -> colors.selectedTextColor
        else -> colors.unselectedTextColor
    }
    Column(
        modifier = modifier.width(80.dp).heightIn(min = 64.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 56.dp, height = 32.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) colors.indicatorColor else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { icon() }
        }
        if (label != null && (alwaysShowLabel || selected)) {
            Spacer(Modifier.height(4.dp))
            CompositionLocalProvider(
                LocalContentColor provides textColor,
                LocalTextStyle provides MaterialTheme.typography.labelMedium,
            ) { Box(Modifier.padding(horizontal = 4.dp)) { label() } }
        }
    }
}
