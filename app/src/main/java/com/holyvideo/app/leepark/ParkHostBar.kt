package com.holyvideo.app.leepark

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 与宿主 HolyVideo `MainTabBar` 对齐的底栏几何/动效移植（PlainCapsule 实色样式）。
 * 数值与宿主 `FloatingBarSpec` / `DockedBarSpec` / `MotionPace` / `IndicatorGlide` /
 * `TabPress` 完全一致；LeePark 只需要在宿主 3 项基础上多容纳一项（共 4 项：发现/收藏/下载/我的）。
 */
object ParkFloatingBarSpec {
    const val SIDE_DP = 28
    const val CAPSULE_DP = 64
    const val INNER_DP = 4
    const val ITEM_DP = 76
    const val REFERENCE_TABS = 4
    const val ICON_DP = 24
    const val LABEL_SP = 11
    const val LABEL_LINE_SP = 14
    const val LABEL_GAP_DP = 1
    const val PILL_DP = 56
    const val BOTTOM_GAP_DP = 8
    const val BOTTOM_GAP_WITHOUT_NAV_DP = 28

    fun bottomGapDp(navigationInsetDp: Int): Int =
        if (navigationInsetDp > 0) BOTTOM_GAP_DP else BOTTOM_GAP_WITHOUT_NAV_DP

    fun referenceItemDp(availableDp: Float, contentMinDp: Float = 0f): Float {
        val floor = maxOf(ITEM_DP.toFloat(), contentMinDp)
        val reserved = SIDE_DP * 2f + INNER_DP * 2f
        val wanted = floor * REFERENCE_TABS + INNER_DP * 2f + SIDE_DP * 2f
        if (availableDp >= wanted) return floor
        val content = (availableDp - reserved).coerceAtLeast(0f)
        return content / REFERENCE_TABS
    }

    fun metrics(tabCount: Int, availableDp: Float, contentMinDp: Float = 0f): ParkCapsuleMetrics {
        val count = tabCount.coerceAtLeast(1)
        val inner = INNER_DP.toFloat()
        val available = availableDp.coerceAtLeast(0f)
        if (available <= inner * 2f) {
            return ParkCapsuleMetrics(0f, inner, available, 0f)
        }
        var item = referenceItemDp(available, contentMinDp)
        var capsule = item * count + inner * 2f
        if (capsule > available) {
            item = ((available - inner * 2f) / count).coerceAtLeast(0f)
            capsule = item * count + inner * 2f
        }
        val side = ((available - capsule) / 2f).coerceAtLeast(0f)
        return ParkCapsuleMetrics(item, inner, capsule, side)
    }
}

object ParkDockedBarSpec {
    const val SIDE_DP = 12
    const val CAPSULE_DP = 54
    const val INNER_DP = 8
    const val ICON_DP = 25
    const val LABEL_DP = 11
    const val LARGE_LABEL_DP = 16
    const val LARGE_FONT_SCALE = 1.6f
    const val LABEL_LINE_DP = 14
    const val LARGE_LABEL_LINE_DP = 20
    const val LABEL_GAP_DP = 1
    const val PILL_DP = 48
    const val OVERHANG_DP = 5

    fun labelDp(fontScale: Float): Int =
        if (fontScale >= LARGE_FONT_SCALE) LARGE_LABEL_DP else LABEL_DP

    fun labelLineDp(fontScale: Float): Int =
        if (fontScale >= LARGE_FONT_SCALE) LARGE_LABEL_LINE_DP else LABEL_LINE_DP

    fun metrics(tabCount: Int, availableDp: Float): ParkCapsuleMetrics {
        val count = tabCount.coerceAtLeast(1)
        val inner = INNER_DP.toFloat()
        val side = SIDE_DP.toFloat()
        val available = availableDp.coerceAtLeast(0f)
        val capsule = (available - side * 2f).coerceAtLeast(0f)
        val item = if (capsule <= inner * 2f) 0f else ((capsule - inner * 2f) / count).coerceAtLeast(0f)
        return ParkCapsuleMetrics(item, inner, item * count + inner * 2f, side)
    }
}

data class ParkCapsuleMetrics(
    val itemDp: Float,
    val innerDp: Float,
    val capsuleDp: Float,
    val sideDp: Float,
)

private data class ParkFace(
    val capsule: Dp,
    val inner: Dp,
    val pill: Dp,
    val icon: Dp,
    val overhang: Dp,
    val label: TextUnit,
    val line: TextUnit,
    val gap: Dp,
)

