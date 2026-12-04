package com.holyvideo.app.plugin

/**
 * Primary method names stay first. A missing method may try the next observed name.
 * A returned value, including an empty page, stops the walk.
 */
object PluginHostCompat {
    val topicList: List<String> = listOf("topics", "api_topics")
    val topicDetail: List<String> = listOf("topicVideos", "api_topic")
    val rank: List<String> = listOf("rankings", "hot", "api_rank")
    val rankKinds: List<String> = listOf("hot", "recommend")
    val authors: List<String> = listOf("authors", "api_popular_authors")
    val tags: List<String> = listOf("tags", "api_tags")
    val hotTags: List<String> = listOf("hotTags", "api_hot_tags")

    suspend fun firstValue(
        methods: List<String>,
        call: suspend (String) -> PluginCall,
    ): String? {
        for (method in methods) {
            when (val result = call(method)) {
                is PluginCall.Missing -> continue
                is PluginCall.Value -> return result.json
            }
        }
        return null
    }

    /**
     * Within a method that exists, try kinds until one payload has items.
     * A missing method moves to the next name. An existing method that returns
     * no items does not continue to the next method.
     */
    suspend fun firstRank(
        methods: List<String>,
        kinds: List<String>,
        call: suspend (method: String, kind: String) -> PluginCall,
        hasItems: (String) -> Boolean,
    ): String? {
        for (method in methods) {
            var present = false
            var empty: String? = null
            for (kind in kinds) {
                when (val result = call(method, kind)) {
                    is PluginCall.Missing -> break
                    is PluginCall.Value -> {
                        present = true
                        if (hasItems(result.json)) return result.json
                        empty = result.json
                    }
                }
            }
            if (present) return empty
        }
        return null
    }
}
