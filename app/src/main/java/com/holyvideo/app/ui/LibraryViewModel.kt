package com.holyvideo.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.data.CatalogEntity
import com.holyvideo.app.data.SettingsStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUi(
    val loading: Boolean = true,
    val importing: Boolean = false,
    val catalogs: List<CatalogEntity> = emptyList(),
)

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app as HolyVideoApp
    private val repository = graph.repository
    private val settings = graph.settings
    private val _ui = MutableStateFlow(LibraryUi())
    val ui: StateFlow<LibraryUi> = _ui.asStateFlow()
    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()
    private val _playCatalog = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val playCatalog: SharedFlow<String> = _playCatalog.asSharedFlow()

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

    fun delete(catalogId: String) {
        viewModelScope.launch {
            repository.deleteCatalog(catalogId)
            _toasts.emit("已从 HolyVideo 移除")
        }
    }
}
