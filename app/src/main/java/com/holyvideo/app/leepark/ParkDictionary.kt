package com.holyvideo.app.leepark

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
