package com.holyvideo.app.ui.compose

import android.graphics.drawable.BitmapDrawable
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.DpSize
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassBottomSheetDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.shell.Appearance
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.holyvideo.app.R
import com.holyvideo.app.catalog.LandscapeStatusBars
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.cms.CmsCommentTime
import com.holyvideo.app.data.CatalogBackgroundStore
import com.holyvideo.app.cms.CmsHeadline
import com.holyvideo.app.plugin.PluginCoverChain
import com.holyvideo.app.plugin.PluginPlayQuality
import com.holyvideo.app.cms.CmsMotionClock
import com.holyvideo.app.cms.CmsWait
import com.holyvideo.app.cms.CmsWaitCue
import com.holyvideo.app.cms.CmsEpisodePagerPolicy
import com.holyvideo.app.cms.CmsEpisodeGrid
import com.holyvideo.app.cms.CmsEpisodeWindows
import com.holyvideo.app.cms.CmsVideoTouch
import com.holyvideo.app.cms.CmsLandscapeBarMetrics
import com.holyvideo.app.cms.CmsTransportMetrics
import com.holyvideo.app.cms.CmsEpisodeAttach
import com.holyvideo.app.cms.CmsPageCover
import com.holyvideo.app.cms.CmsPlayerGestures
import com.holyvideo.app.cms.CmsSheetChrome
import com.holyvideo.app.cms.CmsPlayerViewModel
import com.holyvideo.app.cms.CmsQualities
import com.holyvideo.app.cms.QualityMode
import com.holyvideo.app.cms.CmsScrub
import com.holyvideo.app.cms.CmsScrubber
import com.holyvideo.app.cms.CmsTap
import com.holyvideo.app.cms.CmsTurn
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Latest playback clock shared with the seek bar and its gestures.
 *
 * The fields are snapshot state on purpose. [CmsSeekLive] is remembered once, so
 * its reference never changes; with strong skipping the portrait/landscape
 * chrome and [CmsBrassSeek] would skip recomposition when only the position
 * moved (the bar froze until chrome was toggled). Reading a snapshot field
 * during composition subscribes that scope, so a clock tick recomposes exactly
 * the readers. Gesture code inside pointerInput reads the same fields outside
 * composition and still sees the newest value.
 */
internal class CmsSeekLive {
    var positionMs: Long by mutableLongStateOf(0L)
    var durationMs: Long by mutableLongStateOf(0L)
    var playing: Boolean by mutableStateOf(false)
    var seekable: Boolean by mutableStateOf(false)

    /** Copy the clock from the screen state. Unchanged values do not notify readers. */
    fun sync(positionMs: Long, durationMs: Long, playing: Boolean, seekable: Boolean) {
        this.positionMs = positionMs
        this.durationMs = durationMs
        this.playing = playing
        this.seekable = seekable
    }
}

@Composable
fun CmsPlayerScreen(
    model: CmsPlayerViewModel,
    onBack: () -> Unit,
    onRotate: () -> Unit,
) {
    val state by model.ui.collectAsStateWithLifecycle()
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val motion = CmsMotionClock.contentMs(rememberAnimatorScale())
    val panel = CmsMotionClock.panelMs(rememberAnimatorScale())
    var chrome by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf(CmsScrub()) }
    var linesOpen by remember { mutableStateOf(false) }
    var episodesOpen by remember { mutableStateOf(false) }
    var qualityOpen by remember { mutableStateOf(false) }
    var commentsOpen by remember { mutableStateOf(false) }
    var commentsHeld by remember { mutableStateOf(false) }
    val turn = remember { Animatable(1f) }
    var spun by remember { mutableStateOf(false) }
    val live = remember { CmsSeekLive() }
    LaunchedEffect(state.episodeIndex, state.lineIndex) {
        scrub = CmsScrub()
    }
    LaunchedEffect(state.durationMs, state.seekable, scrub.active) {
        if (CmsScrubber.shouldClear(scrub, state.durationMs, state.seekable)) {
            scrub = CmsScrub()
        }
    }
    live.sync(state.positionMs, state.durationMs, state.playing, state.seekable)
    var waitTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.wait, state.waitSinceMs) {
        if (state.wait == CmsWait.Off) return@LaunchedEffect
        val elapsed = android.os.SystemClock.elapsedRealtime() - state.waitSinceMs
        val remain = CmsWaitCue.WAIT_GRACE_MS - elapsed
        if (remain > 0L) delay(remain)
        waitTick = android.os.SystemClock.elapsedRealtime()
    }
    val waitElapsed = android.os.SystemClock.elapsedRealtime() - state.waitSinceMs
    val canShowWait = state.error.isBlank() && !state.confirmMobile
    // Dim Opening/Seeking at once so episode switches keep covering the last frame (1.7.210).
    val showDim = canShowWait && CmsWaitCue.dimImmediate(state.wait)
    val showWait = canShowWait && waitTick >= 0L && CmsWaitCue.visible(state.wait, waitElapsed)
    LaunchedEffect(state.playing, state.ready, state.wait) {
        while (true) {
            model.refreshClock()
            delay(if (state.wait == CmsWait.Off) 400 else 250)
        }
    }
    LaunchedEffect(landscape) {
        if (!spun) {
            spun = true
            turn.snapTo(1f)
            return@LaunchedEffect
        }
        if (motion == 0) {
            turn.snapTo(1f)
            return@LaunchedEffect
        }
        turn.snapTo(0f)
        turn.animateTo(1f, tween(motion))
    }
    val showChrome = chrome && !locked
    val showSeek = (showChrome || scrub.active) && !locked
    val scrubClock = PlayerChrome.elapsedShown(landscape, scrub.active) && showSeek
    val view = LocalView.current
    val bars = remember { mutableStateOf<LandscapeStatusBars?>(null) }
    val density = LocalDensity.current
    DisposableEffect(landscape) {
        val created = LandscapeStatusBars(view)
        bars.value = created
        created.sync(landscape, playerVisible = true)
        onDispose {
            bars.value = null
            created.sync(landscape = false, playerVisible = false)
            created.dispose()
        }
    }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    LaunchedEffect(statusTop, landscape) {
        bars.value?.onStatusTop(with(density) { statusTop.roundToPx() })
    }
    val insets = if (landscape) {
        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
    } else {
        WindowInsets.safeDrawing
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInteropFilter { event ->
                bars.value?.onTopDown(event, with(density) { 48.dp.roundToPx() })
                false
            }
            .windowInsetsPadding(insets)
            .graphicsLayer {
                val scale = CmsTurn.scale(turn.value)
                scaleX = scale
                scaleY = scale
                rotationZ = CmsTurn.rotationDeg(turn.value, landscape)
            },
    ) {
        if (landscape) {
            CmsLandscape(
                model = model,
                poster = state.poster,
                showPoster = state.showPoster && state.error.isBlank(),
                gestures = !locked,
                title = state.title,
                episode = state.episodeTitle,
                playing = state.playing,
                speed = state.speed,
                speeds = state.speeds,
                showChrome = showChrome,
                showSeek = showSeek,
                scrubClock = scrubClock,
                locked = locked,
                scrub = scrub,
                live = live,
                motion = motion,
                onBack = onBack,
                onScrub = { scrub = it },
                onToggleChrome = { chrome = !chrome },
                onLock = {
                    locked = true
                    chrome = false
                },
                onQuality = { qualityOpen = true },
                onEpisodes = { episodesOpen = true },
                onUnlock = {
                    locked = false
                    chrome = true
                },
                onRotate = onRotate,
                showWait = showWait,
                showDim = showDim,
                rateLabel = state.rateLabel,
            )
        } else {
            CmsPortrait(
                model = model,
                poster = state.poster,
                showPoster = state.showPoster && state.error.isBlank(),
                gestures = !locked,
                title = state.title,
                episode = state.episodeTitle,
                cleartext = state.cleartext,
                showChrome = showChrome,
                showSeek = showSeek,
                scrubClock = scrubClock,
                scrub = scrub,
                live = live,
                motion = motion,
                onBack = onBack,
                onRotate = onRotate,
                onScrub = { scrub = it },
                onToggleChrome = { chrome = !chrome },
                onEpisodes = { episodesOpen = true },
                onMute = { model.toggleMute() },
                onQuality = { qualityOpen = true },
                muted = state.muted,
                episodeCount = state.episodeTitles.size,
                showWait = showWait,
                showDim = showDim,
                rateLabel = state.rateLabel,
                onFavorite = { model.toggleFavorite() },
                onComments = {
                    commentsHeld = true
                    commentsOpen = true
                },
                favorited = state.favorited,
                collectCount = state.collectCount,
                commentCount = state.commentCount,
                commentsSupported = state.commentsSupported,
            )
        }
        if (locked && !landscape) {
            CmsRoundButton(
                {
                    locked = false
                    chrome = true
                },
                Modifier.align(Alignment.CenterStart).padding(16.dp),
            ) {
                CmsGlyph(R.drawable.ic_lock_open, "解锁")
            }
        }
        if (state.error.isNotBlank()) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(com.holyvideo.app.plugin.PluginSiteSignals.displayText(state.error), color = Color.White, style = MiuixTheme.textStyles.body2)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
                    CmsPlayerButton("重试") { model.retry() }
                    CmsPlayerButton("换线路") { linesOpen = true }
                }
            }
        }
        if (state.confirmMobile) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("当前是移动网络", color = Color.White, style = MiuixTheme.textStyles.body1)
                    CmsPlayerButton("继续播放", Modifier.padding(top = 12.dp)) { model.confirmMobile() }
                    CmsPlayerButton("返回", Modifier.padding(top = 4.dp)) { onBack() }
                }
            }
        }
        CmsSheet(linesOpen, panel) {
            CmsChoiceOverlay("线路", state.lineNames, state.lineIndex, { linesOpen = false }) { index ->
                linesOpen = false
                model.selectLine(index)
            }
        }
        CmsSheet(episodesOpen, panel) {
            CmsEpisodeSheet(state.episodeTitles, state.episodeIndex, { episodesOpen = false }) { index ->
                episodesOpen = false
                model.selectEpisode(index)
            }
        }
        CmsSheet(qualityOpen, panel) {
            CmsQualitySheet(
                heights = state.qualities,
                mode = state.qualityMode,
                declared = state.pluginQualities,
                declaredId = state.pluginQualityId,
                onDismiss = { qualityOpen = false },
                onAuto = {
                    qualityOpen = false
                    model.selectAuto()
                },
                onSelect = { height ->
                    qualityOpen = false
                    model.selectQuality(height)
                },
                onSelectDeclared = { id ->
                    qualityOpen = false
                    model.selectPluginQuality(id)
                },
            )
        }
        BackHandler(enabled = commentsOpen || commentsHeld) {
            commentsOpen = false
        }
        if (commentsOpen || commentsHeld) {
            CmsCommentsSheet(
                model = model,
                episodeLabel = state.episodeTitle,
                show = commentsOpen,
                onDismiss = { commentsOpen = false },
                onDismissFinished = {
                    commentsOpen = false
                    commentsHeld = false
                },
            )
        }
    }
}

