package com.holyvideo.app.cms

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.catalog.PlayerSettings
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

data class CmsPlayerUi(
    val ready: Boolean = false,
    val missing: Boolean = false,
    val title: String = "",
    val episodeTitle: String = "",
    val poster: String = "",
    val showPoster: Boolean = true,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val seekable: Boolean = false,
    val live: Boolean = false,
    val speed: Float = 1f,
    val error: String = "",
    val lineNames: List<String> = emptyList(),
    val lineIndex: Int = 0,
    val episodeTitles: List<String> = emptyList(),
    val episodeIndex: Int = 0,
    val cleartext: Boolean = false,
    val confirmMobile: Boolean = false,
    val speeds: List<Float> = PlayerSettings.SPEEDS,
    val kind: String = "",
    val muted: Boolean = false,
    val qualities: List<Int> = emptyList(),
    val qualityHeight: Int = 0,
    val qualityMode: QualityMode = QualityMode.Auto,
    val wait: CmsWait = CmsWait.Off,
    val waitSinceMs: Long = 0L,
    val rateLabel: String? = null,
)

class CmsPlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app as HolyVideoApp
    val playback = CmsExoPlayback(app)
    private val _ui = MutableStateFlow(CmsPlayerUi())
    val ui: StateFlow<CmsPlayerUi> = _ui.asStateFlow()
    private var session: CmsPlaybackSession? = null
    val coverCatalog: String get() = session?.takeIf { it.lazyPlayback }?.catalogId.orEmpty()
    private var settings = PlayerSettings()
    private var started = false
    private val resolvedPlayback = ConcurrentHashMap<String, String>()
    private val resolvingPlayback = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    private var seenHeights: List<Int>? = null

    init {
        playback.player.addListener(cmsPlayerListener(
            onReady = {
                markWait(if (playback.player.playWhenReady) CmsWaitEvent.Playing else CmsWaitEvent.PausedReady)
                _ui.update {
                    it.copy(
                        showPoster = false,
                        error = "",
                        playing = playback.player.isPlaying,
                    )
                }
            },
            onBuffering = { markWait(CmsWaitEvent.Buffer) },
            onPlaying = { playing ->
                if (playing) markWait(CmsWaitEvent.Playing)
                _ui.update { it.copy(playing = playing) }
            },
            onTimeline = { publishWindow() },
            onError = { cause ->
                val status = httpStatusOf(cause)
                if (status != null) Log.e(PLUGIN_WIRE_TAG, "播放失败 HTTP=$status", cause)
                val message = try {
                    playback.onPlaybackError()
                } catch (error: Exception) {
                    error.message ?: "播不了这一集。可以换线路或重试。"
                }
                if (!message.isNullOrBlank()) {
                    markWait(CmsWaitEvent.Failed)
                    // 把 CDN 的拒绝码显示出来，便于区分是通道被拒还是内容本身有问题。
                    val shown = if (status != null) "站点返回 HTTP $status。" else message
                    _ui.update { state -> state.copy(error = shown, showPoster = false) }
                } else {
                    markWait(CmsWaitEvent.Open)
                }
            },
        ))
    }

    fun start(sessionId: String) {
        if (started) return
        started = true
        viewModelScope.launch {
            val loaded = CmsSessions.get(sessionId)
            if (loaded == null || loaded.lines.isEmpty()) {
                _ui.update { it.copy(missing = true, error = "这次播放已经结束。") }
                return@launch
            }
            session = loaded
            settings = graph.settings.readPlayer()
            val opening = CmsOpeningSpeed.sessionStart()
            playback.apply(settings.copy(speed = opening))
            publish(loaded, opening)
            if (settings.confirmMobileData && CmsExoPlayback.onCellular(getApplication())) {
                _ui.update { it.copy(confirmMobile = true, showPoster = settings.coverPreviews) }
                return@launch
            }
            openCurrent(loaded)
        }
    }

    fun confirmMobile() {
        val loaded = session ?: return
        _ui.update { it.copy(confirmMobile = false) }
        viewModelScope.launch { openCurrent(loaded) }
    }

    fun toggle() {
        if (playback.player.isPlaying) playback.pause() else playback.play()
        _ui.update { it.copy(playing = playback.player.isPlaying) }
    }

    fun seekTo(positionMs: Long, resume: Boolean) {
        val duration = playback.player.duration
        if (duration <= 0L) return
        CmsTransfer.reset()
        markWait(CmsWaitEvent.Seek)
        playback.seekTo(positionMs.coerceIn(0L, duration))
        if (resume) playback.play() else playback.pause()
        _ui.update { it.copy(playing = resume) }
        refreshClock()
    }

    fun toggleMute() {
        val next = !_ui.value.muted
        playback.setMuted(next)
        _ui.update { it.copy(muted = next) }
    }

    fun selectQuality(height: Int) {
        if (height <= 0) return
        playback.selectHeight(height)
        _ui.update { it.copy(qualityMode = QualityMode.Locked(height)) }
        refreshClock()
    }

    fun selectAuto() {
        playback.selectAuto()
        _ui.update { it.copy(qualityMode = QualityMode.Auto) }
        refreshClock()
    }

    fun setSpeed(speed: Float) {
        val chosen = PlayerSettings.coerceSpeed(speed)
        playback.setSpeed(chosen)
        _ui.update { it.copy(speed = chosen) }
    }

    fun longPress(active: Boolean) {
        if (!settings.longPressSpeed) return
        playback.setSpeed(if (active) PlayerSettings.LONG_PRESS_SPEED else _ui.value.speed)
    }

    fun selectLine(index: Int) {
        val loaded = session ?: return
        if (index !in loaded.lines.indices || index == loaded.lineIndex) return
        val position = playback.position()
        remember()
        val next = loaded.copy(lineIndex = index)
        session = next
        CmsSessions.rememberLine(next.catalogId, next.vodId, index)
        publish(next, CmsOpeningSpeed.withinSession(_ui.value.speed))
        viewModelScope.launch { openCurrent(next, position) }
    }

    fun selectEpisode(index: Int) {
        val loaded = session ?: return
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        if (index !in episodes.indices || index == loaded.episodeIndex) return
        remember()
        val next = loaded.copy(episodeIndex = index)
        session = next
        publish(next, CmsOpeningSpeed.withinSession(_ui.value.speed))
        viewModelScope.launch { openCurrent(next) }
    }

    fun nextEpisode() = selectEpisode(_ui.value.episodeIndex + 1)

    fun previousEpisode() = selectEpisode(_ui.value.episodeIndex - 1)

    fun retry() {
        _ui.update { it.copy(error = "") }
        val loaded = session ?: return
        viewModelScope.launch {
            runCatching { playback.retry() }.onFailure { error ->
                _ui.update { it.copy(error = error.message ?: "播不了这一集。可以换线路或重试。") }
            }
            if (loaded.lines.getOrNull(loaded.lineIndex) == null) return@launch
        }
    }

    fun refreshClock() {
        val window = playback.window()
        val positive = playback.videoHeights().filter { it > 0 }.distinct().sorted()
        val current = playback.videoHeight()
        val mode = reconcileQuality(positive)
        _ui.update {
            it.copy(
                positionMs = playback.position(),
                playing = playback.player.playbackState == Player.STATE_READY && playback.player.playWhenReady,
                qualities = CmsQualities.choices(positive),
                qualityHeight = current,
                qualityMode = mode,
                durationMs = if (it.wait == CmsWait.Opening) 0L else window.durationMs,
                seekable = it.wait != CmsWait.Opening && window.seekable,
                live = window.live,
                rateLabel = CmsThroughput.label(CmsTransfer.throughput.perSecond(SystemClock.elapsedRealtime())),
            )
        }
    }

    private fun reconcileQuality(positive: List<Int>): QualityMode {
        val mode = _ui.value.qualityMode
        if (positive.isEmpty() && !playback.tracksSettled()) return mode
        if (seenHeights == positive) return mode
        val next = QualityLock.reconcile(mode, positive, tracksReady = true)
        seenHeights = positive
        if (next != mode) {
            when (next) {
                QualityMode.Auto -> playback.selectAuto()
                is QualityMode.Locked -> playback.selectHeight(next.height)
            }
        }
        return next
    }

    fun remember() {
        val loaded = session ?: return
        val position = playback.position()
        rememberWatch(loaded, if (settings.resumePosition) position else 0L)
        if (!settings.resumePosition) return
        val episode = loaded.lines.getOrNull(loaded.lineIndex)?.episodes?.getOrNull(loaded.episodeIndex) ?: return
        val key = CmsProgress.key(loaded.catalogId, loaded.vodId, loaded.lines[loaded.lineIndex].name, loaded.episodeIndex)
        viewModelScope.launch {
            val existing = graph.settings.readResumeMap()
            graph.settings.writeResumeMap(
                PlayerSettings.rememberPosition(existing, key, position),
            )
        }
        if (episode.url.isBlank()) return
    }

    private fun rememberWatch(loaded: CmsPlaybackSession, positionMs: Long) {
        val line = loaded.lines.getOrNull(loaded.lineIndex) ?: return
        val mark = CmsWatchMark(loaded.lineIndex, loaded.episodeIndex, positionMs.coerceAtLeast(0L), line.name)
        val watchKey = CmsWatch.key(loaded.catalogId, loaded.vodId)
        viewModelScope.launch {
            val existing = graph.settings.readCmsWatch()
            graph.settings.writeCmsWatch(CmsWatch.remember(existing, watchKey, mark))
        }
    }

    fun pauseForLeave() {
        playback.pause()
        remember()
        _ui.update { it.copy(playing = false) }
    }

    override fun onCleared() {
        remember()
        session?.let { CmsSessions.remove(it.id) }
        playback.release()
    }

    private suspend fun openCurrent(loaded: CmsPlaybackSession, positionOverride: Long? = null) {
        val line = loaded.lines.getOrNull(loaded.lineIndex) ?: return
        val listed = line.episodes.getOrNull(loaded.episodeIndex) ?: return
        val episode = if (loaded.lazyPlayback && listed.url.isBlank()) {
            val url = try {
                resolveLazy(loaded, listed, loaded.episodeIndex)
            } catch (error: Exception) {
                _ui.update { it.copy(error = error.message ?: "没有拿到播放地址。", ready = true) }
                prefetchAround(loaded)
                return
            }
            if (url.isNullOrBlank()) {
                _ui.update { it.copy(error = "没有拿到播放地址。", ready = true) }
                prefetchAround(loaded)
                return
            }
            listed.copy(url = url)
        } else {
            listed
        }
        val key = CmsProgress.key(loaded.catalogId, loaded.vodId, line.name, loaded.episodeIndex)
        val saved = if (positionOverride != null) {
            positionOverride
        } else if (settings.resumePosition) {
            PlayerSettings.resumeSeek(graph.settings.readResumeMap()[key] ?: 0L, 0L, true)
        } else {
            0L
        }
        rememberWatch(loaded, saved)
        CmsTransfer.reset()
        markWait(CmsWaitEvent.Open)
        _ui.update {
            it.copy(
                error = "",
                showPoster = settings.coverPreviews,
                cleartext = episode.cleartext,
                rateLabel = null,
                durationMs = 0L,
                seekable = false,
            )
        }
        yield()
        val opening = CmsPlaybackOpening.plan(
            sessionOrigin = loaded.apiOrigin,
            plugin = loaded.lazyPlayback,
            siteOrigin = if (loaded.lazyPlayback) graph.repository.plugins.siteOrigin(loaded.catalogId) else "",
        )
        try {
            playback.open(episode.url, opening, saved)
            playback.setMuted(_ui.value.muted)
        } catch (error: Exception) {
            markWait(CmsWaitEvent.Failed)
            _ui.update { it.copy(error = error.message ?: "播不了这一集。可以换线路或重试。", showPoster = false) }
        }
        prefetchAround(loaded)
    }

    private fun prefetchAround(loaded: CmsPlaybackSession) {
        if (!loaded.lazyPlayback) return
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        viewModelScope.launch {
            listOf(loaded.episodeIndex - 1, loaded.episodeIndex + 1).forEach { index ->
                val episode = episodes.getOrNull(index) ?: return@forEach
                if (episode.url.isNotBlank()) return@forEach
                runCatching { resolveLazy(loaded, episode, index) }
            }
        }
    }

    private suspend fun resolveLazy(loaded: CmsPlaybackSession, episode: CmsEpisode, index: Int): String? {
        if (episode.url.isNotBlank()) return episode.url
        val key = "${loaded.catalogId}\u0000${loaded.vodId}\u0000${loaded.lineIndex}\u0000$index\u0000${episode.token}"
        resolvedPlayback[key]?.let { return it }
        val created = CompletableDeferred<String?>()
        val prior = resolvingPlayback.putIfAbsent(key, created)
        if (prior != null) return prior.await()
        return try {
            val url = graph.repository.plugins.resolvePlayback(
                loaded.catalogId,
                loaded.vodId,
                episode.token.ifBlank { (index + 1).toString() },
                loaded.stream,
            )
            if (url.isBlank()) {
                created.complete(null)
                resolvingPlayback.remove(key)
                null
            } else {
                resolvedPlayback[key] = url
                created.complete(url)
                url
            }
        } catch (error: Exception) {
            created.completeExceptionally(error)
            resolvingPlayback.remove(key)
            if (index == loaded.episodeIndex) throw error else null
        }
    }

    private fun publishWindow() {
        if (_ui.value.wait == CmsWait.Opening) return
        val window = playback.window()
        _ui.update { it.copy(durationMs = window.durationMs, seekable = window.seekable, live = window.live) }
    }

    private fun markWait(event: CmsWaitEvent) {
        val now = SystemClock.elapsedRealtime()
        _ui.update {
            val next = CmsWaitCue.next(it.wait, event)
            if (next == it.wait) it else it.copy(wait = next, waitSinceMs = now)
        }
    }

    private fun publish(loaded: CmsPlaybackSession, speed: Float) {
        val line = loaded.lines.getOrNull(loaded.lineIndex)
        val episode = line?.episodes?.getOrNull(loaded.episodeIndex)
        _ui.update {
            it.copy(
                ready = true,
                missing = false,
                title = loaded.title,
                episodeTitle = episode?.title.orEmpty(),
                poster = loaded.poster,
                showPoster = settings.coverPreviews,
                speed = speed,
                lineNames = loaded.lines.map { lineItem -> lineItem.name },
                lineIndex = loaded.lineIndex,
                episodeTitles = line?.episodes?.map { item -> item.title }.orEmpty(),
                episodeIndex = loaded.episodeIndex,
                cleartext = episode?.cleartext == true,
                kind = loaded.kind,
            )
        }
    }
}
