package com.holyvideo.app.leepark

import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import uniffi.park_ffi.BrowseMethod
import uniffi.park_ffi.PluginChange
import uniffi.park_ffi.PluginOffer
import uniffi.park_ffi.Request
import uniffi.park_ffi.SourceService

/** 用户自建插件仓库列表（仅本地记录 URL/名称；安装仍经 Rust pluginRepository/previewRepositoryPlugin/confirmPlugin 校验）。 */
object ParkRepositories {
    private const val PREFS = "leepark_native_prefs"
    private const val KEY = "plugin_repositories_v1"

    fun load(context: Context): List<JSONObject> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        JSONArray(raw).let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
    }.getOrDefault(emptyList())

    fun save(context: Context, list: List<JSONObject>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject(it.toString())) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun upsert(context: Context, address: String, name: String): List<JSONObject> {
        val url = address.trim()
        val list = load(context).filter { it.optString("url") != url }.toMutableList()
        list.add(0, JSONObject().put("url", url).put("name", name.trim().ifBlank { url }.take(120))
            .put("updatedAt", System.currentTimeMillis()))
        save(context, list)
        return list
    }

    fun remove(context: Context, address: String): List<JSONObject> {
        val list = load(context).filter { it.optString("url") != address }
        save(context, list)
        return list
    }
}

/** 批量插件操作候选：restore 仅适用内置/官方插件，uninstall 仅适用非官方/内置的第三方插件；返回 (可处理, 跳过数)。 */
internal fun batchPluginCandidates(
    rows: List<JSONObject>,
    selectedKeys: Set<String>,
    action: String,
): Pair<List<JSONObject>, Int> {
    val chosen = rows.filter { it.optString("key") in selectedKeys }
    val eligible = chosen.filter { row ->
        val managed = row.optString("origin", "builtin") in setOf("builtin", "official")
        if (action == "restore") managed else !managed
    }
    return eligible to (chosen.size - eligible.size)
}

internal fun bundledScriptBytes(context: Context, key: String): ByteArray? = runCatching {
    val index = context.assets.open("sources/index.json").bufferedReader().use { it.readText() }
    val file = JSONObject(index).optJSONArray("sources")?.let { arr ->
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .firstOrNull { it.optString("key") == key }?.optString("file")
    }.orEmpty()
    if (file.isBlank() || file.contains('/') || !file.endsWith(".js")) null
    else context.assets.open("sources/$file").use { it.readBytes() }
}.getOrNull()

private fun applyPluginOrder(service: SourceService, desired: List<String>, request: Request) {
    if (desired.isEmpty()) return
    val raw = service.pluginRegistry(request)
    val array = JSONObject(raw).optJSONArray("sources") ?: return
    val current = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        .sortedBy { it.optInt("order", Int.MAX_VALUE) }
        .map { it.optString("key") }
        .filter { it.isNotBlank() }
        .toMutableList()
    for (index in desired.indices) {
        val key = desired[index]
        if (index >= current.size) break
        if (current[index] == key) continue
        val from = current.indexOf(key)
        if (from < 0) continue
        if (index == 0) {
            service.movePlugin(key, current[0], false, request)
        } else {
            service.movePlugin(key, current[index - 1], true, request)
        }
        current.removeAt(from)
        current.add(index, key)
    }
}

/**
 * 插件/站点管理：
 * - 已安装插件启用/停用、拖拽/上移下移排序、分类、恢复内置、卸载/原站更新、单站点设置页；
 * - 批量多选/全选与批量启停、置顶/置底、分类；
 * - 本地 .js 文件安装、URL 安装、仓库（index.json）列表管理与编辑页（仓库解析/关联/安装）；
 * - 插件更新与可用性检查（支持忽略版本）；应用更新只检查版本说明并跳转官方发布页（不自动下载安装，避免覆盖宿主 OTA）；
 * - 更新提醒设置：自动检查开关、忽略降级、已忽略版本管理。
 */
