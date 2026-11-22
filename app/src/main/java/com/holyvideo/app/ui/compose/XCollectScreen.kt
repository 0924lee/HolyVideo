package com.holyvideo.app.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun XCollectScreen(
    model: XCollectViewModel,
    onBack: () -> Unit,
    onExport: (String, String) -> Unit,
    onPlay: (String) -> Unit,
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
    val saved = remember(state.hasSavedLogin, state.clearPaste) {
        if (state.hasSavedLogin) model.savedHint() ?: XCollectCopy.saved else null
    }
    LaunchedEffect(Unit) { ScreenLog.open("x-collect") }
    LaunchedEffect(state.clearPaste) {
        if (state.clearPaste != seenClear) {
            seenClear = state.clearPaste
            cookie = ""
            token = ""
            ct0 = ""
        }
    }
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = "从 X 生成",
                navigationIcon = { TextButton("返回", onClick = onBack) },
                actions = { TextButton(XCollectCopy.helpButton, onClick = { help = true }) },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            TextField(value = handle, onValueChange = { handle = it }, label = XCollectCopy.handleHint, singleLine = true)
            TextField(
                value = userId,
                onValueChange = { userId = it },
                label = "用户 id，可选",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            TextField(
                value = cookie,
                onValueChange = { cookie = it },
                label = XCollectCopy.cookieHint,
                visualTransformation = PasswordVisualTransformation(),
            )
            TextField(
                value = token,
                onValueChange = { token = it },
                label = XCollectCopy.tokenHint,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            TextField(
                value = ct0,
                onValueChange = { ct0 = it },
                label = XCollectCopy.ct0Hint,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            if (!saved.isNullOrBlank()) {
                Text(saved, modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary)
            }
            ToggleRow(XCollectCopy.remember, rememberLogin) { rememberLogin = it }
            ToggleRow(XCollectCopy.skipReplies, skipReplies) { skipReplies = it }
            ToggleRow(XCollectCopy.includeRetweets, includeRetweets) { includeRetweets = it }
            TextField(
                value = limit,
                onValueChange = { limit = it },
                label = XCollectCopy.limitHint,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Button(
                onClick = {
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
                },
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                enabled = !state.running,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text("开始生成") }
            TextButton("忘记已保存的登录状态", onClick = {
                ScreenLog.action("x-collect", "forget")
                model.forget()
            })
            if (state.running) {
                InfiniteProgressIndicator(modifier = Modifier.padding(top = 8.dp).align(Alignment.CenterHorizontally))
            }
            if (state.status.isNotBlank()) {
                Text(state.status, modifier = Modifier.padding(top = 8.dp), color = colors.onSurface)
            }
            if (state.canPlay) {
                Button(
                    onClick = {
                        val id = model.catalogId() ?: return@Button
                        ScreenLog.action("x-collect", "play")
                        onPlay(id)
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text("播放这份目录") }
            }
            if (state.canExport) {
                Row(Modifier.padding(top = 8.dp)) {
                    Button(
                        onClick = {
                            val (name, text) = model.exportJson() ?: return@Button
                            ScreenLog.action("x-collect", "export-json")
                            onExport(name, text)
                        },
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    ) { Text("导出 JSON") }
                    Button(
                        onClick = {
                            val (name, text) = model.exportMarkdown() ?: return@Button
                            ScreenLog.action("x-collect", "export-markdown")
                            onExport(name, text)
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("导出 Markdown") }
                }
            }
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

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
