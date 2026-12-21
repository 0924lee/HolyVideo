package com.holyvideo.app.ui.compose

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holyvideo.app.ui.XCollectViewModel
import com.holyvideo.app.ui.animatorDurationScale
import com.holyvideo.app.xcollect.XCollectCopy
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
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
    var cookie by remember { mutableStateOf("") }
    var rememberLogin by remember { mutableStateOf(true) }
    var skipReplies by remember { mutableStateOf(false) }
    var includeRetweets by remember { mutableStateOf(false) }
    var keepForeignVideos by remember { mutableStateOf(false) }
    var limit by remember { mutableStateOf("") }
    var seenClear by remember { mutableIntStateOf(0) }
    var help by remember { mutableStateOf(false) }
    var handleError by remember { mutableStateOf<String?>(null) }
    var cookieError by remember { mutableStateOf<String?>(null) }
    var limitError by remember { mutableStateOf<String?>(null) }
    var successPulse by remember { mutableIntStateOf(0) }
    var failurePulse by remember { mutableIntStateOf(0) }
    var sawRun by remember { mutableStateOf(false) }
    var startPhase by remember { mutableStateOf(GuidePhase.Default) }
    val context = LocalContext.current
    val motion = remember(context) { importMotionMs(animatorDurationScale(context)) }
    val stage = when {
        state.running -> "run"
        state.canPlay -> "ready"
        state.canExport -> "export"
        state.status.isNotBlank() -> "status"
        else -> "idle"
    }
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    LaunchedEffect(active) { if (active) ScreenLog.open("x-collect") }
    LaunchedEffect(state.clearPaste) {
        if (state.clearPaste != seenClear) {
            seenClear = state.clearPaste
            cookie = ""
        }
    }
    LaunchedEffect(startPhase) {
        if (startPhase != GuidePhase.Loading) return@LaunchedEffect
        kotlinx.coroutines.delay(800)
        if (startPhase == GuidePhase.Loading && !state.running) failurePulse += 1
    }
    LaunchedEffect(state.running) {
        if (state.running) {
            sawRun = true
        } else if (sawRun) {
            sawRun = false
            if (state.canPlay || state.canExport) successPulse += 1 else failurePulse += 1
        }
    }
    val actions: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
            GuideButton(
                label = "开始生成",
                successCopy = "已加入目录",
                failureCopy = state.status.lineSequence().firstOrNull()?.take(36)?.ifBlank { null } ?: "没有生成",
                successPulse = successPulse,
                failurePulse = failurePulse,
                enabled = !state.running,
                primary = true,
                onPhase = { startPhase = it },
                onClick = {
                    val handleProblem = FieldChecks.xHandle(handle)
                    val cookieProblem = FieldChecks.xCookie(cookie, state.hasSavedLogin)
                    val limitProblem = FieldChecks.xLimit(limit)
                    handleError = handleProblem
                    cookieError = cookieProblem
                    limitError = limitProblem
                    if (handleProblem != null || cookieProblem != null || limitProblem != null) {
                        return@GuideButton false
                    }
                    ScreenLog.action("x-collect", "start")
                    model.start(
                        handle = handle,
                        userId = "",
                        cookiePaste = cookie,
                        authToken = "",
                        ct0 = "",
                        remember = rememberLogin,
                        skipReplies = skipReplies,
                        includeRetweets = includeRetweets,
                        keepForeignVideos = keepForeignVideos,
                        limit = limit.trim().toIntOrNull() ?: 0,
                    )
                    true
                },
            )
            if (state.canPlay) {
                FullButton("播放目录", primary = true, onClick = {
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
    val cookieLabel = XCollectCopy.cookieLabel(cookie, state.hasSavedLogin)
    val fields: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        SectionHeading("账号") {
            TextAction(XCollectCopy.helpButton, emphasize = true, onClick = { help = true })
        }
        CatalogGlassCard {
            Column(Modifier.padding(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                ImportGlassField(
                    value = handle,
                    onValueChange = {
                        handle = it
                        handleError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = XCollectCopy.handleHint,
                    error = handleError,
                    singleLine = true,
                )
                ImportGlassField(
                    value = cookie,
                    onValueChange = {
                        cookie = it
                        cookieError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = cookieLabel,
                    error = cookieError,
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
        }
        TextAction("忘记登录状态", destructive = true, onClick = {
            ScreenLog.action("x-collect", "forget")
            model.forget()
        })
        SectionHeading("范围")
        CatalogGlassCard {
            ToggleRow(XCollectCopy.remember, "失效前可留空", rememberLogin) { rememberLogin = it }
            Hairline()
            ToggleRow(XCollectCopy.skipReplies, "不收录回复", skipReplies) { skipReplies = it }
            Hairline()
            ToggleRow(XCollectCopy.includeRetweets, "含引用和链接转发", includeRetweets) { includeRetweets = it }
            Hairline()
            ToggleRow(XCollectCopy.keepForeignVideos, "含他人视频和转帖", keepForeignVideos) { keepForeignVideos = it }
            Hairline()
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                ImportGlassField(
                    value = limit,
                    onValueChange = {
                        limit = it
                        limitError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = XCollectCopy.limitHint,
                    error = limitError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
        ImportFade(target = stage, label = "x-progress") { shown ->
            if (shown == "run") {
                InfiniteProgressIndicator(modifier = Modifier.padding(top = 12.dp).align(Alignment.CenterHorizontally))
            }
            if (shown != "idle" && state.status.isNotBlank()) {
                Text(state.status, modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = styles.body2)
            }
        }
    }
    if (embedded) {
        Column(
            Modifier.fillMaxWidth().animateContentSize(tween(motion)),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            fields()
            actions()
        }
    } else {
        HolyPage(
            title = "从 X 生成",
            onBack = onBack,
            footer = { actions() },
            pageGlass = true,
        ) {
            Column(Modifier.fillMaxWidth().animateContentSize(tween(motion))) {
                fields()
            }
        }
    }
    if (help) {
        PromptDialog(
            title = XCollectCopy.helpTitle,
            message = "",
            notes = XCollectCopy.helpSections,
            confirm = "知道了",
            dismiss = null,
            onConfirm = { help = false },
            onDismiss = { help = false },
        )
    }
}
