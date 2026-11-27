package com.holyvideo.app.ui.compose

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.pikpak.PikPakFolder
import com.holyvideo.app.ui.PikPakCollectUi
import com.holyvideo.app.ui.animatorDurationScale
import com.holyvideo.app.ui.PikPakCollectViewModel
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun PikPakCollectScreen(
    model: PikPakCollectViewModel,
    onPlay: (String) -> Unit,
    embedded: Boolean = false,
    active: Boolean = true,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    // Stay composed while another method is showing. The parent collapses this
    // form to height 0, and the form's own animateContentSize eases it in the
    // same way as the other import methods. Login and import still start only
    // from the buttons.
    LaunchedEffect(active) {
        if (active) ScreenLog.open(if (embedded) "pikpak-collect" else "pikpak-page")
    }
    PikPakCollectForm(
        state = state,
        onLogin = model::login,
        onLogout = model::logout,
        onForget = model::forget,
        onOpen = model::open,
        onUp = model::up,
        onImport = model::importHere,
        onCancel = model::cancel,
        onRetry = model::retry,
        onPlay = { model.catalogId()?.let(onPlay) },
    )
}

@Composable
internal fun PikPakCollectForm(
    state: PikPakCollectUi,
    onLogin: (String, String, Boolean) -> Unit,
    onLogout: () -> Unit,
    onForget: () -> Unit,
    onOpen: (PikPakFolder) -> Unit,
    onUp: () -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onPlay: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberPassword by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf("") }
    var accountError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var loginSuccess by remember { mutableIntStateOf(0) }
    var loginFailure by remember { mutableIntStateOf(0) }
    var importSuccess by remember { mutableIntStateOf(0) }
    var importFailure by remember { mutableIntStateOf(0) }
    var sawBusy by remember { mutableStateOf(false) }
    var sawImport by remember { mutableStateOf(false) }
    var loginPhase by remember { mutableStateOf(GuidePhase.Default) }
    var importPhase by remember { mutableStateOf(GuidePhase.Default) }
    val context = LocalContext.current
    val motion = remember(context) { importMotionMs(animatorDurationScale(context)) }
    LaunchedEffect(state.busy, state.loggedIn, state.failed, state.importing) {
        if (state.importing) return@LaunchedEffect
        if (state.busy) {
            sawBusy = true
        } else if (sawBusy) {
            sawBusy = false
            if (state.loggedIn && !state.failed) loginSuccess += 1 else loginFailure += 1
        }
    }
    LaunchedEffect(loginPhase) {
        if (loginPhase != GuidePhase.Loading) return@LaunchedEffect
        kotlinx.coroutines.delay(800)
        if (loginPhase == GuidePhase.Loading && !state.busy && !state.importing) loginFailure += 1
    }
    LaunchedEffect(importPhase) {
        if (importPhase != GuidePhase.Loading) return@LaunchedEffect
        kotlinx.coroutines.delay(800)
        if (importPhase == GuidePhase.Loading && !state.importing) importFailure += 1
    }
    LaunchedEffect(state.importing, state.failed, state.canPlay) {
        if (state.importing) {
            sawImport = true
        } else if (sawImport) {
            sawImport = false
            if (!state.failed && state.canPlay) importSuccess += 1 else importFailure += 1
        }
    }
    val showLogin = !state.loggedIn || loginPhase != GuidePhase.Default
    val progress = when {
        state.importing -> "import"
        state.canPlay -> "ready"
        state.failed -> "error"
        state.status.isNotBlank() -> "status"
        else -> "idle"
    }
    Column(
        Modifier
            .testTag("pikpak-form")
            .fillMaxWidth()
            .padding(top = 12.dp)
            .animateContentSize(tween(motion)),
    ) {
        ImportFade(target = showLogin, label = "pikpak-session") { signingIn ->
            if (signingIn) {
            ImportGlassField(
                value = account,
                onValueChange = {
                    account = it
                    accountError = null
                },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                label = "账号",
                error = accountError,
                singleLine = true,
            )
            ImportGlassField(
                value = password,
                onValueChange = {
                    password = it
                    passwordError = null
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                label = "密码",
                error = passwordError,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            TextAction(
                if (rememberPassword) "记住密码：开" else "记住密码：关",
                enabled = !state.busy,
                onClick = { rememberPassword = !rememberPassword },
            )
            GuideButton(
                label = "登录",
                successCopy = "已登录",
                failureCopy = state.status.lineSequence().firstOrNull()?.take(36)?.ifBlank { null } ?: "没有登录",
                successPulse = loginSuccess,
                failurePulse = loginFailure,
                enabled = !state.busy,
                primary = true,
                onPhase = { loginPhase = it },
                onClick = {
                    val accountProblem = FieldChecks.required(account, "请填写账号。")
                    val passwordProblem = FieldChecks.required(password, "请填写密码。")
                    accountError = accountProblem
                    passwordError = passwordProblem
                    if (accountProblem != null || passwordProblem != null) {
                        return@GuideButton false
                    }
                    ScreenLog.action("pikpak", "login")
                    onLogin(account, password, rememberPassword)
                    password = ""
                    true
                },
            )
            } else {
            val where = state.path.joinToString(" / ") { it.name }.ifBlank { "网盘根目录" }
            CatalogGlassCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        "已登录 ${state.account}",
                        color = colors.onSurfaceVariantSummary,
                        style = styles.footnote1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        where,
                        modifier = Modifier.padding(top = 4.dp),
                        color = colors.onSurface,
                        style = styles.body1,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (state.path.isNotEmpty()) {
                Column(Modifier.padding(top = 8.dp)) {
                    CatalogGlassCard {
                        ActionRow("上一级", icon = HolyIcons.Back, onClick = onUp)
                    }
                }
            }
            Column(Modifier.padding(top = 12.dp)) {
                GuideButton(
                    label = "用这个文件夹",
                    successCopy = "已导入",
                    failureCopy = state.status.lineSequence().firstOrNull()?.take(36)?.ifBlank { null } ?: "没有导入",
                    successPulse = importSuccess,
                    failurePulse = importFailure,
                    enabled = !state.busy,
                    primary = true,
                    onPhase = { importPhase = it },
                    onClick = {
                        ScreenLog.action("pikpak", "import")
                        onImport()
                        true
                    },
                )
            }
            if (state.importing) {
                Column(Modifier.padding(top = 8.dp)) {
                    FullButton("取消", enabled = true, onClick = onCancel)
                }
            }
            if (state.canPlay) {
                Column(Modifier.padding(top = 8.dp)) {
                    FullButton("播放", enabled = true, primary = true, onClick = onPlay)
                }
            }
            SectionLabel("子文件夹")
            when {
                state.busy && !state.importing && state.folders.isEmpty() && !state.failed -> {
                    InfiniteProgressIndicator(Modifier.padding(vertical = 8.dp))
                }
                state.failed && !state.importing -> {
                    CatalogGlassCard {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(state.status, color = colors.error, style = styles.body2, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                        Hairline()
                        ActionRow("重试", icon = HolyIcons.Loop, onClick = onRetry)
                    }
                }
                state.folders.isEmpty() -> {
                    CatalogGlassCard {
                        Text(
                            "这个位置没有子文件夹。上面的按钮仍会导入这里的视频。",
                            modifier = Modifier.padding(16.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = styles.body2,
                        )
                    }
                }
                else -> {
                    val visibleRows = 6
                    val scroll = state.folders.size > visibleRows
                    val rows = state.folders.size.coerceAtMost(visibleRows)
                    val folderScroll = rememberScrollState()
                    CatalogGlassCard {
                        Column(
                            Modifier
                                .height((rows * 64).dp)
                                .then(if (scroll) Modifier.verticalScroll(folderScroll) else Modifier)
                                .testTag("pikpak-folder-list"),
                        ) {
                            state.folders.forEachIndexed { index, folder ->
                                FolderRow(
                                    name = folder.name,
                                    enabled = !state.importing && !state.busy,
                                    onClick = { onOpen(folder) },
                                )
                                if (index < state.folders.lastIndex) Hairline()
                            }
                        }
                    }
                    if (scroll) {
                        Footnote("列表可以上下滑动。用这个文件夹导入的是当前位置，不是只导入滑到的那几行。")
                    }
                }
            }
            SectionLabel("登录")
            CatalogGlassCard {
                ActionRow("退出登录", icon = HolyIcons.Export, onClick = { confirm = "logout" })
                Hairline()
                ActionRow("清除登录", destructive = true, icon = HolyIcons.Trash, onClick = { confirm = "forget" })
            }
            }
        }
        ImportFade(target = progress, label = "pikpak-progress") { stage ->
            if (stage == "import" && state.busy) {
                InfiniteProgressIndicator(Modifier.padding(top = 16.dp))
            }
            val showStatus = stage == "import" || stage == "ready" || stage == "status" ||
                (stage == "error" && !state.loggedIn)
            if (showStatus && state.status.isNotBlank()) {
                Text(
                    state.status,
                    modifier = Modifier.padding(top = 8.dp),
                    color = if (state.failed) colors.error else colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                )
            }
        }
        if (confirm == "logout") {
            Text("退出登录只删这台手机上的登录。目录不改。", color = colors.onSurface, style = styles.footnote1)
            TextAction("确认退出", destructive = true, onClick = {
                confirm = ""
                onLogout()
            })
            TextAction("取消", onClick = { confirm = "" })
        }
        if (confirm == "forget") {
            Text("清除登录会连记住的密码一起删。目录不改。", color = colors.onSurface, style = styles.footnote1)
            TextAction("确认清除", destructive = true, onClick = {
                confirm = ""
                onForget()
            })
            TextAction("取消", onClick = { confirm = "" })
        }
    }
}

@Composable
private fun FolderRow(name: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(HolyIcons.Folder, contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.onSurface)
        Text(
            name,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
            style = MiuixTheme.textStyles.body1,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            HolyIcons.Chevron,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = colors.onSurfaceVariantSummary,
        )
    }
}
