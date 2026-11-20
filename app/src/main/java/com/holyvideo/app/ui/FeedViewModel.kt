package com.holyvideo.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shuyu.gsyvideoplayer.video.base.GSYVideoView
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.catalog.PlayerSettings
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
import kotlinx.coroutines.withTimeoutOrNull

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
    val player: PlayerSettings = PlayerSettings(),
    val playerReady: Boolean = false,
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
    private var resumeMap: Map<String, Long> = emptyMap()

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
            val player = try {
                withTimeoutOrNull(2_000) { settings.readPlayer() } ?: PlayerSettings()
            } catch (_: Exception) {
                PlayerSettings()
            }
            resumeMap = try {
                withTimeoutOrNull(2_000) { settings.readResumeMap() } ?: emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
            _ui.update { it.copy(player = player, playerReady = true) }
            settings.qualityTier.collect { raw ->
                if (!_ui.value.player.rememberQuality) return@collect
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
        viewModelScope.launch {
            if (_ui.value.player.rememberQuality) settings.setQualityTier(tier.encode())
        }
    }

    fun updatePlayer(transform: (PlayerSettings) -> PlayerSettings) {
        val next = transform(_ui.value.player).normalized()
        _ui.update { it.copy(player = next) }
        viewModelScope.launch {
            settings.writePlayer(next)
            if (next.rememberQuality) settings.setQualityTier(_ui.value.qualityTier.encode())
        }
    }

    fun setMuted(muted: Boolean) {
        if (_ui.value.muted == muted) return
        _ui.update { it.copy(muted = muted) }
        viewModelScope.launch { settings.setMuted(muted) }
    }

    fun resumeMs(clip: ClipEntity): Long {
        val saved = resumeMap[PlayerSettings.memoryKey(clip.catalogId, clip.itemKey)] ?: return 0L
        return PlayerSettings.resumeSeek(saved, clip.durationMs, _ui.value.player.resumePosition)
    }

    fun notePosition(catalogId: String, itemKey: String, positionMs: Long) {
        if (!_ui.value.player.resumePosition) return
        val key = PlayerSettings.memoryKey(catalogId, itemKey)
        val next = PlayerSettings.rememberPosition(resumeMap, key, positionMs)
        if (next == resumeMap) return
        resumeMap = next
        viewModelScope.launch { settings.writeResumeMap(next) }
    }

    fun setCatalog(id: String) {
        viewModelScope.launch { settings.setCatalog(id) }
    }

    fun setAccount(account: String) {
        viewModelScope.launch { settings.setAccount(account) }
    }

    fun toggleMute() {
        setMuted(!_ui.value.muted)
    }

    fun refresh() {
        viewModelScope.launch {
            val current = settings.current()
            reload(current.catalogId, current.account)
        }
    }

    fun noteLadder(itemKey: String, variantsJson: String, width: Int, height: Int) {
        _ui.update { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.itemKey != itemKey) clip else clip.copy(
                        variantsJson = variantsJson,
                        width = width.takeIf { it > 0 } ?: clip.width,
                        height = height.takeIf { it > 0 } ?: clip.height,
                    )
                },
            )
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
        val rows = repository.catalogList().map { it.id to catalogLine(it.displayTitle(), it.clipCount, it.playableCount) }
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
