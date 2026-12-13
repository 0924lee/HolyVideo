package com.holyvideo.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.catalog.BatchProgress
import com.holyvideo.app.catalog.CatalogRefresh
import com.holyvideo.app.catalog.RefreshKind
import com.holyvideo.app.catalog.SourceKind
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsCardSeed
import com.holyvideo.app.cms.CmsError
import com.holyvideo.app.cms.CmsUrls
import com.holyvideo.app.cms.CmsImportPlan
import com.holyvideo.app.cms.CmsPlayRoute
import com.holyvideo.app.cms.CmsProbeResult
import com.holyvideo.app.cms.SubscriptionDraft
import com.holyvideo.app.cms.SubscriptionParser
import com.holyvideo.app.cms.SubscriptionSite
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.LibraryRepository
import com.holyvideo.app.plugin.ImportDecision
import com.holyvideo.app.plugin.ImportFormatRouter
import com.holyvideo.app.plugin.PluginDocument
import com.holyvideo.app.plugin.PluginPreview
import com.holyvideo.app.plugin.PluginPreviewItem
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.shell.MainTab
import com.holyvideo.app.shell.ShellNavigation
import com.holyvideo.app.shell.ShellPlace
import com.holyvideo.app.ui.compose.CmsHomeMemory
import com.holyvideo.app.telegram.TelegramClient
import com.holyvideo.app.telegram.TelegramCredentialStore
import com.holyvideo.app.xcollect.AndroidXTransport
import com.holyvideo.app.xcollect.XCollectException
import com.holyvideo.app.xcollect.XCookiePaste
import com.holyvideo.app.xcollect.XCookieStore
import com.holyvideo.app.xcollect.XSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

data class LibraryUi(
    val loading: Boolean = true,
    val importing: Boolean = false,
    val refreshing: Boolean = false,
    val refreshStatus: String = "",
    val importMessage: String = "",
    val importDismissed: Int = 0,
    val catalogs: List<CatalogEntity> = emptyList(),
    val coverPreviews: Boolean? = null,
    val cmsCategoryCounts: Map<String, Int> = emptyMap(),
    val pluginSummaries: Map<String, String> = emptyMap(),
    /** 资源页插件卡即时封面（ensureCover 成功后立刻喂给 UI，不等 Room 回流）。 */
    val pluginCardCovers: Map<String, String> = emptyMap(),
    val draggingId: String? = null,
)

data class PluginPreviewUi(
    val items: List<PluginPreviewItem>,
    val selected: Set<String> = emptySet(),
)

data class PluginChoice(
    val label: String,
    val latencyMs: Int = -1,
    val reachable: Boolean = false,
    val selected: Boolean = false,
)

data class PluginSheet(
    val catalogId: String,
    val kind: String,
    val rows: List<PluginChoice> = emptyList(),
    val note: String = "",
    val busy: Boolean = true,
)

data class SubscriptionPreviewUi(
    val items: List<SubscriptionSite>,
    val httpSkipped: Int,
    val deduped: Int,
    val rejected: Int,
    val overLimit: Int,
    val notice: String,
    val selected: Set<String>,
    val listedApis: Set<String> = emptySet(),
)

data class SourceImportOffer(
    val document: PluginDocument,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val sizeLabel: String,
    val sourceHost: String,
    val sourceUrl: String,
    val originsLabel: String,
    val capabilityTags: List<String>,
    val signaturePresent: Boolean,
    val installed: Boolean,
) {
    val kindLabel: String
        get() {
            val kind = if (installed) "已安装" else "新视频源"
            return if (author.isBlank()) kind else "$kind · $author"
        }

    val signatureLabel: String
        get() = if (signaturePresent) "已签名" else "未签名"
}

sealed class SourceImportUi {
    data object Hidden : SourceImportUi()
    data class Loading(val sourceHost: String, val progress: String) : SourceImportUi()
    data class Ready(val offer: SourceImportOffer) : SourceImportUi()
    data class Failed(val message: String, val sourceHost: String) : SourceImportUi()
}

