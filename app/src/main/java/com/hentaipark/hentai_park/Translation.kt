package com.hentaipark.hentai_park

import com.holyvideo.app.R

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import com.holyvideo.app.leepark.miuix3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONTokener
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume

internal const val translationNotice = "内置翻译会将所选标题、简介、标签、评论、正文、字幕、弹幕及搜索词发送至 Google 翻译。若遇限流或连接故障，相关文字会发送至微软翻译。命中当前语言词包的内容、账号凭据、Cookie 和阅读记录不会发送。"
private val translationSlots = Semaphore(2)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TranslationTargets(prefs: ReaderPreferences, selected: Set<String>, enabled: Boolean, change: (Set<String>) -> Unit) {
    Text(prefs.tr("目标语言"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((code, label) in translationLanguages) {
            ParkFilterChip(code in selected, { change(if (code in selected) selected - code else selected + code) },
                label = { Text(label) }, enabled = enabled)
        }
    }
}

@Composable
internal fun KeywordTranslationButton(original: String, prefs: ReaderPreferences,
                                      submit: (List<String>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember(original) { mutableStateOf(false) }
    var chosen by remember(open) { mutableStateOf(prefs.translateTargets) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember(open) { mutableStateOf(false) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(original, open) { onDispose { job?.cancel() } }
    IconButton(onClick = { open = true }) {
        Icon(painterResource(R.drawable.translate_action), prefs.tr("多语言搜索"),
            Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(prefs.tr("多语言搜索")) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(prefs.tr("将关键词翻译为所选语言，同时搜索原词和译词并合并结果。"))
            Text(original.ifBlank { prefs.tr("请先输入搜索关键词") })
            TranslationTargets(prefs, chosen, !busy) { chosen = it }
            if (failed) Text(prefs.tr("翻译失败，请重试"), color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator()
        } }, dismissButton = { TextButton(onClick = { open = false }) { Text(prefs.tr("取消")) } },
        confirmButton = { TextButton(enabled = !busy && original.isNotBlank() && chosen.isNotEmpty(), onClick = {
            busy = true
            failed = false
            job = scope.launch {
                try {
                    prefs.translationTargets(chosen)
                    val terms = coroutineScope {
                        chosen.map { target -> async {
                            try { translate(context,original,target) }
                            catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { null }
                        } }.awaitAll().filterNotNull()
                    }
                    if (terms.isEmpty()) failed = true else {
                        submit((listOf(original) + terms).distinctBy { it.lowercase() })
                        open = false
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { failed = true }
                finally { busy = false }
            }
        }) { Text(prefs.tr("翻译并搜索")) } })
}

internal suspend fun translate(context: Context, original: String, target: String): String {
    return translationSlots.withPermit {
        sourceCall(context) { service, request ->
            buildString {
                var start = 0
                while (start < original.length) {
                    // A CJK code unit may take nine bytes once URL-encoded. Keep
                    // the GET line below 8 KiB even with punctuation-free prose.
                    var end = (start + 800).coerceAtMost(original.length)
                    if (end < original.length) {
                        if (original[end].isLowSurrogate()) end--
                        val boundary = original.lastIndexOfAny(charArrayOf('\n',' ','。','！','？'), end - 1)
                        if (boundary > start) end = boundary + 1
                    }
                    val segment = original.substring(start, end)
                    val content = segment.trim()
                    if (content.isEmpty()) append(segment) else {
                        append(segment.takeWhile(Char::isWhitespace))
                        val value = try { service.translateText(content, target, request) }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (e: Exception) {
                            RuntimeJournal.sourceFailure(RuntimeJournal.Event.Translation, e)
                            try {
                                googleSingleFallback(content, target)
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (fallbackError: Exception) {
                                RuntimeJournal.sourceFailure(RuntimeJournal.Event.Translation, fallbackError)
                                throw e
                            }
                        }
                        append(value)
                        append(segment.takeLastWhile(Char::isWhitespace))
                    }
                    start = end
                }
            }
        }
    }
}

internal fun googleSingleFallbackUrl(host: String, text: String, target: String): String? {
    if (host !in setOf("translate.googleapis.com", "translate.google.com")) return null
    if (text.isBlank() || target.isBlank()) return null
    val query = listOf(
        "client" to "gtx",
        "sl" to "auto",
        "tl" to target,
        "dt" to "t",
        "q" to text,
    ).joinToString("&") { (key, value) ->
        URLEncoder.encode(key, Charsets.UTF_8.name()) + "=" + URLEncoder.encode(value, Charsets.UTF_8.name())
    }
    return "https://$host/translate_a/single?$query"
}

internal fun parseGoogleSingleFallback(raw: String): String? {
    val clean = raw.trim().removePrefix(")]}'").trim()
    if (clean.isEmpty()) return null
    val root = runCatching { JSONTokener(clean).nextValue() }.getOrNull()
    if (root !is JSONArray || root.length() == 0) return null
    val rows = root.optJSONArray(0) ?: return null
    if (rows.opt(0) is String) {
        return (rows.opt(0) as? String)?.trim()?.ifEmpty { null }
    }
    val out = StringBuilder()
    for (i in 0 until rows.length()) {
        val part = rows.optJSONArray(i) ?: continue
        val text = part.opt(0) as? String ?: continue
        if (text.isNotEmpty()) out.append(text)
    }
    return out.toString().trim().ifEmpty { null }
}

/** 原生 /translate_a/t 请求失败时，用旧版客户端一直在用的 /translate_a/single 作为同源备用端点。 */
private fun googleSingleFallback(text: String, target: String): String {
    var lastError: Exception? = null
    for (host in listOf("translate.googleapis.com", "translate.google.com")) {
        val address = googleSingleFallbackUrl(host, text, target) ?: continue
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 9_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0")
                setRequestProperty("Accept", "application/json,text/plain,*/*")
            }
            val code = connection.responseCode
            if (code in 200..299) {
                val raw = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = parseGoogleSingleFallback(raw)
                if (!parsed.isNullOrBlank()) return parsed
                lastError = IOException("invalid translation response")
            } else {
                lastError = IOException("translation HTTP $code")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            lastError = error
        } finally {
            connection?.disconnect()
        }
    }
    throw lastError ?: IOException("translation failed")
}

private suspend fun autoRetryDelay(milliseconds: Long) = suspendCancellableCoroutine<Unit> { continuation ->
    val handler = Handler(Looper.getMainLooper())
    val runnable = Runnable { if (continuation.isActive) continuation.resume(Unit) }
    continuation.invokeOnCancellation { handler.removeCallbacks(runnable) }
    handler.postDelayed(runnable, milliseconds)
}

private class TranslationFeedback(var lastRound: Int = -1)
private val LocalTranslationFeedback = staticCompositionLocalOf { TranslationFeedback() }
private val LocalTranslationRetry = compositionLocalOf<MutableIntState> { error("Missing translation page") }
internal val LocalRemoteTranslator = staticCompositionLocalOf<suspend (Context, String, String) -> String> { { context, original, target ->
    translate(context, original, target)
} }

@Composable
internal fun TranslationPage(identity: Any?, content: @Composable () -> Unit) {
    val retry = remember(identity) { mutableIntStateOf(0) }
    val feedback = remember(identity) { TranslationFeedback() }
    CompositionLocalProvider(LocalTranslationRetry provides retry, LocalTranslationFeedback provides feedback, content = content)
}

@Composable
internal fun translationRetry() = LocalTranslationRetry.current.intValue

internal enum class PageTranslation(val manual: Boolean, val original: Boolean) {
    Default(false, false), Manual(true, false), Original(false, true), ManualOriginal(true, true);

    val pageOverride: Boolean? get() = if (original) false else if (manual) true else null
    fun enabled(prefs: ReaderPreferences) = pageOverride ?: prefs.autoTranslate
    fun showOriginal(value: Boolean) = entries.first { it.manual == manual && it.original == value }
}

@Composable
internal fun PageTranslationAction(
    prefs: ReaderPreferences,
    mode: PageTranslation,
    icon: Boolean,
    tint: androidx.compose.ui.graphics.Color? = null,
    change: (PageTranslation) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val label = prefs.tr("内容翻译")
    val active = mode.enabled(prefs) && !mode.original
    val resolvedTint = if (active) MaterialTheme.colorScheme.primary else tint ?: LocalContentColor.current
    if (icon) IconButton(onClick = { open=true }) { Icon(painterResource(R.drawable.translate_action), label, tint = resolvedTint) }
    else TextButton(onClick = { open=true }) { Text(label) }
    if (open) PageTranslationSheet(prefs, mode, { open=false }, change)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageTranslationSheet(prefs: ReaderPreferences, mode: PageTranslation, dismiss: () -> Unit, change: (PageTranslation) -> Unit) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val retry = LocalTranslationRetry.current
    ModalBottomSheet(onDismissRequest=dismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton(onClick = { change(PageTranslation.Manual); retry.intValue++; dismiss() }, modifier = Modifier.fillMaxWidth()) {
                Text(prefs.tr("翻译当前页面"))
            }
            val auto = prefs.autoTranslate
            ListItem(headlineContent={ Text(prefs.tr("自动翻译可见内容")) },
                modifier=Modifier.toggleable(auto, enabled=!saving, role=Role.Switch) { value ->
                    saving=true
                    scope.launch {
                        try { prefs.autoTranslation(value); failed=false }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { failed=true }
                        finally { saving=false }
                    }
                }, trailingContent={ Switch(checked=auto, onCheckedChange=null) })
            ListItem(headlineContent={ Text(prefs.tr("显示原文（仅当前页面）")) },
                modifier=Modifier.toggleable(mode.original, role=Role.Switch) { change(mode.showOriginal(it)) },
                trailingContent={ Switch(checked=mode.original, onCheckedChange=null) })
            if (failed) Text(prefs.tr("保存失败，请重试"))
        }
    }
}

@Composable
internal fun RemoteText(original: String, active: Boolean, prefs: ReaderPreferences, style: TextStyle = LocalTextStyle.current,
                        maxLines: Int = Int.MAX_VALUE, selectable:Boolean=false, cardTitle: Boolean = false, minLines: Int = 1,
                        silentFailure: Boolean = false, onOverflow: ((Boolean) -> Unit)? = null) {
    RemoteTextContent(
        original = original,
        active = active,
        target = translationCode(prefs.copy.locale()),
        tr = prefs::tr,
        style = style,
        maxLines = maxLines,
        selectable = selectable,
        prefs = prefs,
        cardTitle = cardTitle,
        minLines = minLines,
        silentFailure = silentFailure,
        onOverflow = onOverflow,
    )
}

@Composable
internal fun RemoteTextContent(
    original: String,
    active: Boolean,
    target: String,
    tr: (String) -> String,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    selectable: Boolean = false,
    prefs: ReaderPreferences? = null,
    cardTitle: Boolean = false,
    minLines: Int = 1,
    silentFailure: Boolean = false,
    onOverflow: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val translator = LocalRemoteTranslator.current
    var translated by remember(original, target, active) { mutableStateOf<String?>(null) }
    var failed by remember(original, target, active) { mutableStateOf(false) }
    var attempt by remember(original, target) { mutableIntStateOf(0) }
    var autoRetries by remember(original, target, active) { mutableIntStateOf(0) }
    val feedback = LocalTranslationFeedback.current
    val round = translationRetry()
    LaunchedEffect(original, target, active, attempt, round, autoRetries) {
        if (!active || original.isBlank() || translated != null) return@LaunchedEffect
        failed = false
        try { translated = translator(context, original, target) }
        catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            // 自动翻译只有一次延迟重试，避免断网/限流时对每个段落刷请求或刷错误按钮；
            // 手动翻译（round > 0）仍按原有逻辑显示失败按钮/提示。
            if (round == 0 && autoRetries < 1 && error !is uniffi.park_ffi.SourceFailure.Limit) {
                autoRetryDelay(900L)
                autoRetries++
                return@LaunchedEffect
            }
            if (silentFailure || (round == 0 && !cardTitle)) {
                // 自动翻译失败保留原文，不在每个段落下方刷屏重试按钮
            } else if (!cardTitle) failed = true
            else if (round > 0 && feedback.lastRound != round) {
                feedback.lastRound = round
                val message = if (error is uniffi.park_ffi.SourceFailure.Limit)
                    "内容翻译请求过于频繁或额度已用尽，请稍后重试" else "翻译失败，请重试"
                android.widget.Toast.makeText(context, tr(message), android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    if (selectable && prefs != null) SelectableArticleText(translated ?: original, prefs, style)
    else Text(translated ?: original, style = style, minLines = minLines, maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        onTextLayout = { onOverflow?.invoke(it.hasVisualOverflow) })
    if (failed) TextButton(onClick = { attempt++ }) { Text(tr("翻译失败，请重试")) }
}
