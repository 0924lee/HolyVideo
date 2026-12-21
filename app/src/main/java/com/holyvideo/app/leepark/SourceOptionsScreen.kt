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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 单站点设置/账号页（对齐上游 SourceOptions + LeePark 旧版站点设置）：
 * - 读取 Rust sourceManifest + sourceOptions/siteAccount；
 * - 托管账号：读取 values.managedAccount；开启前确认“确认并注册”；未就绪时“重试专用账号”（复用已保存账号）；
 * - 登录表单/网页登录/退出登录；剪贴板识别只回填字段，需用户确认后点登录；
 * - 站点声明 settings（switch/select/text/password）逐项保存（setSourceOption）。
 */
@Composable
fun SourceOptionsScreen(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    source: String,
    onBack: () -> Unit,
    onSourceChanged: () -> Unit = {},
    openLoginOnOpen: Boolean = false,
    managementMode: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var manifest by remember(source) { mutableStateOf<JSONObject?>(null) }
    var options by remember(source) { mutableStateOf(JSONObject()) }
    var account by remember(source) { mutableStateOf<uniffi.park_ffi.SiteAccount?>(null) }
    var loading by remember(source) { mutableStateOf(true) }
    var error by remember(source) { mutableStateOf<String?>(null) }
    var retry by remember(source) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmManaged by remember { mutableStateOf(false) }
    var loginSheet by remember { mutableStateOf(false) }
    var documentTarget by remember { mutableStateOf<Triple<String, Boolean, String>?>(null) }
    var editSpec by remember { mutableStateOf<JSONObject?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var clipboardWarning by remember { mutableStateOf<String?>(null) }
    var registryRow by remember(source) { mutableStateOf<JSONObject?>(null) }
    var confirmRestore by remember(source) { mutableStateOf(false) }
    var confirmUninstall by remember(source) { mutableStateOf(false) }
    val appVersion = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    val fieldValues = remember(source) { androidx.compose.runtime.mutableStateMapOf<String, String>() }

    suspend fun refreshOptions(updateAccount: Boolean = true) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val opts = runtime.withRequest { req ->
                    if (managementMode) runtime.source.pluginOptions(source, req) else runtime.source.sourceOptions(source, req)
                }
                val acc = if (updateAccount) {
                    runCatching { runtime.withRequest { req -> runtime.source.siteAccount(source, req) } }.getOrNull()
                } else account
                JSONObject(opts) to acc
            }
        }
        loaded.onSuccess { options = it.first; account = it.second }
    }

    LaunchedEffect(source, retry) {
        loading = true; error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val m = runCatching {
                    JSONObject(
                        runtime.withRequest { req ->
                            if (managementMode) runtime.source.pluginManifest(source, req) else runtime.source.sourceManifest(source, req)
                        }
                    )
                }.getOrNull()
                val opts = runCatching {
                    JSONObject(runtime.withRequest { req ->
                        if (managementMode) runtime.source.pluginOptions(source, req) else runtime.source.sourceOptions(source, req)
                    })
                }.getOrDefault(JSONObject())
                val acc = if (m?.optJSONObject("account") != null || m?.optJSONObject("capabilities")?.optBoolean("status", false) == true) {
                    runCatching { runtime.withRequest { req -> runtime.source.siteAccount(source, req) } }.getOrNull()
                } else null
                Triple(m, opts, acc)
            }
            manifest = loaded.first
            options = loaded.second
            account = loaded.third
            if (openLoginOnOpen && loaded.first?.optJSONObject("account")?.optJSONArray("fields")?.length() ?: 0 > 0) {
                loginSheet = true
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = sourceErrorText(t)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(source, retry) {
        registryRow = withContext(Dispatchers.IO) {
            runCatching {
                val raw = runtime.withRequest { req -> runtime.source.pluginRegistry(req) }
                JSONArray(raw).let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        .firstOrNull { it.optString("key") == source }
                }
            }.getOrNull()
        }
    }

    fun openOriginalSite(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            android.widget.Toast.makeText(context, "无法打开原站，请稍后重试", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun perform(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label; message = null; error = null
        scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = "${label}失败：${t.message ?: sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun restoreBuiltinVersion() {
        val row = registryRow ?: return
        perform("正在恢复内置版本") {
            val bytes = withContext(Dispatchers.IO) { bundledScriptBytes(context, source) }
                ?: throw IllegalStateException("未找到内置脚本")
            val offer = withContext(Dispatchers.IO) {
                runtime.withRequest { req ->
                    runtime.source.previewInstalledPlugin(row.toString(), "restore", bytes, appVersion, req)
                }
            }
            try {
                withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.source.confirmPlugin(offer, ParkRecoveryBrowser, req) }
                }
            } finally {
                runCatching { offer.close() }
            }
            refreshOptions()
            onSourceChanged()
            message = "已恢复内置版本"
        }
    }

    fun updateFromOriginal(address: String) {
        if (address.isBlank()) return
        perform("正在从原地址更新") {
            val offer = withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.previewPluginUrl(address, null, appVersion, req) }
            }
            try {
                withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.source.confirmPlugin(offer, ParkRecoveryBrowser, req) }
                }
            } finally {
                runCatching { offer.close() }
            }
            refreshOptions()
            onSourceChanged()
            message = "已从原地址更新并应用"
        }
    }

    fun uninstallSource() {
        val row = registryRow ?: return
        perform("正在卸载站点") {
            val offer = withContext(Dispatchers.IO) {
                runtime.withRequest { req ->
                    runtime.source.previewInstalledPlugin(row.toString(), "uninstall", null, appVersion, req)
                }
            }
            try {
                withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.source.confirmPlugin(offer, ParkRecoveryBrowser, req) }
                }
            } finally {
                runCatching { offer.close() }
            }
            message = "已卸载站点"
            onSourceChanged()
            onBack()
        }
    }

    fun changeManaged(enabled: Boolean) {
        confirmManaged = false
        perform(if (enabled) "正在处理专用账号…" else "正在关闭托管账号…") {
            withContext(Dispatchers.IO) {
                runtime.withRequest { req -> runtime.source.setManagedAccount(source, enabled, req) }
            }
            refreshOptions()
            onSourceChanged()
            message = if (enabled) "托管账号已启用" else "托管账号已关闭"
        }
    }

    fun saveOption(spec: JSONObject, value: Any) {
        val key = spec.optString("key")
        val encoded = when (value) {
            is String -> JSONObject.quote(value)
            is Boolean -> value.toString()
            is Number -> value.toString()
            else -> JSONObject.quote(value.toString())
        }
        perform("保存设置") {
            val raw = withContext(Dispatchers.IO) {
                runtime.withRequest { req ->
                    if (managementMode) runtime.source.setPluginOption(source, key, encoded, req)
                    else runtime.source.setSourceOption(source, key, encoded, req)
                }
            }
            options = JSONObject(raw)
            editSpec = null
            onSourceChanged()
            message = "已保存：${spec.optString("label").ifBlank { key }}"
        }
    }

    val doc = documentTarget
    if (doc != null) {
        SiteDocumentScreen(
            runtime = runtime,
            source = source,
            address = doc.first,
            login = doc.second,
            title = doc.third,
            onBack = {
                documentTarget = null
                runCatching { ParkCookieBridge.flush() }
            },
            onCompleted = {
                documentTarget = null
                runCatching { ParkCookieBridge.flush() }
                scope.launch {
                    runCatching { refreshOptions() }
                    onSourceChanged()
                    message = if (doc.second) "网页登录已完成并同步会话" else "站点验证/页面已关闭并同步 Cookie"
                }
            },
        )
        return
    }

    val m = manifest
    val accountSpec = m?.optJSONObject("account")
    val values = options.optJSONObject("values") ?: JSONObject()
    val managedActive = accountSpec?.optBoolean("managedAccount", false) == true &&
        values.optBoolean("managedAccount", false)
    val signed = account?.loggedIn == true
    val runtimeBusy = busy != null

    ParkPage(
        title = m?.optString("name").orEmpty().ifBlank { source } + " · 设置",
        onBack = onBack,
        actions = {
            val originalUrl = listOfNotNull(
                m?.optString("origin"),
                m?.optString("homepage"),
                registryRow?.optString("url"),
            ).firstOrNull { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
            if (originalUrl.isNotBlank()) {
                ParkTextButton("原站", { openOriginalSite(originalUrl) })
            }
            ParkTextButton("刷新", { retry++ }, enabled = !runtimeBusy)
        },
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (loading) {
                Text("正在读取站点配置…", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
            }
            busy?.let { Text(it, color = colors.primary, style = MiuixTheme.textStyles.footnote1) }
            error?.let {
                Text(it, color = colors.error, style = MiuixTheme.textStyles.footnote1)
                ParkButton("重试", { retry++ }, Modifier.height(38.dp), primary = false)
            }
            message?.let { Text("✓ $it", color = colors.primary, style = MiuixTheme.textStyles.footnote1) }

            if (accountSpec != null) {
                ParkCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("站点账号", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        val loginUrl = accountSpec.optString("loginUrl")
                        val homepage = m?.optString("homepage").orEmpty()
                        val fields = accountSpec.optJSONArray("fields")?.let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        }.orEmpty()
                        if (signed) {
                            Text("已登录${account?.name?.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()}", color = colors.onSurface, style = MiuixTheme.textStyles.body2)
                            ParkButton("退出登录", {
                                perform("退出登录") {
                                    withContext(Dispatchers.IO) {
                                        runtime.withRequest { req -> runtime.source.signOut(source, req) }
                                    }
                                    refreshOptions()
                                    onSourceChanged()
                                    message = "已退出登录"
                                }
                            }, Modifier.height(38.dp), enabled = !runtimeBusy, primary = false)
                        } else if (managedActive) {
                            Text(
                                "专用账号尚未就绪。重试会继续使用已保存的账号，不会重复创建。",
                                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
                            )
                            ParkButton(
                                if (busy != null) "正在准备专用账号…" else "重试专用账号",
                                { changeManaged(true) },
                                Modifier.height(38.dp),
                                enabled = !runtimeBusy,
                            )
                        } else {
                            accountSpec.optString("hint").takeIf { it.isNotBlank() }?.let {
                                Text(it, color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                            }
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (loginUrl.isNotBlank()) {
                                    ParkButton("网页登录", {
                                        documentTarget = Triple(loginUrl, true, "网页登录")
                                    }, Modifier.height(38.dp), enabled = !runtimeBusy)
                                }
                                if (fields.isNotEmpty()) {
                                    ParkButton("原生登录", {
                                        clipboardWarning = null
                                        loginSheet = true
                                    }, Modifier.height(38.dp), enabled = !runtimeBusy, primary = false)
                                }
                                if (homepage.isNotBlank()) {
                                    ParkButton("站点页面", {
                                        documentTarget = Triple(homepage, false, "站点页面")
                                    }, Modifier.height(38.dp), enabled = !runtimeBusy, primary = false)
                                }
                            }
                        }
                        if (accountSpec.optBoolean("managedAccount", false)) {
                            ParkDivider()
                            ParkSwitchRow(
                                "托管专用账号",
                                "开启后由插件自动注册并维护专用账号（先在确认弹窗确认）；手动账号不会被替换；未就绪时可重试复用同一账号。",
                                values.optBoolean("managedAccount", false),
                                enabled = !runtimeBusy,
                            ) { enabled ->
                                if (enabled) confirmManaged = true else changeManaged(false)
                            }
                            if (managedActive && signed) {
                                ParkButton("重试专用账号", { changeManaged(true) }, Modifier.height(36.dp), enabled = !runtimeBusy, primary = false)
                            }
                        }
                    }
                }
            }

            val specs = m?.optJSONArray("settings")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }.orEmpty()
            if (specs.isNotEmpty()) {
                ParkCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("站点设置", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                        val configured = options.optJSONArray("configured")?.let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
                        }.orEmpty()
                        specs.forEach { spec ->
                            val key = spec.optString("key")
                            if (key.isBlank()) return@forEach
                            val title = spec.optString("label").ifBlank { key }
                            when (spec.optString("type", "text")) {
                                "switch" -> ParkSwitchRow(
                                    title = title,
                                    summary = spec.optString("summary").takeIf { it.isNotBlank() },
                                    checked = (values.opt(key) ?: spec.opt("default")) == true,
                                    enabled = !runtimeBusy && key != "managedAccount",
                                ) { saveOption(spec, it) }
                                else -> {
                                    val secret = spec.optString("type") == "password" || spec.optBoolean("secret", false)
                                    val current = when {
                                        secret -> if (key in configured) "••••••" else "未设置"
                                        spec.optString("type") == "select" -> spec.optJSONArray("values")?.let { arr ->
                                            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                                                .firstOrNull { it.opt("value") == values.opt(key) }?.optString("label").orEmpty()
                                        }.orEmpty().ifBlank { values.optString(key, spec.optString("default")) }
                                        else -> values.optString(key, spec.optString("default"))
                                    }
                                    ParkRow(
                                        title = title,
                                        summary = current,
                                        onClick = {
                                            if (key == "managedAccount" && accountSpec?.optBoolean("managedAccount", false) == true) {
                                                if (values.optBoolean("managedAccount", false)) changeManaged(false) else confirmManaged = true
                                            } else {
                                                editSpec = spec
                                                editDraft = if (secret) "" else values.optString(key, spec.optString("default"))
                                            }
                                        },
                                        enabled = !runtimeBusy,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val originUrl = listOfNotNull(
                m?.optString("origin"),
                m?.optString("homepage"),
                registryRow?.optString("url"),
            ).firstOrNull { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
            ParkCard {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("站点与网络", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    ParkRow(
                        title = "后台自动处理站点验证",
                        summary = if (originUrl.isNotBlank()) "打开原站页面完成验证并同步 Cookie（不绕过 CAPTCHA）；原站：$originUrl" else "站点清单未提供原站地址",
                        onClick = { if (originUrl.isNotBlank()) documentTarget = Triple(originUrl, false, "站点验证") },
                        enabled = !runtimeBusy && originUrl.isNotBlank(),
                    )
                    if (originUrl.isNotBlank()) {
                        ParkButton("打开原站", { openOriginalSite(originUrl) }, Modifier.height(38.dp), enabled = !runtimeBusy, primary = false)
                    }
                }
            }
            val row = registryRow
            if (row != null) {
                val origin = row.optString("origin", "builtin")
                val managed = origin in setOf("builtin", "official")
                val canRestore = origin == "builtin"
                val sourceUrl = row.optString("url")
                if (canRestore || !managed) {
                    ParkCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("站点维护", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                            Text(
                                "来源：$origin · 版本：${row.optString("version").ifBlank { "未知" }}",
                                color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2,
                            )
                            if (canRestore) {
                                ParkButton("恢复内置版本", { confirmRestore = true }, Modifier.height(38.dp), enabled = !runtimeBusy, primary = false)
                            }
                            if (!managed && sourceUrl.isNotBlank()) {
                                ParkButton("从原地址更新", { updateFromOriginal(sourceUrl) }, Modifier.height(38.dp), enabled = !runtimeBusy, primary = false)
                                Text(sourceUrl, color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (!managed) {
                                ParkButton("卸载此站点", { confirmUninstall = true }, Modifier.height(38.dp), enabled = !runtimeBusy, primary = false)
                            }
                        }
                    }
                }
            }
            if (m == null && !loading) {
                Text("无法读取该站点清单；可尝试刷新。", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
            }
        }
    }

    // 开启托管账号确认
    ParkDialog(
        title = "启用专用自动维护账号？",
        message = "启用后将由站点插件自动注册并维护专用账号，账号和密码只保存在本机；登录过期后自动重新登录，失败重试会复用同一账号。已有手动账号不会被替换。",
        confirm = "确认并注册",
        onConfirm = { changeManaged(true) },
        onDismiss = { confirmManaged = false },
        show = confirmManaged,
    )
    ParkDialog(
        show = confirmRestore,
        title = "恢复内置版本",
        message = "将使用安装包内置的站点插件替换当前脚本，账号与设置保留。是否继续？",
        confirm = "恢复",
        onConfirm = { confirmRestore = false; restoreBuiltinVersion() },
        onDismiss = { confirmRestore = false },
    )
    ParkDialog(
        show = confirmUninstall,
        title = "卸载此站点？",
        message = "该站点的设置、登录信息与 Cookie 都会被删除；书库中的收藏与下载不受影响。是否继续？",
        confirm = "卸载",
        onConfirm = { confirmUninstall = false; uninstallSource() },
        onDismiss = { confirmUninstall = false },
    )

    // 原生登录表单
    val loginSpec = manifest?.optJSONObject("account")
    val loginFields = loginSpec?.optJSONArray("fields")?.let { arr ->
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }.orEmpty()
    ParkBottomSheet(show = loginSheet, onDismiss = { if (busy == null) loginSheet = false }, title = loginSpec?.optString("title").orEmpty().ifBlank { "站点登录" }) {
        if (loginSpec != null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("登录信息会发送给原站，登录会话保存在本机隔离分区。", color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
                loginSpec.optString("hint").takeIf { it.isNotBlank() }?.let {
                    Text(it, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                }
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ParkTextButton("从剪贴板识别", {
                        clipboardWarning = null
                        val raw = runCatching {
                            val cb = context.getSystemService(android.content.ClipboardManager::class.java)
                            cb?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.let { clip ->
                                runCatching { clip.coerceToText(context).toString() }.getOrElse { clip.text?.toString().orEmpty() }
                            }.orEmpty()
                        }.getOrElse { clipboardWarning = "无法读取剪贴板，请重试"; "" }
                        if (raw.isNotBlank()) {
                            val keys = loginFields.map { it.optString("key") }.filter { it.isNotBlank() }
                            val parsed = pastedAccountFields(raw, keys, loginSpec.optString("type"))
                            if (parsed.isEmpty()) clipboardWarning = "没有在剪贴板里识别到对应账号字段"
                            else {
                                parsed.forEach { (k, v) -> fieldValues[k] = v }
                                clipboardWarning = "已识别 ${parsed.size} 个字段，请确认后点「登录」（不会自动提交）"
                            }
                        }
                    }, enabled = busy == null)
                    Text(
                        clipboardWarning ?: "识别结果仅回填，需手动点登录",
                        modifier = Modifier.weight(1f).padding(start = 6.dp),
                        color = if (clipboardWarning != null) colors.primary else colors.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.footnote2,
                    )
                }
                loginFields.forEach { field ->
                    val key = field.optString("key")
                    ParkTextField(
                        fieldValues[key].orEmpty(),
                        { fieldValues[key] = it; message = null },
                        Modifier.padding(top = 6.dp),
                        label = field.optString("label").ifBlank { key } + if (field.optBoolean("optional", false)) "（可选）" else "",
                        enabled = busy == null,
                    )
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParkButton(if (busy != null) "正在提交…" else "登录", {
                        val submit = loginFields.associate { f -> f.optString("key") to fieldValues[f.optString("key")].orEmpty().trim() }
                            .filterKeys { it.isNotBlank() }
                        val missing = loginFields.filter { f ->
                            val key = f.optString("key")
                            key.isNotBlank() && !f.optBoolean("optional", false) && submit[key].isNullOrEmpty()
                        }
                        if (missing.isNotEmpty()) {
                            message = "请填写必填字段：${missing.joinToString("、") { it.optString("label").ifBlank { it.optString("key") } }}"
                        } else {
                            perform("登录") {
                                val result = withContext(Dispatchers.IO) {
                                    runtime.withRequest { req -> runtime.source.signIn(source, submit, req) }
                                }
                                account = result
                                fieldValues.clear()
                                loginSheet = false
                                refreshOptions()
                                onSourceChanged()
                                message = if (result.loggedIn) "登录成功${if (result.name.isNotBlank()) "：${result.name}" else ""}" else "登录已提交，但站点尚未确认登录状态"
                            }
                        }
                    }, Modifier.height(42.dp), enabled = busy == null)
                    ParkButton("取消", { if (busy == null) loginSheet = false }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                }
            }
        }
    }

    // 选项编辑（文本/密码/下拉）
    val spec = editSpec
    ParkBottomSheet(show = spec != null, onDismiss = { if (busy == null) editSpec = null }, title = spec?.optString("label")?.ifBlank { spec.optString("key") } ?: "编辑设置") {
        if (spec != null) {
            val key = spec.optString("key")
            val secret = spec.optString("type") == "password" || spec.optBoolean("secret", false)
            val choices = if (spec.optString("type") == "select") spec.optJSONArray("values")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }.orEmpty() else emptyList()
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (choices.isNotEmpty()) {
                    val current = values.opt(key) ?: spec.opt("default")
                    choices.forEach { choice ->
                        val value = choice.opt("value")
                        val label = choice.optString("label").ifBlank { value?.toString().orEmpty() }
                        ParkRow(
                            title = label,
                            summary = if (current == value) "当前选择" else null,
                            onClick = { if (busy == null) saveOption(spec, value ?: "") },
                        )
                    }
                } else {
                    ParkTextField(
                        editDraft,
                        { editDraft = it },
                        label = if (secret) "新值（留空不修改；已保存密钥不回显）" else key,
                        singleLine = spec.optString("type") != "text",
                        maxLines = if (spec.optString("type") == "text") 6 else 1,
                        enabled = busy == null,
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParkButton(if (busy != null) "保存中…" else "保存", {
                            if (!secret || editDraft.isNotEmpty()) saveOption(spec, editDraft)
                        }, Modifier.height(42.dp), enabled = busy == null && (!secret || editDraft.isNotEmpty()))
                        ParkButton("取消", { if (busy == null) editSpec = null }, Modifier.height(42.dp), enabled = busy == null, primary = false)
                    }
                }
            }
        }
    }
}
