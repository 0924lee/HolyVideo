package com.holyvideo.app.ui

import android.app.Dialog
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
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
        val dialog = Dialog(activity, com.google.android.material.R.style.Theme_Material3_Dark_Dialog)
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
        dialog.setContentView(
            panel,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        dialog.setOnDismissListener { onDismiss() }
        ScreenLog.open("quality")
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(activity.getColor(R.color.ink))
                cornerRadius = dp(16).toFloat()
            })
            decorView.setPadding(0, 0, 0, 0)
            setGravity(if (frame.anchorEnd) Gravity.TOP or Gravity.END else Gravity.BOTTOM or Gravity.START)
            val attr = attributes
            attr.width = dp(frame.widthDp)
            attr.height = ViewGroup.LayoutParams.WRAP_CONTENT
            if (frame.anchorEnd) {
                attr.x = endInsetPx + dp(8)
                attr.y = topInsetPx + dp(4)
            } else {
                attr.x = startInsetPx + dp(8)
                attr.y = bottomInsetPx
            }
            attributes = attr
            setDimAmount(0.35f)
        }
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
