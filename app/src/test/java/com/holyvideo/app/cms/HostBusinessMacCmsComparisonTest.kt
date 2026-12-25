package com.holyvideo.app.cms

import com.holyvideo.app.business.HostBusinessNative
import com.holyvideo.app.business.HostBusinessResult
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessMacCmsComparisonTest {
    @Test
    fun macCmsCategoriesPageAndDetailMatchLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val categoryInputs = listOf(
            """{"class":[{"type_id":1,"type_name":"电影"},{"type_id":"2","type_name":""},{"type_name":"无ID"},{"type_id":"3"},42,null]}""",
            """{"class":[]}""",
            """{"code":1,"msg":"ok","list":[]}""",
            """{"code":0,"msg":"接口已关闭"}""",
            """{"success":false,"message":"<b>失败 &amp; 原因</b> https://a.example/x"}""",
            """{"ok":false,"errcode":403}""",
            """{"code":"abc"}""",
            """{"code":true}""",
            """{"code":false}""",
            """{"class":[{"type_id":"1","type_name":"甲"}],"code":200}""",
            """<html><head><title> 网页 &amp; 标题 </title></head><body>no</body></html>""",
            """<!doctype html><html><body>plain</body></html>""",
            """<h1>only heading</h1>""",
            """<div>not page</div>""",
            "",
            "   ",
            "not json",
            "[1,2]",
            "null",
            "\uFEFF{\"class\":[]}",
            """{class:[{type_id:1,type_name:"电影"}]}""",
            """{"class":[],"code":0,"msg":"错误"}""",
        )
        for ((index, text) in categoryInputs.withIndex()) {
            assertEquals("categories #$index", outcome { MacCmsJson.categoriesLegacy(text) }, outcome { MacCmsJson.categories(text) })
        }
        val api = "https://api.example.com/vod/api.php/provide/vod"
        val pageInputs = listOf(
            """{"code":1,"page":1,"pagecount":3,"total":45,"list":[{"vod_id":1,"vod_name":"甲","vod_pic":"/a.jpg","vod_pic_thumb":"//cdn.example/b.jpg","vod_pic_screenshot":"https://a/1.jpg, https://a/2.jpg","vod_blurb":"  简介  ","vod_content":"<p>正文 &nbsp; 内容</p>","vod_score":"8.1","score":"9","vod_hits":100,"hits":"200","vod_tag":"tag","tag":"t2","vod_badges":["新","新","超长标记超过八个字"],"badge":"热","isNew":true,"original":"true","hot":1,"vod_play_from":"m3u8${'$'}${'$'}${'$'}mp4","vod_play_url":"第1集${'$'}https://cdn.example/1.m3u8#第2集${'$'}https://cdn.example/2.m3u8${'$'}${'$'}${'$'}正片${'$'}https://cdn.example/3.mp4"}]}""",
            """{"list":[{}],"page":0,"pagecount":0,"total":0}""",
            """{"list":[],"code":1}""",
            """{"list":[],"code":0,"msg":"没有数据"}""",
            """{"list":"no"}""",
            """{"list":[{"vod_id":"x"}],"code":0,"msg":"keep rows"}""",
            """{"list":null}""",
            """{"ok":false,"code":123}""",
            """{"ok":false,"msg":"   "}""",
            """<title>网页标题</title>""",
            "",
            "[1]",
            "{bad",
            """{list:[{vod_id:1,vod_name:"lenient"}]}""",
            """{"list":[{"vod_id":"1"},{"vod_id":"2"},{"vod_id":"3"},{"vod_id":"4"},{"vod_id":"5"},{"vod_id":"6"},{"vod_id":"7"},{"vod_id":"8"},{"vod_id":"9"},{"vod_id":"10"},{"vod_id":"11"},{"vod_id":"12"},{"vod_id":"13"},{"vod_id":"14"},{"vod_id":"15"},{"vod_id":"16"},{"vod_id":"17"},{"vod_id":"18"},{"vod_id":"19"},{"vod_id":"20"},{"vod_id":"21"}]}""",
        )
        for ((index, text) in pageInputs.withIndex()) {
            assertEquals("page #$index", outcome { MacCmsJson.pageLegacy(text, api) }, outcome { MacCmsJson.page(text, api) })
        }
        val detailInputs = listOf(
            """{"list":[{"vod_id":"1","vod_name":"甲","vod_play_from":"m3u8${'$'}${'$'}${'$'}mp4${'$'}${'$'}${'$'}empty","vod_play_url":"第1集${'$'}https://cdn.example/1.m3u8#第2集${'$'}http://cdn.example/2.m3u8${'$'}${'$'}${'$'}第1集${'$'}https://cdn.example/3.mp4#bad${'$'}ftp://x${'$'}${'$'}${'$'}"}]}""",
            """{"list":[{"vod_id":"1","vod_name":"甲","vod_play_from":"线路A${'$'}${'$'}${'$'}线路B","vod_play_url":"a${'$'}#b${'$'}http://x/1.mp4#c${'$'}https://x/2.m3u8?token=1"}]}""",
            """{"list":[{"vod_id":2,"vod_name":"乙","vod_play_from":"mp4","vod_play_url":"正片${'$'}https://cdn.example/a.mp4"}]}""",
            """{"list":[{"vod_id":"3","vod_name":"丙"}]}""",
            """{"list":[{"vod_id":"4","vod_name":"丁","vod_play_from":"m3u8","vod_play_url":"x${'$'}https://a/x?format=m3u8&x=1"}]}""",
            """{"list":[{"vod_id":"5","vod_name":"戊","vod_play_from":"m3u8","vod_play_url":"x${'$'}https://a/x?u=mp4"}]}""",
            """{"list":[]}""",
            """{"list":null}""",
            """{"list":[{"vod_id":"6","vod_name":"己","vod_play_from":"a#b","vod_play_url":"x#y"}]}""",
            """{"list":[{"vod_id":"7","vod_name":"庚","vod_play_from":"","vod_play_url":"${'$'}https://a/x.mp4"}]}""",
            """{"list":[{"vod_id":"8","vod_name":"辛","vod_play_from":"line${'$'}${'$'}${'$'}","vod_play_url":"${'$'}${'$'}${'$'}t${'$'}https://a/x.m3u8${'$'}${'$'}${'$'}"}]}""",
            """<h1>bad detail</h1>""",
            "",
            "{bad",
            """{list:[{vod_id:"9",vod_name:"lenient",vod_play_url:"a${'$'}https://a/x.mp4"}]}""",
        )
        for ((index, text) in detailInputs.withIndex()) {
            for (vodId in listOf("", "1", "2")) {
                assertEquals("detail #$index/$vodId", outcome { MacCmsJson.detailLegacy(text, api, vodId) }, outcome { MacCmsJson.detail(text, api, vodId) })
            }
        }
        val directPage = HostBusinessNative.call(
            "macCms.page",
            buildJsonObject {
                put("text", """{"list":[{"vod_id":"1","vod_name":"甲"}],"page":2,"pagecount":4,"total":9}""")
                put("api", api)
            },
        )
        assertTrue("native page: $directPage (${HostBusinessNative.lastError})", directPage is HostBusinessResult.Success)
        val directHtml = HostBusinessNative.call("macCms.categories", buildJsonObject { put("text", "<html><title>x</title></html>") })
        assertTrue(directHtml is HostBusinessResult.Failure && (directHtml as HostBusinessResult.Failure).kind == "cmsHtml")
    }

    @Test
    fun directoryCacheWritesAndReadsMatchLegacy() {
        val tagDirectories = listOf(
            CmsTagDirectory(),
            CmsTagDirectory(
                groups = listOf(
                    CmsTagGroup("", emptyList()),
                    CmsTagGroup("热门", listOf(CmsTagChip("标签1"), CmsTagChip("标签\"2", "1.2万"), CmsTagChip("中文\n标签", ""))),
                ),
                total = 0,
                groupCount = 2,
                missing = true,
            ),
            CmsTagDirectory(
                groups = listOf(CmsTagGroup("G", listOf(CmsTagChip("a", null), CmsTagChip("b", "10")))),
                total = null,
                groupCount = null,
                missing = false,
            ),
        )
        for ((index, directory) in tagDirectories.withIndex()) {
            val expected = CmsDirectoryCache.writeTagsLegacy(directory)
            val actual = CmsDirectoryCache.writeTags(directory)
            assertEquals("writeTags #$index", expected, actual)
            assertEquals("readTags #$index", CmsDirectoryCache.readTagsLegacy(expected), CmsDirectoryCache.readTags(actual))
        }
        val tagPayloads = listOf(
            """{"total":-1,"groupCount":-1,"missing":false,"groups":[]}""",
            """{"groups":[{"title":"G","tags":[{"name":"n"},{"name":"","heat":"x"},42,{"name":"h","heat":"  "}]},null,{"title":2,"tags":"no"}],"total":5,"groupCount":0,"missing":"true"}""",
            """{"groups":[{"title":"G","tags":[{"name":"n","heat":null}]}],"total":"12","groupCount":"3","missing":true}""",
            """{"total":-5,"groupCount":-2,"missing":1}""",
            """{}""",
            """[]""",
            """null""",
            """not json""",
            """{"groups":[{"title":"x","tags":[{"name":"n","heat":12}]}]}""",
        )
        for ((index, payload) in tagPayloads.withIndex()) {
            assertEquals("readTags payload #$index", outcome { CmsDirectoryCache.readTagsLegacy(payload) }, outcome { CmsDirectoryCache.readTags(payload) })
        }
        val authorDirectories = listOf(
            CmsAuthorDirectory(),
            CmsAuthorDirectory(
                people = listOf(
                    CmsAuthor("id1", "名字", fans = "1.2万", group = "组", username = "user", avatar = "https://a/x.jpg", works = "10", bio = "简介\n多行"),
                    CmsAuthor("id=empty", "空人"),
                ),
                total = 20,
                missing = true,
                pages = 3,
            ),
            CmsAuthorDirectory(people = listOf(CmsAuthor("", "onlyname")), total = null, missing = false, pages = 1),
        )
        for ((index, directory) in authorDirectories.withIndex()) {
            val expected = CmsDirectoryCache.writeAuthorsLegacy(directory)
            val actual = CmsDirectoryCache.writeAuthors(directory)
            assertEquals("writeAuthors #$index", expected, actual)
            assertEquals("readAuthors #$index", CmsDirectoryCache.readAuthorsLegacy(expected), CmsDirectoryCache.readAuthors(actual))
        }
        val authorPayloads = listOf(
            """{"total":-1,"missing":false,"pages":1,"people":[]}""",
            """{"people":[{"id":"1","name":"甲","fans":null,"group":"","username":"u","avatar":"a","works":"","bio":""},{"id":"","name":"乙"},{"id":"","name":""},42,{"id":"5","name":"","fans":"  "}],"total":3,"missing":"true","pages":0}""",
            """{"people":[{"id":"1","name":"甲","fans":12,"group":34,"works":56,"username":null}],"total":"7","missing":true,"pages":"4"}""",
            """{"total":5,"pages":-2}""",
            """{}""",
            """[]""",
            """not json""",
        )
        for ((index, payload) in authorPayloads.withIndex()) {
            assertEquals("readAuthors payload #$index", outcome { CmsDirectoryCache.readAuthorsLegacy(payload) }, outcome { CmsDirectoryCache.readAuthors(payload) })
        }
    }

    private fun outcome(block: () -> Any?): String {
        return try {
            "OK:" + block()
        } catch (error: Throwable) {
            "ERR:" + error.javaClass.name + ":" + error.message
        }
    }
}
