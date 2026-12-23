package com.holyvideo.app.cms

import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.catalog.formatClock
import com.holyvideo.app.player.SeekMath
import com.holyvideo.app.shell.MotionPace

/**
 * Layout and gesture numbers for the subscription pages.
 * Page slides use the same [MotionPace] clock as the catalog shell.
 * Content fades use the 220ms import clock. Nothing here talks to a site.
 */
object CmsMotionClock {
    fun pageInMs(): Int = MotionPace.pageTweenMs(320)

    fun pageOutMs(): Int = MotionPace.pageTweenMs(260)

    /** Same 220ms clock as [com.holyvideo.app.ui.compose.importMotionMs]. Scale 0 stays at 0. */
    fun contentMs(scale: Float): Int = if (scale <= 0f) 0 else 220

    fun pressMs(scale: Float): Int = if (scale <= 0f) 0 else MotionPace.tweenMs(120)

    fun panelMs(scale: Float): Int = if (scale <= 0f) 0 else MotionPace.tweenMs(280)
}

/**
 * One poster frame for every source card. The picture is cropped to fill it.
 * A wide still loses the sides. A tall poster loses the top and bottom.
 */
object CmsPosterFrame {
    /** Width / height. 3:4, closer to a poster than a landscape still. */
    const val FRAME_ASPECT = 3f / 4f

    fun crop(imageAspect: Float, frameAspect: Float = FRAME_ASPECT): CmsCrop {
        val image = imageAspect.coerceAtLeast(0.01f)
        val frame = frameAspect.coerceAtLeast(0.01f)
        return when {
            image > frame + 0.001f -> CmsCrop.Horizontal
            image + 0.001f < frame -> CmsCrop.Vertical
            else -> CmsCrop.None
        }
    }
}

enum class CmsCrop { Horizontal, Vertical, None }

/** Episode buttons on a detail page. Four share one row and the row fills the inset. */
object CmsEpisodeGrid {
    const val COLUMNS = 4
}

/**
 * 源首页网格。
 * Adaptive 的列数是 max(1, (可用宽 + 间距) / (最小格宽 + 间距))。
 * 可用宽是窗口减去页面左右 16dp 沟槽。360dp 保持两列，320dp 落到一列。
 */
object CmsSourceGrid {
    const val MIN_CELL_DP = 152
    const val SPACING_DP = 12

    fun contentWidthDp(windowWidthDp: Int, gutterDp: Int): Int {
        return (windowWidthDp - gutterDp * 2).coerceAtLeast(0)
    }

    fun columns(contentWidthDp: Int, spacingDp: Int = SPACING_DP): Int {
        if (contentWidthDp <= 0) return 1
        val denom = MIN_CELL_DP + spacingDp
        if (denom <= 0) return 1
        return ((contentWidthDp + spacingDp) / denom).coerceAtLeast(1)
    }
}

/**
 * 竖屏播放底栏。圆钮热区对齐 [com.holyvideo.app.catalog.PlayerChrome.MIN_BUTTON_DP]。
 * 间距在选集胶囊低于 [EPISODE_FLOOR_DP] 时收到 [NARROW_GAP_DP]。
 */
object CmsTransportMetrics {
    const val BUTTON_DP = com.holyvideo.app.catalog.PlayerChrome.MIN_BUTTON_DP
    const val WIDE_GAP_DP = 10
    const val NARROW_GAP_DP = 6
    const val EPISODE_FLOOR_DP = 96
    const val BUTTONS = 3

    fun gapDp(availableDp: Int): Int {
        if (availableDp <= 0) return NARROW_GAP_DP
        val wide = BUTTON_DP * BUTTONS + WIDE_GAP_DP * BUTTONS + EPISODE_FLOOR_DP
        return if (availableDp >= wide) WIDE_GAP_DP else NARROW_GAP_DP
    }
}

/** Search text is sent only after the reader confirms it. */
object CmsQuery {
    fun confirmed(text: String): String = text.trim()
}

/** Poster copy for a subscription home card. Missing numbers stay blank. */
object CmsPosterCopy {
    fun episodeBadge(remarks: String, playFrom: String = "", playUrl: String = ""): String? {
        val counted = listedCount(playFrom, playUrl)
        if (counted != null) return "全 $counted 集"
        return remarkBadge(remarks)
    }

