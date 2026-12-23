package com.holyvideo.app.ui

import android.app.Dialog
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.holyvideo.app.R
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.PlayerSettings
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.SettingsScreen

object SettingsSheet {
    fun show(
        activity: AppCompatActivity,
        settings: PlayerSettings,
        muted: Boolean,
        landscape: Boolean,
        topInsetPx: Int,
        bottomInsetPx: Int,
        startInsetPx: Int,
        endInsetPx: Int,
        onSettings: (PlayerSettings) -> Unit,
        onMuted: (Boolean) -> Unit,
        onClearCache: () -> Unit,
        onExportDebug: () -> Unit,
        onDismiss: () -> Unit = {},
    ): Dialog {
        val density = activity.resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }
        val metrics = activity.resources.displayMetrics
        val frame = PlayerChrome.settingsPanel(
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
            setContent {
                HolyTheme {
                    com.holyvideo.app.ui.compose.HostLocalization(
                        com.holyvideo.app.leepark.ParkLanguage.selected(activity),
                    ) {
                        SettingsScreen(
                            settings = settings,
                            muted = muted,
                            onSettings = onSettings,
                            onMuted = onMuted,
                            onClearCache = onClearCache,
                            onExportDebug = onExportDebug,
                            onClose = { dialog.dismiss() },
                        )
                    }
                }
            }
        }
        dialog.setContentView(
            compose,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        dialog.setOnDismissListener { onDismiss() }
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
            attr.height = dp(frame.heightDp)
            if (frame.anchorEnd) {
                attr.x = endInsetPx + dp(8)
                attr.y = topInsetPx + dp(4)
            } else {
                attr.x = startInsetPx + dp(8)
                attr.y = bottomInsetPx
            }
            attributes = attr
            setDimAmount(0.45f)
        }
        return dialog
    }
}
