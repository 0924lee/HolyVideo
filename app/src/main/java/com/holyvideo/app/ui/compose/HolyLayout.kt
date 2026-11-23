package com.holyvideo.app.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object HolyIcons {
    val Back: ImageVector = ImageVector.Builder(
        name = "Back",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(15.4f, 7.4f)
            lineTo(14f, 6f)
            lineTo(8f, 12f)
            lineTo(14f, 18f)
            lineTo(15.4f, 16.6f)
            lineTo(10.8f, 12f)
            close()
        }
    }.build()

    // Triangle centroid sits on the 24px center. Height matches the gear's ink.
    val Play: ImageVector = icon("Play") {
        moveTo(7f, 3f)
        lineTo(7f, 21f)
        lineTo(22f, 12f)
        close()
    }
    val Resources: ImageVector = icon("Resources") {
        moveTo(2.8f, 3.2f)
        lineTo(9f, 3.2f)
        lineTo(10.8f, 5.4f)
        lineTo(21.2f, 5.4f)
        lineTo(21.2f, 20.6f)
        lineTo(2.8f, 20.6f)
        close()
    }
    val Chevron: ImageVector = icon("Chevron") {
        moveTo(8.6f, 7.4f)
        lineTo(10f, 6f)
        lineTo(16f, 12f)
        lineTo(10f, 18f)
        lineTo(8.6f, 16.6f)
        lineTo(13.2f, 12f)
        close()
    }
    // Apache-2.0 Material Icons settings glyph.
    val Settings: ImageVector = ImageVector.Builder("Settings", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M19.14,12.94c0.04,-0.31 0.06,-0.63 0.06,-0.94c0,-0.31 -0.02,-0.63 -0.06,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.82,11.69 4.82,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z",
            ).toNodes(),
            fill = SolidColor(Color.Black),
        )
    }.build()
    val Palette: ImageVector = ImageVector.Builder("Palette", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            disc(12f, 12f, 9f)
            disc(8.2f, 9.2f, 1.35f)
            disc(12.4f, 7.4f, 1.35f)
            disc(15.6f, 10.6f, 1.35f)
            disc(9.4f, 14.6f, 1.35f)
        }
    }.build()

    private fun icon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector {
        return ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black), pathBuilder = block)
        }.build()
    }
}

private fun androidx.compose.ui.graphics.vector.PathBuilder.disc(cx: Float, cy: Float, r: Float) {
    moveTo(cx, cy - r)
    arcTo(r, r, 0f, true, true, cx, cy + r)
    arcTo(r, r, 0f, true, true, cx, cy - r)
    close()
}

internal data class GlyphInk(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/** Bounds of the drawn ink, including curve control points. */
internal fun glyphInk(icon: ImageVector): GlyphInk {
    var left = Float.POSITIVE_INFINITY
    var top = Float.POSITIVE_INFINITY
    var right = Float.NEGATIVE_INFINITY
    var bottom = Float.NEGATIVE_INFINITY
    var cx = 0f
    var cy = 0f
    var sx = 0f
    var sy = 0f
    fun mark(x: Float, y: Float) {
        if (x < left) left = x
        if (y < top) top = y
        if (x > right) right = x
        if (y > bottom) bottom = y
        cx = x
        cy = y
    }
    fun walk(node: VectorNode) {
        when (node) {
            is VectorGroup -> node.forEach(::walk)
            is VectorPath -> node.pathData.forEach { command ->
                when (command) {
                    is PathNode.MoveTo -> {
                        mark(command.x, command.y)
                        sx = command.x
                        sy = command.y
                    }
                    is PathNode.RelativeMoveTo -> {
                        mark(cx + command.dx, cy + command.dy)
                        sx = cx
                        sy = cy
                    }
                    is PathNode.LineTo -> mark(command.x, command.y)
                    is PathNode.RelativeLineTo -> mark(cx + command.dx, cy + command.dy)
                    is PathNode.HorizontalTo -> mark(command.x, cy)
                    is PathNode.RelativeHorizontalTo -> mark(cx + command.dx, cy)
                    is PathNode.VerticalTo -> mark(cx, command.y)
                    is PathNode.RelativeVerticalTo -> mark(cx, cy + command.dy)
                    is PathNode.CurveTo -> {
                        mark(command.x1, command.y1)
                        mark(command.x2, command.y2)
                        mark(command.x3, command.y3)
                    }
                    is PathNode.RelativeCurveTo -> {
                        val x = cx
                        val y = cy
                        mark(x + command.dx1, y + command.dy1)
                        mark(x + command.dx2, y + command.dy2)
                        mark(x + command.dx3, y + command.dy3)
                    }
                    is PathNode.QuadTo -> {
                        mark(command.x1, command.y1)
                        mark(command.x2, command.y2)
                    }
                    is PathNode.RelativeQuadTo -> {
                        val x = cx
                        val y = cy
                        mark(x + command.dx1, y + command.dy1)
                        mark(x + command.dx2, y + command.dy2)
                    }
                    is PathNode.ReflectiveCurveTo -> {
                        mark(command.x1, command.y1)
                        mark(command.x2, command.y2)
                    }
                    is PathNode.RelativeReflectiveCurveTo -> {
                        val x = cx
                        val y = cy
                        mark(x + command.dx1, y + command.dy1)
                        mark(x + command.dx2, y + command.dy2)
                    }
                    is PathNode.ReflectiveQuadTo -> mark(command.x, command.y)
                    is PathNode.RelativeReflectiveQuadTo -> mark(cx + command.dx, cy + command.dy)
                    is PathNode.Close -> {
                        cx = sx
                        cy = sy
                    }
                    else -> Unit
                }
            }
        }
    }
    walk(icon.root)
    return GlyphInk(left, top, right, bottom)
}

/**
 * Fixed header, scrolling body, optional fixed footer.
 * Activity pages keep status, navigation and keyboard insets outside that scroll.
 * A dialog that is already inset passes reserveInsets = false.
 */
@Composable
internal fun HolyPage(
    title: String,
    onBack: (() -> Unit)? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    reserveInsets: Boolean = true,
    extraBottom: androidx.compose.ui.unit.Dp = 0.dp,
    footer: @Composable (ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val inset = if (reserveInsets) {
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
    } else {
        Modifier
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(GroupedSurface.page(colors))
            .then(inset),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(HolyIcons.Back, contentDescription = "返回", tint = colors.onSurface)
                }
            }
            Text(
                title,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                color = colors.onSurface,
                style = styles.title2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (actionLabel != null && onAction != null) {
                HeaderAction(actionLabel, onAction)
            }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp + extraBottom),
            content = content,
        )
        if (footer != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 12.dp + extraBottom),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = footer,
            )
        }
    }
}