    fun placeLine(typeName: String, area: String): String {
        return listOf(typeName.trim(), area.trim()).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** Blank and zero scores stay off the card. */
    fun scoreText(raw: String): String? {
        val text = raw.trim().removeSuffix("分").trim()
        if (text.isBlank()) return null
        val number = text.toFloatOrNull()
        if (number != null) {
            if (number <= 0f) return null
            return if (number % 1f == 0f) number.toInt().toString() else String.format(java.util.Locale.US, "%.1f", number)
        }
        return text
    }

    fun scoreLine(raw: String): String? = scoreText(raw)?.let { "${it}分" }

    /** A running time as the site writes it (1:59:38, 12:05) or whole seconds. Anything else stays off the card. */
    fun durationText(raw: String): String? {
        val text = raw.trim()
        if (text.isBlank()) return null
        if (Regex("""^(?:\d{1,2}:)?\d{1,2}:\d{2}$""").matches(text)) return text
        val seconds = text.toLongOrNull()?.takeIf { it in 1L until 100L * 3600L } ?: return null
        val hours = seconds / 3600L
        val minutes = seconds % 3600L / 60L
        val rest = seconds % 60L
        return if (hours > 0L) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, rest)
        } else {
            String.format(java.util.Locale.US, "%d:%02d", minutes, rest)
        }
    }

    fun hitsText(raw: String): String? {
        val text = raw.trim()
        if (text.isBlank()) return null
        val number = text.toLongOrNull() ?: return text
        if (number <= 0L) return null
        if (number < 10_000L) return number.toString()
        val wan = number / 10_000.0
        val shown = if (wan >= 100.0 || wan % 1.0 == 0.0) wan.toLong().toString() else String.format(java.util.Locale.US, "%.1f", wan)
        return "${shown}万"
    }

    /**
     * Score or a real tag replaces the category line.
     * Without either, the card stays on category and area.
     */
    fun metaLine(score: String, tag: String, typeName: String, area: String): String {
        val scored = scoreLine(score)
        val labeled = tagParts(tag).firstOrNull().orEmpty()
        if (scored != null || labeled.isNotBlank()) {
            return listOfNotNull(scored, labeled.ifBlank { null }).joinToString(" · ")
        }
        return placeLine(typeName, area)
    }

    fun tagParts(raw: String): List<String> {
        return raw.split(',', '，', '/', '|', '、')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    fun marks(values: List<String>): List<String> {
        return values.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }

    private fun listedCount(playFrom: String, playUrl: String): Int? {
        if (playFrom.isBlank() && playUrl.isBlank()) return null
        val lines = PlayUrlParser.parse(playFrom, playUrl)
        if (lines.isEmpty()) return null
        val count = lines.maxOf { it.episodes.size }
        return count.takeIf { it > 0 }
    }

    private fun remarkBadge(remarks: String): String? {
        val text = remarks.trim()
        if (text.isBlank()) return null
        val total = Regex("""(?:全|共)\s*(\d+)\s*集""").find(text)
        if (total != null) return "全 ${total.groupValues[1].toInt()} 集"
        val updated = Regex("""更新(?:至|到)\s*第?\s*(\d+)\s*集""").find(text)
        if (updated != null) return "更新至 ${updated.groupValues[1].toInt()} 集"
        val bare = Regex("""^第?\s*(\d+)\s*集$""").find(text)
        if (bare != null) return "全 ${bare.groupValues[1].toInt()} 集"
        val parts = Regex("""^(?:全|共)?\s*(\d+)\s*部$""").find(text) ?: return null
        return "${parts.groupValues[1].toInt()} 部"
    }
}

/**
 * Scroll offset that puts the selected category fully inside the rail,
 * including a margin so the rounded ends are not cut by the clip.
 */
object CmsChipReveal {
    fun offset(
        viewport: Int,
        content: Int,
        chipStart: Int,
        chipWidth: Int,
        current: Int,
        margin: Int = 0,
    ): Int {
        if (viewport <= 0 || chipWidth <= 0) return current.coerceAtLeast(0)
        val max = (content - viewport).coerceAtLeast(0)
        val start = (chipStart - margin.coerceAtLeast(0)).coerceAtLeast(0)
        val end = chipStart + chipWidth + margin.coerceAtLeast(0)
        val next = when {
            start < current -> start
            end > current + viewport -> end - viewport
            else -> current
        }
        return next.coerceIn(0, max)
    }
}

/** Reserved glass-header space so the first frame is not drawn under the bar. */
object CmsSourceInset {
    fun headerSeedDp(statusTopDp: Float, barDp: Float = 64f): Float {
        return statusTopDp.coerceAtLeast(0f) + barDp.coerceAtLeast(0f)
    }
}

