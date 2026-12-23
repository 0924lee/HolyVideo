package com.holyvideo.app.ui.compose

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.LibraryViewModel
import com.holyvideo.app.ui.SourceImportOffer
import com.holyvideo.app.ui.SourceImportUi
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassBottomSheetDefaults
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Plaza / deep-link source import sheet.
 * Loading and confirm share one bottom sheet. The plate uses [CatalogWashTone]
 * so dark and light match the resources page. Confirm does not write until
 * the user taps 导入并启用; success leaves the user on Resources.
 */
@Composable
internal fun SourceImportSheetHost(
    library: LibraryViewModel,
    appearance: Appearance,
    wash: CatalogWashPaint = CatalogWashPaint(),
    onHostOpen: (Boolean) -> Unit = {},
) {
    val state by library.sourceImport.collectAsStateWithLifecycle()
    var held by remember { mutableStateOf(false) }
    val present by rememberUpdatedState(state !is SourceImportUi.Hidden)
    if (present && !held) held = true
    val open = present || held
    SideEffect { onHostOpen(open) }
    if (!open) return
    // Own ComposeView above the resident bar: use the appearance the shell shows.
    HolyTheme(appearance) {
        SourceImportSheet(
            state = state,
            wash = wash,
            onDismiss = library::dismissSourceImport,
            onConfirm = library::confirmSourceImport,
            onDismissFinished = {
                if (!present) {
                    held = false
                    onHostOpen(false)
                }
            },
        )
    }
}

