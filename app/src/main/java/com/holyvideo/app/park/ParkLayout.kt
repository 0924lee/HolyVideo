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
}
