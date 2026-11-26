package com.holyvideo.app.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.basic.Card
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
    extra: @Composable () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(title, color = colors.onSurface, style = styles.title4)
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                ) {
                    if (notes != null) {
                        notes.forEachIndexed { index, (heading, lines) ->
                            Text(
                                heading,
                                modifier = Modifier.padding(top = if (index == 0) 4.dp else 12.dp),
                                color = colors.onSurface,
                                style = styles.body1,
                            )
                            lines.forEach { line ->
                                Text(
                                    line,
                                    modifier = Modifier.padding(top = 4.dp),
                                    color = colors.onSurfaceVariantSummary,
                                    style = styles.body2,
                                )
                            }
                        }
                    } else if (message.isNotBlank()) {
                        Text(message, color = colors.onSurfaceVariantSummary, style = styles.body2)
                    }
                    extra()
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dismiss != null) TextAction(dismiss, onClick = onDismiss)
                    TextAction(confirm, onClick = onConfirm, emphasize = !destructive, destructive = destructive)
                }
            }
        }
    }
}
