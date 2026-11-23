package com.holyvideo.app.ui.compose

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.catalog.CatalogNames
import com.holyvideo.app.catalog.CatalogSource
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.ui.LibraryPrompt
import com.holyvideo.app.ui.LibraryViewModel
import com.holyvideo.app.xcollect.XCollectCopy
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.text.KeyboardOptions

@Composable
fun LibraryScreen(
    model: LibraryViewModel,
    onBack: () -> Unit,
    onCollectX: () -> Unit,
    onCollectTelegram: () -> Unit,
    onImport: (Boolean) -> Unit,
    onExportAll: () -> Unit,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    var prompt by remember { mutableStateOf<LibraryDialog?>(null) }
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val busy = state.refreshing
    val locked = state.importing
    LaunchedEffect(Unit) { ScreenLog.open("library") }
    LaunchedEffect(Unit) {
        model.prompts.collect { incoming ->
            prompt = when (incoming) {
                is LibraryPrompt.Login -> LibraryDialog.Login(incoming.message)
                is LibraryPrompt.Configure -> LibraryDialog.Configure(incoming.id, incoming.title, incoming.message)
                is LibraryPrompt.Notice -> LibraryDialog.Notice(incoming.title, incoming.message)
            }
        }
    }
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = "HolyVideo",
                navigationIcon = { TextButton("返回", onClick = onBack) },
            )
        },
        bottomBar = {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Button(
                    onClick = {
                        ScreenLog.action("library", "collect-x")
                        onCollectX()
                    },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    enabled = !locked,
                ) { Text("从 X 生成") }
                Button(
                    onClick = {
                        ScreenLog.action("library", "collect-telegram")
                        onCollectTelegram()
                    },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    enabled = !locked,
                ) { Text("从 Telegram 生成") }
                Row {
                    Button(
                        onClick = {
                            ScreenLog.action("library", "import-file")
                            onImport(false)
                        },
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        enabled = !locked,
                    ) { Text("导入文件") }
                    Button(
                        onClick = {
                            ScreenLog.action("library", "import-json-play")
                            onImport(true)
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !locked,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("导入 JSON 并播放") }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                "导入 Markdown、CSV 或 JSON，或从 X、Telegram 生成目录。内置目录也可以点「移除」。",
                color = colors.onSurfaceVariantSummary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    "播放全部",
                    onClick = {
                        ScreenLog.action("library", "play-all")
                        model.play(SettingsStore.ALL)
                    },
                    enabled = !busy,
                )
                TextButton(
                    "导出全部",
                    onClick = {
                        ScreenLog.action("library", "export-all")
                        if (state.catalogs.isEmpty()) {
                            Toast.makeText(context, "还没有可导出的目录", Toast.LENGTH_SHORT).show()
                        } else {
                            onExportAll()
                        }
                    },
                    enabled = !locked && !busy && state.catalogs.isNotEmpty(),
                )
                TextButton(
                    "更新全部",
                    onClick = {
                        ScreenLog.action("library", "refresh-all")
                        model.refreshAll()
                    },
                    enabled = !locked && !busy && state.catalogs.isNotEmpty(),
                )
            }
            if (state.refreshing || state.refreshStatus.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.refreshStatus,
                        modifier = Modifier.weight(1f),
                        color = colors.onSurfaceVariantSummary,
                    )
                    if (state.refreshing) {
                        TextButton("取消", onClick = {
                            ScreenLog.action("library", "cancel-refresh")
                            model.cancelRefresh()
                        })
                    }
                }
            }
            if (state.loading || state.importing) {
                InfiniteProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).align(Alignment.CenterHorizontally))
            }
            if (!state.loading && state.catalogs.isEmpty()) {
                Text("还没有目录", modifier = Modifier.padding(32.dp), color = colors.onSurfaceVariantSummary)
            }
            state.catalogs.forEach { item ->
                CatalogCard(
                    item = item,
                    busy = busy,
                    onPlay = {
                        ScreenLog.action("library", "play")
                        model.play(item.id)
                    },
                    onUpdate = {
                        ScreenLog.action("library", "refresh-one")
                        model.refreshOne(item.id)
                    },
                    onRename = { prompt = LibraryDialog.Rename(item) },
                    onDelete = { prompt = LibraryDialog.Delete(item) },
                )
            }
        }
    }
    when (val shown = prompt) {
        is LibraryDialog.Login -> LoginDialog(shown.message, onDismiss = { prompt = null }) { paste, remember ->
            ScreenLog.action("library", "login-submit")
            model.submitLogin(paste, remember)
            prompt = null
        }
        is LibraryDialog.Configure -> SourceDialog(shown, onDismiss = { prompt = null }) { raw ->
            ScreenLog.action("library", "save-source")
            model.submitSource(shown.id, raw)
            prompt = null
        }
        is LibraryDialog.Notice -> PromptDialog(
            title = shown.title,
            message = shown.message,
            confirm = "知道了",
            dismiss = null,
            onConfirm = { prompt = null },
            onDismiss = { prompt = null },
        )
        is LibraryDialog.Rename -> RenameDialog(shown.catalog, onDismiss = { prompt = null }) { raw ->
            ScreenLog.action("library", "rename")
            model.rename(shown.catalog.id, raw)
            prompt = null
        }
        is LibraryDialog.Delete -> {
            val catalog = shown.catalog
            val message = if (catalog.sourceKind == "bundled") {
                "从这台手机移除「${catalog.displayTitle()}」。下次打开不会自动加回来。想再看，用原来的 JSON 重新导入。其它已导入的目录还在。"
            } else {
                "只从这台手机的 HolyVideo 里删掉这份目录，不会删除原帖。"
            }
            PromptDialog(
                title = "移除「${catalog.displayTitle()}」",
                message = message,
                confirm = "移除",
                onConfirm = {
                    ScreenLog.action("library", "delete")
                    model.delete(catalog.id)
                    prompt = null
                },
                onDismiss = { prompt = null },
            )
        }
        null -> Unit
    }
}

