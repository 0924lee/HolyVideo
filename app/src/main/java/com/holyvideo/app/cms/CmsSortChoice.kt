package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginSort

/** Selects the server sort key for tag, author-work and topic lists. */
object CmsSortChoice {
    fun selected(sorts: List<PluginSort>, key: String): PluginSort? {
        val wanted = key.trim()
        if (wanted.isNotEmpty()) {
            sorts.firstOrNull { it.key == wanted }?.let { return it }
        }
        return sorts.firstOrNull { it.default } ?: sorts.firstOrNull()
    }

    fun index(sorts: List<PluginSort>, key: String): Int {
        val chosen = selected(sorts, key) ?: return 0
        return sorts.indexOf(chosen).coerceAtLeast(0)
    }
}
