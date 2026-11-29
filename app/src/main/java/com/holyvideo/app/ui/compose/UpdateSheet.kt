package com.holyvideo.app.ui.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.update.UpdateUiState
import com.holyvideo.app.update.displayPublishedAt
import com.holyvideo.app.update.updateActionAcceptsClick
import com.holyvideo.app.update.updateActionLabel
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The only update sheet. Download progress replaces the right button label.
 * It does not open a second dialog, and it does not start the system installer
 * until the button reads 安装.
 */
@Composable
internal fun UpdateSheet(
    state: UpdateUiState,
    appearance: Appearance,
    onLater: () -> Unit,
    onAction: () -> Unit,
    onDismissFinished: () -> Unit,
) {
    // The sheet lives on its own ComposeView. HolyTheme() would start from the
    // default system scheme and the glass plate can keep that first fill, so
    // the header stays white while the cards already follow the stored dark scheme.
    // Use the same appearance the shell is showing, and paint the plate with the
    // catalog wash instead of Miuix's neutral background.
    HolyTheme(appearance) {
        val offer = state.offer
        val shown = state.showSheet && offer != null
        val dark = catalogWashDark()
        val plate = CatalogWashTone.plate(dark)
        val card = CatalogWashTone.card(dark)
        // Shown sheet registers a back handler immediately. Activity does not
        // install a view-tree dispatcher, so the handler throws and the process
        // exits before the first frame. A root dispatcher stays on this composition.
        val navigationOwner = rememberNavigationEventDispatcherOwner(parent = null)
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides navigationOwner) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { _ ->
                GlassBottomSheet(
                    onDismissRequest = onLater,
                    show = shown,
                    backdrop = null,
                    progressiveBlur = false,
                    insideMargin = DpSize(16.dp, 0.dp),
                    containerColor = plate,
                    onDismissFinished = onDismissFinished,
                    headerBottomContent = {
                        val context = LocalContext.current
                        val icon = remember(context) { installedIcon(context) }
                        val version = remember(context) { installedVersionName(context) }
                        val colors = MiuixTheme.colorScheme
                        val styles = MiuixTheme.textStyles
                        Column(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Image(
                                bitmap = icon,
                                contentDescription = "HolyVideo",
                                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)),
                                contentScale = ContentScale.Fit,
                            )
                            Text(
                                version,
                                modifier = Modifier.padding(top = 12.dp),
                                color = colors.onSurface,
                                style = styles.body2,
                                maxLines = 1,
                            )
                        }
                    },
                ) { _ ->
                    val size = offer?.apk?.sizeBytes ?: 0L
                    val label = updateActionLabel(state.download, state.bytesRead, size)
                    val accepts = updateActionAcceptsClick(state.download)
                    val maxCard = (LocalConfiguration.current.screenHeightDp * 0.5f).dp
                    Column(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = maxCard)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (offer != null) {
                                GlassCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = GlassCardDefaults.colors(color = card),
                                ) {
                                    UpdateInfoRow("目标版本", offer.versionName)
                                    Hairline()
                                    UpdateInfoRow("发版时间", displayPublishedAt(offer.publishedAt))
                                    Hairline()
                                    UpdateInfoRow("更新内容", offer.changelog.ifBlank { " " }, wrap = true)
                                }
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(top = 16.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            FooterButton("稍后", onClick = onLater)
                            FooterButton(
                                label,
                                onClick = { if (accepts) onAction() },
                                primary = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateInfoRow(title: String, value: String, wrap: Boolean = false) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = colors.onSurface, style = styles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            value,
            modifier = Modifier.padding(top = 2.dp),
            color = colors.onSurfaceVariantSummary,
            style = styles.body2,
            maxLines = if (wrap) Int.MAX_VALUE else 3,
            overflow = if (wrap) TextOverflow.Clip else TextOverflow.Ellipsis,
        )
    }
}