private sealed interface LibraryDialog {
    data class Login(val message: String) : LibraryDialog
    data class Configure(val id: String, val title: String, val message: String) : LibraryDialog
    data class Notice(val title: String, val message: String) : LibraryDialog
    data class Rename(val catalog: CatalogEntity) : LibraryDialog
    data class Delete(val catalog: CatalogEntity) : LibraryDialog
}

@Composable
private fun CatalogCard(
    item: CatalogEntity,
    busy: Boolean,
    onPlay: () -> Unit,
    onUpdate: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val kind = if (item.sourceKind == "bundled") "内置 · 可移除" else "导入"
    val missing = (item.clipCount - item.playableCount).coerceAtLeast(0)
    val detail = if (missing == 0) "$kind · ${item.clipCount} 条可播放" else "$kind · ${item.clipCount} 条 · $missing 条暂无直链"
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        onClick = { if (!busy) onPlay() },
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(item.displayTitle(), color = colors.onSurface)
            Text(detail, color = colors.onSurfaceVariantSummary)
            Text(CatalogSource.label(item.sourcePlatform, item.sourceHandles()), color = colors.onSurfaceVariantSummary)
            Text(item.fileName, color = colors.onSurfaceVariantSummary)
            Row {
                TextButton("更新", onClick = onUpdate, enabled = !busy)
                TextButton("改名", onClick = onRename, enabled = !busy)
                TextButton("移除", onClick = onDelete, enabled = !busy)
                TextButton("播放", onClick = onPlay, enabled = !busy)
            }
        }
    }
}

@Composable
private fun RenameDialog(catalog: CatalogEntity, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(catalog.id) { mutableStateOf(catalog.displayTitle()) }
    PromptDialog(
        title = "改名",
        message = "",
        confirm = "保存",
        onConfirm = { onSave(name) },
        onDismiss = onDismiss,
    ) {
        TextField(
            value = name,
            onValueChange = { name = it.take(CatalogNames.MAX) },
            label = "显示名称",
            singleLine = true,
        )
    }
}

@Composable
private fun LoginDialog(message: String, onDismiss: () -> Unit, onContinue: (String, Boolean) -> Unit) {
    var paste by remember { mutableStateOf("") }
    var rememberLogin by remember { mutableStateOf(true) }
    var help by remember { mutableStateOf(false) }
    PromptDialog(
        title = "X 登录",
        message = message,
        confirm = "继续",
        onConfirm = { onContinue(paste, rememberLogin) },
        onDismiss = onDismiss,
    ) {
        TextField(
            value = paste,
            onValueChange = { paste = it },
            label = XCollectCopy.cookieHint,
            visualTransformation = PasswordVisualTransformation(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(XCollectCopy.remember, modifier = Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface)
            Switch(checked = rememberLogin, onCheckedChange = { rememberLogin = it })
        }
        TextButton(XCollectCopy.helpButton, onClick = { help = true })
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
private fun SourceDialog(prompt: LibraryDialog.Configure, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var handles by remember(prompt.id) { mutableStateOf("") }
    PromptDialog(
        title = "设置「${prompt.title}」的来源",
        message = prompt.message,
        confirm = "保存并更新",
        onConfirm = { onSave(handles) },
        onDismiss = onDismiss,
    ) {
        TextField(
            value = handles,
            onValueChange = { handles = it },
            label = "X 用户名，多个用空格",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )
    }
}
