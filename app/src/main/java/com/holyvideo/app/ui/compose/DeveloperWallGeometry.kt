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
 * Modified in 2026 for HolyVideo. The cluster math and the fling are the
 * Duck Detector contributor wall. HolyVideo adds the gesture classes below
 * so a vertical drag the wall cannot pan does not keep the settings scroll.
 */

package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tanh

internal const val DeveloperWallMinZoom = 0.6f
internal const val DeveloperWallMaxZoom = 3f

internal data class DeveloperWallGeometry(
    val centers: List<Offset>,
    val contentSize: Size,
) {
    fun fitScale(viewport: Size): Float {
        if (contentSize.width <= 0f || contentSize.height <= 0f) return 1f
        return min(viewport.width / contentSize.width, viewport.height / contentSize.height).coerceAtMost(1f)
    }

    fun panLimit(viewport: Size, scale: Float): Offset = Offset(
        max(0f, (contentSize.width * scale - viewport.width) / 2f),
        max(0f, (contentSize.height * scale - viewport.height) / 2f),
    )
}

internal fun developerWallGeometry(count: Int, avatarSize: Float, gap: Float): DeveloperWallGeometry {
    require(count >= 0 && avatarSize > 0f && gap >= 0f)
    if (count == 0) return DeveloperWallGeometry(emptyList(), Size(avatarSize, avatarSize))
    var radius = 0
    while (1 + 3 * radius * (radius + 1) < count) radius++
    val spacing = avatarSize + gap
    val pairs = buildList {
        for (ring in -radius..radius) {
            for (column in -radius..radius) {
                if (abs(column + ring) <= radius && (ring > 0 || ring == 0 && column > 0)) {
                    val point = Offset((column + ring / 2f) * spacing, ring * spacing * sqrt(3f) / 2f)
                    add((column * column + column * ring + ring * ring) to point)
                }
            }
        }
    }.sortedWith(compareBy<Pair<Int, Offset>> { it.first }.thenBy { atan2(it.second.y, it.second.x) })
    val centers = (listOf(Offset.Zero) + pairs.flatMap { listOf(it.second, -it.second) }).take(count)
    val minX = centers.minOf { it.x }
    val maxX = centers.maxOf { it.x }
    val minY = centers.minOf { it.y }
    val maxY = centers.maxOf { it.y }
    return DeveloperWallGeometry(
        centers = centers,
        contentSize = Size(
            max(abs(minX), abs(maxX)) * 2f + avatarSize,
            max(abs(minY), abs(maxY)) * 2f + avatarSize,
        ),
    )
}

internal fun developerWallZoom(current: Float, change: Float): Float {
    return (current * change).coerceIn(DeveloperWallMinZoom, DeveloperWallMaxZoom)
}

internal fun zoomAround(offset: Offset, centroid: Offset, pan: Offset, ratio: Float): Offset =
    (offset - centroid) * ratio + centroid + pan

internal fun constrainWallOffset(offset: Offset, limit: Offset): Offset = Offset(
    if (limit.x == 0f) 0f else offset.x.coerceIn(-limit.x, limit.x),
    if (limit.y == 0f) 0f else offset.y.coerceIn(-limit.y, limit.y),
)

internal fun resistWallOffset(offset: Offset, limit: Offset, viewport: Size): Offset {
    return Offset(
        resistWallAxis(offset.x, limit.x, viewport.width),
        resistWallAxis(offset.y, limit.y, viewport.height),
    )
}

internal fun resistWallAxis(value: Float, bound: Float, extent: Float): Float {
    val overflow = abs(value) - bound
    if (overflow <= 0f) return value
    val travel = extent * 0.18f
    return sign(value) * (bound + travel * overflow / (travel + overflow))
}

internal fun unresistWallOffset(offset: Offset, limit: Offset, viewport: Size): Offset {
    fun restore(value: Float, bound: Float, extent: Float): Float {
        val overflow = abs(value) - bound
        if (overflow <= 0f) return value
        val travel = extent * 0.18f
        val visibleOverflow = overflow.coerceAtMost(travel * 0.999f)
        return sign(value) * (bound + travel * visibleOverflow / (travel - visibleOverflow))
    }
    return Offset(
        restore(offset.x, limit.x, viewport.width),
        restore(offset.y, limit.y, viewport.height),
    )
}