@Composable
private fun CmsPortrait(
    model: CmsPlayerViewModel,
    poster: String,
    showPoster: Boolean,
    gestures: Boolean,
    title: String,
    episode: String,
    cleartext: Boolean,
    showChrome: Boolean,
    showSeek: Boolean,
    scrubClock: Boolean,
    scrub: CmsScrub,
    live: CmsSeekLive,
    motion: Int,
    onBack: () -> Unit,
    onRotate: () -> Unit,
    onScrub: (CmsScrub) -> Unit,
    onToggleChrome: () -> Unit,
    onEpisodes: () -> Unit,
    onMute: () -> Unit,
    onQuality: () -> Unit,
    muted: Boolean,
    episodeCount: Int,
    showWait: Boolean,
    showDim: Boolean,
    rateLabel: String?,
    onFavorite: () -> Unit,
    onComments: () -> Unit,
    favorited: Boolean,
    collectCount: Long,
    commentCount: Long,
    commentsSupported: Boolean,
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            CmsFade(showChrome, motion) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CmsRoundButton(onBack) { CmsGlyph(R.drawable.ic_back, "返回") }
                    CmsTitleLine(title, episode, Modifier.padding(start = 12.dp).weight(1f))
                }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            CmsVideo(
                model = model,
                poster = poster,
                showPoster = showPoster,
                gestures = gestures,
                landscape = false,
                scrubbing = scrub.active,
                onToggleChrome = onToggleChrome,
                showWait = showWait,
                showDim = showDim,
                rateLabel = rateLabel,
                modifier = Modifier.fillMaxSize(),
            )
            // Overlay clock on the video so the stage does not resize while scrubbing.
            CmsScrubClock(
                CmsScrubber.label(scrub.previewMs, live.durationMs),
                scrubClock,
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = PlayerChrome.PORTRAIT_TIME_GAP_DP.dp),
            )
            CmsFade(
                showChrome && !scrub.active,
                motion,
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = (PlayerChrome.PORTRAIT_TIME_GAP_DP + 10).dp),
            ) {
                CmsSocialRail(
                    favorited = favorited,
                    collectCount = collectCount,
                    commentCount = commentCount,
                    commentsSupported = commentsSupported,
                    onFavorite = onFavorite,
                    onComments = onComments,
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP.dp),
        ) {
            if (cleartext && showChrome && !scrub.active) {
                Text(
                    "明文地址",
                    modifier = Modifier.padding(bottom = 4.dp),
                    color = Color(0xFF8E8E93),
                    style = TextStyle(color = Color(0xFF8E8E93), fontSize = 12.sp),
                    maxLines = 1,
                )
            }
            if (showSeek && live.seekable) {
                CmsBrassSeek(
                    live,
                    scrub,
                    onScrub,
                    onCommit = { target, resume -> model.seekTo(target, resume) },
                )
            } else {
                Spacer(Modifier.height(PlayerChrome.SEEK_BAR_DP.dp))
            }
            Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                CmsFade(showChrome, motion) {
                    CmsTransport(episodeCount, muted, onEpisodes, onMute, onQuality, onRotate)
                }
            }
        }
    }
}

@Composable
private fun CmsLandscape(
    model: CmsPlayerViewModel,
    poster: String,
    showPoster: Boolean,
    gestures: Boolean,
    title: String,
    episode: String,
    playing: Boolean,
    speed: Float,
    speeds: List<Float>,
    showChrome: Boolean,
    showSeek: Boolean,
    scrubClock: Boolean,
    locked: Boolean,
    scrub: CmsScrub,
    live: CmsSeekLive,
    motion: Int,
    onBack: () -> Unit,
    onScrub: (CmsScrub) -> Unit,
    onToggleChrome: () -> Unit,
    onLock: () -> Unit,
    onQuality: () -> Unit,
    onEpisodes: () -> Unit,
    onUnlock: () -> Unit,
    onRotate: () -> Unit,
    showWait: Boolean,
    showDim: Boolean,
    rateLabel: String?,
) {
    Box(Modifier.fillMaxSize()) {
        CmsVideo(
            model = model,
            poster = poster,
            showPoster = showPoster,
            gestures = gestures,
            landscape = true,
            scrubbing = scrub.active,
            onToggleChrome = onToggleChrome,
            showWait = showWait,
            showDim = showDim,
            rateLabel = rateLabel,
            modifier = Modifier.fillMaxSize(),
        )
        CmsFade(showChrome, motion, Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 72.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CmsRoundButton(onBack) { CmsGlyph(R.drawable.ic_back, "返回") }
                CmsTitleLine(title, episode, Modifier.padding(start = 12.dp).weight(1f))
            }
        }
        if (locked || showChrome) {
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CmsRoundButton(if (locked) onUnlock else onLock) {
                    CmsGlyph(if (locked) R.drawable.ic_lock_open else R.drawable.ic_lock, if (locked) "解锁" else "锁定")
                }
                if (!locked && showChrome) {
                    CmsRoundButton(onQuality) { CmsGlyph(R.drawable.ic_quality, "清晰度") }
                }
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = PlayerChrome.SEEK_COLUMN_PADDING_BOTTOM_DP.dp),
        ) {
            CmsScrubClock(
                CmsScrubber.label(scrub.previewMs, live.durationMs),
                scrubClock,
                Modifier.padding(bottom = PlayerChrome.PORTRAIT_TIME_GAP_DP.dp),
            )
            if (showSeek && live.seekable) {
                CmsBrassSeek(
                    live,
                    scrub,
                    onScrub,
                    { target, resume -> model.seekTo(target, resume) },
                )
            } else {
                Spacer(Modifier.height(PlayerChrome.SEEK_BAR_DP.dp))
            }
            CmsFade(showChrome, motion, Modifier.fillMaxWidth()) {
                CmsLandscapeBar(
                    playing = playing,
                    clock = CmsScrubber.label(live.positionMs, live.durationMs),
                    speed = CmsPlayerGestures.speedLabel(speed),
                    onToggle = { model.toggle() },
                    onEpisodes = onEpisodes,
                    onSpeed = { model.setSpeed(CmsPlayerGestures.nextSpeed(speed, speeds)) },
                    onRotate = onRotate,
                )
            }
        }
    }
}

