package com.holyvideo.app.player

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.shuyu.gsyvideoplayer.R as GsyR
import com.shuyu.gsyvideoplayer.utils.GSYVideoType
import com.shuyu.gsyvideoplayer.video.StandardGSYVideoPlayer
import com.holyvideo.app.R
import com.holyvideo.app.catalog.FrameFit
import java.util.HashMap

/**
 * Full-bleed player with GSY's stock controls removed.
 * Vertical drags are left to the pager; tap-to-pause is handled by the page overlay.
 */
class FeedPlayer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : StandardGSYVideoPlayer(context, attrs) {
    var onFrameKnown: ((width: Int, height: Int, rotation: Int) -> Unit)? = null
    var onRendered: (() -> Unit)? = null
    private var confirmMobileData = false

    override fun getLayoutId(): Int = R.layout.view_feed_player

    override fun init(context: Context) {
        super.init(context)
        alias(R.id.surface_container, GsyR.id.surface_container)
        alias(R.id.thumb, GsyR.id.thumb)
        alias(R.id.start, GsyR.id.start)
        alias(R.id.loading, GsyR.id.loading)
        mTextureViewContainer = findViewById(GsyR.id.surface_container)
        mThumbImageViewLayout = findViewById(GsyR.id.thumb)
        mStartButton = findViewById(GsyR.id.start)
        mLoadingProgressBar = findViewById(GsyR.id.loading)
        mTextureViewContainer?.setOnClickListener(this)
        mTextureViewContainer?.setOnTouchListener(this)
        mStartButton?.visibility = INVISIBLE
        mLoadingProgressBar?.visibility = INVISIBLE
        mThumbImageViewLayout?.visibility = INVISIBLE
        setIsTouchWiget(false)
        setIsTouchWigetFull(false)
        setNeedShowWifiTip(false)
        isFocusable = false
        isClickable = false
    }

    fun applyFit(fit: FrameFit) {
        val type = if (fit == FrameFit.COVER) GSYVideoType.SCREEN_TYPE_FULL else GSYVideoType.SCREEN_TYPE_DEFAULT
        GSYVideoType.setShowType(type)
        changeTextureViewShowType()
    }

    fun playUrl(
        url: String,
        headers: Map<String, String>,
        title: String,
        seekMs: Long = 0L,
        loop: Boolean = true,
        speed: Float = 1f,
        releaseOnFocusLoss: Boolean = true,
        confirmMobile: Boolean = false,
        cache: Boolean = true,
    ): Boolean {
        mSaveChangeViewTIme = 0
        applyPlayback(speed, loop, releaseOnFocusLoss, confirmMobile, live = false)
        val ready = setUp(url, cache, null, HashMap(headers), title)
        setSeekOnStart(seekMs.coerceAtLeast(0L))
        if (ready) startPlayLogic()
        return ready
    }

    fun applyPlayback(
        speed: Float,
        loop: Boolean,
        releaseOnFocusLoss: Boolean,
        confirmMobile: Boolean,
        live: Boolean,
    ) {
        setSpeed(speed, true)
        setLooping(loop)
        setReleaseWhenLossAudio(releaseOnFocusLoss)
        confirmMobileData = confirmMobile
        setNeedShowWifiTip(confirmMobile)
        if (!live) return
        try {
            setSpeedPlaying(speed, true)
        } catch (_: Exception) {
            // The player is between clips.
        }
        try {
            GSYVideoManager.instance().player?.mediaPlayer?.setLooping(loop)
        } catch (_: Exception) {
            // Looping is stored and applied again on the next prepare.
        }
    }

    fun previewSpeed(speed: Float) {
        try {
            GSYVideoManager.instance().setSpeedPlaying(speed, true)
        } catch (_: Exception) {
            // Nothing is playing.
        }
    }

    override fun showWifiDialog() {
        if (confirmMobileData) super.showWifiDialog() else startPlayLogic()
    }

    override fun onVideoSizeChanged() {
        super.onVideoSizeChanged()
        publishFrame()
    }

    override fun onInfo(what: Int, extra: Int) {
        val before = mRotate
        super.onInfo(what, extra)
        if (mRotate != before) publishFrame()
        if (what == RENDERING_START) onRendered?.invoke()
    }

    /**
     * Exo2 in GSY does not forward Media3's onRenderedFirstFrame through
     * onInfo. Its TextureView still reports every displayed frame here; the
     * first update is the real handoff point from the cover to video.
     */
    override fun onSurfaceUpdated(surface: android.view.Surface?) {
        super.onSurfaceUpdated(surface)
        if (currentState != CURRENT_STATE_NORMAL &&
            currentState != CURRENT_STATE_ERROR &&
            currentState != CURRENT_STATE_AUTO_COMPLETE
        ) {
            onRendered?.invoke()
        }
    }

    private fun publishFrame() {
        val width = currentVideoWidth
        val height = currentVideoHeight
        if (width > 0 && height > 0) onFrameKnown?.invoke(width, height, mRotate)
    }

    override fun onClickUiToggle(e: android.view.MotionEvent?) = Unit

    override fun touchDoubleUp(e: android.view.MotionEvent?) = Unit

    override fun touchSurfaceMoveFullLogic(absDeltaX: Float, absDeltaY: Float) {
        super.touchSurfaceMoveFullLogic(absDeltaX, absDeltaY)
        mChangePosition = false
        mChangeVolume = false
        mBrightness = false
    }

    override fun changeUiToNormal() = hideChrome()

    override fun changeUiToPreparingShow() = hideChrome()

    override fun changeUiToPlayingShow() = hideChrome()

    override fun changeUiToPauseShow() = hideChrome()

    override fun changeUiToError() = hideChrome()

    override fun changeUiToCompleteShow() = hideChrome()

    override fun changeUiToPlayingBufferingShow() = hideChrome()

    override fun hideAllWidget() = hideChrome()

    private fun hideChrome() {
        setViewShowState(mTopContainer, INVISIBLE)
        setViewShowState(mBottomContainer, INVISIBLE)
        setViewShowState(mStartButton, INVISIBLE)
        setViewShowState(mLoadingProgressBar, INVISIBLE)
        setViewShowState(mThumbImageViewLayout, INVISIBLE)
        setViewShowState(mBottomProgressBar, INVISIBLE)
        setViewShowState(mLockScreen, GONE)
        (mStartButton as? ImageView)?.visibility = INVISIBLE
    }

    private fun alias(localId: Int, libraryId: Int) {
        if (localId == libraryId) return
        findViewById<View>(localId)?.id = libraryId
    }

    private companion object {
        const val RENDERING_START = 3
    }
}