@Composable
private fun parkFace(mini: Boolean): ParkFace {
    if (mini) {
        return ParkFace(
            capsule = ParkFloatingBarSpec.CAPSULE_DP.dp,
            inner = ParkFloatingBarSpec.INNER_DP.dp,
            pill = ParkFloatingBarSpec.PILL_DP.dp,
            icon = ParkFloatingBarSpec.ICON_DP.dp,
            overhang = 0.dp,
            label = ParkFloatingBarSpec.LABEL_SP.sp,
            line = ParkFloatingBarSpec.LABEL_LINE_SP.sp,
            gap = ParkFloatingBarSpec.LABEL_GAP_DP.dp,
        )
    }
    val density = LocalDensity.current
    val labelDp = ParkDockedBarSpec.labelDp(density.fontScale)
    val lineDp = ParkDockedBarSpec.labelLineDp(density.fontScale)
    return ParkFace(
        capsule = ParkDockedBarSpec.CAPSULE_DP.dp,
        inner = ParkDockedBarSpec.INNER_DP.dp,
        pill = ParkDockedBarSpec.PILL_DP.dp,
        icon = ParkDockedBarSpec.ICON_DP.dp,
        overhang = ParkDockedBarSpec.OVERHANG_DP.dp,
        label = with(density) { labelDp.dp.toSp() },
        line = with(density) { lineDp.dp.toSp() },
        gap = ParkDockedBarSpec.LABEL_GAP_DP.dp,
    )
}

// ---------------- 宿主 IndicatorGlide / IndicatorMotion 的成对移植 ----------------

private class ParkSpringRun(
    private val stiffness: Float,
    private val dampingRatio: Float,
    private val threshold: Float,
    private val velocityThreshold: Float,
) {
    var value: Float = 0f
    var velocity: Float = 0f
    var target: Float = 0f

    fun step(dtSec: Float): Boolean {
        if (dtSec <= 0f) return resting()
        val omega = sqrt(stiffness)
        val x0 = value - target
        val v0 = velocity
        val zeta = dampingRatio
        if (zeta >= 0.999f) {
            val decay = exp(-omega * dtSec)
            val a = x0
            val b = v0 + omega * x0
            val next = (a + b * dtSec) * decay
            value = target + next
            velocity = (b - omega * (a + b * dtSec)) * decay
        } else {
            val wd = omega * sqrt((1f - zeta * zeta).coerceAtLeast(0f))
            val decay = exp(-zeta * omega * dtSec)
            val c = cos(wd * dtSec)
            val s = sin(wd * dtSec)
            val a = x0
            val b = (v0 + zeta * omega * x0) / wd
            val next = decay * (a * c + b * s)
            value = target + next
            velocity = decay * (
                (-zeta * omega * a + b * wd) * c +
                    (-zeta * omega * b - a * wd) * s
                )
        }
        if (resting()) {
            value = target
            velocity = 0f
            return true
        }
        return false
    }

    fun resting(): Boolean =
        abs(value - target) <= threshold && abs(velocity) <= velocityThreshold
}

private class ParkIndicatorGlide(initial: Float) {
    private val spring = ParkSpringRun(
        stiffness = 322.2f / (1.10f * 1.10f),
        dampingRatio = 32.31f / (2f * sqrt(322.2f)),
        threshold = 0.001f,
        velocityThreshold = 0.05f,
    )
    var position: Float = initial
        private set
    private var to: Float = initial
    private var lastNs: Long = 0L
    var settled: Boolean = true
        private set

    init {
        spring.value = initial
        spring.target = initial
    }

    fun snap(value: Float) = rest(value)

    fun place(value: Float) = rest(value)

    fun retarget(value: Float, nowNs: Long) {
        if (settled && position == value) {
            to = value
            return
        }
        val same = !settled && to == value
        to = value
        spring.target = value
        if (!same) spring.velocity = 0f
        lastNs = nowNs
        if (abs(position - value) <= 0.001f) rest(value) else settled = false
    }

    fun frame(nowNs: Long, durationScale: Float = 1f): Float {
        if (settled) return position
        if (durationScale <= 0f) {
            rest(to)
            return position
        }
        val dt = (nowNs - lastNs).coerceAtLeast(0L) / 1_000_000_000f / durationScale
        lastNs = nowNs
        if (dt <= 0f) return position
        val before = position
        spring.step(dt)
        val next = spring.value
        val crossed = (to - before) * (to - next) < 0f
        if (crossed || spring.resting()) rest(to) else position = next
        return position
    }

    private fun rest(value: Float) {
        position = value
        to = value
        spring.value = value
        spring.velocity = 0f
        spring.target = value
        settled = true
    }
}

private class ParkIndicatorClock(initial: Float) {
    val glide = ParkIndicatorGlide(initial)
    var position by mutableFloatStateOf(initial)
        private set

