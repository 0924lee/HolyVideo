package com.holyvideo.app.ui.compose

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.telegram.TelegramAuthGuide
import com.holyvideo.app.telegram.TelegramChatChoice
import com.holyvideo.app.telegram.TelegramInput
import com.holyvideo.app.telegram.TelegramLoginGuide
import com.holyvideo.app.telegram.TelegramPhase
import com.holyvideo.app.ui.TelegramCollectUi
import com.holyvideo.app.ui.TelegramCollectViewModel
import com.holyvideo.app.ui.animatorDurationScale
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorRow
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val HELP_NOTES = listOf(
    "三步" to listOf(
        "先保存 my.telegram.org 的应用密钥。",
        "再登录你的 Telegram 账号。",
        "最后选择频道，生成目录。",
    ),
    "密钥" to listOf(
        "不是验证码、密码或机器人 token。",
        "已保存的密钥和已登录的会话会跳过对应的一步。",
    ),
    "验证码" to listOf(
        "渠道以 Telegram 的返回为准。这里不猜测，也不编造倒计时。",
    ),
    "退出" to listOf(
        "退出登录只删除这台手机上的会话。",
        "清除密钥会连 api_id 和 api_hash 一起删除。目录里的频道编号不受影响。",
    ),
)

private enum class TelegramConfirm {
    Logout,
    Forget,
    Restart,
    EditApi,
}

