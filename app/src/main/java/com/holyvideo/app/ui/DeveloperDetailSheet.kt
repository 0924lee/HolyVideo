package com.holyvideo.app.ui

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.holyvideo.app.ui.compose.Developer
import com.holyvideo.app.ui.compose.DeveloperAvatar
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.HolyTheme
import com.holyvideo.app.ui.compose.PortraitSheet
import com.holyvideo.app.ui.compose.ScreenLog
import com.holyvideo.app.ui.compose.isPublicProfile
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object DeveloperDetailSheet {
    internal var showing: Dialog? = null
        private set

    fun show(
        activity: AppCompatActivity,
        developer: Developer,
        onDismiss: () -> Unit = {},
    ): Dialog {
        showing?.dismiss()
        val density = activity.resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }
        val metrics = activity.resources.displayMetrics
        val bottomInset = systemBottomInset(activity)
        val dialog = Dialog(activity, com.google.android.material.R.style.Theme_Material3_DayNight_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val compose = ComposeView(activity).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                // Stored appearance, not the play bar's forced dark chrome.
                HolyTheme {
                    com.holyvideo.app.ui.compose.HostLocalization(
                        com.holyvideo.app.leepark.ParkLanguage.selected(activity),
                    ) {
                    val sheet = GroupedSurface.card(MiuixTheme.colorScheme)
                    val view = LocalView.current
                    val radius = with(LocalDensity.current) { 28.dp.toPx() }
                    SideEffect {
                        paintSheetWindow(dialog.window, view, sheet.toArgb(), radius)
                    }
                    DeveloperDetailContent(
                        developer = developer,
                        maxHeightDp = (metrics.heightPixels / density).toInt().coerceAtLeast(1),
                        onOpenProfile = { openProfile(activity, developer) },
                        onClose = { dialog.dismiss() },
                    )
                    }
                }
            }
        }
        dialog.setContentView(
            compose,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        dialog.setOnDismissListener {
            if (showing === dialog) showing = null
            ScreenLog.action("settings", "developer-close")
            onDismiss()
        }
        ScreenLog.action("settings", "developer-detail")
        dialog.show()
        dialog.window?.apply {
            decorView.setPadding(0, 0, 0, 0)
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            val attr = attributes
            attr.width = (metrics.widthPixels - dp(24)).coerceAtLeast(dp(200))
            attr.height = ViewGroup.LayoutParams.WRAP_CONTENT
            attr.y = bottomInset + dp(12)
            attributes = attr
            setDimAmount(0.35f)
        }
        showing = dialog
        return dialog
    }

    fun openProfile(activity: AppCompatActivity, developer: Developer) {
        val intent = viewIntent(developer)
        if (intent == null) {
            ScreenLog.fail("settings", "developer-profile")
            return
        }
        try {
            activity.startActivity(intent)
            ScreenLog.action("settings", "developer-profile")
        } catch (_: ActivityNotFoundException) {
            ScreenLog.fail("settings", "developer-profile")
        } catch (_: SecurityException) {
            ScreenLog.fail("settings", "developer-profile")
        }
    }

    fun viewIntent(developer: Developer): Intent? {
        if (!isPublicProfile(developer.profileUrl, developer.login)) return null
        return Intent(Intent.ACTION_VIEW, Uri.parse(developer.profileUrl))
    }

    private fun paintSheetWindow(window: Window?, anchor: android.view.View, color: Int, radius: Float) {
        if (window == null) return
        window.setBackgroundDrawable(GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        })
        val light = argbLuminance(color) > 0.6f
        WindowCompat.getInsetsController(window, anchor).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    private fun argbLuminance(color: Int): Float {
        val red = android.graphics.Color.red(color) / 255f
        val green = android.graphics.Color.green(color) / 255f
        val blue = android.graphics.Color.blue(color) / 255f
        return 0.299f * red + 0.587f * green + 0.114f * blue
    }

    private fun systemBottomInset(activity: AppCompatActivity): Int {
        val root = activity.window.decorView.rootWindowInsets ?: return 0
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            root.getInsets(android.view.WindowInsets.Type.systemBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            root.systemWindowInsetBottom
        }
    }
}

@Composable
internal fun DeveloperDetailContent(
    developer: Developer,
    maxHeightDp: Int,
    onOpenProfile: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val cap = PortraitSheet.developerCapDp(maxHeightDp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = cap.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(developer.name, color = colors.onSurface, style = styles.title3, maxLines = 2)
        DeveloperAvatar(developer, Modifier.padding(top = 4.dp).size(96.dp))
        Text(developer.role, color = colors.onSurfaceVariantSummary, style = styles.body2, maxLines = 2)
        com.holyvideo.app.ui.compose.FullButton(
            label = "在 GitHub 上查看",
            onClick = onOpenProfile,
            primary = true,
        )
        com.holyvideo.app.ui.compose.FullButton(
            label = "关闭",
            onClick = onClose,
        )
    }
}
