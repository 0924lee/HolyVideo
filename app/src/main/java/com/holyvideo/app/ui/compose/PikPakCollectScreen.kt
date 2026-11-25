package com.holyvideo.app.ui.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.ui.PikPakCollectUi
import com.holyvideo.app.ui.PikPakCollectViewModel
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val HELP =
    "登录你的网盘账号，选一个文件夹，导入这个文件夹和子文件夹里的视频。\n\n" +
        "这不是 PikPak 官方客户端。登录状态保存在这台手机上，下次不用重新输入。默认不保存密码。\n\n" +
        "退出登录只删除登录状态。清除登录还会删掉这台手机上记住的密码。目录里的文件编号不受影响。"

@Composable
fun PikPakCollectScreen(
    model: PikPakCollectViewModel,
    onPlay: (String) -> Unit,
    embedded: Boolean = false,
    active: Boolean = true,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    if (!active && embedded) return
    PikPakCollectForm(
        state = state,
        onLogin = model::login,
        onLogout = model::logout,
        onForget = model::forget,
        onOpen = model::open,
        onUp = model::up,
        onImport = model::importHere,
        onCancel = model::cancel,
        onPlay = { model.catalogId()?.let(onPlay) },
    )
}

@Composable
internal fun PikPakCollectForm(
    state: PikPakCollectUi,
    onLogin: (String, String, Boolean) -> Unit,
    onLogout: () -> Unit,
    onForget: () -> Unit,
    onOpen: (com.holyvideo.app.pikpak.PikPakFolder) -> Unit,
    onUp: () -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit,
    onPlay: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberPassword by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(HELP, color = colors.onSurfaceVariantSummary, style = styles.footnote1)
        if (!state.loggedIn) {
            TextField(
                value = account,
                onValueChange = { account = it },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                label = "账号",
                singleLine = true,
            )
            TextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                label = "密码",
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            TextAction(
                if (rememberPassword) "记住密码：开" else "记住密码：关",
                enabled = !state.busy,
                onClick = { rememberPassword = !rememberPassword },
            )
            FullButton(
                "登录",
                enabled = !state.busy && account.isNotBlank() && password.isNotBlank(),
                primary = true,
                onClick = {
                    ScreenLog.action("pikpak", "login")
                    onLogin(account, password, rememberPassword)
                    password = ""
                },
            )
        } else {
            val where = state.path.joinToString(" / ") { it.name }.ifBlank { "根目录" }
            Text(
                "已登录 ${state.account}\n当前位置：$where",
                modifier = Modifier.padding(top = 12.dp),
                color = colors.onSurface,
                style = styles.body2,
            )
            if (state.path.isNotEmpty()) {
                TextAction("上一级", enabled = !state.importing, onClick = onUp)
            }
            state.folders.take(300).forEach { folder ->
                TextAction(folder.name, enabled = !state.importing, onClick = { onOpen(folder) })
            }
            if (state.folders.size > 300) {
                Footnote("还有 ${state.folders.size - 300} 个子文件夹没有列在这里。")
            }
            FullButton(
                "用这个文件夹",
                enabled = !state.busy,
                primary = true,
                onClick = {
                    ScreenLog.action("pikpak", "import")
                    onImport()
                },
            )
            if (state.importing) {
                FullButton("取消", enabled = true, onClick = onCancel)
            }
            if (state.canPlay) {
                FullButton("播放", enabled = true, primary = true, onClick = onPlay)
            }
            TextAction("退出登录", enabled = !state.busy, onClick = { confirm = "logout" })
            TextAction("清除登录", enabled = !state.busy, destructive = true, onClick = { confirm = "forget" })
        }
        if (state.busy) {
            InfiniteProgressIndicator(Modifier.padding(top = 16.dp))
        }
        if (state.status.isNotBlank()) {
            Text(
                state.status,
                modifier = Modifier.padding(top = 8.dp),
                color = if (state.failed) colors.error else colors.onSurfaceVariantSummary,
                style = styles.footnote1,
            )
        }
        if (confirm == "logout") {
            Text("退出登录会删除这台手机上的登录状态。目录不受影响。", color = colors.onSurface, style = styles.footnote1)
            TextAction("确认退出", destructive = true, onClick = {
                confirm = ""
                onLogout()
            })
            TextAction("取消", onClick = { confirm = "" })
        }
        if (confirm == "forget") {
            Text("清除登录会连记住的密码一起删除。目录不受影响。", color = colors.onSurface, style = styles.footnote1)
            TextAction("确认清除", destructive = true, onClick = {
                confirm = ""
                onForget()
            })
            TextAction("取消", onClick = { confirm = "" })
        }
    }
}
