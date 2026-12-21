package com.holyvideo.app.leepark

import org.json.JSONArray
import org.json.JSONObject

/**
 * 音声目录筛选与语言标签（对齐旧 LeePark `core/voice.dart` 的 `matchVoiceSubtitles` /
 * `voiceTrackLanguage` 与 `voice_directory_page.dart` 的 all/audio/video/mixed + 语言规则）。
 */
object VoiceFilterLogic {
    private val subtitleExt = setOf("lrc", "vtt", "srt")
    private val mediaExt = setOf(
        "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus",
        "mp4", "m4v", "mkv", "webm", "m3u8",
    )

    private fun stem(name: String, extensions: Set<String>): String? {
        if (name.contains('/') || name.contains('\\')) return null
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        if (name.substring(dot + 1).lowercase() !in extensions) return null
        return name.substring(0, dot).lowercase()
    }

    private fun nodeType(node: JSONObject): String = node.optString("type").ifBlank { "audio" }

    private fun subtitleIds(node: JSONObject): List<String> = node.optJSONArray("subtitleIds")?.let { arr ->
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { id -> id.isNotBlank() } }
    }.orEmpty()

    /** 返回 trackId -> 关联的字幕节点（显式 subtitleIds + 同级同名 lrc/vtt/srt）。 */
    fun matchSubtitles(siblings: List<JSONObject>): Map<String, List<JSONObject>> {
        val subtitlesByStem = HashMap<String, MutableList<JSONObject>>()
        val byId = HashMap<String, JSONObject>()
        for (node in siblings) {
            if (nodeType(node) != "subtitle") continue
            val id = node.optString("id")
            if (id.isNotBlank()) byId[id] = node
            val name = node.optString("name")
            stem(name, subtitleExt)?.let { subtitlesByStem.getOrPut(it) { ArrayList() }.add(node) }
        }
        val result = HashMap<String, List<JSONObject>>()
        for (node in siblings) {
            val type = nodeType(node)
            if (type != "audio" && type != "video") continue
            val matches = LinkedHashMap<String, JSONObject>()
            for (id in subtitleIds(node)) byId[id]?.let { matches[it.optString("id")] = it }
            stem(node.optString("name"), mediaExt)?.let { s ->
                subtitlesByStem[s]?.forEach { matches[it.optString("id")] = it }
            }
            val trackId = node.optString("id")
            if (matches.isNotEmpty() && trackId.isNotBlank()) result[trackId] = matches.values.toList()
        }
        return result
    }

    /** 返回 chineseSpoken / chineseSubtitled / foreignOriginal 或空串（unknown）。 */
    fun trackLanguage(track: JSONObject, siblings: List<JSONObject>, inherited: String?): String {
        val matched = matchSubtitles(siblings)[track.optString("id")].orEmpty()
        if (matched.any { it.optString("subtitleLanguage") == "zh" }) return "chineseSubtitled"
        val own = track.optString("voiceLanguageStatus")
        if (own.isNotBlank() && own != "unknown") return own
        val parent = inherited.orEmpty()
        return if (parent.isNotBlank() && parent != "unknown") parent else ""
    }

    fun languageLabel(code: String): String? = when (code) {
        "chineseSpoken" -> "中文配音"
        "chineseSubtitled" -> "中文字幕"
        "foreignOriginal" -> "外语原版"
        else -> null
    }

    /**
     * 目录筛选：目录节点始终显示；非目录节点按媒体类型与语言过滤。
     * mixed = 可播放音视频且当前目录已同时出现音频与视频节点。
     */
    fun included(
        node: JSONObject,
        siblings: List<JSONObject>,
        mediaFilter: String,
        languageFilter: String,
        inheritedLanguage: String?,
    ): Boolean {
        val type = nodeType(node)
        if (type == "directory") return true
        val playable = type == "audio" || type == "video"
        val hasAudio = siblings.any { nodeType(it) == "audio" }
        val hasVideo = siblings.any { nodeType(it) == "video" }
        val mediaOk = when (mediaFilter) {
            "all" -> true
            "audio" -> type == "audio"
            "video" -> type == "video"
            "mixed" -> playable && hasAudio && hasVideo
            else -> true
        }
        if (!mediaOk) return false
        if (languageFilter == "all") return true
        if (!playable) return false
        return trackLanguage(node, siblings, inheritedLanguage) == languageFilter
    }
}

/** 作品级筛选（对齐旧 voice_work_filters.dart：媒体形态 / 语言状态）。 */
object VoiceWorkFilterLogic {
    fun form(workJson: JSONObject): String = workJson.optString("voiceMediaForm").ifBlank { "unknown" }
    fun language(workJson: JSONObject): String = workJson.optString("voiceLanguageStatus").ifBlank { "unknown" }
    fun formLabel(form: String): String? = when (form) {
        "audioOnly" -> "纯音频"
        "videoOnly" -> "带视频"
        "mixed" -> "音画混合"
        else -> null
    }
    fun languageLabel(code: String): String? = when (code) {
        "chineseSpoken" -> "中文配音"
        "chineseSubtitled" -> "中文字幕"
        "foreignOriginal" -> "外语原版"
        else -> null
    }
    fun included(workJson: JSONObject, formFilter: String, languageFilter: String): Boolean {
        val form = form(workJson)
        val language = language(workJson)
        val formOk = when (formFilter) {
            "all" -> true
            "unknown" -> form == "unknown"
            else -> form == formFilter
        }
        val languageOk = when (languageFilter) {
            "all" -> true
            "unknown" -> language == "unknown"
            else -> language == languageFilter
        }
        return formOk && languageOk
    }
}