    fun place(value: Float) {
        glide.place(value)
        position = glide.position
    }

    fun publish() {
        position = glide.position
    }

    fun publishFrame(nowNs: Long, durationScale: Float = 1f) {
        position = glide.frame(nowNs, durationScale)
    }
}

@Composable
private fun rememberParkAnimatorScale(): Float {
    val resolver = LocalContext.current.contentResolver
    return remember {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE) }.getOrDefault(1f)
    }
}

@Composable
private fun parkDriveIndicator(clock: ParkIndicatorClock, target: Float, motion: Boolean): Float {
    val durationScale = rememberParkAnimatorScale()
    LaunchedEffect(target, motion, durationScale) {
        if (!motion || durationScale <= 0f) {
            clock.glide.snap(target)
            clock.publish()
            return@LaunchedEffect
        }
        var primed = false
        while (!clock.glide.settled || !primed) {
            withFrameNanos { now ->
                if (!primed) {
                    clock.glide.retarget(target, now)
                    primed = true
                }
                clock.publishFrame(now, durationScale)
            }
            if (primed && clock.glide.settled) break
        }
    }
    return clock.position
}

// ---------------- 宿主 BarHit / TabPress 移植 ----------------

private object ParkBarHit {
    fun pointerIndex(
        positionX: Float,
        tabWidthPx: Float,
        totalWidthPx: Float,
        paddingPx: Float,
        isLtr: Boolean,
        count: Int,
    ): Float {
        if (count <= 1 || tabWidthPx <= 0f) return 0f
        val logicalX = if (isLtr) positionX else totalWidthPx - positionX
        return ((logicalX - paddingPx) / tabWidthPx).coerceIn(0f, (count - 1).toFloat())
    }

    fun cellIndex(
        positionX: Float,
        tabWidthPx: Float,
        totalWidthPx: Float,
        paddingPx: Float,
        isLtr: Boolean,
        count: Int,
    ): Int {
        val last = (count - 1).coerceAtLeast(0)
        if (count <= 1 || tabWidthPx <= 0f) return 0
        return pointerIndex(positionX, tabWidthPx, totalWidthPx, paddingPx, isLtr, count)
            .toInt().coerceIn(0, last)
    }

    fun indexOnRelease(
        downX: Float,
        upX: Float,
        slopPx: Float,
        tabWidthPx: Float,
        totalWidthPx: Float,
        paddingPx: Float,
        isLtr: Boolean,
        count: Int,
        released: Boolean,
    ): Int? {
        if (!released || count <= 0) return null
        val moved = abs(upX - downX) > slopPx
        val index = if (moved) {
            pointerIndex(upX, tabWidthPx, totalWidthPx, paddingPx, isLtr, count).roundToInt()
        } else {
            cellIndex(downX, tabWidthPx, totalWidthPx, paddingPx, isLtr, count)
        }
        return index.coerceIn(0, (count - 1).coerceAtLeast(0))
    }
}

private fun Modifier.parkTabPress(
    count: Int,
    tabWidthPx: () -> Float,
    totalWidthPx: () -> Float,
    paddingPx: Float,
    isLtr: Boolean,
    slopPx: Float,
    onIndex: (Int) -> Unit,
): Modifier {
    if (count <= 0) return this
    return pointerInput(count, isLtr, paddingPx, slopPx) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var upX = down.position.x
            var released = false
            val pointer = down.id
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pointer } ?: break
                upX = change.position.x
                if (!change.pressed || change.changedToUpIgnoreConsumed()) {
                    released = true
                    break
                }
            }
            val index = ParkBarHit.indexOnRelease(
                downX = down.position.x,
                upX = upX,
                slopPx = slopPx,
                tabWidthPx = tabWidthPx(),
                totalWidthPx = totalWidthPx(),
                paddingPx = paddingPx,
                isLtr = isLtr,
                count = count,
                released = released,
            )
            if (index != null) onIndex(index)
        }
    }
}

