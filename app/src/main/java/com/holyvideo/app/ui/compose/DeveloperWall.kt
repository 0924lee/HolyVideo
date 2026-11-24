/*
 * Copyright 2026 Duck Apps Contributor
 * If you have any questions, suggestions, or other inquiries, please email Eltavine <me@eltavine.com>.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Modified in 2026 for HolyVideo. The drag, pinch, fling, and edge fade
 * follow the Duck Detector contributor wall. The card uses HolyVideo's
 * Miuix group, and a vertical drag the wall cannot pan is not consumed.
 */

package com.holyvideo.app.ui.compose

import android.os.Build
import android.widget.ImageView
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.load
import coil.request.CachePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.ui.compose.effect.AboutCardBlend
import com.holyvideo.app.ui.compose.liquid.BlurFillHighlight
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.max

private val WallOffsetSaver = listSaver<Offset, Float>(
    save = { listOf(it.x, it.y) },
    restore = { Offset(it[0], it[1]) },
)

/** True when the developer card is sampling the about-page backdrop. */
internal var aboutDeveloperBlur: Boolean = false

internal fun developerCardUsesBlur(sdk: Int, supported: Boolean): Boolean =
    sdk >= Appearance.BLUR_SDK && supported

/** Translucent plate used when runtime blur is unavailable. Not opaque white or black. */
internal fun developerCardFallback(dark: Boolean): Color =
    if (dark) Color(0xFF1C1C1E).copy(alpha = 0.46f) else Color.White.copy(alpha = 0.5f)

@Composable
internal fun DeveloperSection(
    backdrop: LayerBackdrop? = null,
    onSelect: (Developer) -> Unit,
) {
    val context = LocalContext.current
    var developers by remember { mutableStateOf(Developers.shipped()) }
    LaunchedEffect(Unit) {
        ScreenLog.action("settings", "developers")
        val loaded = withContext(Dispatchers.IO) {
            runCatching { DeveloperDirectory.load(context.filesDir) }.getOrElse {
                DeveloperLoad(Developers.shipped(), failed = true)
            }
        }
        if (loaded.failed) ScreenLog.fail("settings", "developer-load")
        developers = loaded.developers
    }
    DeveloperSectionContent(developers, backdrop, onSelect)
}

@Composable
internal fun DeveloperSectionContent(
    developers: List<Developer>,
    backdrop: LayerBackdrop? = null,
    onSelect: (Developer) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "开发者",
            modifier = Modifier.weight(1f),
            color = colors.primary,
            style = styles.footnote1,
            maxLines = 1,
        )
        Surface(shape = RoundedCornerShape(999.dp), color = colors.surfaceContainer) {
            Text(
                developers.size.toString(),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                color = colors.onSurface,
                style = styles.body2,
                maxLines = 1,
            )
        }
    }
    if (developers.isEmpty()) {
        GroupCard {
            Text(
                "还没有可核对的开发者。",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                color = colors.onSurfaceVariantSummary,
                style = styles.footnote1,
            )
        }
        return
    }
    DeveloperAvatarCard(backdrop) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DeveloperWall(developers, onSelect)
            Text(
                "拖动浏览，双指缩放，点头像查看详情",
                color = colors.onSurfaceVariantSummary,
                style = styles.footnote1,
            )
        }
    }
    DeveloperWordmark(developers.map { it.name })
}

@Composable
private fun DeveloperAvatarCard(
    backdrop: LayerBackdrop?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    // Miuix CardDefaults uses 16.dp at v0.9.4. The property is not visible to this module.
    val shape = RoundedCornerShape(16.dp)
    val captured = backdrop
    val blur = captured != null && developerCardUsesBlur(
        Build.VERSION.SDK_INT,
        isRuntimeShaderSupported(),
    )
    aboutDeveloperBlur = blur
    val plate = if (captured != null && blur) {
        Modifier.textureBlur(
            backdrop = captured,
            shape = shape,
            blurRadiusX = 56f,
            blurRadiusY = 56f,
            colors = BlurDefaults.blurColors(
                blendColors = if (dark) {
                    AboutCardBlend.PuredRegularDark
                } else {
                    AboutCardBlend.PuredRegularLight
                },
            ),
            highlight = BlurFillHighlight,
        )
    } else {
        Modifier
    }
    Card(
        modifier = Modifier.fillMaxWidth().then(plate),
        colors = CardDefaults.defaultColors(
            color = if (blur) Color.Transparent else developerCardFallback(dark),
            contentColor = colors.onSurfaceContainer,
        ),
        content = content,
    )
}

