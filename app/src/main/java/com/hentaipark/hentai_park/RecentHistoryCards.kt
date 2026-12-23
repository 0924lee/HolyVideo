package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.holyvideo.app.leepark.miuix3.Icon
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.ui.compose.CatalogGlassPanel
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.LibraryWork
import uniffi.park_ffi.ProgressStore

@Composable
internal fun recentHistoryTitleStyle(width: Dp) = workTileTitleStyle(width)

/**
 * 发现页「继续看」分组卡片：SmallTitle 位于玻璃卡片外部正上方，卡片内部是按宽度自适应的
 * 多列紧凑子卡；每张子卡左侧为 4:3 严格裁切缩略图，右侧展示两行标题、来源站点、进度百分比
 * 与主题色细进度条。
 */
@Composable
internal fun RecentHistoryCards(
    store: ProgressStore,
    prefs: ReaderPreferences,
    rows: List<LibraryWork>,
    history: WorkCardProgress,
    sites: Map<String, JSONObject>,
    translated: Boolean,
    changed: () -> Unit,
    openExisting: (String, String) -> Unit,
    open: (LibraryWork, Boolean) -> Unit,
    onAll: () -> Unit = {},
) {
    if (rows.isEmpty()) return
    val positions = history.positions
    var actions by remember { mutableStateOf<LibraryWork?>(null) }
    actions?.let { selected ->
        val work = rows.firstOrNull { it.source == selected.source && it.workId == selected.workId }
        val position = positions[selected.source to selected.workId]
        if (work == null || position == null) {
            LaunchedEffect(selected) { actions = null }
        } else {
            WorkActions(
                store, prefs, work.source, work.workId, work.title, sites,
                changed = { actions = null; changed() },
                dismiss = { actions = null },
                details = { actions = null; open(work, false) },
                openExisting = { source, id -> actions = null; openExisting(source, id) },
                position = position,
                initialFavorite = work.favorite,
            )
        }
    }
    val colors = MiuixTheme.colorScheme
    fun sourceName(row: LibraryWork): String = when (row.source) {
        "local" -> prefs.tr("本地导入")
        "tavern-session" -> prefs.tr("酒馆")
        else -> sites[row.source]?.optString("name")?.takeIf(String::isNotBlank) ?: row.source
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val cardWidth = (maxWidth - 24.dp).coerceAtLeast(0.dp)
        val columns = when {
            cardWidth >= 760.dp -> 4
            cardWidth >= 520.dp -> 3
            cardWidth >= 260.dp -> 2
            else -> 1
        }
        val tileWidth = ((cardWidth - 24.dp - 8.dp * (columns - 1)) / columns).coerceAtLeast(0.dp)
        val tileTextWidth = (tileWidth - 16.dp - 54.dp - 6.dp).coerceAtLeast(0.dp)
        val (thumbTargetW, thumbTargetH) = remember(density.density) {
            bucketDecodePx(with(density) { (54.dp.toPx() * 1.5f).toInt() }) to
                bucketDecodePx(with(density) { (40.5.dp.toPx() * 1.5f).toInt() })
        }
        val collapsible = rows.size > columns
        val visibleRows = if (expanded) rows else rows.take(columns)
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // SmallTitle 默认 InsideMargin(28.dp, 8.dp)，严格保持在卡片外部正上方。
                SmallTitle(text = prefs.tr("继续看"), modifier = Modifier.weight(1f))
                if (collapsible) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { expanded = !expanded }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            prefs.tr(if (expanded) "收起" else "展开"),
                            style = MiuixTheme.textStyles.button,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onAll)
                        .padding(start = 10.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        prefs.tr("全部"),
                        style = MiuixTheme.textStyles.button,
                        color = colors.primary,
                    )
                    Icon(
                        painterResource(R.drawable.settings_next),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = colors.primary,
                    )
                }
            }
            CatalogGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
                cornerRadius = CardDefaults.CornerRadius,
            ) {
                val motionOn = com.holyvideo.app.ui.compose.rememberAnimatorScale() > 0f
                val sizeSpec = if (motionOn) {
                    androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntSize>(
                        com.holyvideo.app.shell.MotionPace.tweenMs(200),
                    )
                } else {
                    androidx.compose.animation.core.snap()
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .animateContentSize(sizeSpec),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    visibleRows.chunked(columns).forEach { chunk ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            chunk.forEach { row ->
                                key(row.source, row.workId) {
                                    ContinueWatchingCard(
                                        modifier = Modifier.weight(1f),
                                        store = store,
                                        prefs = prefs,
                                        row = row,
                                        history = history,
                                        translated = translated,
                                        sourceName = sourceName(row),
                                        textWidth = tileTextWidth,
                                        thumbTargetWidthPx = thumbTargetW,
                                        thumbTargetHeightPx = thumbTargetH,
                                        onLongClick = { actions = row },
                                        onClick = {
                                            val position = positions[row.source to row.workId]
                                            open(row, position != null && (position.pageCount > 0 || position.position != null))
                                        },
                                    )
                                }
                            }
                            repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    modifier: Modifier,
    store: ProgressStore,
    prefs: ReaderPreferences,
    row: LibraryWork,
    history: WorkCardProgress,
    translated: Boolean,
    sourceName: String,
    textWidth: Dp,
    thumbTargetWidthPx: Int,
    thumbTargetHeightPx: Int,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val fraction = if (prefs.incognito || row.contentDomain == "live") 0f
    else history.fraction(row.source, row.workId).coerceIn(0f, 1f)
    val percent = (fraction * 100f).toInt().coerceIn(0, 100)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceContainerHigh)
            .combinedClickable(
                onLongClickLabel = prefs.tr("更多"),
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(54.dp)
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceContainerHighest),
        ) {
            LibraryCover(
                store = store,
                row = row,
                prefs = prefs,
                modifier = Modifier.fillMaxSize(),
                subduedPlaceholder = true,
                targetWidthPx = thumbTargetWidthPx,
                targetHeightPx = thumbTargetHeightPx,
            )
        }
        val width = textWidth
        val titleStyle = recentHistoryTitleStyle(width)
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            RemoteText(
                row.title,
                translated && row.source !in setOf("local", "tavern-session"),
                prefs,
                titleStyle,
                maxLines = 2,
                cardTitle = true,
            )
            Text(
                "$sourceName · $percent%",
                style = MiuixTheme.textStyles.footnote2,
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (fraction > 0f) {
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceVariant),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(3.dp)
                            .background(colors.primary),
                    )
                }
            }
        }
    }
}
