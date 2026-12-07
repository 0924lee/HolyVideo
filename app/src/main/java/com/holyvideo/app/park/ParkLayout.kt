package com.holyvideo.app.park

/**
 * How a source page is drawn. Home and domain cards do not use this.
 * The source declares [browseLayout] and each item declares a presentation.
 * Sections win, then posts, then an explicit list or a novel. Other works
 * are a cover grid. A missing cover stays a type icon.
 */
object ParkLayout {
    enum class Kind { Grid, List, Posts, Sections }

    fun kind(type: String, browseLayout: String, presentations: List<String>, sectionCount: Int): Kind {
        if (sectionCount > 0) return Kind.Sections
        if (presentations.any { it == "post" } || type == "article") return Kind.Posts
        if (browseLayout == "list" || type == "novel" || type == "voice") return Kind.List
        return Kind.Grid
    }

    /** LeePark gridColumnsFor. A phone at least 360dp wide is three columns. */
    fun columns(widthDp: Float): Int = when {
        widthDp >= 1200f -> 7
        widthDp >= 900f -> 5
        widthDp >= 600f -> 4
        widthDp >= 360f -> 3
        else -> 2
    }

    /** Median cover aspect declared by the items. Playable works default to 16:9. */
    fun aspect(aspects: List<Float>, playable: Boolean): Float {
        val usable = aspects.filter { it > 0f }.sorted()
        if (usable.isEmpty()) return if (playable) 16f / 9f else 0.7f
        return usable[usable.size / 2].coerceIn(0.5f, 1.9f)
    }
}
