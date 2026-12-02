package com.holyvideo.app.plugin

object PluginVersions {
    fun compare(left: String, right: String): Int {
        val a = parts(left)
        val b = parts(right)
        val count = maxOf(a.size, b.size)
        for (index in 0 until count) {
            val delta = a.getOrElse(index) { 0 }.compareTo(b.getOrElse(index) { 0 })
            if (delta != 0) return delta
        }
        return 0
    }

    private fun parts(raw: String): List<Int> {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { piece -> piece.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    }
}