@Composable
private fun CmsVideo(
    model: CmsPlayerViewModel,
    poster: String,
    showPoster: Boolean,
    gestures: Boolean,
    landscape: Boolean,
    scrubbing: Boolean,
    onToggleChrome: () -> Unit,
    showWait: Boolean,
    showDim: Boolean,
    rateLabel: String?,
    modifier: Modifier,
) {
    val playerState by model.ui.collectAsStateWithLifecycle()
    val paging = CmsEpisodePagerPolicy.enabled(
        landscape = landscape,
        scrubbing = scrubbing,
        count = playerState.episodeTitles.size,
        gestures = gestures,
    )
    Box(modifier.background(Color.Black)) {
        CmsEpisodePager(
            model = model,
            count = playerState.episodeTitles.size,
            index = playerState.episodeIndex,
            lineIndex = playerState.lineIndex,
            frontSlot = playerState.frontSlot,
            standbyEpisode = playerState.standbyEpisode,
            paging = paging,
            poster = poster,
            showPoster = showPoster,
            gestures = gestures,
            onToggleChrome = onToggleChrome,
            modifier = Modifier.fillMaxSize(),
        )
        if (showPoster && poster.isNotBlank()) {
            val coverCatalog = model.coverCatalog
            if (coverCatalog.isNotBlank()) {
                PluginCoverBox(coverCatalog, poster, Modifier.fillMaxSize(), ContentScale.Fit)
            } else {
                CmsStill(poster, Modifier.fillMaxSize(), ContentScale.Fit)
            }
        }
        if (showDim || showWait) {
            // Dim Opening/Seeking immediately; the ring waits out WAIT_GRACE_MS.
            // Episode switches keep covering the last frame (1.7.210).
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        if (showWait) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CmsBrassSpinner()
                if (!rateLabel.isNullOrBlank()) {
                    Text(
                        rateLabel,
                        modifier = Modifier.padding(top = 8.dp),
                        color = Color(CmsScrubber.BRASS),
                        style = MiuixTheme.textStyles.footnote1,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun CmsEpisodePager(
    model: CmsPlayerViewModel,
    count: Int,
    index: Int,
    lineIndex: Int,
    frontSlot: Int,
    standbyEpisode: Int,
    paging: Boolean,
    poster: String,
    showPoster: Boolean,
    gestures: Boolean,
    onToggleChrome: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val coverCatalog = model.coverCatalog
    val posterImage = if (coverCatalog.isNotBlank()) rememberPluginBitmap(coverCatalog, poster) else rememberCmsBitmap(poster)
    val gate = remember(model) { CmsPagerGate(model) }
    gate.gestures = gestures
    gate.onToggle = onToggleChrome
    val playerView = remember(context) { cmsPlayerView(context) }
    val standbyView = remember(context) { cmsPlayerView(context) }
    DisposableEffect(playerView, standbyView, model) {
        playerView.player = model.playerForSlot(0)
        standbyView.player = model.playerForSlot(1)
        fun bindSize(view: PlayerView) = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                applyPortraitFill(view, videoSize)
            }
        }
        val frontSize = bindSize(playerView)
        val backSize = bindSize(standbyView)
        playerView.player?.addListener(frontSize)
        standbyView.player?.addListener(backSize)
        onDispose {
            playerView.player?.removeListener(frontSize)
            standbyView.player?.removeListener(backSize)
            playerView.player = null
            standbyView.player = null
            (playerView.parent as? ViewGroup)?.removeView(playerView)
            (standbyView.parent as? ViewGroup)?.removeView(standbyView)
        }
    }
    AndroidView(
        factory = { viewContext ->
            val pages = CmsEpisodePageAdapter(playerView, standbyView, gate)
            ViewPager2(viewContext).apply {
                orientation = ViewPager2.ORIENTATION_VERTICAL
                offscreenPageLimit = 1
                adapter = pages
                val start = index.coerceAtLeast(0)
                pages.settled = start
                if (count > 0) setCurrentItem(start, false)
                (getChildAt(0) as? RecyclerView)?.itemAnimator = null
                val pager = this
                registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageScrollStateChanged(state: Int) {
                        val current = adapter as? CmsEpisodePageAdapter ?: return
                        if (state == ViewPager2.SCROLL_STATE_DRAGGING ||
                            state == ViewPager2.SCROLL_STATE_SETTLING
                        ) {
                            // Keep both prepared surfaces on their pages until the slide ends.
                            // Rebinding here detaches the outgoing surface and leaves a black page.
                            current.freezeAttachments = true
                            if (state == ViewPager2.SCROLL_STATE_SETTLING && current.armed) {
                                model.selectEpisode(currentItem)
                            }
                            return
                        }
                        if (state != ViewPager2.SCROLL_STATE_IDLE) {
                            return
                        }
                        pager.post {
                            val pages = pager.adapter as? CmsEpisodePageAdapter ?: return@post
                            pages.freezeAttachments = false
                            pages.scrolling = false
                            pages.settled = pager.currentItem
                            val stage = model.ui.value
                            pages.frontSlot = stage.frontSlot
                            pages.standbyEpisode = stage.standbyEpisode
                            // Targeted visible-holder sync only. Full notifyDataSetChanged can
                            // detach SurfaceView (API 34+ follows attachment) and flash black.
                            pages.syncVisibleAttachments(pager)
                            if (pages.armed) model.selectEpisode(pager.currentItem)
                            model.onEpisodePagerIdle()
                        }
                    }
                })
            }
        },
        update = { pager ->
            val pages = pager.adapter as? CmsEpisodePageAdapter ?: return@AndroidView
            val bitmap = posterImage?.asAndroidBitmap()
            val posterChanged = pages.poster !== bitmap
            if (posterChanged) pages.poster = bitmap
            if (pages.showPoster != showPoster) {
                pages.showPoster = showPoster
                pages.coverPending = true
            }
            pages.armed = true
            val stageFront = frontSlot
            val stageStandby = standbyEpisode
            pager.isUserInputEnabled = paging
            val safe = if (count <= 0 || index !in 0 until count) -1 else index
            val idle = pager.scrollState == ViewPager2.SCROLL_STATE_IDLE
            val countChanged = pages.count != count
            val lineChanged = pages.line != lineIndex
            if (countChanged) pages.count = count
            if (lineChanged) pages.line = lineIndex
            // Programmatic jumps (auto-next / episode sheet) change episodeIndex
            // before ViewPager2 moves. Sync frontSlot only when the pager already
            // shows that episode; otherwise a promote reparents the playing
            // SurfaceView onto the old page and the new page stays black with audio.
            val canSyncFront = CmsEpisodeAttach.canSyncFront(
                pagerIdle = idle,
                freezeAttachments = pages.freezeAttachments,
                pagerItem = pager.currentItem,
                episodeIndex = safe,
            )
            if (canSyncFront && (pages.frontSlot != stageFront || pages.standbyEpisode != stageStandby)) {
                pages.frontSlot = stageFront
                pages.standbyEpisode = stageStandby
                pages.syncVisibleAttachments(pager)
            }
            if (idle && safe >= 0 && (pager.currentItem != safe || lineChanged)) {
                pages.settled = safe
                pages.frontSlot = stageFront
                pages.standbyEpisode = stageStandby
                pager.setCurrentItem(safe, false)
                // Jump may settle without a scroll callback on some builds; attach
                // on the next frame when idle so the promoted surface lands on the
                // new page instead of staying black.
                pager.post {
                    if (pages.freezeAttachments) return@post
                    if (pager.scrollState != ViewPager2.SCROLL_STATE_IDLE) return@post
                    pages.settled = pager.currentItem
                    val stage = model.ui.value
                    pages.frontSlot = stage.frontSlot
                    pages.standbyEpisode = stage.standbyEpisode
                    pages.syncVisibleAttachments(pager)
                    model.onEpisodePagerIdle()
                }
            }
            val structural = idle && (countChanged || posterChanged || lineChanged)
            if (structural) {
                pages.coverPending = false
                pages.notifyDataSetChanged()
            } else if (pages.coverPending && pages.itemCount > 0) {
                pages.coverPending = false
                pages.notifyItemRangeChanged(0, pages.itemCount, CmsEpisodePageAdapter.COVER)
            }
        },
        modifier = modifier,
        onRelease = { pager -> pager.adapter = null },
    )
}

private class CmsPagerGate(val model: CmsPlayerViewModel) {
    var gestures: Boolean = true
    var onToggle: () -> Unit = {}
}

private class CmsEpisodePageAdapter(
    private val playerView: PlayerView,
    private val standbyView: PlayerView,
    private val gate: CmsPagerGate,
) : RecyclerView.Adapter<CmsEpisodePageAdapter.Holder>() {
    var count: Int = 0
    var settled: Int = 0
    var scrolling: Boolean = false
    var freezeAttachments: Boolean = false
    var frontSlot: Int = 0
    var standbyEpisode: Int = -1
    var armed: Boolean = false
    var line: Int = -1
    var poster: android.graphics.Bitmap? = null
    var showPoster: Boolean = false
    var coverPending: Boolean = false

    companion object {
        const val COVER = "cover"
    }

    override fun getItemCount(): Int = count

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder {
        val root = android.widget.FrameLayout(parent.context)
        root.layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        )
        root.setBackgroundColor(android.graphics.Color.BLACK)
        val image = android.widget.ImageView(parent.context)
        image.layoutParams = android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        )
        image.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        root.addView(image)
        val detector = android.view.GestureDetector(
            parent.context,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDown(event: android.view.MotionEvent): Boolean = true
                override fun onSingleTapConfirmed(event: android.view.MotionEvent): Boolean {
                    if (gate.gestures && CmsPlayerGestures.tap(1) == CmsTap.Chrome) gate.onToggle()
                    return true
                }

                override fun onDoubleTap(event: android.view.MotionEvent): Boolean {
                    if (gate.gestures && CmsPlayerGestures.tap(2) == CmsTap.Playback) gate.model.toggle()
                    return true
                }

                override fun onLongPress(event: android.view.MotionEvent) {
                    if (gate.gestures) gate.model.longPress(true)
                }
            },
        )
        val touch = android.view.View.OnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP ||
                event.actionMasked == android.view.MotionEvent.ACTION_CANCEL
            ) {
                gate.model.longPress(false)
            }
            detector.onTouchEvent(event)
            CmsVideoTouch.claimsStream()
        }
        root.setOnTouchListener(touch)
        return Holder(root, image, touch)
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == COVER }) {
            showCover(holder, position)
            return
        }
        onBindViewHolder(holder, position)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        bindPage(holder, position)
    }

    /**
     * Update cover + PlayerView parents for one page. Used from onBind and from
     * [syncVisibleAttachments] so idle/standby updates never call notifyDataSetChanged.
     */
    private fun bindPage(holder: Holder, position: Int) {
        showCover(holder, position)
        if (freezeAttachments) return
        val front = if (frontSlot == 1) standbyView else playerView
        val back = if (frontSlot == 1) playerView else standbyView
        val attachFront = position == settled
        val attachBack = position == standbyEpisode && standbyEpisode >= 0 && position != settled
        if (attachFront) {
            detachIfHere(back, holder.root)
            attachTo(front, holder)
        } else if (attachBack) {
            detachIfHere(front, holder.root)
            attachTo(back, holder)
        } else {
            detachIfHere(front, holder.root)
            detachIfHere(back, holder.root)
        }
    }

    /** Walk laid-out pager children only; leave off-screen holders for the next onBind. */
    fun syncVisibleAttachments(pager: ViewPager2) {
        if (freezeAttachments) return
        val recycler = pager.getChildAt(0) as? RecyclerView ?: return
        for (index in 0 until recycler.childCount) {
            val child = recycler.getChildAt(index) ?: continue
            val holder = recycler.getChildViewHolder(child) as? Holder ?: continue
            val position = holder.bindingAdapterPosition
            if (position == RecyclerView.NO_POSITION) continue
            bindPage(holder, position)
        }
    }

    private fun attachTo(view: PlayerView, holder: Holder) {
        // Re-assert MATCH_PARENT after reparenting. A WRAP_CONTENT AspectRatio
        // height lands as a top strip with black below (FrameLayout gravity top).
        if (view.parent == holder.root) {
            holdTouch(view, holder.touch)
            return
        }
        view.layoutParams = android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        )
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        holder.root.addView(view)
        holdTouch(view, holder.touch)
    }

    private fun detachIfHere(view: PlayerView, root: android.view.ViewGroup) {
        if (view.parent == root) root.removeView(view)
    }

    private fun showCover(holder: Holder, position: Int) {
        holder.image.setImageBitmap(poster)
        holder.image.visibility = if (CmsPageCover.shown(showPoster, position, settled)) {
            android.view.View.VISIBLE
        } else {
            android.view.View.INVISIBLE
        }
    }

    private fun holdTouch(view: android.view.View, touch: android.view.View.OnTouchListener) {
        view.setOnTouchListener(touch)
        val surface = (view as? PlayerView)?.videoSurfaceView ?: return
        surface.setOnTouchListener(touch)
        surface.isClickable = false
    }

    class Holder(
        val root: android.widget.FrameLayout,
        val image: android.widget.ImageView,
        val touch: android.view.View.OnTouchListener,
    ) : RecyclerView.ViewHolder(root)
}

