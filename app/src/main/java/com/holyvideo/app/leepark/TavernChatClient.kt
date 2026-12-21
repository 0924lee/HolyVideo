package com.holyvideo.app.leepark

import android.content.Context
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy as JavaProxy
import java.net.URI
import java.util.concurrent.TimeUnit

/** 酒馆生成请求异常：code 对齐旧 TavernApiException 分类，status 为 HTTP 状态。 */
class TavernChatException(val code: String, val status: Int? = null) : Exception(code)

/** 酒馆本轮 prompt 附加信息：世界书命中数、历史裁剪、扩展不受支持标记。 */
data class TavernPromptInfo(
    val matchedEntries: Int,
    val trimmed: Boolean,
    val unsupportedLore: Boolean,
    val explanations: List<JSONObject> = emptyList(),
)

data class TavernEndpoint(val base: String, val target: String)
data class TavernEndpointValidation(val endpoint: TavernEndpoint?, val failureCode: String?)

/** 酒馆 UI 纯逻辑：配置校验、prompt 解析、SSE 流解析与错误/状态文案（可单测）。 */
object TavernChatLogic {
    const val DEFAULT_SYSTEM_PROMPT = "生成的所有内容请使用简体中文回复。"
    const val MAX_TOKENS_CONTEXT = 65536

    /** 对齐旧 TavernApiSettings.validateBaseUrl + chat/completions 目标拼接。 */
    fun validateEndpoint(baseUrl: String, apiKey: String): TavernEndpointValidation {
        val raw = baseUrl.trim()
        if (raw.isEmpty() || raw.length > 2048) return TavernEndpointValidation(null, "invalid_base")
        val uri = runCatching { URI(raw) }.getOrNull() ?: return TavernEndpointValidation(null, "invalid_base")
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.trim()?.trim('[', ']')?.lowercase().orEmpty()
        if (host.isEmpty() || !uri.userInfo.isNullOrEmpty() || uri.rawQuery != null || uri.rawFragment != null ||
            (scheme != "https" && scheme != "http")
        ) return TavernEndpointValidation(null, "invalid_base")
        val local = host == "localhost" || host == "127.0.0.1" || host == "::1"
        if (scheme == "http" && !local) return TavernEndpointValidation(null, "invalid_base")
        if (apiKey.length > 4096 || apiKey.any { it.code in 0..0x1f || it.code == 0x7f }) {
            return TavernEndpointValidation(null, "invalid_base")
        }
        if (scheme == "http" && apiKey.isNotEmpty()) return TavernEndpointValidation(null, "insecure_key")
        val base = raw.trimEnd('/')
        return TavernEndpointValidation(TavernEndpoint(base, "$base/chat/completions"), null)
    }

    fun buildPromptConfig(api: TavernApiConfig): JSONObject = JSONObject().apply {
        put("baseUrl", api.baseUrl.trim().trimEnd('/'))
        put("model", api.model.trim())
        put("key", api.apiKey)
        put("temperature", api.temperature.coerceIn(0.0, 2.0))
        put("maxTokens", api.maxTokens.coerceIn(1, 32768))
        put("contextTokens", MAX_TOKENS_CONTEXT)
        put("systemPrompt", api.systemPrompt.ifBlank { DEFAULT_SYSTEM_PROMPT })
    }

