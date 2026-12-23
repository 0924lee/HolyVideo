package com.holyvideo.app.cms

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.player.PlaybackAdvance
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.yield

data class CmsPlayerUi(
    val ready: Boolean = false,
    val missing: Boolean = false,
    val title: String = "",
    val episodeTitle: String = "",
    val poster: String = "",
    val showPoster: Boolean = false,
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
    /** 0 or 1: which prepared player is the audible foreground player. */
    val frontSlot: Int = 0,
    /** Episode already prepared on the other player, or -1. */
    val standbyEpisode: Int = -1,
    val waitSinceMs: Long = 0L,
    val rateLabel: String? = null,
    val catalogId: String = "",
    val vodId: String = "",
    val favorited: Boolean = false,
    val collectCount: Long = 0L,
    val commentCount: Long = 0L,
    val commentsSupported: Boolean = false,
    val stream: String = "",
    val score: String = "",
    val categoryTag: String = "",
    val totalEpisodes: Int = 0,
    val finished: Int = -1,
    /** Plugin-declared rungs for the current episode, empty when the HLS menu applies. */
    val pluginQualities: List<com.holyvideo.app.plugin.PluginPlayQuality> = emptyList(),
    val pluginQualityId: String = "",
)


class CmsPlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app as HolyVideoApp
    private val playbackA = CmsExoPlayback(app)
    private val playbackB = CmsExoPlayback(app)
    var playback: CmsExoPlayback = playbackA
        private set
    private var standbyPlayback: CmsExoPlayback = playbackB
    private var standbyEpisode: Int = -1
    private var standbyDeferred: Boolean = false
    private var standbyJob: Job? = null
    private var retryJob: Job? = null
    private var retryPending = false
    private var retryAttempts = 0
    private var retryStartedAt = 0L
    private var lastFailureMessage = "播不了这一集。可以换线路或重试。"
    private var lastFailureFromResolve = false
    private var sameAddressFailures = 0
    private var retryDropResolved = true
    private var retryPositionMs = -1L
    private var openWatchdogJob: Job? = null
    /** Episode the standby player is preparing; only published when READY. */
    private var standbyPreparing: Int = -1
    private var standbyRetryUsed = false
    /** User swiped onto the episode standby is preparing; promote when BUFFERING/READY. */
    private var standbyAdoptPending = false
    private val _ui = MutableStateFlow(CmsPlayerUi())
    val ui: StateFlow<CmsPlayerUi> = _ui.asStateFlow()
    private var session: CmsPlaybackSession? = null
    val coverCatalog: String get() = session?.takeIf { it.lazyPlayback }?.catalogId.orEmpty()
    private var settings = PlayerSettings()
    private var started = false
    private var pendingSeekMs = -1L
    /** History start for a session opened from the drama widget / drama space; 0 once consumed or switched. */
    private var historyStartMs = 0L
    private var pendingSeekResume = true
    private var seekWait: CmsSeekWait.Tracker? = null
    private val resolvedPlayback = ConcurrentHashMap<String, com.holyvideo.app.plugin.PluginPlayResult>()
    private val resolvingPlayback = ConcurrentHashMap<String, CompletableDeferred<com.holyvideo.app.plugin.PluginPlayResult?>>()
    /** User-selected plugin quality id, kept across episodes when that episode declares it. */
    private var selectedPluginQualityId: String? = null
    private var seenHeights: List<Int>? = null
    private var openGeneration = 0
    private var openJob: Job? = null
    /** Neighbor URL resolve only — must not cancel in-flight media warm. */
    private var resolveJob: Job? = null
    /**
     * Per-episode media warm jobs. Switching to episode N keeps N's job running
     * so an in-flight download can still land in [CmsRangeCache]; other indices cancel.
     */
    private val warmJobs = java.util.concurrent.ConcurrentHashMap<Int, Job>()
    /** Fair slots so higher-priority neighbors (enqueued first) run before farther ones. */
    private val warmGate = Semaphore(CmsCencOpenPlan.WARM_CONCURRENCY, true)
    /** When set, in-flight warm IO for that episode must stop via cancelIf. */
    private val warmCancelFlags = ConcurrentHashMap<Int, AtomicBoolean>()

    init {
        // Claims made by this session's Exo data sources are released in [onCleared].
        CmsPlayPreheat.playerSessionStarted(this)
        attachPlaybackListener(playbackA)
        attachPlaybackListener(playbackB)
    }

    private fun attachPlaybackListener(owner: CmsExoPlayback) {
        owner.player.addListener(cmsPlayerListener(
            onReady = {
                if (owner !== playback) {
                    owner.player.playWhenReady = false
                    owner.player.volume = 0f
                    publishStandbyIfPrepared()
                    return@cmsPlayerListener
                }
                cancelOpenWatchdog()
                flushPendingSeek()
                resetRetryBudget(cancelJob = true)
                sameAddressFailures = 0
                retryPositionMs = -1L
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
                session?.let {
                    prefetchAround(it, warmMedia = true)
                    scheduleStandby(it)
                }
            },
            onBuffering = {
                if (owner !== playback) {
                    // BUFFERING means open() landed media — allow promote during a swipe
                    // instead of waiting for READY (1.7.194 READY-only caused cold opens).
                    publishStandbyIfPrepared()
                    return@cmsPlayerListener
                }
                // Do not cover an already-playing picture with the center spinner.
                if (playback.player.isPlaying) {
                    _ui.update { state -> if (state.showPoster) state.copy(showPoster = false) else state }
                    return@cmsPlayerListener
                }
                markWait(CmsWaitEvent.Buffer)
                _ui.update { state -> if (state.showPoster) state.copy(showPoster = false) else state }
            },
            onPlaying = { playing ->
                if (owner !== playback) return@cmsPlayerListener
                if (playing) {
                    cancelOpenWatchdog()
                    markWait(CmsWaitEvent.Playing)
                }
                _ui.update { it.copy(playing = playing) }
            },
            onTimeline = {
                if (owner !== playback) return@cmsPlayerListener
                publishWindow()
            },
            onError = {
                if (owner !== playback) {
                    handleStandbyError()
                    return@cmsPlayerListener
                }
                cancelOpenWatchdog()
                val message = try {
                    playback.onPlaybackError()
                } catch (error: Exception) {
                    error.message ?: "播不了这一集。可以换线路或重试。"
                }
                if (!message.isNullOrBlank()) {
                    retryPositionMs = playback.position().coerceAtLeast(0L)
                    lastFailureFromResolve = false
                    scheduleSilentRetry(message)
                } else {
                    // Referer ladder stepped; wait again for READY.
                    markWait(CmsWaitEvent.Open)
                    armOpenWatchdog(openGeneration)
                }
            },
            onEnded = {
                if (owner !== playback) return@cmsPlayerListener
                onPlaybackEnded()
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
            historyStartMs = loaded.startPositionMs.coerceAtLeast(0L)
            settings = graph.settings.readPlayer()
            loadSocial(loaded)
            val opening = CmsOpeningSpeed.sessionStart()
            applyPlaybackSettings(settings.copy(speed = opening))
            publish(loaded, opening)
            if (settings.confirmMobileData && CmsExoPlayback.onCellular(getApplication())) {
                _ui.update { it.copy(confirmMobile = true, showPoster = false) }
                return@launch
            }
            val generation = beginOpen()
            openJob = viewModelScope.launch { openCurrentOrRetry(loaded, generation = generation) }
        }
    }

    fun confirmMobile() {
        val loaded = session ?: return
        _ui.update { it.copy(confirmMobile = false) }
        val generation = beginOpen()
        openJob = viewModelScope.launch { openCurrentOrRetry(loaded, generation = generation) }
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
        seekWait = CmsSeekWait.arm()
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

    /** Switch to a plugin-declared independent URL and resume at the current position. */
    fun selectPluginQuality(id: String) {
        val loaded = session ?: return
        val qualityId = id.trim()
        if (qualityId.isEmpty()) return
        if (_ui.value.pluginQualities.none { it.id == qualityId }) return
        if (qualityId == _ui.value.pluginQualityId) return
        val position = playback.position()
        remember()
        resetRetryBudget(cancelJob = true)
        cancelOpenWatchdog()
        historyStartMs = 0L
        selectedPluginQualityId = qualityId
        standbyJob?.cancel()
        standbyPreparing = -1
        standbyAdoptPending = false
        if (standbyEpisode >= 0) {
            standbyEpisode = -1
            publishStandby()
        }
        playback.pause()
        keepSpinner()
        val generation = beginOpen(keepWarmEpisode = loaded.episodeIndex)
        openJob = viewModelScope.launch {
            openCurrentOrRetry(loaded, positionOverride = position, generation = generation)
        }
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
        resetRetryBudget(cancelJob = true)
        cancelOpenWatchdog()
        historyStartMs = 0L
        val next = loaded.copy(lineIndex = index)
        session = next
        CmsSessions.rememberLine(next.catalogId, next.vodId, index)
        publish(next, CmsOpeningSpeed.withinSession(_ui.value.speed))
        playback.player.stop()
        keepSpinner()
        val generation = beginOpen()
        openJob = viewModelScope.launch { openCurrentOrRetry(next, position, generation) }
    }


    private fun beginOpen(keepWarmEpisode: Int? = null): Int {
        openJob?.cancel()
        resolveJob?.cancel()
        retryJob?.cancel()
        retryJob = null
        cancelOpenWatchdog()
        // Cancel warm work that cannot help the episode we are about to open.
        // Keep [keepWarmEpisode]'s job so a half-finished download still fills the cache.
        val keep = keepWarmEpisode
        val victims = warmJobs.entries.filter { (index, _) -> keep == null || index != keep }
        for ((index, job) in victims) {
            warmCancelFlags[index]?.set(true)
            job.cancel()
            warmJobs.remove(index, job)
        }
        openGeneration += 1
        return openGeneration
    }


    fun selectEpisode(index: Int) {
        val loaded = session ?: return
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        if (index !in episodes.indices || index == loaded.episodeIndex) return
        remember()
        resetRetryBudget(cancelJob = true)
        cancelOpenWatchdog()
        historyStartMs = 0L
        val next = loaded.copy(episodeIndex = index)
        session = next
        publish(next, CmsOpeningSpeed.withinSession(_ui.value.speed))
        _ui.update { it.copy(error = "") }
        // Bump the open generation before a standby promote. An in-flight cold
        // open of the previous episode otherwise finishes later and calls
        // playback.open() on whichever player is now in front, which resets
        // that episode to black and leaves the spinner up.
        val generation = beginOpen(keepWarmEpisode = index)
        if (promoteStandby(index)) {
            standbyAdoptPending = false
            armPromotedWatchdog(generation)
            return
        }
        // Standby already resolving/opening this episode: keep that work, attach
        // it when BUFFERING/READY. open() may have returned (job inactive) while the
        // player is still IDLE→BUFFERING — still adopt; do not stop() and cold-open.
        if (standbyPreparing == index) {
            standbyAdoptPending = true
            // Freeze the previous frame without clearing the surface.
            playback.pause()
            keepSpinner()
            publishStandbyIfPrepared()
            if (promoteStandby(index)) {
                standbyAdoptPending = false
                armPromotedWatchdog(generation)
            } else {
                armStandbyAdoptTimeout(next, index, generation)
            }
            return
        }
        // Different target — drop obsolete standby prep, then cold-open.
        standbyJob?.cancel()
        standbyPreparing = -1
        standbyEpisode = -1
        standbyAdoptPending = false
        publishStandby()
        // Pause and keep the last frame (PlayerView keepContentOnPlayerReset).
        // stop() cleared the surface to black for seconds; a dim+spinner overlay
        // covers the stale picture until the next first frame.
        playback.pause()
        keepSpinner()
        openJob = viewModelScope.launch { openCurrentOrRetry(next, generation = generation) }
    }

    /** Swap to the already-prepared neighbor player so the swipe does not reset the picture. */
    private fun promoteStandby(index: Int): Boolean {
        if (standbyEpisode != index) return false
        val incoming = standbyPlayback
        if (incoming.released) return false
        val state = incoming.player.playbackState
        if (state != Player.STATE_READY && state != Player.STATE_BUFFERING) return false
        val outgoing = playback
        outgoing.pause()
        outgoing.player.volume = 0f
        playback = incoming
        standbyPlayback = outgoing
        standbyEpisode = -1
        standbyPreparing = -1
        incoming.autoPlay = true
        // Seeking an already-prepared neighbor back to 0 flushes the decoder and
        // blanks the surface for a frame while the page is still sliding in.
        if (incoming.player.currentPosition > 250L) {
            incoming.player.seekTo(0L)
        }
        incoming.player.playWhenReady = true
        incoming.setMuted(_ui.value.muted)
        publishStandby()
        if (incoming.player.isPlaying) {
            markWait(CmsWaitEvent.Playing)
        } else {
            markWait(CmsWaitEvent.Open)
        }
        _ui.update { it.copy(error = "", showPoster = false, playing = incoming.player.isPlaying) }
        session?.let {
            // Rolling warm window after promote. onReady may not re-fire when the
            // standby was already READY, so kick media warm here explicitly.
            prefetchAround(it, warmMedia = true)
        }
        // The outgoing player becomes the next standby. Opening it while the
        // previous page is still on screen clears that surface to black.
        standbyDeferred = true
        return true
    }

    /** Called when the episode pager is idle, after the slide animation. */
    fun onEpisodePagerIdle() {
        standbyDeferred = false
        val loaded = session ?: return
        // Prepare the next episode even while the current open is still spinning.
        // Waiting for READY left a stalled current episode without a standby, so
        // the next swipe cold-opened. Neighbor URL warm stays on onReady so the
        // script lanes are not filled while this open/standby resolve runs.
        scheduleStandby(loaded)
    }

    fun nextEpisode() = selectEpisode(_ui.value.episodeIndex + 1)

    fun previousEpisode() = selectEpisode(_ui.value.episodeIndex - 1)

    fun retry() {
        val loaded = session ?: return
        resetRetryBudget(cancelJob = true)
        forgetResolved(loaded)
        _ui.update { it.copy(error = "") }
        markWait(CmsWaitEvent.Open)
        val generation = beginOpen(keepWarmEpisode = loaded.episodeIndex)
        openJob = viewModelScope.launch { openCurrentOrRetry(loaded, generation = generation) }
    }

    fun refreshClock() {
        val window = playback.window()
        val positive = playback.videoHeights().filter { it > 0 }.distinct().sorted()
        val current = playback.videoHeight()
        // Declared plugin qualities own the URL menu; keep HLS track selection
        // automatic inside the selected stream until a source without a declared
        // multi-quality menu returns to the existing height menu.
        val declared = _ui.value.pluginQualities.isNotEmpty()
        val mode = if (declared) {
            if (_ui.value.qualityMode != QualityMode.Auto) playback.selectAuto()
            seenHeights = null
            QualityMode.Auto
        } else {
            reconcileQuality(positive)
        }
        val position = playback.position()
        resolveSeekWait(position)
        _ui.update {
            it.copy(
                positionMs = position,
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
        val duration = playback.player.duration.coerceAtLeast(0L)
        rememberWatch(loaded, if (settings.resumePosition) position else 0L)
        rememberDramaHistory(loaded, position, duration)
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

    private fun loadSocial(loaded: CmsPlaybackSession) {
        viewModelScope.launch {
            val favorited = runCatching {
                graph.repository.dramaSpace.isFavorite(loaded.catalogId, loaded.vodId)
            }.getOrDefault(false)
            var collect = 0L
            var comment = 0L
            var commentsSupported = false
            var score = ""
            var tag = loaded.kind
            var total = loaded.lines.maxOfOrNull { it.episodes.size } ?: 0
            var finished = -1
            runCatching {
                val doc = graph.repository.plugins.document(loaded.catalogId)
                commentsSupported = doc.capabilities.comments
            }
            runCatching {
                val detail = if (loaded.lazyPlayback) {
                    graph.repository.plugins.detail(loaded.catalogId, loaded.vodId, loaded.stream)
                } else {
                    graph.repository.cms.detail(loaded.catalogId, loaded.vodId)
                }
                collect = detail.counts.collect
                comment = detail.counts.comment
                score = detail.item.score
                tag = detail.item.typeName.ifBlank { detail.item.tag }.ifBlank { loaded.kind }
                if (detail.totalEpisodes > 0) total = detail.totalEpisodes
                finished = detail.finished
            }
            _ui.update {
                it.copy(
                    catalogId = loaded.catalogId,
                    vodId = loaded.vodId,
                    favorited = favorited,
                    collectCount = collect,
                    commentCount = comment,
                    commentsSupported = commentsSupported,
                    stream = loaded.stream,
                    score = score,
                    categoryTag = tag,
                    totalEpisodes = total,
                    finished = finished,
                )
            }
        }
    }

    fun toggleFavorite() {
        val loaded = session ?: return
        val ui = _ui.value
        viewModelScope.launch {
            val next = runCatching {
                graph.repository.dramaSpace.toggleFavorite(
                    siteKey = loaded.catalogId,
                    dramaId = loaded.vodId,
                    title = loaded.title,
                    coverUrl = loaded.poster,
                    rating = ui.score,
                    categoryTag = ui.categoryTag,
                    totalEpisodes = ui.totalEpisodes,
                    finished = ui.finished,
                    stream = loaded.stream,
                )
            }.getOrDefault(ui.favorited)
            _ui.update { it.copy(favorited = next) }
        }
    }

    suspend fun loadComments(page: Int = 1): com.holyvideo.app.cms.CmsCommentPage? {
        val loaded = session ?: return null
        if (!loaded.lazyPlayback) return null
        val ep = (_ui.value.episodeIndex + 1).coerceAtLeast(1)
        return runCatching {
            graph.repository.plugins.comments(loaded.catalogId, loaded.vodId, ep, page)
        }.getOrNull()
    }

    private fun rememberDramaHistory(loaded: CmsPlaybackSession, positionMs: Long, durationMs: Long) {
        val line = loaded.lines.getOrNull(loaded.lineIndex) ?: return
        val episode = line.episodes.getOrNull(loaded.episodeIndex)
        val ui = _ui.value
        viewModelScope.launch {
            runCatching {
                graph.repository.dramaSpace.rememberWatch(
                    siteKey = loaded.catalogId,
                    dramaId = loaded.vodId,
                    title = loaded.title,
                    coverUrl = loaded.poster,
                    episodeIndex = loaded.episodeIndex,
                    episodeTitle = episode?.title.orEmpty().ifBlank { ui.episodeTitle },
                    lineIndex = loaded.lineIndex,
                    lineName = line.name,
                    totalEpisodes = ui.totalEpisodes.takeIf { it > 0 } ?: line.episodes.size,
                    positionMs = positionMs.coerceAtLeast(0L),
                    durationMs = durationMs.coerceAtLeast(0L),
                    stream = loaded.stream,
                    score = ui.score,
                    categoryTag = ui.categoryTag,
                    finished = ui.finished,
                )
            }
        }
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
        // Leaving the player: let the detail page warm this session's URLs again.
        CmsPlayPreheat.playerSessionEnded(this)
        remember()
        session?.let { CmsSessions.remove(it.id) }
        playbackA.release()
        playbackB.release()
    }

    private enum class CmsOpenAttempt { Started, Failed, Stale }

    private suspend fun openCurrent(
        loaded: CmsPlaybackSession,
        positionOverride: Long? = null,
        generation: Int = openGeneration,
    ): CmsOpenAttempt {
        val line = loaded.lines.getOrNull(loaded.lineIndex) ?: return CmsOpenAttempt.Failed
        val listed = line.episodes.getOrNull(loaded.episodeIndex) ?: return CmsOpenAttempt.Failed
        // Spinner during resolve too — first cold open used to stay black with no
        // wait cue until after plugin resolve returned.
        markWait(CmsWaitEvent.Open)
        _ui.update { it.copy(error = "", showPoster = false) }
        val resolvedPlay = if (loaded.lazyPlayback) {
            val resolved = try {
                resolveLazy(loaded, listed, loaded.episodeIndex)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (generation != openGeneration) return CmsOpenAttempt.Stale
                lastFailureMessage = error.message ?: "没有拿到播放地址。"
                lastFailureFromResolve = true
                prefetchAround(loaded)
                return CmsOpenAttempt.Failed
            }
            if (generation != openGeneration) return CmsOpenAttempt.Stale
            if (resolved == null || resolved.url.isBlank()) {
                lastFailureMessage = "没有拿到播放地址。"
                lastFailureFromResolve = true
                prefetchAround(loaded)
                return CmsOpenAttempt.Failed
            }
            resolved
        } else {
            com.holyvideo.app.plugin.PluginPlayResult(listed.url)
        }
        if (generation != openGeneration) return CmsOpenAttempt.Stale
        val choice = CmsPluginQualityPlan.select(resolvedPlay, selectedPluginQualityId)
        val play = if (choice.url.isBlank() || choice.url == resolvedPlay.url) resolvedPlay else resolvedPlay.copy(url = choice.url)
        val declaredMenu = choice.options.isNotEmpty()
        if (declaredMenu && _ui.value.qualityMode != QualityMode.Auto) {
            playback.selectAuto()
            seenHeights = null
        }
        _ui.update {
            it.copy(
                pluginQualities = choice.options,
                pluginQualityId = choice.selectedId,
                qualityMode = if (declaredMenu) QualityMode.Auto else it.qualityMode,
            )
        }
        val episode = listed.copy(url = play.url)
        if (play.headers.isNotEmpty()) {
            CmsPlayHeaders.remember(play.url, play.headers)
        }
        val key = CmsProgress.key(loaded.catalogId, loaded.vodId, line.name, loaded.episodeIndex)
        val saved = if (positionOverride != null && positionOverride > 0L) {
            positionOverride
        } else if (historyStartMs > 0L) {
            // Opened from local watch history: use its stored position even when
            // "记忆播放进度" is off, including retries that report position 0.
            historyStartMs
        } else if (positionOverride != null) {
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
                showPoster = false,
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
        if (generation != openGeneration) return CmsOpenAttempt.Stale
        // Finish (or briefly wait for) the detail/onPlay head warm before Exo claims
        // the URL. playerTaking cancels an in-flight Range and drops incomplete bytes;
        // the first open then restarts with no spinner speed until the user leaves.
        withContext(Dispatchers.IO) {
            CmsPlayPreheat.kickWarmMedia(
                appContext = getApplication(),
                apiOrigin = loaded.apiOrigin,
                attachSite = loaded.attachSite,
                play = play,
            )
            CmsPlayPreheat.awaitWarmHead(play.url, CmsPlaybackRetry.OPEN_WARM_HEAD_WAIT_MS)
        }
        if (generation != openGeneration) return CmsOpenAttempt.Stale
        try {
            playback.open(episode.url, opening, saved, play.decrypt)
            if (generation != openGeneration) return CmsOpenAttempt.Stale
            playback.setMuted(_ui.value.muted)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (generation != openGeneration) return CmsOpenAttempt.Stale
            lastFailureMessage = error.message ?: "播不了这一集。可以换线路或重试。"
            lastFailureFromResolve = false
            return CmsOpenAttempt.Failed
        }
        if (generation != openGeneration) return CmsOpenAttempt.Stale
        // Neighbor URL resolve + media warm wait for onReady so script lanes
        // stay free for the current open and an early standby prepare.
        armOpenWatchdog(generation)
        return CmsOpenAttempt.Started
    }

    private fun prefetchAround(loaded: CmsPlaybackSession, warmMedia: Boolean = false) {
        if (warmMedia) {
            warmNeighbors(loaded)
        } else {
            resolveNeighbors(loaded)
        }
    }

    /** Resolve neighbor play URLs (ahead/behind defaults) without media warm. */
    private fun resolveNeighbors(loaded: CmsPlaybackSession) {
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        val targets = CmsCencOpenPlan.warmIndices(loaded.episodeIndex, episodes.size)
        if (targets.isEmpty()) return
        resolveJob?.cancel()
        val generation = openGeneration
        resolveJob = viewModelScope.launch(Dispatchers.IO) {
            for (index in targets) {
                if (generation != openGeneration) return@launch
                val episode = episodes.getOrNull(index) ?: continue
                if (loaded.lazyPlayback) {
                    runCatching { resolveLazy(loaded, episode, index) }
                }
            }
        }
    }

    /**
     * Warm neighbor media after the current episode is ready (first frame / buffered).
     * Priority: farther-ahead lower; behind lowest. [CmsCencOpenPlan.warmMediaTargets]
     * skips current+1 (standby owns that open). At most [CmsCencOpenPlan.WARM_CONCURRENCY]
     * downloads run at once; out-of-window jobs are cancelled and their IO stops via cancelIf.
     */
    private fun warmNeighbors(loaded: CmsPlaybackSession) {
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        val window = CmsCencOpenPlan.warmIndices(loaded.episodeIndex, episodes.size)
        val targets = CmsCencOpenPlan.warmMediaTargets(loaded.episodeIndex, episodes.size)
        val windowSet = window.toHashSet()
        for (index in CmsCencOpenPlan.warmOutOfWindow(warmJobs.keys.toList(), windowSet)) {
            warmCancelFlags[index]?.set(true)
            val job = warmJobs.remove(index)
            job?.cancel()
        }
        if (targets.isEmpty()) return
        val generation = openGeneration
        // Enqueue in priority order so the fair warmGate serves closer episodes first.
        for (index in targets) {
            ensureWarmEpisode(loaded, index, generation)
        }
    }

    private fun ensureWarmEpisode(
        loaded: CmsPlaybackSession,
        index: Int,
        generation: Int,
    ) {
        val existing = warmJobs[index]
        if (existing?.isActive == true) return
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        val episode = episodes.getOrNull(index) ?: return
        val cancelFlag = AtomicBoolean(false)
        warmCancelFlags[index] = cancelFlag
        val job = viewModelScope.launch(Dispatchers.IO) {
            var acquired = false
            try {
                while (!warmGate.tryAcquire(50L, TimeUnit.MILLISECONDS)) {
                    if (cancelFlag.get() || !isActive) return@launch
                    val current = session?.episodeIndex ?: return@launch
                    val episodeCount = session
                        ?.lines
                        ?.getOrNull(session?.lineIndex ?: return@launch)
                        ?.episodes
                        ?.size
                        ?: return@launch
                    val stillWanted = CmsCencOpenPlan.warmMediaTargets(current, episodeCount)
                    if (index !in stillWanted) return@launch
                }
                acquired = true
                if (cancelFlag.get() || !isActive) return@launch
                if (generation != openGeneration && index != loaded.episodeIndex) {
                    val current = session?.episodeIndex
                    if (current != index) return@launch
                }
                val resolvedPlay = if (loaded.lazyPlayback) {
                    runCatching { resolveLazy(loaded, episode, index) }.getOrNull()
                } else {
                    episode.url.trim().takeIf { it.isNotEmpty() }?.let {
                        com.holyvideo.app.plugin.PluginPlayResult(url = it)
                    }
                }
                val play = resolvedPlay?.let { CmsPluginQualityPlan.apply(it, selectedPluginQualityId) } ?: return@launch
                if (cancelFlag.get() || CmsPlayPreheat.playerOwns(play.url)) return@launch
                runCatching {
                    warmPlayMedia(loaded, play) {
                        cancelFlag.get() || CmsPlayPreheat.playerOwns(play.url)
                    }
                }
            } finally {
                if (acquired) warmGate.release()
                warmCancelFlags.remove(index, cancelFlag)
            }
        }
        warmJobs[index] = job
        job.invokeOnCompletion { warmJobs.remove(index, job) }
    }

    private fun warmPlayMedia(
        loaded: CmsPlaybackSession,
        play: com.holyvideo.app.plugin.PluginPlayResult,
        cancelIf: () -> Boolean = { false },
    ) {
        CmsPlayPreheat.warmMedia(
            appContext = getApplication(),
            apiOrigin = loaded.apiOrigin,
            attachSite = loaded.attachSite,
            play = play,
            cancelIf = cancelIf,
        )
    }

    private fun scheduleStandby(loaded: CmsPlaybackSession) {
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        val next = loaded.episodeIndex + 1
        if (next !in episodes.indices) {
            standbyEpisode = -1
            standbyPreparing = -1
            publishStandby()
            return
        }
        val standbyState = standbyPlayback.player.playbackState
        if (standbyEpisode == next && (standbyState == Player.STATE_READY || standbyState == Player.STATE_BUFFERING)) return
        // Job may have finished after open() while still waiting for BUFFERING.
        // Do not cancel and re-open — that would drop the in-flight buffer.
        if (standbyPreparing == next) return
        standbyJob?.cancel()
        standbyRetryUsed = false
        val generation = openGeneration
        standbyJob = viewModelScope.launch {
            prepareStandby(loaded, next, generation, reResolve = false)
        }
    }

    /**
     * Open the neighbor player but do not publish [standbyEpisode] until READY.
     * One re-resolve+reopen is allowed when open fails or the player errors.
     */
    private suspend fun prepareStandby(
        loaded: CmsPlaybackSession,
        index: Int,
        generation: Int,
        reResolve: Boolean,
    ) {
        val episodes = loaded.lines.getOrNull(loaded.lineIndex)?.episodes ?: return
        val episode = episodes.getOrNull(index) ?: return
        // Mark the target before resolve so a swipe onto this episode can adopt it.
        standbyPreparing = index
        if (reResolve) forgetResolvedAt(loaded, index)
        val resolvedPlay = if (loaded.lazyPlayback) {
            runCatching { resolveLazy(loaded, episode, index) }.getOrNull()
        } else {
            episode.url.trim().takeIf { it.isNotEmpty() }?.let {
                com.holyvideo.app.plugin.PluginPlayResult(url = it)
            }
        }
        val play = resolvedPlay?.let { CmsPluginQualityPlan.apply(it, selectedPluginQualityId) }
        if (play == null) {
            if (!standbyRetryUsed && loaded.lazyPlayback) {
                standbyRetryUsed = true
                prepareStandby(loaded, index, generation, reResolve = true)
            } else if (standbyPreparing == index) {
                standbyPreparing = -1
            }
            return
        }
        // Foreground openGeneration may have moved (user swiped). Keep preparing
        // when the target is still the on-screen episode or the next one.
        val current = session?.episodeIndex
        if (current == null || !CmsPlaybackRetry.standbyStillWanted(current, index)) {
            if (standbyPreparing == index) standbyPreparing = -1
            return
        }
        val opening = CmsPlaybackOpening.plan(
            sessionOrigin = loaded.apiOrigin,
            plugin = loaded.lazyPlayback,
            siteOrigin = if (loaded.lazyPlayback) graph.repository.plugins.siteOrigin(loaded.catalogId) else "",
            attachSite = loaded.attachSite,
        )
        if (standbyEpisode == index) {
            standbyEpisode = -1
            publishStandby()
        }
        standbyPlayback.autoPlay = false
        standbyPlayback.player.volume = 0f
        try {
            standbyPlayback.open(play.url, opening, 0L, play.decrypt)
            // READY/BUFFERING listener publishes standbyEpisode; may auto-promote.
            publishStandbyIfPrepared()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            standbyPreparing = -1
            if (standbyEpisode == index) {
                standbyEpisode = -1
                publishStandby()
            }
            if (!standbyRetryUsed) {
                standbyRetryUsed = true
                prepareStandby(loaded, index, generation, reResolve = true)
            }
        }
    }

    private fun publishStandbyIfPrepared() {
        val target = standbyPreparing
        if (target < 0) return
        val current = session?.episodeIndex
        if (current == null || !CmsPlaybackRetry.standbyStillWanted(current, target)) {
            standbyPreparing = -1
            if (standbyEpisode == target) {
                standbyEpisode = -1
                publishStandby()
            }
            standbyAdoptPending = false
            return
        }
        val state = standbyPlayback.player.playbackState
        if (state != Player.STATE_READY && state != Player.STATE_BUFFERING) return
        if (standbyEpisode != target) {
            standbyEpisode = target
            publishStandby()
        }
        if (standbyAdoptPending && current == target) {
            standbyAdoptPending = false
            if (promoteStandby(target)) {
                armPromotedWatchdog(openGeneration)
            }
        }
    }

    private fun handleStandbyError() {
        val target = standbyPreparing
        standbyEpisode = -1
        publishStandby()
        if (target < 0) return
        val loaded = session
        if (loaded == null || standbyRetryUsed) {
            standbyPreparing = -1
            return
        }
        standbyRetryUsed = true
        val generation = openGeneration
        standbyJob?.cancel()
        standbyJob = viewModelScope.launch {
            prepareStandby(loaded, target, generation, reResolve = true)
        }
    }

        private fun resetRetryBudget(cancelJob: Boolean) {
        if (cancelJob) {
            retryJob?.cancel()
            retryJob = null
        }
        retryPending = false
        retryAttempts = 0
        retryStartedAt = 0L
        sameAddressFailures = 0
        retryPositionMs = -1L
        retryDropResolved = true
        lastFailureFromResolve = false
    }

    private fun forgetResolved(loaded: CmsPlaybackSession) {
        forgetResolvedAt(loaded, loaded.episodeIndex)
    }

    private fun forgetResolvedAt(loaded: CmsPlaybackSession, index: Int) {
        val line = loaded.lines.getOrNull(loaded.lineIndex) ?: return
        val episode = line.episodes.getOrNull(index) ?: return
        val key = CmsPlayPreheat.key(loaded.catalogId, loaded.vodId, loaded.lineIndex, index, episode.token)
        resolvedPlayback.remove(key)
        CmsPlayPreheat.forget(key)
    }

    /**
     * A failure stays behind the spinner. Re-resolve and reopen until both
     * 5 failed attempts and 15s have passed, then show the last error.
     */
    private fun noteFailure(message: String) {
        lastFailureMessage = message.ifBlank { "播不了这一集。可以换线路或重试。" }
        if (retryStartedAt == 0L) retryStartedAt = SystemClock.elapsedRealtime()
        retryAttempts += 1
    }

    private fun budgetExhausted(): Boolean {
        val elapsed = if (retryStartedAt == 0L) 0L else SystemClock.elapsedRealtime() - retryStartedAt
        return !CmsPlaybackRetry.keepGoing(retryAttempts, elapsed)
    }

    private fun showFinalError() {
        retryJob?.cancel()
        retryJob = null
        cancelOpenWatchdog()
        markWait(CmsWaitEvent.Failed)
        _ui.update { it.copy(error = lastFailureMessage, showPoster = false, ready = true) }
    }

    private fun keepSpinner() {
        markWait(CmsWaitEvent.Open)
        _ui.update { it.copy(error = "", showPoster = false) }
    }

    private fun cancelOpenWatchdog() {
        openWatchdogJob?.cancel()
        openWatchdogJob = null
    }

    private fun armStandbyAdoptTimeout(
        loaded: CmsPlaybackSession,
        index: Int,
        generation: Int,
    ) {
        viewModelScope.launch {
            delay(CmsPlaybackRetry.STANDBY_ADOPT_TIMEOUT_MS)
            if (generation != openGeneration) return@launch
            if (!standbyAdoptPending) return@launch
            if (session?.episodeIndex != index) return@launch
            if (promoteStandby(index)) {
                standbyAdoptPending = false
                armPromotedWatchdog(generation)
                return@launch
            }
            // Still IDLE / not BUFFERING — cold-open without dropping head caches.
            standbyAdoptPending = false
            standbyJob?.cancel()
            standbyPreparing = -1
            standbyEpisode = -1
            publishStandby()
            playback.pause()
            keepSpinner()
            openJob = viewModelScope.launch { openCurrentOrRetry(loaded, generation = generation) }
        }
    }

    private fun armOpenWatchdog(generation: Int) {
        cancelOpenWatchdog()
        openWatchdogJob = viewModelScope.launch {
            var armedPosition = playback.position().coerceAtLeast(0L)
            var armedBuffered = playback.player.bufferedPosition.coerceAtLeast(0L)
            val startedAt = SystemClock.elapsedRealtime()
            var sliceMs = CmsPlaybackRetry.OPEN_WATCHDOG_STALL_MS
            while (true) {
                delay(sliceMs)
                if (generation != openGeneration) return@launch
                val state = playback.player.playbackState
                val position = playback.position().coerceAtLeast(0L)
                val buffered = playback.player.bufferedPosition.coerceAtLeast(0L)
                val now = SystemClock.elapsedRealtime()
                val flowing = CmsTransfer.throughput.perSecond(now) != null
                if (playback.player.isPlaying) return@launch
                if (state == Player.STATE_ENDED) return@launch
                if (state == Player.STATE_READY && !playback.player.playWhenReady) return@launch
                val progressing = CmsPlaybackRetry.watchdogHasProgress(
                    positionMs = position,
                    armedPositionMs = armedPosition,
                    bufferedPositionMs = buffered,
                    armedBufferedPositionMs = armedBuffered,
                    bytesRecentlyFlowing = flowing,
                )
                if (progressing && now - startedAt < CmsPlaybackRetry.OPEN_WATCHDOG_PROGRESS_CAP_MS) {
                    // Data is still arriving / buffer tip moving — do not reopen
                    // and clear the surface; wait another slice from a new baseline.
                    armedPosition = position
                    armedBuffered = buffered
                    sliceMs = CmsPlaybackRetry.OPEN_WATCHDOG_MS
                    continue
                }
                if (!CmsPlaybackRetry.watchdogShouldRetry(
                        playbackState = state,
                        isPlaying = playback.player.isPlaying,
                        playWhenReady = playback.player.playWhenReady,
                        positionMs = position,
                        armedPositionMs = armedPosition,
                        bufferedPositionMs = buffered,
                        armedBufferedPositionMs = armedBuffered,
                        bytesRecentlyFlowing = flowing,
                    )
                ) {
                    return@launch
                }
                retryPositionMs = position
                lastFailureFromResolve = false
                scheduleSilentRetry("播不了这一集。可以换线路或重试。")
                return@launch
            }
        }
    }

    /**
     * Promoted standby often already isPlaying with a short buffered head.
     * Keep watching after promote so a mid-play stall (head drained, no more
     * bytes) still triggers the silent retry — do not bail just because
     * isPlaying was true at promote time.
     */
    private fun armPromotedWatchdog(generation: Int) {
        cancelOpenWatchdog()
        openWatchdogJob = viewModelScope.launch {
            var armedPosition = playback.position().coerceAtLeast(0L)
            var armedBuffered = playback.player.bufferedPosition.coerceAtLeast(0L)
            var sliceMs = CmsPlaybackRetry.OPEN_WATCHDOG_STALL_MS
            var healthyPlaySlices = 0
            while (true) {
                delay(sliceMs)
                if (generation != openGeneration) return@launch
                val state = playback.player.playbackState
                val position = playback.position().coerceAtLeast(0L)
                val buffered = playback.player.bufferedPosition.coerceAtLeast(0L)
                val now = SystemClock.elapsedRealtime()
                val flowing = CmsTransfer.throughput.perSecond(now) != null
                if (state == Player.STATE_ENDED) return@launch
                if (state == Player.STATE_READY && !playback.player.playWhenReady) return@launch
                val progressing = CmsPlaybackRetry.watchdogHasProgress(
                    positionMs = position,
                    armedPositionMs = armedPosition,
                    bufferedPositionMs = buffered,
                    armedBufferedPositionMs = armedBuffered,
                    bytesRecentlyFlowing = flowing,
                )
                if (progressing) {
                    armedPosition = position
                    armedBuffered = buffered
                    sliceMs = CmsPlaybackRetry.OPEN_WATCHDOG_MS
                    if (playback.player.isPlaying) {
                        healthyPlaySlices += 1
                        if (healthyPlaySlices >= 2) return@launch
                    }
                    continue
                }
                // Head drained / open stalled: user wants play but nothing moves.
                if (playback.player.playWhenReady) {
                    retryPositionMs = position
                    lastFailureFromResolve = false
                    scheduleSilentRetry("播不了这一集。可以换线路或重试。")
                }
                return@launch
            }
        }
    }

    /**
     * A failure stays behind the spinner. Re-resolve and reopen until both
     * 5 failed attempts and 15s have passed, then show the last error.
     * The loop owns further attempts so a failure inside [openCurrent] cannot
     * be dropped just because this job is still active.
     */
    private suspend fun openCurrentOrRetry(
        loaded: CmsPlaybackSession,
        positionOverride: Long? = null,
        generation: Int = openGeneration,
    ) {
        when (openCurrent(loaded, positionOverride, generation)) {
            CmsOpenAttempt.Failed -> scheduleSilentRetry(lastFailureMessage)
            CmsOpenAttempt.Started, CmsOpenAttempt.Stale -> Unit
        }
    }

    private fun scheduleSilentRetry(message: String) {
        noteFailure(message)
        val counted = if (lastFailureFromResolve) 0 else sameAddressFailures + 1
        if (!lastFailureFromResolve) {
            sameAddressFailures = counted
        } else {
            sameAddressFailures = 0
        }
        retryDropResolved = CmsPlaybackRetry.shouldReResolve(
            fromResolve = lastFailureFromResolve,
            sameAddressFailures = counted,
            message = message,
        )
        if (budgetExhausted()) {
            retryPending = false
            showFinalError()
            return
        }
        keepSpinner()
        retryPending = true
        ensureRetryLoop()
    }

    private fun ensureRetryLoop() {
        if (retryJob?.isActive == true) return
        val generation = openGeneration
        retryJob = viewModelScope.launch {
            try {
                while (retryPending) {
                    retryPending = false
                    delay(CmsPlaybackRetry.delayMs(retryAttempts))
                    if (generation != openGeneration) return@launch
                    val loaded = session ?: return@launch
                    if (retryDropResolved) {
                        forgetResolved(loaded)
                        sameAddressFailures = 0
                    }
                    val position = retryPositionMs.takeIf { it >= 0L }
                    when (openCurrent(loaded, positionOverride = position, generation = generation)) {
                        CmsOpenAttempt.Stale -> return@launch
                        CmsOpenAttempt.Started -> {
                            // Watchdog armed inside openCurrent. Player errors arrive later.
                        }
                        CmsOpenAttempt.Failed -> {
                            val counted = if (lastFailureFromResolve) 0 else sameAddressFailures + 1
                            if (!lastFailureFromResolve) {
                                sameAddressFailures = counted
                            } else {
                                sameAddressFailures = 0
                            }
                            retryDropResolved = CmsPlaybackRetry.shouldReResolve(
                                fromResolve = lastFailureFromResolve,
                                sameAddressFailures = counted,
                                message = lastFailureMessage,
                            )
                            noteFailure(lastFailureMessage)
                            if (budgetExhausted()) {
                                retryPending = false
                                showFinalError()
                                return@launch
                            }
                            keepSpinner()
                            retryPending = true
                        }
                    }
                }
            } finally {
                if (retryJob === coroutineContext[Job]) retryJob = null
                if (retryPending && generation == openGeneration && !budgetExhausted()) {
                    ensureRetryLoop()
                }
            }
        }
    }

private suspend fun resolveLazy(
        loaded: CmsPlaybackSession,
        episode: CmsEpisode,
        index: Int,
    ): com.holyvideo.app.plugin.PluginPlayResult? {
        val key = CmsPlayPreheat.key(
            loaded.catalogId,
            loaded.vodId,
            loaded.lineIndex,
            index,
            episode.token,
        )
        CmsPlayPreheat.peek(key)?.let {
            resolvedPlayback[key] = it
            return it
        }
        resolvedPlayback[key]?.let { return it }
        return try {
            val play = CmsPlayPreheat.resolveOrRun(key) {
                val result = graph.repository.plugins.resolvePlay(
                    loaded.catalogId,
                    loaded.vodId,
                    episode.token.ifBlank { (index + 1).toString() },
                    loaded.stream,
                )
                result.takeIf { it.url.isNotBlank() }
            }
            if (play != null) {
                resolvedPlayback[key] = play
            }
            play
        } catch (error: Exception) {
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
        seekWait = CmsSeekWait.arm()
        markWait(CmsWaitEvent.Seek)
        playback.seekTo(clamped)
        if (pendingSeekResume) playback.play() else playback.pause()
        _ui.update { it.copy(positionMs = clamped, playing = pendingSeekResume) }
    }

    private fun applyPlaybackSettings(next: PlayerSettings) {
        playbackA.apply(next)
        playbackB.apply(next)
    }

    /** Re-read so a switch changed in settings, or the value stored before this player opened, is the one used. */
    fun reloadPlaybackSettings() {
        viewModelScope.launch {
            val loaded = try {
                graph.settings.readPlayer()
            } catch (_: Exception) {
                return@launch
            }
            settings = loaded
            applyPlaybackSettings(loaded)
        }
    }

    private fun onPlaybackEnded() {
        if (_ui.value.wait == CmsWait.Seeking || _ui.value.wait == CmsWait.Buffering) {
            markWait(CmsWaitEvent.PausedReady)
        }
        viewModelScope.launch {
            settings = try {
                graph.settings.readPlayer()
            } catch (_: Exception) {
                settings
            }
            applyPlaybackSettings(settings)
            finishEnded()
        }
    }

    private fun finishEnded() {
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

    private fun publishStandby() {
        val slot = if (playback === playbackA) 0 else 1
        _ui.update { it.copy(frontSlot = slot, standbyEpisode = standbyEpisode) }
    }

    fun playerForSlot(slot: Int): ExoPlayer = if (slot == 1) playbackB.player else playbackA.player

    private fun publishWindow() {
        if (_ui.value.wait == CmsWait.Opening) return
        val window = playback.window()
        _ui.update { it.copy(durationMs = window.durationMs, seekable = window.seekable, live = window.live) }
    }

    private fun resolveSeekWait(positionMs: Long) {
        val tracker = seekWait ?: return
        if (_ui.value.wait != CmsWait.Seeking) {
            seekWait = null
            return
        }
        val player = playback.player
        val (next, clear) = CmsSeekWait.onSample(
            tracker = tracker,
            positionMs = positionMs,
            active = player.playWhenReady,
            paused = !player.playWhenReady,
            seeking = false,
            ended = player.playbackState == Player.STATE_ENDED,
        )
        seekWait = next
        if (clear) {
            markWait(if (player.playWhenReady) CmsWaitEvent.Playing else CmsWaitEvent.PausedReady)
        }
    }

    private fun markWait(event: CmsWaitEvent) {
        val now = SystemClock.elapsedRealtime()
        _ui.update {
            val next = CmsWaitCue.next(it.wait, event)
            if (next != CmsWait.Seeking) seekWait = null
            if (next == it.wait) it else it.copy(wait = next, waitSinceMs = now)
        }
    }

    /** Player chrome update. Default [showPoster] false; cold switches keep the last frame under a dim overlay instead of the cover. */
    private fun publish(loaded: CmsPlaybackSession, speed: Float, showPoster: Boolean = false) {
        val line = loaded.lines.getOrNull(loaded.lineIndex)
        val episode = line?.episodes?.getOrNull(loaded.episodeIndex)
        _ui.update {
            it.copy(
                ready = true,
                missing = false,
                title = loaded.title,
                episodeTitle = episode?.title.orEmpty(),
                poster = loaded.poster,
                showPoster = showPoster,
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