@Composable
private fun parkOfficialBarBottomInset(): Dp {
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

@Composable
private fun parkWidestLabelDp(items: List<Pair<String, String>>): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val widest = items.maxOfOrNull { item ->
        measurer.measure(
            text = item.first,
            style = TextStyle(
                fontSize = ParkFloatingBarSpec.LABEL_SP.sp,
                lineHeight = ParkFloatingBarSpec.LABEL_LINE_SP.sp,
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        ).size.width
    } ?: 0
    return with(density) { widest.toDp().value }
}

/**
 * 宿主同款悬浮胶囊底栏（PlainCapsule 实色样式）：滑动 pill 指示器、
 * 宿主 MotionPace 弹簧（1.10x 时间轴）、拖动/点击选标签、同尺寸与内边距。
 * [items] 为 (标签, 图标名) 列表；LeePark 为 4 项（比宿主多一项）。
 */
@Composable
fun ParkFloatingBar(
    items: List<Pair<String, String>>,
    selected: Int,
    badges: List<Int> = emptyList(),
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
) {
    if (items.isEmpty()) return
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val appearance = remember(context) { ParkAppearance.read(context) }
    val mini = appearance.floatingBar
    val face = parkFace(mini)
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val slop = LocalViewConfiguration.current.touchSlop
    val animatorScale = rememberParkAnimatorScale()
    val motion = animatorScale > 0f
    val target = selected.coerceIn(0, items.lastIndex).toFloat()
    val clock = remember(target) { ParkIndicatorClock(target) }
    val highlight = parkDriveIndicator(clock, target, motion)
    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    val paddingPx = with(density) { face.inner.toPx() }
    val overhangPx = with(density) { face.overhang.toPx() }
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gap = ParkFloatingBarSpec.bottomGapDp(if (nav > 0.dp) 1 else 0).dp
    val bottomPad = if (mini) nav + gap else parkOfficialBarBottomInset()
    val fill = ParkSurfaces.card(colors)
    val pill = if (fill.red + fill.green + fill.blue > 1.5f) colors.surfaceContainerHigh else colors.surfaceContainerHighest
    val glyph = colors.onSurface
    val glassActive = (appearance.glass || appearance.blur) && backdrop != null && Build.VERSION.SDK_INT >= 33
    val blurRadiusPx = with(density) { 16.dp.toPx() }
    val capsuleSurface = if (glassActive) {
        Modifier
            .drawBackdrop(
                backdrop = backdrop!!,
                shape = { CircleShape },
                effects = { blur(blurRadiusPx, blurRadiusPx) },
                onDrawSurface = {
                    drawRect(fill.copy(alpha = if (appearance.glass) 0.58f else 0.68f))
                },
            )
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = if (appearance.glass) 0.16f else 0.10f),
                shape = CircleShape,
            )
    } else {
        Modifier
            .clip(CircleShape)
            .background(fill)
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.10f),
                shape = CircleShape,
            )
    }
    val labelDp = parkWidestLabelDp(items)
    Column(
        modifier.fillMaxWidth().padding(bottom = bottomPad),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val metrics = if (mini) {
                ParkFloatingBarSpec.metrics(items.size, maxWidth.value, labelDp)
            } else {
                ParkDockedBarSpec.metrics(items.size, maxWidth.value)
            }
            val item = metrics.itemDp.dp
            Box(
                Modifier
                    .align(Alignment.Center)
                    .width(metrics.capsuleDp.dp)
                    .height(face.capsule)
                    .then(capsuleSurface),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .graphicsLayer {
                            translationX = paddingPx + item.toPx() * highlight - overhangPx
                        }
                        .width(item + face.overhang * 2)
                        .height(face.pill)
                        .background(pill, CircleShape),
                )
                Row(
                    Modifier
                        .fillMaxSize()
                        .onSizeChanged { totalWidthPx = it.width.toFloat() }
                        .parkTabPress(
                            count = items.size,
                            tabWidthPx = { ((totalWidthPx - paddingPx * 2f) / items.size).coerceAtLeast(0f) },
                            totalWidthPx = { totalWidthPx },
                            paddingPx = paddingPx,
                            isLtr = isLtr,
                            slopPx = slop,
                            onIndex = { index -> onSelect(index.coerceIn(0, items.lastIndex)) },
                        )
                        .padding(face.inner)
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items.forEachIndexed { index, (label, icon) ->
                        val active = selected == index
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .semantics(mergeDescendants = true) {
                                    this.selected = active
                                    role = Role.Tab
                                    onClick {
                                        onSelect(index)
                                        true
                                    }
                                },
                            verticalArrangement = Arrangement.spacedBy(face.gap, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box {
                                ParkIcon(icon, glyph, Modifier.size(face.icon), filled = active && icon == "favorite")
                                val badge = badges.getOrNull(index) ?: 0
                                if (badge > 0) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 8.dp, y = (-5).dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.error)
                                            .padding(horizontal = 4.dp),
                                    ) {
                                        Text(
                                            if (badge > 99) "99+" else badge.toString(),
                                            color = Color.White,
                                            style = TextStyle(
                                                fontSize = 9.sp,
                                                lineHeight = 12.sp,
                                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                            ),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            Text(
                                label,
                                color = glyph,
                                fontSize = face.label,
                                lineHeight = face.line,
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
