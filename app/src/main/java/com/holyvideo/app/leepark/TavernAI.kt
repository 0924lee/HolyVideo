package com.holyvideo.app.leepark

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.Request
import uniffi.park_ffi.TavernOutput
import uniffi.park_ffi.reviewTavernProposal

/** AI 服务请求句柄：支持取消正在进行的流式生成。 */
class TavernAiJob {
    val request = Request()
    @Volatile var cancelled = false
        private set
    @Volatile private var call: okhttp3.Call? = null

    fun attachCall(value: okhttp3.Call) {
        call = value
        if (cancelled) runCatching { value.cancel() }
    }

    fun detachCall(value: okhttp3.Call) {
        if (call === value) call = null
    }

    fun cancel() {
        cancelled = true
        runCatching { request.cancel() }
        runCatching { call?.cancel() }
    }

    fun close() {
        runCatching { request.close() }
        runCatching { call?.cancel() }
    }
}

/** 复用原生酒馆 AI 配置流式调用 Rust generateTavern；onDelta 在调用方上下文中回调。 */
suspend fun tavernAiGenerate(
    runtime: LeeParkRuntime,
    context: android.content.Context,
    messages: JSONArray,
    job: TavernAiJob,
    onDelta: suspend (String) -> Unit,
): String = coroutineScope {
    val cfg = TavernNativeConfig.read(context)
        ?: throw IllegalStateException("请先在酒馆设置中配置 AI 服务")
    if (cfg.baseUrl.isBlank() || cfg.model.isBlank() || cfg.apiKey.isBlank()) {
        throw IllegalStateException("请先在酒馆设置中配置 AI 服务")
    }
    val payload = JSONArray()
    if (cfg.systemPrompt.isNotBlank()) {
        payload.put(JSONObject().put("role", "system").put("content", cfg.systemPrompt))
    }
    for (i in 0 until messages.length()) payload.put(messages.getJSONObject(i))
    val channel = Channel<String>(Channel.UNLIMITED)
    val text = StringBuilder()
    val consumer = launch {
        for (delta in channel) {
            text.append(delta)
            onDelta(delta)
        }
    }
    try {
        withContext(Dispatchers.IO) {
            runtime.source.generateTavern(
                cfg.baseUrl, cfg.model, cfg.apiKey, payload.toString(),
                cfg.temperature.coerceIn(0.0, 2.0),
                cfg.maxTokens.coerceIn(1, 32768).toUInt(),
                job.request,
                object : TavernOutput {
                    override fun delta(text: String) {
                        channel.trySend(text)
                    }
                },
            )
        }
    } finally {
        channel.close()
        consumer.join()
        job.close()
    }
    if (job.cancelled) throw CancellationException("cancelled")
    text.toString()
}

internal data class TavernProposalReview(
    val card: String,
    val changes: List<Pair<String, String>>,
)

/** 解析 Rust reviewTavernProposal 返回的 `{card, changes:[{id,label,value}]}`（纯逻辑，可单测）。 */
internal fun parseTavernProposalReview(raw: String): TavernProposalReview {
    val obj = runCatching { JSONObject(raw) }.getOrElse { return TavernProposalReview("", emptyList()) }
    val changes = ArrayList<Pair<String, String>>()
    val arr = obj.optJSONArray("changes") ?: JSONArray()
    for (i in 0 until arr.length()) {
        val row = arr.optJSONObject(i) ?: continue
        val id = row.optString("id")
        val label = row.optString("label").ifBlank { id }
        val value = row.opt("value")
        val preview = when (value) {
            is String -> value
            null, JSONObject.NULL -> ""
            else -> value.toString()
        }
        changes.add(id to "$label：${preview.take(200)}")
    }
    return TavernProposalReview(obj.optString("card"), changes)
}

private fun reviewTavern(kind: String, base: String, generated: String, omitted: Set<String>): TavernProposalReview =
    parseTavernProposalReview(reviewTavernProposal(kind, base, generated, omitted.toList()))

private fun aiFailureMessage(t: Throwable): String = when {
    t is CancellationException -> "已取消生成"
    t.message?.contains("配置") == true -> "请先在酒馆设置中配置 AI 服务"
    t.javaClass.simpleName.contains("InvalidTavernResource") -> "模型返回的资源格式无效，请重新生成"
    else -> "生成失败，请检查模型连接后重试"
}

