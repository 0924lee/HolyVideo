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
    val catalogs: List<CatalogEntity> = emptyList(),
)

sealed class LibraryPrompt {
    data class Login(val message: String) : LibraryPrompt()
    data class Configure(val id: String, val title: String, val message: String) : LibraryPrompt()
    data class Notice(val title: String, val message: String) : LibraryPrompt()
    data class YoutubeVerify(val id: String, val url: String, val message: String) : LibraryPrompt()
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
    private val youtubeVerified = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            repository.awaitReady()
            repository.catalogs.collect { catalogs ->
                _ui.update { it.copy(loading = false, catalogs = catalogs) }
            }
        }
    }

    fun import(uris: List<Uri>, playJson: Boolean) {
        if (uris.isEmpty() || _ui.value.importing) return
        viewModelScope.launch {
            _ui.update { it.copy(importing = true) }
            try {
                val files = uris.map { repository.readUri(it) }
                val summary = repository.import(files)
                _toasts.emit(summary.message())
                if (playJson) {
                    val target = summary.catalogIds.lastOrNull()
                    if (target != null) {
                        settings.setCatalog(target)
                        _playCatalog.emit(target)
                    }
                }
            } catch (error: Exception) {
                _toasts.emit("导入失败：${error.message ?: "未知错误"}")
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

    fun refreshOne(catalogId: String) {
        youtubeVerified.remove(catalogId)
        begin(listOf(catalogId))
    }

    fun retryAfterYoutubeVerification(catalogId: String) {
        youtubeVerified.add(catalogId)
        begin(listOf(catalogId))
    }

    fun refreshAll() {
        youtubeVerified.clear()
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
            _ui.update { it.copy(refreshing = true, refreshStatus = "正在确认来源") }
            try {
                val prepared = ids.map { id -> id to repository.inspectSource(id) }
                if (ids.size == 1) {
                    val (id, source) = prepared.first()
                    val title = titleOf(id)
                    when (source.kind) {
                        SourceKind.NeedsConfig -> {
                            _ui.update { it.copy(refreshStatus = "") }
                            _prompts.emit(LibraryPrompt.Configure(id, title, source.message))
                            return@launch
                        }
                        SourceKind.Unsupported -> {
                            _ui.update { it.copy(refreshStatus = "") }
                            _prompts.emit(LibraryPrompt.Notice(title, source.message))
                            return@launch
                        }
                        SourceKind.Youtube -> {
                            if (source.handles.none { it.startsWith("http") }) {
                                _ui.update { it.copy(refreshStatus = "") }
                                _prompts.emit(LibraryPrompt.Notice(title, source.message))
                            } else {
                                runYoutube(listOf(id))
                            }
                            return@launch
                        }
                        SourceKind.X -> Unit
                    }
                } else if (prepared.none { it.second.kind == SourceKind.X || it.second.kind == SourceKind.Youtube }) {
                    val message = prepared.joinToString("\n") { (id, source) ->
                        "${titleOf(id)}：${source.message}"
                    }
                    _ui.update { it.copy(refreshStatus = "") }
                    _prompts.emit(LibraryPrompt.Notice("无法更新", message))
                    return@launch
                }
                pendingIds = ids
                val youtubeIds = prepared.filter { it.second.kind == SourceKind.Youtube && it.second.handles.any { handle -> handle.startsWith("http") } }
                    .map { it.first }
                if (youtubeIds.isNotEmpty()) runYoutube(youtubeIds)
                val xIds = prepared.filter { it.second.kind == SourceKind.X }.map { it.first }
                if (xIds.isEmpty()) return@launch
                pendingIds = xIds
                if (savedSession() == null) {
                    _ui.update { it.copy(refreshStatus = "需要 X 登录后才能更新。") }
                    _prompts.emit(LibraryPrompt.Login("更新需要 X 登录。贴上 cookie 后继续，cookie 不会写进目录。"))
                    return@launch
                }
                runRefresh(xIds)
            } finally {
                _ui.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun runYoutube(ids: List<String>) {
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
                _ui.update { it.copy(refreshStatus = "${index + 1}/${ids.size} $title") }
                val result = repository.refreshYoutube(
                    id = id,
                    shouldContinue = { refreshAlive },
                    onProgress = { line ->
                        _ui.update { it.copy(refreshStatus = "${index + 1}/${ids.size} $title · $line") }
                    },
                )
                progress = CatalogRefresh.note(progress, result.kind)
                val shown = if (result.needsVerification && id in youtubeVerified) {
                    com.holyvideo.app.youtube.YoutubeChallenge.STILL_BLOCKED
                } else {
                    result.message
                }
                notes += "$title：$shown"
                if (result.needsVerification && id !in youtubeVerified) {
                    _prompts.emit(LibraryPrompt.YoutubeVerify(id, result.verifyUrl, shown))
                    return
                }
                if (result.kind == RefreshKind.Cancelled) {
                    refreshAlive = false
                    return
                }
                if (refreshAlive && index < ids.lastIndex) {
                    kotlinx.coroutines.delay(CatalogRefresh.BETWEEN_CATALOGS_MS)
                }
            }
        } catch (error: CancellationException) {
            progress = CatalogRefresh.note(progress, RefreshKind.Cancelled)
            throw error
        } finally {
            val tail = if (progress.stop == BatchProgress.Stop.Cancel) "已取消，没写完的目录保持原样。" else ""
            val status = listOf(progress.summary(), tail, notes.takeLast(4).joinToString("\n"))
                .filter { it.isNotBlank() }
                .joinToString("\n")
            _ui.update { it.copy(refreshStatus = status) }
        }
    }

    private suspend fun runRefresh(ids: List<String>) {
        val session = savedSession() ?: return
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
                _ui.update { it.copy(refreshStatus = "${index + 1}/${ids.size} $title") }
                if (source.kind == SourceKind.Youtube) {
                    progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                    return@forEachIndexed
                }
                if (source.kind != SourceKind.X) {
                    progress = CatalogRefresh.note(progress, RefreshKind.Skipped)
                    notes += "$title：${source.message}"
                    return@forEachIndexed
                }
                val result = repository.refreshCatalog(
                    id = id,
                    session = session,
                    transport = transport,
                    shouldContinue = { refreshAlive },
                    onProgress = { line ->
                        _ui.update { it.copy(refreshStatus = "${index + 1}/${ids.size} $title · $line") }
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
            _ui.update { it.copy(refreshStatus = status) }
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