    /** 解析 Rust TavernChat.prompt 返回的 explanations/trimmed，计算旧版 matched 世界书命中数。 */
    fun parsePromptInfo(raw: String): TavernPromptInfo {
        val root = runCatching { JSONObject(raw) }.getOrNull()
            ?: return TavernPromptInfo(0, false, false)
        val list = ArrayList<JSONObject>()
        var matched = 0
        var unsupported = false
        val arr = root.optJSONArray("explanations")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                list.add(row)
                when (row.optString("reason")) {
                    "keyword", "constant" -> matched++
                    "unsupported" -> unsupported = true
                }
            }
        }
        return TavernPromptInfo(matched, root.optBoolean("trimmed", false), unsupported, list)
    }

    /** 旧版本轮提示词文本：模型名 + 每条 prompt message 的 role 与 content。 */
    fun formatLastPrompt(model: String, rawPrompt: String): String {
        val root = runCatching { JSONObject(rawPrompt) }.getOrNull() ?: return rawPrompt
        val messages = root.optJSONArray("messages") ?: return rawPrompt
        val parts = ArrayList<String>()
        parts.add(model)
        for (i in 0 until messages.length()) {
            val m = messages.optJSONObject(i) ?: continue
            parts.add("${m.optString("role")}\n${m.optString("content")}")
        }
        return parts.joinToString("\n\n")
    }

    /** 旧版状态栏失败文案（switch _chat.failure.code）。 */
    fun failureMessage(code: String?, status: Int? = null): String = when (code) {
        "length" -> "回复达到输出上限，可继续生成。"
        "cancelled" -> "已停止生成"
        "http" -> "AI 服务返回 HTTP ${status ?: 0}"
        "context_too_large" -> "角色设定或消息过长，无法发送"
        "book_missing" -> "关联的世界书已不存在"
        "insecure_key" -> "HTTP 本机服务不能携带 API Key"
        "invalid_base" -> "AI 服务地址无效，请检查设置"
        else -> "AI 服务连接失败，请检查设置后重试"
    }

    /** 消息气泡下方状态说明（旧版 status = length / 其他非 complete）。 */
    fun messageStatusNote(status: String?): String? {
        if (status.isNullOrBlank() || status == "complete") return null
        return if (status == "length") "回复达到输出上限，可继续生成。" else "回复尚未完成，可继续生成。"
    }

    /** 解析旧版 `proxy` 设置（host:port，可带 http:// 前缀）；无效返回 null。 */
    fun parseHttpProxy(value: String?): Pair<String, Int>? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val addr = raw.replaceFirst(Regex("^https?://", RegexOption.IGNORE_CASE), "").trimEnd('/')
        if (addr.contains('/') || addr.contains('@')) return null
        val idx = if (addr.startsWith("[")) {
            val end = addr.indexOf(']')
            if (end <= 1 || end + 1 >= addr.length || addr[end + 1] != ':') return null
            end + 1
        } else addr.lastIndexOf(':')
        if (idx <= 0 || idx >= addr.length - 1) return null
        val host = addr.substring(0, idx).trim('[', ']').trim()
        val port = addr.substring(idx + 1).toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return host to port
    }

    fun orderedLineIndexes(selected: Int, preferred: Int, count: Int): List<Int> {
        if (count <= 0) return emptyList()
        val out = LinkedHashSet<Int>()
        if (selected in 0 until count) out.add(selected)
        if (preferred in 0 until count) out.add(preferred)
        for (i in 0 until count) out.add(i)
        return out.toList()
    }
}

/** 旧版 TavernGeneration.send 的 SSE 解析（逐行输入，解析 data 事件、usage 与 finish_reason）。 */
class TavernSseParser {
    private val event = StringBuilder()
    var done: Boolean = false
        private set
    var totalTokens: Int? = null
        private set
    var finishReason: String = ""
        private set
    private var sawContent = false

    fun feedLine(rawLine: String): List<String> {
        if (rawLine.length > 1024 * 1024) throw TavernChatException("response")
        val line = rawLine.trimEnd('\r')
        if (line.isEmpty()) return parseEvent()
        if (line.startsWith("data:")) {
            if (event.isNotEmpty()) event.append('\n')
            event.append(line.substring(5).trimStart())
            if (event.length > 1024 * 1024) throw TavernChatException("response")
        }
        return emptyList()
    }

    fun finish(): List<String> {
        val tail = if (event.isNotEmpty()) parseEvent() else emptyList()
        if (done && !sawContent && finishReason == "length") throw TavernChatException("length")
        if (!done || !sawContent) throw TavernChatException("incomplete")
        if (finishReason.isNotEmpty() && finishReason !in setOf("stop", "length")) {
            throw TavernChatException("response")
        }
        return tail
    }

