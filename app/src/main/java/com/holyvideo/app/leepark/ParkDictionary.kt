package com.holyvideo.app.leepark

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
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
import uniffi.park_ffi.DictionaryIndex

/** 公共长文本翻译：Rust translateText 单次上限 1000 UTF-16 单元，按 <=900 分段并保留空白。 */
object ParkTranslate {
    suspend fun translateLong(runtime: LeeParkRuntime, original: String, target: String): String {
        return withContext(Dispatchers.IO) {
            val out = StringBuilder()
            var start = 0
            while (start < original.length) {
                var end = (start + 900).coerceAtMost(original.length)
                if (end < original.length) {
                    if (original[end - 1].isHighSurrogate()) end -= 1
                    val boundary = original.lastIndexOfAny(charArrayOf('\n', ' ', '。', '！', '？', '.', ',', '，'), end - 1)
                    if (boundary > start + 200) end = boundary + 1
                }
                val segment = original.substring(start, end)
                val content = segment.trim()
                if (content.isEmpty()) {
                    out.append(segment)
                } else {
                    out.append(segment.takeWhile { it.isWhitespace() })
                    val translated = runtime.withRequest { req -> runtime.source.translateText(content, target, req) }
                    out.append(translated)
                    out.append(segment.takeLastWhile { it.isWhitespace() })
                }
                start = end
            }
            out.toString()
        }
    }
}

private data class DictionaryRow(
    val source: String,
    val locale: String,
    val remoteVersion: String,
    val installed: Boolean,
    val localVersion: String,
)

/**
 * 翻译词库/官方词典管理：官方索引经 Rust officialDictionaries 拉取，
 * 单个词包经 officialDictionary（官方仓库校验 SHA-256）下载后用 ProgressStore.installDictionary
 * 写入 park/tag_translations；删除走 removeDictionary。
 */
