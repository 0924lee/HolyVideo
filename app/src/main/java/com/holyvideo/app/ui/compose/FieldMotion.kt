package com.holyvideo.app.ui.compose

import com.holyvideo.app.telegram.TelegramInput
import com.holyvideo.app.telegram.TelegramLoginGuide
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Motion numbers for Miuix fields, import step buttons, and capsule switches.
 *
 * Miuix 0.9.4 already floats a label once text is non-empty and draws a focus
 * border, but that label stays put while the field is focused and empty, the
 * border has no outer glow, and there is no error shake. The switch thumb
 * scales evenly while pressed. Button has no loading or success state. These
 * helpers add that missing timing. The composables wrap the Miuix widgets
 * instead of copying the Apache-2.0 library.
 */
internal enum class FieldTone { Rest, Focus, Error }

internal object FieldMotion {
    const val FLOAT_MS = 220
    const val SHAKE_MS = 500
    const val SHAKE_AMPLITUDE_PX = 6f
    const val SHAKE_CYCLES = 3.5f

    /** Focus, or the first character, lifts the label. Empty and blurred puts it back. */
    fun floated(focused: Boolean, text: String): Boolean = focused || text.isNotEmpty()

    fun labelTopDp(floated: Boolean): Float = if (floated) 3f else 14f

    fun labelHeightDp(floated: Boolean): Float = if (floated) 10f else 17f

    fun textTopDp(floated: Boolean): Float = if (floated) 22f else 16f

    /** The lifted label sits in the top band, above where the typed text starts. */
    fun floatedLabelClearsText(): Boolean = labelTopDp(true) + labelHeightDp(true) <= textTopDp(true)

    /** Focus and error colors come from the theme. Error wins over focus. */
    fun tone(focused: Boolean, error: Boolean): FieldTone = when {
        error -> FieldTone.Error
        focused -> FieldTone.Focus
        else -> FieldTone.Rest
    }

    fun eased(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /**
     * Left-right offset in pixels. Ends at rest. The smoothstep on the wave
     * speeds up through the middle and slows at both ends.
     */
    fun shakeOffset(
        progress: Float,
        amplitudePx: Float = SHAKE_AMPLITUDE_PX,
        cycles: Float = SHAKE_CYCLES,
    ): Float {
        val t = progress.coerceIn(0f, 1f)
        if (t == 0f || t == 1f) return 0f
        val wave = sin(eased(t) * cycles * 2.0 * PI).toFloat()
        val envelope = sin(t * PI).toFloat()
        return wave * envelope * amplitudePx
    }
}

internal object SwitchSquash {
    const val DURATION_MS = 400
    const val STRETCH_X = 1.35f
    const val STRETCH_Y = 0.82f

    /** CSS ease-in-out. Travel and the track fill share this curve. */
    const val EASE_X1 = 0.42f
    const val EASE_Y1 = 0f
    const val EASE_X2 = 0.58f
    const val EASE_Y2 = 1f

    data class Scale(val x: Float, val y: Float) {
        fun isCircle(epsilon: Float = 0.001f): Boolean = abs(x - 1f) < epsilon && abs(y - 1f) < epsilon
    }

    fun scale(progress: Float): Scale {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0f || p >= 1f) return Scale(1f, 1f)
        return when {
            p < 0.42f -> lerp(Scale(1f, 1f), Scale(STRETCH_X, STRETCH_Y), p / 0.42f)
            p < 0.72f -> lerp(Scale(STRETCH_X, STRETCH_Y), Scale(STRETCH_Y, STRETCH_X), (p - 0.42f) / 0.30f)
            else -> lerp(Scale(STRETCH_Y, STRETCH_X), Scale(1f, 1f), (p - 0.72f) / 0.28f)
        }
    }

    /** [current] catches [to] from [from]. At the end the thumb is a circle again. */
    fun scaleDuring(from: Float, to: Float, current: Float): Scale {
        val span = abs(to - from)
        if (span < 0.0001f) return Scale(1f, 1f)
        val progress = (abs(current - from) / span).coerceIn(0f, 1f)
        return scale(progress)
    }

    /**
     * Each tap reverses direction from wherever the thumb is. The last tap
     * still finishes on the checked position with no leftover scale.
     */
    fun afterTaps(startChecked: Boolean, taps: Int): Pair<Boolean, Scale> {
        var checked = startChecked
        var current = if (checked) 1f else 0f
        var origin = current
        repeat(taps.coerceAtLeast(0)) {
            val nextChecked = !checked
            val next = if (nextChecked) 1f else 0f
            origin = current
            current = next
            checked = nextChecked
        }
        return checked to scaleDuring(origin, if (checked) 1f else 0f, current)
    }

    private fun lerp(start: Scale, end: Scale, fraction: Float): Scale {
        val t = fraction.coerceIn(0f, 1f)
        return Scale(
            x = start.x + (end.x - start.x) * t,
            y = start.y + (end.y - start.y) * t,
        )
    }
}

/**
 * Track fill follows the thumb. 0 is the off color, 1 is the on color.
 * A retarget uses the color already on screen as the next start, so a tap
 * in the middle does not jump, and both ends are exact.
 */
