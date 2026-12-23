package com.holyvideo.app.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.path
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.os.Build
import com.holyvideo.app.shell.Appearance
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object HolyIcons {
    val Back: ImageVector = ImageVector.Builder(
        name = "Back",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(15.4f, 7.4f)
            lineTo(14f, 6f)
            lineTo(8f, 12f)
            lineTo(14f, 18f)
            lineTo(15.4f, 16.6f)
            lineTo(10.8f, 12f)
            close()
        }
    }.build()

    // Triangle centroid sits on the 24px center. Height matches the gear's ink.
    val Play: ImageVector = icon("Play") {
        moveTo(7f, 3f)
        lineTo(7f, 21f)
        lineTo(22f, 12f)
        close()
    }
    val Resources: ImageVector = icon("Resources") {
        moveTo(2.8f, 3.2f)
        lineTo(9f, 3.2f)
        lineTo(10.8f, 5.4f)
        lineTo(21.2f, 5.4f)
        lineTo(21.2f, 20.6f)
        lineTo(2.8f, 20.6f)
        close()
    }
    val Menu: ImageVector = icon("Menu") {
        disc(12f, 5.2f, 1.6f)
        disc(12f, 12f, 1.6f)
        disc(12f, 18.8f, 1.6f)
    }
    val SourceX: ImageVector = drawn("SourceX") {
        path(fill = SolidColor(Color.Black)) {
            moveTo(5.2f, 5.2f)
            lineTo(7.8f, 5.2f)
            lineTo(18.8f, 18.8f)
            lineTo(16.2f, 18.8f)
            close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(16.2f, 5.2f)
            lineTo(18.8f, 5.2f)
            lineTo(7.8f, 18.8f)
            lineTo(5.2f, 18.8f)
            close()
        }
    }
    val SourcePikPak: ImageVector = icon("SourcePikPak") {
        moveTo(4f, 6.4f)
        lineTo(20f, 6.4f)
        lineTo(20f, 8.8f)
        lineTo(4f, 8.8f)
        close()
        moveTo(6.2f, 10.8f)
        lineTo(17.8f, 10.8f)
        lineTo(17.8f, 18.6f)
        lineTo(6.2f, 18.6f)
        close()
    }
    val SourceTelegram: ImageVector = icon("SourceTelegram") {
        moveTo(3.1f, 11.2f)
        lineTo(20.9f, 3.4f)
        lineTo(15.4f, 20.7f)
        lineTo(12.1f, 13.4f)
        close()
    }
    val SourceCms: ImageVector = icon("SourceCms") {
        moveTo(6f, 4f)
        lineTo(18f, 4f)
        lineTo(18f, 20f)
        lineTo(12f, 16.5f)
        lineTo(6f, 20f)
        close()
    }
    val Import: ImageVector = drawn("Import") {
        path(fill = SolidColor(Color.Black)) {
            moveTo(11f, 3.2f)
            lineTo(13f, 3.2f)
            lineTo(13f, 10.4f)
            lineTo(16.4f, 10.4f)
            lineTo(12f, 15.4f)
            lineTo(7.6f, 10.4f)
            lineTo(11f, 10.4f)
            close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(4f, 14.6f)
            lineTo(6.4f, 14.6f)
            lineTo(6.4f, 18.4f)
            lineTo(17.6f, 18.4f)
            lineTo(17.6f, 14.6f)
            lineTo(20f, 14.6f)
            lineTo(20f, 20.8f)
            lineTo(4f, 20.8f)
            close()
        }
    }
    val Folder: ImageVector = icon("Folder") {
        moveTo(3f, 6.2f)
        lineTo(9.2f, 6.2f)
        lineTo(11f, 8.2f)
        lineTo(21f, 8.2f)
        lineTo(21f, 19.2f)
        lineTo(3f, 19.2f)
        close()
    }
    val Chevron: ImageVector = icon("Chevron") {
        moveTo(8.6f, 7.4f)
        lineTo(10f, 6f)
        lineTo(16f, 12f)
        lineTo(10f, 18f)
        lineTo(8.6f, 16.6f)
        lineTo(13.2f, 12f)
        close()
    }
    val Language: ImageVector = drawn("Language") {
        // 统一 24dp 线面图标：地球经纬线，与宿主设置项同一笔画观感。
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            disc(12f, 12f, 8.4f)
            disc(12f, 12f, 6.7f)
        }
        path(fill = SolidColor(Color.Black)) {
            // 内圈经线与纬线，嵌入圆环内形成与设置项统一的 24dp 地球图标。
            moveTo(6.4f, 11.15f)
            lineTo(17.6f, 11.15f)
            lineTo(17.6f, 12.85f)
            lineTo(6.4f, 12.85f)
            close()
            moveTo(11.15f, 6.4f)
            lineTo(12.85f, 6.4f)
            lineTo(12.85f, 17.6f)
            lineTo(11.15f, 17.6f)
            close()
        }
    }
    val Info: ImageVector = drawn("Info") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            disc(12f, 12f, 9f)
            disc(12f, 12f, 7.1f)
        }
        path(fill = SolidColor(Color.Black)) {
            disc(12f, 8.15f, 1.05f)
            moveTo(10.95f, 10.6f)
            lineTo(13.05f, 10.6f)
            lineTo(13.05f, 16.7f)
            lineTo(10.95f, 16.7f)
            close()
        }
    }
    // Official GitHub mark (16-unit viewBox), drawn in the 24dp nav slot.
    val GitHub: ImageVector = ImageVector.Builder("GitHub", 24.dp, 24.dp, 16f, 16f).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M8 0c4.42 0 8 3.58 8 8a8.013 8.013 0 0 1-5.45 7.59c-.4.08-.55-.17-.55-.38 0-.27.01-1.13.01-2.2 0-.75-.25-1.23-.54-1.48 1.78-.2 3.65-.88 3.65-3.95 0-.88-.31-1.59-.82-2.15.08-.2.36-1.02-.08-2.12 0 0-.67-.22-2.2.82-.64-.18-1.32-.27-2-.27-.68 0-1.36.09-2 .27-1.53-1.03-2.2-.82-2.2-.82-.44 1.1-.16 1.92-.08 2.12-.51.56-.82 1.28-.82 2.15 0 3.06 1.86 3.75 3.64 3.95-.23.2-.44.55-.51 1.07-.46.21-1.61.55-2.33-.66-.15-.24-.6-.83-1.23-.82-.67.01-.27.38.01.53.34.19.73.9.82 1.13.16.45.68 1.31 2.69.94 0 .67.01 1.3.01 1.49 0 .21-.15.45-.55.38A7.995 7.995 0 0 1 0 8c0-4.42 3.58-8 8-8Z",
            ).toNodes(),
            fill = SolidColor(Color.Black),
        )
    }.build()
    val WarningCircle: ImageVector = drawn("WarningCircle") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            disc(12f, 12f, 8.8f)
            disc(12f, 12f, 7f)
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(11f, 6.8f)
            lineTo(13f, 6.8f)
            lineTo(12.55f, 13.1f)
            lineTo(11.45f, 13.1f)
            close()
            disc(12f, 16.3f, 1.15f)
        }
    }
    // Apache-2.0 Material Icons settings glyph.
    val Settings: ImageVector = ImageVector.Builder("Settings", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M19.14,12.94c0.04,-0.31 0.06,-0.63 0.06,-0.94c0,-0.31 -0.02,-0.63 -0.06,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.82,11.69 4.82,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z",
            ).toNodes(),
            fill = SolidColor(Color.Black),
        )
    }.build()
    val Palette: ImageVector = ImageVector.Builder("Palette", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            disc(12f, 12f, 9f)
            disc(8.2f, 9.2f, 1.35f)
            disc(12.4f, 7.4f, 1.35f)
            disc(15.6f, 10.6f, 1.35f)
            disc(9.4f, 14.6f, 1.35f)
        }
    }.build()
    val Speed: ImageVector = drawn("Speed") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            disc(12f, 13f, 8f)
            disc(12f, 13f, 5.1f)
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(11.1f, 13.8f)
            lineTo(17.6f, 7.4f)
            lineTo(16.2f, 6.2f)
            lineTo(9.8f, 12.4f)
            close()
        }
    }
    val Loop: ImageVector = drawn("Loop") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            disc(12f, 12.4f, 7.4f)
            disc(12f, 12.4f, 4.8f)
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(14.6f, 3.2f)
            lineTo(19.6f, 6.6f)
            lineTo(13.8f, 7.6f)
            close()
        }
    }
    val Fast: ImageVector = icon("Fast") {
        moveTo(4.4f, 6f)
        lineTo(6.6f, 6f)
        lineTo(12.2f, 12f)
        lineTo(6.6f, 18f)
        lineTo(4.4f, 18f)
        lineTo(10f, 12f)
        close()
        moveTo(11.2f, 6f)
        lineTo(13.4f, 6f)
        lineTo(19f, 12f)
        lineTo(13.4f, 18f)
        lineTo(11.2f, 18f)
        lineTo(16.8f, 12f)
        close()
    }
    val SwipePlay: ImageVector = drawn("SwipePlay") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(3.4f, 5.6f)
            lineTo(13.6f, 5.6f)
            lineTo(13.6f, 18.4f)
            lineTo(3.4f, 18.4f)
            close()
            moveTo(5.6f, 7.8f)
            lineTo(11.4f, 7.8f)
            lineTo(11.4f, 16.2f)
            lineTo(5.6f, 16.2f)
            close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(16f, 8.4f)
            lineTo(16f, 15.6f)
            lineTo(21.4f, 12f)
            close()
        }
    }
    val Bookmark: ImageVector = icon("Bookmark") {
        moveTo(7f, 3.4f)
        lineTo(17f, 3.4f)
        lineTo(17f, 20.6f)
        lineTo(12f, 16.4f)
        lineTo(7f, 20.6f)
        close()
    }
    val Prefetch: ImageVector = icon("Prefetch") {
        moveTo(4f, 14.2f)
        lineTo(6.4f, 14.2f)
        lineTo(6.4f, 17.6f)
        lineTo(17.6f, 17.6f)
        lineTo(17.6f, 14.2f)
        lineTo(20f, 14.2f)
        lineTo(20f, 20.4f)
        lineTo(4f, 20.4f)
        close()
        moveTo(11f, 3.4f)
        lineTo(13f, 3.4f)
        lineTo(13f, 9.6f)
        lineTo(16.4f, 9.6f)
        lineTo(12f, 14f)
        lineTo(7.6f, 9.6f)
        lineTo(11f, 9.6f)
        close()
    }
    val Warm: ImageVector = icon("Warm") {
        moveTo(12f, 2.8f)
        lineTo(15.4f, 8.4f)
        lineTo(13.6f, 8.4f)
        lineTo(16.8f, 13.6f)
        lineTo(16.2f, 17.2f)
        lineTo(12f, 20.8f)
        lineTo(7.8f, 17.2f)
        lineTo(7.2f, 13.6f)
        lineTo(10.4f, 8.4f)
        lineTo(8.6f, 8.4f)
        close()
    }
    val Mute: ImageVector = icon("Mute") {
        moveTo(3.4f, 9.2f)
        lineTo(7.4f, 9.2f)
        lineTo(12f, 5.4f)
        lineTo(12f, 18.6f)
        lineTo(7.4f, 14.8f)
        lineTo(3.4f, 14.8f)
        close()
        moveTo(14.2f, 7.4f)
        lineTo(16f, 6.2f)
        lineTo(20.6f, 16.4f)
        lineTo(18.8f, 17.6f)
        close()
    }
    val AudioFocus: ImageVector = icon("AudioFocus") {
        moveTo(3.2f, 9.4f)
        lineTo(6.6f, 9.4f)
        lineTo(10.4f, 6.2f)
        lineTo(10.4f, 17.8f)
        lineTo(6.6f, 14.6f)
        lineTo(3.2f, 14.6f)
        close()
        moveTo(14.2f, 7f)
        lineTo(16.4f, 7f)
        lineTo(16.4f, 17f)
        lineTo(14.2f, 17f)
        close()
        moveTo(18.2f, 7f)
        lineTo(20.4f, 7f)
        lineTo(20.4f, 17f)
        lineTo(18.2f, 17f)
        close()
    }
    val Cellular: ImageVector = icon("Cellular") {
        moveTo(3.8f, 14.2f)
        lineTo(7f, 14.2f)
        lineTo(7f, 20.2f)
        lineTo(3.8f, 20.2f)
        close()
        moveTo(8.4f, 11.2f)
        lineTo(11.6f, 11.2f)
        lineTo(11.6f, 20.2f)
        lineTo(8.4f, 20.2f)
        close()
        moveTo(13f, 8f)
        lineTo(16.2f, 8f)
        lineTo(16.2f, 20.2f)
        lineTo(13f, 20.2f)
        close()
        moveTo(17.6f, 4.4f)
        lineTo(20.8f, 4.4f)
        lineTo(20.8f, 20.2f)
        lineTo(17.6f, 20.2f)
        close()
    }
    val Frame: ImageVector = drawn("Frame") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(7f, 8f)
            lineTo(17f, 8f)
            lineTo(17f, 16f)
            lineTo(7f, 16f)
            close()
        }
    }
    val Cover: ImageVector = drawn("Cover") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(6.2f, 7.2f)
            lineTo(17.8f, 7.2f)
            lineTo(17.8f, 16.8f)
            lineTo(6.2f, 16.8f)
            close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(7.2f, 14.6f)
            lineTo(9.4f, 11.6f)
            lineTo(11.2f, 13.6f)
            lineTo(13.6f, 10.2f)
            lineTo(16.8f, 14.6f)
            close()
        }
    }
    val Landscape: ImageVector = drawn("Landscape") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(3f, 7f)
            lineTo(21f, 7f)
            lineTo(21f, 17f)
            lineTo(3f, 17f)
            close()
            moveTo(5.4f, 9.2f)
            lineTo(18.6f, 9.2f)
            lineTo(18.6f, 14.8f)
            lineTo(5.4f, 14.8f)
            close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(6.2f, 5.4f)
            lineTo(8f, 4.4f)
            lineTo(19.2f, 18.2f)
            lineTo(17.4f, 19.2f)
            close()
        }
    }
    val Rotate: ImageVector = drawn("Rotate") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            disc(12f, 12.6f, 7.2f)
            disc(12f, 12.6f, 4.6f)
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(15.2f, 3.4f)
            lineTo(20.4f, 7.6f)
            lineTo(14.4f, 8.2f)
            close()
        }
    }
    val Sun: ImageVector = drawn("Sun") {
        path(fill = SolidColor(Color.Black)) { disc(12f, 12f, 4.1f) }
        path(fill = SolidColor(Color.Black)) {
            moveTo(11f, 2.2f)
            lineTo(13f, 2.2f)
            lineTo(13f, 5.4f)
            lineTo(11f, 5.4f)
            close()
            moveTo(11f, 18.6f)
            lineTo(13f, 18.6f)
            lineTo(13f, 21.8f)
            lineTo(11f, 21.8f)
            close()
            moveTo(2.2f, 11f)
            lineTo(5.4f, 11f)
            lineTo(5.4f, 13f)
            lineTo(2.2f, 13f)
            close()
            moveTo(18.6f, 11f)
            lineTo(21.8f, 11f)
            lineTo(21.8f, 13f)
            lineTo(18.6f, 13f)
            close()
        }
    }
    val Sliders: ImageVector = icon("Sliders") {
        moveTo(4f, 6.2f)
        lineTo(20f, 6.2f)
        lineTo(20f, 8.2f)
        lineTo(4f, 8.2f)
        close()
        moveTo(4f, 11f)
        lineTo(20f, 11f)
        lineTo(20f, 13f)
        lineTo(4f, 13f)
        close()
        moveTo(4f, 15.8f)
        lineTo(20f, 15.8f)
        lineTo(20f, 17.8f)
        lineTo(4f, 17.8f)
        close()
        moveTo(13f, 4.6f)
        lineTo(16.2f, 4.6f)
        lineTo(16.2f, 9.8f)
        lineTo(13f, 9.8f)
        close()
        moveTo(7f, 9.4f)
        lineTo(10.2f, 9.4f)
        lineTo(10.2f, 14.6f)
        lineTo(7f, 14.6f)
        close()
        moveTo(14.4f, 14.2f)
        lineTo(17.6f, 14.2f)
        lineTo(17.6f, 19.4f)
        lineTo(14.4f, 19.4f)
        close()
    }
    val Layers: ImageVector = icon("Layers") {
        moveTo(4.2f, 5.6f)
        lineTo(12f, 3.2f)
        lineTo(19.8f, 5.6f)
        lineTo(12f, 8f)
        close()
        moveTo(4.2f, 10.6f)
        lineTo(12f, 8.2f)
        lineTo(19.8f, 10.6f)
        lineTo(12f, 13f)
        close()
        moveTo(4.2f, 15.6f)
        lineTo(12f, 13.2f)
        lineTo(19.8f, 15.6f)
        lineTo(12f, 18f)
        close()
    }
    val Trash: ImageVector = icon("Trash") {
        moveTo(9.6f, 3.4f)
        lineTo(14.4f, 3.4f)
        lineTo(14.4f, 5.4f)
        lineTo(9.6f, 5.4f)
        close()
        moveTo(4.6f, 5.8f)
        lineTo(19.4f, 5.8f)
        lineTo(19.4f, 8f)
        lineTo(4.6f, 8f)
        close()
        moveTo(6.4f, 9.4f)
        lineTo(17.6f, 9.4f)
        lineTo(16.4f, 20.6f)
        lineTo(7.6f, 20.6f)
        close()
    }
    val Log: ImageVector = drawn("Log") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(6f, 3f)
            lineTo(14f, 3f)
            lineTo(18.6f, 7.6f)
            lineTo(18.6f, 21f)
            lineTo(6f, 21f)
            close()
            moveTo(8.2f, 11.2f)
            lineTo(16.2f, 11.2f)
            lineTo(16.2f, 12.6f)
            lineTo(8.2f, 12.6f)
            close()
            moveTo(8.2f, 14.4f)
            lineTo(16.2f, 14.4f)
            lineTo(16.2f, 15.8f)
            lineTo(8.2f, 15.8f)
            close()
            moveTo(8.2f, 17.6f)
            lineTo(13.4f, 17.6f)
            lineTo(13.4f, 19f)
            lineTo(8.2f, 19f)
            close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(14f, 3f)
            lineTo(14f, 7.6f)
            lineTo(18.6f, 7.6f)
            close()
        }
    }
    val Export: ImageVector = icon("Export") {
        moveTo(12f, 3.2f)
        lineTo(16.6f, 8.2f)
        lineTo(13.2f, 8.2f)
        lineTo(13.2f, 12.2f)
        lineTo(10.8f, 12.2f)
        lineTo(10.8f, 8.2f)
        lineTo(7.4f, 8.2f)
        close()
        moveTo(4f, 13.2f)
        lineTo(6.4f, 13.2f)
        lineTo(6.4f, 17.6f)
        lineTo(17.6f, 17.6f)
        lineTo(17.6f, 13.2f)
        lineTo(20f, 13.2f)
        lineTo(20f, 20.6f)
        lineTo(4f, 20.6f)
        close()
    }
    val Blur: ImageVector = drawn("Blur") {
        path(fill = SolidColor(Color.Black)) {
            disc(7.6f, 13.2f, 3.5f)
            disc(12.2f, 8.2f, 2.7f)
            disc(16.6f, 13.6f, 3.3f)
        }
    }
    val Capsule: ImageVector = drawn("Capsule") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            stadium(3f, 7.2f, 21f, 16.8f)
            stadium(6.2f, 9.6f, 17.8f, 14.4f)
        }
    }
    val Droplet: ImageVector = drawn("Droplet") {
        path(fill = SolidColor(Color.Black)) {
            disc(12f, 13.6f, 6.2f)
            moveTo(12f, 2.6f)
            lineTo(16.6f, 11f)
            lineTo(7.4f, 11f)
            close()
        }
    }

    private fun icon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector {
        return ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black), pathBuilder = block)
        }.build()
    }

    private fun drawn(name: String, block: ImageVector.Builder.() -> Unit): ImageVector {
        return ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()
    }
}

