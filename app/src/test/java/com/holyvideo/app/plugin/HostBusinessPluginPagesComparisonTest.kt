package com.holyvideo.app.plugin

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import com.holyvideo.app.cms.CmsCounts
import com.holyvideo.app.cms.CmsDetail
import com.holyvideo.app.cms.CmsEpisode
import com.holyvideo.app.cms.CmsItem
import com.holyvideo.app.cms.CmsLine
import com.holyvideo.app.cms.CmsPage
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessPluginPagesComparisonTest {
    @Test
    fun pageWorksAndDetailMatchLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val listingInputs = listOf(
            """
            {"items":[
              {"id":"1","title":"甲","poster":"/a.jpg","description":"简介","episode":"更新至3集","type":"剧","year":2026,"area":"大陆","score":"8.5","hits":"1.2万","tags":["t1","t2"],"badge":"新","isNew":true,"series_id":"s1","season":2},
              {"id":"2","name":"乙","pics":["https://a/1.jpg","//cdn/2.jpg"],"remarks":"","total_episodes":12,"is_finished":false,"duration":"45分钟"},
              {"id":"","title":"no id","poster":"x"},
              {"title":"no id but works","id":"3","vod_name":"丙"},
              {"id":"4","name":"","title":""}
            ],"page":2,"pagecount":5,"total":100,"pagination":{"page":9,"pages":9,"total":9}}
            """.trimIndent(),
            """{"videos":{"items":[{"id":"v1","name":"题","media":{"poster":"p1","images":[{"url":"p2"},{"src":"p3"}]},"images":{"thumb":"p4"}}],"pagination":{"page":3,"pages":7,"total":8}}}""",
            """{"data":{"videos":{"list":[{"id":"d1","name":"D"}],"pagination":{"current":4,"pageCount":6,"total":7}}}}""",
            """{"data":{"items":[{"id":"i1","name":"I"}],"page":"5","pageCount":"0","total":"-2"}}""",
            """{"items":[{"id":"m1","name":"M","kind":"POST","badge":"b","badges":[{"name":"n1"},{"label":"n2"},42,["x"]],"marks":["m1"],"original":true,"is_hot":true,"hot":123,"metrics":{"play":"50"},"plays":"10"}]}""",
            """{"items":[{"id":"a1","name":"A","kind":"other","playUrl":"https://x/a.mp4","works":"12"},{"id":"a2","name":"B","works":"12 部"}],"page":0}""",
            """{"items":"no","data":{"items":[{"id":"z","name":"Z"}]}}""",
            """{"items":[]}""",
            "{}",
            "",
            "not json",
            "{items:[{id:1,name:lenient}]}",
            """{"items":[${(1..25).joinToString(",") { """{"id":"$it","name":"n$it"}""" }}]}""",
        )
        for ((index, text) in listingInputs.withIndex()) {
            for (fallback in listOf(0, 1, 5)) {
                for (albums in listOf(false, true)) {
                    assertEquals("page #$index fb=$fallback albums=$albums", outcome { PluginPages.pageLegacy(text, fallback, albums) }, outcome { PluginPages.page(text, fallback, albums) })
                }
                assertEquals("works #$index fb=$fallback", outcome { PluginPages.worksLegacy(text, fallback) }, outcome { PluginPages.works(text, fallback) })
            }
        }
        val detailInputs = listOf(
            """
            {"id":"42","title":"示例","poster":"/p.jpg","blurb":"单独简介","content":"<p>另一段 &amp; 正文</p><img src='/i.jpg'>","tags":["甲","乙"],"related":[{"id":"r1","name":"相关"}],"recommends":[{"id":"r2","name":"推荐"}],"counts":{"like":3,"collect":4,"comment":5},"is_finished":true,"total_episodes":0,"series_id":"sid","season":3,"seasons":[{"id":"s1","name":"第一季"},{"id":"","name":"无ID"},{"id":"s2","name":"图文","kind":"post"},{"id":"s3","name":""}],"lines":[{"name":"线路A","episodes":[{"name":"第1集","url":"https://a/1.mp4","ep":"1"},{"title":"第2集","video_url":"https://a/2.mp4","ep_num":"2"}]},{"name":"","episodes":[]}],"vod_play_from":"m3u8","vod_play_url":"x${'$'}https://a/x.m3u8"}
            """.trimIndent(),
            """{"data":{"id":"1","title":"带数据","content":"<script>bad()</script><p>正文</p>","blurb":"带数据","episodes":[{"title":"E1","url":"/e1.mp4","id":"7"},"E2",{"name":"E3"}],"counts":{"like_count":"1,234","favorite_count":"2.5万","comments":"1.2亿"},"finished":false,"totalEpisodes":10}}""",
            """{"data":{"id":"2","title":"data detail"},"id":"outer","title":"outer","like_count":1,"comment_count":2,"collect_count":3,"finished":"0"}""",
            """{"id":"5","title":"图文","kind":"post","content":"","related":"no","seasons":[{"id":"s","name":"季","kind":"post"},{"id":"s2","name":"普通季"}]}""",
            """{"id":"6","title":"白","lines":[]}""",
            """{"id":"7","title":"行","lines":[{"label":"L","items":["https://a/1.mp4","",{"url":"https://a/2.mp4"}]},{"name":"empty","episodes":[]}],"tags":[{"name":"对象标签"},{"label":"标签2"},42,["数组"]]}""",
            """{"id":"8","title":"集","episodes":[null,"",{"name":"","url":"u1"},{"title":"x"}],"content":"<img data-lazy-src='https://img/a.jpg'><img src=\"https://img/b.jpg\" data-original=\"/c.jpg\">"}""",
            """{}""",
            """[]""",
            """{"data":[]}""",
            "",
            "   ",
            "not json",
            "{id:1,title:lenient}",
        )
        for ((index, text) in detailInputs.withIndex()) {
            for (vodId in listOf("", "42", "missing")) {
                assertEquals("detail #$index/$vodId", outcome { PluginPages.detailLegacy(text, vodId) }, outcome { PluginPages.detail(text, vodId) })
            }
        }
        val direct = HostBusinessNative.call(
            "pluginPages.page",
            buildJsonObject {
                put("text", """{"items":[{"id":"1","name":"甲"}]}""")
                put("fallbackPage", 1)
                put("albums", false)
            },
        )
        assertTrue("native page: $direct (${HostBusinessNative.lastError})", direct is HostBusinessResult.Success)
    }

    @Test
    fun commentsSegmentsPlaybackBodyProseAndSimpleListsMatchLegacy() {
        val commentInputs = listOf(
            """{"items":[{"text":"好","id":1,"nickname":"甲","like_count":"1.2万","is_pinned":true},{"content":"内容","comment_id":"c2","user":"乙","user_avatar":"a.jpg","created_at":"2026-01-01","like":"1,234"},{"body":"正文","author":"丙","date":"昨天","digg_count":"2.5万","pinned":1},{"id":"hide"},{"id":"emoji","text":"😀中文"},42,null,"str"]}""",
            """{"data":{"ep":3,"page":2,"pages":4,"total":9,"comments":[{"text":"x"}],"pagination":{"page":5,"pageCount":6,"total":8}}}""",
            """{"items":[],"page":-1,"pages":0,"total":-5,"pagination":{"page":2,"pages":3,"total":4}}""",
            """{"items":[],"total":-2,"pagination":{"total":7}}""",
            """{}""",
            "",
            "not json",
            "{data:{ep:2,items:[{text:lenient}]}}",
        )
        for ((index, text) in commentInputs.withIndex()) {
            for (ep in listOf(0, 2)) {
                assertEquals("comments #$index/$ep", outcome { PluginPages.commentsLegacy(text, ep) }, outcome { PluginPages.comments(text, ep) })
            }
        }
        val playbackInputs = listOf(
            """{"streams":{"main":"https://a/main.m3u8","hevc":"https://a/hevc.m3u8"},"video_url":"https://a/v.mp4","url":"https://a/u.mp4"}""",
            """{"data":{"streams":{"hevc":"https://a/hevc"},"video_url":"https://a/v"}}""",
            """{"video_url_hevc":"https://a/vh"}""",
            """{"url":"https://a/url"}""",
            """{}""",
            "",
            "not json",
        )
        for ((index, text) in playbackInputs.withIndex()) {
            assertEquals("playback #$index", outcome { PluginPages.playbackUrlLegacy(text) }, outcome { PluginPages.playbackUrl(text) })
        }
        val segmentInputs = listOf(
            """{"videos":["https://a/1.mp4","",{"index":2,"url":"https://a/2.mp4"},{"index":1,"video_url":"https://a/1b.mp4"},{"index":3,"name":"无URL"},null,["x"]]}""",
            """{"data":{"video_list":[{"url":"https://a/1"},{"url":"https://a/0","index":"0"},{"url":"https://a/3","index":"3"},{"url":"https://a/2","index":"2"}]}}""",
            """{"segments":"no"}""",
            """{"segments":[]}""",
            "",
            "not json",
        )
        for ((index, text) in segmentInputs.withIndex()) {
            assertEquals("segments #$index", outcome { PluginPages.segmentsLegacy(text) }, outcome { PluginPages.segments(text) })
        }
        val detailBase = PluginPages.detailLegacy("""{"id":"42","title":"示例","content":"<p>正文</p>","lines":[{"name":"A","episodes":[{"title":"第1集","url":"https://a/1.mp4","token":"1"}]}]}""", "42")
        val origins = listOf(
            "https://cdn.example",
            "https://cdn.example/",
            "https://cdn.example/app/page",
            "https://cdn.example:8443/a/",
            "http://cdn.example",
            "https://127.0.0.1",
            "https://user:pw@cdn.example",
            "",
            "not a url",
            "https://example.com/attach",
        )
        val attachCases = listOf(
            Triple("", """{"videos":[{"index":1,"url":"https://a/1.m3u8"},{"index":2,"url":"http://a/2.m3u8"},{"index":3,"url":"http://127.0.0.1/x"}]}""", "https://a/1.m3u8"),
            Triple("", """{"streams":{"main":"https://a/main.m3u8"},"videos":[{"url":"http://127.0.0.1/x"}]}""", ""),
            Triple("""{"video_url":"/clip.m3u8"}""", """{"videos":[]}""", ""),
            Triple("""{"video_url":"https://127.0.0.1/clip.m3u8"}""", "", ""),
            Triple("""{"data":{"streams":{"main":"clip.mp4"}}}""", "not json payload but blank videos?", ""),
            Triple("", "not json", ""),
            Triple("", "{\"videos\":[]}", ""),
            Triple("", """{"videos":["https://cdn.example/1.mp4"]}""", "https://cdn.example/1.mp4"),
        )
        val relativeCases = listOf(
            "x.jpg", "./x.jpg", "../x.jpg", "/abs/x.jpg", "sub/x.jpg", "sub/../x.jpg",
            "?v=1", "#frag", "http://cdn.example/x.jpg", "//cdn.example/x.jpg", "https://cdn.example/x.jpg",
            "https://127.0.0.1/x.jpg", "ftp://cdn.example/x.jpg", "javascript:alert(1)", "bad space.jpg", "https://[::1]/x.jpg",
        )
        for (origin in origins) {
            for (url in relativeCases) {
                val detail = detailBase.copy(bodyImages = listOf(url, "https://cdn.example/ok.jpg"))
                val actual = outcome { PluginPages.attachPlaybackLegacy(detail, "", """{"video_url":${jsonString(url)}}""", origin) }
                val expected = outcome { PluginPages.attachPlayback(detail, "", """{"video_url":${jsonString(url)}}""", origin) }
                assertEquals("attach relative origin=$origin url=$url", expected, actual)
                val coveredExpected = outcome { PluginPages.withCoversDetailLegacy(detail.copy(item = detail.item.copy(pic = url, pics = listOf(url))), origin) }
                val coveredActual = outcome { PluginPages.withCovers(detail.copy(item = detail.item.copy(pic = url, pics = listOf(url))), origin) }
                assertEquals("withCovers relative origin=$origin url=$url", coveredExpected, coveredActual)
            }
        }
        for ((index, triple) in attachCases.withIndex()) {
            val (post, playback, origin) = triple
            for (originValue in listOf("https://cdn.example", "")) {
                assertEquals(
                    "attach #$index/$originValue",
                    outcome { PluginPages.attachPlaybackLegacy(detailBase, post, playback, originValue) },
                    outcome { PluginPages.attachPlayback(detailBase, post, playback, originValue) },
                )
            }
        }
        val htmlInputs = listOf(
            "",
            "   ",
            "<p>简介 &amp; 正文</p><blockquote>引用</blockquote><pre>pre</pre><br><br/>text</div>line</li><li>item</li>",
            "<script type=\"x\">bad()</script><style>.x{}</style><!-- comment --><P>Hello&nbsp;World &lt;x&gt; &quot;q&quot; &#39;s&#39; &apos;a&apos;</P>",
            "<img src=\"/a.jpg\" data-src=\"https://cdn/b.jpg\"><img src='javascript:x' data-original='/c.jpg?a=1&amp;b=2'><img data-lazy-src=https://cdn/d.jpg><img src=/e.jpg><img src=\"\"><img src=\"&#x41;&#65;&#0;&#x110000;\">",
            "<div>a<br>b</div><p>c</p><li>d</li> <p>e</p>\n\n\n\n<p>f</p>   \n   <p>g</p>",
            "plain text with   spaces\tand\u00A0nbsp",
            "<img src=\"x\" DATA-SRC=\"y\"><img data-src=\"first\" src=\"second\">",
        )
        for ((index, html) in htmlInputs.withIndex()) {
            assertEquals("body #$index", outcome { PluginPages.bodyLegacy(html) }, outcome { PluginPages.body(html) })
        }
        val proseCases = listOf(
            Triple("", "", ""),
            Triple("  ", "body", "body"),
            Triple("intro", "  ", "intro"),
            Triple("简介 & 正文", "简介 & 正文", "简介 & 正文"),
            Triple("简介", "前文 简介 后文", "前文 简介 后文"),
            Triple("前文 简介 后文", "简介", "前文 简介 后文"),
            Triple("单独简介", "另一段", "单独简介\n\n另一段"),
            Triple("a  b", "a b", "a b"),
        )
        for ((index, triple) in proseCases.withIndex()) {
            val (blurb, body, _) = triple
            assertEquals("prose #$index", PluginPages.proseLegacy(blurb, body), PluginPages.prose(blurb, body))
        }
        val runtimeInputs = listOf(
            """{"items":[{"id":"1","name":"甲"},{"type_id":"2","type_name":"乙"},{"cate":"3","label":"丙"},{"id":"4"},{"id":"","name":"x"}],"categories":[{"id":"c"}],"list":[{"id":"l"}]}""",
            """{"categories":[{"id":"c1","name":"C"}]}""",
            """{"list":[{"id":"l1","label":"L"}]}""",
            """{"items":"no"}""",
            "{}",
            "not json",
        )
        for ((index, text) in runtimeInputs.withIndex()) {
            assertEquals("runtimeCategories #$index", outcome { PluginPages.runtimeCategoriesLegacy(text) }, outcome { PluginPages.runtimeCategories(text) })
        }
        val tagsInputs = listOf(
            """{"items":[" a ","",{"name":"n"},{"label":"l"},42,null,["x"]]}""",
            """{"tags":["t1",{"name":"t2"}]}""",
            """{}""",
            "not json",
        )
        for ((index, text) in tagsInputs.withIndex()) {
            assertEquals("tags #$index", outcome { PluginPages.tagsLegacy(text) }, outcome { PluginPages.tags(text) })
        }
        val hotInputs = listOf(
            """{"items":[{"title":"a","video_id":"1","plays":"10"},{"name":"b","vod_id":2,"heat":"热"},{"keyword":"c","id":"3","hot":"5"},{"title":""},42,null],"list":[{"title":"ignored"}]}""",
            """{"rankList":[{"name":"r"}]}""",
            """{"items":[]}""",
            """{}""",
            "not json",
        )
        for ((index, text) in hotInputs.withIndex()) {
            assertEquals("searchHot #$index", outcome { PluginPages.searchHotLegacy(text) }, outcome { PluginPages.searchHot(text) })
        }
        val relatedInputs = listOf(
            """{"items":[{"id":"1","name":"甲"},{"id":"2","title":"乙"},null],"related":[{"id":"3"}]}""",
            """{"related":[{"id":"r","name":"相关"}]}""",
            """{}""",
            "not json",
        )
        for ((index, text) in relatedInputs.withIndex()) {
            assertEquals("related #$index", outcome { PluginPages.relatedLegacy(text) }, outcome { PluginPages.related(text) })
        }
        val mirrorInputs = listOf(
            """{"items":[{"name":"A","url":"https://a"},{"baseUrl":"https://b"},{"name":"","url":"https://c"},{"url":""},42]}""",
            """{"mirrors":[{"name":"M","url":"https://m"}]}""",
            """{}""",
            "not json",
        )
        for ((index, text) in mirrorInputs.withIndex()) {
            assertEquals("mirrors #$index", outcome { PluginPages.mirrorsLegacy(text) }, outcome { PluginPages.mirrors(text) })
        }
    }

    @Test
    fun authorAndTagDirectoriesAndWithCoversMatchLegacy() {
        val authorInputs = listOf(
            """
            {"authors":[
              {"id":"u1","name":"甲","username":"user1","avatar":"a.jpg","fans":"1.2万","group":"G","works":"12","sign":"简介"},
              {"name":"乙","fans":"12345","counts":{"followers":"9999"},"works_count":"0"},
              {"name":"丙","fans":"0","avatar":{"url":"/p.jpg"},"pic":"cover.jpg"},
              {"name":"丁","playUrl":"https://x/a.mp4","cover":"poster.jpg"},
              {"name":"戊","pic":"poster.jpg"},
              {"username":"只有用户名","avatar":"//cdn/x.jpg"},
              {"name":""},{"id":"x","avatar":"icon.png"},
              {"name":"己","fans":"2.5亿","video_count":"10001","group":"","authorId":"id6"}
            ],"total":9,"pagination":{"pages":3,"total":12}}
            """.trimIndent(),
            """{"data":{"authors":[{"name":"D","avatar":"x.jpg"}],"pagecount":4,"total":8}}""",
            """{"items":[{"name":"I","avatar":"https://a/x.jpg"}]}""",
            """{"list":[{"name":"L","fans":12}]}""",
            """{"authors":[{"name":"无图","fans":null}],"pagination":{"pages":0,"total":0}}""",
            """{"authors":[{"name":"边界","fans":"1.25万","avatar":"x.png","group":"G","video_id":"1"}],"pagination":{"last_page":2,"count":1}}""",
            """{"authors":[]}""",
            """{}""",
            "not json",
            "{authors:[{name:lenient}]}",
        )
        for ((index, text) in authorInputs.withIndex()) {
            assertEquals("authorDirectory #$index", outcome { PluginPages.authorDirectoryLegacy(text) }, outcome { PluginPages.authorDirectory(text) })
        }
        val tagInputs = listOf(
            """{"groups":[{"name":"热门","tags":["a",{"name":"b","heat":"1.2万"},{"label":"c","group":"x"}]},{"title":"空","tags":[]},{"title":"组2","items":[{"tag":"d"}]},null],"total":10,"groupCount":5}""",
            """{"categories":[{"name":"C","tags":[{"slug":"s","count":"10001"}]}],"count":2}""",
            """{"items":["a","b",{"name":"c","heat":"12345"},{"label":"d","hot":"0"}]}""",
            """{"items":[{"name":"a","group":"G1"},{"name":"b","group":"G1"},{"name":"c","group":"G2"}]}""",
            """{"items":[{"name":"a","group":"G"},{"name":"b"}]}""",
            """{"items":[],"total":3}""",
            """{"tags":[]}""",
            """{"data":{"tags":["x"]}}""",
            """{}""",
            "not json",
        )
        for ((index, text) in tagInputs.withIndex()) {
            assertEquals("tagDirectory #$index", outcome { PluginPages.tagDirectoryLegacy(text) }, outcome { PluginPages.tagDirectory(text) })
        }
        val detail = PluginPages.detailLegacy(
            """{"id":"42","title":"示例","poster":"/p.jpg","related":[{"id":"r","name":"相关","poster":"/r.jpg"}],"seasons":[{"id":"s","name":"季","poster":"/s.jpg"}],"content":"<p>正文</p><img src=\"/i.jpg\"><img src=\"https://cdn.example/j.jpg\">","lines":[{"name":"A","episodes":[{"title":"第1集","url":"https://a/1.mp4","token":"1"}]}]}""",
            "42",
        )
        val page = PluginPages.pageLegacy(
            """{"items":[{"id":"1","name":"甲","poster":"/a.jpg","pics":["/b.jpg","https://cdn.example/c.jpg"]},{"id":"2","name":"乙","poster":"http://cdn.example/d.jpg"}],"page":1,"pageCount":2,"total":3}""",
            1,
        )
        for (origin in listOf("https://cdn.example", "https://cdn.example/app/", "https://127.0.0.1", "", "http://cdn.example", "https://cdn.example:8443", "not a url")) {
            assertEquals("withCovers page $origin", outcome { PluginPages.withCoversPageLegacy(page, origin) }, outcome { PluginPages.withCovers(page, origin) })
            assertEquals("withCovers detail $origin", outcome { PluginPages.withCoversDetailLegacy(detail, origin) }, outcome { PluginPages.withCovers(detail, origin) })
            val items = page.items + detail.related + detail.seasons + detail.item
            for (item in listOf(detail.item, items.first(), CmsItem(vodId = "x", name = "y", pic = "/u.jpg", blurb = "", typeName = "", year = "", area = "", remarks = "", pics = listOf("/v.jpg", "//cdn.example/w.jpg", "http://127.0.0.1/x.jpg")))) {
                assertEquals("withCovers items $origin", outcome { PluginPages.withCoversItemsLegacy(listOf(item), origin) }, outcome { PluginPages.withCovers(listOf(item), origin) })
            }
        }
        val direct = HostBusinessNative.call(
            "pluginPages.body",
            buildJsonObject { put("html", "<p>hello</p>") },
        )
        assertTrue("native body: $direct (${HostBusinessNative.lastError})", direct is HostBusinessResult.Success)
    }

    private fun jsonString(value: String): String = JsonPrimitive(value).toString()

    private fun outcome(block: () -> Any?): String {
        return try {
            "OK:" + block()
        } catch (error: Throwable) {
            "ERR:" + error.javaClass.name + ":" + error.message
        }
    }
}