@Composable
internal fun DeveloperWall(
    developers: List<Developer>,
    onSelect: (Developer) -> Unit,
    modifier: Modifier = Modifier,
) {
    var zoom by rememberSaveable { mutableFloatStateOf(1.5f) }
    var offset by rememberSaveable(stateSaver = WallOffsetSaver) { mutableStateOf(Offset.Zero) }
    var motionJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()
    val density = LocalDensity.current
    val avatarSize = 56.dp
    val geometry = remember(developers.size, density) {
        with(density) { developerWallGeometry(developers.size, avatarSize.toPx(), 6.dp.toPx()) }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val contentHeight = with(density) { geometry.contentSize.height.toDp() + 72.dp }
        val canvasHeight = contentHeight.coerceIn(148.dp, 320.dp).coerceAtMost(maxWidth)
        val viewport = with(density) { Size(maxWidth.toPx(), canvasHeight.toPx()) }
        val inset = with(density) { 8.dp.toPx() }
        val available = Size(
            (viewport.width - inset * 2).coerceAtLeast(1f),
            (viewport.height - inset * 2).coerceAtLeast(1f),
        )
        val fitScale = geometry.fitScale(available)
        val center = Offset(viewport.width / 2f, viewport.height / 2f)

        LaunchedEffect(geometry, viewport, zoom) {
            motionJob?.cancel()
            offset = constrainWallOffset(offset, geometry.panLimit(available, fitScale * zoom))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(canvasHeight)
                .clip(RoundedCornerShape(16.dp))
                .wallEdgeFade()
                .pointerInput(geometry, viewport) {
                    val maximumVelocity = 6000.dp.toPx().let { Velocity(it, it) }
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val stoppingMotion = motionJob?.isActive == true
                        motionJob?.cancel()
                        if (stoppingMotion) down.consume()
                        val tracker = VelocityTracker()
                        var trackedPosition = Offset.Zero
                        var pointerCount = 1
                        tracker.addPointerInputChange(down)
                        var rawOffset = unresistWallOffset(
                            offset,
                            geometry.panLimit(available, fitScale * zoom),
                            viewport,
                        )
                        var velocityHandoff: WallVelocityHandoff? = null
                        var releaseTimeMillis = down.uptimeMillis
                        var drag = Offset.Zero
                        var ownsGesture = stoppingMotion
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pan = event.calculatePan()
                            val pressedCount = event.changes.count { it.pressed }
                            val previousEventTimeMillis = releaseTimeMillis
                            releaseTimeMillis = event.changes.first().uptimeMillis
                            if (pressedCount > 0 && pressedCount != pointerCount) {
                                velocityHandoff = if (pointerCount > 1 && pressedCount == 1) {
                                    val velocity = tracker.calculateVelocity(maximumVelocity)
                                    WallVelocityHandoff(Offset(velocity.x, velocity.y), previousEventTimeMillis)
                                } else {
                                    null
                                }
                                tracker.resetTracking()
                                trackedPosition = Offset.Zero
                            }
                            if (pressedCount == 1 && pan != Offset.Zero) velocityHandoff = null
                            val tracked = event.changes.firstOrNull { it.pressed }
                                ?: event.changes.firstOrNull { it.previousPressed }
                            if (tracked != null && (pressedCount == 1 || pressedCount == 0 && pointerCount == 1)) {
                                tracker.addPointerInputChange(tracked)
                            } else if (pressedCount > 1) {
                                trackedPosition += pan
                                tracker.addPosition(event.changes.first().uptimeMillis, trackedPosition)
                            }
                            pointerCount = pressedCount
                            drag += pan
                            if (!ownsGesture) {
                                val decision = classifyWallGesture(
                                    pointerCount = max(pressedCount, pointerCount),
                                    drag = drag,
                                    slop = slop,
                                    verticalLimit = geometry.panLimit(available, fitScale * zoom).y,
                                    verticalOffset = rawOffset.y,
                                )
                                ownsGesture = decision == WallGesture.Pan || decision == WallGesture.Pinch
                            }
                            if (ownsGesture) {
                                val nextZoom = developerWallZoom(zoom, event.calculateZoom())
                                val centroid = event.calculateCentroid(useCurrent = false)
                                if (centroid != Offset.Unspecified) {
                                    rawOffset = zoomAround(rawOffset, centroid - center, pan, nextZoom / zoom)
                                }
                                zoom = nextZoom
                                offset = resistWallOffset(
                                    rawOffset,
                                    geometry.panLimit(available, fitScale * zoom),
                                    viewport,
                                )
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (ownsGesture) {
                            val velocity = tracker.calculateVelocity(maximumVelocity)
                            val released = velocityHandoff?.velocityAtRelease(releaseTimeMillis)
                                ?: Offset(velocity.x, velocity.y)
                            val initialVelocity = if (released.getDistance() < 50.dp.toPx()) Offset.Zero else released
                            motionJob = scope.launch {
                                settleDeveloperWall(
                                    initialOffset = offset,
                                    initialVelocity = initialVelocity,
                                    limit = geometry.panLimit(available, fitScale * zoom),
                                    viewport = viewport,
                                    decay = decay,
                                ) { offset = it }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            developers.forEachIndexed { index, developer ->
                key(developer.login) {
                    DeveloperAvatar(
                        developer = developer,
                        modifier = Modifier
                            .size(avatarSize)
                            .graphicsLayer {
                                val scale = fitScale * zoom
                                val bubble = wallBubbleTransform(
                                    geometry.centers[index] * scale + offset,
                                    viewport,
                                )
                                scaleX = scale * bubble.scale
                                scaleY = scaleX
                                translationX = bubble.position.x
                                translationY = bubble.position.y
                            }
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = "查看详情") {
                                onSelect(developer)
                            }
                            .semantics { contentDescription = developer.name },
                    )
                }
            }
        }
    }
}

@Composable
internal fun DeveloperAvatar(developer: Developer, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val initial = developer.name.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier
            .clip(CircleShape)
            .background(colors.surfaceContainer)
            .border(1.dp, colors.dividerLine, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, color = colors.onSurface, style = styles.title4)
        val avatar = developer.avatarUrl
        if (avatar != null) {
            AndroidView(
                factory = { context ->
                    ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    view.load(avatar) {
                        crossfade(false)
                        diskCachePolicy(CachePolicy.ENABLED)
                        memoryCachePolicy(CachePolicy.ENABLED)
                        listener(onError = { _, _ -> ScreenLog.fail("settings", "developer-avatar") })
                    }
                },
            )
        }
    }
}

internal fun Modifier.wallEdgeFade(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val fade = 28.dp.toPx().coerceAtMost(size.minDimension / 4f)
            fun stops(fraction: Float) = arrayOf(
                0f to Color.Transparent,
                fraction * 0.4f to Color.Black.copy(alpha = 0.35f),
                fraction to Color.Black,
                1f - fraction to Color.Black,
                1f - fraction * 0.4f to Color.Black.copy(alpha = 0.35f),
                1f to Color.Transparent,
            )
            val horizontal = Brush.horizontalGradient(*stops(fade / size.width))
            val vertical = Brush.verticalGradient(*stops(fade / size.height))
            onDrawWithContent {
                drawContent()
                drawRect(horizontal, blendMode = BlendMode.DstIn)
                drawRect(vertical, blendMode = BlendMode.DstIn)
            }
        }