private fun androidx.compose.ui.graphics.vector.PathBuilder.disc(cx: Float, cy: Float, r: Float) {
    moveTo(cx, cy - r)
    arcTo(r, r, 0f, true, true, cx, cy + r)
    arcTo(r, r, 0f, true, true, cx, cy - r)
    close()
}

private fun androidx.compose.ui.graphics.vector.PathBuilder.stadium(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
) {
    val radius = (bottom - top) / 2f
    moveTo(left + radius, top)
    lineTo(right - radius, top)
    arcTo(radius, radius, 0f, false, true, right - radius, bottom)
    lineTo(left + radius, bottom)
    arcTo(radius, radius, 0f, false, true, left + radius, top)
    close()
}

internal data class GlyphInk(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/** Bounds of the drawn ink, including curve control points. */
internal fun glyphInk(icon: ImageVector): GlyphInk {
    var left = Float.POSITIVE_INFINITY
    var top = Float.POSITIVE_INFINITY
    var right = Float.NEGATIVE_INFINITY
    var bottom = Float.NEGATIVE_INFINITY
    var cx = 0f
    var cy = 0f
    var sx = 0f
    var sy = 0f
    fun mark(x: Float, y: Float) {
        if (x < left) left = x
        if (y < top) top = y
        if (x > right) right = x
        if (y > bottom) bottom = y
        cx = x
        cy = y
    }
    fun walk(node: VectorNode) {
        when (node) {
            is VectorGroup -> node.forEach(::walk)
            is VectorPath -> node.pathData.forEach { command ->
                when (command) {
                    is PathNode.MoveTo -> {
                        mark(command.x, command.y)
                        sx = command.x
                        sy = command.y
                    }
                    is PathNode.RelativeMoveTo -> {
                        mark(cx + command.dx, cy + command.dy)
                        sx = cx
                        sy = cy
                    }
                    is PathNode.LineTo -> mark(command.x, command.y)
                    is PathNode.RelativeLineTo -> mark(cx + command.dx, cy + command.dy)
                    is PathNode.HorizontalTo -> mark(command.x, cy)
                    is PathNode.RelativeHorizontalTo -> mark(cx + command.dx, cy)
                    is PathNode.VerticalTo -> mark(cx, command.y)
                    is PathNode.RelativeVerticalTo -> mark(cx, cy + command.dy)
                    is PathNode.CurveTo -> {
                        mark(command.x1, command.y1)
                        mark(command.x2, command.y2)
                        mark(command.x3, command.y3)
                    }
                    is PathNode.RelativeCurveTo -> {
                        val x = cx
                        val y = cy
                        mark(x + command.dx1, y + command.dy1)
                        mark(x + command.dx2, y + command.dy2)
                        mark(x + command.dx3, y + command.dy3)
                    }
                    is PathNode.QuadTo -> {
                        mark(command.x1, command.y1)
                        mark(command.x2, command.y2)
                    }
                    is PathNode.RelativeQuadTo -> {
                        val x = cx
                        val y = cy
                        mark(x + command.dx1, y + command.dy1)
                        mark(x + command.dx2, y + command.dy2)
                    }
                    is PathNode.ReflectiveCurveTo -> {
                        mark(command.x1, command.y1)
                        mark(command.x2, command.y2)
                    }
                    is PathNode.RelativeReflectiveCurveTo -> {
                        val x = cx
                        val y = cy
                        mark(x + command.dx1, y + command.dy1)
                        mark(x + command.dx2, y + command.dy2)
                    }
                    is PathNode.ReflectiveQuadTo -> mark(command.x, command.y)
                    is PathNode.RelativeReflectiveQuadTo -> mark(cx + command.dx, cy + command.dy)
                    is PathNode.Close -> {
                        cx = sx
                        cy = sy
                    }
                    is PathNode.ArcTo -> {
                        val rx = command.horizontalEllipseRadius
                        val ry = command.verticalEllipseRadius
                        mark(cx - rx, cy - ry)
                        mark(cx + rx, cy + ry)
                        mark(command.arcStartX - rx, command.arcStartY - ry)
                        mark(command.arcStartX + rx, command.arcStartY + ry)
                        mark(command.arcStartX, command.arcStartY)
                    }
                    is PathNode.RelativeArcTo -> {
                        val rx = command.horizontalEllipseRadius
                        val ry = command.verticalEllipseRadius
                        val x = cx + command.arcStartDx
                        val y = cy + command.arcStartDy
                        mark(cx - rx, cy - ry)
                        mark(x + rx, y + ry)
                        mark(x, y)
                    }
                }
            }
        }
    }
    walk(icon.root)
    return GlyphInk(left, top, right, bottom)
}

/** Height of the scrolling page body, so an empty library can center its mark. */
internal val LocalHolyViewport = staticCompositionLocalOf { 0.dp }

/**
 * Measured glass-header height, including the status-bar inset.
 * A non-scrolling page that bleeds under the bar uses this as the lazy list's
 * top content padding, so the first item rests below the bar and can still
 * scroll into the header's backdrop sample.
 */
internal val LocalHolyBarHeight = staticCompositionLocalOf { 0.dp }

/**
 * A child inside the scrolling page can publish one overlay drawn with the
 * page chrome, outside the scroll. The scroll's height is unbounded, so a
 * glass popup composed in the list would be clipped or stretched.
 */
internal class PageOverlaySlot {
    var revision by mutableIntStateOf(0)
        private set
    var content: (@Composable BoxScope.() -> Unit)? = null
        private set

    fun install(layer: @Composable BoxScope.() -> Unit) {
        if (content != null) return
        content = layer
        revision++
    }
}

internal val LocalPageOverlaySlot = staticCompositionLocalOf<PageOverlaySlot?> { null }

/**
 * Page fill under the scrolling content.
 * A custom background paints the same opaque wash as the shell: the gradient,
 * then the picture at the current opacity. That covers the parent page still
 * composed underneath. It is drawn inside the header's recorded box, not as
 * another backdrop layer, so the bar keeps sampling the shell. Full-page glass
 * and the solid plate stay off. Play and about leave [pageGlass] false, so
 * they do not take the wash.
 */
@Composable
private fun PagePlate(pageGlass: Boolean, canvas: Color?) {
    if (pageGlass && LocalCatalogBarePage.current) {
        val paint = LocalCatalogWash.current
        CatalogWash(image = paint.image, photo = paint.photo)
        return
    }
    val backdrop = if (pageGlass) LocalCatalogPageBackdrop.current else null
    val plate = if (backdrop != null && isRuntimeShaderSupported()) {
        Modifier.catalogPageGlass(backdrop)
    } else {
        Modifier.background(canvas ?: GroupedSurface.page(MiuixTheme.colorScheme))
    }
    Box(Modifier.fillMaxSize().then(plate))
}

/** 页面正文左右沟槽。资源卡宽度按扣掉它之后的宽度计算，不要在外面再叠一层同样的边距。 */
internal const val HolyPageGutterDp = 16

/**
 * Fixed header, scrolling body, optional footer.
 * Activity pages keep status, navigation and keyboard insets outside that scroll.
 * A dialog that is already inset passes reserveInsets = false.
 * [overlayFooter] draws the footer over the scroll, with no plate of its own.
 * The scroll then runs to the bottom of this page, and its tail padding clears
 * the footer. Other pages keep the footer in the column below the scroll.
 */
@Composable
internal fun HolyPage(
    title: String,
    onBack: (() -> Unit)? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    reserveInsets: Boolean = true,
    extraBottom: androidx.compose.ui.unit.Dp = 0.dp,
    footer: @Composable (ColumnScope.() -> Unit)? = null,
    overlayFooter: Boolean = false,
    decoration: (@Composable () -> Unit)? = null,
    canvas: Color? = null,
    pageGlass: Boolean = false,
    glassHeader: Boolean = false,
    navigationIcon: (@Composable () -> Unit)? = null,
    headerActions: @Composable RowScope.() -> Unit = {},
    pageOverlay: @Composable BoxScope.() -> Unit = {},
    scrolling: Boolean = true,
    contentScrolled: Boolean = false,
    headerSeed: Dp = 0.dp,
    scrollState: ScrollState? = null,
    onScrollViewport: ((topPx: Float, bottomPx: Float) -> Unit)? = null,
    contentBleed: Boolean = false,
    horizontalBleed: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (footer != null && overlayFooter) {
        OverlayHolyPage(
            title = title,
            onBack = onBack,
            actionLabel = actionLabel,
            onAction = onAction,
            reserveInsets = reserveInsets,
            extraBottom = extraBottom,
            footer = footer,
            decoration = decoration,
            canvas = canvas,
            pageGlass = pageGlass,
            content = content,
        )
        return
    }
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val density = LocalDensity.current
    val rememberedScroll = rememberScrollState()
    val scroll = scrollState ?: rememberedScroll
    var barHeight by remember { mutableStateOf(headerSeed) }
    var headerSeeded by remember { mutableStateOf(headerSeed > 0.dp) }
    var viewport by remember { mutableStateOf(0.dp) }
    // The recorded box holds the opaque page fill and the cards. A custom
    // background uses that same pad, so the official header can blur the cards
    // into the picture instead of cropping them on the shell photo.
    val contentBackdrop = if (glassHeader && Build.VERSION.SDK_INT >= Appearance.BLUR_SDK) {
        rememberLayerBackdrop()
    } else {
        null
    }
    // 1.7.76 stopped applying horizontal safe-drawing. The column still called
    // imePadding(), which pads every side of the IME inset. On the 1.7.76
    // screenshots the cards start 16dp from the left and stop 24dp from the
    // right, and the wash itself reaches both physical edges. That extra 8dp
    // is the only horizontal inset this column still applied. Keyboard clearance
    // stays on the bottom: safe-drawing already includes the IME bottom.
    // glassHeader + contentBleed (CMS source/detail): paint to the physical bottom.
    // The previous safeDrawing bottom inset stopped the list above the nav bar and
    // left a blank plate strip. Lists keep their own bottom contentPadding so the
    // last row can clear the gesture area. Resource/settings keep the inset.
    val inset = when {
        !reserveInsets -> Modifier.imePadding()
        glassHeader && contentBleed -> Modifier.imePadding()
        glassHeader -> Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
        else -> Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
    }
    val overlaySlot = remember { PageOverlaySlot() }
    CompositionLocalProvider(LocalPageOverlaySlot provides overlaySlot) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (contentBackdrop != null) Modifier.layerBackdrop(contentBackdrop) else Modifier),
        ) {
        PagePlate(pageGlass, canvas)
        Column(
            Modifier
                .fillMaxSize()
                .then(inset),
        ) {
        if (!glassHeader) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(HolyIcons.Back, contentDescription = "返回", tint = colors.onSurface)
                    }
                }
                Text(
                    title,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    color = colors.onSurface,
                    style = styles.title2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (actionLabel != null && onAction != null) {
                    HeaderAction(actionLabel, onAction)
                }
            }
        }
        Column(
            Modifier
                .weight(1f)
                .onSizeChanged { size ->
                    if (size.height <= 0) return@onSizeChanged
                    val raw = with(density) { size.height.toDp() }
                    val body = (raw - if (glassHeader) barHeight else 0.dp).coerceAtLeast(1.dp)
                    if (body != viewport) viewport = body
                }
                .then(
                    if (onScrollViewport != null) {
                        Modifier.onGloballyPositioned { coords ->
                            val top = coords.positionInWindow().y
                            val header = if (glassHeader) with(density) { barHeight.toPx() } else 0f
                            onScrollViewport(top + header, top + coords.size.height)
                        }
                    } else {
                        Modifier
                    },
                )
                .then(if (scrolling) Modifier.verticalScroll(scroll) else Modifier)
                .padding(top = if (glassHeader && !contentBleed) barHeight else 0.dp)
                .padding(horizontal = if (contentBleed || horizontalBleed) 0.dp else HolyPageGutterDp.dp)
                .padding(bottom = if (contentBleed) 0.dp else 20.dp + if (footer == null) extraBottom else 0.dp),
        ) {
            val scope = this
            CompositionLocalProvider(
                LocalHolyViewport provides viewport,
                LocalHolyBarHeight provides if (glassHeader) barHeight else 0.dp,
            ) {
                scope.content()
            }
        }
        if (footer != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HolyPageGutterDp.dp)
                    .padding(top = 4.dp, bottom = 12.dp + extraBottom),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = footer,
            )
        }
        }
        if (decoration != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = if (glassHeader) barHeight else 0.dp)
                    .then(inset)
                    .padding(horizontal = HolyPageGutterDp.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                decoration()
            }
        }
        }
        CompositionLocalProvider(LocalCatalogContentBackdrop provides contentBackdrop) {
            if (glassHeader) {
                CatalogGlassHeader(
                    title = title,
                    scrolled = if (scrolling) scroll.canScrollBackward else contentScrolled,
                    backdrop = contentBackdrop,
                    navigationIcon = navigationIcon,
                    actions = headerActions,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .onSizeChanged { size ->
                            if (size.height <= 0) return@onSizeChanged
                            if (barHeight == 0.dp || headerSeeded) {
                                barHeight = with(density) { size.height.toDp() }
                                headerSeeded = false
                            }
                        },
                )
            }
            pageOverlay()
            val overlayRevision = overlaySlot.revision
            if (overlayRevision > 0) overlaySlot.content?.invoke(this)
        }
    }
    }
}

