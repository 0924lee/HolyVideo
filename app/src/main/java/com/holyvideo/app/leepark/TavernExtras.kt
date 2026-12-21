package com.holyvideo.app.leepark

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.editTavernField
import uniffi.park_ffi.importTavernEntries
import uniffi.park_ffi.previewTavernBook
import uniffi.park_ffi.removeTavernField

/** 世界书词条解析/编辑纯逻辑（复用 Rust editTavernField / removeTavernField 保留未知字段）。 */
object TavernLoreLogic {
    data class EntryRef(val path: List<String>, val entry: JSONObject)

    fun parse(content: String): Pair<String, List<EntryRef>> {
        val root = runCatching { JSONObject(content) }.getOrNull() ?: return "missing" to emptyList()
        val container = root.opt("entries")
        return when (container) {
            is JSONArray -> "array" to (0 until container.length()).mapNotNull { i ->
                container.optJSONObject(i)?.let { EntryRef(listOf("entries", i.toString()), it) }
            }
            is JSONObject -> "object" to container.keys().asSequence().mapNotNull { key ->
                container.optJSONObject(key)?.let { EntryRef(listOf("entries", key), it) }
            }.toList()
            else -> "missing" to emptyList()
        }
    }

    fun entryLabel(entry: JSONObject): String {
        val keys = entry.optJSONArray("keys") ?: entry.optJSONArray("key")
        val joined = keys?.let { arr -> (0 until arr.length()).joinToString(", ") { arr.optString(it) } }.orEmpty()
        return entry.optString("comment").ifBlank { entry.optString("name") }.ifBlank { joined }.ifBlank { entry.optString("content").take(24) }
    }

    fun newEntry(): JSONObject = JSONObject().apply {
        put("keys", JSONArray())
        put("content", "")
        put("enabled", true)
    }

    fun addEntry(content: String, entry: JSONObject): String {
        val parsed = parse(content)
        return when (parsed.first) {
            "array" -> editTavernField(content, listOf("entries", "-"), entry.toString())
            "object" -> {
                val root = JSONObject(content)
                val map = root.getJSONObject("entries")
                var index = 0
                while (map.has(index.toString())) index++
                editTavernField(content, listOf("entries", index.toString()), entry.toString())
            }
            else -> {
                val root = runCatching { JSONObject(content) }.getOrDefault(JSONObject())
                if (!root.has("entries")) root.put("entries", JSONArray().put(entry))
                editTavernField(content, listOf("entries"), root.get("entries").toString())
            }
        }
    }

    fun replaceEntry(content: String, path: List<String>, entry: JSONObject): String =
        editTavernField(content, path, entry.toString())

    fun removeEntry(content: String, path: List<String>): String =
        removeTavernField(content, path)
}

