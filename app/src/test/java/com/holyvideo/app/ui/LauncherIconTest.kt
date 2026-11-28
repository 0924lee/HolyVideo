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
        assertTrue(gradle.contains("versionName = \"1.7.95\""))
        assertTrue(gradle.contains("versionCode = 119"))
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
    fun foregroundUsesTheFinalizedPathsWithoutASecondScale() {
        val script = repoFile("design/icon/render_vector_icons.py")
        assertFalse(script.contains("ARTWORK_SCALE"))
        assertTrue(repoFile("design/icon/render_launcher_icons.py").contains("Do not run it."))
        val foregroundXml = repoFile("app/src/main/res/drawable-anydpi/ic_launcher_foreground.xml")
        val coral = pathData(foregroundXml, "coral")
        val letter = pathData(foregroundXml, "letter")
        assertTrue(coral.startsWith("M 294.00 333.72"))
        assertTrue(letter.startsWith("M 582.00 413.00"))
        assertFalse(File(repoRoot(), "app/src/main/res/drawable/ic_launcher_foreground.xml").exists())
        listOf(
            "app/src/main/res/drawable/ic_splash.xml",
            "app/src/main/res/drawable-v31/ic_splash_mark.xml",
        ).forEach { path ->
            val xml = repoFile(path)
            assertFalse(path, xml.contains("adaptive-icon"))
            assertTrue(path, xml.contains("android:scaleX=\"1.5\""))
            assertTrue(path, xml.contains("android:scaleY=\"1.5\""))
            assertTrue(path, xml.contains("android:pivotX=\"512\""))
            assertTrue(path, xml.contains("android:pivotY=\"512\""))
            assertEquals(path, coral, pathData(xml, "coral"))
            assertEquals(path, letter, pathData(xml, "letter"))
        }
        // Inclusive pixel bounds of the same 1024-layer path, drawn 1:1. Not scaled by another 0.8.
        val layerLeft = 294.0
        val layerTop = 238.51
        val layerRight = 784.28
        val layerBottom = 780.74
        val scales = linkedMapOf("mdpi" to 1.0, "hdpi" to 1.5, "xhdpi" to 2.0, "xxhdpi" to 3.0, "xxxhdpi" to 4.0)
        scales.forEach { (density, scale) ->
            val size = (108 * scale)
            val box = png("app/src/main/res/drawable-$density/ic_launcher_foreground.png").bounds()
            assertTrue("$density left ${box.left}", abs(box.left - layerLeft / 1024.0 * size) <= 2.0)
            assertTrue("$density top ${box.top}", abs(box.top - layerTop / 1024.0 * size) <= 2.0)
            assertTrue("$density right ${box.right}", abs(box.right - layerRight / 1024.0 * size) <= 2.0)
            assertTrue("$density bottom ${box.bottom}", abs(box.bottom - layerBottom / 1024.0 * size) <= 2.0)
        }
    }

    @Test
    fun coldStartPlaysSchemeGWithoutAnAdaptiveInset() {
        val theme = repoFile("app/src/main/res/values/themes.xml")
        val manifest = repoFile("app/src/main/AndroidManifest.xml")
        assertTrue(theme.contains("<item name=\"android:windowBackground\">@color/black</item>"))
        assertTrue(theme.contains("parent=\"Theme.SplashScreen\""))
        assertTrue(theme.contains("<item name=\"windowSplashScreenBackground\">@color/black</item>"))
        assertTrue(theme.contains("<item name=\"windowSplashScreenAnimatedIcon\">@drawable/ic_splash</item>"))
        assertTrue(theme.contains("<item name=\"windowSplashScreenAnimationDuration\">1000</item>"))
        assertTrue(theme.contains("<item name=\"postSplashScreenTheme\">@style/Theme.HolyVideo</item>"))
        assertFalse(theme.contains("windowSplashScreenBrandingImage"))
        assertFalse(theme.contains("windowSplashScreenIconBackgroundColor"))
        assertFalse(theme.contains("Theme.SplashScreen.IconBackground"))
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue(manifest.contains("android:theme=\"@style/Theme.HolyVideo\""))
        val feedBlock = manifest.substringAfter(".ui.FeedActivity").substringBefore("<activity")
        assertTrue(feedBlock.contains("android:theme=\"@style/Theme.HolyVideo.Splash\""))
        assertTrue(
            repoFile("app/src/main/res/values-v33/themes.xml").contains(
                "<item name=\"android:windowSplashScreenBehavior\">icon_preferred</item>",
            ),
        )
        val animated = repoFile("app/src/main/res/drawable-v31/ic_splash.xml")
        assertTrue(animated.contains("<animated-vector"))
        assertTrue(animated.contains("@drawable/ic_splash_mark"))
        assertFalse(animated.contains("adaptive-icon"))
        val rise = repoFile("app/src/main/res/animator/splash_rise.xml")
        assertTrue(rise.contains("android:duration=\"1000\""))
        assertTrue(rise.contains("android:fraction=\"0.78\""))
        assertTrue(rise.contains("android:value=\"720\""))
        assertTrue(rise.contains("android:value=\"-18\""))
        assertTrue(rise.contains("android:value=\"0\""))
        assertTrue(rise.contains("@android:interpolator/fast_out_slow_in"))
        val fade = repoFile("app/src/main/res/animator/splash_fade.xml")
        assertTrue(fade.contains("android:duration=\"220\""))
        assertTrue(fade.contains("android:propertyName=\"fillAlpha\""))
        assertTrue(fade.contains("@android:interpolator/fast_out_slow_in"))
        assertTrue(repoFile("app/src/main/res/drawable-v31/ic_splash_mark.xml").contains("android:translateY=\"720\""))
        assertTrue(repoFile("app/src/main/res/drawable/ic_splash.xml").contains("android:translateY=\"0\""))
        assertFalse(repoFile("app/src/main/res/drawable/ic_splash.xml").contains("<animated-vector"))
        val feed = repoFile("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        val onCreate = feed.substringAfter("override fun onCreate")
        assertTrue(onCreate.indexOf("installSplashScreen()") < onCreate.indexOf("super.onCreate"))
        assertTrue(feed.contains("SPLASH_HOLD_MS = 1_000L"))
        assertTrue(feed.contains("setKeepOnScreenCondition"))
        val about = repoFile("app/src/main/java/com/holyvideo/app/ui/compose/AboutScreen.kt")
        assertTrue(about.contains("Modifier.size(96.dp)"))
        assertTrue(about.contains("RoundedCornerShape(24.dp)"))
        assertTrue(about.contains("installedIcon(context)"))
        assertTrue(repoFile("app/build.gradle.kts").contains("libs.androidx.splashscreen"))
        assertTrue(repoFile("gradle/libs.versions.toml").contains("androidx.core:core-splashscreen"))
    }

    private fun pathData(xml: String, name: String): String {
        val start = xml.indexOf("android:name=\"$name\"")
        check(start >= 0) { name }
        val key = "android:pathData=\""
        val data = xml.indexOf(key, start)
        check(data >= 0) { name }
        val from = data + key.length
        return xml.substring(from, xml.indexOf('"', from))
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