/**
 * Same page as [HolyPage], but the footer floats on the scroll.
 * The footer column has no background and no click handler, so the gaps
 * between its controls reach the list. [extraBottom] stays the bar clearance
 * the shell already computed; it is not a second navigation inset.
 */
@Composable
private fun OverlayHolyPage(
    title: String,
    onBack: (() -> Unit)?,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    reserveInsets: Boolean,
    extraBottom: androidx.compose.ui.unit.Dp,
    footer: @Composable ColumnScope.() -> Unit,
    decoration: (@Composable () -> Unit)?,
    canvas: Color?,
    pageGlass: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    val density = LocalDensity.current
    var headerPx by remember { mutableIntStateOf(0) }
    var overlayPx by remember { mutableIntStateOf(0) }
    val inset = if (reserveInsets) {
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
    } else {
        Modifier
    }
    val clearance = with(density) { overlayPx.toDp() }
    val header = with(density) { headerPx.toDp() }
    Box(Modifier.fillMaxSize()) {
        PagePlate(pageGlass, canvas)
        Box(
            Modifier
                .fillMaxSize()
                .then(inset),
        ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        if (size.height != headerPx) headerPx = size.height
                    }
                    .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(HolyIcons.Back, contentDescription = "返回", tint = colors.onSurface)
                    }
                }
                Text(
                    title,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    color = colors.onSurface,
                    style = styles.title2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (actionLabel != null && onAction != null) {
                    HeaderAction(actionLabel, onAction)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = HolyPageGutterDp.dp)
                    .padding(bottom = 20.dp + clearance),
                content = content,
            )
        }
        if (decoration != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = header, bottom = clearance)
                    .padding(horizontal = HolyPageGutterDp.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                decoration()
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    if (size.height != overlayPx) overlayPx = size.height
                }
                .padding(horizontal = HolyPageGutterDp.dp)
                .padding(top = 4.dp, bottom = 12.dp + extraBottom),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = footer,
        )
        }
    }
}