/** Space under the step bar. Matches the button row's top padding. */
private val TelegramStepGap = 12.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TelegramCollectScreen(
    model: TelegramCollectViewModel,
    onBack: () -> Unit,
    onPlay: (String) -> Unit,
    embedded: Boolean = false,
    active: Boolean = true,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    TelegramCollectForm(
        state = state,
        onSaveApi = model::saveApi,
        onSubmit = model::submitSecret,
        onResend = model::resend,
        onRecovery = model::sendRecovery,
        onRetry = model::retryAuthorization,
        onRestart = model::restartLogin,
        onLogout = model::logout,
        onForget = model::forgetApi,
        onRead = model::startRead,
        onCancel = model::cancel,
        onListChannels = model::loadChannels,
        onDismissChannels = model::dismissChannels,
        onLeaveChannels = model::cancelChannelList,
        onConfirmJoin = model::confirmJoin,
        onConsumeJoin = model::consumeJoin,
        onPlay = { model.catalogId()?.let(onPlay) },
        embedded = embedded,
        active = active,
        onBack = onBack,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TelegramCollectForm(
    state: TelegramCollectUi,
    onSaveApi: (String, String) -> Unit,
    onSubmit: (String) -> Unit,
    onResend: () -> Unit,
    onRecovery: () -> Unit,
    onRetry: () -> Unit,
    onRestart: () -> Unit,
    onLogout: () -> Unit,
    onForget: () -> Unit,
    onRead: (String) -> Unit,
    onCancel: () -> Unit,
    onListChannels: () -> Unit,
    onDismissChannels: () -> Unit,
    onLeaveChannels: () -> Unit,
    onConfirmJoin: (String) -> Unit,
    onConsumeJoin: () -> Unit,
    onPlay: () -> Unit,
    embedded: Boolean,
    active: Boolean,
    onBack: () -> Unit,
) {
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var phoneDraft by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf("") }
    var help by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<TelegramConfirm?>(null) }
    var apiError by remember { mutableStateOf<String?>(null) }
    var hashError by remember { mutableStateOf<String?>(null) }
    var secretError by remember { mutableStateOf<String?>(null) }
    var channelError by remember { mutableStateOf<String?>(null) }
    var successPulse by remember { mutableIntStateOf(0) }
    var failurePulse by remember { mutableIntStateOf(0) }
    var sawBusy by remember { mutableStateOf(false) }
    var submitPhase by remember { mutableStateOf(GuidePhase.Default) }
    var join by remember { mutableStateOf<Pair<String, String>?>(null) }
    val channelHolder = remember { JoinedChannelHolder() }
    val channelAnchor = rememberGlassPopupAnchor()
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val motion = remember(context) {
        val scale = animatorDurationScale(context)
        if (scale <= 0f) 0 else 220
    }
    val guide = state.guide
    val stepCount = 3
    val stepProgress by animateFloatAsState(
        targetValue = (guide.step.coerceIn(0, stepCount).toFloat() / stepCount.toFloat()).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = motion),
        label = "telegram-step-progress",
    )
    val channelLayer: @Composable BoxScope.() -> Unit = { JoinedChannelPopup(channelHolder) }
    SideEffect {
        channelHolder.anchor = channelAnchor
        channelHolder.show = state.channels != null
        if (state.channels != null) channelHolder.choices = state.channels
        channelHolder.onDismiss = onDismissChannels
        channelHolder.onPick = { choice ->
            val shown = if (choice.username.isNotBlank()) "@${choice.username}" else choice.chatId.toString()
            channel = shown
            ScreenLog.action("telegram-collect", "start-read")
            onRead(shown)
            onDismissChannels()
        }
    }
    LaunchedEffect(active) { if (active) ScreenLog.open("telegram-collect") }
    DisposableEffect(Unit) {
        onDispose { onLeaveChannels() }
    }
    LaunchedEffect(state.phase) {
        if (state.phase == TelegramPhase.NeedCredentials) {
            apiId = ""
            apiHash = ""
        }
    }
    LaunchedEffect(state.busy, state.running, state.failed, state.canPlay) {
        val busy = state.busy || state.running
        if (busy) {
            sawBusy = true
        } else if (sawBusy) {
            sawBusy = false
            val ok = !state.failed && (guide.phase != TelegramPhase.Ready || state.canPlay)
            if (ok) successPulse += 1 else failurePulse += 1
        }
    }
    LaunchedEffect(submitPhase) {
        if (submitPhase != GuidePhase.Loading) return@LaunchedEffect
        delay(800)
        if (submitPhase == GuidePhase.Loading && !state.busy && !state.running) failurePulse += 1
    }
    LaunchedEffect(guide.field) {
        apiError = null
        hashError = null
        secretError = null
        channelError = null
        secret = if (guide.field == TelegramInput.Phone) phoneDraft else ""
    }
    LaunchedEffect(state.pendingJoin) {
        if (state.pendingJoin.isNotBlank()) {
            val target = state.pendingJoin
            onConsumeJoin()
            join = target to state.status
        }
    }
    var resendLeft by remember(guide.resendKey) { mutableIntStateOf(guide.resendWaitSeconds) }
    LaunchedEffect(guide.resendKey) {
        var left = guide.resendWaitSeconds
        resendLeft = left
        while (left > 0) {
            delay(1000)
            left -= 1
            resendLeft = left
        }
    }
    val body: @Composable ColumnScope.() -> Unit = {
        val channelOverlay = LocalPageOverlaySlot.current
        SideEffect { channelOverlay?.install(channelLayer) }
        Column(Modifier.fillMaxWidth().animateContentSize(tween(motion))) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading(guide.title) {
                    TextAction("说明", emphasize = true, onClick = { help = true })
                }
                Text(
                    "第${guide.step}步/共${stepCount}步",
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.onSurface,
                    style = styles.footnote1,
                    textAlign = TextAlign.Center,
                )
                LinearProgressIndicator(
                    progress = stepProgress,
                    modifier = Modifier.fillMaxWidth().testTag("telegram-step-progress"),
                )
            }
            AnimatedContent(
                modifier = Modifier.padding(top = TelegramStepGap),
                targetState = guide.step to guide.phase to guide.field,
                transitionSpec = {
                    if (motion == 0) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        fadeIn(tween(motion)) togetherWith fadeOut(tween(motion))
                    }
                },
                label = "telegram-step",
            ) { _ ->
                Column(
                    Modifier.testTag("telegram-step-card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (guide.field == TelegramInput.None && guide.body.isNotBlank()) {
                        Text(guide.body, color = colors.onSurface, style = styles.body2)
                    }
                    when (guide.field) {
                        TelegramInput.Credentials -> CatalogGlassCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                ImportGlassField(
                                    value = apiId,
                                    onValueChange = {
                                        apiId = it
                                        apiError = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = "api_id",
                                    error = apiError,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                )
                                ImportGlassField(
                                    value = apiHash,
                                    onValueChange = {
                                        apiHash = it
                                        hashError = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = "api_hash",
                                    error = hashError,
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                )
                            }
                        }
                        TelegramInput.Channel -> CatalogGlassCard {
                            ImportGlassField(
                                value = channel,
                                onValueChange = {
                                    channel = it
                                    channelError = null
                                },
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                label = guide.fieldLabel,
                                error = channelError,
                                singleLine = true,
                            )
                        }
                        TelegramInput.None -> Unit
                        else -> CatalogGlassCard {
                            ImportGlassField(
                                value = secret,
                                onValueChange = {
                                    secret = it
                                    secretError = null
                                    if (guide.field == TelegramInput.Phone) phoneDraft = it
                                },
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                label = guide.fieldLabel,
                                error = secretError,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = keyboardFor(guide)),
                                visualTransformation = if (guide.maskField) {
                                    PasswordVisualTransformation()
                                } else {
                                    VisualTransformation.None
                                },
                            )
                        }
                    }
                    if (guide.footnote.isNotBlank()) {
                        Text(guide.footnote, color = colors.onSurfaceVariantSummary, style = styles.footnote1)
                    }
                    val link = fragmentLink(guide.footnote)
                    if (link != null) {
                        TextAction("打开 Fragment", emphasize = true, onClick = {
                            ScreenLog.action("telegram-collect", "open-fragment")
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        })
                    }
                }
            }
            val statusColor = if (state.failed) colors.error else colors.onSurface
            val listedOnPage = state.status.startsWith("已列出") || state.status == com.holyvideo.app.telegram.TelegramChannelList.EMPTY
            if (state.status.isNotBlank() && state.status != guide.body && !listedOnPage) {
                Text(
                    state.status,
                    modifier = Modifier.padding(top = 8.dp),
                    color = statusColor,
                    style = styles.body2,
                )
            }
            if (state.busy || state.running) {
                InfiniteProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            val submit = guide.submitLabel
            val submitClick: () -> Boolean = {
                if (!TelegramAuthGuide.allowSubmit(guide, state.busy, state.running)) {
                    false
                } else {
                    val problem = telegramFieldProblem(guide, apiId, apiHash, secret, channel)
                    if (problem != null) {
                        apiError = problem.apiId
                        hashError = problem.apiHash
                        secretError = problem.secret
                        channelError = problem.channel
                        false
                    } else {
                        when (guide.phase) {
                            TelegramPhase.NeedCredentials -> {
                                ScreenLog.action("telegram-collect", "save-api")
                                onSaveApi(apiId, apiHash)
                                true
                            }
                            TelegramPhase.ParametersFailed -> {
                                ScreenLog.action("telegram-collect", "retry-auth")
                                onRetry()
                                true
                            }
                            TelegramPhase.Ready -> {
                                if (channel.contains("t.me/+") || channel.contains("joinchat/")) {
                                    ScreenLog.action("telegram-collect", "confirm-invite")
                                    join = channel to "这是邀请链接。加入后才会读取。"
                                    false
                                } else {
                                    ScreenLog.action("telegram-collect", "start-read")
                                    onRead(channel)
                                    true
                                }
                            }
                            else -> {
                                ScreenLog.action("telegram-collect", "submit-secret")
                                onSubmit(secret)
                                true
                            }
                        }
                    }
                }
            }
            if (submit != null && guide.phase == TelegramPhase.Ready) {
                // The full-width button is the 40.dp minimum plus 13.dp of vertical
                // inset, about 46.dp. This row is 90% of that.
                val rowHeight = 41.dp
                Row(
                    Modifier.fillMaxWidth().padding(top = TelegramStepGap),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GuideButton(
                        label = if (state.running) "读取中" else submit,
                        modifier = Modifier.weight(1f).height(rowHeight).testTag("telegram-step-button"),
                        successCopy = "已开始读取",
                        failureCopy = state.status.lineSequence().firstOrNull()?.take(36)?.ifBlank { null } ?: "没有完成",
                        successPulse = successPulse,
                        failurePulse = failurePulse,
                        minHeight = rowHeight,
                        verticalPadding = 8.dp,
                        enabled = TelegramAuthGuide.allowSubmit(guide, state.busy, state.running),
                        primary = true,
                        onPhase = { submitPhase = it },
                        onClick = submitClick,
                    )
                    GuideButton(
                        label = "选择频道",
                        successCopy = "选择频道",
                        failureCopy = "选择频道",
                        successPulse = 0,
                        failurePulse = 0,
                        modifier = Modifier
                            .weight(1f)
                            .height(rowHeight)
                            .glassPopupAnchorRow(channelAnchor)
                            .onGloballyPositioned { channelHolder.bounds = it.boundsInWindow() },
                        minHeight = rowHeight,
                        verticalPadding = 8.dp,
                        enabled = !state.running && !state.busy,
                        primary = true,
                        onClick = {
                            ScreenLog.action("telegram-collect", "channels")
                            onListChannels()
                            false
                        },
                    )
                }
            } else if (submit != null) {
                Column(Modifier.fillMaxWidth().padding(top = TelegramStepGap)) {
                    GuideButton(
                        label = submit,
                        modifier = Modifier.fillMaxWidth().testTag("telegram-step-button"),
                        successCopy = "已提交",
                        failureCopy = state.status.lineSequence().firstOrNull()?.take(36)?.ifBlank { null } ?: "没有完成",
                        successPulse = successPulse,
                        failurePulse = failurePulse,
                        enabled = TelegramAuthGuide.allowSubmit(guide, state.busy, state.running),
                        primary = true,
                        onPhase = { submitPhase = it },
                        onClick = submitClick,
                    )
                }
            }
            if (guide.resendLabel != null) {
                val ready = resendLeft <= 0
                FullButton(
                    if (ready) guide.resendLabel else "$resendLeft 秒后可${guide.resendLabel}",
                    enabled = ready && !state.busy && !state.running,
                    onClick = {
                        if (!ready || state.busy || state.running) return@FullButton
                        ScreenLog.action("telegram-collect", "resend")
                        onResend()
                    },
                )
            }
            FlowRow(modifier = Modifier.fillMaxWidth()) {
                val recovery = TelegramAuthGuide.recoveryAction(guide)
                if (recovery != null) {
                    TextAction(recovery, enabled = !state.busy && !state.running, onClick = {
                        ScreenLog.action("telegram-collect", "password-recovery")
                        onRecovery()
                    })
                }
                if (guide.alternateLabel != null) {
                    TextAction(guide.alternateLabel, enabled = !state.busy && !state.running, onClick = {
                        confirm = if (guide.alternateLabel == "修改应用密钥") TelegramConfirm.EditApi else TelegramConfirm.Restart
                    })
                }
                if (state.canPlay) {
                    TextAction("播放", emphasize = true, onClick = {
                        ScreenLog.action("telegram-collect", "play")
                        onPlay()
                    })
                }
                if (state.showCancel) {
                    TextAction("取消", onClick = {
                        ScreenLog.action("telegram-collect", "cancel")
                        onCancel()
                    })
                }
            }
            if (state.hasApi || guide.step > 1) {
                SectionLabel("登录", top = 12.dp)
                CatalogGlassCard {
                    ActionRow("退出登录", icon = HolyIcons.Export, onClick = {
                        if (!state.busy && !state.running) confirm = TelegramConfirm.Logout
                    })
                    Hairline()
                    ActionRow("清除密钥", destructive = true, icon = HolyIcons.Trash, onClick = {
                        if (!state.busy && !state.running) confirm = TelegramConfirm.Forget
                    })
                }
            }
        }
    }
    if (embedded) {
        Column(Modifier.fillMaxWidth(), content = body)
    } else {
        HolyPage(title = "从 Telegram 生成", onBack = onBack, pageGlass = true, content = body)
    }
    if (help) {
        PromptDialog(
            title = "Telegram",
            message = "",
            notes = HELP_NOTES,
            confirm = "知道了",
            dismiss = null,
            onConfirm = { help = false },
            onDismiss = { help = false },
        )
    }
    confirm?.let { which ->
        val (title, message, ok) = when (which) {
            TelegramConfirm.Logout -> Triple(
                "退出登录",
                "只删除这台手机上的 Telegram 登录和本地会话。应用密钥还留着。目录不会改。",
                "退出登录",
            )
            TelegramConfirm.Forget -> Triple(
                "清除密钥",
                "会删除应用密钥，以及这台手机上的 Telegram 登录。目录里已经保存的频道和消息编号不会删。",
                "清除密钥",
            )
            TelegramConfirm.Restart -> Triple(
                "回到手机号",
                "会放弃当前这次登录，回到填写手机号。应用密钥还在。目录不会改。",
                "回到手机号",
            )
            TelegramConfirm.EditApi -> Triple(
                "修改应用密钥",
                "会删除已保存的应用密钥和这台手机上的登录。目录不会改。需要重新填写 api_id 和 api_hash。",
                "修改应用密钥",
            )
        }
        PromptDialog(
            title = title,
            message = message,
            confirm = ok,
            destructive = which == TelegramConfirm.Forget,
            onConfirm = {
                ScreenLog.action("telegram-collect", "confirm-${which.name}")
                when (which) {
                    TelegramConfirm.Logout, TelegramConfirm.Restart -> onRestart.takeIf { which == TelegramConfirm.Restart } ?: onLogout
                    TelegramConfirm.Forget, TelegramConfirm.EditApi -> onForget
                }.invoke()
                confirm = null
            },
            onDismiss = { confirm = null },
        )
    }
    join?.let { (target, message) ->
        PromptDialog(
            title = "加入频道",
            message = message,
            confirm = "加入并读取",
            onConfirm = {
                ScreenLog.action("telegram-collect", "confirm-join")
                onConfirmJoin(target)
                join = null
            },
            onDismiss = { join = null },
        )
    }
}

