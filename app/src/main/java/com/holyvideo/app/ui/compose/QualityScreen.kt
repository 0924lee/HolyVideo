package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.material.GlassDefaults

/**
 * Official dropdown used by the import-method menu, forced dark.
 * [anchorInWindow] is the quality button in this dialog window.
 * The popup scrolls once the list passes [maxHeightDp].
 */
@Composable
fun QualityScreen(
    variants: List<SourceVariant>,
    tier: QualityTier,
    telegram: Boolean,
    pikpak: Boolean = false,
    maxHeightDp: Int,
    anchorInWindow: Rect,
    show: Boolean,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onPick: (QualityTier) -> Unit,
) {
    val resolved = SourceVariants.choose(variants, tier)
    val showHighest = variants.size > 1 || tier.kind != QualityTier.MAX
    val note = SourceVariants.sheetNote(variants, tier, telegram, pikpak)
    val qualityDescription = hostTr("清晰度。{note}", mapOf("note" to note))
    DisposableEffect(Unit) {
        ScreenLog.action("quality", "shown")
        onDispose { ScreenLog.action("quality", "close") }
    }
    Box(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = qualityDescription },
    ) {
        QualityDropdown(
            showHighest = showHighest,
            variants = variants,
            tier = tier,
            resolvedUrl = resolved?.url,
            maxHeightDp = maxHeightDp,
            anchorInWindow = anchorInWindow,
            show = show,
            onDismiss = onDismiss,
            onDismissFinished = onDismissFinished,
            onPick = onPick,
        )
    }
}

@Composable
private fun BoxScope.QualityDropdown(
    showHighest: Boolean,
    variants: List<SourceVariant>,
    tier: QualityTier,
    resolvedUrl: String?,
    maxHeightDp: Int,
    anchorInWindow: Rect,
    show: Boolean,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onPick: (QualityTier) -> Unit,
) {
    val anchor = rememberGlassPopupAnchor()
    LaunchedEffect(show) {
        if (show) return@LaunchedEffect
        val base = GlassMotion.arcBounds<Float>(false)
        try {
            Animatable(1f).animateTo(
                0f,
                spring(
                    dampingRatio = base.dampingRatio,
                    stiffness = base.stiffness,
                    visibilityThreshold = 0.0015f,
                ),
            )
        } finally {
            onDismissFinished()
        }
    }
    GlassDropdownPopup(
        show = show,
        onDismissRequest = onDismiss,
        anchorBounds = anchorInWindow,
        backdrop = null,
        anchor = anchor,
        sizing = GlassPopupSizing(
            minWidth = 220.dp,
            maxHeight = maxHeightDp.coerceAtLeast(160).dp,
        ),
        visuals = GlassPopupDefaults.visuals(
            style = GlassDefaults.style(isDark = true),
        ),
    ) {
        if (showHighest) {
            GlassPopupItem(
                text = hostTr("始终最高可用"),
                selected = tier.kind == QualityTier.MAX,
                onClick = { onPick(QualityTier.HIGHEST) },
            )
        }
        variants.forEach { variant ->
            val playing = variant.url == resolvedUrl
            GlassPopupItem(
                text = SourceVariants.menuTitle(variant),
                summary = if (playing) hostTr("正在播放") else null,
                selected = playing,
                onClick = { onPick(qualityTierForRow(variants, variant)) },
            )
        }
    }
}

/** Same pick as the old sheet: one file stays on the highest tier. */
internal fun qualityTierForRow(variants: List<SourceVariant>, variant: SourceVariant): QualityTier {
    return if (variants.size == 1) QualityTier.HIGHEST else QualityTier.forVariant(variant)
}