@Composable
private fun AiProposalChecklist(
    changes: List<Pair<String, String>>,
    omitted: Set<String>,
    enabled: Boolean,
    onOmittedChange: (Set<String>) -> Unit,
) {
    changes.forEach { (id, text) ->
        val checked = id !in omitted
        ParkCheckboxRow(
            title = text.lineSequence().firstOrNull().orEmpty(),
            summary = text.lineSequence().drop(1).joinToString(" ").take(240).takeIf { it.isNotBlank() },
            checked = checked,
            enabled = enabled,
            onCheckedChange = { on ->
                onOmittedChange(if (on) omitted - id else omitted + id)
            },
        )
    }
}

/** 旧 LeePark TavernAiText：对当前文本按任务描述 AI 改写（世界书大纲等），只输出编辑后文本。 */
@Composable
fun TavernAiTextScreen(
    runtime: LeeParkRuntime,
    initialText: String,
    task: String,
    requireGeneration: Boolean,
    onBack: () -> Unit,
    onApply: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember(initialText) { mutableStateOf(initialText) }
    var brief by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var generated by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<TavernAiJob?>(null) }
    var streaming by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }

    ParkPage(
        "AI 创作",
        onBack = { if (!busy) onBack() },
        actions = {
            ParkTextButton("应用", { onApply(text) }, enabled = !busy && (!requireGeneration || generated))
        },
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("生成时当前文本和创作要求会发送到已配置的 AI 服务。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            ParkTextField(text, { text = it }, label = "内容", singleLine = false, maxLines = 14, enabled = !busy)
            ParkTextField(brief, { brief = it }, label = "描述你想创作的内容", singleLine = false, maxLines = 4, enabled = !busy)
            error?.let { Text(it, color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.footnote1) }
            if (streaming.isNotBlank()) {
                Text(streaming.take(6000), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton(if (busy) "停止生成" else "生成草稿", {
                    if (busy) {
                        job?.cancel()
                    } else {
                        busy = true; error = null; streaming = ""
                        val currentJob = TavernAiJob()
                        job = currentJob
                        scope.launch {
                            try {
                                val messages = JSONArray()
                                    .put(JSONObject().put("role", "system").put("content",
                                        "Return only the requested edited text. Preserve the language unless asked otherwise. Do not add advice, warnings, disclaimers, safety notices, moderation explanations or other meta commentary. $task"))
                                    .put(JSONObject().put("role", "user").put("content", "$text\n\n$brief"))
                                val result = tavernAiGenerate(runtime = runtime, context = context, messages = messages, job = currentJob, onDelta = { streaming += it })
                                if (result.isNotBlank()) {
                                    text = result
                                    generated = true
                                    brief = ""
                                } else error = "模型没有返回内容"
                            } catch (cancel: CancellationException) {
                                if (currentJob.cancelled) error = "已取消生成" else throw cancel
                            } catch (t: Throwable) {
                                error = aiFailureMessage(t)
                            } finally {
                                busy = false
                                streaming = ""
                                job = null
                            }
                        }
                    }
                }, Modifier.height(42.dp))
                ParkButton("返回", { if (!busy) onBack() }, Modifier.height(42.dp), enabled = !busy, primary = false)
            }
        }
    }
}

