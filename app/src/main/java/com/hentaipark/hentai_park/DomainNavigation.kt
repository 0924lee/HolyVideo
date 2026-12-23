package com.hentaipark.hentai_park

import com.holyvideo.app.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.holyvideo.app.leepark.miuix3.*
import com.holyvideo.app.ui.compose.CatalogWashTone
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.StorageException

internal val dimensionLabels = mapOf("all" to "全部", "twoD" to "二次元", "threeD" to "三次元")
internal val mediaLabels = mapOf("all" to "全部", "image" to "图片", "video" to "视频", "voice" to "音声", "other" to "其他")

internal fun homeScopeSummary(prefs: ReaderPreferences): String =
    prefs.tr(
        "聚合搜索：{dimension}、{media}",
        mapOf(
            "dimension" to prefs.tr(if (prefs.homeDimension == "all") "全部内容" else dimensionLabels.getValue(prefs.homeDimension)),
            "media" to prefs.tr(if (prefs.homeMedia == "all") "全部类型" else mediaLabels.getValue(prefs.homeMedia)),
        ),
    )

internal fun activeScopeFilterText(prefs: ReaderPreferences): String = buildList {
    if (prefs.homeDimension != "all") add(prefs.tr(dimensionLabels.getValue(prefs.homeDimension)))
    if (prefs.homeMedia != "all") add(prefs.tr(mediaLabels.getValue(prefs.homeMedia)))
}.joinToString(" · ")

/**
 * 激活范围筛选胶囊：仅当维度或媒介被筛选时展示在发现页顶栏正下方。
 * 点击胶囊打开筛选 Sheet，点击 × 立即清除当前筛选范围。
 */
@Composable
internal fun ActiveScopeBar(
    prefs: ReaderPreferences,
    current: String,
    openSheet: () -> Unit,
    select: (String) -> Unit,
) {
    val text = activeScopeFilterText(prefs)
    if (text.isEmpty()) return
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val colors = MiuixTheme.colorScheme
    Column {
        Surface(
            shape = CircleShape,
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = !saving, role = Role.Button, onClick = openSheet)
                    .heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.tune),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 12.dp).size(16.dp),
                    tint = colors.onPrimaryContainer,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "${prefs.tr("筛选")} · $text",
                    style = MiuixTheme.textStyles.button,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    enabled = !saving,
                    modifier = Modifier.size(36.dp),
                    onClick = {
                        saving = true
                        scope.launch {
                            try {
                                prefs.setHomeScope("all", "all")
                                if (current.isNotEmpty() && current !in prefs.homeDomains) select("")
                                failed = false
                            } catch (_: StorageException) {
                                failed = true
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) {
                    Icon(
                        painterResource(R.drawable.close_action),
                        contentDescription = prefs.tr("重置"),
                        modifier = Modifier.size(16.dp),
                        tint = colors.onPrimaryContainer,
                    )
                }
            }
        }
        if (failed) {
            Text(
                prefs.tr("保存失败，请重试"),
                style = MiuixTheme.textStyles.footnote1,
                color = colors.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * 范围筛选 Sheet：常驻组合，保持 [show] 控制显隐；progressiveBlur = true 并消费 innerPadding。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScopeSheet(
    show: Boolean,
    prefs: ReaderPreferences,
    current: String,
    select: (String) -> Unit,
    backdrop: Backdrop?,
    onDismissRequest: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun apply(dimension: String, media: String) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                prefs.setHomeScope(dimension, media)
                if (current.isNotEmpty() && current !in prefs.homeDomains) select("")
                failed = false
            } catch (_: StorageException) {
                failed = true
            } finally {
                saving = false
            }
        }
    }
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    PersistentGlassBottomSheet(
        show = show,
        onDismissRequest = { if (!saving) onDismissRequest() },
        title = prefs.tr("筛选"),
        backdrop = backdrop,
        progressiveBlur = true,
        containerColor = CatalogWashTone.plate(dark),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            prefs.tr("内容范围"),
                            style = MiuixTheme.textStyles.title3,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (prefs.homeDimension != "all" || prefs.homeMedia != "all") {
                            TextButton(
                                enabled = !saving,
                                onClick = { apply("all", "all") },
                            ) {
                                Text(prefs.tr("重置"), style = MiuixTheme.textStyles.button)
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        dimensionLabels.forEach { (id, label) ->
                            ScopeFilterChip(
                                label = prefs.tr(label),
                                selected = prefs.homeDimension == id,
                                enabled = !saving,
                                onClick = { apply(id, prefs.homeMedia) },
                            )
                        }
                    }
                    Text(
                        prefs.tr("媒体类型"),
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurfaceVariantSummary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        mediaLabels.forEach { (id, label) ->
                            ScopeFilterChip(
                                label = prefs.tr(label),
                                selected = prefs.homeMedia == id,
                                enabled = !saving,
                                onClick = { apply(prefs.homeDimension, id) },
                            )
                        }
                    }
                    if (failed) {
                        Text(
                            prefs.tr("保存失败，请重试"),
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScopeFilterChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
            border = if (selected) BorderStroke(1.dp, colors.primary) else null,
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.button,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}
