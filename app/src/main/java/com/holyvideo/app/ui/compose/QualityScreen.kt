package com.holyvideo.app.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.holyvideo.app.catalog.QualityTier
import com.holyvideo.app.catalog.SourceVariant
import com.holyvideo.app.catalog.SourceVariants
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Wraps its rows. [maxHeightDp] is only a ceiling; the column does not fill it.
 */
@Composable
fun QualityScreen(
    variants: List<SourceVariant>,
    tier: QualityTier,
    telegram: Boolean,
    maxHeightDp: Int,
    onPick: (QualityTier) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val resolved = SourceVariants.choose(variants, tier)
    val showHighest = variants.size > 1 || tier.kind != QualityTier.MAX
    val note = SourceVariants.sheetNote(variants, tier, telegram)
    DisposableEffect(Unit) {
        ScreenLog.action("quality", "shown")
        onDispose { ScreenLog.action("quality", "close") }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .background(GroupedSurface.page(colors)),
    ) {
        Text(
            "清晰度",
            modifier = Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 8.dp),
            color = colors.onSurface,
            style = styles.title4,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
        ) {
            if (showHighest || variants.isNotEmpty()) {
                GroupCard {
                    if (showHighest) {
                        QualityChoice("始终最高可用", selected = tier.kind == QualityTier.MAX, playing = false) {
                            onPick(QualityTier.HIGHEST)
                        }
                    }
                    variants.forEachIndexed { index, variant ->
                        if (showHighest || index > 0) Hairline()
                        val playing = variant.url == resolved?.url
                        QualityChoice(
                            title = SourceVariants.menuTitle(variant),
                            selected = playing,
                            playing = playing,
                        ) {
                            val picked = if (variants.size == 1) QualityTier.HIGHEST else QualityTier.forVariant(variant)
                            onPick(picked)
                        }
                    }
                }
            }
            Footnote(note)
        }
    }
}

@Composable
private fun QualityChoice(
    title: String,
    selected: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            color = if (selected) colors.primary else colors.onSurface,
            style = styles.body1,
        )
        if (playing) {
            Text("正在播放", color = colors.primary, style = styles.footnote1)
        }
    }
}