    private fun parseEvent(): List<String> {
        val data = event.toString()
        event.clear()
        if (data.isEmpty()) return emptyList()
        if (data == "[DONE]") {
            done = true
            return emptyList()
        }
        val json = runCatching { JSONObject(data) }.getOrElse { throw TavernChatException("response") }
        if (json.has("error") && !json.isNull("error")) throw TavernChatException("response")
        val usage = json.optJSONObject("usage")
        if (usage != null && usage.has("total_tokens") && !usage.isNull("total_tokens")) {
            val tokens = usage.optInt("total_tokens", Int.MIN_VALUE)
            if (tokens != Int.MIN_VALUE) totalTokens = tokens
        }
        val choices = json.optJSONArray("choices")
        if (choices == null || choices.length() == 0) return emptyList()
        val choice = choices.optJSONObject(0) ?: throw TavernChatException("response")
        val fr = choice.opt("finish_reason")
        if (fr is String) finishReason = fr
        val delta = choice.optJSONObject("delta") ?: return emptyList()
        if (delta.isNull("content")) return emptyList()
        val contentValue = delta.opt("content")
        if (contentValue !is String) throw TavernChatException("response")
        if (contentValue.isEmpty()) return emptyList()
        sawContent = true
        return listOf(contentValue)
    }
}

data class TavernStreamOutcome(
    val text: String,
    val failureCode: String?,
    val httpStatus: Int?,
    val finishReason: String,
    val totalTokens: Int?,
    val cancelled: Boolean,
)

/**
 * 原生酒馆对话流式生成：保持旧版 OpenAI 兼容 /chat/completions SSE 行为（禁重定向、
 * 不继承站点 Cookie、系统信任链、可选 HTTP 代理）并解析 usage/finish_reason；
 * 会话状态仍由 Rust TavernChat（begin/checkpoint/finish/change）持久化。
 */
suspend fun streamTavernReply(
    context: Context,
    api: TavernApiConfig,
    messages: JSONArray,
    job: TavernAiJob,
    onDelta: (String) -> Unit,
): TavernStreamOutcome = withContext(Dispatchers.IO) {
    val check = TavernChatLogic.validateEndpoint(api.baseUrl, api.apiKey)
    if (check.failureCode != null || check.endpoint == null) {
        return@withContext TavernStreamOutcome("", check.failureCode ?: "invalid_base", null, "", null, false)
    }
    val endpoint = check.endpoint
    val text = StringBuilder()
    val parser = TavernSseParser()
    var failure: TavernChatException? = null
    val builder = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .cache(null)
    val proxySetting = runCatching { ParkBlocklist.readSettings(context).optString("proxy") }.getOrDefault("")
    TavernChatLogic.parseHttpProxy(proxySetting)?.let { (host, port) ->
        builder.proxy(JavaProxy(JavaProxy.Type.HTTP, InetSocketAddress(host, port)))
    }
    val client = builder.build()
    val payload = JSONObject()
        .put("model", api.model)
        .put("messages", messages)
        .put("stream", true)
        .put("temperature", api.temperature)
        .put("max_tokens", api.maxTokens)
        .toString()
    val requestBuilder = Request.Builder()
        .url(endpoint.target)
        .header("Content-Type", "application/json")
        .header("Accept", "text/event-stream")
        .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
    if (api.apiKey.isNotEmpty()) requestBuilder.header("Authorization", "Bearer ${api.apiKey}")
    val call = client.newCall(requestBuilder.build())
    job.attachCall(call)
    val coroutineJob = currentCoroutineContext()[Job]
    val hook = coroutineJob?.invokeOnCompletion { if (it != null) runCatching { call.cancel() } }
    try {
        if (job.cancelled) {
            failure = TavernChatException("cancelled")
            return@withContext TavernStreamOutcome("", "cancelled", null, "", null, true)
        }
        call.execute().use { response ->
            if (!response.isSuccessful) {
                failure = TavernChatException("http", response.code)
                return@use
            }
            val source = response.body.source()
            while (!parser.done) {
                if (job.cancelled) throw TavernChatException("cancelled")
                val line = source.readUtf8Line() ?: break
                val deltas = parser.feedLine(line)
                for (d in deltas) {
                    text.append(d)
                    onDelta(d)
                }
            }
            if (!job.cancelled) {
                val tail = parser.finish()
                for (d in tail) {
                    text.append(d)
                    onDelta(d)
                }
            }
        }
    } catch (cancel: CancellationException) {
        failure = TavernChatException("cancelled")
    } catch (e: TavernChatException) {
        failure = e
    } catch (e: IOException) {
        failure = if (job.cancelled) TavernChatException("cancelled") else TavernChatException("network")
    } catch (e: Throwable) {
        failure = if (job.cancelled) TavernChatException("cancelled") else TavernChatException("network")
    } finally {
        hook?.dispose()
        job.detachCall(call)
        runCatching { client.connectionPool.evictAll() }
        runCatching { client.dispatcher.executorService.shutdown() }
    }
    TavernStreamOutcome(
        text = text.toString(),
        failureCode = failure?.code,
        httpStatus = failure?.status,
        finishReason = parser.finishReason,
        totalTokens = parser.totalTokens,
        cancelled = job.cancelled || failure?.code == "cancelled",
    )
}


