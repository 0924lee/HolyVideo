package com.holyvideo.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import com.holyvideo.app.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Brass capsule on the right of the import playlist.
 * It fades after the list stops, pops a "12 / 503" bubble only while the thumb is held,
 * and jumps with [RecyclerView.scrollBy] instead of a long smooth scroll.
 */
class PlaylistFastScroller @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private var list: RecyclerView? = null
    private var dragging = false
    private var bubble = false
    private var chrome = 0f
    private var progress = 0f
    private var navBottom = 0
    private val density = resources.displayMetrics.density
    private var chromeAnimator: ValueAnimator? = null

    private val brass = context.getColor(R.color.brass)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = brass }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#28241E") }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brass
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brass
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val bubblePath = Path()
    private val fadeOut = Runnable { animateChrome(0f, PlaylistFastScroll.FADE_OUT_MS) }
    private val onScroll = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            if (!dragging) syncFromList()
        }

        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (dragging) return
            if (!scrollable(recyclerView)) {
                hideCompletely()
                return
            }
            if (newState == RecyclerView.SCROLL_STATE_IDLE) scheduleFade() else reveal()
        }
    }

    init {
        setWillNotDraw(false)
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun attach(recycler: RecyclerView) {
        list?.removeOnScrollListener(onScroll)
        list = recycler
        recycler.addOnScrollListener(onScroll)
        recycler.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!dragging) syncFromList()
        }
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val next = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            if (next != navBottom) {
                navBottom = next
                invalidate()
            }
            insets
        }
        ViewCompat.requestApplyInsets(this)
        syncFromList()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE) return false
        val claimed = event.x >= width - dp(PlaylistFastScroll.HIT_WIDTH_DP.toFloat())
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!claimed) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                bubble = true
                reveal()
                moveTo(event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                moveTo(event.y)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                bubble = false
                parent?.requestDisallowInterceptTouchEvent(false)
                scheduleFade()
                invalidate()
                return true
            }
        }
        return dragging
    }

    override fun onDraw(canvas: Canvas) {
        val metrics = metrics() ?: return
        val shown = chrome.coerceIn(0f, 1f)
        if (shown > 0.01f) {
            trackPaint.alpha = (28 * shown).roundToInt().coerceIn(0, 255)
            thumbPaint.alpha = (230 * shown).roundToInt().coerceIn(0, 255)
            val thumbWidth = dp(PlaylistFastScroll.THUMB_WIDTH_DP.toFloat())
            val trackWidth = dp(4f)
            val right = width - dp(PlaylistFastScroll.EDGE_INSET_DP.toFloat())
            val thumbLeft = right - thumbWidth
            val trackLeft = thumbLeft + (thumbWidth - trackWidth) / 2f
            val radius = thumbWidth / 2f
            canvas.drawRoundRect(
                trackLeft,
                metrics.trackTop,
                trackLeft + trackWidth,
                metrics.trackTop + metrics.trackHeight,
                radius,
                radius,
                trackPaint,
            )
            canvas.drawRoundRect(
                thumbLeft,
                metrics.thumbTop,
                right,
                metrics.thumbTop + metrics.thumbHeight,
                radius,
                radius,
                thumbPaint,
            )
        }
        if (bubble) drawBubble(canvas, metrics)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(fadeOut)
        chromeAnimator?.cancel()
        list?.removeOnScrollListener(onScroll)
        super.onDetachedFromWindow()
    }

    private fun moveTo(y: Float) {
        val metrics = metrics() ?: return
        progress = PlaylistFastScroll.progressForCenter(y, metrics.trackTop, metrics.trackHeight, metrics.thumbHeight)
        val recycler = list ?: return
        val range = recycler.computeVerticalScrollRange()
        val extent = recycler.computeVerticalScrollExtent()
        val target = PlaylistFastScroll.offsetFor(progress, range, extent)
        val delta = target - recycler.computeVerticalScrollOffset()
        if (delta != 0) recycler.scrollBy(0, delta)
        invalidate()
    }

    private fun drawBubble(canvas: Canvas, metrics: Metrics) {
        val count = list?.adapter?.itemCount ?: return
        if (count <= 0) return
        val label = PlaylistFastScroll.label(PlaylistFastScroll.indexAt(progress, count), count)
        val padH = dp(12f)
        val padV = dp(7f)
        val textWidth = textPaint.measureText(label)
        val font = textPaint.fontMetrics
        val textHeight = font.descent - font.ascent
        val bubbleWidth = textWidth + padH * 2f
        val bubbleHeight = textHeight + padV * 2f
        val thumbLeft = width - dp(PlaylistFastScroll.EDGE_INSET_DP.toFloat()) - dp(PlaylistFastScroll.THUMB_WIDTH_DP.toFloat())
        var right = thumbLeft - dp(8f)
        var left = right - bubbleWidth
        val minLeft = dp(8f)
        if (left < minLeft) {
            left = minLeft
            right = left + bubbleWidth
        }
        val center = metrics.thumbTop + metrics.thumbHeight / 2f
        val minTop = metrics.trackTop
        val maxTop = (metrics.trackTop + metrics.trackHeight - bubbleHeight).coerceAtLeast(minTop)
        val top = (center - bubbleHeight / 2f).coerceIn(minTop, maxTop)
        val rect = RectF(left, top, right, top + bubbleHeight)
        val radius = dp(8f)
        bubblePaint.alpha = 240
        canvas.drawRoundRect(rect, radius, radius, bubblePaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
        val textY = rect.centerY() - (font.ascent + font.descent) / 2f
        canvas.drawText(label, rect.centerX(), textY, textPaint)
        val pointer = dp(6f)
        val mid = center.coerceIn(rect.top + pointer, rect.bottom - pointer)
        bubblePath.rewind()
        bubblePath.moveTo(rect.right - dp(1f), mid - pointer / 2f)
        bubblePath.lineTo(rect.right + pointer, mid)
        bubblePath.lineTo(rect.right - dp(1f), mid + pointer / 2f)
        bubblePath.close()
        canvas.drawPath(bubblePath, bubblePaint)
    }

    private fun syncFromList() {
        val recycler = list ?: return
        if (!scrollable(recycler)) {
            hideCompletely()
            return
        }
        if (visibility != VISIBLE) visibility = VISIBLE
        progress = PlaylistFastScroll.progress(
            recycler.computeVerticalScrollOffset(),
            recycler.computeVerticalScrollRange(),
            recycler.computeVerticalScrollExtent(),
        )
        invalidate()
    }

    private fun reveal() {
        removeCallbacks(fadeOut)
        if (visibility != VISIBLE) visibility = VISIBLE
        animateChrome(1f, PlaylistFastScroll.FADE_IN_MS)
    }

    private fun scheduleFade() {
        removeCallbacks(fadeOut)
        postDelayed(fadeOut, PlaylistFastScroll.IDLE_DELAY_MS)
    }

    private fun animateChrome(target: Float, duration: Long) {
        chromeAnimator?.cancel()
        if (duration <= 0L || abs(chrome - target) < 0.01f) {
            chrome = target
            invalidate()
            return
        }
        chromeAnimator = ValueAnimator.ofFloat(chrome, target).apply {
            this.duration = duration
            addUpdateListener {
                chrome = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun hideCompletely() {
        dragging = false
        bubble = false
        chrome = 0f
        removeCallbacks(fadeOut)
        chromeAnimator?.cancel()
        if (visibility != GONE) visibility = GONE
    }

    private fun scrollable(recycler: RecyclerView): Boolean {
        return PlaylistFastScroll.shown(recycler.computeVerticalScrollRange(), recycler.computeVerticalScrollExtent())
    }

    private fun metrics(): Metrics? {
        if (height <= 0) return null
        val recycler = list
        val range = recycler?.computeVerticalScrollRange() ?: 0
        val extent = recycler?.computeVerticalScrollExtent() ?: 0
        if (recycler != null && !scrollable(recycler) && !dragging) return null
        val top = dp(PlaylistFastScroll.TRACK_INSET_DP.toFloat())
        val bottom = height - navBottom - dp(PlaylistFastScroll.TRACK_INSET_DP.toFloat())
        val track = bottom - top
        if (track <= 0f) return null
        val thumb = PlaylistFastScroll.thumbHeight(
            track,
            range,
            extent,
            dp(PlaylistFastScroll.THUMB_MIN_HEIGHT_DP.toFloat()),
        )
        return Metrics(top, track, thumb, PlaylistFastScroll.thumbTop(top, track, thumb, progress))
    }

    private fun dp(value: Float): Float = value * density

    private data class Metrics(
        val trackTop: Float,
        val trackHeight: Float,
        val thumbHeight: Float,
        val thumbTop: Float,
    )
}
