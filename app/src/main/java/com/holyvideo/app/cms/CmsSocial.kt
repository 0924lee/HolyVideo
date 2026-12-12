package com.holyvideo.app.cms

/** Site-reported engagement counts from plugin detail. Zero means missing or empty. */
data class CmsCounts(
    val like: Long = 0L,
    val collect: Long = 0L,
    val comment: Long = 0L,
)

data class CmsComment(
    val id: String,
    val nickname: String,
    val avatar: String = "",
    val text: String,
    val time: String = "",
    val likeCount: Long = 0L,
    val pinned: Boolean = false,
)

data class CmsCommentPage(
    val ep: Int,
    val items: List<CmsComment>,
    val page: Int,
    val pages: Int,
    val total: Int,
)