data class CmsScrub(
    val active: Boolean = false,
    val originMs: Long = 0L,
    val previewMs: Long = 0L,
    val wasPlaying: Boolean = false,
)

data class CmsScrubResult(
    val scrub: CmsScrub,
    val seekTo: Long?,
    val playing: Boolean,
)

/**
 * Seek-bar drag shared with the import player: follow the finger, snap back
 * on cancel, and do not let the playback clock move the thumb while held.
 */
data class CmsPlaybackWindow(
    val durationMs: Long,
    val seekable: Boolean,
    val live: Boolean,
)

object CmsScrubber {
    val BRASS: Int = 0xFFE7B15A.toInt()

    fun canDrag(durationMs: Long, seekable: Boolean = true): Boolean = seekable && durationMs > 0L

    /** A window with no positive duration, or one that cannot seek, is not a VOD bar. */
    fun playbackWindow(durationMs: Long, seekable: Boolean, live: Boolean): CmsPlaybackWindow {
        val duration = if (durationMs > 0L) durationMs else 0L
        return CmsPlaybackWindow(duration, seekable && duration > 0L, live)
    }

    fun begin(positionMs: Long, durationMs: Long, playing: Boolean, fraction: Float? = null): CmsScrub? {
        if (!canDrag(durationMs)) return null
        val origin = positionMs.coerceIn(0L, durationMs)
        val preview = if (fraction == null) origin else targetMs(fraction, durationMs)
        return CmsScrub(active = true, originMs = origin, previewMs = preview, wasPlaying = playing)
    }

    fun targetMs(fraction: Float, durationMs: Long): Long {
        val max = SeekMath.barMax(durationMs)
        val progress = (fraction.coerceIn(0f, 1f) * max).toInt().coerceIn(0, max)
        return SeekMath.positionMs(progress, max, durationMs)
    }

    fun move(scrub: CmsScrub, fraction: Float, durationMs: Long): CmsScrub {
        if (!scrub.active || !canDrag(durationMs)) return scrub
        return scrub.copy(previewMs = targetMs(fraction, durationMs))
    }

    fun finish(scrub: CmsScrub, commit: Boolean): CmsScrubResult {
        if (!scrub.active) return CmsScrubResult(CmsScrub(), null, scrub.wasPlaying)
        return if (commit) {
            CmsScrubResult(CmsScrub(), scrub.previewMs, scrub.wasPlaying)
        } else {
            CmsScrubResult(CmsScrub(), null, scrub.wasPlaying)
        }
    }

    /** While the finger is down, the thumb stays on the preview. */
    fun shownMs(scrub: CmsScrub, positionMs: Long): Long {
        return if (scrub.active) scrub.previewMs else positionMs
    }

    /** Drop a held scrub when the window is no longer a VOD bar, so the thumb can track again. */
    fun shouldClear(scrub: CmsScrub, durationMs: Long, seekable: Boolean): Boolean {
        return scrub.active && !canDrag(durationMs, seekable)
    }

    fun fraction(shownMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return shownMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat()
    }

    fun label(targetMs: Long, durationMs: Long): String {
        return "${formatClock(targetMs)} / ${formatClock(durationMs)}"
    }

    /** Same inset the import player gives its seek bar: 8dp column plus 12dp thumb padding. */
    const val TRACK_INSET_DP = 20f

    /** Map a finger x onto the inset track. The padding still counts as the end stops. */
    fun trackFraction(xPx: Float, widthPx: Int, insetPx: Float): Float {
        if (widthPx <= 0) return 0f
        val inset = insetPx.coerceAtLeast(0f)
        val inner = (widthPx - 2f * inset).coerceAtLeast(1f)
        return ((xPx - inset) / inner).coerceIn(0f, 1f)
    }

    /** Thumb left edge, so the center sits on the track and the thumb stays on screen. */
    fun thumbStartPx(fraction: Float, widthPx: Int, insetPx: Float, thumbPx: Float): Float {
        if (widthPx <= 0) return 0f
        val inset = insetPx.coerceAtLeast(0f)
        val thumb = thumbPx.coerceAtLeast(0f)
        val inner = (widthPx - 2f * inset).coerceAtLeast(1f)
        val center = inset + fraction.coerceIn(0f, 1f) * inner
        val maxStart = (widthPx - thumb).coerceAtLeast(0f)
        return (center - thumb / 2f).coerceIn(0f, maxStart)
    }
}

/**
 * One line for a title and an episode. The title gives up width first so the
 * episode stays visible. Either side ellipsizes once it has no room left.
 */
