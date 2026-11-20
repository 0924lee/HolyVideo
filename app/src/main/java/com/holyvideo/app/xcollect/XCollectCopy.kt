package com.holyvideo.app.xcollect

/**
 * On-screen wording for 「从 X 生成」.
 * Each line stops at a phrase boundary so a phone does not cut a word in half.
 */
object XCollectCopy {
    const val intro =
        "贴上你自己的整段 cookie。\n" +
            "用它读取一个公开账号的原视频，\n" +
            "并写成目录。\n" +
            "\n" +
            "不下载视频。\n" +
            "应用不会读取浏览器，\n" +
            "也不会把 cookie 写进目录。\n" +
            "登录没失效之前，不用再贴。"

    const val cookieHelp =
        "整段 cookie\n" +
            "可以是请求头、cookies.txt，\n" +
            "或 JSON。"

    const val cookieHint = "贴在这里"
    const val tokenHint = "或只填 auth_token"
    const val ct0Hint = "或只填 ct0"
    const val remember = "记住登录状态"
    const val rememberDetail = "失效前不用再贴。\n加密存在这台手机。"
    const val skipReplies = "跳过回复"
    const val includeRetweets = "包含转帖"
    const val includeDetail = "默认不要。"
    const val limitLabel = "最多读取多少条"
    const val limitHelp = "留空则一直读，直到接口停止。"
    const val limitHint = "条数"
    const val notes =
        "需要登录。受保护的账号不采集。\n" +
            "\n" +
            "X 会限流，时间线会分页。\n" +
            "有的接口大约到 3200 条就停。\n" +
            "\n" +
            "视频直链会过期，或返回 403。\n" +
            "可以再生成一次。\n" +
            "原帖链接可以长期打开。"

    const val saved =
        "已加密保存登录状态。\n" +
            "输入框留空就会用它。\n" +
            "失效前不用再贴。"

    fun lines(block: String): List<String> = block.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** Rough text width. A full-width character counts as 1, Latin as 0.55. */
    fun widthUnits(line: String): Double {
        var units = 0.0
        for (ch in line) {
            units += if (ch.code > 0xFF) 1.0 else 0.55
        }
        return units
    }
}
