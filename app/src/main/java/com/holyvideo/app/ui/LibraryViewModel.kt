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
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.SettingsStore
import com.holyvideo.app.telegram.TelegramClient
import com.holyvideo.app.telegram.TelegramCredentialStore
import com.holyvideo.app.xcollect.AndroidXTransport
import com.holyvideo.app.xcollect.XCollectException
import com.holyvideo.app.xcollect.XCookiePaste
import com.holyvideo.app.xcollect.XCookieStore
import com.holyvideo.app.xcollect.XSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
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
)

sealed class LibraryPrompt {
    data class Login(val message: String) : LibraryPrompt()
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
    val ui: StateFlow<LibraryUi> = _ui.asStateFlow()
    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()
    private val _playCatalog = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val playCatalog: SharedFlow<String> = _playCatalog.asSharedFlow()
    private val _prompts = MutableSharedFlow<LibraryPrompt>(extraBufferCapacity = 1)
    val prompts: SharedFlow<LibraryPrompt> = _prompts.asSharedFlow()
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
            repository.awaitReady()
            repository.catalogs.collect { catalogs ->
                _ui.update { it.copy(loading = false, catalogs = catalogs) }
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

    fun play(catalogId: String) {
        viewModelScope.launch {
            settings.setCatalog(catalogId)
            _playCatalog.emit(catalogId)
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
                        SourceKind.X -> Unit
                    }
                } else if (prepared.none { it.second.kind == SourceKind.X || it.second.kind == SourceKind.Telegram || it.second.kind == SourceKind.PikPak }) {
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

    fun delete(catalogId: String) {
        viewModelScope.launch {
            repository.deleteCatalog(catalogId)
            _toasts.emit("已从 HolyVideo 移除")
        }
    }
}