@Composable
internal fun HeaderAction(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = MiuixTheme.colorScheme.primary,
            style = MiuixTheme.textStyles.body1,
            maxLines = 1,
        )
    }
}

@Composable
internal fun SectionLabel(title: String, top: Dp = 18.dp) {
    Text(
        title,
        modifier = Modifier.padding(start = 4.dp, top = top, bottom = 8.dp),
        color = MiuixTheme.colorScheme.primary,
        style = MiuixTheme.textStyles.footnote1,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun SectionHeading(
    title: String,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f),
            color = MiuixTheme.colorScheme.primary,
            style = MiuixTheme.textStyles.footnote1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (action != null) action()
    }
}

@Composable
internal fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = GroupedSurface.card(colors),
            contentColor = colors.onSurfaceContainer,
        ),
    ) {
        Column(content = content)
    }
}

@Composable
internal fun Hairline() {
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
internal fun ToggleRow(
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    summaryMaxLines: Int = 2,
    extra: (@Composable () -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.padding(end = 12.dp).size(24.dp),
                tint = colors.onSurface,
            )
        }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                color = colors.onSurface,
                style = styles.body1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.isNotBlank()) {
                Text(
                    summary,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                    maxLines = summaryMaxLines,
                    softWrap = summaryMaxLines > 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        extra?.invoke()
        HolySwitch(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
        )
    }
}