data class TavernInlineSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val link: Boolean = false,
)

data class TavernMarkdownLine(
    val spans: List<TavernInlineSpan>,
    val heading: Int = 0,
    val codeBlock: Boolean = false,
    val bullet: Boolean = false,
    val quote: Boolean = false,
)

/**
 * 酒馆消息 Markdown 展示纯逻辑（对齐旧版 MarkdownBody + imageBuilder 仅显示 alt 文本，
 * 不执行 HTML/脚本、不自动请求外部图片）。支持标题、粗体、斜体、行内代码、删除线、
 * 链接（仅显示样式，不自动打开）、图片 alt、列表、引用与围栏代码块。
 */
object TavernMarkdownLogic {
    private fun parseInline(raw: String, style: TavernInlineSpan, out: MutableList<TavernInlineSpan>) {
        fun emit(text: String) {
            if (text.isNotEmpty()) out.add(style.copy(text = text))
        }
        var i = 0
        while (i < raw.length) {
            val rest = raw.substring(i)
            when {
                rest.startsWith("**") || rest.startsWith("__") -> {
                    val marker = raw.substring(i, i + 2)
                    val end = raw.indexOf(marker, i + 2)
                    if (end > i + 2) {
                        parseInline(raw.substring(i + 2, end), style.copy(bold = true), out)
                        i = end + 2
                    } else { emit(raw[i].toString()); i++ }
                }
                rest.startsWith("~~") -> {
                    val end = raw.indexOf("~~", i + 2)
                    if (end > i + 2) {
                        parseInline(raw.substring(i + 2, end), style.copy(strike = true), out)
                        i = end + 2
                    } else { emit("~"); i++ }
                }
                raw[i] == '`' -> {
                    val end = raw.indexOf('`', i + 1)
                    if (end > i + 1) {
                        out.add(style.copy(text = raw.substring(i + 1, end), code = true))
                        i = end + 1
                    } else { emit("`"); i++ }
                }
                rest.startsWith("![") -> {
                    val closeLabel = raw.indexOf(']', i + 2)
                    if (closeLabel > i + 2 && closeLabel + 1 < raw.length && raw[closeLabel + 1] == '(') {
                        val closeUrl = raw.indexOf(')', closeLabel + 2)
                        if (closeUrl > closeLabel + 2) {
                            // 图片不自动加载：仅输出 alt 文本（与旧 imageBuilder 一致）。
                            parseInline(raw.substring(i + 2, closeLabel), style.copy(link = false), out)
                            i = closeUrl + 1
                            continue
                        }
                    }
                    emit("!"); i++
                }
                raw[i] == '[' -> {
                    val closeLabel = raw.indexOf(']', i + 1)
                    if (closeLabel > i + 1 && closeLabel + 1 < raw.length && raw[closeLabel + 1] == '(') {
                        val closeUrl = raw.indexOf(')', closeLabel + 2)
                        if (closeUrl > closeLabel + 2) {
                            val label = raw.substring(i + 1, closeLabel)
                            out.add(TavernInlineSpan(label, style.bold, style.italic, style.code, style.strike, link = true))
                            i = closeUrl + 1
                            continue
                        }
                    }
                    emit("["); i++
                }
                raw[i] == '*' || raw[i] == '_' -> {
                    val end = raw.indexOf(raw[i], i + 1)
                    if (end > i + 1) {
                        parseInline(raw.substring(i + 1, end), style.copy(italic = true), out)
                        i = end + 1
                    } else { emit(raw[i].toString()); i++ }
                }
                else -> {
                    var next = i + 1
                    while (next < raw.length) {
                        val s = raw.substring(next)
                        if (s.startsWith("**") || s.startsWith("__") || s.startsWith("~~") ||
                            s.startsWith("![") || raw[next] == '`' || raw[next] == '[' ||
                            raw[next] == '*' || raw[next] == '_'
                        ) break
                        next++
                    }
                    emit(raw.substring(i, next))
                    i = next
                }
            }
        }
    }

