package com.holyvideo.app.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PromptDialog(
    title: String,
    message: String,
    confirm: String,
    dismiss: String? = "取消",
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    notes: List<Pair<String, List<String>>>? = null,
    panelColor: Color? = null,
    extra: @Composable () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val cap = PortraitSheet.capDp(
                availableDp = maxHeight.value.toInt(),
                chromeDp = PortraitSheet.PROMPT_CHROME_DP,
            ).dp
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = if (panelColor != null) {
                    CardDefaults.defaultColors(
                        color = panelColor,
                        contentColor = colors.onSurface,
                    )
                } else {
                    CardDefaults.defaultColors()
                },
            ) {
                Column(
                    Modifier
                        .heightIn(max = cap)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                ) {
                    Text(
                        hostTr(title),
                        color = colors.onSurface,
                        style = styles.title4,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(top = 8.dp),
                    ) {
                        if (notes != null) {
                            notes.forEachIndexed { index, (heading, lines) ->
                                Text(
                                    hostTr(heading),
                                    modifier = Modifier.padding(top = if (index == 0) 4.dp else 12.dp),
                                    color = colors.onSurface,
                                    style = styles.body1,
                                )
                                lines.forEach { line ->
                                    Text(
                                        hostTr(line),
                                        modifier = Modifier.padding(top = 4.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = styles.body2,
                                    )
                                }
                            }
                        } else if (message.isNotBlank()) {
                            Text(hostTr(message), color = colors.onSurfaceVariantSummary, style = styles.body2)
                        }
                        extra()
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (dismiss != null) TextAction(hostTr(dismiss), onClick = onDismiss)
                        TextAction(hostTr(confirm), onClick = onConfirm, emphasize = !destructive, destructive = destructive)
                    }
                }
            }
        }
    }
}