@Composable
private fun CmsTitleLine(title: String, episode: String, modifier: Modifier = Modifier) {
    val style = MiuixTheme.textStyles.body1
    val gap = 8.dp
    SubcomposeLayout(modifier) { constraints ->
        val max = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        val loose = Constraints(maxWidth = Constraints.Infinity)
        val titleWidth = if (title.isBlank()) 0 else subcompose("title") {
            Text(title, color = Color.White, style = style, maxLines = 1, softWrap = false)
        }.first().measure(loose).width
        val episodeWidth = if (episode.isBlank()) 0 else subcompose("episode") {
            Text(episode, color = Color.White, style = style, maxLines = 1, softWrap = false)
        }.first().measure(loose).width
        val gapPx = if (title.isNotBlank() && episode.isNotBlank()) gap.roundToPx() else 0
        val (titlePx, episodePx) = CmsHeadline.split(max, titleWidth, episodeWidth, gapPx)
        val sample = subcompose("sample") {
            Text(" ", color = Color.White, style = style, maxLines = 1)
        }.first().measure(loose)
        layout(max, sample.height) {
            var x = 0
            if (titlePx > 0) {
                val placed = subcompose("title-fit") {
                    Text(
                        title,
                        color = Color.White,
                        style = style,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }.first().measure(Constraints(maxWidth = titlePx, maxHeight = sample.height))
                placed.placeRelative(0, 0)
                x = titlePx + gapPx
            }
            if (episodePx > 0) {
                val placed = subcompose("episode-fit") {
                    Text(
                        episode,
                        color = Color.White,
                        style = style,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }.first().measure(Constraints(maxWidth = episodePx, maxHeight = sample.height))
                placed.placeRelative(x, 0)
            }
        }
    }
}

@Composable
private fun CmsScrubClock(label: String, visible: Boolean, modifier: Modifier = Modifier) {
    if (!visible) return
    val shadow = Shadow(color = Color.Black.copy(alpha = 0.8f), blurRadius = 8f)
    Text(
        label,
        modifier = modifier.fillMaxWidth(),
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 1,
        style = TextStyle(
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            shadow = shadow,
            textAlign = TextAlign.Center,
        ),
    )
}

@Composable
private fun CmsLandscapeBar(
    playing: Boolean,
    clock: String,
    speed: String,
    onToggle: () -> Unit,
    onEpisodes: () -> Unit,
    onSpeed: () -> Unit,
    onRotate: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(CmsLandscapeBarMetrics.CONTROL_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CmsRoundButton(onToggle) {
            if (playing) CmsPauseMark() else CmsGlyph(R.drawable.ic_play, "播放")
        }
        Text(
            clock,
            modifier = Modifier.padding(start = CmsLandscapeBarMetrics.GAP_DP.dp),
            color = Color.White,
            style = MiuixTheme.textStyles.button,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        Row(
            horizontalArrangement = Arrangement.spacedBy(CmsLandscapeBarMetrics.GAP_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CmsIconChip("选集", onEpisodes) { CmsGlyph(R.drawable.ic_list, "选集") }
            CmsIconChip(speed, onSpeed) { CmsGlyph(R.drawable.ic_speed, "倍速") }
            CmsRoundButton(onRotate) { CmsGlyph(R.drawable.ic_rotate, "竖屏") }
        }
    }
}

@Composable
private fun CmsIconChip(
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Row(
        Modifier
            .height(CmsLandscapeBarMetrics.CONTROL_DP.dp)
            .clip(RoundedCornerShape((CmsLandscapeBarMetrics.CONTROL_DP / 2).dp))
            .background(Color.White.copy(alpha = 0.16f))
            .cmsPressed(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Text(
            label,
            modifier = Modifier.padding(start = 8.dp),
            color = Color.White,
            style = MiuixTheme.textStyles.button,
            maxLines = 1,
        )
    }
}

@Composable
private fun CmsBrassSpinner() {
    val angle by rememberInfiniteTransition(label = "cms-wait").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "cms-wait-angle",
    )
    Canvas(Modifier.size(36.dp)) {
        drawArc(
            color = Color(CmsScrubber.BRASS),
            startAngle = angle,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
            size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun CmsFade(
    visible: Boolean,
    motion: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(motion)),
        exit = fadeOut(tween(motion)),
    ) {
        content()
    }
}

@Composable
private fun CmsBrassSeek(
    live: CmsSeekLive,
    scrub: CmsScrub,
    onScrub: (CmsScrub) -> Unit,
    onCommit: (Long, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = CmsScrubber.shownMs(scrub, live.positionMs)
    val fraction = CmsScrubber.fraction(shown, live.durationMs)
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(PlayerChrome.SEEK_BAR_DP.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!CmsScrubber.canDrag(live.durationMs, live.seekable)) return@awaitEachGesture
                    down.consume()
                    val width = size.width.coerceAtLeast(1)
                    val inset = CmsScrubber.TRACK_INSET_DP.dp.toPx()
                    val fraction = CmsScrubber.trackFraction(down.position.x, width, inset)
                    val started = CmsScrubber.begin(live.positionMs, live.durationMs, live.playing, fraction)
                        ?: return@awaitEachGesture
                    var current = started
                    onScrub(current)
                    val pointer = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointer } ?: run {
                            onScrub(CmsScrubber.finish(current, commit = false).scrub)
                            return@awaitEachGesture
                        }
                        if (change.changedToUpIgnoreConsumed()) {
                            val done = CmsScrubber.finish(current, commit = true)
                            onScrub(done.scrub)
                            done.seekTo?.let { onCommit(it, done.playing) }
                            return@awaitEachGesture
                        }
                        if (!change.pressed) {
                            onScrub(CmsScrubber.finish(current, commit = false).scrub)
                            return@awaitEachGesture
                        }
                        change.consume()
                        val width = size.width.coerceAtLeast(1)
                        val inset = CmsScrubber.TRACK_INSET_DP.dp.toPx()
                        current = CmsScrubber.move(
                            current,
                            CmsScrubber.trackFraction(change.position.x, width, inset),
                            live.durationMs,
                        )
                        onScrub(current)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val widthPx = constraints.maxWidth
        val insetPx = with(density) { CmsScrubber.TRACK_INSET_DP.dp.toPx() }
        val thumbPx = with(density) { 16.dp.toPx() }
        val innerPx = (widthPx - 2f * insetPx).coerceAtLeast(1f)
        val progressPx = fraction.coerceIn(0f, 1f) * innerPx
        val thumbStart = CmsScrubber.thumbStartPx(fraction, widthPx, insetPx, thumbPx)
        Box(
            Modifier
                .padding(horizontal = CmsScrubber.TRACK_INSET_DP.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.35f)),
        )
        Box(
            Modifier
                .padding(start = CmsScrubber.TRACK_INSET_DP.dp)
                .width(with(density) { progressPx.toDp() })
                .height(3.dp)
                .background(Color(CmsScrubber.BRASS)),
        )
        Box(
            Modifier
                .offset { IntOffset(thumbStart.roundToInt(), 0) }
                .size(16.dp)
                .clip(CircleShape)
                .background(Color(CmsScrubber.BRASS)),
        )
    }
}

@Composable
private fun CmsTransport(
    episodeCount: Int,
    muted: Boolean,
    onEpisodes: () -> Unit,
    onMute: () -> Unit,
    onQuality: () -> Unit,
    onRotate: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = CmsTransportMetrics.gapDp(maxWidth.value.toInt()).dp
        val button = CmsTransportMetrics.BUTTON_DP.dp
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            CmsEpisodeBar(episodeCount, onEpisodes, Modifier.weight(1f), height = button)
            CmsRoundButton(onMute, diameter = button) {
                CmsGlyph(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_on, if (muted) "开声" else "静音")
            }
            CmsRoundButton(onQuality, diameter = button) { CmsGlyph(R.drawable.ic_quality, "清晰度") }
            CmsRoundButton(onRotate, diameter = button) { CmsGlyph(R.drawable.ic_rotate, "横屏") }
        }
    }
}

@Composable
private fun CmsEpisodeBar(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = CmsLandscapeBarMetrics.CONTROL_DP.dp,
) {
    Row(
        modifier
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(Color.White.copy(alpha = 0.16f))
            .cmsPressed(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CmsGlyph(R.drawable.ic_list, "选集")
        Text(
            CmsPlayerGestures.episodeBarLabel(count),
            modifier = Modifier.padding(start = 8.dp),
            color = Color.White,
            style = MiuixTheme.textStyles.button,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CmsRoundButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = CmsLandscapeBarMetrics.CONTROL_DP.dp,
    icon: @Composable () -> Unit,
) {
    Box(
        modifier
            .size(diameter)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .cmsPressed(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        icon()
    }
}

@Composable
private fun CmsRoundLabel(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .height(44.dp)
            .widthIn(min = 44.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .cmsPressed(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, style = MiuixTheme.textStyles.footnote2, maxLines = 1)
    }
}

@Composable
private fun CmsGlyph(res: Int, description: String) {
    Image(
        painterResource(res),
        contentDescription = description,
        modifier = Modifier.size(22.dp),
        colorFilter = ColorFilter.tint(Color.White),
    )
}

@Composable
private fun CmsPauseMark() {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(width = 4.dp, height = 14.dp).clip(RoundedCornerShape(1.dp)).background(Color.White))
        Box(Modifier.size(width = 4.dp, height = 14.dp).clip(RoundedCornerShape(1.dp)).background(Color.White))
    }
}

@Composable
private fun CmsPlayerButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        label,
        modifier = modifier.cmsPressed(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        color = Color.White,
        style = MiuixTheme.textStyles.button,
        maxLines = 1,
    )
}

@Composable
private fun cmsSheetCap(): Dp {
    return PortraitSheet.maxHeightDp(LocalConfiguration.current.screenHeightDp).dp
}

private fun Modifier.cmsBottomCard(): Modifier = this
    .fillMaxWidth()
    .padding(
        start = CmsSheetChrome.MARGIN_DP.dp,
        end = CmsSheetChrome.MARGIN_DP.dp,
        bottom = CmsSheetChrome.MARGIN_DP.dp,
    )
    .clip(RoundedCornerShape(CmsSheetChrome.RADIUS_DP.dp))

@Composable
private fun CmsSheet(
    visible: Boolean,
    durationMs: Int,
    content: @Composable () -> Unit,
) {
    val fade = tween<Float>(durationMs)
    val slide = tween<androidx.compose.ui.unit.IntOffset>(durationMs)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(fade) + slideInVertically(slide) { it },
        exit = fadeOut(fade) + slideOutVertically(slide) { it },
    ) {
        content()
    }
}

@Composable
private fun CmsChoiceOverlay(
    title: String,
    labels: List<String>,
    selected: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).cmsPressed(onClick = onDismiss))
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .cmsBottomCard()
                .heightIn(max = cmsSheetCap())
                .background(MiuixTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            ChoiceBlock(title, null, labels, selected, onSelect = onSelect)
        }
    }
}

