package com.holyvideo.app.ui

import android.app.Dialog
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.holyvideo.app.R
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants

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
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(12))
        }
        val resolved = SourceVariants.select(variants, tier)
        val showHighest = variants.size > 1 || tier.kind != QualityTier.MAX
        if (showHighest) {
            column.addView(row(activity, dp, "始终最高可用", tier.kind == QualityTier.MAX) {
                onPick(QualityTier.HIGHEST)
                dialog.dismiss()
            })
        }
        variants.forEach { variant ->
            val playing = if (variant.itag > 0 && variant.url.isBlank()) {
                variant.itag == resolved?.itag && variant.audioItag == resolved.audioItag
            } else {
                variant.url.isNotBlank() && variant.url == resolved?.url
            }
            val title = SourceVariants.menuTitle(variant) + if (playing) "    正在播放" else ""
            column.addView(row(activity, dp, title, playing) {
                onPick(if (variants.size == 1) QualityTier.HIGHEST else QualityTier.forVariant(variant))
                dialog.dismiss()
            })
        }
        column.addView(TextView(activity).apply {
            text = SourceVariants.limitation(variants, tier)
            setTextColor(activity.getColor(R.color.muted))
            textSize = 13f
            setPadding(0, dp(8), 0, dp(4))
            setLineSpacing(0f, 1.2f)
        })
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(activity).apply {
                text = "清晰度"
                setTextColor(activity.getColor(R.color.paper))
                textSize = 18f
                setPadding(dp(16), dp(16), dp(16), dp(4))
            })
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        dialog.setContentView(panel, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(activity.getColor(R.color.ink))
                cornerRadius = dp(16).toFloat()
            })
            decorView.setPadding(0, 0, 0, 0)
            val anchor = if (frame.anchorEnd) {
                Gravity.TOP or Gravity.END
            } else {
                Gravity.BOTTOM or Gravity.START
            }
            setGravity(anchor)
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
            setDimAmount(0.35f)
        }
        return dialog
    }

    private fun row(
        activity: AppCompatActivity,
        dp: (Int) -> Int,
        label: String,
        selected: Boolean,
        onClick: () -> Unit,
    ): TextView = TextView(activity).apply {
        text = label
        setTextColor(activity.getColor(if (selected) R.color.brass else R.color.paper))
        textSize = 16f
        minHeight = dp(48)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(10), dp(4), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        setOnClickListener { onClick() }
    }
}
