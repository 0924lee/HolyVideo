package com.holyvideo.app.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PromptDialog(
    title: String,
    message: String,
    confirm: String,
    dismiss: String? = "取消",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text(title, color = colors.onSurface)
                if (message.isNotBlank()) {
                    Text(
                        message,
                        modifier = Modifier.padding(top = 8.dp),
                        color = colors.onSurfaceVariantSummary,
                    )
                }
                extra()
                Row(Modifier.padding(top = 12.dp)) {
                    if (dismiss != null) TextButton(dismiss, onClick = onDismiss)
                    TextButton(confirm, onClick = onConfirm)
                }
            }
        }
    }
}
