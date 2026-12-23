package com.holyvideo.app.ui.compose

import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.shell.MotionPace
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private const val MORPH_PREFS = "leepark_morph_entry"
private const val KEY_DISGUISED = "disguised"
private const val KEY_DISGUISED_HINTED = "disguised_hinted"
private val SPARK_ACCENT_END = Color(0xFF7C5CFF)

internal object LeeParkMorphPrefs {
    fun readDisguised(context: Context): Boolean =
        context.getSharedPreferences(MORPH_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DISGUISED, false)

    fun saveDisguised(context: Context, disguised: Boolean): Boolean {
        val prefs = context.getSharedPreferences(MORPH_PREFS, Context.MODE_PRIVATE)
        val firstHint = disguised && !prefs.getBoolean(KEY_DISGUISED_HINTED, false)
        prefs.edit()
            .putBoolean(KEY_DISGUISED, disguised)
            .apply { if (firstHint) putBoolean(KEY_DISGUISED_HINTED, true) }
            .apply()
        return firstHint
    }
}

/**
 * 资源页顶栏星芒胶囊（方案 2）：
 * - 展开态（顶部且未伪装）：星芒 + Park，每 2.8s 低饱和白光斜向扫过；
 * - 折叠态（scroll >= 24dp）：平滑收拢为 34dp 圆形液态光珠；
 * - 伪装态（长按 0.5s 切换）：极简磨砂微光圆钮，仍可单击直达 LeePark。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LeeParkMorphCapsule(
    collapsed: Boolean,
    disguised: Boolean,
    paused: Boolean,
    onToggleDisguised: () -> Unit,
    onTrigger: () -> Unit,
    onAnchorMeasured: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val dark = catalogWashDark()
    val haptic = LocalHapticFeedback.current
    val motionOn = rememberAnimatorScale() > 0f
    val glassOn = Build.VERSION.SDK_INT >= Appearance.BLUR_SDK && catalogPageSamplesGlass()
    val backdrop = LocalCatalogContentBackdrop.current ?: LocalCatalogPageBackdrop.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val compact = collapsed || disguised
    val accent = colors.primary
    val showShimmer = !disguised && !paused && motionOn

    val animMs = if (motionOn) MotionPace.tweenMs(220) else 0
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && motionOn) 0.93f else 1f,
        animationSpec = if (motionOn) spring(dampingRatio = 0.8f, stiffness = 620f) else tween(0),
        label = "morphCapsulePress",
    )
    val horizontalPad by animateDpAsState(
        targetValue = if (compact) 0.dp else 10.dp,
        animationSpec = tween(animMs, easing = FastOutSlowInEasing),
        label = "morphCapsulePad",
    )
    val capsuleWidth by animateDpAsState(
        targetValue = if (compact) 34.dp else 80.dp,
        animationSpec = if (motionOn) spring(dampingRatio = 0.82f, stiffness = 420f) else tween(0),
        label = "morphCapsuleWidth",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            disguised -> Color.White.copy(alpha = if (dark) 0.14f else 0.36f)
            glassOn -> Color.White.copy(alpha = if (dark) 0.28f else 0.56f)
            else -> accent.copy(alpha = 0.26f)
        },
        animationSpec = tween(animMs),
        label = "morphCapsuleBorder",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            disguised -> colors.onSurface.copy(alpha = 0.72f)
            glassOn -> if (dark) Color.White else accent
            else -> accent
        },
        animationSpec = tween(animMs),
        label = "morphCapsuleTint",
    )

    val shimmer = remember { Animatable(-1f) }
    LaunchedEffect(showShimmer) {
        if (!showShimmer) {
            shimmer.snapTo(-1f)
            return@LaunchedEffect
        }
        // 每 2.8s 扫光一次（2.1s 静止 + 0.7s 扫光），避免常驻无限动画消耗帧率并阻塞测试 idleFor。
        while (true) {
            shimmer.snapTo(-1f)
            delay(2100L)
            shimmer.snapTo(-0.6f)
            shimmer.animateTo(
                targetValue = 1.6f,
                animationSpec = tween(durationMillis = 700, easing = LinearEasing),
            )
        }
    }

    val surfaceHigh = colors.surfaceContainerHigh
    val bgBrush = remember(accent, surfaceHigh, disguised, glassOn, dark) {
        when {
            disguised -> Brush.linearGradient(
                listOf(
                    surfaceHigh.copy(alpha = if (dark) 0.45f else 0.65f),
                    surfaceHigh.copy(alpha = if (dark) 0.32f else 0.48f),
                ),
            )
            glassOn -> Brush.linearGradient(
                listOf(
                    accent.copy(alpha = 0.22f),
                    SPARK_ACCENT_END.copy(alpha = 0.22f),
                ),
            )
            else -> Brush.linearGradient(
                listOf(accent.copy(alpha = 0.14f), accent.copy(alpha = 0.14f)),
            )
        }
    }

    val glassModifier = if (glassOn && backdrop != null) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { CircleShape },
            effects = {
                val radius = 14.dp.toPx()
                blur(radius, radius)
            },
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .height(34.dp)
            .width(capsuleWidth)
            .onGloballyPositioned { coords -> onAnchorMeasured(coords.boundsInRoot()) }
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .then(glassModifier)
            .background(bgBrush)
            .drawWithContent {
                drawContent()
                val shimmerProgress = shimmer.value
                if (shimmerProgress in -0.4f..1.4f) {
                    val x = size.width * shimmerProgress
                    val band = size.width * 0.55f
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (dark) 0.26f else 0.42f),
                                Color.Transparent,
                            ),
                            start = Offset(x - band, 0f),
                            end = Offset(x + band, size.height),
                        ),
                    )
                }
            }
            .border(1.dp, borderColor, CircleShape)
            .semantics {
                role = Role.Button
                contentDescription = if (disguised) "LeePark" else "秘密基地"
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = androidx.compose.foundation.LocalIndication.current,
                enabled = !paused,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTrigger()
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleDisguised()
                },
            )
            .testTag("leepark-morph-capsule"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = horizontalPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            SparkleStarIcon(
                color = iconTint,
                minimal = disguised,
                modifier = Modifier.size(if (disguised) 16.dp else 18.dp),
            )
            AnimatedVisibility(
                visible = !compact,
                enter = fadeIn(tween(animMs)) + expandHorizontally(tween(animMs)),
                exit = fadeOut(tween(animMs / 2)) + shrinkHorizontally(tween(animMs)),
            ) {
                Text(
                    text = "Park",
                    modifier = Modifier.padding(start = 4.dp),
                    color = if (glassOn && dark) Color.White else colors.onSurface,
                    style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                )
            }
        }
    }
}

/** 绘制精致四角星芒图标（伪装态收敛为极简微光圆点 + 星核）。 */
@Composable
private fun SparkleStarIcon(
    color: Color,
    minimal: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (minimal) {
            drawCircle(
                color = color.copy(alpha = 0.24f),
                radius = minOf(w, h) * 0.42f,
            )
            drawCircle(
                color = color,
                radius = minOf(w, h) * 0.16f,
            )
            return@Canvas
        }
        fun addFourPointStar(path: Path, cx: Float, cy: Float, r: Float, inner: Float) {
            path.moveTo(cx, cy - r)
            path.quadraticTo(cx + inner, cy - inner, cx + r, cy)
            path.quadraticTo(cx + inner, cy + inner, cx, cy + r)
            path.quadraticTo(cx - inner, cy + inner, cx - r, cy)
            path.quadraticTo(cx - inner, cy - inner, cx, cy - r)
            path.close()
        }
        val main = Path().apply {
            addFourPointStar(this, w * 0.45f, h * 0.54f, minOf(w, h) * 0.40f, minOf(w, h) * 0.085f)
        }
        drawPath(main, color = color)
        val sub = Path().apply {
            addFourPointStar(this, w * 0.78f, h * 0.23f, minOf(w, h) * 0.17f, minOf(w, h) * 0.04f)
        }
        drawPath(sub, color = color.copy(alpha = 0.85f))
    }
}

