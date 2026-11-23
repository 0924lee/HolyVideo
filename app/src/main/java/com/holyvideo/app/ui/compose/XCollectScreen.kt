package com.holyvideo.app.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.ui.XCollectViewModel
import com.holyvideo.app.xcollect.XCollectCopy
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun XCollectScreen(
    model: XCollectViewModel,
    onBack: () -> Unit,
    onExport: (String, String) -> Unit,
    onPlay: (String) -> Unit,
    embedded: Boolean = false,
    active: Boolean = true,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    var handle by remember { mutableStateOf("") }
    var userId by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var ct0 by remember { mutableStateOf("") }
    var rememberLogin by remember { mutableStateOf(true) }
    var skipReplies by remember { mutableStateOf(false) }
    var includeRetweets by remember { mutableStateOf(false) }
    var limit by remember { mutableStateOf("") }
    var seenClear by remember { mutableIntStateOf(0) }
    var help by remember { mutableStateOf(false) }
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val saved = remember(state.hasSavedLogin, state.clearPaste) {
        if (state.hasSavedLogin) model.savedHint() ?: XCollectCopy.saved else null
    }
    LaunchedEffect(active) { if (active) ScreenLog.open("x-collect") }
    LaunchedEffect(state.clearPaste) {
        if (state.clearPaste != seenClear) {
            seenClear = state.clearPaste
            cookie = ""
            token = ""
            ct0 = ""
        }
    }
    val actions: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
            FullButton("开始生成", enabled = !state.running, primary = true, onClick = {
                ScreenLog.action("x-collect", "start")
                model.start(
                    handle = handle,
                    userId = userId,
                    cookiePaste = cookie,
                    authToken = token,
                    ct0 = ct0,
                    remember = rememberLogin,
                    skipReplies = skipReplies,
                    includeRetweets = includeRetweets,
                    limit = limit.trim().toIntOrNull() ?: 0,
                )
            })
            if (state.canPlay) {
                FullButton("播放这份目录", primary = true, onClick = {
                    val id = model.catalogId() ?: return@FullButton
                    ScreenLog.action("x-collect", "play")
                    onPlay(id)
                })
            }
            if (state.canExport) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    FooterButton("导出 JSON", onClick = {
                        val (name, text) = model.exportJson() ?: return@FooterButton
                        ScreenLog.action("x-collect", "export-json")
                        onExport(name, text)
                    })
                    FooterButton("导出 Markdown", onClick = {
                        val (name, text) = model.exportMarkdown() ?: return@FooterButton
                        ScreenLog.action("x-collect", "export-markdown")
                        onExport(name, text)
                    })
                }
            }
        }
    val fields: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        SectionLabel("账号")
        GroupCard {
            Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                TextField(value = handle, onValueChange = { handle = it }, modifier = Modifier.fillMaxWidth(), label = XCollectCopy.handleHint, singleLine = true)
                TextField(
                    value = userId,
                    onValueChange = { userId = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "用户 id，可选",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                TextField(
                    value = cookie,
                    onValueChange = { cookie = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = XCollectCopy.cookieHint,
                    visualTransformation = PasswordVisualTransformation(),
                )
                TextField(
                    value = token,
                    onValueChange = { token = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = XCollectCopy.tokenHint,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                TextField(
                    value = ct0,
                    onValueChange = { ct0 = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = XCollectCopy.ct0Hint,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
        }
        if (!saved.isNullOrBlank()) {
            Footnote(saved)
        }
        SectionLabel("范围")
        GroupCard {
            ToggleRow(XCollectCopy.remember, "失效前不用再贴", rememberLogin) { rememberLogin = it }
            Hairline()
            ToggleRow(XCollectCopy.skipReplies, "不收录回复", skipReplies) { skipReplies = it }
            Hairline()
            ToggleRow(XCollectCopy.includeRetweets, "默认不包含", includeRetweets) { includeRetweets = it }
            Hairline()
            Column(Modifier.padding(16.dp)) {
                TextField(
                    value = limit,
                    onValueChange = { limit = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = XCollectCopy.limitHint,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
        TextAction("忘记已保存的登录状态", destructive = true, onClick = {
            ScreenLog.action("x-collect", "forget")
            model.forget()
        })
        if (state.running) {
            InfiniteProgressIndicator(modifier = Modifier.padding(top = 12.dp).align(Alignment.CenterHorizontally))
        }
        if (state.status.isNotBlank()) {
            Text(state.status, modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = styles.body2)
        }
    }
    if (embedded) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                TextAction(XCollectCopy.helpButton, emphasize = true, onClick = { help = true })
            }
            fields()
            actions()
        }
    } else {
        HolyPage(
            title = "从 X 生成",
            onBack = onBack,
            actionLabel = XCollectCopy.helpButton,
            onAction = { help = true },
            footer = { actions() },
        ) {
            fields()
        }
    }
    if (help) {
        PromptDialog(
            title = XCollectCopy.helpTitle,
            message = XCollectCopy.help,
            confirm = "知道了",
            dismiss = null,
            onConfirm = { help = false },
            onDismiss = { help = false },
        )
    }
}
