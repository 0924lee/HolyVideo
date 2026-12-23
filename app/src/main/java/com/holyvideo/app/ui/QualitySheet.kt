package com.holyvideo.app.ui

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.DisplayMetrics
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.holyvideo.app.HolyVideoApp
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
        pikpak: Boolean = false,
        anchorOnScreen: android.graphics.Rect? = null,
    ): Dialog {
        val density = activity.resources.displayMetrics.density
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
        var anchor by mutableStateOf(fallbackAnchor(metrics.widthPixels.toFloat(), metrics.heightPixels.toFloat(), landscape))
        var show by mutableStateOf(true)
        var chosen by mutableStateOf<QualityTier?>(null)
        var closing = false
        fun beginClose(pick: QualityTier?) {
            if (closing) return
            closing = true
            chosen = pick
            show = false
        }
        val compose = ComposeView(activity).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setContent {
                com.holyvideo.app.ui.compose.HostLocalization(
                    com.holyvideo.app.leepark.ParkLanguage.selected(activity),
                ) {
                QualitySheetTheme {
                    QualityScreen(
                        variants = variants,
                        tier = tier,
                        telegram = telegram,
                        pikpak = pikpak,
                        maxHeightDp = frame.heightDp,
                        anchorInWindow = anchor,
                        show = show,
                        onDismiss = { beginClose(null) },
                        onDismissFinished = {
                            val picked = chosen
                            chosen = null
                            if (picked != null) {
                                ScreenLog.action("quality", "pick-${picked.kind}")
                                onPick(picked)
                            }
                            if (dialog.isShowing) dialog.dismiss()
                        },
                        onPick = { picked -> beginClose(picked) },
                    )
                }
                }
            }
        }
        dialog.setContentView(
            compose,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        dialog.setCancelable(false)
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) beginClose(null)
            true
        }
        dialog.setOnDismissListener { onDismiss() }
        dialog.window?.apply {
            setWindowAnimations(0)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            decorView.background = null
            decorView.setPadding(0, 0, 0, 0)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0f)
        }
        ScreenLog.open("quality")
        dialog.show()
        compose.post {
            anchor = placedAnchor(dialog, anchorOnScreen, metrics, landscape)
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

    private fun placedAnchor(
        dialog: Dialog,
        source: android.graphics.Rect?,
        metrics: DisplayMetrics,
        landscape: Boolean,
    ): Rect {
        val decor = dialog.window?.decorView
        val width = (decor?.width?.takeIf { it > 0 } ?: metrics.widthPixels).toFloat()
        val height = (decor?.height?.takeIf { it > 0 } ?: metrics.heightPixels).toFloat()
        if (source == null || decor == null || source.width() <= 0 || source.height() <= 0) {
            return fallbackAnchor(width, height, landscape)
        }
        val origin = IntArray(2)
        decor.getLocationOnScreen(origin)
        return Rect(
            (source.left - origin[0]).toFloat(),
            (source.top - origin[1]).toFloat(),
            (source.right - origin[0]).toFloat(),
            (source.bottom - origin[1]).toFloat(),
        )
    }

    /** Where the quality button usually sits when the caller has no view yet. */
    private fun fallbackAnchor(width: Float, height: Float, landscape: Boolean): Rect {
        val buttonWidth = 96f
        val buttonHeight = 64f
        val end = (width - 24f).coerceAtLeast(buttonWidth)
        val start = (end - buttonWidth).coerceAtLeast(0f)
        val bottom = if (landscape) height * 0.62f else (height - 180f).coerceAtLeast(buttonHeight)
        val top = (bottom - buttonHeight).coerceAtLeast(0f)
        return Rect(start, top, end, top + buttonHeight)
    }
}