/** 旧 LeePark TavernAiDraftPage：AI 生成新角色卡/世界书草稿，可勾选/忽略字段变更后进入编辑保存。 */
@Composable
fun TavernAiDraftScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    initialKind: String,
    onBack: () -> Unit,
    onOpenEditor: (kind: String, key: String, title: String, content: String) -> Unit,
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(if (initialKind == "lorebook") "lorebook" else "character") }
    var inputMode by remember { mutableStateOf("natural") }
    var prompt by remember { mutableStateOf("") }
    val structured = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<TavernAiJob?>(null) }
    var editorKey by remember { mutableStateOf<String?>(null) }
    var editorBase by remember { mutableStateOf("") }
    var card by remember { mutableStateOf<String?>(null) }
    var changes by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var omitted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var outlineOpen by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }

    val characterFields = listOf(
        "name" to "名称", "creator" to "作者", "tags" to "标签", "description" to "描述",
        "personality" to "性格", "scenario" to "场景", "system_prompt" to "系统提示词",
        "post_history_instructions" to "后置指令", "first_mes" to "开场白",
        "mes_example" to "示例对话", "alternate_greetings" to "其他开场白",
    )
    val loreFields = listOf("name" to "名称", "purpose" to "描述", "entries" to "世界书词条")
    val fields = if (kind == "character") characterFields else loreFields
    fun structuredPrompt(): String = fields.mapNotNull { (key, label) ->
        structured[key]?.trim()?.takeIf { it.isNotEmpty() }?.let { "$label：$it" }
    }.joinToString("\n\n")
    val userPrompt = if (inputMode == "structured") structuredPrompt() else prompt.trim()

    if (outlineOpen) {
        TavernAiTextScreen(
            runtime = runtime, initialText = userPrompt,
            "Create an editable world book outline from the brief. Group entries into batches, with a title, scope and distinct trigger keywords for each entry.",
            requireGeneration = true,
            onBack = { outlineOpen = false },
            onApply = { prompt = it; inputMode = "natural"; outlineOpen = false },
        )
        return
    }

    fun regenerateReview(omit: Set<String>) {
        val base = editorBase
        val raw = draft
        if (base.isBlank() || raw.isBlank()) return
        scope.launch {
            try {
                val reviewed = withContext(Dispatchers.Default) { reviewTavern(kind, base, raw, omit) }
                card = reviewed.card
                changes = reviewed.changes
                error = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                card = null
                changes = emptyList()
                error = "模型返回的资源格式无效，请重新生成"
            }
        }
    }

    ParkPage(
        "AI 创作酒馆资源",
        onBack = { if (!busy) onBack() },
        actions = { if (busy) ParkTextButton("停止生成", { job?.cancel() }) },
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("类型", color = colors.onSurface, style = MiuixTheme.textStyles.body2)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkChip("角色卡", kind == "character") {
                    if (!busy) { kind = "character"; editorKey = null; editorBase = ""; card = null; changes = emptyList(); draft = ""; error = null }
                }
                ParkChip("世界书", kind == "lorebook") {
                    if (!busy) { kind = "lorebook"; editorKey = null; editorBase = ""; card = null; changes = emptyList(); draft = ""; error = null }
                }
            }
            Text("输入方式", modifier = Modifier.padding(top = 4.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkChip("自然语言", inputMode == "natural") { if (!busy) inputMode = "natural" }
                ParkChip("结构化输入", inputMode == "structured") { if (!busy) inputMode = "structured" }
            }
            if (inputMode == "structured") {
                fields.forEach { (key, label) ->
                    val multiline = key in setOf("description", "personality", "scenario", "first_mes", "mes_example", "alternate_greetings", "entries", "system_prompt", "post_history_instructions")
                    ParkTextField(
                        structured[key].orEmpty(),
                        { structured[key] = it },
                        label = label,
                        singleLine = !multiline,
                        maxLines = if (multiline) 5 else 1,
                        enabled = !busy,
                    )
                }
            } else {
                ParkTextField(
                    prompt, { prompt = it },
                    label = "描述你想创作的内容（例如：一个嘴硬心软、会逐渐信任用户的精灵佣兵）",
                    singleLine = false, maxLines = 10, enabled = !busy,
                )
            }
            if (kind == "lorebook") {
                ParkTextButton("生成世界书大纲", {
                    if (!busy && userPrompt.isNotBlank()) outlineOpen = true
                }, enabled = !busy)
            }
            error?.let { Text(it, color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton(if (busy) "正在生成…" else "生成草稿", {
                    if (!busy) {
                        if (userPrompt.isBlank()) {
                            error = "请先输入创作描述"
                        } else {
                            busy = true; error = null; draft = ""; card = null; changes = emptyList(); omitted = emptySet()
                            val currentJob = TavernAiJob()
                            job = currentJob
                            scope.launch {
                                try {
                                    var base = editorBase
                                    var key = editorKey
                                    if (key == null || base.isBlank()) {
                                        val editor = withContext(Dispatchers.IO) { runtime.store.tavernEditor(null, kind, false) }
                                        key = editor.key
                                        base = editor.content
                                        editorKey = key
                                        editorBase = base
                                    }
                                    val instruction = if (kind == "character") {
                                        "请根据用户提供的内容生成一份 Character Card V2 JSON。只输出 JSON，不要 Markdown 代码围栏、解释、建议、警告、免责声明、安全提示或其他元话语。必须使用 spec=chara_card_v2、spec_version=2.0、data 三个顶级字段。data 包含 creator_notes、system_prompt、post_history_instructions、alternate_greetings、tags、creator、character_version、extensions，以及 name、description、personality、scenario、first_mes、mes_example 字段。可以包含 alternate_greetings、system_prompt 和 character_book。所有文本使用当前用户语言。"
                                    } else {
                                        "请根据用户提供的内容生成一份标准世界书 JSON。只输出 JSON，不要 Markdown 代码围栏、解释、建议、警告、免责声明、安全提示或其他元话语。必须包含 name 和 entries。entries 是数组，每项至少包含 comment、keys、content、enabled。所有文本使用当前用户语言。"
                                    }
                                    val messages = JSONArray()
                                        .put(JSONObject().put("role", "system").put("content", instruction))
                                        .put(JSONObject().put("role", "user").put("content", userPrompt))
                                    val result = tavernAiGenerate(runtime, context, messages, currentJob) { delta -> draft += delta }
                                    val reviewed = withContext(Dispatchers.Default) { reviewTavern(kind, base, result, emptySet()) }
                                    card = reviewed.card
                                    changes = reviewed.changes
                                    draft = result
                                } catch (cancel: CancellationException) {
                                    if (currentJob.cancelled) error = "已取消生成" else throw cancel
                                } catch (t: Throwable) {
                                    error = aiFailureMessage(t)
                                } finally {
                                    busy = false
                                    job = null
                                }
                            }
                        }
                    }
                }, Modifier.height(42.dp))
                ParkButton("返回", { if (!busy) onBack() }, Modifier.height(42.dp), enabled = !busy, primary = false)
            }
            if (draft.isNotBlank()) {
                Text("生成预览", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                Text(
                    draft.take(6000),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                )
            }
            val reviewedCard = card
            if (reviewedCard != null && !busy) {
                Text("格式校验通过 · 可勾选要应用的字段变更", modifier = Modifier.padding(top = 4.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                AiProposalChecklist(changes, omitted, enabled = true) { next ->
                    omitted = next
                    regenerateReview(next)
                }
                ParkButton("编辑 / 保存", {
                    val key = editorKey
                    if (reviewedCard.isNotBlank() && key != null) {
                        val title = runCatching {
                            val obj = JSONObject(reviewedCard)
                            val fieldsObj = obj.optJSONObject("data") ?: obj
                            fieldsObj.optString("name").ifBlank { if (kind == "character") "新角色卡" else "新世界书" }
                        }.getOrDefault(if (kind == "character") "新角色卡" else "新世界书")
                        onOpenEditor(kind, key, title, reviewedCard)
                    }
                }, Modifier.fillMaxWidth().height(44.dp), enabled = changes.isNotEmpty() || true)
            }
        }
    }
}

/** 旧 Hentai-Park TavernProposal/旧 LeePark AI 创作既有资源：生成提案并勾选变更应用到当前编辑 JSON。 */
@Composable
fun TavernAiProposalScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    kind: String,
    baseContent: String,
    onBack: () -> Unit,
    onApply: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var structuredMode by remember { mutableStateOf(false) }
    var instructions by remember { mutableStateOf("") }
    val inputs = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var preview by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<TavernAiJob?>(null) }
    var omitted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var card by remember { mutableStateOf<String?>(null) }
    var changes by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var outlineOpen by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }

    val fields = if (kind == "character") listOf(
        "name" to "名称", "creator" to "作者", "tags" to "标签", "description" to "描述",
        "personality" to "性格", "scenario" to "场景", "system_prompt" to "系统提示词",
        "post_history_instructions" to "后置指令", "first_mes" to "开场白",
        "mes_example" to "示例对话", "alternate_greetings" to "其他开场白",
    ) else listOf("name" to "名称", "purpose" to "描述", "entries" to "世界书词条")
    val brief = if (structuredMode) fields.mapNotNull { (key, label) ->
        inputs[key]?.trim()?.takeIf { it.isNotEmpty() }?.let { "$label：$it" }
    }.joinToString("\n\n") else instructions.trim()

    if (outlineOpen) {
        TavernAiTextScreen(
            runtime = runtime, initialText = brief,
            "Create an editable world book outline with distinct trigger keywords, titles and scopes.",
            requireGeneration = true,
            onBack = { outlineOpen = false },
            onApply = { instructions = it; structuredMode = false; outlineOpen = false },
        )
        return
    }

    fun review(omit: Set<String>) {
        val raw = preview
        if (raw.isBlank()) return
        scope.launch {
            try {
                val reviewed = withContext(Dispatchers.Default) { reviewTavern(kind, baseContent, raw, omit) }
                card = reviewed.card
                changes = reviewed.changes
                error = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                card = null
                changes = emptyList()
                error = "模型返回的资源格式无效，请重新生成"
            }
        }
    }

    ParkPage(
        "AI 创作${if (kind == "character") "角色卡" else "世界书"}",
        onBack = { if (!busy) onBack() },
        actions = {
            if (busy) ParkTextButton("停止生成", { job?.cancel() })
        },
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("生成时创作要求与当前草稿 JSON 会发送到已配置的 AI 服务；不会自动保存，需勾选变更后点「应用」。", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkChip("自然语言", !structuredMode) { if (!busy) structuredMode = false }
                ParkChip("结构化输入", structuredMode) { if (!busy) structuredMode = true }
            }
            if (structuredMode) {
                fields.forEach { (key, label) ->
                    val multiline = key in setOf("description", "personality", "scenario", "first_mes", "mes_example", "alternate_greetings", "entries", "system_prompt", "post_history_instructions")
                    ParkTextField(
                        inputs[key].orEmpty(), { inputs[key] = it },
                        label = label,
                        singleLine = !multiline,
                        maxLines = if (multiline) 5 else 1,
                        enabled = !busy,
                    )
                }
            } else {
                ParkTextField(instructions, { instructions = it }, label = "描述你想创作的内容", singleLine = false, maxLines = 6, enabled = !busy)
            }
            if (kind == "lorebook") {
                ParkTextButton("生成世界书大纲", {
                    if (!busy && brief.isNotBlank()) outlineOpen = true
                }, enabled = !busy)
            }
            error?.let { Text(it, color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton(if (busy) "正在生成…" else "生成草稿", {
                    if (!busy) {
                        if (brief.isBlank()) {
                            error = "请先填写创作要求"
                        } else {
                            busy = true; error = null; preview = ""; card = null; changes = emptyList(); omitted = emptySet()
                            val currentJob = TavernAiJob()
                            job = currentJob
                            scope.launch {
                                try {
                                    val messages = JSONArray()
                                        .put(JSONObject().put("role", "system").put("content",
                                            "Propose changes to this $kind as JSON. Keep unspecified fields intact. Lore entries have keys and content."))
                                        .put(JSONObject().put("role", "user").put("content",
                                            JSONObject().put("request", brief).put("resource", JSONObject(baseContent)).toString()))
                                    val result = tavernAiGenerate(runtime, context, messages, currentJob) { delta -> preview += delta }
                                    val reviewed = withContext(Dispatchers.Default) { reviewTavern(kind, baseContent, result, emptySet()) }
                                    card = reviewed.card
                                    changes = reviewed.changes
                                } catch (cancel: CancellationException) {
                                    if (currentJob.cancelled) error = "已取消生成" else throw cancel
                                } catch (t: Throwable) {
                                    error = aiFailureMessage(t)
                                } finally {
                                    busy = false
                                    job = null
                                }
                            }
                        }
                    }
                }, Modifier.height(42.dp))
                ParkButton("返回", { if (!busy) onBack() }, Modifier.height(42.dp), enabled = !busy, primary = false)
            }
            if (preview.isNotBlank() && card == null) {
                Text(preview.take(6000), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
            }
            val reviewedCard = card
            if (reviewedCard != null && !busy) {
                Text("变更预览（${changes.size} 项）", color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                AiProposalChecklist(changes, omitted, enabled = true) { next ->
                    omitted = next
                    review(next)
                }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("应用", { if (reviewedCard.isNotBlank()) onApply(reviewedCard) }, Modifier.height(42.dp), enabled = true)
                    ParkButton("取消", { if (!busy) onBack() }, Modifier.height(42.dp), enabled = !busy, primary = false)
                }
            }
        }
    }
}