internal object SwitchTrack {
    fun mix(travel: Float, off: Int, on: Int): Int {
        val t = travel.coerceIn(0f, 1f)
        if (t <= 0f) return off
        if (t >= 1f) return on
        return (channel(off, on, 24, t) shl 24) or
            (channel(off, on, 16, t) shl 16) or
            (channel(off, on, 8, t) shl 8) or
            channel(off, on, 0, t)
    }

    private fun channel(from: Int, to: Int, shift: Int, t: Float): Int {
        val start = (from ushr shift) and 0xFF
        val end = (to ushr shift) and 0xFF
        return (start + ((end - start) * t).roundToInt()).coerceIn(0, 255)
    }
}

internal enum class GuidePhase { Default, Loading, Success, Failure }

internal data class GuideButtonState(
    val phase: GuidePhase = GuidePhase.Default,
    val holdUntilMs: Long = 0L,
)

internal object GuideButtonMotion {
    const val COLOR_MS = 300
    const val SUCCESS_HOLD_MS = 1_600L
    const val FAILURE_HOLD_MS = 1_200L
    const val SUCCESS_MARK = "✅"

    fun click(state: GuideButtonState): GuideButtonState {
        if (state.phase != GuidePhase.Default) return state
        return state.copy(phase = GuidePhase.Loading, holdUntilMs = 0L)
    }

    fun succeed(state: GuideButtonState, nowMs: Long): GuideButtonState {
        if (state.phase != GuidePhase.Loading) return state
        return state.copy(phase = GuidePhase.Success, holdUntilMs = nowMs + SUCCESS_HOLD_MS)
    }

    fun fail(state: GuideButtonState, nowMs: Long): GuideButtonState {
        if (state.phase != GuidePhase.Loading) return state
        return state.copy(phase = GuidePhase.Failure, holdUntilMs = nowMs + FAILURE_HOLD_MS)
    }

    fun tick(state: GuideButtonState, nowMs: Long): GuideButtonState = when {
        state.phase == GuidePhase.Success && nowMs >= state.holdUntilMs -> GuideButtonState()
        state.phase == GuidePhase.Failure && nowMs >= state.holdUntilMs -> GuideButtonState()
        else -> state
    }

    fun caption(phase: GuidePhase, idle: String, successCopy: String, failureCopy: String): String = when (phase) {
        GuidePhase.Default -> idle
        GuidePhase.Loading -> ""
        GuidePhase.Success -> "$SUCCESS_MARK $successCopy"
        GuidePhase.Failure -> failureCopy
    }
}

internal object FieldChecks {
    fun required(value: String, emptyMessage: String): String? =
        if (value.isBlank()) emptyMessage else null

    fun xHandle(raw: String): String? = try {
        com.holyvideo.app.xcollect.XHandles.normalize(raw)
        null
    } catch (error: com.holyvideo.app.xcollect.XCollectException) {
        error.message ?: "用户名不符合 X 账号格式。"
    }

    fun xLimit(raw: String): String? {
        if (raw.isBlank()) return null
        val number = raw.trim().toIntOrNull()
        return if (number == null || number < 0) "条数要是数字。" else null
    }

    fun xCookie(paste: String, savedLogin: Boolean): String? =
        if (paste.isBlank() && !savedLogin) "需要整段 cookie。现在还没有已保存的登录。" else null

    fun apiId(raw: String): String? {
        val id = raw.trim().toIntOrNull()
        return if (id == null || id <= 0) "api_id 要填数字。" else null
    }

    fun apiHash(raw: String): String? = if (raw.isBlank()) "api_hash 还空着。" else null

    fun phone(raw: String): String? {
        val text = raw.trim()
        if (!text.startsWith("+") || text.count { it.isDigit() } < 8) {
            return "需要国际区号，例如 +8613800138000。"
        }
        return null
    }

    fun nonBlank(raw: String, message: String = "这里还空着。"): String? =
        if (raw.isBlank()) message else null

    fun importFailed(message: String): Boolean {
        return message.contains("失败") || message.contains("取消") || message == "没有选择文件"
    }
}

internal data class TelegramFieldProblem(
    val apiId: String? = null,
    val apiHash: String? = null,
    val secret: String? = null,
    val channel: String? = null,
)

internal fun telegramFieldProblem(
    guide: TelegramLoginGuide,
    apiId: String,
    apiHash: String,
    secret: String,
    channel: String,
): TelegramFieldProblem? {
    val problem = when (guide.field) {
        TelegramInput.Credentials -> TelegramFieldProblem(
            apiId = FieldChecks.apiId(apiId),
            apiHash = FieldChecks.apiHash(apiHash),
        )
        TelegramInput.Phone -> TelegramFieldProblem(secret = FieldChecks.phone(secret))
        TelegramInput.Channel -> TelegramFieldProblem(channel = FieldChecks.nonBlank(channel, "请填写频道。"))
        TelegramInput.None -> return null
        else -> TelegramFieldProblem(secret = FieldChecks.nonBlank(secret))
    }
    val any = problem.apiId != null || problem.apiHash != null || problem.secret != null || problem.channel != null
    return if (any) problem else null
}
