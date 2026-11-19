package com.holyvideo.app.ui

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.holyvideo.app.R
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants

object QualitySheet {
    fun show(
        activity: AppCompatActivity,
        variants: List<SourceVariant>,
        tier: QualityTier,
        onPick: (QualityTier) -> Unit,
    ) {
        val dialog = BottomSheetDialog(activity)
        val density = activity.resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(28))
            setBackgroundColor(activity.getColor(R.color.ink))
        }
        column.addView(TextView(activity).apply {
            text = "清晰度"
            setTextColor(activity.getColor(R.color.paper))
            textSize = 18f
            setPadding(0, 0, 0, dp(8))
        })
        val resolved = SourceVariants.select(variants, tier)
        val showHighest = variants.size > 1 || tier.kind != QualityTier.MAX
        if (showHighest) {
            column.addView(row(activity, dp, "始终最高可用", tier.kind == QualityTier.MAX) {
                onPick(QualityTier.HIGHEST)
                dialog.dismiss()
            })
        }
        variants.forEach { variant ->
            val playing = variant.url == resolved?.url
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
            setPadding(0, dp(12), 0, 0)
            setLineSpacing(0f, 1.2f)
        })
        val scroll = android.widget.ScrollView(activity).apply {
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        dialog.setContentView(scroll)
        dialog.show()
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
        setPadding(0, dp(14), 0, dp(14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        setOnClickListener { onClick() }
    }
}
