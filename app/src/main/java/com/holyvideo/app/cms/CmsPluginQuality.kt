package com.holyvideo.app.cms

import com.holyvideo.app.plugin.PluginPlayQuality
import com.holyvideo.app.plugin.PluginPlayResult

/** The declared rung the player would open for [url], or none when no menu is offered. */
data class CmsPluginQualityChoice(
    val options: List<PluginPlayQuality> = emptyList(),
    val selectedId: String = "",
    val url: String = "",
)

/**
 * Plugin-declared play qualities for the subscription player.
 * A source must declare at least two distinct playable HTTPS rungs before the
 * quality sheet switches to its menu; otherwise the existing HLS track-height
 * quality menu stays exactly as it is.
 */
object CmsPluginQualityPlan {
    fun options(qualities: List<PluginPlayQuality>): List<PluginPlayQuality> {
        val seen = HashSet<String>()
        val out = ArrayList<PluginPlayQuality>(qualities.size)
        for (quality in qualities) {
            val id = quality.id.trim()
            val url = quality.url.trim()
            if (id.isEmpty() || !url.startsWith("https://") || !seen.add(id)) continue
            out += quality.copy(id = id, label = quality.label.trim().ifEmpty { id }, url = url)
        }
        return out
    }

    fun menu(qualities: List<PluginPlayQuality>): List<PluginPlayQuality> =
        options(qualities).takeIf { it.size >= 2 }.orEmpty()

    fun select(play: PluginPlayResult, selectedId: String?): CmsPluginQualityChoice {
        val options = menu(play.qualities)
        if (options.isEmpty()) return CmsPluginQualityChoice(url = play.url)
        val wanted = selectedId?.trim().orEmpty()
        val chosen = options.firstOrNull { it.id == wanted }
            ?: options.firstOrNull { it.url == play.url.trim() }
            ?: options.firstOrNull { it.isDefault }
            ?: options.firstOrNull { it.isAuto }
            ?: options.first()
        return CmsPluginQualityChoice(
            options = options,
            selectedId = chosen.id,
            url = chosen.url.ifBlank { play.url },
        )
    }

    fun apply(play: PluginPlayResult, selectedId: String?): PluginPlayResult {
        val picked = select(play, selectedId)
        if (picked.url.isBlank() || picked.url == play.url) return play
        return play.copy(url = picked.url)
    }
}
