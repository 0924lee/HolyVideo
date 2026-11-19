package com.holyvideo.app.player

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import com.shuyu.gsyvideoplayer.R as GsyR
import com.shuyu.gsyvideoplayer.video.StandardGSYVideoPlayer
import com.holyvideo.app.R
import java.util.HashMap

/**
 * Full-bleed player with GSY's stock controls removed.
 * Vertical drags are left to the pager; tap-to-pause is handled by the page overlay.
 */
class FeedPlayer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : StandardGSYVideoPlayer(context, attrs) {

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

    fun playUrl(url: String, headers: Map<String, String>, title: String, seekMs: Long = 0L): Boolean {
        mSaveChangeViewTIme = 0
        val ready = setUp(url, true, null, HashMap(headers), title)
        setSeekOnStart(seekMs.coerceAtLeast(0L))
        setLooping(true)
        setNeedShowWifiTip(false)
        if (ready) startPlayLogic()
        return ready
    }

    override fun showWifiDialog() {
        startPlayLogic()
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
}