object CmsHeadline {
    fun split(availablePx: Int, titlePx: Int, episodePx: Int, gapPx: Int): Pair<Int, Int> {
        val available = availablePx.coerceAtLeast(0)
        val title = titlePx.coerceAtLeast(0)
        val episode = episodePx.coerceAtLeast(0)
        val gap = if (title > 0 && episode > 0) gapPx.coerceAtLeast(0) else 0
        val room = (available - gap).coerceAtLeast(0)
        if (title == 0) return 0 to episode.coerceAtMost(available)
        if (episode == 0) return title.coerceAtMost(available) to 0
        if (title + episode <= room) return title to episode
        val episodeWidth = episode.coerceAtMost(room)
        return (room - episodeWidth).coerceAtLeast(0) to episodeWidth
    }
}

enum class CmsTap { Chrome, Playback }

object CmsPlayerGestures {
    /** One tap toggles chrome. Two taps toggle playback and leave the chrome alone. */
    fun tap(count: Int): CmsTap? = when (count) {
        1 -> CmsTap.Chrome
        2 -> CmsTap.Playback
        else -> null
    }

    fun chromeAfter(visible: Boolean, tap: CmsTap): Boolean = when (tap) {
        CmsTap.Chrome -> !visible
        CmsTap.Playback -> visible
    }

    fun nextSpeed(current: Float, speeds: List<Float>): Float {
        if (speeds.isEmpty()) return current
        val index = speeds.indexOfFirst { it == current }
        val next = if (index < 0) 0 else (index + 1) % speeds.size
        return speeds[next]
    }

    fun speedLabel(speed: Float): String {
        val whole = speed.toInt()
        val text = if (speed == whole.toFloat()) whole.toString() else speed.toString()
        return "${text}x"
    }

    /** "全 N 集" only when the episode list actually has that many entries. */
    fun episodeBarLabel(count: Int): String {
        return if (count > 0) "选集 · 全 $count 集" else "选集"
    }

    /** Detail chips show the episode number. Playback still uses the original title and index. */
    fun episodeChipLabel(index: Int): String = "第${index + 1}集"
}

/**
 * A subscription session opens at 1x.
 * The saved import speed stays where it is. Changing speed while this session
 * is open, including a later episode or line, keeps that choice.
 */
object CmsOpeningSpeed {
    const val RATE = 1f

    fun sessionStart(): Float = RATE

    fun withinSession(current: Float): Float = PlayerSettings.coerceSpeed(current)
}

/**
 * The video surface has to keep the pointer stream.
 * Returning false on the down lets the pager take the later up, so a tap never completes.
 * A vertical drag is still intercepted by the pager.
 */
object CmsVideoTouch {
    fun claimsStream(): Boolean = true
}

/** Vertical episode paging matches the import pager: off when landscape, scrubbing, locked, or there is only one episode. */
object CmsEpisodePagerPolicy {
    fun enabled(landscape: Boolean, scrubbing: Boolean, count: Int, gestures: Boolean): Boolean {
        return gestures && !landscape && !scrubbing && count > 1
    }
}

enum class CmsWait { Off, Opening, Seeking, Buffering }

enum class CmsWaitEvent { Open, Seek, Buffer, Playing, PausedReady, Failed }

/** When the subscription player shows the center spinner / dim. */
object CmsWaitCue {
    const val REBUFFER_GRACE_MS = 400L
    /** Short delay before the ring for open, seek, and rebuffer so brief waits do not flash. */
    const val WAIT_GRACE_MS = 400L
    /** Progress step used to clear a stuck seek wait when playback advances without a playing event. */
    const val SEEK_PROGRESS_MS = 50L

    fun next(current: CmsWait, event: CmsWaitEvent): CmsWait = when (event) {
        CmsWaitEvent.Open -> CmsWait.Opening
        CmsWaitEvent.Seek -> CmsWait.Seeking
        CmsWaitEvent.Failed, CmsWaitEvent.Playing, CmsWaitEvent.PausedReady -> CmsWait.Off
        CmsWaitEvent.Buffer -> when (current) {
            CmsWait.Opening, CmsWait.Seeking -> current
            else -> CmsWait.Buffering
        }
    }

    /**
     * Opening and Seeking dim the retained frame immediately (1.7.210 episode switch).
     * The brass ring itself waits out [WAIT_GRACE_MS] for open, seek, and rebuffer.
     */
    fun dimImmediate(wait: CmsWait): Boolean = wait == CmsWait.Opening || wait == CmsWait.Seeking

