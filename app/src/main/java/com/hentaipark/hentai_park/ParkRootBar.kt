package com.hentaipark.hentai_park

import com.holyvideo.app.R
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holyvideo.app.leepark.LocalParkAppearance
import com.holyvideo.app.leepark.toHostAppearance
import com.holyvideo.app.leepark.miuix3.Badge
import com.holyvideo.app.leepark.miuix3.BadgedBox
import com.holyvideo.app.leepark.miuix3.Icon
import com.holyvideo.app.leepark.miuix3.Text
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.AppearancePolicy
import com.holyvideo.app.shell.DockedBarSpec
import com.holyvideo.app.shell.FloatingBarSpec
import com.holyvideo.app.ui.compose.GroupedSurface
import com.holyvideo.app.ui.compose.liquid.BlurFillHighlight
import com.holyvideo.app.ui.compose.liquid.BlurOnlyRadius
import com.holyvideo.app.ui.compose.liquid.barFace
import com.holyvideo.app.ui.compose.liquid.catalogBlur
import com.holyvideo.app.ui.compose.liquid.liquidGlass
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.material.EdgeLightSource
import top.yukonga.miuix.kmp.material.EdgePeak
import top.yukonga.miuix.kmp.material.EdgeStroke
import top.yukonga.miuix.kmp.material.drawEdgeStroke
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 与宿主 `MainTabBar` 相同的圆角玻璃胶囊描边；宿主为三入口，这里按同样几何容纳四个入口。 */
private val rootBarEdge = EdgeStroke(
    width = 1.dp,
    bevel = 2.0.dp,
    color = Color.White.copy(alpha = 0.12f),
    primary = EdgeLightSource(x = 0.5f, y = -0.3f, z = -0.05f, color = Color.White, intensity = 1f),
    secondary = EdgeLightSource(x = 0.5f, y = 0.8f, z = -0.5f, color = Color.White, intensity = 0.4f),
    peak = EdgePeak.Axial,
)

private fun hostBottomGap(navigationInsetDp: Int): Int =
    FloatingBarSpec.bottomGapDp(navigationInsetDp)

/** 复制宿主 `officialBarBottomInset`：宽扁底栏（非迷你）的底部外距。 */
@Composable
private fun officialRootBarBottomInset(): Dp {
    val density = LocalDensity.current
    return with(density) {
        val systemBottom = maxOf(
            WindowInsets.navigationBars.getBottom(this),
            WindowInsets.captionBar.getBottom(this),
        ).toDp()
        when {
            systemBottom <= 16.dp -> 20.dp
            systemBottom >= 28.dp -> systemBottom
            else -> 12.dp + systemBottom
        }
    }
}

/** 与宿主 `SharedTabBar` 底部一致：迷你=导航栏+8/28dp，宽扁=官方底边距。 */
@Composable
internal fun rootBarBottomPadding(floating: Boolean): Dp {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return if (floating) {
        val navInsetPx = with(LocalDensity.current) { nav.roundToPx() }
        nav + hostBottomGap(if (navInsetPx > 0) 1 else 0).dp
    } else officialRootBarBottomInset()
}

@Composable
internal fun rootBarHeight(floating: Boolean): Dp {
    val face = barFace(floating)
    return rootBarBottomPadding(floating) + face.capsule
}

/**
 * 宿主 `MainTabBar` / `SharedTabBar` 的 LeePark 四入口版本。
 * 共用 `leepark_theme` 的 floatingBar / liquidGlass / blur / theme / accent：
 *  - 迷你底栏：64dp 圆形玻璃胶囊，选中项为滑块药丸，无选中项实心底。
 *  - 宽扁底栏：54dp 宽胶囊，两侧 12dp，药丸 48dp。
 *  - 模糊：宿主 `catalogBlur` + 半径 16dp；液态玻璃：宿主 `liquidGlass` + 边缘折射。
 *  - 无模糊/玻璃：宿主卡片色实心底。
 */
