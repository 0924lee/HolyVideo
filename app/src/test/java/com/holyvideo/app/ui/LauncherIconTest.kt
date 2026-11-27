package com.holyvideo.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.sqrt

class LauncherIconTest {
    @Test
    fun adaptiveIconSeparatesIvoryBackgroundFromTheEmblem() {
        val gradle = repoFile("app/build.gradle.kts")
        assertTrue(gradle.contains("versionName = \"1.7.91\""))
        assertTrue(gradle.contains("versionCode = 115"))
        assertTrue(gradle.contains("applicationId = \"com.holyvideo.app\""))
        assertTrue(gradle.contains("minSdk = 26"))

        val manifest = repoFile("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue(manifest.contains("android:roundIcon=\"@mipmap/ic_launcher_round\""))
        assertTrue(
            repoFile("app/src/main/res/values/colors.xml").contains(
                "<color name=\"ic_launcher_background\">#FFFDFAF3</color>",
            ),
        )
        assertFalse(File(repoRoot(), "app/src/main/res/drawable/ic_launcher_foreground.xml").exists())
        assertTrue(File(repoRoot(), "design/icon/holyvideo-icon-d-source.jpg").isFile)

        listOf("ic_launcher.xml", "ic_launcher_round.xml").forEach { name ->
            val xml = repoFile("app/src/main/res/mipmap-anydpi-v26/$name")
            assertTrue(name, xml.contains("<background android:drawable=\"@color/ic_launcher_background\" />"))
            assertTrue(name, xml.contains("<foreground android:drawable=\"@drawable/ic_launcher_foreground\" />"))
            assertTrue(name, xml.contains("<monochrome android:drawable=\"@drawable/ic_launcher_monochrome\" />"))
        }
    }

    @Test
    fun everyDensityHasASquareRoundForegroundAndMonochrome() {
        val scales = linkedMapOf("mdpi" to 1.0, "hdpi" to 1.5, "xhdpi" to 2.0, "xxhdpi" to 3.0, "xxxhdpi" to 4.0)
        scales.forEach { (density, scale) ->
            val legacy = png("app/src/main/res/mipmap-$density/ic_launcher.png")
            val round = png("app/src/main/res/mipmap-$density/ic_launcher_round.png")
            val foreground = png("app/src/main/res/drawable-$density/ic_launcher_foreground.png")
            val monochrome = png("app/src/main/res/drawable-$density/ic_launcher_monochrome.png")
            assertEquals("$density legacy", (48 * scale).toInt(), legacy.width)
            assertEquals(legacy.width, legacy.height)
            assertEquals("$density round", legacy.width, round.width)
            assertEquals("$density foreground", (108 * scale).toInt(), foreground.width)
            assertEquals(foreground.width, monochrome.width)
            assertEquals(foreground.height, monochrome.height)
        }
    }

    @Test
    fun foregroundKeepsTheWhiteHInsideTheCircularMask() {
        val foreground = png("app/src/main/res/drawable-xxxhdpi/ic_launcher_foreground.png")
        val monochrome = png("app/src/main/res/drawable-xxxhdpi/ic_launcher_monochrome.png")
        val legacy = png("app/src/main/res/mipmap-xxxhdpi/ic_launcher.png")
        val round = png("app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png")
        val size = foreground.width
        assertEquals(0, foreground.alpha(0, 0))
        assertEquals(0, foreground.alpha(size - 1, size - 1))
        assertIvory(legacy, 0, 0)
        assertIvory(legacy, legacy.width - 1, legacy.height - 1)
        assertEquals(255, legacy.alpha(0, 0))
        assertEquals(0, round.alpha(0, 0))
        assertEquals(0, round.alpha(round.width - 1, 0))
        val roundCenter = round.argb(round.width / 2, round.height / 2)
        assertEquals(255, alpha(roundCenter))
        assertTrue(red(roundCenter) > 248 && green(roundCenter) > 248 && blue(roundCenter) > 248)

        val center = foreground.argb(size / 2, size / 2)
        assertEquals(255, alpha(center))
        assertTrue(red(center) > 248 && green(center) > 248 && blue(center) > 248)
        assertEquals(0, monochrome.alpha(size / 2, size / 2))

        var coral = 0
        var exactCoral = 0
        var letter = 0
        var maxRadius = 0.0
        val mid = (size - 1) / 2.0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val pixel = foreground.argb(x, y)
                val opacity = alpha(pixel)
                if (opacity > 24) {
                    val radius = sqrt((x - mid) * (x - mid) + (y - mid) * (y - mid))
                    if (radius > maxRadius) maxRadius = radius
                }
                if (opacity == 255 && red(pixel) > 220 && green(pixel) < 140 && blue(pixel) < 140) {
                    coral += 1
                    if (red(pixel) == 255 && green(pixel) == 98 && blue(pixel) == 91) {
                        exactCoral += 1
                        assertTrue(monochrome.alpha(x, y) >= 250)
                    }
                }
                if (opacity > 240 && red(pixel) > 248 && green(pixel) > 248 && blue(pixel) > 248) {
                    letter += 1
                    assertTrue(monochrome.alpha(x, y) <= 16)
                }
            }
        }
        assertTrue("coral emblem $coral", coral > 1000)
        assertTrue("flat coral $exactCoral of $coral", exactCoral > 1000 && exactCoral * 10 > coral * 9)
        assertTrue("white H $letter", letter > 1000)
        assertTrue("emblem radius $maxRadius", maxRadius < size * 0.46)
    }

    @Test
    fun artworkIsEightyPercentOfTheOneSevenTwentyFourIcon() {
        assertTrue(repoFile("design/icon/render_launcher_icons.py").contains("ARTWORK_SCALE = 0.8"))
        val scales = linkedMapOf("mdpi" to 1.0, "hdpi" to 1.5, "xhdpi" to 2.0, "xxhdpi" to 3.0, "xxxhdpi" to 4.0)
        // Visual bounds of the 1.7.24 foreground and monochrome, alpha >= 16, inclusive pixels.
        val previousForeground = mapOf(
            "mdpi" to Box(24, 17, 89, 90),
            "hdpi" to Box(36, 26, 133, 135),
            "xhdpi" to Box(49, 35, 178, 181),
            "xxhdpi" to Box(72, 53, 268, 271),
            "xxxhdpi" to Box(96, 71, 357, 362),
        )
        val previousMonochrome = mapOf(
            "mdpi" to Box(24, 17, 89, 89),
            "hdpi" to Box(36, 26, 133, 133),
            "xhdpi" to Box(49, 35, 178, 178),
            "xxhdpi" to Box(73, 53, 267, 267),
            "xxxhdpi" to Box(98, 71, 356, 356),
        )
        scales.forEach { (density, scale) ->
            val foreground = png("app/src/main/res/drawable-$density/ic_launcher_foreground.png")
            val monochrome = png("app/src/main/res/drawable-$density/ic_launcher_monochrome.png")
            val legacy = png("app/src/main/res/mipmap-$density/ic_launcher.png")
            val round = png("app/src/main/res/mipmap-$density/ic_launcher_round.png")
            assertEquals((108 * scale).toInt(), foreground.width)
            assertEquals(foreground.width, foreground.height)
            assertEquals((48 * scale).toInt(), legacy.width)
            assertEquals(legacy.width, round.width)
            assertEquals(0, foreground.alpha(0, 0))
            assertIvory(legacy, 0, 0)
            assertIvory(legacy, legacy.width - 1, legacy.height - 1)
            assertEquals(0, round.alpha(0, 0))
            assertIvory(round, round.width / 2, 3)
            assertEquals(255, round.alpha(round.width / 2, 3))

            val before = previousForeground.getValue(density)
            val after = foreground.bounds()
            val widthRatio = after.width / before.width.toDouble()
            val heightRatio = after.height / before.height.toDouble()
            assertTrue("$density foreground width $widthRatio", abs(widthRatio - 0.8) <= 0.01)
            assertTrue("$density foreground height $heightRatio", abs(heightRatio - 0.8) <= 0.01)
            assertTrue("$density foreground center x", abs(after.centerX - before.centerX) <= 1.0)
            assertTrue("$density foreground center y", abs(after.centerY - before.centerY) <= 1.0)

            val monoBefore = previousMonochrome.getValue(density)
            val monoAfter = monochrome.bounds()
            val monoWidth = monoAfter.width / monoBefore.width.toDouble()
            val monoHeight = monoAfter.height / monoBefore.height.toDouble()
            assertTrue("$density monochrome width $monoWidth", abs(monoWidth - 0.8) <= 0.01)
            assertTrue("$density monochrome height $monoHeight", abs(monoHeight - 0.8) <= 0.01)
            val expectedX = before.centerX + 0.8 * (monoBefore.centerX - before.centerX)
            val expectedY = before.centerY + 0.8 * (monoBefore.centerY - before.centerY)
            assertTrue("$density monochrome center x", abs(monoAfter.centerX - expectedX) <= 1.0)
            assertTrue("$density monochrome center y", abs(monoAfter.centerY - expectedY) <= 1.0)
        }
    }

    @Test
    fun startupSplashUsesTheInsetLauncherIconOnce() {
        val theme = repoFile("app/src/main/res/values/themes.xml")
        val manifest = repoFile("app/src/main/AndroidManifest.xml")
        assertTrue(theme.contains("<item name=\"android:windowBackground\">@color/black</item>"))
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue(manifest.contains("android:theme=\"@style/Theme.HolyVideo\""))
        assertFalse(theme.contains("windowSplashScreenAnimatedIcon"))
        assertFalse(theme.contains("windowSplashScreenBrandingImage"))
        assertFalse(theme.contains("windowSplashScreenIconBackgroundColor"))
        assertTrue(File(repoRoot(), "design/icon/preview-inset-comparison.png").isFile)
    }

    private class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width = right - left + 1
        val height = bottom - top + 1
        val centerX = (left + right + 1) / 2.0
        val centerY = (top + bottom + 1) / 2.0
    }

    private fun Png.bounds(threshold: Int = 16): Box {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (alpha(x, y) >= threshold) {
                    if (x < left) left = x
                    if (y < top) top = y
                    if (x > right) right = x
                    if (y > bottom) bottom = y
                }
            }
        }
        check(right >= 0) { "artwork bounds are empty" }
        return Box(left, top, right, bottom)
    }

    private fun assertIvory(image: Png, x: Int, y: Int) {
        val pixel = image.argb(x, y)
        assertEquals(253, red(pixel))
        assertEquals(250, green(pixel))
        assertEquals(243, blue(pixel))
    }

    private class Png(val width: Int, val height: Int, private val pixels: IntArray) {
        fun argb(x: Int, y: Int) = pixels[y * width + x]

        fun alpha(x: Int, y: Int) = argb(x, y) ushr 24
    }

    private fun png(path: String): Png {
        val file = File(repoRoot(), path)
        assertTrue(path, file.isFile)
        val bytes = file.readBytes()
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        assertTrue(path, bytes.copyOfRange(0, 8).contentEquals(signature))
        var width = 0
        var height = 0
        var colorType = -1
        val data = ArrayList<Byte>()
        var cursor = 8
        while (cursor + 8 <= bytes.size) {
            val length = int32(bytes, cursor)
            val type = String(bytes, cursor + 4, 4, Charsets.US_ASCII)
            val start = cursor + 8
            when (type) {
                "IHDR" -> {
                    width = int32(bytes, start)
                    height = int32(bytes, start + 4)
                    assertEquals(8, bytes[start + 8].toInt())
                    colorType = bytes[start + 9].toInt()
                    assertEquals(0, bytes[start + 12].toInt())
                }
                "IDAT" -> for (index in start until start + length) data += bytes[index]
                "IEND" -> break
            }
            cursor = start + length + 4
        }
        val channels = when (colorType) {
            2 -> 3
            6 -> 4
            else -> error("$path color type $colorType")
        }
        val inflated = ByteArray(height * (width * channels + 1))
        val inflater = Inflater()
        inflater.setInput(data.toByteArray())
        val written = inflater.inflate(inflated)
        inflater.end()
        check(written == inflated.size) { "$path inflated $written of ${inflated.size}" }
        val stride = width * channels
        val raw = ByteArray(height * stride)
        var source = 0
        for (y in 0 until height) {
            val filter = inflated[source].toInt()
            source += 1
            for (x in 0 until stride) {
                val current = inflated[source].toInt() and 0xff
                source += 1
                val left = if (x >= channels) raw[y * stride + x - channels].toInt() and 0xff else 0
                val up = if (y > 0) raw[(y - 1) * stride + x].toInt() and 0xff else 0
                val upperLeft = if (y > 0 && x >= channels) raw[(y - 1) * stride + x - channels].toInt() and 0xff else 0
                val value = when (filter) {
                    0 -> current
                    1 -> current + left
                    2 -> current + up
                    3 -> current + (left + up) / 2
                    4 -> current + paeth(left, up, upperLeft)
                    else -> error("filter $filter")
                }
                raw[y * stride + x] = value.toByte()
            }
        }
        val pixels = IntArray(width * height)
        for (index in pixels.indices) {
            val offset = index * channels
            val red = raw[offset].toInt() and 0xff
            val green = raw[offset + 1].toInt() and 0xff
            val blue = raw[offset + 2].toInt() and 0xff
            val alpha = if (channels == 4) raw[offset + 3].toInt() and 0xff else 255
            pixels[index] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }
        return Png(width, height, pixels)
    }

    private fun paeth(left: Int, up: Int, upperLeft: Int): Int {
        val estimate = left + up - upperLeft
        val leftDistance = abs(estimate - left)
        val upDistance = abs(estimate - up)
        val upperLeftDistance = abs(estimate - upperLeft)
        return when {
            leftDistance <= upDistance && leftDistance <= upperLeftDistance -> left
            upDistance <= upperLeftDistance -> up
            else -> upperLeft
        }
    }

    private fun int32(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xff) shl 24) or
            ((bytes[offset + 1].toInt() and 0xff) shl 16) or
            ((bytes[offset + 2].toInt() and 0xff) shl 8) or
            (bytes[offset + 3].toInt() and 0xff)
    }

    private fun alpha(pixel: Int) = pixel ushr 24

    private fun red(pixel: Int) = (pixel shr 16) and 0xff

    private fun green(pixel: Int) = (pixel shr 8) and 0xff

    private fun blue(pixel: Int) = pixel and 0xff

    private fun repoFile(path: String) = File(repoRoot(), path).readText()

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found from ${System.getProperty("user.dir")}")
    }
}