    fun visible(wait: CmsWait, elapsedMs: Long, graceMs: Long = WAIT_GRACE_MS): Boolean {
        val elapsed = elapsedMs.coerceAtLeast(0L)
        return when (wait) {
            CmsWait.Off -> false
            CmsWait.Opening, CmsWait.Seeking, CmsWait.Buffering -> elapsed >= graceMs
        }
    }
}

/**
 * After a seek, some players keep waiting without another playing callback even though
 * the clock is advancing (near the end of a clip). Two real advances clear that wait.
 */
object CmsSeekWait {
    data class Tracker(val positionMs: Long? = null, val advanced: Boolean = false)

    fun arm(): Tracker = Tracker()

    fun onSeeking(tracker: Tracker): Tracker = tracker.copy(positionMs = null, advanced = false)

    /**
     * @return updated tracker (null when the wait should clear) and whether to clear.
     */
    fun onSample(
        tracker: Tracker,
        positionMs: Long,
        active: Boolean,
        paused: Boolean,
        seeking: Boolean,
        ended: Boolean,
        stepMs: Long = CmsWaitCue.SEEK_PROGRESS_MS,
    ): Pair<Tracker?, Boolean> {
        if (paused || ended) return tracker to false
        if (!active || seeking) return tracker to false
        val marked = tracker.positionMs
        if (marked == null) return tracker.copy(positionMs = positionMs) to false
        val delta = positionMs - marked
        return when {
            delta >= stepMs -> {
                if (tracker.advanced) null to true
                else tracker.copy(positionMs = positionMs, advanced = true) to false
            }
            delta <= -stepMs -> tracker.copy(positionMs = positionMs, advanced = false) to false
            else -> tracker to false
        }
    }
}

/**
 * Bytes actually read on the subscription channel.
 * The window is short. An empty window stays blank instead of reading 0.
 */
class CmsThroughput {
    private val lock = Any()
    private val samples = ArrayDeque<Sample>()

    fun clear() {
        synchronized(lock) { samples.clear() }
    }

    fun add(bytes: Int, nowMs: Long) {
        if (bytes <= 0) return
        synchronized(lock) {
            samples.addLast(Sample(nowMs, bytes.toLong()))
        }
    }

    fun perSecond(nowMs: Long, windowMs: Long = WINDOW_MS): Long? {
        val window = windowMs.coerceAtLeast(1L)
        val total: Long
        val span: Long
        synchronized(lock) {
            while (samples.isNotEmpty() && samples.first().atMs < nowMs - window) samples.removeFirst()
            if (samples.isEmpty()) return null
            total = samples.sumOf { it.bytes }
            val oldest = samples.first().atMs
            span = (nowMs - oldest).coerceIn(200L, window)
        }
        if (total <= 0L) return null
        return total * 1000L / span
    }

    private data class Sample(val atMs: Long, val bytes: Long)

    companion object {
        const val WINDOW_MS = 1_000L

        fun label(bytesPerSecond: Long?): String? {
            if (bytesPerSecond == null || bytesPerSecond <= 0L) return null
            val kb = bytesPerSecond / 1024.0
            if (kb >= 1024.0) {
                val mb = kb / 1024.0
                return if (mb >= 100.0) "${mb.toLong()} MB/s" else String.format(java.util.Locale.US, "%.1f MB/s", mb)
            }
            return if (kb >= 100.0) "${kb.toLong()} KB/s" else String.format(java.util.Locale.US, "%.1f KB/s", kb)
        }
    }
}

/**
 * Process-wide counter for the live player channel.
 * Head-range / HLS preheat also uses CmsRustls; those reads must not inflate the
 * spinner speed or the open watchdog's "bytes still flowing" check, or a detail
 * warm that outlives [CmsPlayerActivity] launch looks like progress while Exo
 * is still IDLE / starved.
 */
object CmsTransfer {
    val throughput = CmsThroughput()
    private val suppressDepth = ThreadLocal.withInitial { 0 }

    fun note(bytes: Int, nowMs: Long) {
        if ((suppressDepth.get() ?: 0) > 0) return
        throughput.add(bytes, nowMs)
    }

    fun reset() {
        throughput.clear()
    }

    /** Nestable. Warm / preheat callers wrap blocking fetches with this. */
    fun <T> suppressing(block: () -> T): T {
        suppressDepth.set((suppressDepth.get() ?: 0) + 1)
        return try {
            block()
        } finally {
            val next = (suppressDepth.get() ?: 1) - 1
            if (next <= 0) suppressDepth.remove() else suppressDepth.set(next)
        }
    }
}