sealed class LibraryPrompt {
    data class Login(val message: String) : LibraryPrompt()
    data class PluginManage(
        val catalogId: String,
        val title: String,
        val cookieSummary: String,
        val accountEnabled: Boolean,
        val loggedIn: Boolean,
        val loginFields: List<com.holyvideo.app.plugin.PluginAccountField>,
        val submitLabel: String,
    ) : LibraryPrompt()
    data class Configure(val id: String, val title: String, val message: String) : LibraryPrompt()
    data class Notice(val title: String, val message: String) : LibraryPrompt()
}

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app as HolyVideoApp
    private val repository = graph.repository
    private val settings = graph.settings
    private val cookies = XCookieStore(app)
    private val transport = AndroidXTransport()
    private val _ui = MutableStateFlow(LibraryUi())
    private var catalogDrag: CatalogDrag? = null
    val ui: StateFlow<LibraryUi> = _ui.asStateFlow()
    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()
    private val _playCatalog = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val playCatalog: SharedFlow<String> = _playCatalog.asSharedFlow()
    private val _prompts = MutableSharedFlow<LibraryPrompt>(extraBufferCapacity = 1)
    val prompts: SharedFlow<LibraryPrompt> = _prompts.asSharedFlow()
    private val _shellRequest = MutableSharedFlow<ShellPlace>(extraBufferCapacity = 1)
    val shellRequest: SharedFlow<ShellPlace> = _shellRequest.asSharedFlow()
    private val _subscription = MutableStateFlow<SubscriptionPreviewUi?>(null)
    private val _pluginPreview = MutableStateFlow<PluginPreviewUi?>(null)
    val pluginPreview: StateFlow<PluginPreviewUi?> = _pluginPreview.asStateFlow()
    private val _pluginProbe = MutableStateFlow<Map<String, String>>(emptyMap())
    val pluginProbe: StateFlow<Map<String, String>> = _pluginProbe.asStateFlow()
    private var pluginDocuments: List<PluginDocument> = emptyList()
    private val _sourceImport = MutableStateFlow<SourceImportUi>(SourceImportUi.Hidden)
    val sourceImport: StateFlow<SourceImportUi> = _sourceImport.asStateFlow()
    private var sourceImportJob: Job? = null
    private var offerSourceUrl: String = ""
    private var offerSourceHost: String = ""
    private val _pluginSheet = MutableStateFlow<PluginSheet?>(null)
    val pluginSheet: StateFlow<PluginSheet?> = _pluginSheet.asStateFlow()
    private val _pluginUpdating = MutableStateFlow("")
    val pluginUpdating: StateFlow<String> = _pluginUpdating.asStateFlow()
    private val _pluginUpdated = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val pluginUpdated: SharedFlow<String> = _pluginUpdated.asSharedFlow()
    private var pluginTargets: List<String> = emptyList()
    private var pluginSheetEpoch = 0
    private val detailMemory = HashMap<String, CmsDetail>()
    val subscription: StateFlow<SubscriptionPreviewUi?> = _subscription.asStateFlow()
    private val _subscriptionError = MutableStateFlow("")
    val subscriptionError: StateFlow<String> = _subscriptionError.asStateFlow()
    private val _subscriptionBusy = MutableStateFlow(false)
    val subscriptionBusy: StateFlow<Boolean> = _subscriptionBusy.asStateFlow()
    private val _subscriptionProbe = MutableStateFlow<Map<String, CmsProbeResult>>(emptyMap())
    val subscriptionProbe: StateFlow<Map<String, CmsProbeResult>> = _subscriptionProbe.asStateFlow()
    private val _subscriptionMissing = MutableStateFlow<List<CmsCardSeed>>(emptyList())
    val subscriptionMissing: StateFlow<List<CmsCardSeed>> = _subscriptionMissing.asStateFlow()
    private val _allowHttpSources = MutableStateFlow(false)
    val allowHttpSources: StateFlow<Boolean> = _allowHttpSources.asStateFlow()
    private var subscriptionSources: List<String> = emptyList()
    private var subscriptionNotice = ""
    private var probeJob: Job? = null
    private val coverAsked = mutableSetOf<String>()
    private var refreshJob: Job? = null
    @Volatile private var refreshAlive = false
    private var pendingIds: List<String> = emptyList()
    private val notice = RefreshNotice()

    fun setResourcesVisible(visible: Boolean) {
        if (notice.setVisible(visible)) publishNotice()
    }

    private fun publishNotice() {
        val (refreshing, status) = notice.snapshot()
        _ui.update { it.copy(refreshing = refreshing, refreshStatus = status) }
    }

    init {
        viewModelScope.launch {
            settings.coverPreviews.collect { enabled ->
                _ui.update { it.copy(coverPreviews = enabled) }
            }
        }
        viewModelScope.launch {
            repository.subscriptionArrival.collect { draft ->
                presentSubscription(draft, "这是资源站订阅，已改走订阅预览。")
            }
        }
        viewModelScope.launch {
            repository.pluginArrival.collect { documents ->
                presentPlugins(documents)
            }
        }
        viewModelScope.launch {
            var seen = false
            settings.allowHttpSources.collect { allowed ->
                val previous = _allowHttpSources.value
                _allowHttpSources.value = allowed
                if (seen && allowed != previous && subscriptionSources.isNotEmpty()) {
                    presentSubscription(SubscriptionParser.merge(subscriptionSources, allowed), subscriptionNotice)
                }
                seen = true
            }
        }
        viewModelScope.launch {
            repository.awaitReady()
            repository.catalogs.collect { catalogs ->
                val counts = runCatching { repository.cms.categoryCounts() }.getOrDefault(emptyMap())
                val summaries = runCatching { repository.plugins.summaries() }.getOrDefault(emptyMap())
                val shown = projectCatalogDrag(catalogs)
                _ui.update {
                    it.copy(
                        loading = false,
                        catalogs = shown,
                        draggingId = catalogDrag?.id,
                        cmsCategoryCounts = counts,
                        pluginSummaries = summaries,
                    )
                }
            }
        }
    }

    fun importPickerDismissed() {
        if (_ui.value.importing) return
        _ui.update { it.copy(importDismissed = it.importDismissed + 1, importMessage = "没有选择文件") }
    }

    fun import(uris: List<Uri>, playJson: Boolean) {
        if (uris.isEmpty() || _ui.value.importing) return
        viewModelScope.launch {
            _ui.update { it.copy(importing = true, importMessage = "正在导入") }
            try {
                val files = uris.map { repository.readUri(it) }
                val summary = repository.import(files)
                if (summary.subscription != null) {
                    if (summary.files > 0) {
                        _ui.update { it.copy(importMessage = summary.message()) }
                        _toasts.emit(summary.message())
                    } else {
                        _ui.update { it.copy(importMessage = "这是资源站订阅，已改走订阅预览。") }
                        _toasts.emit("这是资源站订阅，已改走订阅预览。")
                    }
                    return@launch
                }
                _ui.update { it.copy(importMessage = summary.message()) }
                _toasts.emit(summary.message())
                if (playJson) {
                    val target = summary.catalogIds.lastOrNull()
                    if (target != null) {
                        settings.setCatalog(target)
                        _playCatalog.emit(target)
                    }
                }
            } catch (error: Exception) {
                val message = "导入失败：${error.message ?: "未知错误"}"
                _ui.update { it.copy(importMessage = message) }
                _toasts.emit(message)
            } finally {
                _ui.update { it.copy(importing = false) }
            }
        }
    }

    fun addWebsite(key: String) {
        viewModelScope.launch {
            val message = runCatching { repository.park.install(key) }
                .getOrElse { error -> error.message ?: "没有加入资源" }
            _toasts.emit(message)
            if (message.startsWith("已")) requestPlace(ShellNavigation.select(MainTab.Resources))
        }
    }

    fun play(catalogId: String) {
        viewModelScope.launch {
            val catalog = repository.catalog(catalogId)
            if (catalog != null && CmsPlayRoute.opensSource(catalog.sourcePlatform)) {
                requestPlace(ShellNavigation.openCms(catalogId))
                return@launch
            }
            settings.setCatalog(catalogId)
            _playCatalog.emit(catalogId)
        }
    }

    fun requestPlace(next: ShellPlace) {
        _shellRequest.tryEmit(next)
    }

    fun previewSubscriptionText(text: String) {
        sourceImportJob?.cancel()
        sourceImportJob = viewModelScope.launch {
            _subscriptionBusy.value = true
            _subscriptionError.value = ""
            try {
                val decision = ImportFormatRouter.route(text)
                beginSourceImportIfNeeded(decision, text)
                applyImportDecision(decision, fallbackText = text)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                showImportError(importFailureMessage(error, "解析失败"))
            } finally {
                _subscriptionBusy.value = false
            }
        }
    }

    fun previewSubscriptionFile(uri: Uri) {
        sourceImportJob?.cancel()
        sourceImportJob = viewModelScope.launch {
            _subscriptionBusy.value = true
            _subscriptionError.value = ""
            try {
                val file = repository.readUri(uri)
                val text = LibraryRepository.decode(file.bytes)
                val decision = ImportFormatRouter.route(text)
                beginSourceImportIfNeeded(decision, text)
                applyImportDecision(decision, fallbackText = text)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                showImportError(error.message ?: "读不到文件")
            } finally {
                _subscriptionBusy.value = false
            }
        }
    }

    fun previewSubscriptionUrl(raw: String) {
        sourceImportJob?.cancel()
        sourceImportJob = viewModelScope.launch {
            _subscriptionBusy.value = true
            _subscriptionError.value = ""
            try {
                val text = raw.trim()
                val decision = ImportFormatRouter.route(text)
                beginSourceImportIfNeeded(decision, text)
                applyImportDecision(decision, fallbackText = text)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                showImportError(importFailureMessage(error, "拉取失败"))
            } finally {
                _subscriptionBusy.value = false
            }
        }
    }

    private suspend fun applyImportDecision(decision: ImportDecision, fallbackText: String) {
        when (decision) {
            is ImportDecision.Failed -> showImportError(decision.message)
            is ImportDecision.Plugin -> presentPlugins(listOf(decision.document))
            is ImportDecision.Plugins -> presentPlugins(decision.documents, skipped = decision.skipped)
            is ImportDecision.Fetch -> {
                // 1.7.180 起 Fetch 误走插件 fetchBody（不跟重定向、不 reveal），
                // 订阅清单 URL 一旦 302 就整段失败。改回 SubscriptionFetcher：
                // HTTPS 重定向 + CmsPayload.reveal；失败时再退回带重定向的插件拉取。
                offerSourceUrl = decision.url
                offerSourceHost = CmsUrls.host(decision.url).ifBlank { offerSourceHost.ifBlank { "远程源" } }
                if (_sourceImport.value is SourceImportUi.Loading) {
                    _sourceImport.value = SourceImportUi.Loading(
                        offerSourceHost,
                        "正在获取远程分享链接…",
                    )
                }
                val body = fetchImportPayload(decision.url)
                when (val next = ImportFormatRouter.route(body)) {
                    is ImportDecision.Fetch -> showImportError("地址返回的还是链接，请粘贴插件包或订阅清单。")
                    is ImportDecision.Plain -> applyPlainImport(body)
                    else -> applyImportDecision(next, fallbackText = body)
                }
            }
            is ImportDecision.MacCms -> {
                presentSubscription(SubscriptionParser.parse(decision.json, _allowHttpSources.value), "")
            }
            is ImportDecision.Playlist, is ImportDecision.Plain -> applyPlainImport(fallbackText)
        }
    }

    private suspend fun fetchImportPayload(url: String): String {
        return try {
            repository.cms.fetchList(url)
        } catch (first: Exception) {
            try {
                repository.plugins.fetchBody(url)
            } catch (_: Exception) {
                throw first
            }
        }
    }

    private suspend fun applyPlainImport(text: String) {
        if (!SubscriptionParser.looksLike(text)) {
            showImportError("这不是资源站订阅清单。")
            return
        }
        presentSubscription(SubscriptionParser.parse(text, _allowHttpSources.value), "")
    }

    private fun showImportError(message: String) {
        // 源导入加载面板在显示时，失败留在面板上显示原因，不再跳到导入页。
        val current = _sourceImport.value
        if (current is SourceImportUi.Loading) {
            _sourceImport.value = SourceImportUi.Failed(
                message,
                current.sourceHost.ifBlank { offerSourceHost },
            )
            return
        }
        _subscriptionError.value = message
        requestPlace(ShellNavigation.openImport())
    }

    private fun importFailureMessage(error: Exception, fallback: String): String {
        return when (error) {
            is com.holyvideo.app.plugin.PluginInputException -> error.message ?: fallback
            is CmsError -> error.message ?: fallback
            else -> error.message ?: fallback
        }
    }

    fun toggleSubscription(api: String) {
        _subscription.update { current ->
            if (current == null) return@update null
            val selected = current.selected.toMutableSet()
            if (!selected.add(api)) selected.remove(api)
            current.copy(selected = selected)
        }
    }

    fun selectAllSubscriptions() {
        _subscription.update { current ->
            current?.copy(selected = current.items.map { it.api }.toSet())
        }
    }

    fun selectNewSubscriptions() {
        _subscription.update { current ->
            current?.copy(selected = current.items.filter { !it.installed }.map { it.api }.toSet())
        }
    }

    fun selectAvailableSubscriptions() {
        val preview = _subscription.value ?: return
        val marks = _subscriptionProbe.value
        if (marks.size < preview.items.size) {
            _toasts.tryEmit("还在探测，稍后再选可用的。")
            return
        }
        val available = marks.filterValues { it.ok }.keys
        if (available.isEmpty()) {
            val pending = marks.size < preview.items.size
            _toasts.tryEmit(if (pending) "还在检测，稍后再选可用的。" else "没有检测成功的站点，仍可以手动勾选。")
            return
        }
        _subscription.update { current -> current?.copy(selected = available) }
    }

    fun selectNoneSubscriptions() {
        _subscription.update { current -> current?.copy(selected = emptySet()) }
    }

    fun togglePlugin(id: String) {
        _pluginPreview.update { current ->
            if (current == null) return@update null
            val selected = current.selected.toMutableSet()
            if (!selected.add(id)) selected.remove(id)
            current.copy(selected = selected)
        }
    }

    fun selectAllPlugins() {
        _pluginPreview.update { current -> current?.copy(selected = current.items.map { it.id }.toSet()) }
    }

    fun selectNonePlugins() {
        _pluginPreview.update { current -> current?.copy(selected = emptySet()) }
    }

    fun selectAvailablePlugins() {
        val marks = _pluginProbe.value
        val available = marks.filterValues { !it.startsWith("失败") && it.isNotBlank() }.keys
        if (available.isEmpty()) {
            _toasts.tryEmit(if (marks.isEmpty()) "还在检测，稍后再选可用的。" else "没有检测成功的插件，仍可以手动勾选。")
            return
        }
        _pluginPreview.update { current -> current?.copy(selected = available) }
    }

    fun retestPlugin(id: String) {
        val document = pluginDocuments.firstOrNull { it.id == id } ?: return
        _pluginProbe.update { it - id }
        viewModelScope.launch {
            val message = runCatching { repository.plugins.probe(document) }.getOrElse { error ->
                "失败：${error.message ?: "不能安装"}"
            }
            _pluginProbe.update { it + (id to message) }
        }
    }

    fun dismissPluginPreview() {
        _pluginPreview.value = null
        _pluginProbe.value = emptyMap()
        pluginDocuments = emptyList()
    }

    fun confirmPlugins() {
        val preview = _pluginPreview.value ?: return
        val chosen = pluginDocuments.filter { it.id in preview.selected }
        if (chosen.isEmpty()) {
            _toasts.tryEmit("先勾选要导入的插件")
            return
        }
        viewModelScope.launch {
            _subscriptionBusy.value = true
            try {
                val message = repository.plugins.install(chosen, "")
                dismissPluginPreview()
                _toasts.emit(message)
                val summaries = runCatching { repository.plugins.summaries() }.getOrDefault(emptyMap())
                _ui.update { it.copy(pluginSummaries = summaries) }
                requestPlace(ShellPlace(com.holyvideo.app.shell.MainTab.Resources))
            } catch (error: Exception) {
                _subscriptionError.value = error.message ?: "导入失败"
            } finally {
                _subscriptionBusy.value = false
            }
        }
    }

    fun updatePlugin(catalogId: String) {
        _pluginUpdating.value = catalogId
        viewModelScope.launch {
            val message = runCatching { repository.plugins.update(catalogId) }.getOrElse { error ->
                error.message ?: "更新失败"
            }
            if (_pluginUpdating.value == catalogId) _pluginUpdating.value = ""
            if (message.startsWith("已更新")) {
                CmsHomeMemory.forget(catalogId)
                _pluginUpdated.tryEmit(catalogId)
            }
            _toasts.emit(message)
        }
    }

    fun openPluginLines(catalogId: String) {
        val epoch = ++pluginSheetEpoch
        _pluginSheet.value = PluginSheet(catalogId, "线路", emptyList(), "正在检测线路", true)
        viewModelScope.launch {
            val targets = runCatching { repository.plugins.originTargets(catalogId) }.getOrElse { error ->
                if (epoch != pluginSheetEpoch) return@launch
                _pluginSheet.value = PluginSheet(catalogId, "线路", emptyList(), error.message ?: "检测失败", false)
                return@launch
            }
            if (epoch != pluginSheetEpoch) return@launch
            if (targets.isEmpty()) {
                _pluginSheet.value = PluginSheet(catalogId, "线路", emptyList(), "没有可检测的线路。", false)
                return@launch
            }
            pluginTargets = targets
            val active = runCatching { repository.plugins.activeOrigin(catalogId) }.getOrDefault("")
            _pluginSheet.value = PluginSheet(
                catalogId,
                "线路",
                targets.mapIndexed { index, url ->
                    PluginChoice("线路 ${index + 1}", selected = url.isNotBlank() && url == active)
                },
                "正在检测线路",
                true,
            )
            val timings = coroutineScope {
                targets.mapIndexed { index, url ->
                    async(Dispatchers.IO) { index to repository.plugins.timeOrigin(url) }
                }.awaitAll()
            }
            if (epoch != pluginSheetEpoch) return@launch
            val note = runCatching { repository.plugins.lineNote(catalogId) }.getOrDefault("线路检测完成，共 ${targets.size} 条")
            if (epoch != pluginSheetEpoch) return@launch
            _pluginSheet.update { current ->
                current?.copy(
                    rows = current.rows.mapIndexed { index, row ->
                        val latency = timings.firstOrNull { it.first == index }?.second ?: -1
                        row.copy(latencyMs = latency, reachable = latency >= 0)
                    },
                    note = note,
                    busy = false,
                )
            }
        }
    }

    fun openPluginMirrors(catalogId: String) {
        val epoch = ++pluginSheetEpoch
        _pluginSheet.value = PluginSheet(catalogId, "镜像", emptyList(), "正在获取镜像", true)
        viewModelScope.launch {
            val rows = runCatching { repository.plugins.mirrorTargets(catalogId) }.getOrElse { error ->
                if (epoch != pluginSheetEpoch) return@launch
                _pluginSheet.value = PluginSheet(catalogId, "镜像", emptyList(), error.message ?: "镜像获取失败", false)
                return@launch
            }
            if (epoch != pluginSheetEpoch) return@launch
            if (rows.isEmpty()) {
                _pluginSheet.value = PluginSheet(catalogId, "镜像", emptyList(), "没有发现镜像。", false)
                return@launch
            }
            pluginTargets = rows.map { it.second }
            val active = runCatching { repository.plugins.activeOrigin(catalogId) }.getOrDefault("")
            _pluginSheet.value = PluginSheet(
                catalogId,
                "镜像",
                rows.mapIndexed { index, (label, url) ->
                    PluginChoice(label, selected = url == active)
                },
                "发现 ${rows.size} 条镜像",
                true,
            )
            val timings = coroutineScope {
                rows.mapIndexed { index, (_, url) ->
                    async(Dispatchers.IO) { index to repository.plugins.timeOrigin(url) }
                }.awaitAll()
            }
            if (epoch != pluginSheetEpoch) return@launch
            _pluginSheet.update { current ->
                current?.copy(
                    rows = current.rows.mapIndexed { index, row ->
                        val latency = timings.firstOrNull { it.first == index }?.second ?: -1
                        row.copy(latencyMs = latency, reachable = latency >= 0)
                    },
                    busy = false,
                )
            }
        }
    }

    fun choosePluginSheet(index: Int) {
        val sheet = _pluginSheet.value ?: return
        val url = pluginTargets.getOrNull(index) ?: return
        val label = sheet.rows.getOrNull(index)?.label ?: return
        val latency = sheet.rows.getOrNull(index)?.latencyMs ?: -1
        pluginSheetEpoch += 1
        viewModelScope.launch {
            val message = runCatching {
                repository.plugins.useMirror(sheet.catalogId, url)
                val timing = if (latency >= 0) "（${latency}ms）" else ""
                "已切换到$label$timing"
            }.getOrElse { error -> error.message ?: "不能切换。" }
            _pluginSheet.update { current ->
                current?.copy(rows = current.rows.mapIndexed { rowIndex, row -> row.copy(selected = rowIndex == index) }, busy = false)
            }
            _toasts.emit(message)
        }
    }

    fun dismissPluginSheet() {
        pluginSheetEpoch += 1
        pluginTargets = emptyList()
        _pluginSheet.value = null
    }

    fun cachedPluginDetail(catalogId: String, vodId: String): CmsDetail? = detailMemory["$catalogId\u0000$vodId"]

    fun keepPluginDetail(catalogId: String, vodId: String, detail: CmsDetail) {
        detailMemory["$catalogId\u0000$vodId"] = detail
    }

    fun retestSubscription(api: String) {
        if (api.isBlank()) return
        _subscriptionProbe.update { it - api }
        viewModelScope.launch {
            val result = runCatching { repository.cms.probe(listOf(api)) }.getOrNull()?.firstOrNull() ?: return@launch
            _subscriptionProbe.update { it + (result.api to result) }
        }
    }

    fun setAllowHttpSources(enabled: Boolean) {
        viewModelScope.launch { settings.setAllowHttpSources(enabled) }
    }

    fun ensureCmsCover(catalogId: String) {
        if (catalogId.isBlank()) return
        synchronized(coverAsked) {
            if (!coverAsked.add(catalogId)) return
        }
        viewModelScope.launch {
            val cover = runCatching { repository.cms.ensureCover(catalogId) }.getOrDefault("")
            if (cover.isBlank()) synchronized(coverAsked) { coverAsked.remove(catalogId) }
        }
    }

    /** 资源页插件卡片没有可用封面时，补一张（先缓存列表，再首页；成功后立刻写入 pluginCardCovers）。 */
    fun ensurePluginCover(catalogId: String) {
        if (catalogId.isBlank()) return
        synchronized(coverAsked) {
            if (!coverAsked.add("plugin:$catalogId")) return
        }
        viewModelScope.launch {
            val cover = runCatching { repository.plugins.ensureCover(catalogId) }.getOrDefault("").trim()
            if (com.holyvideo.app.plugin.PluginCover.allowed(cover)) {
                _ui.update { it.copy(pluginCardCovers = it.pluginCardCovers + (catalogId to cover)) }
            } else {
                synchronized(coverAsked) { coverAsked.remove("plugin:$catalogId") }
            }
        }
    }

    /** 这张预览图失败后换下一张。同一地址只试一次，网络抖动不会改掉还能显示的封面。 */
    fun repairPluginCover(catalogId: String, failedUrl: String) {
        if (catalogId.isBlank() || failedUrl.isBlank()) return
        val key = "repair:$catalogId\u0000${failedUrl.trim()}"
        synchronized(coverAsked) {
            if (!coverAsked.add(key)) return
        }
        viewModelScope.launch {
            val cover = runCatching { repository.plugins.repairCover(catalogId, failedUrl) }.getOrDefault("").trim()
            if (com.holyvideo.app.plugin.PluginCover.allowed(cover) && cover != failedUrl.trim()) {
                _ui.update { it.copy(pluginCardCovers = it.pluginCardCovers + (catalogId to cover)) }
            }
        }
    }

    fun dismissSubscription() {
        probeJob?.cancel()
        _subscription.value = null
        _subscriptionError.value = ""
        _subscriptionMissing.value = emptyList()
        _subscriptionProbe.value = emptyMap()
        subscriptionSources = emptyList()
    }

    fun confirmSubscription(removeMissing: Boolean? = null) {
        val preview = _subscription.value ?: return
        val chosen = preview.items.filter { it.api in preview.selected }
        if (chosen.isEmpty()) {
            _toasts.tryEmit("先勾选要导入的站点")
            return
        }
        viewModelScope.launch {
            if (removeMissing == null) {
                val existing = repository.catalogList()
                    .filter { it.sourcePlatform == CmsPlayRoute.PLATFORM }
                    .map { CmsCardSeed(it.id, it.sourceAccounts.trim(), it.name, it.customName) }
                val missing = CmsImportPlan.missing(existing, preview.listedApis)
                if (missing.isNotEmpty()) {
                    _subscriptionMissing.value = missing
                    return@launch
                }
            }
            val doomed = if (removeMissing == true) _subscriptionMissing.value else emptyList()
            _subscriptionMissing.value = emptyList()
            _subscriptionBusy.value = true
            try {
                val message = repository.cms.importSites(chosen)
                doomed.forEach { seed -> repository.deleteCatalog(seed.id) }
                _subscription.value = null
                _subscriptionError.value = ""
                _toasts.emit(message)
                val counts = runCatching { repository.cms.categoryCounts() }.getOrDefault(emptyMap())
                _ui.update { it.copy(cmsCategoryCounts = counts) }
                requestPlace(ShellPlace(com.holyvideo.app.shell.MainTab.Resources))
            } catch (error: Exception) {
                _subscriptionError.value = error.message ?: "导入失败"
            } finally {
                _subscriptionBusy.value = false
            }
        }
    }


    private fun beginSourceImportIfNeeded(decision: ImportDecision, raw: String) {
        when (decision) {
            is ImportDecision.Fetch -> {
                // 外部 hghubx:// 一键导入才先升起加载面板；普通订阅 URL 仍走导入页。
                if (!raw.startsWith("hghubx://", ignoreCase = true)) return
                val host = CmsUrls.host(decision.url).ifBlank { "远程源" }
                offerSourceUrl = decision.url
                offerSourceHost = host
                _sourceImport.value = SourceImportUi.Loading(host, "正在获取远程分享链接…")
            }
            is ImportDecision.Plugin -> {
                offerSourceUrl = ""
                offerSourceHost = "本地分享"
                _sourceImport.value = SourceImportUi.Loading("本地分享", "正在解析视频源…")
            }
            is ImportDecision.Plugins -> {
                if (decision.documents.size == 1) {
                    offerSourceUrl = ""
                    offerSourceHost = "本地分享"
                    _sourceImport.value = SourceImportUi.Loading("本地分享", "正在解析视频源…")
                }
            }
            else -> Unit
        }
    }

    private suspend fun presentSourceOffer(document: PluginDocument, installedIds: Set<String>) {
        val host = offerSourceHost.ifBlank {
            document.origins.firstOrNull()?.let { CmsUrls.host(it) }.orEmpty().ifBlank { "本地分享" }
        }
        val installed = document.id in installedIds || document.catalogId in installedIds
        val bytes = document.rawJson.toByteArray(Charsets.UTF_8).size
        _pluginPreview.value = null
        _pluginProbe.value = emptyMap()
        _sourceImport.value = SourceImportUi.Ready(
            SourceImportOffer(
                document = document,
                name = document.name,
                version = document.version,
                author = document.author,
                description = document.description,
                sizeLabel = formatSourceBytes(bytes),
                sourceHost = host,
                sourceUrl = offerSourceUrl.ifBlank { document.updateUrls.firstOrNull().orEmpty() },
                originsLabel = (document.origins + document.publishOrigins).distinct().joinToString("\n"),
                capabilityTags = document.capabilities.tags(),
                signaturePresent = document.signaturePresent,
                installed = installed,
            ),
        )
    }

    fun dismissSourceImport() {
        sourceImportJob?.cancel()
        sourceImportJob = null
        _sourceImport.value = SourceImportUi.Hidden
        offerSourceUrl = ""
        offerSourceHost = ""
        if (_pluginPreview.value == null) {
            pluginDocuments = emptyList()
        }
    }

    fun confirmSourceImport() {
        val ready = _sourceImport.value as? SourceImportUi.Ready ?: return
        val document = ready.offer.document
        sourceImportJob?.cancel()
        sourceImportJob = viewModelScope.launch {
            _subscriptionBusy.value = true
            try {
                repository.plugins.install(listOf(document), ready.offer.sourceUrl)
                val message = "已导入 " + ready.offer.name + " v" + ready.offer.version
                dismissSourceImport()
                _toasts.emit(message)
                val summaries = runCatching { repository.plugins.summaries() }.getOrDefault(emptyMap())
                _ui.update { it.copy(pluginSummaries = summaries) }
                requestPlace(ShellPlace(com.holyvideo.app.shell.MainTab.Resources))
            } catch (error: Exception) {
                _sourceImport.value = SourceImportUi.Failed(
                    error.message ?: "导入失败",
                    ready.offer.sourceHost,
                )
            } finally {
                _subscriptionBusy.value = false
            }
        }
    }

    private fun formatSourceBytes(bytes: Int): String {
        if (bytes < 1024) return bytes.toString() + " B"
        val kb = bytes / 1024.0
        return if (kb < 10.0) String.format("%.1f KB", kb) else String.format("%.0f KB", kb)
    }

    private suspend fun presentPlugins(documents: List<PluginDocument>, skipped: List<String> = emptyList()) {
        pluginDocuments = documents
        val installed = repository.plugins.installedIds()
        _subscriptionError.value = if (skipped.isEmpty()) {
            ""
        } else {
            "已跳过 " + skipped.size + " 个源：" + skipped.joinToString("；")
        }
        if (documents.size == 1) {
            presentSourceOffer(documents.single(), installed)
            return
        }
        _sourceImport.value = SourceImportUi.Hidden
        _pluginPreview.value = PluginPreviewUi(PluginPreview.items(documents, installed))
        _pluginProbe.value = emptyMap()
        requestPlace(ShellNavigation.openImport())
    }

    private suspend fun presentSubscription(draft: SubscriptionDraft, notice: String) {
        _sourceImport.value = SourceImportUi.Hidden
        if (draft.sources.isNotEmpty()) subscriptionSources = draft.sources
        subscriptionNotice = notice
        val installed = repository.catalogList()
            .filter { it.sourcePlatform == CmsPlayRoute.PLATFORM }
            .map { it.sourceAccounts.trim() }
            .toSet()
        val items = draft.items.map { it.copy(installed = it.api in installed) }
        _subscription.value = SubscriptionPreviewUi(
            items = items,
            httpSkipped = draft.httpSkipped,
            deduped = draft.deduped,
            rejected = draft.rejected,
            overLimit = draft.overLimit,
            notice = notice,
            selected = emptySet(),
            listedApis = draft.listedApis,
        )
        _subscriptionError.value = ""
        _subscriptionMissing.value = emptyList()
        requestPlace(ShellNavigation.openImport())
        startProbe(items.map { it.api })
    }

    private fun startProbe(apis: List<String>) {
        probeJob?.cancel()
        _subscriptionProbe.value = emptyMap()
        if (apis.isEmpty()) return
        probeJob = viewModelScope.launch {
            runCatching {
                repository.cms.probe(apis) { result ->
                    _subscriptionProbe.update { it + (result.api to result) }
                }
            }
        }
    }

    fun rename(catalogId: String, raw: String) {
        viewModelScope.launch {
            try {
                repository.renameCatalog(catalogId, raw)
            } catch (error: IllegalArgumentException) {
                _toasts.emit(error.message ?: "名称太长")
            }
        }
    }

    fun exportAll(uri: Uri) {
        viewModelScope.launch {
            try {
                val bytes = repository.exportListedZip()
                val stream = getApplication<Application>().contentResolver.openOutputStream(uri)
                    ?: error("写不了这个位置")
                stream.use { it.write(bytes) }
                _toasts.emit("已导出全部目录")
            } catch (error: Exception) {
                _toasts.emit(error.message ?: "导出失败")
            }
        }
    }

    fun refreshOne(catalogId: String) = begin(listOf(catalogId))

    fun refreshAll() {
        val ids = _ui.value.catalogs.map { it.id }
        if (ids.isEmpty()) {
            viewModelScope.launch { _toasts.emit("还没有可更新的目录") }
            return
        }
        begin(ids)
    }

    fun cancelRefresh() {
        refreshAlive = false
        refreshJob?.cancel()
    }

    fun submitLogin(paste: String, remember: Boolean) {
        if (pendingIds.isEmpty() || _ui.value.refreshing) return
        viewModelScope.launch {
            try {
                val choice = XCookiePaste.choose(
                    paste = paste,
                    authToken = "",
                    ct0 = "",
                    saved = null,
                    remember = remember,
                    now = Instant.now(),
                )
                choice.session.validate()
                if (choice.save) cookies.save(choice.session, choice.expiresAtMillis)
                begin(pendingIds)
            } catch (error: XCollectException) {
                _toasts.emit(error.message ?: "登录没有保存")
            }
        }
    }

    fun submitSource(catalogId: String, raw: String) {
        viewModelScope.launch {
            try {
                repository.rememberSource(catalogId, raw)
                begin(listOf(catalogId))
            } catch (error: IllegalArgumentException) {
                _toasts.emit(error.message ?: "用户名不符合 X 账号格式。")
            }
        }
    }

    private fun begin(ids: List<String>) {
        if (ids.isEmpty() || _ui.value.refreshing || refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            val gen = notice.begin()
            publishNotice()
            try {
                val prepared = ids.map { id -> id to repository.inspectSource(id) }
                if (ids.size == 1) {
                    val (id, source) = prepared.first()
                    val title = titleOf(id)
                    when (source.kind) {
                        SourceKind.NeedsConfig -> {
                            notice.result(gen, "")
                            _prompts.emit(LibraryPrompt.Configure(id, title, source.message))
                            return@launch
                        }
                        SourceKind.Unsupported -> {
                            notice.result(gen, "")
                            _prompts.emit(LibraryPrompt.Notice(title, source.message))
                            return@launch
                        }
                        SourceKind.Telegram -> {
                            if (!TelegramCredentialStore(getApplication()).isReady()) {
                                notice.result(gen, "")
                                _prompts.emit(LibraryPrompt.Notice(title, "请先打开「导入」，用「从 Telegram 生成」登录后再更新。没有改这份目录。"))
                                return@launch
                            }
                        }
                        SourceKind.PikPak -> {
                            if (!com.holyvideo.app.pikpak.PikPakCredentialStore(getApplication()).hasSession()) {
                                notice.result(gen, "")
                                _prompts.emit(LibraryPrompt.Notice(title, "请先打开「导入」，用「从PikPak生成」登录后再更新。没有改这份目录。"))
                                return@launch
                            }
                        }
                        SourceKind.MacCms -> {
                            notice.result(gen, "")
                            val message = runCatching { repository.cms.refreshCategories(id) }
                                .getOrElse { error -> error.message ?: "刷新分类失败" }
                            _toasts.emit(message)
                            val counts = runCatching { repository.cms.categoryCounts() }.getOrDefault(emptyMap())
                            _ui.update { it.copy(cmsCategoryCounts = counts) }
                            return@launch
                        }
                        SourceKind.Plugin -> {
                            notice.result(gen, "")
                            val message = runCatching { repository.plugins.update(id) }
                                .getOrElse { error -> error.message ?: "更新失败" }
                            _toasts.emit(message)
                            return@launch
                        }
                        SourceKind.Park -> {
                            notice.result(gen, "")
                            _toasts.emit(source.message.ifBlank { "网站源随应用更新，打开站点即可。" })
                            return@launch
                        }
                        SourceKind.X -> Unit
                    }
                } else if (prepared.none { it.second.kind == SourceKind.X || it.second.kind == SourceKind.Telegram || it.second.kind == SourceKind.PikPak || it.second.kind == SourceKind.MacCms || it.second.kind == SourceKind.Plugin }) {
                    val message = prepared.joinToString("\n") { (id, source) ->
                        "${titleOf(id)}：${source.message}"
                    }
                    notice.result(gen, "")
                    _prompts.emit(LibraryPrompt.Notice("无法更新", message))
                    return@launch
                }
                pendingIds = ids
                val needsX = prepared.any { it.second.kind == SourceKind.X }
                val needsTelegram = prepared.any { it.second.kind == SourceKind.Telegram }
                val needsPikPak = prepared.any { it.second.kind == SourceKind.PikPak }
                if (needsX && savedSession() == null && !needsTelegram && !needsPikPak) {
                    notice.result(gen, "需要 X 登录后才能更新。")
                    _prompts.emit(LibraryPrompt.Login("更新需要 X 登录。贴上 cookie 后继续，cookie 不会写进目录。"))
                    return@launch
                }
                runRefresh(ids, gen)
            } finally {
                notice.idle(gen)
                publishNotice()
            }
        }
    }

    private suspend fun runRefresh(ids: List<String>, gen: Int) {
        val session = savedSession()
        refreshAlive = true
        var progress = BatchProgress()
        val notes = mutableListOf<String>()
        try {
            ids.forEachIndexed { index, id ->
                if (!refreshAlive) {
                    progress = CatalogRefresh.note(progress, RefreshKind.Cancelled)
                    return@forEachIndexed
                }
                val title = titleOf(id)
                val source = repository.inspectSource(id)
                notice.progress(gen, "${index + 1}/${ids.size} $title")
                publishNotice()
                if (source.kind == SourceKind.MacCms) {
                    progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                    notes += "$title：订阅源请在卡内刷新分类，或重新导入清单"
                    return@forEachIndexed
                }
                if (source.kind == SourceKind.Plugin) {
                    progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                    notes += "$title：插件请在卡片上检查更新"
                    return@forEachIndexed
                }
                if (source.kind == SourceKind.Park) {
                    progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                    notes += "$title：网站源随应用更新，打开站点即可。"
                    return@forEachIndexed
                }
                if (source.kind == SourceKind.PikPak) {
                    if (!com.holyvideo.app.pikpak.PikPakCredentialStore(getApplication()).hasSession()) {
                        progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                        notes += "$title：还没有网盘登录，没有改。"
                        return@forEachIndexed
                    }
                    val result = repository.refreshPikPak(
                        id = id,
                        fetch = { folderId, line, cont ->
                            com.holyvideo.app.pikpak.PikPakHub.get(getApplication()).collect(
                                folderId = folderId,
                                title = title,
                                onProgress = line,
                                shouldContinue = cont,
                            )
                        },
                        shouldContinue = { refreshAlive },
                        onProgress = { line ->
                            notice.progress(gen, "${index + 1}/${ids.size} $title · $line")
                            publishNotice()
                        },
                    )
                    progress = CatalogRefresh.note(progress, result.kind)
                    notes += "$title：${result.message}"
                    if (result.kind == RefreshKind.Cancelled) {
                        refreshAlive = false
                        return
                    }
                    if (refreshAlive && index < ids.lastIndex) kotlinx.coroutines.delay(CatalogRefresh.BETWEEN_CATALOGS_MS)
                    return@forEachIndexed
                }
                if (source.kind == SourceKind.Telegram) {
                    if (!TelegramCredentialStore(getApplication()).isReady()) {
                        progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                        notes += "$title：还没有 Telegram 登录，没有改。"
                        return@forEachIndexed
                    }
                    val result = repository.refreshTelegram(
                        id = id,
                        fetch = { target, line, cont ->
                            TelegramClient.get(getApplication()).collect(target, allowJoin = false, onProgress = line, shouldContinue = cont)
                        },
                        shouldContinue = { refreshAlive },
                        onProgress = { line ->
                            notice.progress(gen, "${index + 1}/${ids.size} $title · $line")
                            publishNotice()
                        },
                    )
                    progress = CatalogRefresh.note(progress, result.kind)
                    notes += "$title：${result.message}"
                    if (result.kind == RefreshKind.Cancelled) {
                        refreshAlive = false
                        return
                    }
                    if (refreshAlive && index < ids.lastIndex) kotlinx.coroutines.delay(CatalogRefresh.BETWEEN_CATALOGS_MS)
                    return@forEachIndexed
                }
                if (source.kind != SourceKind.X) {
                    progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                    notes += "$title：${source.message}"
                    return@forEachIndexed
                }
                if (session == null) {
                    progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                    notes += "$title：需要 X 登录，没有改。"
                    return@forEachIndexed
                }
                val result = repository.refreshCatalog(
                    id = id,
                    session = session,
                    transport = transport,
                    shouldContinue = { refreshAlive },
                    onProgress = { line ->
                        notice.progress(gen, "${index + 1}/${ids.size} $title · $line")
                        publishNotice()
                    },
                    sleeper = { millis -> kotlinx.coroutines.delay(millis) },
                )
                progress = CatalogRefresh.note(progress, result.kind)
                notes += "$title：${result.message}"
                when (result.kind) {
                    RefreshKind.Auth -> {
                        refreshAlive = false
                        try {
                            cookies.forget()
                        } catch (_: XCollectException) {
                            // The login prompt asks for a new cookie.
                        }
                        pendingIds = ids.drop(index)
                        _prompts.emit(LibraryPrompt.Login(result.message))
                        return
                    }
                    RefreshKind.Cancelled -> {
                        refreshAlive = false
                        return
                    }
                    else -> Unit
                }
                if (refreshAlive && index < ids.lastIndex) {
                    kotlinx.coroutines.delay(CatalogRefresh.BETWEEN_CATALOGS_MS)
                }
            }
        } catch (error: CancellationException) {
            progress = CatalogRefresh.note(progress, RefreshKind.Cancelled)
            throw error
        } finally {
            refreshAlive = false
            val tail = if (progress.stop == BatchProgress.Stop.Cancel) "已取消，没写完的目录保持原样。" else ""
            val status = listOf(progress.summary(), tail, notes.takeLast(4).joinToString("\n"))
                .filter { it.isNotBlank() }
                .joinToString("\n")
            notice.finish(gen, status)
        }
    }

    private fun savedSession(): XSession? = try {
        cookies.load()
    } catch (_: XCollectException) {
        null
    }

    private fun titleOf(id: String): String =
        _ui.value.catalogs.firstOrNull { it.id == id }?.displayTitle() ?: "目录"


    fun openPluginManage(catalogId: String) {
        viewModelScope.launch {
            val catalog = _ui.value.catalogs.firstOrNull { it.id == catalogId } ?: return@launch
            if (catalog.sourcePlatform != com.holyvideo.app.plugin.PluginRepository.PLATFORM) return@launch
            val summary = repository.plugins.cookieSummary(catalogId)
            val auth = runCatching { repository.plugins.authStatus(catalogId) }.getOrElse {
                com.holyvideo.app.plugin.PluginAuthStatus(false, false, emptyList(), "登录")
            }
            _prompts.emit(
                LibraryPrompt.PluginManage(
                    catalogId = catalogId,
                    title = catalog.displayTitle(),
                    cookieSummary = summary,
                    accountEnabled = auth.accountEnabled,
                    loggedIn = auth.loggedIn,
                    loginFields = auth.loginFields,
                    submitLabel = auth.submitLabel,
                ),
            )
        }
    }

    fun submitPluginCookie(catalogId: String, paste: String) {
        viewModelScope.launch {
            try {
                val message = repository.plugins.importCookies(catalogId, paste)
                _toasts.tryEmit(message)
            } catch (error: Exception) {
                _toasts.tryEmit(error.message ?: "Cookie 保存失败")
            }
        }
    }

    fun clearPluginCookies(catalogId: String) {
        viewModelScope.launch {
            try {
                _toasts.tryEmit(repository.plugins.clearCookies(catalogId))
            } catch (error: Exception) {
                _toasts.tryEmit(error.message ?: "清除 Cookie 失败")
            }
        }
    }

    fun loginPlugin(catalogId: String, fields: Map<String, String>) {
        viewModelScope.launch {
            try {
                _toasts.tryEmit(repository.plugins.login(catalogId, fields))
            } catch (error: Exception) {
                _toasts.tryEmit(error.message ?: "登录失败")
            }
        }
    }

    fun logoutPlugin(catalogId: String) {
        viewModelScope.launch {
            try {
                _toasts.tryEmit(repository.plugins.logout(catalogId))
            } catch (error: Exception) {
                _toasts.tryEmit(error.message ?: "退出失败")
            }
        }
    }

    fun delete(catalogId: String) {
        viewModelScope.launch {
            repository.deleteCatalog(catalogId)
            _toasts.emit("已从 HolyVideo 移除")
        }
    }

    fun beginCatalogDrag(id: String): Boolean {
        if (_ui.value.importing || _ui.value.refreshing) return false
        val ids = _ui.value.catalogs.map { it.id }
        if (id !in ids || ids.size < 2) return false
        catalogDrag = CatalogDrag(id, ids)
        _ui.update { it.copy(draggingId = id) }
        return true
    }

    fun commitCatalogDrag(ids: List<String>) {
        val drag = catalogDrag ?: return
        val known = _ui.value.catalogs.map { it.id }.toSet()
        val target = ids.distinct().filter { it in known }
        if (target == drag.before) {
            cancelCatalogDrag()
            return
        }
        catalogDrag = drag.copy(holding = true)
        viewModelScope.launch {
            try {
                repository.reorderCatalogs(target)
                val fresh = repository.catalogs.first()
                if (catalogDrag?.holding != true) return@launch
                catalogDrag = null
                _ui.update { it.copy(catalogs = fresh, draggingId = null, loading = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                catalogDrag = null
                val fresh = runCatching { repository.catalogs.first() }.getOrNull()
                _ui.update { it.copy(catalogs = fresh ?: it.catalogs, draggingId = null) }
                _toasts.emit("没有保存新的顺序")
            }
        }
    }

    fun cancelCatalogDrag() {
        if (catalogDrag == null && _ui.value.draggingId == null) return
        catalogDrag = null
        viewModelScope.launch {
            val fresh = runCatching { repository.catalogs.first() }.getOrNull() ?: return@launch
            if (catalogDrag != null) return@launch
            _ui.update { it.copy(catalogs = fresh, draggingId = null, loading = false) }
        }
    }

    private fun projectCatalogDrag(incoming: List<CatalogEntity>): List<CatalogEntity> {
        val drag = catalogDrag ?: return incoming
        if (drag.holding) return _ui.value.catalogs
        if (incoming.none { it.id == drag.id }) {
            catalogDrag = null
            return incoming
        }
        val byId = incoming.associateBy { it.id }
        val before = drag.before.filter { it in byId }
        val known = before.toSet()
        val extras = incoming.map { it.id }.filter { it !in known }
        catalogDrag = drag.copy(before = extras + before)
        return (extras + before).mapNotNull { byId[it] }
    }
}

private data class CatalogDrag(
    val id: String,
    val before: List<String>,
    val holding: Boolean = false,
)
