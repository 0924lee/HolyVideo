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
import com.holyvideo.app.pikpak.PikPakWalkStop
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
    private var job: Job? = null
    private var catalogId: String? = null

    init {
        job = viewModelScope.launch {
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
        if (job?.isActive == true || hub.loginInFlight()) {
            _ui.update { it.copy(status = "正在登录", failed = false) }
            return
        }
        job = viewModelScope.launch {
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
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            hub.logout()
            catalogId = null
            _ui.value = PikPakCollectUi(status = "已退出。这台手机上的登录状态已删除。")
        }
    }

    fun forget() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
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

    fun importHere() {
        if (job?.isActive == true) {
            _ui.update { it.copy(status = "正在导入", failed = false) }
            return
        }
        val state = _ui.value
        if (!state.loggedIn) return
        val folderId = state.path.lastOrNull()?.id.orEmpty()
        val title = state.path.joinToString("/") { it.name }.ifBlank { "网盘根目录" }
        job = viewModelScope.launch {
            _ui.update { it.copy(importing = true, busy = true, failed = false, canPlay = false, status = "正在列出") }
            try {
                val outcome = hub.collect(
                    folderId = folderId,
                    title = title,
                    onProgress = { line -> _ui.update { current -> current.copy(status = line) } },
                    shouldContinue = { job?.isActive == true },
                )
                if (outcome.message.contains("已取消")) {
                    _ui.update { it.copy(importing = false, busy = false, status = outcome.message, failed = false) }
                    return@launch
                }
                if (outcome.kept == 0) {
                    _ui.update { it.copy(importing = false, busy = false, failed = true, status = outcome.message) }
                    return@launch
                }
                val summary = graph.repository.import(
                    listOf(ImportFile("$title.json", outcome.json.toByteArray(Charsets.UTF_8))),
                )
                catalogId = summary.catalogIds.firstOrNull()
                val extra = if (!outcome.complete) "\n${outcome.message}" else ""
                _ui.update {
                    it.copy(
                        importing = false,
                        busy = false,
                        failed = false,
                        canPlay = catalogId != null,
                        status = "已写入 ${outcome.kept} 个视频。$extra".trim(),
                    )
                }
            } catch (error: CancellationException) {
                _ui.update { it.copy(importing = false, busy = false, status = "已取消，这次没有写入目录。", failed = false) }
            } catch (error: Exception) {
                _ui.update {
                    it.copy(importing = false, busy = false, failed = true, status = PikPakErrors.userMessage(error))
                }
            }
        }
    }

    fun cancel() {
        val running = job
        if (running == null || !running.isActive) return
        running.cancel()
        _ui.update { it.copy(importing = false, busy = false, status = "已取消，这次没有写入目录。", failed = false) }
    }

    private fun openParent(
        parentId: String,
        path: List<PikPakFolder> = _ui.value.path,
        cancelCurrent: Boolean = true,
    ) {
        if (cancelCurrent) job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(busy = true, failed = false, path = path, status = "正在读取文件夹") }
            try {
                val folders = hub.listFolders(parentId)
                val empty = if (folders.isEmpty()) "这个位置没有子文件夹。仍可以用它导入里面的视频。" else ""
                _ui.update {
                    it.copy(busy = false, folders = folders, path = path, status = empty, failed = false, loggedIn = true)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _ui.update { it.copy(busy = false, failed = true, folders = emptyList(), status = PikPakErrors.userMessage(error)) }
            }
        }
    }
}

internal fun pikpakImportWrites(stop: PikPakWalkStop?): Boolean = stop != PikPakWalkStop.Cancelled
