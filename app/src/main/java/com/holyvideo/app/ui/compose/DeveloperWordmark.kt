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
 * Modified in 2026 for HolyVideo. The dotted letter layout is the Duck
 * Detector wordmark. The words are HOLY VIDEO, filled with HolyVideo
 * developer names. A vertical drag is left to the settings scroller until
 * the mark is zoomed and can still pan.
 */

package com.holyvideo.app.ui.compose

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.min

internal const val WordmarkWidth = 1000f
internal const val WordmarkHeight = 360f
private const val MaxWordmarkZoom = 8f
private const val CharacterColumnWidth = 8f
private const val CharacterRowHeight = 10f
private const val CharacterTextSize = 11f

internal fun developerWordmarkLines(): List<String> = listOf("HOLY", "VIDEO")

internal fun wordmarkCharacters(names: List<String>): List<String> {
    return names.flatMap { name ->
        buildList {
            var index = 0
            while (index < name.length) {
                val codePoint = name.codePointAt(index)
                if (Character.isLetterOrDigit(codePoint)) add(String(Character.toChars(codePoint)))
                index += Character.charCount(codePoint)
            }
        }
    }
}

internal fun wordmarkFitScale(viewport: Size): Float {
    if (viewport.width <= 0f || viewport.height <= 0f) return 1f
    return min(viewport.width / WordmarkWidth, viewport.height / WordmarkHeight)
}

internal fun wordmarkPanLimit(viewport: IntSize, zoom: Float): Offset {
    if (viewport.width <= 0 || viewport.height <= 0) return Offset.Zero
    val scale = wordmarkFitScale(Size(viewport.width.toFloat(), viewport.height.toFloat())) * zoom
    return Offset(
        ((WordmarkWidth * scale - viewport.width) / 2f).coerceAtLeast(0f),
        ((WordmarkHeight * scale - viewport.height) / 2f).coerceAtLeast(0f),
    )
}

@Composable
internal fun DeveloperWordmark(names: List<String>) {
    if (names.isEmpty() || wordmarkCharacters(names).isEmpty()) return
    val layout by produceState<Path?>(initialValue = null, names) {
        val started = System.nanoTime()
        value = withContext(Dispatchers.Default) { buildWordmark(names) }
        ScreenLog.timed("settings", "developer-wordmark", (System.nanoTime() - started) / 1_000_000)
    }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var offset by rememberSaveable(stateSaver = OffsetSaver) { mutableStateOf(Offset.Zero) }
    val characterColor = MiuixTheme.colorScheme.onSurface.toArgb()
    val paint = remember(characterColor) { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = characterColor } }
    LaunchedEffect(viewport, zoom) {
        offset = constrainWallOffset(offset, wordmarkPanLimit(viewport, zoom))
    }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2.6f)
                .clip(RoundedCornerShape(16.dp))
                .onSizeChanged { viewport = it }
                .pointerInput(viewport) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var drag = Offset.Zero
                        var owns = false
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pan = event.calculatePan()
                            drag += pan
                            val pressed = event.changes.count { it.pressed }
                            if (!owns) {
                                val decision = classifyWallGesture(
                                    pointerCount = pressed,
                                    drag = drag,
                                    slop = viewConfiguration.touchSlop,
                                    verticalLimit = if (zoom > 1f) wordmarkPanLimit(viewport, zoom).y else 0f,
                                    verticalOffset = offset.y,
                                )
                                owns = decision == WallGesture.Pan || decision == WallGesture.Pinch
                            }
                            if (owns && viewport.width > 0) {
                                val nextZoom = (zoom * event.calculateZoom()).coerceIn(1f, MaxWordmarkZoom)
                                val center = Offset(viewport.width / 2f, viewport.height / 2f)
                                val centroid = event.calculateCentroid(useCurrent = false)
                                val anchor = if (centroid == Offset.Unspecified) Offset.Zero else centroid - center
                                offset = constrainWallOffset(
                                    zoomAround(offset, anchor, pan, nextZoom / zoom),
                                    wordmarkPanLimit(viewport, nextZoom),
                                )
                                zoom = nextZoom
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .semantics { contentDescription = "HolyVideo" },
        ) {
            val path = layout ?: return@Canvas
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val scale = wordmarkFitScale(size) * zoom
            val canvas = drawContext.canvas.nativeCanvas
            canvas.save()
            canvas.clipRect(0f, 0f, size.width, size.height)
            canvas.translate(size.width / 2f + offset.x, size.height / 2f + offset.y)
            canvas.scale(scale, scale)
            canvas.translate(-WordmarkWidth / 2f, -WordmarkHeight / 2f)
            canvas.drawPath(path, paint)
            canvas.restore()
        }
        Text(
            "双指放大查看 HolyVideo 里的字符",
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote2,
            textAlign = TextAlign.Center,
        )
    }
}

private val OffsetSaver = listSaver<Offset, Float>(
    save = { listOf(it.x, it.y) },
    restore = { Offset(it[0], it[1]) },
)

private fun buildWordmark(names: List<String>): Path {
    val letters = Path().apply {
        val lines = developerWordmarkLines()
        addWord(lines[0], RectF(60f, 20f, 940f, 180f))
        addWord(lines[1], RectF(40f, 200f, 960f, 345f))
    }
    val region = Region().apply {
        setPath(letters, Region(0, 0, WordmarkWidth.toInt(), WordmarkHeight.toInt()))
    }
    val characters = wordmarkCharacters(names)
    if (characters.isEmpty()) return Path()
    val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textSize = CharacterTextSize
    }
    val metrics = glyphPaint.fontMetrics
    val characterPath = Path()
    val glyphPath = Path()
    var characterIndex = 0
    var centerY = CharacterRowHeight / 2f
    while (centerY < WordmarkHeight) {
        var centerX = CharacterColumnWidth / 2f
        while (centerX < WordmarkWidth) {
            if (region.contains(centerX.toInt(), centerY.toInt())) {
                val character = characters[characterIndex % characters.size]
                val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
                val left = centerX - glyphPaint.measureText(character) / 2f
                glyphPath.reset()
                glyphPaint.getTextPath(character, 0, character.length, left, baseline, glyphPath)
                characterPath.addPath(glyphPath)
                characterIndex++
            }
            centerX += CharacterColumnWidth
        }
        centerY += CharacterRowHeight
    }
    return characterPath
}

private fun Path.addWord(word: String, target: RectF) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        textSize = 100f
    }
    val wordPath = Path()
    paint.getTextPath(word, 0, word.length, 0f, 0f, wordPath)
    val bounds = RectF()
    wordPath.computeBounds(bounds, true)
    val transform = Matrix().apply { setRectToRect(bounds, target, Matrix.ScaleToFit.CENTER) }
    wordPath.transform(transform)
    addPath(wordPath)
}