@Composable
private fun CmsEpisodeSheet(
    labels: List<String>,
    selected: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    val app = LocalContext.current.applicationContext as HolyVideoApp
    val appearance by app.settings.appearance.collectAsStateWithLifecycle(Appearance())
    // Player chrome is forced dark. Episode sheet follows stored appearance like the
    // resource page and comments sheet, so light and dark stay unified.
    HolyTheme(appearance) {
        val colors = MiuixTheme.colorScheme
        val pageColor = GroupedSurface.page(colors)
        val dark = catalogWashDark()
        // Tag-directory capsule palette (CmsPlainTagChip / cmsDirectoryPalette).
        val accent = if (dark) Color(0xFF6FB0FF) else Color(0xFF4A8FE0)
        val accentFill = if (dark) accent.copy(alpha = 0.18f) else Color(0xFFE2EFFD)
        val accentBorder = if (dark) accent.copy(alpha = 0.9f) else Color(0xFF6C9FD6)
        val idleChip = if (dark) Color(0xFF2B2D31) else Color(0xFFF1F2F4)
        // Thin outline shared by the sheet and its close button.
        val hairline = if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f)
        val sheetShape = RoundedCornerShape(CmsSheetChrome.RADIUS_DP.dp)
        var customBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(appearance.customBackground) {
            customBitmap = if (appearance.customBackground) {
                withContext(Dispatchers.IO) { CatalogBackgroundStore.load(app) }
            } else {
                null
            }
        }
        val wash = CatalogWashPaint(
            image = customBitmap,
            photo = appearance.backgroundOpacity / 100f,
        )
        val barePage = appearance.customBackground
        val ranges = CmsEpisodeWindows.ranges(labels.size)
        var windowIndex by remember(selected, labels.size) {
            mutableIntStateOf(CmsEpisodeWindows.indexFor(selected, labels.size))
        }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).cmsPressed(onClick = onDismiss))
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .cmsBottomCard()
                    .heightIn(max = cmsSheetCap())
                    .clip(sheetShape)
                    .border(1.dp, hairline, sheetShape),
            ) {
                // Same plate as the resource page: CatalogWash (+ page glass when available).
                // matchParentSize: the plate follows the content height instead of
                // stretching the sheet to cmsSheetCap().
                Box(Modifier.matchParentSize().clip(sheetShape)) {
                    EpisodeResourcePagePlate(wash = wash, barePage = barePage, fallback = pageColor)
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("分集", color = colors.onSurface, style = MiuixTheme.textStyles.body1)
                    Spacer(Modifier.weight(1f))
                    CmsEpisodeCloseButton(hairline = hairline, onClick = onDismiss)
                }
                if (ranges.size > 1) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 8.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ranges.forEachIndexed { index, range ->
                            CmsPlayerTagCapsule(
                                label = CmsEpisodeWindows.label(range),
                                selected = index == windowIndex,
                                dark = dark,
                                accent = accent,
                                accentFill = accentFill,
                                accentBorder = accentBorder,
                                idleChip = idleChip,
                                onClick = { windowIndex = index },
                            )
                        }
                    }
                }
                // Always one 20-episode window, four columns.
                val active = ranges.getOrNull(windowIndex) ?: ranges.firstOrNull()
                val span = active ?: (0 until labels.size)
                val rowCount = (span.count() + CmsEpisodeGrid.COLUMNS - 1) / CmsEpisodeGrid.COLUMNS
                repeat(rowCount) { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        repeat(CmsEpisodeGrid.COLUMNS) { column ->
                            val episodeIndex = span.first + row * CmsEpisodeGrid.COLUMNS + column
                            if (episodeIndex <= span.last) {
                                CmsPlayerTagCapsule(
                                    label = CmsPlayerGestures.episodeChipLabel(episodeIndex),
                                    selected = episodeIndex == selected,
                                    dark = dark,
                                    accent = accent,
                                    accentFill = accentFill,
                                    accentBorder = accentBorder,
                                    idleChip = idleChip,
                                    modifier = Modifier.weight(1f),
                                    fill = true,
                                    onClick = { onSelect(episodeIndex) },
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

/** Close (x) for the episode sheet: resource-page plate fill with a thin outline. */
@Composable
private fun CmsEpisodeCloseButton(hairline: Color, onClick: () -> Unit) {
    val ink = MiuixTheme.colorScheme.onSurface
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .cmsPressed(onClick = onClick)
            .border(1.dp, hairline, CircleShape)
            .semantics { contentDescription = "关闭" },
        contentAlignment = Alignment.Center,
    ) {
        // No fill: the sheet's resource-page plate shows through, so the button
        // keeps the same background, including a custom background image.
        Canvas(Modifier.size(12.dp)) {
            val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            drawLine(ink, Offset(0f, 0f), Offset(size.width, size.height), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(ink, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
    }
}

/** Resource-page plate for the episode sheet: wash, then page glass when the shader exists. */
@Composable
private fun EpisodeResourcePagePlate(
    wash: CatalogWashPaint,
    barePage: Boolean,
    fallback: Color,
) {
    if (barePage) {
        CatalogWash(image = wash.image, photo = wash.photo)
        return
    }
    if (!isRuntimeShaderSupported()) {
        Box(Modifier.fillMaxSize().background(fallback))
        return
    }
    val washBackdrop = rememberLayerBackdrop()
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 0f }
            .layerBackdrop(washBackdrop),
    ) {
        CatalogWash(image = wash.image, photo = wash.photo)
    }
    Box(Modifier.fillMaxSize().catalogPageGlass(washBackdrop))
}

@Composable
private fun CmsPlayerTagCapsule(
    label: String,
    selected: Boolean,
    dark: Boolean,
    accent: Color,
    accentFill: Color,
    accentBorder: Color,
    idleChip: Color,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val active = selected || pressed
    val shape = CircleShape
    val shell = if (active) {
        Modifier
            .clip(shape)
            .background(accentFill)
            .border(1.5.dp, accentBorder, shape)
    } else if (dark) {
        Modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
    } else {
        Modifier.clip(shape).background(idleChip)
    }
    Box(
        modifier
            .heightIn(min = if (fill) 48.dp else 40.dp)
            .then(shell)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (fill) 8.dp else 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (active) accent else MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.button,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CmsQualitySheet(
    heights: List<Int>,
    mode: QualityMode,
    declared: List<PluginPlayQuality> = emptyList(),
    declaredId: String = "",
    onDismiss: () -> Unit,
    onAuto: () -> Unit,
    onSelect: (Int) -> Unit,
    onSelectDeclared: (String) -> Unit = {},
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).cmsPressed(onClick = onDismiss))
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .cmsBottomCard()
                .heightIn(max = cmsSheetCap())
                .background(MiuixTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text("清晰度", color = MiuixTheme.colorScheme.onSurface, style = MiuixTheme.textStyles.body1)
            if (declared.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    declared.forEach { quality ->
                        CmsEpisodeChip(
                            quality.label.ifBlank { quality.id },
                            cleartext = false,
                            selected = quality.id == declaredId,
                        ) { onSelectDeclared(quality.id) }
                    }
                }
            } else if (heights.isEmpty()) {
                Text(
                    CmsQualities.EMPTY,
                    modifier = Modifier.padding(top = 12.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CmsEpisodeChip(
                        CmsQualities.AUTO,
                        cleartext = false,
                        selected = mode is QualityMode.Auto,
                    ) { onAuto() }
                    heights.forEach { height ->
                        val selected = mode is QualityMode.Locked && mode.height == height
                        CmsEpisodeChip(CmsQualities.label(height), cleartext = false, selected = selected) {
                            onSelect(height)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberCmsBitmap(
    url: String,
    bytes: (suspend (String) -> ByteArray?)? = null,
    onFailed: () -> Unit = {},
): ImageBitmap? = rememberCmsBitmap(listOf(url), bytes, onFailed)

@Composable
internal fun rememberCmsBitmap(
    urls: List<String>,
    bytes: (suspend (String) -> ByteArray?)? = null,
    onFailed: () -> Unit = {},
    size: Pair<Int, Int> = 720 to 720,
): ImageBitmap? {
    val context = LocalContext.current
    var image by remember(urls, bytes != null, size) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(urls, bytes != null, size) {
        val ready = urls.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (ready.isEmpty()) {
            image = null
            return@LaunchedEffect
        }
        val bitmap = PluginCoverChain.first(ready) { url ->
            val decoded = bytes?.invoke(url)
            if (decoded != null && decoded.isNotEmpty()) {
                val direct = android.graphics.BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
                if (direct != null && direct.width > 0 && direct.height > 0) return@first direct.asImageBitmap()
            }
            val result = SingletonImageLoader.get(context).execute(
                ImageRequest.Builder(context).data(url).size(size.first, size.second).allowHardware(false).build(),
            )
            val painted = (result.image?.asDrawable(context.resources) as? BitmapDrawable)?.bitmap
            painted?.takeIf { it.width > 0 && it.height > 0 }?.asImageBitmap()
        }
        image = bitmap
        if (bitmap == null) onFailed()
    }
    return image
}

@Composable
internal fun CmsStill(urls: List<String>, modifier: Modifier, scale: ContentScale = ContentScale.Fit) {
    val current = rememberCmsBitmap(urls)
    if (current != null) {
        Image(
            current,
            contentDescription = null,
            modifier = modifier,
            contentScale = scale,
            alignment = Alignment.Center,
        )
    }
}

@Composable
internal fun CmsStill(url: String, modifier: Modifier, scale: ContentScale = ContentScale.Fit) {
    CmsStill(listOf(url), modifier, scale)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun cmsPlayerView(context: android.content.Context): PlayerView {
    return PlayerView(context).apply {
        useController = false
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        // true: cold episode switches keep the last frame until the next first frame
        // instead of closing the shutter to black. A dim+spinner overlay covers the
        // stale picture while the new title is already showing.
        setKeepContentOnPlayerReset(true)
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun applyPortraitFill(view: PlayerView, videoSize: androidx.media3.common.VideoSize) {
    val rotated = videoSize.unappliedRotationDegrees == 90 || videoSize.unappliedRotationDegrees == 270
    val width = if (rotated) videoSize.height else videoSize.width
    val height = if (rotated) videoSize.width else videoSize.height
    if (width <= 0 || height <= 0) return
    view.resizeMode = if (height > width) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    } else {
        AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
}

@Composable
private fun CmsSocialRail(
    favorited: Boolean,
    collectCount: Long,
    commentCount: Long,
    commentsSupported: Boolean,
    onFavorite: () -> Unit,
    onComments: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CmsSocialAction(
            icon = if (favorited) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
            label = com.holyvideo.app.cms.DramaProgressLabel.formatCount(collectCount),
            description = if (favorited) "取消收藏" else "收藏",
            tint = if (favorited) Color(0xFFFFD60A) else Color.White,
            onClick = onFavorite,
        )
        if (commentsSupported) {
            CmsSocialAction(
                icon = R.drawable.ic_comment,
                label = com.holyvideo.app.cms.DramaProgressLabel.formatCount(commentCount),
                description = "评论",
                tint = Color.White,
                onClick = onComments,
            )
        }
    }
}

@Composable
private fun CmsSocialAction(
    icon: Int,
    label: String?,
    description: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painterResource(icon),
            contentDescription = description,
            modifier = Modifier
                .size(28.dp)
                .cmsPressed(onClick = onClick),
            colorFilter = ColorFilter.tint(tint),
        )
        if (label != null) {
            Text(
                label,
                color = Color.White,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 11.sp,
                    shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 1f), 2f),
                ),
                maxLines = 1,
            )
        }
    }
}

/** Keep the first occurrence of each comment id when later pages repeat one. */
private fun appendUniqueComments(
    existing: List<com.holyvideo.app.cms.CmsComment>,
    incoming: List<com.holyvideo.app.cms.CmsComment>,
): List<com.holyvideo.app.cms.CmsComment> {
    if (incoming.isEmpty()) return existing
    val seen = LinkedHashSet<String>()
    existing.forEach { comment ->
        val id = comment.id.trim()
        if (id.isNotEmpty()) seen += id
    }
    val out = ArrayList<com.holyvideo.app.cms.CmsComment>(existing.size + incoming.size)
    out.addAll(existing)
    incoming.forEach { comment ->
        val id = comment.id.trim()
        if (id.isEmpty() || id !in seen) {
            if (id.isNotEmpty()) seen += id
            out += comment
        }
    }
    return out
}

@Composable
private fun CmsCommentsSheet(
    model: CmsPlayerViewModel,
    episodeLabel: String,
    show: Boolean,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as HolyVideoApp
    val appearance by app.settings.appearance.collectAsStateWithLifecycle(Appearance())
    var page by remember { mutableStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var items by remember { mutableStateOf(listOf<com.holyvideo.app.cms.CmsComment>()) }
    var total by remember { mutableStateOf(0) }
    var pages by remember { mutableStateOf(1) }
    var enterDone by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val catalogId = model.ui.value.catalogId
    val animatorScale = rememberAnimatorScale()
    val openMs = CmsMotionClock.panelMs(animatorScale)

    // Load in the background as soon as the host is held. Do not gate the sheet
    // open on the network — the enter slide must start on the tap.
    LaunchedEffect(Unit) {
        loading = true
        error = ""
        val result = model.loadComments(1)
        loading = false
        if (result == null) {
            if (items.isEmpty()) error = "暂时读不到评论。"
            return@LaunchedEffect
        }
        items = result.items
        total = result.total
        pages = result.pages.coerceAtLeast(1)
    }

    // Reveal list only after the open slide settles. Animator scale 0 finishes now.
    // Keep enterDone true while closing so the exit slide still shows the list.
    LaunchedEffect(show, openMs) {
        if (!show) return@LaunchedEffect
        enterDone = false
        if (openMs <= 0) {
            enterDone = true
        } else {
            delay(openMs.toLong() + 48L)
            if (show) enterDone = true
        }
    }

    // Later pages only while shown. Never clear [items] on dismiss.
    LaunchedEffect(page, show) {
        if (page <= 1 || !show) return@LaunchedEffect
        loading = true
        val result = model.loadComments(page)
        loading = false
        if (result == null) return@LaunchedEffect
        items = appendUniqueComments(items, result.items)
        total = result.total
        pages = result.pages.coerceAtLeast(1)
    }
    LaunchedEffect(listState, items.size, page, pages, loading, show, enterDone) {
        if (!show || !enterDone) return@LaunchedEffect
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { last ->
                if (!loading && page < pages && last >= items.size - 3 && items.isNotEmpty()) {
                    page += 1
                }
            }
    }

    // Player chrome is forced dark. Comments follow the stored appearance, like the
    // resource page, so light and dark match the catalog shell.
    HolyTheme(appearance) {
        val colors = MiuixTheme.colorScheme
        val styles = MiuixTheme.textStyles
        // Same solid the resource page uses when page glass is unavailable.
        val pageColor = GroupedSurface.page(colors)
        var customBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(appearance.customBackground) {
            customBitmap = if (appearance.customBackground) {
                withContext(Dispatchers.IO) { CatalogBackgroundStore.load(app) }
            } else {
                null
            }
        }
        val wash = CatalogWashPaint(
            image = customBitmap,
            photo = appearance.backgroundOpacity / 100f,
        )
        val barePage = appearance.customBackground
        val sheetBackdrop = rememberCommentSheetBackdrop()
        val title = buildString {
            append("评论")
            if (total > 0) {
                append(" ")
                append(total)
            }
            if (episodeLabel.isNotBlank()) {
                append(" · ")
                append(episodeLabel)
            }
        }
        val navigationOwner = rememberNavigationEventDispatcherOwner(parent = null)
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides navigationOwner) {
            Box(Modifier.fillMaxSize()) {
                // Rebuild the resource-page plate off-screen, then let the sheet glass
                // sample it: CatalogWash (+ page glass when not a custom bare page).
                if (sheetBackdrop != null) {
                    CommentResourcePageRecording(
                        sheetBackdrop = sheetBackdrop,
                        wash = wash,
                        barePage = barePage,
                    )
                }
                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                ) { _ ->
                    GlassBottomSheet(
                        onDismissRequest = onDismiss,
                        show = show,
                        backdrop = sheetBackdrop,
                        progressiveBlur = false,
                        insideMargin = DpSize(16.dp, 0.dp),
                        material = GlassBottomSheetDefaults.material(),
                        stroke = GlassBottomSheetDefaults.stroke(),
                        // Resource page fallback is GroupedSurface.page, not the wash edge tone.
                        containerColor = pageColor,
                        title = title,
                        onDismissFinished = onDismissFinished,
                        endAction = {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(colors.surfaceContainer)
                                    .cmsPressed(onClick = onDismiss),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("×", color = colors.onSurfaceVariantSummary, style = styles.title3)
                            }
                        },
                    ) { _ ->
                        val maxList = (LocalConfiguration.current.screenHeightDp * 0.62f).dp
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(maxList)
                                .navigationBarsPadding(),
                        ) {
                            // During the open slide keep one stable placeholder. Even if
                            // comments already arrived, do not mount the list until enterDone.
                            val showList = enterDone && items.isNotEmpty()
                            when {
                                showList -> {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        itemsIndexed(items, key = { index, comment ->
                                            "comment-" + index + "-" + comment.id.ifBlank { comment.nickname }
                                        }) { index, comment ->
                                            CmsCommentRow(catalogId = catalogId, comment = comment)
                                            if (index < items.lastIndex) {
                                                Hairline()
                                            }
                                        }
                                        if (loading) {
                                            item("loading-more") {
                                                Box(
                                                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text("加载中…", color = colors.onSurfaceVariantSummary, style = styles.footnote1)
                                                }
                                            }
                                        }
                                        item("tail-space") { Spacer(Modifier.height(12.dp)) }
                                    }
                                }
                                !enterDone || loading -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text("加载中…", color = colors.onSurfaceVariantSummary, style = styles.body2)
                                    }
                                }
                                error.isNotBlank() -> {
                                    Text(
                                        error,
                                        color = colors.onSurfaceVariantSummary,
                                        style = styles.body2,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                                    )
                                }
                                else -> {
                                    Text(
                                        "这一集还没有评论。",
                                        color = colors.onSurfaceVariantSummary,
                                        style = styles.body2,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Off-screen recording that matches [PagePlate] on the resource page.
 *
 * Default: shell wash under [catalogPageGlass], then the sheet samples that frosted
 * page. Custom background ([barePage]): resource pages paint [CatalogWash] only, so
 * the sheet samples that wash. Without a runtime shader the sheet uses
 * [GroupedSurface.page] via containerColor and skips this recording.
 */
@Composable
private fun CommentResourcePageRecording(
    sheetBackdrop: LayerBackdrop,
    wash: CatalogWashPaint,
    barePage: Boolean,
) {
    val washBackdrop = rememberLayerBackdrop()
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 0f }
            .layerBackdrop(washBackdrop),
    ) {
        CatalogWash(image = wash.image, photo = wash.photo)
    }
    if (barePage) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0f }
                .layerBackdrop(sheetBackdrop),
        ) {
            CatalogWash(image = wash.image, photo = wash.photo)
        }
    } else {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0f }
                .layerBackdrop(sheetBackdrop)
                .catalogPageGlass(washBackdrop),
        )
    }
}

@Composable
private fun rememberCommentSheetBackdrop(): LayerBackdrop? {
    if (!isRuntimeShaderSupported()) return null
    return rememberLayerBackdrop()
}

@Composable
private fun CmsCommentRow(
    catalogId: String,
    comment: com.holyvideo.app.cms.CmsComment,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        CmsCommentAvatar(catalogId = catalogId, nickname = comment.nickname, avatar = comment.avatar)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    comment.nickname.ifBlank { "用户" },
                    color = colors.onSurface,
                    style = styles.body1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val timeLabel = CmsCommentTime.display(comment.time)
                if (timeLabel.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        timeLabel,
                        color = colors.onSurfaceVariantSummary,
                        style = styles.footnote2,
                        maxLines = 1,
                    )
                }
            }
            Text(
                comment.text,
                color = colors.onSurface,
                style = styles.body2,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (comment.likeCount > 0) {
                Text(
                    "♡ " + comment.likeCount,
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote2,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun CmsCommentAvatar(
    catalogId: String,
    nickname: String,
    avatar: String,
) {
    val glyph = nickname.trim().firstOrNull()?.toString() ?: "?"
    val tint = commentAvatarColor(nickname)
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(tint),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = if (catalogId.isNotBlank() && avatar.isNotBlank()) {
            rememberPluginBitmap(catalogId, avatar)
        } else {
            null
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(glyph, color = Color.White, style = MiuixTheme.textStyles.body1)
        }
    }
}

private fun commentAvatarColor(seed: String): Color {
    val palette = listOf(
        Color(0xFF7C4DFF),
        Color(0xFF5C6BC0),
        Color(0xFF26A69A),
        Color(0xFFEF5350),
        Color(0xFFFFA726),
        Color(0xFF42A5F5),
        Color(0xFFAB47BC),
        Color(0xFF66BB6A),
    )
    if (seed.isBlank()) return palette[0]
    var hash = 0
    for (ch in seed) hash = hash * 31 + ch.code
    return palette[kotlin.math.abs(hash) % palette.size]
}
