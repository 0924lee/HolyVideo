package com.holyvideo.app.plugin

/** One row from a plugin's searchHot export. Badge fields are not part of the contract. */
data class PluginHotSearch(
    val videoId: String = "",
    val title: String,
    val plays: String = "",
)
