package com.hentaipark.hentai_park

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import kotlin.math.abs

class CoverPictureBlurTest {
    private fun tripleLoop(
        input: IntArray,
        result: IntArray,
        width: Int,
        height: Int,
        reach: Int,
        transpose: Boolean,
    ) {
        val across = if (transpose) height else width
        val lines = if (transpose) width else height
        val divisor = reach * 2 + 1
        for (line in 0 until lines) {
            for (offset in 0 until across) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                for (delta in -reach..reach) {
                    val i = (offset + delta).coerceIn(0, across - 1)
                    val color = input[if (transpose) i * width + line else line * width + i]
                    a += color ushr 24
                    r += (color ushr 16) and 255
                    g += (color ushr 8) and 255
                    b += color and 255
                }
                result[if (transpose) offset * width + line else line * width + offset] =
                    ((a / divisor) shl 24) or ((r / divisor) shl 16) or ((g / divisor) shl 8) or (b / divisor)
            }
        }
    }

    @Test
    fun runningSumMatchesTripleLoopForClampedEdgesAndRadii() {
        val random = java.util.Random(12345)
        for (width in 1..7) {
            for (height in 1..5) {
                val input = IntArray(width * height) {
                    // Include full ARGB values, including alpha variation and negative ints.
                    random.nextInt()
                }
                for (reach in 1..6) {
                    for (transpose in listOf(false, true)) {
                        val expected = IntArray(input.size)
                        val actual = IntArray(input.size)
                        tripleLoop(input, expected, width, height, reach, transpose)
                        boxBlurPass(input, actual, width, height, reach, transpose)
                        assertArrayEquals(
                            "mismatch width=$width height=$height reach=$reach transpose=$transpose",
                            expected,
                            actual,
                        )
                    }
                }
            }
        }
    }
}
