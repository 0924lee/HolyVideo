package com.holyvideo.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shuyu.gsyvideoplayer.video.base.GSYVideoView
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.data.ClipEntity
import com.holyvideo.app.data.PlaybackSelection
import com.holyvideo.app.data.SettingsStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedUi(
    val loading: Boolean = true,
    val title: String = "",
    val accountLabel: String = "全部账号",
    val catalogId: String = "",
    val account: String = "",
    val accounts: List<String> = emptyList(),
    val clips: List<ClipEntity> = emptyList(),
    val anchorIndex: Int = 0,
    val selectionKey: String = "",
    val muted: Boolean = false,
    val qualityTier: QualityTier = QualityTier.HIGHEST,
    val emptyHint: String = "",
)

class FeedViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app as HolyVideoApp
    private val repository = graph.repository
    private val settings = graph.settings
    private val _ui = MutableStateFlow(FeedUi())
    val ui: StateFlow<FeedUi> = _ui.asStateFlow()
    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()
    private var lastKey = ""

    init {
        viewModelScope.launch {
            settings.selection
                .map { it.catalogId to it.account }
                .distinctUntilChanged()
                .collect { (catalogId, account) -> reload(catalogId, account) }
        }
        viewModelScope.launch {
            settings.selection
                .map { it.muted }
                .distinctUntilChanged()
                .collect { muted -> _ui.update { it.copy(muted = muted) } }
        }
        viewModelScope.launch {
            settings.qualityTier.collect { raw ->
                val tier = QualityTier.decode(raw)
                _ui.update { current ->
                    if (current.qualityTier == tier) current else current.copy(qualityTier = tier)
                }
            }
        }
    }

    fun setQualityTier(tier: QualityTier) {
        _ui.update { current ->
            if (current.qualityTier == tier) current else current.copy(qualityTier = tier)
        }
        viewModelScope.launch { settings.setQualityTier(tier.encode()) }
    }

    fun setCatalog(id: String) {
        viewModelScope.launch { settings.setCatalog(id) }
    }

    fun setAccount(account: String) {
        viewModelScope.launch { settings.setAccount(account) }
    }

    fun toggleMute() {
        val next = !_ui.value.muted
        _ui.update { it.copy(muted = next) }
        viewModelScope.launch { settings.setMuted(next) }
    }

    fun refresh() {
        viewModelScope.launch {
            val current = settings.current()
            reload(current.catalogId, current.account)
        }
    }

    fun saveIndex(index: Int) {
        val snapshot = _ui.value
        if (snapshot.selectionKey.isBlank() || snapshot.clips.isEmpty()) return
        viewModelScope.launch { settings.setIndex(snapshot.selectionKey, index) }
    }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            try {
                val files = uris.map { repository.readUri(it) }
                val summary = repository.import(files)
                summary.catalogIds.lastOrNull()?.let { settings.setCatalog(it) }
                _toasts.emit(summary.message())
            } catch (error: Exception) {
                _toasts.emit("导入失败：${error.message ?: "未知错误"}")
            }
        }
    }

    suspend fun catalogChoices(): List<Pair<String, String>> {
        val rows = repository.catalogList().map { it.id to catalogLine(it.name, it.clipCount, it.playableCount) }
        return listOf(SettingsStore.ALL to "全部") + rows
    }

    private suspend fun reload(catalogId: String, account: String) {
        if (_ui.value.clips.isEmpty()) {
            _ui.update { it.copy(loading = true) }
        }
        val clips = repository.clips(catalogId, account)
        val key = "$catalogId|$account"
        val anchor = if (key != lastKey) {
            lastKey = key
            settings.index(key).coerceIn(0, (clips.size - 1).coerceAtLeast(0))
        } else {
            _ui.value.anchorIndex.coerceIn(0, (clips.size - 1).coerceAtLeast(0))
        }
        val hint = when {
            clips.isNotEmpty() -> ""
            account.isNotBlank() -> "这个账号在当前目录里没有视频"
            else -> "目录是空的。可以导入 JSON、Markdown 或 CSV。"
        }
        _ui.update {
            it.copy(
                loading = false,
                title = repository.describe(catalogId),
                accountLabel = account.ifBlank { "全部账号" },
                catalogId = catalogId,
                account = account,
                accounts = repository.accounts(catalogId),
                clips = clips,
                anchorIndex = anchor,
                selectionKey = key,
                emptyHint = hint,
            )
        }
    }

    companion object {
        fun catalogLine(name: String, count: Int, playable: Int): String {
            val missing = (count - playable).coerceAtLeast(0)
            return if (missing == 0) "$name · $count 条" else "$name · $count 条 · $missing 条暂无直链"
        }

        val playingStates = setOf(
            GSYVideoView.CURRENT_STATE_PLAYING,
            GSYVideoView.CURRENT_STATE_PAUSE,
            GSYVideoView.CURRENT_STATE_PREPAREING,
            GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START,
        )
    }
}