@Composable
internal fun HeaderAction(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = MiuixTheme.colorScheme.primary,
            style = MiuixTheme.textStyles.body1,
            maxLines = 1,
        )
    }
}

@Composable
internal fun SectionLabel(title: String) {
    Text(
        title,
        modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
        color = MiuixTheme.colorScheme.primary,
        style = MiuixTheme.textStyles.footnote1,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = GroupedSurface.card(colors),
            contentColor = colors.onSurfaceContainer,
        ),
    ) {
        Column(content = content)
    }
}

@Composable
internal fun Hairline() {
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
internal fun ToggleRow(
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.padding(end = 12.dp).size(24.dp),
                tint = colors.onSurface,
            )
        }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                color = colors.onSurface,
                style = styles.body1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.isNotBlank()) {
                Text(
                    summary,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        top.yukonga.miuix.kmp.basic.Switch(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
        )
    }
}

@Composable
internal fun ChoiceBlock(
    title: String,
    summary: String?,
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = colors.onSurface, style = styles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!summary.isNullOrBlank()) {
            Text(
                summary,
                modifier = Modifier.padding(top = 2.dp),
                color = colors.onSurfaceVariantSummary,
                style = styles.footnote1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            labels.forEachIndexed { index, label ->
                val on = index == selected
                Surface(
                    onClick = { onSelect(index) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (on) colors.primary else colors.surfaceContainer,
                ) {
                    Text(
                        label,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        color = if (on) colors.onPrimary else colors.onSurface,
                        style = styles.button,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun NavRow(
    title: String,
    summary: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = colors.onSurface,
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                title,
                color = colors.onSurface,
                style = styles.body1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.isNotBlank()) {
                Text(
                    summary,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            HolyIcons.Chevron,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = colors.onSurfaceVariantSummary,
        )
    }
}

@Composable
internal fun ActionRow(title: String, onClick: () -> Unit, destructive: Boolean = false) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            title,
            color = if (destructive) colors.error else colors.primary,
            style = MiuixTheme.textStyles.body1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TextAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    emphasize: Boolean = false,
    destructive: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val color = when {
        destructive -> colors.error
        emphasize -> colors.primary
        else -> colors.onSurface
    }
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (enabled) color else color.copy(alpha = 0.38f),
            style = MiuixTheme.textStyles.body2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp),
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        style = MiuixTheme.textStyles.footnote1,
    )
}

@Composable
internal fun RowScope.FooterButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = false,
) {
    top.yukonga.miuix.kmp.basic.Button(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        enabled = enabled,
        colors = if (primary) {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColorsPrimary()
        } else {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors()
        },
    ) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun FullButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = false,
) {
    top.yukonga.miuix.kmp.basic.Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        colors = if (primary) {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColorsPrimary()
        } else {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors()
        },
    ) {
        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
