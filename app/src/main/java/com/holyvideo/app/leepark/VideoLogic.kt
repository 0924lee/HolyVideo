package com.holyvideo.app.leepark

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToLong

/** 视频舞台手势（对齐旧 video_gestures.dart VideoGestureSession）：横向快进、左/右三分之一亮度/音量。 */
enum class VideoGestureAction { SEEK, BRIGHTNESS, VOLUME }

class VideoGestureSession(
    val start: Offset,
    val width: Float,
    val height: Float,
    val startPositionMs: Long,
    val durationMs: Long,
    val startBrightness: Float,
    val startVolume: Float,
    val live: Boolean = false,
) {
    var action: VideoGestureAction? = null
        private set
    var positionMs: Long = startPositionMs.coerceAtLeast(0L)
        private set
    var brightness: Float = startBrightness.coerceIn(0f, 1f)
        private set
    var volume: Float = startVolume.coerceIn(0f, 1f)
        private set

    fun update(point: Offset): VideoGestureAction? {
        val dx = point.x - start.x
        val dy = point.y - start.y
        if (action == null) {
            if (hypot(dx.toDouble(), dy.toDouble()) < 12.0) return null
            if (start.y < 16f || start.y >= height - 48f) return null
            action = when {
                abs(dx) > abs(dy) -> if (live) null else VideoGestureAction.SEEK
                start.x < width / 3f -> VideoGestureAction.BRIGHTNESS
                start.x > width * 2f / 3f -> VideoGestureAction.VOLUME
                else -> null
            }
            if (action == null) return null
        }
        when (action!!) {
            VideoGestureAction.SEEK -> {
                if (width <= 0f || durationMs <= 0L) {
                    positionMs = 0L
                } else {
                    val span = durationMs.coerceIn(0L, 120_000L).toFloat()
                    val target = startPositionMs + dx / width * span
                    positionMs = target.roundToLong().coerceIn(0L, durationMs)
                }
            }
            VideoGestureAction.BRIGHTNESS ->
                if (height > 0f) brightness = (startBrightness - dy / height).coerceIn(0f, 1f)
            VideoGestureAction.VOLUME ->
                if (height > 0f) volume = (startVolume - dy / height).coerceIn(0f, 1f)
        }
        return action
    }
}

object VideoPlaybackLogic {
    const val SEEK_STEP_MS = 10_000L
    const val DOUBLE_TAP_SEEK_MS = 5_000L

    /** 双击左右 20% 区域快退/快进 5 秒；中间区域返回 null（播放/暂停）。直播禁用快进。 */
    fun doubleTapSeekMs(xFraction: Float, live: Boolean): Long? {
        if (live) return null
        return when {
            xFraction <= 0.2f -> -DOUBLE_TAP_SEEK_MS
            xFraction >= 0.8f -> DOUBLE_TAP_SEEK_MS
            else -> null
        }
    }

    fun seekBy(currentMs: Long, deltaMs: Long, durationMs: Long): Long =
        (currentMs + deltaMs).coerceIn(0L, durationMs.coerceAtLeast(0L))

    /** 尝试线路顺序：当前所选 → 首选线路 → 其余线路（用于线路解析失败自动回退）。 */
    fun orderedLineIndexes(selected: Int, preferred: Int, count: Int): List<Int> {
        if (count <= 0) return emptyList()
        val out = LinkedHashSet<Int>()
        if (selected in 0 until count) out.add(selected)
        if (preferred in 0 until count) out.add(preferred)
        for (i in 0 until count) out.add(i)
        return out.toList()
    }

    val danmakuAreas: List<Pair<String, String>> = listOf(
        "topQuarter" to "上方四分之一",
        "topHalf" to "上半屏",
        "bottomHalf" to "下半屏",
        "full" to "全屏",
    )

    fun danmakuAreaLabel(area: String): String =
        danmakuAreas.firstOrNull { it.first == area }?.second ?: "上半屏"

    fun itemDownloadBadge(chapterId: String, completed: Collection<String>, queued: Collection<String>): String? = when {
        chapterId in completed -> "已下载"
        chapterId in queued -> "未完成"
        else -> null
    }

    /** 硬件键盘按键映射（对应旧 video_player_input.dart）。 */
    enum class KeyAction { PLAY_PAUSE, SEEK_BACK, SEEK_FORWARD, VOLUME_UP, VOLUME_DOWN, MUTE, FULLSCREEN, EXIT_FULLSCREEN, NONE }

    fun keyAction(keyCode: Int, keyDown: Boolean, repeat: Boolean, modifierPressed: Boolean): KeyAction {
        if (!keyDown) return if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) KeyAction.SEEK_FORWARD else KeyAction.NONE
        if (modifierPressed) return KeyAction.NONE
        return when (keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K -> if (!repeat) KeyAction.PLAY_PAUSE else KeyAction.NONE
            KeyEvent.KEYCODE_DPAD_LEFT -> KeyAction.SEEK_BACK
            KeyEvent.KEYCODE_DPAD_RIGHT -> KeyAction.SEEK_FORWARD
            KeyEvent.KEYCODE_DPAD_UP -> KeyAction.VOLUME_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> KeyAction.VOLUME_DOWN
            KeyEvent.KEYCODE_M -> if (!repeat) KeyAction.MUTE else KeyAction.NONE
            KeyEvent.KEYCODE_F -> if (!repeat) KeyAction.FULLSCREEN else KeyAction.NONE
            KeyEvent.KEYCODE_ESCAPE -> if (!repeat) KeyAction.EXIT_FULLSCREEN else KeyAction.NONE
            else -> KeyAction.NONE
        }
    }
}