@Composable
fun PluginManagerScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var offer by remember { mutableStateOf<PluginOffer?>(null) }
    var offerTitle by remember { mutableStateOf("安装插件") }
    var showAdd by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var repoEntries by remember { mutableStateOf<List<JSONObject>?>(null) }
    var repoUrl by remember { mutableStateOf("") }
    var categoryTarget by remember { mutableStateOf<JSONObject?>(null) }
    var pendingUpdates by remember { mutableStateOf<List<PluginChange>?>(null) }
    var releaseInfo by remember { mutableStateOf<JSONObject?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var batchCategoryOpen by remember { mutableStateOf(false) }
    var settingsKey by remember { mutableStateOf<String?>(null) }
    var repoAdminOpen by remember { mutableStateOf(false) }
    var savedRepos by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var repoEditOpen by remember { mutableStateOf(false) }
    var repoEditUrl by remember { mutableStateOf("") }
    var repoEditName by remember { mutableStateOf("") }
    var repoEditIsNew by remember { mutableStateOf(true) }
    var dragAccum by remember { mutableFloatStateOf(0f) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragAutoVelocity by remember { mutableFloatStateOf(0f) }
    var listTop by remember { mutableFloatStateOf(0f) }
    var listBottom by remember { mutableFloatStateOf(0f) }
    val rowHeightPx = remember { mutableFloatStateOf(120f) }
    val rowsState = rememberUpdatedState(rows)
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    var confirmBatchAction by remember { mutableStateOf<String?>(null) }
    var domainOrderOpen by remember { mutableStateOf(false) }
    var domainOrderDraft by remember { mutableStateOf<List<String>>(emptyList()) }
    var probeResults by remember { mutableStateOf<Map<String, ParkProbeResult>>(emptyMap()) }
    var probeBusy by remember { mutableStateOf(false) }
    var probeApplied by remember { mutableStateOf(false) }
    var domainDragKey by remember { mutableStateOf<String?>(null) }
    var domainDragAccum by remember { mutableFloatStateOf(0f) }
    val domainRowHeightPx = with(density) { 44.dp.toPx() }.coerceAtLeast(1f)

    val appVersion = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    DisposableEffect(offer) {
        val held = offer
        onDispose { if (held != null) runCatching { held.close() } }
    }
    DisposableEffect(pendingUpdates) {
        val held = pendingUpdates
        onDispose { held?.forEach { runCatching { it.close() } } }
    }

    fun closeOffer() {
        val old = offer
        offer = null
        runCatching { old?.close() }
    }

    fun closeUpdates() {
        val old = pendingUpdates
        pendingUpdates = null
        old?.forEach { runCatching { it.close() } }
    }

    fun act(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        errorMessage = null
        scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                errorMessage = "${label}失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun installOfferText(candidate: PluginOffer): String {
        val desc = runCatching { JSONObject(candidate.description()) }.getOrDefault(JSONObject())
        val withdrawn = desc.optBoolean("withdrawn") || desc.optBoolean("personal")
        return if (withdrawn) "已移除插件" else "插件已应用"
    }

    LaunchedEffect(revision) {
        try {
            rows = withContext(Dispatchers.IO) {
                val raw = runtime.withRequest { req -> runtime.source.pluginRegistry(req) }
                val arr = runCatching { JSONObject(raw).optJSONArray("sources") }.getOrNull() ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    .sortedBy { it.optInt("order", Int.MAX_VALUE) }
            }
            val valid = rows.map { it.optString("key") }.toSet()
            selectedKeys = selectedKeys.filter { it in valid }.toSet()
            if (repoAdminOpen) savedRepos = ParkRepositories.load(context)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            errorMessage = "读取插件列表失败：${t.message ?: sourceErrorText(t)}"
        }
    }

    LaunchedEffect(dragKey, dragAutoVelocity) {
        val key = dragKey ?: return@LaunchedEffect
        if (dragAutoVelocity == 0f) return@LaunchedEffect
        var accumulated = 0f
        while (dragKey == key && dragAutoVelocity != 0f) {
            val consumed = listState.scrollBy(dragAutoVelocity * 0.016f)
            if (consumed == 0f) {
                delay(16)
                continue
            }
            accumulated += consumed
            val stepPx = rowHeightPx.value.coerceAtLeast(48f)
            val steps = (accumulated / stepPx).toInt()
            if (steps != 0) {
                val current = rowsState.value.toMutableList()
                val index = current.indexOfFirst { it.optString("key") == key }
                if (index >= 0) {
                    val target = (index + steps).coerceIn(0, current.lastIndex)
                    if (target != index) {
                        val item = current.removeAt(index)
                        current.add(target, item)
                        rows = current
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                accumulated -= steps * stepPx
            }
            delay(16)
        }
    }

    fun previewInstalled(row: JSONObject, action: String) {
        act(if (action == "uninstall") "正在准备卸载" else if (action == "restore") "正在读取内置脚本" else "正在检查更新") {
            val key = row.optString("key")
            val bytes = if (action == "restore") {
                withContext(Dispatchers.IO) { bundledScriptBytes(context, key) }
            } else null
            val acquired = withContext(Dispatchers.IO) {
                runtime.withRequest { req ->
                    runtime.source.previewInstalledPlugin(row.toString(), action, bytes, appVersion, req)
                }
            }
            closeOffer()
            offer = acquired
            offerTitle = when (action) {
                "uninstall" -> "卸载插件"
                "restore" -> "恢复内置版本"
                else -> "从原地址更新插件"
            }
        }
    }

    fun performBatch(action: String) {
        if (busy != null) return
        val (eligible, skipped) = batchPluginCandidates(rows, selectedKeys, action)
        if (eligible.isEmpty()) {
            message = if (action == "restore") "所选插件中没有可恢复内置的官方/内置插件" else "所选插件中没有可卸载的第三方插件"
            confirmBatchAction = null
            return
        }
        act(if (action == "restore") "正在批量恢复内置" else "正在批量卸载") {
            var ok = 0
            var failed = 0
            withContext(Dispatchers.IO) {
                runtime.withRequest { req ->
                    for (row in eligible) {
                        try {
                            val key = row.optString("key")
                            val bytes = if (action == "restore") bundledScriptBytes(context, key) else null
                            val offer = runtime.source.previewInstalledPlugin(row.toString(), action, bytes, appVersion, req)
                            try {
                                runtime.source.confirmPlugin(offer, ParkRecoveryBrowser, req)
                                ok++
                            } finally {
                                runCatching { offer.close() }
                            }
                        } catch (_: Throwable) {
                            failed++
                        }
                    }
                }
            }
            confirmBatchAction = null
            selectionMode = false
            selectedKeys = emptySet()
            message = (if (action == "restore") "批量恢复内置完成" else "批量卸载完成") +
                "：成功 $ok，失败 $failed" + if (skipped > 0) "，跳过 $skipped 个不适用项" else ""
            revision++
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        act("正在读取插件文件") {
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        require(out.size() + n <= 4 * 1024 * 1024) { "插件文件超过 4MB 限制" }
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                } ?: throw IllegalStateException("无法读取所选文件")
            }
            val acquired = withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.previewPluginFile(bytes, appVersion, req) }
            }
            closeOffer()
            offer = acquired
            offerTitle = "安装本地插件文件"
        }
    }

    fun applyOffer(candidate: PluginOffer, successText: String) {
        act("正在应用插件变更") {
            withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.confirmPlugin(candidate, ParkRecoveryBrowser, req) }
            }
            closeOffer()
            message = successText
            revision++
        }
    }

    fun checkPluginUpdates() {
        act("正在检查插件更新") {
            val updates = withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.checkPluginUpdates(req) }
            }
            val items = runCatching { updates.items() }.getOrDefault(emptyList())
            val incomplete = runCatching { updates.incomplete() }.getOrDefault(false)
            runCatching { updates.close() }
            if (items.isEmpty()) {
                message = if (incomplete) "检查完成，但部分站点清单未取得" else "所有已安装插件均为最新版本"
            } else {
                val ignored = prefs.ignoredSourceUpdates
                val kept = ArrayList<PluginChange>()
                var skipped = 0
                for (change in items) {
                    val entry = runCatching { JSONObject(change.description()).optJSONObject("entry") }.getOrNull()
                    val key = entry?.optString("key").orEmpty()
                    val version = entry?.optString("version").orEmpty()
                    if (key.isNotBlank() && version.isNotBlank() && ignored[key] == version) {
                        skipped++
                        runCatching { change.close() }
                    } else kept.add(change)
                }
                if (kept.isEmpty()) {
                    message = "发现 ${items.size} 个插件更新，均已在忽略版本列表中（可在「更新提醒」中清除）"
                } else {
                    closeUpdates()
                    pendingUpdates = kept
                    message = "发现 ${kept.size} 个插件更新" + if (skipped > 0) "（已忽略 $skipped 个版本）" else "，请核对后应用"
                }
            }
        }
    }

    fun checkAppUpdate() {
        act("正在检查应用更新") {
            val release = withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.checkAppRelease(appVersion, true, req) }
            }
            if (release == null) {
                message = "应用已是最新版本（当前 $appVersion）"
            } else {
                val info = withContext(Dispatchers.IO) {
                    runCatching {
                        JSONObject(release.description(true, Build.SUPPORTED_ABIS.toList()))
                    }.getOrNull()
                }
                runCatching { release.close() }
                if (info == null) message = "更新清单解析失败" else {
                    val downgrade = info.optBoolean("downgrade", false)
                    if (downgrade && prefs.ignoreAppDowngrade) {
                        message = "发现官方版本 ${info.optString("version")} 低于当前版本；已开启「不再提示版本降级」"
                    } else {
                        releaseInfo = info
                    }
                }
            }
        }
    }

    fun runProbe() {
        if (probeBusy) return
        probeBusy = true; message = "正在测速站点列表（并发 4，单站 8 秒超时）…"; errorMessage = null
        val targets = rows.map { it.optString("key") to it.optString("category") }.filter { it.first.isNotBlank() }
        scope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    coroutineScope {
                        val gate = Semaphore(4)
                        targets.map { (key, _) ->
                            async {
                                gate.withPermit {
                                    val start = android.os.SystemClock.elapsedRealtime()
                                    val outcome = withTimeoutOrNull(8000L) {
                                        runCatching {
                                            val manifest = runCatching { JSONObject(runtime.sourceManifestJson(key)) }.getOrDefault(JSONObject())
                                            val feed = manifest.optString("defaultFeed").ifBlank {
                                                manifest.optJSONArray("feeds")?.optJSONObject(0)?.optString("key").orEmpty()
                                            }.ifBlank { "browse" }
                                            val option = JSONObject().apply {
                                                put("page", 1); put("cursor", JSONObject.NULL)
                                                put("options", JSONObject()); put("common", JSONObject())
                                            }
                                            runtime.browse(key, BrowseMethod.FEED, JSONArray().put(feed).put(option).toString())
                                        }
                                    }
                                    val elapsed = android.os.SystemClock.elapsedRealtime() - start
                                    val result = when {
                                        outcome == null -> ParkProbeResult("timeout", null, "测速超时")
                                        outcome.isSuccess -> ParkProbeResult("available", elapsed, "可用 · ${elapsed}ms")
                                        else -> {
                                            val msg = sourceErrorText(outcome.exceptionOrNull() ?: IllegalStateException())
                                            val state = when {
                                                msg.contains("登录") -> "login"
                                                msg.contains("验证") || msg.contains("Cloudflare") || msg.contains("挑战") -> "verification"
                                                msg.contains("不支持") -> "unsupported"
                                                else -> "unavailable"
                                            }
                                            val label = when (state) {
                                                "login" -> "需要登录"
                                                "verification" -> "需要站点验证"
                                                "unsupported" -> "无列表入口/未测速"
                                                else -> "不可用"
                                            }
                                            ParkProbeResult(state, null, label)
                                        }
                                    }
                                    key to result
                                }
                            }
                        }.awaitAll()
                    }
                }.toMap()
                probeResults = results
                probeApplied = false
                message = "测速完成：${results.count { it.value.state == "available" }} 个可用 / 共 ${results.size} 个站点（可点「应用测速排序」保存站点顺序）"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                errorMessage = "站点测速失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                probeBusy = false
            }
        }
    }

    fun applyProbeOrder() {
        if (probeResults.isEmpty() || busy != null) return
        val original = rows.map { it.optString("key") }
        val groupMap = rows.associate { it.optString("key") to it.optString("category").takeIf { c -> c.isNotBlank() } }
        val ordered = ParkProbeLogic.sortWithinGroups(original, { groupMap[it] }, probeResults)
        act("正在保存测速排序") {
            if (ordered != original) {
                withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> applyPluginOrder(runtime.source, ordered, req) }
                }
            }
            probeApplied = true
            message = "已按测速结果保存站点顺序（写入插件顺序，刷新后保持）"
            revision++
        }
    }

    fun startRepoAdmin() {
        savedRepos = ParkRepositories.load(context)
        repoAdminOpen = true
    }

    fun fetchRepositoryEntries(url: String, openEntries: Boolean = true) {
        val target = url.trim()
        if (target.isBlank()) {
            errorMessage = "请输入仓库地址"
            return
        }
        act("正在获取插件仓库") {
            val list = withContext(Dispatchers.IO) {
                val raw = runtime.withRequest { req -> runtime.source.pluginRepository(target, req) }
                JSONArray(raw).let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
            }
            savedRepos = ParkRepositories.upsert(context, target, target)
            if (openEntries) {
                repoUrl = target
                repoEntries = list
            }
            message = "仓库已加载（${list.size} 个条目）"
        }
    }

    // 单站点插件设置页
    settingsKey?.let { key ->
        SourceOptionsScreen(
            runtime = runtime,
            prefs = prefs,
            source = key,
            onBack = { settingsKey = null; revision++ },
            onSourceChanged = { revision++ },
            managementMode = true,
        )
        return
    }

    // 仓库列表管理与编辑页
    if (repoAdminOpen) {
        ParkPage(
            "插件仓库管理",
            onBack = { repoAdminOpen = false; revision++ },
            actions = {
                ParkTextButton("添加仓库", {
                    repoEditIsNew = true
                    repoEditUrl = ""
                    repoEditName = ""
                    repoEditOpen = true
                }, enabled = busy == null)
            },
        ) {
            LazyColumn(
                Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item("repo-notice") {
                    ParkCard {
                        Column(Modifier.padding(12.dp)) {
                            Text("插件仓库（站点 index.json）", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            Text(
                                "仓库列表保存在本机偏好中，可添加、编辑、删除与查看条目；条目安装经 Rust pluginRepository 解析 → previewRepositoryPlugin 校验（SHA-256/来源）→ confirmPlugin 确认安装；已安装站点可「关联仓库」写入 repositoryUrl 以便后续检查原站更新。仓库索引由 Rust 公共 HTTPS 校验，不支持明文/内网地址。",
                                modifier = Modifier.padding(top = 4.dp),
                                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                            )
                            busy?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1) }
                            message?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1) }
                            errorMessage?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
                        }
                    }
                }
                if (savedRepos.isEmpty()) item("repo-empty") {
                    Text("还没有保存的仓库。点击右上角「添加仓库」输入 index.json 地址。", modifier = Modifier.padding(8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                }
                items(savedRepos, key = { it.optString("url") }) { repo ->
                    val url = repo.optString("url")
                    ParkCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(repo.optString("name").ifBlank { url }, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(url, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val updated = repo.optLong("updatedAt", 0L)
                            if (updated > 0) Text("更新于 ${formatTime(updated)}", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ParkTextButton("查看条目", { fetchRepositoryEntries(url, openEntries = true) }, enabled = busy == null)
                                ParkTextButton("编辑", {
                                    repoEditIsNew = false
                                    repoEditUrl = url
                                    repoEditName = repo.optString("name")
                                    repoEditOpen = true
                                }, enabled = busy == null)
                                ParkTextButton("删除", {
                                    savedRepos = ParkRepositories.remove(context, url)
                                    message = "已删除仓库：$url"
                                }, enabled = busy == null, color = colors.error)
                            }
                        }
                    }
                }
            }
        }
        // 编辑/添加仓库
        ParkBottomSheet(
            show = repoEditOpen,
            onDismiss = { if (busy == null) repoEditOpen = false },
            title = if (repoEditIsNew) "添加插件仓库" else "编辑插件仓库",
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                ParkTextField(repoEditUrl, { repoEditUrl = it; errorMessage = null }, label = "仓库 index.json 地址（https://…）", enabled = busy == null)
                ParkTextField(repoEditName, { repoEditName = it }, Modifier.padding(top = 6.dp), label = "名称（可留空）", enabled = busy == null)
                errorMessage?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton(if (busy != null) "获取中…" else "验证并保存", {
                        val target = repoEditUrl.trim()
                        val name = repoEditName.trim()
                        if (target.isBlank()) errorMessage = "请输入仓库地址" else act("正在验证仓库") {
                            val list = withContext(Dispatchers.IO) {
                                val raw = runtime.withRequest { req -> runtime.source.pluginRepository(target, req) }
                                JSONArray(raw).let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
                            }
                            savedRepos = ParkRepositories.upsert(context, target, name.ifBlank { target })
                            repoEditOpen = false
                            message = "仓库已保存（${list.size} 个条目）"
                            if (repoAdminOpen) {
                                repoUrl = target
                                repoEntries = list
                            }
                        }
                    }, Modifier.height(42.dp), enabled = busy == null && repoEditUrl.isNotBlank())
                    ParkButton("取消", { if (busy == null) repoEditOpen = false }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                }
            }
        }
        // 仓库条目弹窗（维护页内也可打开）
        PluginRepoEntriesSheet(
            entries = repoEntries,
            repoUrl = repoUrl,
            busy = busy,
            onDismiss = { if (busy == null) repoEntries = null },
            onLink = { url, keys ->
                act("正在关联仓库") {
                    withContext(Dispatchers.IO) {
                        runtime.withRequest { req -> runtime.source.linkPluginRepository(url, keys, req) }
                    }
                    repoEntries = null
                    message = "已关联仓库，可继续检查插件更新"
                }
            },
            onPreview = { entry, url ->
                act("正在获取仓库插件信息") {
                    val downloadUrl = entry.optString("url")
                    if (downloadUrl.isBlank()) throw IllegalStateException("条目缺少下载地址")
                    val acquired = withContext(Dispatchers.IO) {
                        runtime.withRequest { req ->
                            runtime.source.previewRepositoryPlugin(
                                downloadUrl,
                                entry.optString("sha256").takeIf { it.isNotBlank() && !entry.isNull("sha256") },
                                entry.optString("repositoryUrl").ifBlank { url },
                                entry.optString("key").takeIf { it.isNotBlank() },
                                appVersion, req,
                            )
                        }
                    }
                    closeOffer()
                    repoEntries = null
                    offer = acquired
                    offerTitle = "安装仓库插件：${entry.optString("name").ifBlank { entry.optString("key") }}"
                }
            },
            onRefresh = { url -> fetchRepositoryEntries(url, openEntries = true) },
        )
        return
    }

    // 批量分类选择
    ParkBottomSheet(
        show = batchCategoryOpen,
        onDismiss = { if (busy == null) batchCategoryOpen = false },
        title = "批量设置分类（${selectedKeys.size}）",
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            val options = listOf<Pair<String?, String>>(null to "默认（清除分类）") +
                parkDomainNames.entries.map { (k, v) -> Pair<String?, String>(k, v) }
            options.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { (value, label) ->
                        ParkChip(label, false, Modifier.weight(1f)) {
                            val keys = selectedKeys.toList()
                            act("正在批量设置分类") {
                                withContext(Dispatchers.IO) {
                                    runtime.withRequest { req ->
                                        runtime.source.editPlugins(keys, "category", value, req)
                                    }
                                }
                                batchCategoryOpen = false
                                message = "已为 ${keys.size} 个插件设置分类：$label"
                                revision++
                            }
                        }
                    }
                    if (pair.size == 1) Column(Modifier.weight(1f)) {}
                }
            }
        }
    }

    ParkPage(
        title = "插件管理",
        onBack = {
            if (selectionMode) {
                selectionMode = false
                selectedKeys = emptySet()
            } else onBack()
        },
        actions = {
            if (selectionMode) {
                val allSelected = rows.isNotEmpty() && selectedKeys.size == rows.size
                ParkTextButton(if (allSelected) "取消全选" else "全选", {
                    selectedKeys = if (allSelected) emptySet() else rows.map { it.optString("key") }.toSet()
                }, enabled = busy == null)
                ParkTextButton("完成", { selectionMode = false; selectedKeys = emptySet() })
            } else {
                ParkTextButton("本地文件", { runCatching { pickFile.launch(arrayOf("*/*")) } }, enabled = busy == null)
                ParkTextButton("添加", { showAdd = true; address = "" }, enabled = busy == null)
                ParkTextButton("批量", { selectionMode = true; selectedKeys = emptySet() }, enabled = busy == null && rows.isNotEmpty())
                ParkTextButton("仓库", { startRepoAdmin() }, enabled = busy == null)
                ParkTextButton("更新提醒", { settingsOpen = true }, enabled = busy == null)
            }
        },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().navigationBarsPadding().onGloballyPositioned { coords ->
                val bounds = coords.boundsInRoot()
                listTop = bounds.top
                listBottom = bounds.bottom
            },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("notice") {
                ParkCard {
                    Column(Modifier.padding(14.dp)) {
                        Text("插件与更新", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        Text(
                            "通过 Rust pluginRegistry / editPlugins / setPluginEnabled / movePlugin / previewPlugin* / confirmPlugin 管理站点脚本与 QuickJS 运行时。应用更新只做版本检查与发布页跳转，不自动下载安装包；应用安装与 OTA 仍由宿主 HolyVideo 的更新机制负责，避免两个进程互相覆盖。",
                            modifier = Modifier.padding(top = 6.dp),
                            color = colors.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ParkButton("检查插件更新", { checkPluginUpdates() }, Modifier.height(40.dp), enabled = busy == null)
                            ParkButton("检查应用更新", { checkAppUpdate() }, Modifier.height(40.dp), enabled = busy == null, primary = false)
                            ParkButton("仓库管理", { startRepoAdmin() }, Modifier.height(40.dp), primary = false, enabled = busy == null)
                            ParkButton("更新提醒设置", { settingsOpen = true }, Modifier.height(40.dp), primary = false, enabled = busy == null)
                            ParkButton("分类顺序", { domainOrderDraft = prefs.domainOrder; domainOrderOpen = true }, Modifier.height(40.dp), primary = false, enabled = busy == null)
                            ParkButton(if (probeBusy) "测速中…" else "站点测速", { runProbe() }, Modifier.height(40.dp), primary = false, enabled = !probeBusy && rows.isNotEmpty())
                            if (probeResults.isNotEmpty()) {
                                ParkButton(if (probeApplied) "测速排序已应用" else "应用测速排序", { applyProbeOrder() }, Modifier.height(40.dp), primary = false, enabled = !probeApplied)
                            }
                        }
                        busy?.let {
                            Text(it, modifier = Modifier.padding(top = 8.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                        }
                        message?.let {
                            Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                        }
                        errorMessage?.let {
                            Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                        }
                        val ignoredCount = prefs.ignoredSourceUpdates.size + if (prefs.ignoredAppUpdate.isNotBlank()) 1 else 0
                        if (ignoredCount > 0) {
                            Text(
                                "已忽略版本记录 $ignoredCount 条（应用 ${prefs.ignoredAppUpdate.ifBlank { "无" }}；插件 ${prefs.ignoredSourceUpdates.size} 个）",
                                modifier = Modifier.padding(top = 4.dp),
                                color = colors.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                    }
                }
            }
            if (selectionMode) {
                item("selection-bar") {
                    ParkCard {
                        Column(Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("已选择 ${selectedKeys.size}/${rows.size}", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                                ParkTextButton("清空", { selectedKeys = emptySet() })
                            }
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                ParkTextButton("启用所选", {
                                    val keys = selectedKeys.toList()
                                    act("正在批量启用") {
                                        withContext(Dispatchers.IO) {
                                            runtime.withRequest { req -> runtime.source.editPlugins(keys, "enable", null, req) }
                                        }
                                        message = "已启用 ${keys.size} 个插件"; revision++
                                    }
                                }, enabled = busy == null && selectedKeys.isNotEmpty())
                                ParkTextButton("停用所选", {
                                    val keys = selectedKeys.toList()
                                    act("正在批量停用") {
                                        withContext(Dispatchers.IO) {
                                            runtime.withRequest { req -> runtime.source.editPlugins(keys, "disable", null, req) }
                                        }
                                        message = "已停用 ${keys.size} 个插件"; revision++
                                    }
                                }, enabled = busy == null && selectedKeys.isNotEmpty())
                                ParkTextButton("置顶", {
                                    val keys = selectedKeys.toList()
                                    act("正在批量置顶") {
                                        withContext(Dispatchers.IO) {
                                            runtime.withRequest { req -> runtime.source.editPlugins(keys, "first", null, req) }
                                        }
                                        message = "已置顶 ${keys.size} 个插件"; revision++
                                    }
                                }, enabled = busy == null && selectedKeys.isNotEmpty())
                                ParkTextButton("置底", {
                                    val keys = selectedKeys.toList()
                                    act("正在批量置底") {
                                        withContext(Dispatchers.IO) {
                                            runtime.withRequest { req -> runtime.source.editPlugins(keys, "last", null, req) }
                                        }
                                        message = "已置底 ${keys.size} 个插件"; revision++
                                    }
                                }, enabled = busy == null && selectedKeys.isNotEmpty())
                                ParkTextButton("分类", { batchCategoryOpen = true }, enabled = busy == null && selectedKeys.isNotEmpty())
                                ParkTextButton("恢复内置", { confirmBatchAction = "restore" }, enabled = busy == null && selectedKeys.isNotEmpty())
                                ParkTextButton("批量卸载", { confirmBatchAction = "uninstall" }, enabled = busy == null && selectedKeys.isNotEmpty(), color = colors.error)
                            }
                        }
                    }
                }
            }
            item("title") { ParkSectionTitle("已安装站点与插件（${rows.size}）") }
            if (rows.isEmpty()) item("empty") {
                Text("暂无已安装插件脚本。可点右上角「添加」输入脚本/仓库 URL 或选择本地 .js 文件。", modifier = Modifier.padding(8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            } else {
                items(rows, key = { it.optString("key") }) { row ->
                    val key = row.optString("key")
                    val origin = row.optString("origin", "builtin")
                    val managed = origin in setOf("builtin", "official")
                    val originLabel = when (origin) {
                        "builtin" -> "内置站点"
                        "official" -> "官方站点仓库"
                        "url" -> "URL/仓库安装"
                        else -> "第三方站点"
                    }
                    val selected = key in selectedKeys
                    var handleCoords by remember(key) { mutableStateOf<LayoutCoordinates?>(null) }
                    ParkCard(modifier = Modifier.onSizeChanged { rowHeightPx.value = it.height.coerceAtLeast(72).toFloat() }) {
                        Column(Modifier.fillMaxWidth().padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (selectionMode) {
                                    ParkCheckboxRow(
                                        title = "",
                                        checked = selected,
                                        onCheckedChange = { checked ->
                                            selectedKeys = if (checked) selectedKeys + key else selectedKeys - key
                                        },
                                        modifier = Modifier.size(48.dp),
                                    )
                                } else {
                                    Box(
                                        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                                            .background(colors.surfaceContainerHigh)
                                            .onGloballyPositioned { handleCoords = it }
                                            .pointerInput(key, busy) {
                                                if (busy != null) return@pointerInput
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = {
                                                        dragKey = key
                                                        dragAccum = 0f
                                                        dragAutoVelocity = 0f
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        if (dragKey != key) return@detectDragGesturesAfterLongPress
                                                        val pointerRootY = handleCoords?.localToRoot(change.position)?.y ?: listTop
                                                        val edge = with(density) { 96.dp.toPx() }.coerceAtLeast(1f)
                                                        dragAutoVelocity = when {
                                                            pointerRootY < listTop + edge -> {
                                                                val strength = ((listTop + edge - pointerRootY) / edge).coerceIn(0f, 1f)
                                                                -strength * 1400f
                                                            }
                                                            pointerRootY > listBottom - edge -> {
                                                                val strength = ((pointerRootY - (listBottom - edge)) / edge).coerceIn(0f, 1f)
                                                                strength * 1400f
                                                            }
                                                            else -> 0f
                                                        }
                                                        dragAccum += dragAmount.y
                                                        val step = (dragAccum / rowHeightPx.value.coerceAtLeast(48f)).toInt()
                                                        if (step != 0) {
                                                            val current = rowsState.value.toMutableList()
                                                            val index = current.indexOfFirst { it.optString("key") == key }
                                                            if (index >= 0) {
                                                                val target = (index + step).coerceIn(0, current.lastIndex)
                                                                if (target != index) {
                                                                    val item = current.removeAt(index)
                                                                    current.add(target, item)
                                                                    rows = current
                                                                    dragAccum -= step * rowHeightPx.value.coerceAtLeast(48f)
                                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                } else dragAccum = 0f
                                                            }
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        if (dragKey == key) {
                                                            dragKey = null
                                                            dragAccum = 0f
                                                            dragAutoVelocity = 0f
                                                            val desired = rows.map { it.optString("key") }
                                                            act("正在保存排序") {
                                                                withContext(Dispatchers.IO) {
                                                                    runtime.withRequest { req -> applyPluginOrder(runtime.source, desired, req) }
                                                                }
                                                                message = "插件排序已保存"
                                                                revision++
                                                            }
                                                        }
                                                    },
                                                    onDragCancel = {
                                                        dragKey = null
                                                        dragAccum = 0f
                                                        dragAutoVelocity = 0f
                                                        revision++
                                                    },
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        ParkIcon("list", colors.onSurfaceVariantSummary, Modifier.size(18.dp))
                                    }
                                }
                                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                    Text(key, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOfNotNull(
                                            row.optString("version").takeIf { it.isNotBlank() },
                                            originLabel,
                                            if (row.optBoolean("enabled", true)) "已启用" else "已停用",
                                            probeResults[key]?.label,
                                        ).filter { it.isNotBlank() }.joinToString(" · "),
                                        modifier = Modifier.padding(top = 2.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                    )
                                }
                                if (!selectionMode) {
                                    ParkSwitch(row.optBoolean("enabled", true), { enabled ->
                                        act(if (enabled) "正在启用插件" else "正在停用插件") {
                                            withContext(Dispatchers.IO) {
                                                runtime.withRequest { req -> runtime.source.setPluginEnabled(key, enabled, req) }
                                            }
                                            revision++
                                        }
                                    })
                                }
                            }
                            if (!selectionMode) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    ParkTextButton("设置", { settingsKey = key }, enabled = busy == null)
                                    ParkTextButton("上移", {
                                        val index = rows.indexOfFirst { it.optString("key") == key }
                                        val anchor = rows.getOrNull(index - 1)?.optString("key") ?: return@ParkTextButton
                                        act("正在上移插件") {
                                            withContext(Dispatchers.IO) {
                                                runtime.withRequest { req -> runtime.source.movePlugin(key, anchor, false, req) }
                                            }
                                            revision++
                                        }
                                    }, enabled = busy == null && rows.indexOfFirst { it.optString("key") == key } > 0)
                                    ParkTextButton("下移", {
                                        val index = rows.indexOfFirst { it.optString("key") == key }
                                        val anchor = rows.getOrNull(index + 1)?.optString("key") ?: return@ParkTextButton
                                        act("正在下移插件") {
                                            withContext(Dispatchers.IO) {
                                                runtime.withRequest { req -> runtime.source.movePlugin(key, anchor, true, req) }
                                            }
                                            revision++
                                        }
                                    }, enabled = busy == null && rows.indexOfFirst { it.optString("key") == key } in 0 until rows.lastIndex)
                                    ParkTextButton("分类", { categoryTarget = row }, enabled = busy == null)
                                    if (managed) {
                                        ParkTextButton("恢复内置", { previewInstalled(row, "restore") }, enabled = busy == null)
                                    } else {
                                        if (row.optString("url").isNotBlank()) {
                                            ParkTextButton("原站更新", { previewInstalled(row, "update") }, enabled = busy == null)
                                        }
                                        ParkTextButton("卸载", { previewInstalled(row, "uninstall") }, enabled = busy == null, color = colors.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 添加 URL / 仓库
    ParkBottomSheet(
        show = showAdd,
        onDismiss = { if (busy == null) showAdd = false },
        title = "添加站点脚本 / 仓库",
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text("输入站点脚本（.js）或站点仓库（index.json）的地址；仓库会先列出可用条目并保存到仓库列表。", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            ParkTextField(address, { address = it; errorMessage = null }, Modifier.padding(top = 6.dp), label = "https://…", enabled = busy == null)
            errorMessage?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton("取消", { if (busy == null) showAdd = false }, Modifier.weight(1f).height(40.dp), enabled = busy == null, primary = false)
                ParkButton("预览", {
                    val target = address.trim()
                    if (target.isBlank()) errorMessage = "请输入地址" else act("正在获取插件信息") {
                        if (android.net.Uri.parse(target).lastPathSegment?.endsWith(".json", ignoreCase = true) == true) {
                            val raw = withContext(Dispatchers.IO) {
                                runtime.withRequest { req -> runtime.source.pluginRepository(target, req) }
                            }
                            val list = JSONArray(raw).let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
                            savedRepos = ParkRepositories.upsert(context, target, target)
                            showAdd = false
                            repoUrl = target
                            repoEntries = list
                        } else {
                            val acquired = withContext(Dispatchers.IO) {
                                runtime.withRequest { req -> runtime.source.previewPluginUrl(target, null, appVersion, req) }
                            }
                            closeOffer()
                            showAdd = false
                            offer = acquired
                            offerTitle = "安装网络插件"
                        }
                    }
                }, Modifier.weight(1f).height(40.dp), enabled = busy == null && address.isNotBlank())
            }
        }
    }

    // 仓库条目列表（主流程）
    PluginRepoEntriesSheet(
        entries = repoEntries,
        repoUrl = repoUrl,
        busy = busy,
        onDismiss = { if (busy == null) repoEntries = null },
        onLink = { url, keys ->
            act("正在关联仓库") {
                withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.source.linkPluginRepository(url, keys, req) }
                }
                repoEntries = null
                message = "已关联仓库，可继续检查插件更新"
            }
        },
        onPreview = { entry, url ->
            act("正在获取仓库插件信息") {
                val downloadUrl = entry.optString("url")
                if (downloadUrl.isBlank()) throw IllegalStateException("条目缺少下载地址")
                val acquired = withContext(Dispatchers.IO) {
                    runtime.withRequest { req ->
                        runtime.source.previewRepositoryPlugin(
                            downloadUrl,
                            entry.optString("sha256").takeIf { it.isNotBlank() && !entry.isNull("sha256") },
                            entry.optString("repositoryUrl").ifBlank { url },
                            entry.optString("key").takeIf { it.isNotBlank() },
                            appVersion, req,
                        )
                    }
                }
                closeOffer()
                repoEntries = null
                offer = acquired
                offerTitle = "安装仓库插件：${entry.optString("name").ifBlank { entry.optString("key") }}"
            }
        },
        onRefresh = { url -> fetchRepositoryEntries(url, openEntries = true) },
    )

    // 站点分类顺序
    ParkBottomSheet(domainOrderOpen, { if (busy == null) domainOrderOpen = false }, title = "站点分类顺序") {
        if (domainOrderOpen) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    "长按左侧 ≡ 拖动，或使用上移/下移调整分类顺序；发现页、分类栏按此顺序排列。排序结果保存在 park/settings.json 的 domainOrder。",
                    color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                )
                domainOrderDraft.forEachIndexed { index, key ->
                    val dragging = domainDragKey == key
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (dragging) colors.secondaryContainer else colors.surfaceContainer)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(36.dp).pointerInput(key) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        domainDragKey = key
                                        domainDragAccum = 0f
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        if (domainDragKey != key) return@detectDragGesturesAfterLongPress
                                        domainDragAccum += dragAmount.y
                                        val step = (domainDragAccum / domainRowHeightPx).toInt()
                                        if (step != 0) {
                                            val from = domainOrderDraft.indexOf(key)
                                            if (from >= 0) {
                                                val target = (from + step).coerceIn(0, domainOrderDraft.lastIndex)
                                                if (target != from) {
                                                    domainOrderDraft = ParkOrderLogic.move(domainOrderDraft, from, target)
                                                    domainDragAccum -= step * domainRowHeightPx
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                } else {
                                                    domainDragAccum = 0f
                                                }
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        domainDragKey = null
                                        domainDragAccum = 0f
                                    },
                                    onDragCancel = {
                                        domainDragKey = null
                                        domainDragAccum = 0f
                                    },
                                )
                            },
                            contentAlignment = Alignment.Center,
                        ) { ParkIcon("list", if (dragging) colors.primary else colors.onSurfaceVariantSummary, Modifier.size(18.dp)) }
                        Text("${index + 1}. ${parkDomainNames[key] ?: key}", modifier = Modifier.weight(1f), color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                        ParkTextButton("上移", {
                            if (index > 0) domainOrderDraft = ParkOrderLogic.shift(domainOrderDraft, index, -1)
                        }, enabled = index > 0)
                        ParkTextButton("下移", {
                            if (index < domainOrderDraft.lastIndex) domainOrderDraft = ParkOrderLogic.shift(domainOrderDraft, index, 1)
                        }, enabled = index < domainOrderDraft.lastIndex)
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("恢复默认顺序", {
                        prefs.resetDomainOrder()
                        domainOrderDraft = prefs.domainOrder
                        message = "已恢复默认分类顺序"
                        revision++
                    }, Modifier.height(40.dp), primary = false, enabled = busy == null)
                    ParkButton("保存顺序", {
                        prefs.changeDomainOrder(domainOrderDraft)
                        domainOrderOpen = false
                        message = "分类顺序已保存"
                        revision++
                    }, Modifier.height(40.dp), enabled = busy == null)
                }
            }
        }
    }

    // 分类选择（单站点）
    val catTarget = categoryTarget
    ParkBottomSheet(
        show = catTarget != null,
        onDismiss = { if (busy == null) categoryTarget = null },
        title = "设置分类：${catTarget?.optString("key").orEmpty()}",
    ) {
        if (catTarget != null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                val options = listOf<Pair<String?, String>>(null to "默认（不改分类）") +
                    parkDomainNames.entries.map { (k, v) -> Pair<String?, String>(k, v) }
                options.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { (value, label) ->
                            ParkChip(label, catTarget.optString("category") == value.orEmpty(), Modifier.weight(1f)) {
                                act("正在保存分类") {
                                    withContext(Dispatchers.IO) {
                                        runtime.withRequest { req ->
                                            runtime.source.editPlugins(listOf(catTarget.optString("key")), "category", value, req)
                                        }
                                    }
                                    categoryTarget = null
                                    message = "已更新分类：$label"
                                    revision++
                                }
                            }
                        }
                        if (pair.size == 1) Column(Modifier.weight(1f)) {}
                    }
                }
            }
        }
    }

    // 插件更新确认（支持忽略版本）
    val updates = pendingUpdates
    ParkBottomSheet(
        show = updates != null,
        onDismiss = { if (busy == null) closeUpdates() },
        title = "发现 ${updates?.size ?: 0} 个插件更新",
    ) {
        if (updates != null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("确认前请核对插件来源与版本。更新将逐个预览并确认安装；失败条目保持原版本。", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                updates.forEach { change ->
                    val desc = remember(change) { runCatching { JSONObject(change.description()) }.getOrDefault(JSONObject()) }
                    val entry = desc.optJSONObject("entry")
                    val old = desc.optJSONObject("existing")
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceContainerHigh).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(entry?.optString("name")?.ifBlank { entry.optString("key") } ?: entry?.optString("key").orEmpty(), color = colors.onSurface, style = MiuixTheme.textStyles.body2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${old?.optString("version").orEmpty()} → ${entry?.optString("version").orEmpty()} · ${entry?.optString("key").orEmpty()}",
                                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                        ParkTextButton("忽略此版本", {
                            val key = entry?.optString("key").orEmpty()
                            val version = entry?.optString("version").orEmpty()
                            if (key.isNotBlank() && version.isNotBlank()) {
                                prefs.ignoreSourceUpdates(mapOf(key to version))
                                pendingUpdates = pendingUpdates?.filterNot { it === change }
                                runCatching { change.close() }
                                message = "已忽略 ${entry?.optString("name")?.ifBlank { key } ?: key} v$version 的更新提醒"
                            }
                        }, enabled = busy == null)
                    }
                }
                errorMessage?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("取消", { if (busy == null) closeUpdates() }, Modifier.weight(1f).height(40.dp), enabled = busy == null, primary = false)
                    ParkButton("更新全部", {
                        val target = updates
                        act("正在更新插件") {
                            var applied = 0
                            var failed = 0
                            for (change in target) {
                                try {
                                    val candidate = withContext(Dispatchers.IO) {
                                        runtime.withRequest { req -> runtime.source.previewPluginChange(change, appVersion, req) }
                                    }
                                    try {
                                        withContext(Dispatchers.IO) {
                                            runtime.withRequest { req -> runtime.source.confirmPlugin(candidate, ParkRecoveryBrowser, req) }
                                        }
                                        applied++
                                    } finally {
                                        runCatching { candidate.close() }
                                    }
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (_: Throwable) {
                                    failed++
                                }
                            }
                            closeUpdates()
                            message = "插件更新完成：成功 $applied，失败 $failed"
                            revision++
                        }
                    }, Modifier.weight(1f).height(40.dp), enabled = busy == null)
                }
            }
        }
    }

    // 插件安装/替换/卸载确认
    val candidate = offer
    val offerDesc = remember(candidate) { candidate?.let { runCatching { JSONObject(it.description()) }.getOrNull() } }
    ParkBottomSheet(
        show = candidate != null,
        onDismiss = { if (busy == null) closeOffer() },
        title = offerTitle,
    ) {
        if (candidate != null && offerDesc != null) {
            val manifest = offerDesc.optJSONObject("manifest")
            val existing = offerDesc.optJSONObject("existing")
            val withdraw = offerDesc.optBoolean("withdrawn") || offerDesc.optBoolean("personal")
            val reset = offerDesc.optBoolean("resetPrivateState")
            val name = manifest?.optString("name").orEmpty().ifBlank { existing?.optString("key").orEmpty().ifBlank { "站点插件" } }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(name, color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                val key = manifest?.optString("key").orEmpty().ifBlank { existing?.optString("key").orEmpty() }
                if (key.isNotBlank()) Text("key: $key", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                val versionLine = listOfNotNull(existing?.optString("version")?.takeIf { it.isNotBlank() }, manifest?.optString("version")?.takeIf { it.isNotBlank() }).joinToString(" → ")
                if (versionLine.isNotBlank()) Text("版本：$versionLine", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                manifest?.optString("description")?.takeIf { it.isNotBlank() }?.let {
                    Text(it, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                }
                if (reset) Text("无法核实文件来源：替换后将清除该站点的设置、登录信息、Cookie 与私有数据，需重新登录（书库与下载保留）。", modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                if (withdraw) Text("将移除该站点脚本及其设置/登录/Cookie；书库中的收藏与下载不受影响。", modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                else {
                    offerDesc.optString("sha256").takeIf { it.isNotBlank() }?.let {
                        Text("SHA-256: ${it.take(32)}…", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("站点脚本会以你的身份访问所声明的域名。只安装可信来源。", modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                }
                errorMessage?.let { Text(it, modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("取消", { if (busy == null) closeOffer() }, Modifier.weight(1f).height(40.dp), enabled = busy == null, primary = false)
                    ParkButton(if (withdraw) "移除/卸载" else if (reset) "替换并重置" else "确认安装", {
                        applyOffer(candidate, if (withdraw) "已移除插件" else "插件已应用")
                    }, Modifier.weight(1f).height(40.dp), enabled = busy == null)
                }
            }
        }
    }

    // 更新提醒/忽略版本设置
    ParkBottomSheet(
        show = settingsOpen,
        onDismiss = { settingsOpen = false },
        title = "更新提醒与忽略版本",
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            ParkSwitchRow("启动/后台自动检查插件更新", "打开时可在启动或手动进入更新页时按官方仓库检查；不会自动安装", prefs.autoSourceUpdates) { prefs.changeAutoSourceUpdates(it) }
            ParkSwitchRow("启动时检查应用更新", "应用更新只提示版本说明并跳转官方发布页，不自动下载/安装（避免与宿主 OTA 冲突）", prefs.autoAppUpdates) { prefs.changeAutoAppUpdates(it) }
            ParkSwitchRow("不再提示版本降级", "官方版本号低于当前版本时不弹提示", prefs.ignoreAppDowngrade) { prefs.changeIgnoreAppDowngrade(it) }
            ParkDivider()
            Text("已忽略的应用版本：${prefs.ignoredAppUpdate.ifBlank { "无" }}", modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = colors.onSurface, style = MiuixTheme.textStyles.footnote1)
            val ignoredPlugins = prefs.ignoredSourceUpdates
            if (ignoredPlugins.isNotEmpty()) {
                Text(
                    "已忽略的插件版本：\n" + ignoredPlugins.entries.joinToString("\n") { "${it.key} → ${it.value}" },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                )
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton("清除全部忽略记录", { prefs.clearIgnoredUpdates(); message = "已清除忽略版本记录" }, Modifier.height(40.dp), enabled = ignoredPlugins.isNotEmpty() || prefs.ignoredAppUpdate.isNotBlank(), primary = false)
                ParkButton("关闭", { settingsOpen = false }, Modifier.height(40.dp), primary = false)
            }
            Text(
                "说明：自动检查开关保存到原生偏好并同步 park/settings.json 的 autoSourceUpdates/autoAppUpdates/ignoreAppDowngrade/ignoredSourceUpdates/ignoredAppUpdate；当前原生版本在插件管理页手动检查时同样遵循忽略列表，应用更新不会自动安装 APK。",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
            )
        }
    }

    // 应用更新信息（仅展示，不自动下载安装）
    val rel = releaseInfo
    ParkBottomSheet(
        show = rel != null,
        onDismiss = { releaseInfo = null },
        title = if (rel?.optBoolean("downgrade", false) == true) "发现官方最新版本" else "发现应用新版本",
    ) {
        if (rel != null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("当前版本 $appVersion · 最新版本 ${rel.optString("version")}", color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                if (rel.optBoolean("downgrade", false)) {
                    Text("官方最新版本的版本号低于当前版本，请确认后再决定是否更新。", modifier = Modifier.padding(top = 4.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1)
                }
                rel.optString("notes").takeIf { it.isNotBlank() }?.let {
                    Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.onSurface, style = MiuixTheme.textStyles.footnote1)
                }
                Text(
                    "原生界面不自动下载或覆盖安装 APK：宿主 HolyVideo 的更新机制负责应用安装与 OTA，避免 :leepark 进程与宿主互相覆盖。可打开官方发布页手动更新。",
                    modifier = Modifier.padding(top = 6.dp),
                    color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val version = rel.optString("version")
                    ParkButton("忽略此版本", {
                        if (version.isNotBlank()) {
                            prefs.ignoreAppVersion(version)
                            message = "已忽略应用版本：$version"
                        }
                        releaseInfo = null
                    }, Modifier.height(40.dp), enabled = version.isNotBlank(), primary = false)
                    val url = rel.optString("url").ifBlank { rel.optString("releaseUrl") }.ifBlank { "https://github.com" }
                    ParkButton("官方发布页", {
                        runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                        }.onFailure { errorMessage = "无法打开浏览器" }
                        releaseInfo = null
                    }, Modifier.height(40.dp), primary = false)
                    ParkButton("关闭", { releaseInfo = null }, Modifier.height(40.dp))
                }
            }
        }
    }

    val batchAction = confirmBatchAction
    val (batchEligible, batchSkipped) = batchPluginCandidates(rows, selectedKeys, batchAction.orEmpty())
    ParkBottomSheet(
        show = batchAction != null,
        onDismiss = { if (busy == null) confirmBatchAction = null },
        title = if (batchAction == "restore") "批量恢复内置版本" else "批量卸载插件",
    ) {
        if (batchAction != null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    if (batchAction == "restore")
                        "将从内置脚本恢复 ${batchEligible.size} 个官方/内置插件的脚本版本（保留站点数据；不适用于第三方插件，跳过的 $batchSkipped 个）。请确认继续。"
                    else
                        "将卸载 ${batchEligible.size} 个第三方插件及其设置/登录/Cookie（书库收藏与下载保留；不适用于官方/内置插件，跳过的 $batchSkipped 个）。请确认继续。",
                    color = colors.onSurface,
                    style = MiuixTheme.textStyles.body2,
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("取消", { if (busy == null) confirmBatchAction = null }, Modifier.weight(1f).height(40.dp), enabled = busy == null, primary = false)
                    ParkButton("确认", {
                        val action = batchAction
                        confirmBatchAction = null
                        performBatch(action)
                    }, Modifier.weight(1f).height(40.dp), enabled = busy == null && batchEligible.isNotEmpty())
                }
            }
        }
    }
}

@Composable
private fun PluginRepoEntriesSheet(
    entries: List<JSONObject>?,
    repoUrl: String,
    busy: String?,
    onDismiss: () -> Unit,
    onLink: (String, List<String>) -> Unit,
    onPreview: (JSONObject, String) -> Unit,
    onRefresh: ((String) -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    ParkBottomSheet(
        show = entries != null,
        onDismiss = onDismiss,
        title = "站点仓库（${entries?.size ?: 0}）",
    ) {
        val rows = entries ?: emptyList()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(repoUrl, color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val linked = rows.filterNot { it.isNull("linkVersion") }.mapNotNull { it.optString("key").takeIf { k -> k.isNotBlank() } }
            if (linked.isNotEmpty()) {
                Text("已安装可关联：${linked.joinToString(" · ")}", modifier = Modifier.padding(top = 4.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                ParkButton("关联已安装站点并检查更新", {
                    val url = rows.firstOrNull { it.optString("repositoryUrl").isNotBlank() }?.optString("repositoryUrl")?.ifBlank { repoUrl } ?: repoUrl
                    onLink(url, linked)
                }, Modifier.padding(top = 4.dp).height(38.dp), enabled = busy == null, primary = false)
            }
            if (rows.isEmpty()) Text("仓库没有可用条目", modifier = Modifier.padding(top = 6.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            rows.take(60).forEach { entry ->
                val name = entry.optString("name").ifBlank { entry.optString("key") }
                val ver = entry.optString("version")
                ParkCard(modifier = Modifier.padding(top = 6.dp), onClick = {
                    if (busy == null) {
                        val url = entry.optString("repositoryUrl").ifBlank { repoUrl }
                        onPreview(entry, url)
                    }
                }) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name.ifBlank { "未命名插件" }, color = colors.onSurface, style = MiuixTheme.textStyles.body2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(entry.optString("key").takeIf { it.isNotBlank() }, ver.takeIf { it.isNotBlank() }?.let { "v$it" }).joinToString(" · "),
                                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                            )
                        }
                        ParkIcon("download", colors.primary, Modifier.size(18.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onRefresh != null) {
                    ParkButton("刷新条目", {
                        val url = rows.firstOrNull { it.optString("repositoryUrl").isNotBlank() }?.optString("repositoryUrl")?.ifBlank { repoUrl } ?: repoUrl
                        if (url.isNotBlank()) onRefresh(url)
                    }, Modifier.weight(1f).height(38.dp), enabled = busy == null, primary = false)
                }
                ParkButton("关闭", onDismiss, Modifier.weight(1f).height(38.dp), primary = false)
            }
        }
    }
}