object CmsQualities {
    const val AUTO = "自动"
    const val EMPTY = "这一集没有多档。"

    fun label(height: Int): String = when {
        height >= 4320 -> "8K"
        height >= 2160 -> "4K"
        height >= 1440 -> "2K"
        height >= 1080 -> "1080P"
        height >= 720 -> "720P"
        height >= 480 -> "480P"
        height > 0 -> "${height}P"
        else -> "清晰度"
    }

    /**
     * Distinct positive heights, highest first.
     * One height, or none, is not a choice: the sheet stays on the empty line.
     * The decoded frame height is not added in to invent a chip.
     */
    fun choices(heights: List<Int>): List<Int> {
        val distinct = heights.filter { it > 0 }.distinct()
        if (distinct.size < 2) return emptyList()
        return distinct.sortedDescending()
    }
}

/** Session picture mode. Auto is the opening state; a lock names one real frame height. */
sealed class QualityMode {
    data object Auto : QualityMode()
    data class Locked(val height: Int) : QualityMode()
}

object QualityLock {
    /**
     * Carry [mode] onto a newly observed set of positive heights.
     * An empty set keeps the lock until the player has settled, so a matching
     * next episode is not dropped during the gap before its tracks arrive.
     * A settled empty set, or no height at or below the lock, returns auto.
     * Otherwise the exact height stays, or the highest height that does not exceed it.
     */
    fun reconcile(mode: QualityMode, heights: List<Int>, tracksReady: Boolean): QualityMode {
        val locked = mode as? QualityMode.Locked ?: return QualityMode.Auto
        val positive = heights.filter { it > 0 }.distinct()
        if (positive.isEmpty()) return if (tracksReady) QualityMode.Auto else mode
        if (locked.height in positive) return QualityMode.Locked(locked.height)
        val lower = positive.filter { it <= locked.height }.maxOrNull()
        return if (lower == null) QualityMode.Auto else QualityMode.Locked(lower)
    }
}

/** Short settle used when the subscription player rotates. Progress runs 0 to 1. */
object CmsTurn {
    fun scale(progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        if (t >= 1f) return 1f
        return 0.88f + 0.12f * t
    }

    fun rotationDeg(progress: Float, toLandscape: Boolean): Float {
        val t = progress.coerceIn(0f, 1f)
        if (t >= 1f) return 0f
        val sweep = if (toLandscape) -16f else 16f
        return sweep * (1f - t)
    }
}

/** Source and playback sheets use the same four corners. The margin keeps them visible. */
object CmsSheetChrome {
    const val RADIUS_DP = 20
    const val MARGIN_DP = 16
}

/** Landscape playback controls share the portrait episode bar's height and gap. */
object CmsLandscapeBarMetrics {
    const val CONTROL_DP = 44
    const val GAP_DP = 10
}

/**
 * A fitted frame leaves the page poster visible around the picture.
 * When showPoster is false, swipe neighbors stay black — no episode poster flash.
 */

/** Pager pages whose surface attachment may change after settled/standby updates. */
object CmsEpisodeAttach {
    fun affected(
        prevSettled: Int,
        settled: Int,
        prevStandby: Int,
        standby: Int,
    ): List<Int> {
        val out = LinkedHashSet<Int>(4)
        if (prevSettled >= 0) out.add(prevSettled)
        if (settled >= 0) out.add(settled)
        if (prevStandby >= 0) out.add(prevStandby)
        if (standby >= 0) out.add(standby)
        return out.toList()
    }

    /**
     * Auto-next / episode-sheet selection updates [episodeIndex] and may promote
     * the standby player before ViewPager2 leaves the old page. Syncing the new
     * frontSlot onto the old settled page reparents a playing SurfaceView; the
     * new page then stays black while audio and the scrubber keep advancing.
     * Manual swipes freeze attachments until idle, so they never hit this path.
     */
    fun canSyncFront(
        pagerIdle: Boolean,
        freezeAttachments: Boolean,
        pagerItem: Int,
        episodeIndex: Int,
    ): Boolean {
        if (!pagerIdle || freezeAttachments) return false
        if (episodeIndex >= 0 && pagerItem != episodeIndex) return false
        return true
    }
}

object CmsPageCover {
    fun shown(showPoster: Boolean, position: Int, settled: Int): Boolean {
        // Adjacent pager pages follow showPoster; do not flash cover while swiping.
        return showPoster
    }
}