/**
 * 顶栏星芒胶囊共享元素液态膨胀覆盖层（挂载在 HolyPage.pageOverlay）：
 * - 0–90ms：微压蓄能并提前释放主进程播放器；
 * - 90–420ms：由胶囊边界弹簧膨胀至全屏，衔接 CatalogWashTone；
 * - 覆盖达 92% 时触发零系统默认转场的 openLeePark；
 * - 系统关闭动效时直接零延迟启动。
 */
@Composable
internal fun LeeParkMorphOverlay(
    active: Boolean,
    anchorRect: Rect?,
    onProgress: (Float) -> Unit,
    onLaunched: () -> Unit,
) {
    if (!active) return
    val context = LocalContext.current
    val dark = catalogWashDark()
    val colors = MiuixTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val motionOn = rememberAnimatorScale() > 0f
    val progress = remember { Animatable(0f) }
    val pulseScale = remember { Animatable(1f) }
    var launched by remember { mutableStateOf(false) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        releaseLeeParkPlayers(context)
        if (!motionOn || anchorRect == null || anchorRect.isEmpty) {
            onProgress(1f)
            if (!launched) {
                launched = true
                openLeePark(context, skipDefaultTransition = true, morphEntry = true, darkTheme = dark)
                onLaunched()
            }
            return@LaunchedEffect
        }
        // 阶段 1：微压蓄能（0-90ms）
        pulseScale.animateTo(0.93f, tween(MotionPace.tweenMs(90), easing = FastOutSlowInEasing))
        // 阶段 2：弹簧液态膨胀至全屏（90-420ms）
        val hapticJob = launch {
            delay(MotionPace.tweenMs(140).toLong())
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        val expandJob = launch {
            pulseScale.animateTo(1f, tween(MotionPace.tweenMs(120)))
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
        ) {
            val clamped = value.coerceIn(0f, 1f)
            onProgress(clamped)
            if (clamped >= 0.92f && !launched) {
                launched = true
                openLeePark(context, skipDefaultTransition = true, morphEntry = true, darkTheme = dark)
                onLaunched()
            }
        }
        expandJob.join()
        hapticJob.cancel()
        if (!launched) {
            launched = true
            openLeePark(context, skipDefaultTransition = true, morphEntry = true, darkTheme = dark)
            onLaunched()
        }
    }

    val startRect = anchorRect ?: return
    val plateColor = CatalogWashTone.plate(dark)
    val accent = colors.primary
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val fullH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val p = progress.value.coerceIn(0f, 1f)
        val left = androidx.compose.ui.util.lerp(startRect.left, 0f, p)
        val top = androidx.compose.ui.util.lerp(startRect.top, 0f, p)
        val width = androidx.compose.ui.util.lerp(startRect.width, fullW, p)
        val height = androidx.compose.ui.util.lerp(startRect.height, fullH, p)
        val corner = if (p > 0.94f) lerp(34.dp, 0.dp, ((p - 0.94f) / 0.06f).coerceIn(0f, 1f))
            else lerp(17.dp, 34.dp, p)
        val shape = RoundedCornerShape(corner)
        val accentAlpha = (0.34f * (1f - p)).coerceIn(0f, 0.34f)
        val plateAlpha = (0.28f + 0.72f * p).coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .size(
                    width = with(density) { width.toDp() },
                    height = with(density) { height.toDp() },
                )
                .graphicsLayer {
                    scaleX = pulseScale.value
                    scaleY = pulseScale.value
                }
                .clip(shape)
                .background(plateColor.copy(alpha = plateAlpha))
                .background(
                    Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = accentAlpha),
                            SPARK_ACCENT_END.copy(alpha = accentAlpha),
                        ),
                    ),
                )
                .border(
                    width = (1f * (1f - p)).dp,
                    color = Color.White.copy(alpha = (0.45f * (1f - p)).coerceIn(0f, 1f)),
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (p < 0.7f) {
                SparkleStarIcon(
                    color = if (dark) Color.White.copy(alpha = 1f - p / 0.7f)
                    else accent.copy(alpha = 1f - p / 0.7f),
                    minimal = false,
                    modifier = Modifier
                        .size(lerp(18.dp, 56.dp, p))
                        .graphicsLayer { alpha = (1f - p / 0.7f).coerceIn(0f, 1f) },
                )
            }
        }
    }
}

internal fun showMorphDisguiseToast(context: Context, disguised: Boolean) {
    val message = if (disguised) {
        "已切换极简光点模式，长按可随时恢复"
    } else {
        "已恢复星芒胶囊模式"
    }
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
