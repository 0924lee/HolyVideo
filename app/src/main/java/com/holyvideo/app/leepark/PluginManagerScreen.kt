package com.holyvideo.app.leepark

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import uniffi.park_ffi.PluginChange
import uniffi.park_ffi.PluginOffer

/**
 * 插件/站点管理：已安装插件启用/停用、排序、分类、恢复内置、卸载/原站更新；
 * 本地 .js 文件安装、URL/仓库（index.json）安装与关联；插件更新与可用性检查；
 * 应用版本检查（只展示版本说明与官方发布页，不自动下载安装以避开宿主 OTA 边界）。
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
        message = null
        scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                message = "${label}失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    LaunchedEffect(revision) {
        try {
            rows = withContext(Dispatchers.IO) {
                val raw = runtime.withRequest { req -> runtime.source.pluginRegistry(req) }
                val arr = runCatching { JSONObject(raw).optJSONArray("sources") }.getOrNull() ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    .sortedBy { it.optInt("order", Int.MAX_VALUE) }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            message = "读取插件列表失败：${t.message ?: sourceErrorText(t)}"
        }
    }

    fun previewInstalled(row: JSONObject, action: String) {
        act(if (action == "uninstall") "正在准备卸载" else if (action == "restore") "正在读取内置脚本" else "正在检查更新") {
            val key = row.optString("key")
            val bytes = if (action == "restore") {
                withContext(Dispatchers.IO) {
                    val index = context.assets.open("sources/index.json").bufferedReader().use { it.readText() }
                    val file = JSONObject(index).optJSONArray("sources")?.let { arr ->
                        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("key") == key }?.optString("file")
                    }.orEmpty()
                    if (file.isBlank() || file.contains('/') || !file.endsWith(".js")) null
                    else context.assets.open("sources/$file").use { it.readBytes() }
                }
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
                closeUpdates()
                pendingUpdates = items
                message = "发现 ${items.size} 个插件更新，请核对后应用"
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
                        val raw = release.description(true, Build.SUPPORTED_ABIS.toList())
                        JSONObject(raw)
                    }.getOrNull()
                }
                runCatching { release.close() }
                if (info == null) message = "更新清单解析失败" else releaseInfo = info
            }
        }
    }

    ParkPage(
        title = "插件管理",
        onBack = onBack,
        actions = {
            ParkTextButton("本地文件", { runCatching { pickFile.launch(arrayOf("*/*")) } }, enabled = busy == null)
            ParkTextButton("添加", { showAdd = true; address = "" }, enabled = busy == null)
            ParkTextButton("旧版", { LeeparkLegacyBridge.openLegacy(context) })
        },
    ) {
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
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
                            ParkButton("旧版站点管理", { LeeparkLegacyBridge.openLegacy(context) }, Modifier.height(40.dp), primary = false)
                        }
                        busy?.let {
                            Text(it, modifier = Modifier.padding(top = 8.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                        }
                        message?.let {
                            Text(it, modifier = Modifier.padding(top = 6.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                        }
                    }
                }
            }
            item("title") { SmallTitle("已安装站点与插件（${rows.size}）", textColor = colors.primary) }
            if (rows.isEmpty()) item("empty") {
                Text("暂无已安装插件脚本。可点右上角「添加」输入脚本/仓库 URL 或选择本地 .js 文件。", modifier = Modifier.padding(8.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            } else {
                items(rows.size, key = { "plugin:${rows[it].optString("key")}" }) { index ->
                    val row = rows[index]
                    val key = row.optString("key")
                    val origin = row.optString("origin", "builtin")
                    val managed = origin in setOf("builtin", "official")
                    val originLabel = when (origin) {
                        "builtin" -> "内置站点"
                        "official" -> "官方站点仓库"
                        "url" -> "URL/仓库安装"
                        else -> "第三方站点"
                    }
                    ParkCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(key, color = colors.onSurface, style = MiuixTheme.textStyles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOfNotNull(row.optString("version").takeIf { it.isNotBlank() }, originLabel.ifBlank { null }, if (row.optBoolean("enabled", true)) "已启用" else "已停用")
                                            .filter { it.isNotBlank() }.joinToString(" · "),
                                        modifier = Modifier.padding(top = 2.dp),
                                        color = colors.onSurfaceVariantSummary,
                                        style = MiuixTheme.textStyles.footnote2,
                                    )
                                }
                                ParkSwitch(row.optBoolean("enabled", true), { enabled ->
                                    act(if (enabled) "正在启用插件" else "正在停用插件") {
                                        withContext(Dispatchers.IO) {
                                            runtime.withRequest { req -> runtime.source.setPluginEnabled(key, enabled, req) }
                                        }
                                        revision++
                                    }
                                })
                            }
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ParkTextButton("上移", {
                                    val anchor = rows.getOrNull(index - 1)?.optString("key") ?: return@ParkTextButton
                                    act("正在上移插件") {
                                        withContext(Dispatchers.IO) {
                                            runtime.withRequest { req -> runtime.source.movePlugin(key, anchor, false, req) }
                                        }
                                        revision++
                                    }
                                }, enabled = busy == null && index > 0)
                                ParkTextButton("下移", {
                                    val anchor = rows.getOrNull(index + 1)?.optString("key") ?: return@ParkTextButton
                                    act("正在下移插件") {
                                        withContext(Dispatchers.IO) {
                                            runtime.withRequest { req -> runtime.source.movePlugin(key, anchor, true, req) }
                                        }
                                        revision++
                                    }
                                }, enabled = busy == null && index < rows.lastIndex)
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

    // 添加 URL / 仓库
    WindowDialog(
        show = showAdd,
        title = "添加站点脚本 / 仓库",
        summary = "输入站点脚本（.js）或站点仓库（index.json）的地址；仓库会先列出可用条目。",
        onDismissRequest = { if (busy == null) showAdd = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ParkTextField(address, { address = it; message = null }, label = "https://…")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParkButton("取消", { if (busy == null) showAdd = false }, Modifier.weight(1f).height(40.dp), enabled = busy == null, primary = false)
                ParkButton("预览", {
                    val target = address.trim()
                    if (target.isBlank()) message = "请输入地址" else act("正在获取插件信息") {
                        if (android.net.Uri.parse(target).lastPathSegment?.endsWith(".json", ignoreCase = true) == true) {
                            val raw = withContext(Dispatchers.IO) {
                                runtime.withRequest { req -> runtime.source.pluginRepository(target, req) }
                            }
                            val list = JSONArray(raw).let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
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

    // 仓库条目列表
    repoEntries?.let { entries ->
        WindowDialog(
            show = true,
            title = "站点仓库（${entries.size}）",
            summary = repoUrl,
            onDismissRequest = { if (busy == null) repoEntries = null },
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val linked = entries.filterNot { it.isNull("linkVersion") }.mapNotNull { it.optString("key").takeIf { k -> k.isNotBlank() } }
                if (linked.isNotEmpty()) {
                    Text("已安装关联：${linked.joinToString(" · ")}", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                    ParkButton("关联已安装站点并检查更新", {
                        act("正在关联仓库") {
                            withContext(Dispatchers.IO) {
                                runtime.withRequest { req -> runtime.source.linkPluginRepository(repoUrl, linked, req) }
                            }
                            repoEntries = null
                            message = "已关联仓库，可继续检查插件更新"
                        }
                    }, Modifier.height(38.dp), enabled = busy == null, primary = false)
                }
                if (entries.isEmpty()) Text("仓库没有可用条目", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                entries.take(40).forEach { entry ->
                    val name = entry.optString("name").ifBlank { entry.optString("key") }
                    val ver = entry.optString("version")
                    ParkCard(onClick = {
                        if (busy == null) act("正在获取仓库插件信息") {
                            val url = entry.optString("url")
                            if (url.isBlank()) throw IllegalStateException("条目缺少下载地址")
                            val acquired = withContext(Dispatchers.IO) {
                                runtime.withRequest { req ->
                                    runtime.source.previewRepositoryPlugin(
                                        url, entry.optString("sha256").takeIf { it.isNotBlank() && !entry.isNull("sha256") },
                                        entry.optString("repositoryUrl").ifBlank { repoUrl },
                                        entry.optString("key").takeIf { it.isNotBlank() },
                                        appVersion, req,
                                    )
                                }
                            }
                            closeOffer()
                            repoEntries = null
                            offer = acquired
                            offerTitle = "安装仓库插件：$name"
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
            }
        }
    }

    // 分类选择
    categoryTarget?.let { target ->
        ParkBottomSheet(true, { if (busy == null) categoryTarget = null }, title = "设置分类：${target.optString("key")}") {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val options = listOf<Pair<String?, String>>(null to "默认（不改分类）") +
                    parkDomainNames.entries.map { (k, v) -> Pair<String?, String>(k, v) }
                options.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { (value, label) ->
                            ParkChip(label, target.optString("category") == value.orEmpty(), Modifier.weight(1f)) {
                                act("正在保存分类") {
                                    withContext(Dispatchers.IO) {
                                        runtime.withRequest { req ->
                                            runtime.source.editPlugins(listOf(target.optString("key")), "category", value, req)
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

    // 插件更新确认
    pendingUpdates?.let { updates ->
        val lines = remember(updates) {
            updates.mapNotNull { change ->
                runCatching {
                    val desc = JSONObject(change.description())
                    val entry = desc.optJSONObject("entry")
                    val old = desc.optJSONObject("existing")
                    "${old?.optString("version").orEmpty()} → ${entry?.optString("version").orEmpty()} · ${entry?.optString("key").orEmpty()}"
                }.getOrNull()
            }
        }
        WindowDialog(
            show = true,
            title = "发现 ${updates.size} 个插件更新",
            summary = "确认前请核对插件来源与版本。更新将逐个预览并确认安装；失败条目保持原版本。",
            onDismissRequest = { if (busy == null) closeUpdates() },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (lines.isNotEmpty()) {
                    Text(lines.joinToString("\n"), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    val desc = remember(candidate) { candidate?.let { runCatching { JSONObject(it.description()) }.getOrNull() } }
    WindowDialog(
        show = candidate != null,
        title = offerTitle,
        summary = null,
        onDismissRequest = { if (busy == null) closeOffer() },
    ) {
        if (candidate != null && desc != null) {
            val manifest = desc.optJSONObject("manifest")
            val existing = desc.optJSONObject("existing")
            val withdraw = desc.optBoolean("withdrawn") || desc.optBoolean("personal")
            val reset = desc.optBoolean("resetPrivateState")
            val name = manifest?.optString("name").orEmpty().ifBlank { existing?.optString("key").orEmpty().ifBlank { "站点插件" } }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(name, color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                val key = manifest?.optString("key").orEmpty().ifBlank { existing?.optString("key").orEmpty() }
                if (key.isNotBlank()) Text("key: $key", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                val versionLine = listOfNotNull(existing?.optString("version")?.takeIf { it.isNotBlank() }, manifest?.optString("version")?.takeIf { it.isNotBlank() }).joinToString(" → ")
                if (versionLine.isNotBlank()) Text("版本：$versionLine", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                manifest?.optString("description")?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                }
                if (reset) Text("无法核实文件来源：替换后将清除该站点的设置、登录信息、Cookie 与私有数据，需重新登录（书库与下载保留）。", color = colors.error, style = MiuixTheme.textStyles.footnote1)
                if (withdraw) Text("将移除该站点脚本及其设置/登录/Cookie；书库中的收藏与下载不受影响。", color = colors.error, style = MiuixTheme.textStyles.footnote1)
                else {
                    desc.optString("sha256").takeIf { it.isNotBlank() }?.let {
                        Text("SHA-256: ${it.take(32)}…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("站点脚本会以你的身份访问所声明的域名。只安装可信来源。", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton("取消", { if (busy == null) closeOffer() }, Modifier.weight(1f).height(40.dp), enabled = busy == null, primary = false)
                    ParkButton(if (withdraw) "移除/卸载" else if (reset) "替换并重置" else "确认安装", {
                        applyOffer(candidate, if (withdraw) "已移除插件" else "插件已应用")
                    }, Modifier.weight(1f).height(40.dp), enabled = busy == null)
                }
            }
        }
    }

    // 应用更新信息（仅展示，不自动下载安装）
    releaseInfo?.let { info ->
        WindowDialog(
            show = true,
            title = if (info.optBoolean("downgrade", false)) "发现官方最新版本" else "发现应用新版本",
            summary = "当前版本 $appVersion · 最新版本 ${info.optString("version")}",
            onDismissRequest = { releaseInfo = null },
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (info.optBoolean("downgrade", false)) {
                    Text("官方最新版本的版本号低于当前版本，请确认后再决定是否更新。", color = colors.error, style = MiuixTheme.textStyles.footnote1)
                }
                info.optString("notes").takeIf { it.isNotBlank() }?.let {
                    Text(it, color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                }
                Text(
                    "原生界面不自动下载或覆盖安装 APK：宿主 HolyVideo 的更新机制负责应用安装与 OTA，避免 :leepark 进程与宿主互相覆盖。可打开官方发布页手动更新。",
                    color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                )
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val url = info.optString("url").ifBlank { info.optString("releaseUrl") }.ifBlank { "https://github.com" }
                    ParkButton("官方发布页", {
                        runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                        }.onFailure { message = "无法打开浏览器" }
                        releaseInfo = null
                    }, Modifier.weight(1f).height(40.dp), primary = false)
                    ParkButton("关闭", { releaseInfo = null }, Modifier.weight(1f).height(40.dp))
                }
            }
        }
    }
}
