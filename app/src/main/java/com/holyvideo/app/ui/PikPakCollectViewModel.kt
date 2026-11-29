package com.holyvideo.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.data.ImportFile
import com.holyvideo.app.pikpak.PikPakBusyException
import com.holyvideo.app.pikpak.PikPakErrors
import com.holyvideo.app.pikpak.PikPakFolder
import com.holyvideo.app.pikpak.PikPakHub
import com.holyvideo.app.pikpak.PikPakImportRun
import com.holyvideo.app.pikpak.PikPakWalkStop
import com.holyvideo.app.player.PlaybackDebug
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PikPakCollectUi(
    val busy: Boolean = false,
    val loggedIn: Boolean = false,
    val account: String = "",
    val path: List<PikPakFolder> = emptyList(),
    val folders: List<PikPakFolder> = emptyList(),
    val status: String = "",
    val failed: Boolean = false,
    val importing: Boolean = false,
    val canPlay: Boolean = false,
)

class PikPakCollectViewModel(app: Application) : AndroidViewModel(app) {
    private val graph get() = getApplication<HolyVideoApp>()
    private val hub = PikPakHub.get(app)
    private val _ui = MutableStateFlow(PikPakCollectUi())
    val ui: StateFlow<PikPakCollectUi> = _ui.asStateFlow()
    private var browseJob: Job? = null
    private var importJob: Job? = null
    private val imports = PikPakImportRun()
    private var catalogId: String? = null

    init {
        browseJob = viewModelScope.launch {
            _ui.update { it.copy(busy = true, status = "正在恢复登录") }
            val restored = runCatching { hub.restore() }.getOrNull()
            if (restored.isNullOrBlank()) {
                _ui.update { it.copy(busy = false, loggedIn = false, status = "") }
            } else {
                _ui.update { it.copy(busy = false, loggedIn = true, account = restored, status = "已登录。") }
                openParent("", cancelCurrent = false)
            }
        }
    }

    fun catalogId(): String? = catalogId