internal data class WallBubbleTransform(val position: Offset, val scale: Float)

internal fun wallBubbleTransform(position: Offset, viewport: Size): WallBubbleTransform {
    val distance = max(abs(position.x) / (viewport.width / 2), abs(position.y) / (viewport.height / 2))
    if (distance <= 0.3f) return WallBubbleTransform(position, 1f)
    val edgeDistance = distance - 0.3f
    val curve = tanh(edgeDistance / 0.42f)
    val compressedDistance = 0.3f + 0.35f * edgeDistance + 0.65f * 0.42f * curve
    val scale = 0.35f + 0.65f * (1f - curve * curve)
    return WallBubbleTransform(position * (compressedDistance / distance), scale)
}

internal enum class WallGesture {
    Tap,
    Pan,
    Pinch,
    YieldScroll,
}

/**
 * A pinch always belongs to the wall. A short press stays a tap. A vertical
 * drag belongs to the settings list when the wall is already against that
 * edge, so the gesture does not stay captured after the finger lifts.
 */
internal fun classifyWallGesture(
    pointerCount: Int,
    drag: Offset,
    slop: Float,
    verticalLimit: Float,
    verticalOffset: Float,
): WallGesture {
    if (pointerCount >= 2) return WallGesture.Pinch
    if (drag.getDistance() <= slop) return WallGesture.Tap
    val vertical = abs(drag.y) >= abs(drag.x)
    if (!vertical) return WallGesture.Pan
    val pastTop = drag.y > 0f && verticalOffset >= verticalLimit - 0.5f
    val pastBottom = drag.y < 0f && verticalOffset <= -verticalLimit + 0.5f
    if (verticalLimit <= 0f || pastTop || pastBottom) return WallGesture.YieldScroll
    return WallGesture.Pan
}

internal data class WallVelocityHandoff(val velocity: Offset, val uptimeMillis: Long) {
    fun velocityAtRelease(releaseTimeMillis: Long): Offset? =
        velocity.takeIf { releaseTimeMillis - uptimeMillis in 0L..40L }
}

internal suspend fun settleDeveloperWall(
    initialOffset: Offset,
    initialVelocity: Offset,
    limit: Offset,
    viewport: Size,
    decay: DecayAnimationSpec<Float>,
    onFrame: (Offset) -> Unit,
) = coroutineScope {
    var current = initialOffset
    launch {
        settleAxis(initialOffset.x, initialVelocity.x, limit.x, viewport.width, decay) {
            current = current.copy(x = it)
            onFrame(current)
        }
    }
    launch {
        settleAxis(initialOffset.y, initialVelocity.y, limit.y, viewport.height, decay) {
            current = current.copy(y = it)
            onFrame(current)
        }
    }
}

private suspend fun settleAxis(
    initial: Float,
    velocity: Float,
    bound: Float,
    extent: Float,
    decay: DecayAnimationSpec<Float>,
    onFrame: (Float) -> Unit,
) {
    val rebound = spring<Float>(dampingRatio = 0.85f, stiffness = 220f)
    if (abs(initial) > bound) {
        animate(initial, initial.coerceIn(-bound, bound), animationSpec = rebound) { value, _ -> onFrame(value) }
        return
    }
    if (velocity == 0f || bound == 0f) return
    val motion = AnimationState(initialValue = initial, initialVelocity = velocity)
    motion.animateDecay(decay) {
        onFrame(resistWallAxis(value, bound, extent))
        if (abs(value) > bound) cancelAnimation()
    }
    if (abs(motion.value) > bound) {
        motion.animateTo(
            targetValue = motion.value.coerceIn(-bound, bound),
            animationSpec = rebound,
            sequentialAnimation = true,
        ) { onFrame(resistWallAxis(value, bound, extent)) }
    }
}