/** 世界书词条编辑面板（字段与上游 LoreEntryDialog 对齐：名称/关键词/内容/次关键词/开关/触发参数）。 */
@Composable
fun TavernLoreEntryEditor(
    show: Boolean,
    source: JSONObject?,
    onDismiss: () -> Unit,
    onApply: (JSONObject) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var name by remember(source) { mutableStateOf(source?.opt("comment")?.takeUnless { it == JSONObject.NULL }?.toString() ?: source?.optString("name").orEmpty()) }
    var keys by remember(source) {
        mutableStateOf(source?.let { entry ->
            (entry.optJSONArray("keys") ?: entry.optJSONArray("key"))?.let { arr ->
                (0 until arr.length()).joinToString(", ") { arr.optString(it) }
            }.orEmpty()
        }.orEmpty())
    }
    var content by remember(source) { mutableStateOf(source?.optString("content").orEmpty()) }
    var secondary by remember(source) {
        mutableStateOf(source?.let { entry ->
            (entry.optJSONArray("secondary_keys") ?: entry.optJSONArray("secondaryKeys"))?.let { arr ->
                (0 until arr.length()).joinToString(", ") { arr.optString(it) }
            }.orEmpty()
        }.orEmpty())
    }
    var enabled by remember(source) { mutableStateOf(source?.opt("enabled") != false && source?.opt("disable") != true) }
    var advanced by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf<String?>(null) }
    val flags = listOf("constant" to "常驻", "selective" to "次关键词", "useProbability" to "概率")
    val numbers = listOf(
        "priority" to "优先级", "insertion_order" to "插入顺序",
        "probability" to "概率", "scanDepth" to "扫描深度",
    )
    val switches = remember(source) {
        androidx.compose.runtime.mutableStateMapOf<String, Boolean>().apply {
            flags.forEach { (key, _) ->
                put(key, source?.opt(key) == true || source?.optJSONObject("extensions")?.opt(key) == true)
            }
        }
    }
    val values = remember(source) {
        androidx.compose.runtime.mutableStateMapOf<String, String>().apply {
            numbers.forEach { (key, _) ->
                val raw = source?.opt(key)?.takeUnless { it == JSONObject.NULL }
                    ?: source?.optJSONObject("extensions")?.opt(key)
                put(key, raw?.toString().orEmpty())
            }
        }
    }
    ParkBottomSheet(show, onDismiss, title = "编辑世界书词条") {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            ParkTextField(name, { name = it }, label = "名称/备注")
            ParkTextField(keys, { keys = it }, Modifier.padding(top = 6.dp), label = "关键词（逗号分隔）")
            ParkTextField(content, { content = it }, Modifier.padding(top = 6.dp), label = "内容", singleLine = false, maxLines = 8)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ParkSwitchRow("启用词条", null, enabled, modifier = Modifier.weight(1f)) { enabled = it }
                ParkTextButton(if (advanced) "收起触发规则" else "触发规则", { advanced = !advanced })
            }
            if (advanced) {
                ParkTextField(secondary, { secondary = it }, Modifier.padding(top = 6.dp), label = "次关键词（逗号分隔）")
                flags.forEach { (key, label) ->
                    ParkSwitchRow(label, null, switches[key] == true) { switches[key] = it }
                }
                numbers.forEach { (key, label) ->
                    ParkTextField(
                        values[key].orEmpty(),
                        { values[key] = it; if (invalid == key) invalid = null },
                        Modifier.padding(top = 4.dp),
                        label = label,
                    )
                }
            }
            invalid?.let { Text("数值无效：${numbers.firstOrNull { p -> p.first == it }?.second ?: it}", modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton("保存", {
                    val parsedNumbers = HashMap<String, Long>()
                    var bad: String? = null
                    for ((key, _) in numbers) {
                        val raw = values[key].orEmpty().trim()
                        if (raw.isEmpty()) continue
                        val n = raw.toLongOrNull()
                        if (n == null || (key == "probability" && n !in 0L..100L) || (key == "scanDepth" && n !in 0L..1000L)) {
                            bad = key
                            break
                        }
                        parsedNumbers[key] = n
                    }
                    if (bad != null) {
                        invalid = bad
                        advanced = true
                    } else {
                        val entry = JSONObject(source?.toString() ?: "{}")
                        entry.put("comment", name)
                        entry.put("keys", JSONArray(keys.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }))
                        entry.put("content", content)
                        entry.put("secondary_keys", JSONArray(secondary.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }))
                        flags.forEach { (key, _) -> entry.put(key, switches[key] == true) }
                        entry.put("enabled", enabled)
                        if (source?.has("disable") == true) entry.put("disable", !enabled)
                        parsedNumbers.forEach { (key, number) -> entry.put(key, number) }
                        if (source?.has("key") == true && !source.has("keys")) entry.put("key", JSONArray(keys.split(',').map { it.trim() }.filter { it.isNotEmpty() }))
                        onApply(entry)
                    }
                }, Modifier.height(40.dp))
                ParkButton("取消", onDismiss, Modifier.height(40.dp), primary = false)
            }
        }
    }
}

/** 世界书触发测试：Rust previewTavernBook(content, sample) 返回 count + explanations。 */
@Composable
fun TavernLorePreview(show: Boolean, content: String, onDismiss: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var sample by remember(show) { mutableStateOf("") }
    var result by remember(show, content) { mutableStateOf<String?>(null) }
    var error by remember(show) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    ParkBottomSheet(show, onDismiss, title = "测试世界书触发") {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text("输入一条示例消息，由 Rust previewTavernBook 按关键词/常驻/概率/预算规则模拟本轮命中的世界书词条。", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            ParkTextField(sample, { sample = it }, Modifier.padding(top = 6.dp), label = "示例消息", singleLine = false, maxLines = 4, enabled = !busy)
            error?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton(if (busy) "测试中…" else "测试触发", {
                    if (!busy) {
                        busy = true; error = null; result = null
                        scope.launch {
                            try {
                                val raw = withContext(Dispatchers.Default) { previewTavernBook(content, sample) }
                                result = JSONObject(raw).toString(2)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (t: Throwable) {
                                error = "测试失败：${t.message ?: sourceErrorText(t)}"
                            } finally { busy = false }
                        }
                    }
                }, Modifier.height(40.dp), enabled = !busy)
                ParkButton("关闭", onDismiss, Modifier.height(40.dp), primary = false)
            }
            result?.let {
                Text(it, modifier = Modifier.padding(top = 8.dp).fillMaxWidth(), color = colors.onSurface, style = MiuixTheme.textStyles.footnote1)
            }
        }
    }
}

/**
 * 新建角色卡/世界书向导：类型 → 基础字段/首词条 → 预览 JSON 并创建。
 * 创建时先通过 Rust tavernEditor(null, kind, false) 取得草稿 key，再 writeTavernDraft + saveTavernCard。
 */
