package com.holyvideo.app.cms

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.player.PlaybackAdvance
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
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
    private var pendingSeekMs = -1L
    private var pendingSeekResume = true
    private val resolvedPlayback = ConcurrentHashMap<String, com.holyvideo.app.plugin.PluginPlayResult>()
    private val resolvingPlayback = ConcurrentHashMap<String, CompletableDeferred<com.holyvideo.app.plugin.PluginPlayResult?>>()
    private var seenHeights: List<Int>? = null
    private var openGeneration = 0
    private var openJob: Job? = null
    private var prefetchJob: Job? = null

    init {
        playback.player.addListener(cmsPlayerListener(
            onReady = {
                flushPendingSeek()
                markWait(if (playback.player.playWhenReady) CmsWaitEvent.Playing else CmsWaitEvent.PausedReady)
                _ui.update {
                    it.copy(
                        showPoster = false,
                        error = "",
                        playing = playback.player.isPlaying,
                    )
                }
                // First frame is up: warm ±2 play URLs and CENC head windows without
                // competing with the just-finished open of the current episode.
                session?.let { prefetchAround(it, warmMedia = true) }
            },
            onBuffering = {
                markWait(CmsWaitEvent.Buffer)
                // Drop the cover once media is moving so the wait looks like hghubx
                // (black + spinner) instead of a long poster overlay.
                _ui.update { state -> if (state.showPoster) state.copy(showPoster = false) else state }
            },
            onPlaying = { playing ->
                if (playing) markWait(CmsWaitEvent.Playing)
                _ui.update { it.copy(playing = playing) }
            },
            onTimeline = { publishWindow() },
            onError = {
                val message = try {
                    playback.onPlaybackError()
                } catch (error: Exception) {
                    error.message ?: "播不了这一集。可以换线路或重试。"
                }
                if (!message.isNullOrBlank()) {
                    markWait(CmsWaitEvent.Failed)
                    _ui.update { state -> state.copy(error = message, showPoster = false) }
                } else {
                    markWait(CmsWaitEvent.Open)
                }
            },
            onEnded = { onPlaybackEnded() },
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
            val generation = beginOpen()
            openJob = viewModelScope.launch { openCurrent(loaded, generation = generation) }
        }
    }

    fun confirmMobile() {
        val loaded = session ?: return
        _ui.update { it.copy(confirmMobile = false) }
        val generation = beginOpen()
        openJob = viewModelScope.launch { openCurrent(loaded, generation = generation) }
    }

    fun toggle() {
        if (playback.player.isPlaying) playback.pause() else playback.play()
        _ui.update { it.copy(playing = playback.player.isPlaying) }
    }

    fun seekTo(positionMs: Long, resume: Boolean) {
        val duration = playback.player.duration
        val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        // Keep the scrub thumb on the chosen point even before Media3 reports the new clock.
        _ui.update { it.copy(positionMs = target, playing = resume) }
        if (duration <= 0L) {
            pendingSeekMs = target
            pendingSeekResume = resume
            return
        }
        pendingSeekMs = -1L
        CmsTransfer.reset()
        markWait(CmsWaitEvent.Seek)
        playback.seekTo(target)
        if (resume) playback.play() else playback.pause()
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
        val generation = beginOpen()
        openJob = viewModelScope.launch { openCurrent(next, position, generation) }
    }


    private fun beginOpen(): Int {
        openJob?.cancel()
        prefetchJob?.cancel()
        openGeneration += 1
        return openGeneration
    }

    fun selectEpisode(index: Int) {
        val loaded = session ?: return
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        if (index !in episodes.indices || index == loaded.episodeIndex) return
        remember()
        val next = loaded.copy(episodeIndex = index)
        session = next
        publish(next, CmsOpeningSpeed.withinSession(_ui.value.speed))
        val generation = beginOpen()
        openJob = viewModelScope.launch { openCurrent(next, generation = generation) }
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

    private suspend fun openCurrent(
        loaded: CmsPlaybackSession,
        positionOverride: Long? = null,
        generation: Int = openGeneration,
    ) {
        val line = loaded.lines.getOrNull(loaded.lineIndex) ?: return
        val listed = line.episodes.getOrNull(loaded.episodeIndex) ?: return
        val play = if (loaded.lazyPlayback) {
            val resolved = try {
                resolveLazy(loaded, listed, loaded.episodeIndex)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (generation != openGeneration) return
                _ui.update { it.copy(error = error.message ?: "没有拿到播放地址。", ready = true) }
                prefetchAround(loaded)
                return
            }
            if (generation != openGeneration) return
            if (resolved == null || resolved.url.isBlank()) {
                _ui.update { it.copy(error = "没有拿到播放地址。", ready = true) }
                prefetchAround(loaded)
                return
            }
            resolved
        } else {
            com.holyvideo.app.plugin.PluginPlayResult(listed.url)
        }
        if (generation != openGeneration) return
        val episode = listed.copy(url = play.url)
        if (play.headers.isNotEmpty()) {
            CmsPlayHeaders.remember(play.url, play.headers)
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
        pendingSeekMs = -1L
        markWait(CmsWaitEvent.Open)
        _ui.update {
            it.copy(
                error = "",
                showPoster = settings.coverPreviews,
                cleartext = episode.cleartext,
                rateLabel = null,
                positionMs = saved.coerceAtLeast(0L),
                durationMs = 0L,
                seekable = false,
            )
        }
        yield()
        val opening = CmsPlaybackOpening.plan(
            sessionOrigin = loaded.apiOrigin,
            plugin = loaded.lazyPlayback,
            siteOrigin = if (loaded.lazyPlayback) graph.repository.plugins.siteOrigin(loaded.catalogId) else "",
            attachSite = loaded.attachSite,
        )
        if (generation != openGeneration) return
        try {
            playback.open(episode.url, opening, saved, play.decrypt)
            if (generation != openGeneration) return
            playback.setMuted(_ui.value.muted)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (generation != openGeneration) return
            markWait(CmsWaitEvent.Failed)
            _ui.update { it.copy(error = error.message ?: "播不了这一集。可以换线路或重试。", showPoster = false) }
        }
        if (generation != openGeneration) return
        prefetchAround(loaded)
    }

    /**
     * Resolve neighbor play addresses (plugin) and/or warm opening media windows.
     * Applies to every CMS player session — MacCMS direct links, plaza plugins
     * (红果 and others), not a single source hard-code. mp4-cenc pre-decrypt only
     * runs when the resolved play info carries a key.
     */
    private fun prefetchAround(loaded: CmsPlaybackSession, warmMedia: Boolean = false) {
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        val targets = CmsCencOpenPlan.warmIndices(loaded.episodeIndex, episodes.size, radius = 2)
        if (targets.isEmpty()) return
        prefetchJob?.cancel()
        val generation = openGeneration
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            for (index in targets) {
                if (generation != openGeneration) return@launch
                val episode = episodes.getOrNull(index) ?: continue
                val play = if (loaded.lazyPlayback) {
                    runCatching { resolveLazy(loaded, episode, index) }.getOrNull()
                } else {
                    // Ordinary CMS / park lines already carry the playable URL.
                    episode.url.trim().takeIf { it.isNotEmpty() }?.let {
                        com.holyvideo.app.plugin.PluginPlayResult(url = it)
                    }
                } ?: continue
                if (!warmMedia) continue
                if (generation != openGeneration) return@launch
                warmPlayMedia(loaded, play)
            }
        }
    }

    /**
     * Warm the next swipe:
     * - mp4-cenc → probe/index + decrypted head via [CmsCencSessions]
     * - clear progressive HTTP(S) → head bytes via [CmsMediaHeadCache]
     * - HLS playlists are skipped (segment warm is a separate path)
     */
    private fun warmPlayMedia(loaded: CmsPlaybackSession, play: com.holyvideo.app.plugin.PluginPlayResult) {
        if (play.url.isBlank()) return
        val headers = LinkedHashMap<String, String>()
        CmsPlayHeaders.extra(play.url).forEach { (key, value) ->
            if (key.equals("Range", true) || key.equals("Host", true)) return@forEach
            if (value.isBlank()) return@forEach
            headers[key] = value
        }
        play.headers.forEach { (key, value) ->
            if (key.equals("Range", true) || key.equals("Host", true)) return@forEach
            if (value.isBlank()) return@forEach
            headers[key] = value
        }
        val browser = if (
            loaded.attachSite &&
            loaded.apiOrigin.startsWith("https://") &&
            !CmsHeaderPolicy.forbidden(loaded.apiOrigin)
        ) {
            WebViewMediaFetch.forOrigin(getApplication(), loaded.apiOrigin)
        } else {
            null
        }
        val decrypt = play.decrypt?.takeIf { it.isMp4Cenc && it.key.size == 16 }
        if (decrypt != null) {
            runCatching {
                CmsCencSessions.warm(
                    url = play.url,
                    headers = headers,
                    browser = browser,
                    connector = CmsConnector(),
                    keySet = CmsMp4Cenc.KeySet(decrypt.key, decrypt.kid),
                    headBytes = CmsCencOpenPlan.WARM_HEAD_BYTES,
                )
            }
            return
        }
        if (CmsContentSniffer.classify(play.url) == CmsMediaKind.Hls) return
        if (!(play.url.startsWith("http://") || play.url.startsWith("https://"))) return
        runCatching {
            CmsMediaHeadCache.warm(
                url = play.url,
                headers = headers,
                browser = browser,
                connector = CmsConnector(),
                headBytes = CmsCencOpenPlan.WARM_HEAD_BYTES,
            )
        }
    }

    private suspend fun resolveLazy(
        loaded: CmsPlaybackSession,
        episode: CmsEpisode,
        index: Int,
    ): com.holyvideo.app.plugin.PluginPlayResult? {
        val key = "${loaded.catalogId}\u0000${loaded.vodId}\u0000${loaded.lineIndex}\u0000$index\u0000${episode.token}"
        resolvedPlayback[key]?.let { return it }
        val created = CompletableDeferred<com.holyvideo.app.plugin.PluginPlayResult?>()
        val prior = resolvingPlayback.putIfAbsent(key, created)
        if (prior != null) return prior.await()
        return try {
            val play = graph.repository.plugins.resolvePlay(
                loaded.catalogId,
                loaded.vodId,
                episode.token.ifBlank { (index + 1).toString() },
                loaded.stream,
            )
            if (play.url.isBlank()) {
                created.complete(null)
                resolvingPlayback.remove(key)
                null
            } else {
                if (play.headers.isNotEmpty()) CmsPlayHeaders.remember(play.url, play.headers)
                resolvedPlayback[key] = play
                created.complete(play)
                play
            }
        } catch (error: Exception) {
            created.completeExceptionally(error)
            resolvingPlayback.remove(key)
            if (index == loaded.episodeIndex) throw error else null
        }
    }

    private fun flushPendingSeek() {
        val target = pendingSeekMs
        if (target < 0L) return
        val duration = playback.player.duration
        if (duration <= 0L) return
        val clamped = target.coerceIn(0L, duration)
        pendingSeekMs = -1L
        CmsTransfer.reset()
        markWait(CmsWaitEvent.Seek)
        playback.seekTo(clamped)
        if (pendingSeekResume) playback.play() else playback.pause()
        _ui.update { it.copy(positionMs = clamped, playing = pendingSeekResume) }
    }

    private fun onPlaybackEnded() {
        val hasNext = _ui.value.episodeIndex + 1 < _ui.value.episodeTitles.size
        when (PlaybackAdvance.afterEnded(settings.loop, settings.autoNext, hasNext)) {
            PlaybackAdvance.Action.ReplayCurrent -> {
                playback.seekTo(0L)
                playback.play()
                _ui.update { it.copy(positionMs = 0L, playing = true) }
            }
            PlaybackAdvance.Action.Next -> nextEpisode()
            PlaybackAdvance.Action.Stop -> {
                _ui.update { it.copy(playing = false) }
            }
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
