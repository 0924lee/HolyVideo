package com.holyvideo.app.ui

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.holyvideo.app.HolyVideoApp
import com.holyvideo.app.R
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.QualityScreen
import com.holyvideo.app.ui.compose.ScreenLog

object QualitySheet {
    fun show(
        activity: AppCompatActivity,
        variants: List<SourceVariant>,
        tier: QualityTier,
        landscape: Boolean,
        topInsetPx: Int,
        bottomInsetPx: Int,
        startInsetPx: Int,
        endInsetPx: Int,
        onPick: (QualityTier) -> Unit,
        onDismiss: () -> Unit = {},
        telegram: Boolean = false,
    ): Dialog {
        val density = activity.resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }
        val metrics = activity.resources.displayMetrics
        val frame = PlayerChrome.qualityPanel(
            landscape = landscape,
            screenWidthDp = (metrics.widthPixels / density).toInt(),
            screenHeightDp = (metrics.heightPixels / density).toInt(),
            topInsetDp = (topInsetPx / density).toInt(),
            bottomInsetDp = (bottomInsetPx / density).toInt(),
            startInsetDp = (startInsetPx / density).toInt(),
            endInsetDp = (endInsetPx / density).toInt(),
        )
        val dialog = MotionDialog(activity, com.google.android.material.R.style.Theme_Material3_Dark_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val compose = ComposeView(activity).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setContent {
                QualitySheetTheme {
                    QualityScreen(
                        variants = variants,
                        tier = tier,
                        telegram = telegram,
                        maxHeightDp = frame.heightDp,
                        onPick = { picked ->
                            ScreenLog.action("quality", "pick-${picked.kind}")
                            onPick(picked)
                            dialog.dismiss()
                        },
                    )
                }
            }
        }
        val panel = WrapPanel(activity, dp(frame.heightDp)).apply {
            // The window recomposer looks up the lifecycle on this content root,
            // not on the child. Tagging only the ComposeView crashes on attach.
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            addView(compose)
        }
        panel.background = GradientDrawable().apply {
            setColor(activity.getColor(R.color.ink))
            cornerRadius = dp(16).toFloat()
        }
        panel.isClickable = true
        val params = FrameLayout.LayoutParams(dp(frame.widthDp), ViewGroup.LayoutParams.WRAP_CONTENT)
        val travel = if (frame.anchorEnd) metrics.widthPixels.toFloat() else metrics.heightPixels.toFloat()
        if (frame.anchorEnd) {
            params.gravity = Gravity.TOP or Gravity.END
            params.marginEnd = endInsetPx + dp(8)
            params.topMargin = topInsetPx + dp(4)
            panel.translationX = travel
        } else {
            params.gravity = Gravity.BOTTOM or Gravity.START
            params.marginStart = startInsetPx + dp(8)
            params.bottomMargin = bottomInsetPx
            panel.translationY = travel
        }
        dialog.setContentView(panel, params)
        dialog.findViewById<View>(android.R.id.content)?.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener { onDismiss() }
        val motion = PanelMotion(
            view = panel,
            axis = if (frame.anchorEnd) PanelMotion.Axis.X else PanelMotion.Axis.Y,
            hidden = travel,
            shown = 0f,
            dimTo = 0.35f,
            onDim = { amount -> dialog.window?.setDimAmount(amount) },
            durationScale = { animatorDurationScale(activity) },
        )
        dialog.motion = motion
        dialog.window?.apply {
            setWindowAnimations(0)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            decorView.setPadding(0, 0, 0, 0)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setDimAmount(0f)
        }
        ScreenLog.open("quality")
        dialog.show()
        panel.post { motion.open() }
        return dialog
    }

    @Composable
    private fun QualitySheetTheme(content: @Composable () -> Unit) {
        val app = LocalView.current.context.applicationContext as? HolyVideoApp
        if (app == null) {
            HolyTheme(Appearance().forQualitySheet(), content)
            return
        }
        val appearance by app.settings.appearance.collectAsStateWithLifecycle(Appearance())
        HolyTheme(appearance.forQualitySheet(), content)
    }

    /**
     * Measures the sheet at most [maxHeightPx] and reports the content height,
     * so a short list does not inherit a tall exact window size.
     */
    private class WrapPanel(
        context: android.content.Context,
        private val maxHeightPx: Int,
    ) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val child = getChildAt(0)
            if (child == null) {
                setMeasuredDimension(width, 0)
                return
            }
            val cap = maxHeightPx.coerceAtLeast(0)
            child.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(if (cap > 0) cap else MeasureSpec.getSize(heightMeasureSpec), MeasureSpec.AT_MOST),
            )
            setMeasuredDimension(width, PlayerChrome.qualityWindowHeightPx(child.measuredHeight, cap))
        }
    }
}