@Composable
fun DictionaryManagerScreen(runtime: LeeParkRuntime, prefs: ParkPrefs, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<DictionaryRow>>(emptyList()) }
    var sites by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }

    suspend fun loadRows(): List<DictionaryRow> {
        val inventory = runCatching {
            JSONArray(runtime.store.dictionaryInventory()).let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    .map { it.optString("source") to it.optString("locale") }
                    .toSet()
            }
        }.getOrDefault(emptySet())
        val remote = runCatching {
            runtime.withRequest { req -> runtime.source.officialDictionaries(req) }.use { index ->
                JSONArray(index.packages()).let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                }
            }
        }.getOrNull().orEmpty()
        val byKey = LinkedHashMap<Pair<String, String>, DictionaryRow>()
        for (pkg in remote) {
            val source = pkg.optString("source")
            val locale = pkg.optString("locale")
            if (source.isBlank() || locale.isBlank()) continue
            byKey[source to locale] = DictionaryRow(
                source = source, locale = locale,
                remoteVersion = pkg.optString("version"),
                installed = (source to locale) in inventory,
                localVersion = "",
            )
        }
        for ((source, locale) in inventory) {
            if (source.isBlank() || locale.isBlank()) continue
            if ((source to locale) !in byKey) {
                val localVersion = runCatching {
                    val bytes = runtime.store.installedDictionary(source, locale)
                    bytes?.let { org.json.JSONObject(it.toString(Charsets.UTF_8)).optString("version") }.orEmpty()
                }.getOrDefault("")
                byKey[source to locale] = DictionaryRow(source, locale, "", true, localVersion)
            }
        }
        return byKey.values.sortedWith(compareBy<DictionaryRow> { it.source }.thenBy { it.locale })
    }

    LaunchedEffect(revision) {
        loading = true; error = null
        try {
            val loadedSites = withContext(Dispatchers.IO) {
                runCatching {
                    SourceSite.parseArray(runtime.discoverySourcesJson()).associate { it.key to it.name }
                }.getOrDefault(emptyMap())
            }
            sites = loadedSites
            rows = withContext(Dispatchers.IO) { loadRows() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            error = "读取词典索引失败：${sourceErrorText(t)}"
        } finally {
            loading = false
        }
    }

    fun install(row: DictionaryRow, index: DictionaryIndex? = null) {
        if (busy != null) return
        busy = "正在下载词库：${row.source} · ${row.locale}"
        message = null; error = null
        scope.launch {
            var held: DictionaryIndex? = index
            try {
                val owned = held == null
                val idx = held ?: withContext(Dispatchers.IO) {
                    runtime.withRequest { req -> runtime.source.officialDictionaries(req) }
                }.also { held = it }
                try {
                    withContext(Dispatchers.IO) {
                        val bytes = runtime.withRequest { req ->
                            runtime.source.officialDictionary(idx, row.source, row.locale, req)
                        }
                        runtime.store.installDictionary(row.source, row.locale, bytes)
                    }
                } finally {
                    if (owned) runCatching { idx.close() }
                }
                message = "已安装词典：${row.source} · ${row.locale}"
                revision++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = "词典安装失败：${sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun installAll() {
        if (busy != null) return
        val pending = rows.filter { it.remoteVersion.isNotBlank() && (!it.installed || it.remoteVersion != it.localVersion) }
        if (pending.isEmpty()) {
            message = "所有可用词典均为最新版本"
            return
        }
        busy = "正在下载 ${pending.size} 个词库…"
        message = null; error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val index = runtime.withRequest { req -> runtime.source.officialDictionaries(req) }
                    var ok = 0; var fail = 0
                    try {
                        for (row in pending) {
                            runCatching {
                                val bytes = runtime.withRequest { req ->
                                    runtime.source.officialDictionary(index, row.source, row.locale, req)
                                }
                                runtime.store.installDictionary(row.source, row.locale, bytes)
                            }.onSuccess { ok++ }.onFailure { fail++ }
                        }
                    } finally {
                        runCatching { index.close() }
                    }
                    ok to fail
                }
                message = "词库更新完成：成功 ${result.first}，失败 ${result.second}"
                revision++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = "安装词库失败：${sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    fun remove(row: DictionaryRow) {
        if (busy != null) return
        busy = "正在删除词库…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) { runtime.store.removeDictionary(row.source, row.locale) }
                message = "已删除词典：${row.source} · ${row.locale}"
                revision++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                error = "删除词典失败：${sourceErrorText(t)}"
            } finally {
                busy = null
            }
        }
    }

    ParkPage(
        "翻译词库管理",
        onBack = onBack,
        actions = {
            ParkTextButton("刷新索引", { revision++ }, enabled = busy == null)
            ParkTextButton("全部更新", { installAll() }, enabled = busy == null && !loading)
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                "官方词典索引（Rust officialDictionaries）与已安装词包（park/tag_translations）：\n" +
                    "安装时经 officialDictionary 校验版本与 SHA-256 后写入本地；内联译文、查词面板与官方词典提醒共用这份词库。\n" +
                    "目标语言：${translationLocaleLabels[prefs.novelTranslateLocale] ?: prefs.novelTranslateLocale}；翻译提醒${if (prefs.dictionaryReminders) "开启" else "关闭"}。",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                color = colors.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.footnote1,
            )
            if (busy != null) Text(busy ?: "", modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
            message?.let { Text("✓ $it", modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1) }
            error?.let { Text(it, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = colors.error, style = MiuixTheme.textStyles.footnote1) }
            when {
                loading -> ParkLoading("正在读取官方词典索引…")
                rows.isEmpty() -> ParkError(error ?: "官方词典索引为空或暂时不可用", onRetry = { revision++ })
                else -> LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(rows, key = { "${it.source}:${it.locale}" }) { row ->
                        ParkCard {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${sites[row.source] ?: row.source} · ${translationLocaleLabels[row.locale] ?: row.locale}",
                                        color = colors.onSurface,
                                        style = MiuixTheme.textStyles.body1,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val version = listOf(
                                        row.remoteVersion.takeIf { it.isNotBlank() }?.let { "最新 v$it" } ?: "仅本地已安装",
                                        if (row.installed) "已安装" else "未安装",
                                    ).joinToString(" · ")
                                    Text(version, modifier = Modifier.padding(top = 2.dp), color = colors.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
                                }
                                if (row.remoteVersion.isNotBlank()) {
                                    ParkTextButton(
                                        if (row.installed) "更新/重装" else "安装",
                                        { install(row) },
                                        enabled = busy == null,
                                    )
                                }
                                if (row.installed) {
                                    ParkTextButton("删除", { remove(row) }, enabled = busy == null, color = colors.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 翻译设置语言代码（zh-CN/zh-TW）→ Rust 词库 locale id（zh-Hans/zh-Hant）。 */
fun dictionaryLocaleFor(translationLocale: String): String = when (translationLocale) {
    "zh-CN" -> "zh-Hans"
    "zh-TW" -> "zh-Hant"
    else -> translationLocale
}

/** 官方词典索引缓存 + 内置词包可用性检查（对应旧 TagTranslations 的 bundle/remote 判断）。 */
object ParkDictionaryCatalog {
    private val versions = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val indexLoaded = java.util.concurrent.atomic.AtomicBoolean(false)

    @Synchronized
    private fun ensureIndex(runtime: LeeParkRuntime): Boolean {
        if (indexLoaded.get()) return versions.isNotEmpty()
        return runCatching {
            runtime.withRequest { req -> runtime.source.officialDictionaries(req) }.use { index ->
                val arr = JSONArray(index.packages())
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val source = row.optString("source")
                    val locale = row.optString("locale")
                    if (source.isNotBlank() && locale.isNotBlank()) {
                        versions["$source|$locale"] = row.optString("version")
                    }
                }
            }
            indexLoaded.set(true)
            versions.isNotEmpty()
        }.getOrDefault(false)
    }

    fun bundledBytes(context: android.content.Context, source: String, locale: String): ByteArray? = runCatching {
        context.assets.open("tag_translations/$source/$locale.json").use { it.readBytes() }
    }.getOrNull()

    fun bundledAvailable(context: android.content.Context, source: String, locale: String): Boolean =
        bundledBytes(context, source, locale) != null

    fun hasRemote(runtime: LeeParkRuntime, source: String, locale: String): Boolean {
        ensureIndex(runtime)
        return versions.containsKey("$source|$locale")
    }

    /** 返回 (bundled, remote)；是否可提醒下载。 */
    fun availability(runtime: LeeParkRuntime, context: android.content.Context, source: String, locale: String): Pair<Boolean, Boolean> {
        val bundled = bundledAvailable(context, source, locale)
        val remote = if (hasRemote(runtime, source, locale)) true else false
        return bundled to remote
    }

    /** 下载/安装当前站点语言词库：优先内置词包，否则官方索引下载并校验。返回 null 成功，否则错误文本。 */
    fun install(runtime: LeeParkRuntime, context: android.content.Context, source: String, locale: String): String? {
        return runCatching {
            val bundled = bundledBytes(context, source, locale)
            if (bundled != null) {
                runtime.store.installDictionary(source, locale, bundled)
            } else {
                runtime.withRequest { req -> runtime.source.officialDictionaries(req) }.use { index ->
                    val bytes = runtime.withRequest { req -> runtime.source.officialDictionary(index, source, locale, req) }
                    runtime.store.installDictionary(source, locale, bytes)
                }
            }
            null
        }.getOrElse { t ->
            t.message ?: "翻译包安装失败，请重试"
        }
    }
}

/** 本会话已提示过的站点+语言，避免反复弹出（对应旧 TagTranslations 的 guide claim/deferred）。 */
object ParkDictionaryGuideSeen {
    private val shown = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun claim(source: String, locale: String): Boolean = shown.add("$source|$locale")
    fun release(source: String, locale: String) { shown.remove("$source|$locale") }
}

/**
 * 标签翻译词库下载引导（旧 LeePark `TagTranslationPackGuide` / 上游 `DictionaryGuide` 的原生版）：
 * 在进入作品详情（有标签）或小说阅读时，若开启提醒、本站未被忽略、词库未安装且内置/官方可用，则提示下载；
 * 支持立即下载、本站不再提醒、所有站点不再提醒、稍后。
 */
@Composable
fun DictionaryGuideHost(
    runtime: LeeParkRuntime,
    prefs: ParkPrefs,
    source: String,
    sourceName: String,
    active: Boolean,
    localeKey: String,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dictLocale = remember(localeKey) { dictionaryLocaleFor(localeKey) }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(active, source, dictLocale, prefs.dictionaryReminders, prefs.ignoredDictionaries) {
        if (!active || source.isBlank() || !prefs.dictionaryReminders || source in prefs.ignoredDictionaries) return@LaunchedEffect
        if (show) return@LaunchedEffect
        try {
            val (shouldShow, bundled) = withContext(Dispatchers.IO) {
                val installed = runCatching { runtime.store.installedDictionary(source, dictLocale) != null }.getOrDefault(false)
                if (installed) return@withContext (false to false)
                val available = runCatching { ParkDictionaryCatalog.availability(runtime, context, source, dictLocale) }.getOrDefault(false to false)
                (available.first || available.second) to available.first
            }
            if (shouldShow && ParkDictionaryGuideSeen.claim(source, dictLocale)) {
                failed = false
                message = null
                show = true
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            // 索引不可用/离线时不打扰用户
        }
    }

    ParkBottomSheet(
        show = show,
        onDismiss = { if (!busy) { show = false } },
        title = "下载标签翻译词库",
    ) {
        if (show) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    "${sourceName.ifBlank { source }} · ${translationLocaleLabels[localeKey] ?: dictLocale}",
                    color = colors.onSurface,
                    style = MiuixTheme.textStyles.body2,
                )
                Text(
                    "仅下载本站当前语言的标签词库；可在设置「翻译词库 / 官方词典」中选择站点和语言，下载或删除词包。词库只影响标签显示，原站数据不被改写。",
                    modifier = Modifier.padding(top = 6.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.footnote1,
                )
                if (busy) {
                    Text("正在下载并安装词库…", modifier = Modifier.padding(top = 8.dp), color = colors.primary, style = MiuixTheme.textStyles.footnote1)
                }
                message?.let {
                    Text(
                        it,
                        modifier = Modifier.padding(top = 8.dp).fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp)).background(colors.secondaryContainer).padding(8.dp),
                        color = if (failed) colors.error else colors.onSecondaryContainer,
                        style = MiuixTheme.textStyles.footnote1,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ParkButton(if (busy) "下载中…" else "立即下载", {
                        if (!busy) {
                            busy = true; message = null; failed = false
                            scope.launch {
                                try {
                                    val err = withContext(Dispatchers.IO) {
                                        ParkDictionaryCatalog.install(runtime, context, source, dictLocale)
                                    }
                                    if (err == null) {
                                        message = "翻译包已安装"
                                        failed = false
                                    } else {
                                        message = "翻译包安装失败，请重试"
                                        failed = true
                                    }
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (t: Throwable) {
                                    message = "翻译包安装失败，请重试"
                                    failed = true
                                } finally { busy = false }
                            }
                        }
                    }, Modifier.height(40.dp), enabled = !busy || message == "翻译包已安装")
                    ParkTextButton("本站不再提醒", {
                        if (!busy) {
                            show = false
                            prefs.ignoreDictionarySource(source)
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { runtime.store.ignoreDictionaryReminder(source) }
                                }
                            }
                        }
                    }, enabled = !busy)
                    ParkTextButton("所有站点不再提醒", {
                        if (!busy) {
                            show = false
                            prefs.changeDictionaryReminders(false)
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { runtime.store.savePreference("tagDownloadReminders", "false") }
                                }
                            }
                        }
                    }, enabled = !busy)
                    ParkTextButton("稍后", { if (!busy) show = false }, color = colors.onSurfaceVariantSummary)
                }
                if (message == "翻译包已安装") {
                    Row(Modifier.padding(top = 4.dp)) {
                        ParkButton("关闭", { show = false }, Modifier.height(38.dp), primary = false)
                    }
                }
            }
        }
    }
}