@Composable
fun TavernCreateWizard(
    show: Boolean,
    runtime: LeeParkRuntime,
    onDismiss: () -> Unit,
    onCreated: (uid: String, kind: String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember(show) { mutableIntStateOf(0) }
    var kind by remember(show) { mutableStateOf("character") }
    var name by remember(show) { mutableStateOf("") }
    var description by remember(show) { mutableStateOf("") }
    var personality by remember(show) { mutableStateOf("") }
    var scenario by remember(show) { mutableStateOf("") }
    var firstMes by remember(show) { mutableStateOf("") }
    var loreKeys by remember(show) { mutableStateOf("") }
    var loreContent by remember(show) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun buildCard(): JSONObject {
        val title = name.trim().ifBlank { if (kind == "character") "未命名角色" else "未命名世界书" }
        return if (kind == "character") {
            JSONObject().apply {
                put("name", title)
                put("description", description.trim())
                put("personality", personality.trim())
                put("scenario", scenario.trim())
                put("first_mes", firstMes.trim())
                put("creator_notes", "")
                put("mes_example", "")
                put("alternate_greetings", JSONArray())
                put("tags", JSONArray())
                put("extensions", JSONObject())
            }
        } else {
            val entry = JSONObject().apply {
                put("keys", JSONArray(loreKeys.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }))
                put("content", loreContent.trim())
                put("enabled", true)
            }
            JSONObject().apply {
                put("name", title)
                put("description", description.trim())
                put("token_budget", 2048)
                put("extensions", JSONObject())
                put("entries", if (loreKeys.isNotBlank() || loreContent.isNotBlank()) JSONArray().put(entry) else JSONArray())
            }
        }
    }

    val previewJson = remember(kind, name, description, personality, scenario, firstMes, loreKeys, loreContent) {
        runCatching { buildCard().toString(2) }.getOrDefault("{}")
    }

    ParkBottomSheet(show, { if (!busy) onDismiss() }, title = "新建向导（${step + 1}/3）") {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            when (step) {
                0 -> {
                    Text("选择要创建的酒馆资源类型：", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkChip("角色卡", kind == "character") { kind = "character" }
                        ParkChip("世界书", kind == "lorebook") { kind = "lorebook" }
                    }
                    Text(
                        if (kind == "character") "角色卡包含名称、设定、性格、场景与开场白；创建后可在编辑页继续编辑、头像、复制与版本历史。"
                        else "世界书包含名称、描述与词条列表；创建后可在编辑页进行词条化编辑、导入词条与触发测试。",
                        modifier = Modifier.padding(top = 8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                    )
                }
                1 -> {
                    ParkTextField(name, { name = it; error = null }, label = "名称")
                    ParkTextField(description, { description = it }, Modifier.padding(top = 6.dp), label = "描述/设定", singleLine = false, maxLines = 5)
                    if (kind == "character") {
                        ParkTextField(personality, { personality = it }, Modifier.padding(top = 6.dp), label = "性格", singleLine = false, maxLines = 4)
                        ParkTextField(scenario, { scenario = it }, Modifier.padding(top = 6.dp), label = "场景", singleLine = false, maxLines = 4)
                        ParkTextField(firstMes, { firstMes = it }, Modifier.padding(top = 6.dp), label = "开场白", singleLine = false, maxLines = 5)
                    } else {
                        Text("首个词条（可留空稍后在编辑页添加）：", modifier = Modifier.padding(top = 8.dp), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                        ParkTextField(loreKeys, { loreKeys = it }, Modifier.padding(top = 4.dp), label = "关键词（逗号分隔）")
                        ParkTextField(loreContent, { loreContent = it }, Modifier.padding(top = 6.dp), label = "词条内容", singleLine = false, maxLines = 5)
                    }
                }
                else -> {
                    Text("确认创建的对象：", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Text(
                        previewJson.take(4000),
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                        color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                    )
                }
            }
            error?.let { Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step > 0) {
                    ParkButton("上一步", { step-- }, Modifier.height(42.dp), enabled = !busy, primary = false)
                }
                if (step < 2) {
                    ParkButton("下一步", {
                        if (step == 1 && name.isBlank()) error = "请填写名称" else { error = null; step++ }
                    }, Modifier.height(42.dp), enabled = !busy)
                } else {
                    ParkButton(if (busy) "创建中…" else "创建", {
                        if (!busy) {
                            busy = true; error = null
                            scope.launch {
                                try {
                                    val content = buildCard().toString()
                                    val uid = withContext(Dispatchers.IO) {
                                        val editor = runtime.store.tavernEditor(null, kind, false)
                                        try {
                                            runtime.store.writeTavernDraft(editor.key, content, null)
                                            runtime.store.saveTavernCard(null, kind, editor.key, content, false)
                                        } catch (t: Throwable) {
                                            runCatching { runtime.store.discardTavernDraft(editor.key, content) }
                                            throw t
                                        }
                                        editor.key
                                    }
                                    onCreated(uid, kind)
                                    onDismiss()
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (t: Throwable) {
                                    error = "创建失败：${t.message ?: sourceErrorText(t)}"
                                } finally { busy = false }
                            }
                        }
                    }, Modifier.height(42.dp), enabled = !busy)
                }
                ParkButton("取消", { if (!busy) onDismiss() }, Modifier.height(42.dp), enabled = !busy, primary = false)
            }
        }
    }
}