    fun login(account: String, password: String, remember: Boolean) {
        if (browseJob?.isActive == true || hub.loginInFlight()) {
            _ui.update { it.copy(status = "正在登录", failed = false) }
            return
        }
        browseJob = viewModelScope.launch {
            _ui.update { it.copy(busy = true, failed = false, status = "正在登录", canPlay = false) }
            try {
                val sub = hub.login(account, password, remember)
                _ui.update {
                    it.copy(busy = false, loggedIn = true, account = account.trim(), status = "已登录。", failed = false)
                }
                if (sub.isBlank()) return@launch
                openParent("", cancelCurrent = false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: PikPakBusyException) {
                _ui.update { it.copy(busy = true, status = "正在登录", failed = false) }
            } catch (error: Exception) {
                _ui.update { it.copy(busy = false, failed = true, loggedIn = false, status = PikPakErrors.userMessage(error)) }
            }
        }
    }

    fun logout() {
        if (imports.running() || browseJob?.isActive == true) return
        browseJob = viewModelScope.launch {
            hub.logout()
            catalogId = null
            _ui.value = PikPakCollectUi(status = "已退出。这台手机上的登录状态已删除。")
        }
    }

    fun forget() {
        if (imports.running() || browseJob?.isActive == true) return
        browseJob = viewModelScope.launch {
            hub.forget()
            catalogId = null
            _ui.value = PikPakCollectUi(status = "已清除这台手机上保存的登录。目录里的文件编号不受影响。")
        }
    }

    fun open(folder: PikPakFolder) {
        if (_ui.value.importing) return
        openParent(folder.id, _ui.value.path + folder)
    }

    fun up() {
        if (_ui.value.importing) return
        val path = _ui.value.path.dropLast(1)
        openParent(path.lastOrNull()?.id.orEmpty(), path)
    }

    fun retry() {
        if (_ui.value.importing) return
        openParent(_ui.value.path.lastOrNull()?.id.orEmpty(), _ui.value.path)
    }

    fun importHere() {
        if (_ui.value.busy && !imports.running()) return
        val token = imports.tryStart()
        if (token == null) {
            _ui.update { it.copy(status = "正在导入", failed = false) }
            return
        }
        val state = _ui.value
        if (!state.loggedIn) {
            imports.finish(token)
            return
        }
        val folderId = state.path.lastOrNull()?.id.orEmpty()
        val title = pikpakImportTitle(state.path)
        val browse = state.path.joinToString("/") { it.name }.ifBlank { "网盘根目录" }
        importJob = viewModelScope.launch {
            _ui.update { it.copy(importing = true, busy = true, failed = false, canPlay = false, status = "正在列出") }
            try {
                val outcome = hub.collect(
                    folderId = folderId,
                    title = title,
                    folderPath = browse,
                    onProgress = { line -> _ui.update { current -> current.copy(status = line) } },
                    shouldContinue = { imports.allow(token) },
                )
                if (!imports.allow(token) || outcome.stop == PikPakWalkStop.Cancelled) {
                    PlaybackDebug.note("pp-scan", "step" to "cancel", "reason" to "flag")
                    _ui.update { it.copy(importing = false, busy = false, failed = false, canPlay = false, status = outcome.message) }
                    return@launch
                }
                if (outcome.stop != null || outcome.kept == 0 || outcome.json.isBlank()) {
                    _ui.update {
                        it.copy(
                            importing = false,
                            busy = false,
                            failed = outcome.stop != null,
                            canPlay = false,
                            status = outcome.message,
                        )
                    }
                    return@launch
                }
                val summary = graph.repository.import(
                    listOf(ImportFile("$title.json", outcome.json.toByteArray(Charsets.UTF_8))),
                )
                catalogId = summary.catalogIds.firstOrNull()
                _ui.update {
                    it.copy(
                        importing = false,
                        busy = false,
                        failed = false,
                        canPlay = catalogId != null,
                        status = "已写入 ${outcome.kept} 个视频。",
                    )
                }
            } catch (error: CancellationException) {
                PlaybackDebug.note("pp-scan", "step" to "cancel", "reason" to "scope")
                _ui.update {
                    it.copy(
                        importing = false,
                        busy = false,
                        failed = false,
                        canPlay = false,
                        status = "「$browse」已取消，这次没有写入目录。",
                    )
                }
            } catch (error: Exception) {
                _ui.update {
                    it.copy(importing = false, busy = false, failed = true, canPlay = false, status = PikPakErrors.userMessage(error))
                }
            } finally {
                imports.finish(token)
            }
        }
    }

    fun cancel() {
        if (!imports.running()) return
        imports.cancel()
        importJob?.cancel()
        PlaybackDebug.note("pp-scan", "step" to "cancel", "reason" to "button")
        val title = _ui.value.path.joinToString("/") { it.name }.ifBlank { "这个文件夹" }
        _ui.update {
            it.copy(
                importing = false,
                busy = false,
                failed = false,
                canPlay = false,
                status = "「$title」已取消，这次没有写入目录。",
            )
        }
    }

    private fun openParent(
        parentId: String,
        path: List<PikPakFolder> = _ui.value.path,
        cancelCurrent: Boolean = true,
    ) {
        if (_ui.value.importing) return
        if (cancelCurrent) browseJob?.cancel()
        browseJob = viewModelScope.launch {
            _ui.update { it.copy(busy = true, failed = false, path = path, folders = emptyList(), status = "正在读取文件夹") }
            try {
                val folders = hub.listFolders(parentId) { shown, more ->
                    if (!more) return@listFolders
                    _ui.update { current ->
                        if (current.importing || current.path != path) current else current.copy(
                            folders = shown,
                            status = pikpakFolderProgress(shown.size),
                        )
                    }
                }
                val empty = ""
                _ui.update { current ->
                    if (current.importing) current.copy(folders = folders, path = path) else current.copy(
                        busy = false,
                        folders = folders,
                        path = path,
                        status = empty,
                        failed = false,
                        loggedIn = true,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _ui.update { current ->
                    if (current.importing) current else current.copy(
                        busy = false,
                        failed = true,
                        folders = emptyList(),
                        status = PikPakErrors.userMessage(error),
                    )
                }
            }
        }
    }
}

internal fun pikpakImportWrites(stop: PikPakWalkStop?, videos: Int): Boolean =
    stop == null && videos > 0

/** Resource name for a new PikPak import: the folder the user is in, not the browse path. */
internal fun pikpakImportTitle(path: List<PikPakFolder>): String {
    if (path.isEmpty()) return "网盘根目录"
    return path.last().name.trim().ifBlank { "未命名文件夹" }
}

internal fun pikpakFolderProgress(listed: Int): String = "正在读取文件夹：已列出 $listed 个"
