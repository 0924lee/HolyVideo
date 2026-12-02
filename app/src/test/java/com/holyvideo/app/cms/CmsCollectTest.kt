package com.holyvideo.app.cms

import java.net.URLDecoder
import java.net.URLEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmsCollectTest {
    private val api = "https://api.example/api.php"

    @Test
    fun wrapperQueryIsMergedIntoTheInnerAddress() {
        val client = MacCmsClient { _, _ -> "{}" }
        val wrapped = client.endpoint(
            "https://gate.example/in?url=https://api.example/provide/vod",
            linkedMapOf("ac" to "list", "pg" to "1"),
        )
        assertTrue(wrapped.startsWith("https://gate.example/in?url="))
        assertFalse(wrapped.contains("&ac="))
        assertFalse(wrapped.contains("&pg="))
        val inner = URLDecoder.decode(wrapped.substringAfter("url="), Charsets.UTF_8.name())
        assertEquals("https://api.example/provide/vod?ac=list&pg=1", inner)

        val encoded = "https://gate.example/in?target=" +
            URLEncoder.encode("https://api.example/provide/vod", Charsets.UTF_8.name())
        val again = client.endpoint(encoded, mapOf("ac" to "detail"))
        val decoded = URLDecoder.decode(again.substringAfter("target="), Charsets.UTF_8.name())
        assertEquals("https://api.example/provide/vod?ac=detail", decoded)
        assertFalse(again.contains("&ac="))
    }

    @Test
    fun aSingleNonAddressParameterStaysOnTheOutside() {
        val client = MacCmsClient { _, _ -> "{}" }
        val url = client.endpoint("https://api.example/api.php?from=1", mapOf("ac" to "list"))
        assertEquals("https://api.example/api.php?from=1&ac=list", url)
        val plain = client.endpoint("https://api.example/api.php", mapOf("ac" to "list"))
        assertEquals("https://api.example/api.php?ac=list", plain)
    }

    @Test
    fun businessFailureAndHtmlAreNotAnEmptyResult() {
        val denied = failure("""{"code":0,"msg":"请稍后再试"}""")
        assertTrue(denied is CmsError.Protocol)
        assertEquals("请稍后再试", denied.message)
        assertFalse(denied.message!!.contains("没有找到"))

        val signed = failure("""{"code":403,"message":"签名无效","list":[]}""")
        assertEquals("签名无效", signed.message)

        val page = MacCmsJson.page(
            """{"code":1,"msg":"数据列表","page":1,"pagecount":1,"total":0,"list":[]}""",
            api,
        )
        assertTrue(page.items.isEmpty())
        assertEquals("没有找到。", CmsListCopy.shown(searching = true, failure = ""))
        assertEquals("这个分类是空的。", CmsListCopy.placeholder(searching = false))
        assertEquals("请稍后再试", CmsListCopy.shown(searching = true, failure = "请稍后再试"))
        assertFalse(CmsListCopy.shown(searching = true, failure = "请稍后再试").contains("没有找到"))

        val html = failure(
            """<!doctype html><html><head><title>访问验证</title></head><body>拦截</body></html>""",
        )
        assertTrue(html is CmsError.Html)
        assertTrue(html.message!!.contains("访问验证"))
        assertFalse(html.message!!.contains("没有找到"))
        assertFalse(html.message!!.contains("<"))

        val missing = failure("""{"page":1}""")
        assertEquals("响应里没有 list。", missing.message)
        assertFalse(missing.message!!.contains("没有找到"))
    }

    @Test
    fun aFailedCategoryDoesNotBecomeAnEmptyList() {
        val error = runCatching { MacCmsJson.categories("""{"code":0,"msg":"接口已关闭"}""") }.exceptionOrNull()
        assertTrue(error is CmsError.Protocol)
        assertEquals("接口已关闭", error?.message)
        assertTrue(MacCmsJson.categories("""{"code":1,"msg":"ok"}""").isEmpty())
        assertEquals(listOf("电影"), MacCmsJson.categories("""{"class":[{"type_id":1,"type_name":"电影"}]}""").map { it.typeName })
    }

    @Test
    fun alternatePicturesStayBehindThePrimary() {
        val page = MacCmsJson.page(
            """
            {"code":1,"list":[{"vod_id":"9","vod_name":"示例","vod_pic":"/a.jpg","vod_pic_thumb":"/b.jpg"}]}
            """.trimIndent(),
            api,
        )
        val item = page.items.single()
        assertEquals("https://api.example/a.jpg", item.pic)
        assertEquals(listOf("https://api.example/a.jpg", "https://api.example/b.jpg"), item.pics)
    }

    private fun failure(body: String): Throwable {
        return runCatching { MacCmsJson.page(body, api) }.exceptionOrNull() ?: error("expected a failure")
    }
}