    fun parse(text: String): List<TavernMarkdownLine> {
        val lines = ArrayList<TavernMarkdownLine>()
        var codeFence = false
        for (rawLine in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            val trimmed = rawLine.trimStart()
            if (trimmed.startsWith("```")) {
                codeFence = !codeFence
                continue
            }
            if (codeFence) {
                lines.add(TavernMarkdownLine(if (rawLine.isEmpty()) emptyList() else listOf(TavernInlineSpan(rawLine, code = true)), codeBlock = true))
                continue
            }
            var heading = 0
            while (heading < trimmed.length && trimmed[heading] == '#' && heading < 6) heading++
            if (heading > 0 && trimmed.getOrNull(heading) == ' ') {
                val content = trimmed.substring(heading + 1)
                val spans = ArrayList<TavernInlineSpan>()
                parseInline(content, TavernInlineSpan("", bold = true), spans)
                lines.add(TavernMarkdownLine(spans, heading = heading))
                continue
            }
            if (trimmed.startsWith("> ")) {
                val spans = ArrayList<TavernInlineSpan>()
                parseInline(trimmed.substring(2), TavernInlineSpan("", italic = true), spans)
                lines.add(TavernMarkdownLine(spans, quote = true))
                continue
            }
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")) {
                val spans = ArrayList<TavernInlineSpan>()
                parseInline(trimmed.substring(2), TavernInlineSpan(""), spans)
                lines.add(TavernMarkdownLine(spans, bullet = true))
                continue
            }
            if (rawLine.isEmpty()) {
                lines.add(TavernMarkdownLine(emptyList()))
                continue
            }
            val spans = ArrayList<TavernInlineSpan>()
            parseInline(rawLine, TavernInlineSpan(""), spans)
            lines.add(TavernMarkdownLine(spans))
        }
        return lines
    }
}

fun renderTavernMarkdown(text: String, linkColor: Color): AnnotatedString {
    val lines = TavernMarkdownLogic.parse(text)
    return buildAnnotatedString {
        lines.forEachIndexed { index, line ->
            if (index > 0) append('\n')
            if (line.bullet) append("• ")
            if (line.quote) append("│ ")
            val baseWeight = if (line.heading > 0) FontWeight.Bold else FontWeight.Normal
            line.spans.forEach { span ->
                val style = SpanStyle(
                    fontWeight = if (span.bold) FontWeight.Bold else baseWeight,
                    fontStyle = if (span.italic) FontStyle.Italic else null,
                    fontFamily = if (span.code) FontFamily.Monospace else null,
                    textDecoration = when {
                        span.code || span.link -> TextDecoration.Underline
                        span.strike -> TextDecoration.LineThrough
                        else -> null
                    },
                    color = if (span.link) linkColor else Color.Unspecified,
                )
                pushStyle(style)
                append(span.text)
                pop()
            }
        }
    }
}