@Composable
internal fun ParkRootBar(
    selected: Int,
    tr: (String) -> String,
    select: (Int) -> Unit,
    badges: List<Int>,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
) {
    val appearance = LocalParkAppearance.current
    val hostAppearance = remember(appearance) { appearance.toHostAppearance() }
    val effect = remember(hostAppearance) { AppearancePolicy.effective(hostAppearance, Build.VERSION.SDK_INT) }
    val colors = MiuixTheme.colorScheme
    val face = barFace(appearance.floatingBar)
    val glassOn = effect.glass && backdrop != null && Build.VERSION.SDK_INT >= Appearance.GLASS_SDK && isRuntimeShaderSupported()
    val blurOn = !glassOn && effect.blur && backdrop != null && Build.VERSION.SDK_INT >= Appearance.BLUR_SDK && isRuntimeShaderSupported()
    val card = GroupedSurface.card(colors)
    val fill = if (card.red + card.green + card.blue > 1.5f) colors.surfaceContainerHigh else colors.surfaceContainerHighest
    val hairline = Color.White.copy(alpha = if (glassOn) 0.16f else 0.10f)
    val pill = if (glassOn) {
        if (colors.onSurface.luminance() > 0.6f) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    } else if (card.red + card.green + card.blue > 1.5f) {
        colors.surfaceContainerHigh
    } else colors.surfaceContainerHighest
    val contentColor = colors.onSurface
    val bottomPad = rootBarBottomPadding(appearance.floatingBar)
    val fraction by animateFloatAsState(
        targetValue = selected.coerceIn(0, rootLabels.lastIndex).toFloat(),
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "rootBarPill",
    )
    val shape: Shape = CircleShape
    val shapeOf = remember { { CircleShape } }
    val rim = remember { rootBarEdge }
    val glassEffects: BackdropEffectScope.() -> Unit = remember { { liquidGlass() } }
    val glassSurface: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(colors) {
        { drawRect(colors.surfaceContainer.copy(alpha = 0.4f)) }
    }
    val glassFront: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = remember(rim) {
        { drawEdgeStroke(shape = CircleShape, stroke = rim, alpha = 0.75f) }
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = bottomPad),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val labelDp = rootWidestLabelDp()
            val metrics = if (appearance.floatingBar) {
                FloatingBarSpec.metrics(rootLabels.size, maxWidth.value, labelDp)
            } else {
                DockedBarSpec.metrics(rootLabels.size, maxWidth.value)
            }
            val capsuleWidth = metrics.capsuleDp.dp
            val itemWidth = metrics.itemDp.dp
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(capsuleWidth)
                    .height(face.capsule)
                    .then(
                        when {
                            glassOn && backdrop != null -> Modifier.drawBackdrop(
                                backdrop = backdrop,
                                shape = shapeOf,
                                effects = glassEffects,
                                onDrawFront = glassFront,
                                onDrawSurface = glassSurface,
                            )
                            blurOn && backdrop != null -> Modifier.catalogBlur(
                                backdrop = backdrop,
                                shape = shape,
                                tint = colors.surfaceContainer.copy(alpha = 0.4f),
                                highlight = BlurFillHighlight,
                                radius = BlurOnlyRadius,
                            )
                            else -> Modifier
                                .clip(CircleShape)
                                .background(card)
                                .border(1.dp, hairline, CircleShape)
                        },
                    ),
            ) {
                // 选中药丸：跟随宿主几何与颜色，滑动而不是瞬移。
                val offsetPx = with(LocalDensity.current) {
                    (face.inner + itemWidth * fraction - face.overhang).toPx()
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .graphicsLayer { translationX = offsetPx }
                        .width(itemWidth + face.overhang * 2)
                        .height(face.pill)
                        .clip(CircleShape)
                        .background(pill)
                        .then(if (glassOn) Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape) else Modifier),
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .selectableGroup()
                        .padding(face.inner),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rootLabels.forEachIndexed { i, label ->
                        val active = i == selected
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .selectable(selected = active, role = Role.Tab, onClick = { select(i) }),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(face.gap, Alignment.CenterVertically),
                        ) {
                            val count = badges.getOrNull(i) ?: 0
                            BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
                                Icon(
                                    painterResource(if (active) activeIcons[i] else rootIcons[i]),
                                    contentDescription = null,
                                    modifier = Modifier.size(face.icon),
                                    tint = contentColor,
                                )
                            }
                            Text(
                                tr(label),
                                color = contentColor,
                                fontSize = face.label,
                                lineHeight = face.line,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rootWidestLabelDp(): Float {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current
    val widest = rootLabels.maxOf { label ->
        measurer.measure(
            text = label,
            style = androidx.compose.ui.text.TextStyle(
                fontSize = FloatingBarSpec.LABEL_SP.sp,
                lineHeight = FloatingBarSpec.LABEL_LINE_SP.sp,
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        ).size.width
    }
    return with(density) { widest.toDp().value }
}
