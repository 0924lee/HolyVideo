package com.holyvideo.app.ui.compose

import android.widget.Toast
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.telegram.TelegramAuth
import com.holyvideo.app.telegram.TelegramChatChoice
import com.holyvideo.app.telegram.TelegramPhase
import com.holyvideo.app.ui.TelegramCollectViewModel
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val HELP =
    "用你自己的 Telegram 登录。验证码可能出现在 Telegram 里，不一定是短信。\n\n" +
        "只读取你已经能看的频道。邀请链接和未加入的私有频道会先问你，不会自动加入。\n\n" +
        "目录只保存频道和消息编号。登录、密钥和视频文件不会写进目录。换一台手机要重新登录。"

@Composable
fun TelegramCollectScreen(
    model: TelegramCollectViewModel,
    onBack: () -> Unit,
    onPlay: (String) -> Unit,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf("") }
    var help by remember { mutableStateOf(false) }
    var join by remember { mutableStateOf<Pair<String, String>?>(null) }
    var channels by remember { mutableStateOf<List<TelegramChatChoice>?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MiuixTheme.colorScheme
    val needsSecret = state.phase == TelegramPhase.NeedPhone ||
        state.phase == TelegramPhase.NeedCode ||
        state.phase == TelegramPhase.NeedEmail ||
        state.phase == TelegramPhase.NeedEmailCode ||
        state.phase == TelegramPhase.NeedPassword
    val ready = state.phase == TelegramPhase.Ready
    val status = state.status.ifBlank { TelegramAuth.prompt(state.phase) }
    LaunchedEffect(Unit) { ScreenLog.open("telegram-collect") }
    LaunchedEffect(state.phase) { secret = "" }
    LaunchedEffect(state.pendingJoin) {
        if (state.pendingJoin.isNotBlank()) {
            val target = state.pendingJoin
            model.consumeJoin()
            join = target to state.status
        }
    }
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = "从 Telegram 生成",
                navigationIcon = { TextButton("返回", onClick = onBack) },
                actions = { TextButton("说明", onClick = { help = true }) },
            )
        },
        bottomBar = {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (state.running) InfiniteProgressIndicator(modifier = Modifier.fillMaxWidth())
                Row {
                    Button(
                        onClick = {
                            when (state.phase) {
                                TelegramPhase.NeedCredentials -> {
                                    ScreenLog.action("telegram-collect", "save-api")
                                    model.saveApi(apiId, apiHash)
                                }
                                TelegramPhase.Ready -> {
                                    if (channel.contains("t.me/+") || channel.contains("joinchat/")) {
                                        ScreenLog.action("telegram-collect", "confirm-invite")
                                        join = channel to "这是邀请链接。加入后才会读取。"
                                    } else {
                                        ScreenLog.action("telegram-collect", "start-read")
                                        model.startRead(channel)
                                    }
                                }
                                TelegramPhase.NeedPhone,
                                TelegramPhase.NeedCode,
                                TelegramPhase.NeedEmail,
                                TelegramPhase.NeedEmailCode,
                                TelegramPhase.NeedPassword,
                                -> {
                                    ScreenLog.action("telegram-collect", "submit-secret")
                                    model.submitSecret(secret)
                                    secret = ""
                                }
                                else -> Unit
                            }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !state.running,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text(state.primary) }
                    if (ready) {
                        Button(
                            onClick = {
                                ScreenLog.action("telegram-collect", "channels")
                                scope.launch {
                                    val started = System.nanoTime()
                                    val choices = runCatching { model.channels() }.getOrElse { error ->
                                        ScreenLog.fail(
                                            "telegram-collect",
                                            error.javaClass.simpleName,
                                            (System.nanoTime() - started) / 1_000_000,
                                        )
                                        Toast.makeText(context, error.message ?: "没有列出频道", Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    if (choices.isEmpty()) {
                                        Toast.makeText(context, "还没有已加入的频道。", Toast.LENGTH_SHORT).show()
                                    } else {
                                        channels = choices
                                    }
                                }
                            },
                            modifier = Modifier.padding(start = 8.dp),
                            enabled = !state.running,
                        ) { Text("已加入") }
                    }
                }
                Row {
                    if (state.canPlay) {
                        TextButton("播放", onClick = {
                            val id = model.catalogId() ?: return@TextButton
                            ScreenLog.action("telegram-collect", "play")
                            onPlay(id)
                        })
                    }
                    TextButton("退出登录", onClick = {
                        ScreenLog.action("telegram-collect", "logout")
                        model.logout()
                    })
                    TextButton("清除密钥", onClick = {
                        ScreenLog.action("telegram-collect", "forget-api")
                        model.forgetApi()
                    })
                    if (state.showCancel) {
                        TextButton("取消", onClick = {
                            ScreenLog.action("telegram-collect", "cancel")
                            model.cancel()
                        })
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                "api_id 和 api_hash 在 my.telegram.org 用你自己的账号申请。",
                color = colors.onSurfaceVariantSummary,
            )
            if (state.phase == TelegramPhase.NeedCredentials) {
                TextField(
                    value = apiId,
                    onValueChange = { apiId = it },
                    label = "api_id",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                TextField(
                    value = apiHash,
                    onValueChange = { apiHash = it },
                    label = "api_hash",
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
            if (needsSecret) {
                val secretLabel = when (state.phase) {
                    TelegramPhase.NeedPhone -> "手机号，含国际区号"
                    TelegramPhase.NeedCode -> "验证码"
                    TelegramPhase.NeedEmail -> "邮箱"
                    TelegramPhase.NeedEmailCode -> "邮箱验证码"
                    TelegramPhase.NeedPassword -> "两步验证密码"
                    else -> ""
                }
                val keyboard = when (state.phase) {
                    TelegramPhase.NeedPhone -> KeyboardType.Phone
                    TelegramPhase.NeedEmail -> KeyboardType.Email
                    else -> KeyboardType.Text
                }
                val mask = if (state.phase == TelegramPhase.NeedPassword) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                }
                TextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = secretLabel,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
                    visualTransformation = mask,
                )
            }
            if (ready) {
                TextField(
                    value = channel,
                    onValueChange = { channel = it },
                    label = "@用户名 或 t.me 链接",
                    singleLine = true,
                )
            }
            Text(status, modifier = Modifier.padding(top = 12.dp), color = colors.onSurface)
        }
    }
    if (help) {
        PromptDialog(
            title = "Telegram",
            message = HELP,
            confirm = "知道了",
            dismiss = null,
            onConfirm = { help = false },
            onDismiss = { help = false },
        )
    }
    join?.let { (target, message) ->
        PromptDialog(
            title = "加入频道",
            message = message,
            confirm = "加入并读取",
            onConfirm = {
                ScreenLog.action("telegram-collect", "confirm-join")
                model.confirmJoin(target)
                join = null
            },
            onDismiss = { join = null },
        )
    }
    channels?.let { choices ->
        PromptDialog(
            title = "已加入的频道",
            message = "",
            confirm = "关闭",
            dismiss = null,
            onConfirm = { channels = null },
            onDismiss = { channels = null },
        ) {
            Column {
                choices.forEach { choice ->
                    val label = choice.title.ifBlank { choice.username }
                    TextButton(label.ifBlank { choice.chatId.toString() }, onClick = {
                        val shown = if (choice.username.isNotBlank()) "@${choice.username}" else choice.chatId.toString()
                        channel = shown
                        ScreenLog.action("telegram-collect", "start-read")
                        model.startRead(shown)
                        channels = null
                    })
                }
            }
        }
    }
}
