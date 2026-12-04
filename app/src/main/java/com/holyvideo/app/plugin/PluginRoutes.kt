package com.holyvideo.app.plugin

data class PluginRoutePlan(
    val post: Boolean,
    val channelId: String,
    val sort: String,
    val method: String,
    val cacheKind: String,
    val cacheQuery: String,
)

object PluginRoutes {
    const val POST = "post"
    private const val MARK = "\u0002post\u0002"

    fun chip(channel: PluginChannel, sortKey: String): String {
        val body = if (sortKey.isBlank()) channel.id else "${channel.id}\u001f$sortKey"
        return if (channel.posts) MARK + body else body
    }

    fun plan(typeId: String): PluginRoutePlan {
        val post = typeId.startsWith(MARK)
        val body = if (post) typeId.removePrefix(MARK) else typeId
        return PluginRoutePlan(
            post = post,
            channelId = body.substringBefore('\u001f'),
            sort = body.substringAfter('\u001f', ""),
            method = if (post) "postCategory" else "category",
            cacheKind = if (post) POST else "category",
            cacheQuery = body,
        )
    }

    fun args(post: Boolean, route: String, sort: String, page: Int, quote: (String) -> String): String {
        val key = if (post) "route" else "cate"
        val sortValue = if (sort.isBlank()) "null" else quote(sort)
        return """{"$key":${quote(route)},"page":$page,"size":20,"sort":$sortValue}"""
    }
}