@Composable
internal fun ChoiceBlock(
    title: String,
    summary: String?,
    labels: List<String>,
    selected: Int,
    icon: ImageVector? = null,
    onSelect: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 12.dp).size(24.dp),
                    tint = colors.onSurface,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.onSurface, style = styles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!summary.isNullOrBlank()) {
                    Text(
                        summary,
                        modifier = Modifier.padding(top = 2.dp),
                        color = colors.onSurfaceVariantSummary,
                        style = styles.footnote1,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    labels.forEachIndexed { index, label ->
                        val on = index == selected
                        Surface(
                            onClick = { onSelect(index) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = if (on) colors.primary else colors.surfaceContainer,
                        ) {
                            Box(
                                Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    color = if (on) colors.onPrimary else colors.onSurface,
                                    style = styles.button,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NavRow(
    title: String,
    summary: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = colors.onSurface,
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                title,
                color = colors.onSurface,
                style = styles.body1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.isNotBlank()) {
                Text(
                    summary,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            HolyIcons.Chevron,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = colors.onSurfaceVariantSummary,
        )
    }
}

@Composable
internal fun ActionRow(
    title: String,
    onClick: () -> Unit,
    destructive: Boolean = false,
    icon: ImageVector? = null,
    summary: String = "",
    enabled: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    val styles = MiuixTheme.textStyles
    if (icon == null) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Column {
                Text(
                    title,
                    color = if (destructive) colors.error else colors.primary,
                    style = styles.body1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (summary.isNotBlank()) {
                    Text(
                        summary,
                        color = colors.onSurfaceVariantSummary,
                        style = styles.footnote1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.padding(end = 12.dp).size(24.dp),
            tint = if (destructive) colors.error else colors.onSurface,
        )
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (destructive) colors.error else colors.onSurface,
                style = styles.body1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.isNotBlank()) {
                Text(
                    summary,
                    modifier = Modifier.padding(top = 2.dp),
                    color = colors.onSurfaceVariantSummary,
                    style = styles.footnote1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun TextAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    clicks: Boolean = true,
    emphasize: Boolean = false,
    destructive: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val color = when {
        destructive -> colors.error
        emphasize -> colors.primary
        else -> colors.onSurface
    }
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .then(if (clicks) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (enabled) color else color.copy(alpha = 0.38f),
            style = MiuixTheme.textStyles.body2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp),
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        style = MiuixTheme.textStyles.footnote1,
    )
}

@Composable
internal fun RowScope.FooterButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
) {
    top.yukonga.miuix.kmp.basic.Button(
        onClick = onClick,
        modifier = modifier.weight(1f),
        enabled = enabled,
        colors = if (primary) {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColorsPrimary()
        } else {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors()
        },
    ) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun FullButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = false,
) {
    top.yukonga.miuix.kmp.basic.Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        colors = if (primary) {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColorsPrimary()
        } else {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors()
        },
    ) {
        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
