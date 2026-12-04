package com.holyvideo.app.plugin

/** Keep the primary method first, but prefer a response with usable entries. */
object PluginHostCompat {
    val topicList: List<String> = listOf("topics", "api_topics")
    val topicDetail: List<String> = listOf("topicVideos", "api_topic")
    val rank: List<String> = listOf("rankings", "hot", "api_rank")
    val rankKinds: List<String> = listOf("hot", "recommend")
    val authors: List<String> = listOf("authors", "api_popular_authors")
    val tags: List<String> = listOf("tags", "api_tags")
    val hotTags: List<String> = listOf("hotTags", "api_hot_tags")

    suspend fun <T : Any> firstValue(
        methods: List<String>,
        parse: (String) -> T,
        hasItems: (T) -> Boolean,
        call: suspend (String) -> PluginCall,
    ): T? {
        var empty: T? = null
        for (method in methods) {
            when (val result = call(method)) {
                is PluginCall.Missing -> continue
                is PluginCall.Value -> {
                    val parsed = parse(result.json)
                    if (hasItems(parsed)) return parsed
                    if (empty == null) empty = parsed
                }
            }
        }
        // Distinguish an empty directory from a directory the plugin doesn't implement.
        return empty
    }

    suspend fun <T : Any> firstRank(
        methods: List<String>,
        kinds: List<String>,
        parse: (String) -> T,
        hasItems: (T) -> Boolean,
        call: suspend (method: String, kind: String) -> PluginCall,
    ): T? {
        var empty: T? = null
        for (method in methods) {
            for (kind in kinds) {
                when (val result = call(method, kind)) {
                    is PluginCall.Missing -> break
                    is PluginCall.Value -> {
                        val parsed = parse(result.json)
                        if (hasItems(parsed)) return parsed
                        if (empty == null) empty = parsed
                    }
                }
            }
        }
        return empty
    }
}