@Composable
private fun SourceImportSheet(
    state: SourceImportUi,
    wash: CatalogWashPaint,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onDismissFinished: () -> Unit,
) {
    val shown = state !is SourceImportUi.Hidden
    val dark = catalogWashDark()
    val plate = CatalogWashTone.plate(dark)
    val card = CatalogWashTone.card(dark)
    val backdrop = rememberSourceImportWashBackdrop()
    val navigationOwner = rememberNavigationEventDispatcherOwner(parent = null)
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides navigationOwner) {
        Box(Modifier.fillMaxSize()) {
            if (backdrop != null) {
                SourceImportWashRecording(backdrop = backdrop, wash = wash)
            }
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { _ ->
                GlassBottomSheet(
                    onDismissRequest = onDismiss,
                    show = shown,
                    backdrop = backdrop,
                    progressiveBlur = false,
                    insideMargin = DpSize(16.dp, 0.dp),
                    material = GlassBottomSheetDefaults.material(),
                    stroke = GlassBottomSheetDefaults.stroke(),
                    containerColor = plate,
                    onDismissFinished = onDismissFinished,
                    headerBottomContent = {
                        SourceImportHeader(state = state, onDismiss = onDismiss)
                    },
                ) { _ ->
                    when (state) {
                        is SourceImportUi.Loading -> SourceImportLoadingBody(state, onDismiss = onDismiss)
                        is SourceImportUi.Ready -> SourceImportReadyBody(
                            offer = state.offer,
                            card = card,
                            backdrop = backdrop,
                            onDismiss = onDismiss,
                            onConfirm = onConfirm,
                        )
                        is SourceImportUi.Failed -> SourceImportFailedBody(
                            state = state,
                            onDismiss = onDismiss,
                        )
                        SourceImportUi.Hidden -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceImportHeader(state: SourceImportUi, onDismiss: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val host = when (state) {
        is SourceImportUi.Loading -> state.sourceHost
        is SourceImportUi.Ready -> state.offer.sourceHost
        is SourceImportUi.Failed -> state.sourceHost
        SourceImportUi.Hidden -> ""
    }
    val title = when (state) {
        is SourceImportUi.Loading -> hostTr("正在获取视频源信息…")
        is SourceImportUi.Ready -> state.offer.name
        is SourceImportUi.Failed -> hostTr("导入失败")
        SourceImportUi.Hidden -> ""
    }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = colors.onSurface,
                style = styles.title4,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (host.isNotBlank()) {
                Text(
                    hostTr("来自") + " " + host,
                    modifier = Modifier.padding(top = 4.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TextAction(hostTr("关闭"), onClick = onDismiss)
    }
}

@Composable
private fun SourceImportLoadingBody(state: SourceImportUi.Loading, onDismiss: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
    ) {
        Text(
            state.progress,
            color = colors.onSurfaceVariantSummary,
            style = styles.body2,
        )
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
        Box(Modifier.padding(top = 16.dp)) {
            FullButton(label = hostTr("取消"), onClick = onDismiss, enabled = true, primary = false)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceImportReadyBody(
    offer: SourceImportOffer,
    card: Color,
    backdrop: LayerBackdrop?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val context = LocalContext.current
    val maxCard = (LocalConfiguration.current.screenHeightDp * 0.55f).dp
    val cardColors = if (backdrop != null) {
        GlassCardDefaults.colors()
    } else {
        GlassCardDefaults.colors(color = card)
    }
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxCard)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                "v" + offer.version,
                color = colors.onSurface,
                style = styles.body1,
            )
            Text(
                offer.kindLabel,
                modifier = Modifier.padding(top = 4.dp),
                color = colors.onSurfaceVariantSummary,
                style = styles.footnote1,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    hostTr("来自") + " " + offer.sourceHost,
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                )
                Text(
                    offer.sizeLabel,
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                )
            }
            if (offer.description.isNotBlank()) {
                Text(
                    offer.description,
                    modifier = Modifier.padding(top = 12.dp),
                    color = colors.onSurface,
                    style = styles.body2,
                )
            }
            GlassCard(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                colors = cardColors,
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(hostTr("签名状态"), color = colors.onSurface, style = styles.body1)
                    Text(
                        offer.signatureLabel,
                        modifier = Modifier.padding(top = 4.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = styles.body2,
                    )
                    if (offer.capabilityTags.isNotEmpty()) {
                        Text(
                            hostTr("支持功能"),
                            modifier = Modifier.padding(top = 12.dp),
                            color = colors.onSurface,
                            style = styles.body1,
                        )
                        FlowRow(
                            Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            offer.capabilityTags.forEach { tag ->
                                Text(
                                    tag,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.onSurface.copy(alpha = 0.08f))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    color = colors.onSurface,
                                    style = styles.footnote1,
                                )
                            }
                        }
                    }
                    if (offer.originsLabel.isNotBlank()) {
                        Text(
                            hostTr("访问域名"),
                            modifier = Modifier.padding(top = 12.dp),
                            color = colors.onSurface,
                            style = styles.body1,
                        )
                        Text(
                            offer.originsLabel,
                            modifier = Modifier.padding(top = 4.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = styles.body2,
                        )
                    }
                }
            }
            Text(
                hostTr("确认导入后才会生效"),
                modifier = Modifier.padding(top = 12.dp),
                color = colors.onSurfaceVariantSummary,
                style = styles.footnote1,
            )
            if (offer.sourceUrl.startsWith("http")) {
                TextAction(
                    hostTr("查看来源地址"),
                    emphasize = true,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(offer.sourceUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 16.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FooterButton(hostTr("取消"), onClick = onDismiss)
            FooterButton(hostTr("导入并启用"), onClick = onConfirm, primary = true)
        }
    }
}

@Composable
private fun SourceImportFailedBody(state: SourceImportUi.Failed, onDismiss: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
    ) {
        Text(
            state.message,
            color = colors.error,
            style = styles.body2,
        )
        Box(Modifier.padding(top = 16.dp)) {
            FullButton(label = hostTr("知道了"), onClick = onDismiss, primary = true)
        }
    }
}

@Composable
private fun SourceImportWashRecording(backdrop: LayerBackdrop, wash: CatalogWashPaint) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 0f }
            .layerBackdrop(backdrop),
    ) {
        CatalogWash(image = wash.image, photo = wash.photo)
    }
}

@Composable
private fun rememberSourceImportWashBackdrop(): LayerBackdrop? {
    if (!isRuntimeShaderSupported()) return null
    return rememberLayerBackdrop()
}