private class JoinedChannelHolder {
    var show by mutableStateOf(false)
    var bounds by mutableStateOf(Rect.Zero)
    var choices by mutableStateOf<List<TelegramChatChoice>>(emptyList())
    var onPick: (TelegramChatChoice) -> Unit = {}
    var onDismiss: () -> Unit = {}
    var anchor: GlassPopupAnchor? = null
}

@Composable
private fun BoxScope.JoinedChannelPopup(holder: JoinedChannelHolder) {
    val anchor = holder.anchor ?: return
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    GlassDropdownPopup(
        show = holder.show,
        onDismissRequest = { holder.onDismiss() },
        anchorBounds = holder.bounds,
        anchor = anchor,
        backdrop = LocalCatalogPageBackdrop.current,
    ) {
            Text(
            "已加入${holder.choices.size}个频道",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            color = colors.onSurface,
            style = styles.title4,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        holder.choices.forEachIndexed { index, choice ->
            if (index > 0) Hairline()
            val label = choice.title.ifBlank { choice.username }.ifBlank { choice.chatId.toString() }
            GlassPopupItem(
                text = label,
                onClick = { holder.onPick(choice) },
            )
        }
    }
}

private fun keyboardFor(guide: TelegramLoginGuide): KeyboardType = when (guide.field) {
    TelegramInput.Phone -> KeyboardType.Phone
    TelegramInput.Email -> KeyboardType.Email
    TelegramInput.Code, TelegramInput.EmailCode, TelegramInput.RecoveryCode -> KeyboardType.Number
    else -> KeyboardType.Text
}

private fun fragmentLink(footnote: String): String? {
    val marker = "打开 "
    val start = footnote.indexOf(marker)
    if (start < 0) return null
    val link = footnote.substring(start + marker.length).trim().trimEnd('。')
    if (!link.startsWith("https://")) return null
    return link
}
