package com.holyvideo.app.plugin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginHostHtmlQueryTest {
    private fun host(): PluginHost = PluginHost(
        PluginFacts("com.example.html", "1.0.0", listOf("https://example.com"), emptyList(), emptyList()),
        MemoryPluginStorage(),
        PluginWire { error("htmlQuery 不需要网络") },
    )

    @Test
    fun moreThanTwoHundredMatchesAreReturnedAndCappedAtFiveThousand() {
        assertEquals(5000, PluginHost.RESULT_LIMIT)
        assertEquals(2 * 1024 * 1024, PluginHost.HTML_LIMIT)
        val host = host()
        val many = buildString {
            append("<ul>")
            repeat(300) { index -> append("<li data-i=\"$index\">条目 $index</li>") }
            append("</ul>")
        }
        val parsed = Json.parseToJsonElement(
            host.dispatch("htmlQuery", """{"html":${quote(many)},"selector":"li"}"""),
        ).jsonObject
        val items = parsed["items"]!!.jsonArray
        assertEquals(300, items.size)
        val first = items.first().jsonObject
        assertEquals("条目 0", first["text"]!!.jsonPrimitive.content)
        assertEquals("0", first["attrs"]!!.jsonObject["data-i"]!!.jsonPrimitive.content)
        assertTrue(first.containsKey("html"))

        val capped = buildString {
            append("<div>")
            repeat(5001) { append("<i>x</i>") }
            append("</div>")
        }
        val manyItems = Json.parseToJsonElement(
            host.dispatch("htmlQuery", """{"html":${quote(capped)},"selector":"i"}"""),
        ).jsonObject["items"]!!.jsonArray
        assertEquals(5000, manyItems.size)
    }

    @Test
    fun emptyMatchesAndEscapedValuesKeepTheJsonShape() {
        val host = host()
        val none = Json.parseToJsonElement(
            host.dispatch("htmlQuery", """{"html":"<p>无</p>","selector":"li"}"""),
        ).jsonObject
        assertTrue(none["items"]!!.jsonArray.isEmpty())

        val html = "<a href=\"/v/1?a=1&amp;b=2\" title='say \"hi\"'>第一行\n第二行</a>"
        val parsed = Json.parseToJsonElement(
            host.dispatch("htmlQuery", """{"html":${quote(html)},"selector":"a"}"""),
        ).jsonObject
        val item = parsed["items"]!!.jsonArray.single().jsonObject
        assertEquals("第一行 第二行", item["text"]!!.jsonPrimitive.content)
        assertEquals("/v/1?a=1&b=2", item["attrs"]!!.jsonObject["href"]!!.jsonPrimitive.content)
        assertEquals("say \"hi\"", item["attrs"]!!.jsonObject["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun quickJsRuntimeKeepsLargeHtmlQueryResults() {
        org.junit.Assume.assumeTrue("native QuickJS missing", QuickJsNative.ensureLoaded())
        val runtime = QuickJsRuntime(host())
        try {
            runtime.install(
                """
                module.exports = {
                  count: function() {
                    var html = '<ul>';
                    for (var i = 0; i < 300; i++) html += '<li data-i="' + i + '">x</li>';
                    html += '</ul>';
                    var items = host.htmlQuery(html, 'li');
                    return { n: items.length, first: items[0].attrs['data-i'] };
                  }
                };
                """.trimIndent(),
                6_000,
            )
            val call = runtime.call("count", "{}", 12_000)
            val body = (call as PluginCall.Value).json
            assertTrue(body, body.contains("300"))
            assertTrue(body, body.contains("first"))
        } finally {
            runtime.close()
        }
    }

    private fun quote(text: String): String = kotlinx.serialization.json.JsonPrimitive(text).toString()
}
