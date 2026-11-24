package com.holyvideo.app.xcollect

/**
 * Short labels stay on the form. Longer notes live in [help] and open on demand.
 */
object XCollectCopy {
    const val helpTitle = "说明"
    const val helpButton = "说明"
    const val cookieHint = "整段 cookie"
    const val tokenHint = "或只填 auth_token"
    const val ct0Hint = "或只填 ct0"
    const val remember = "记住登录状态"
    const val skipReplies = "跳过回复"
    const val includeRetweets = "包含转帖"
    const val limitHint = "条数，可留空"
    const val handleHint = "用户名或主页链接"
    const val saved = "已记住登录，留空即可。"
    const val signedIn = "已登录"

    fun cookieLabel(typed: String, savedLogin: Boolean): String {
        return if (typed.isEmpty() && savedLogin) signedIn else cookieHint
    }
    const val help =
        "贴上你自己的整段 cookie，读取一个公开账号的原视频，写成目录。不下载视频。应用不会读取浏览器，也不会把 cookie 写进目录。登录没失效之前，不用再贴。\n" +
            "\n" +
            "整段 cookie 可以是请求头、cookies.txt 或 JSON。也可以只填 auth_token 和 ct0。\n" +
            "\n" +
            "记住登录状态会加密存在这台手机。失效前不用再贴。包含转帖默认不要。\n" +
            "\n" +
            "条数留空则一直读，直到接口停止。\n" +
            "\n" +
            "需要登录。受保护的账号不采集。X 会限流，时间线会分页。有的接口大约到 3200 条就停。视频直链会过期，或返回 403，可以再生成一次。原帖链接可以长期打开。\n" +
            "\n" +
            "账号可以填用户名、@用户名，或主页链接，例如 https://x.com/用户名。x.com 和 twitter.com 都可以，后面的分享参数会被忽略。帖子链接，以及首页、搜索这类地址，不会拿来提取。用户 id 仍填在下一栏，必须是数字。"

    /** Rough text width. A full-width character counts as 1, Latin as 0.55. */
    fun widthUnits(line: String): Double {
        var units = 0.0
        for (ch in line) {
            units += if (ch.code > 0xFF) 1.0 else 0.55
        }
        return units
    }
}
