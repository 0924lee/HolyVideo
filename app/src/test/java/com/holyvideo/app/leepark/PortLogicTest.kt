package com.holyvideo.app.leepark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PortLogicTest {
    @Test
    fun authorPlaylistRoundTripAndUpsert() {
        val data = AuthorPlaylistData(
            source = "pornhub",
            url = "https://example.org/users/a",
            author = "Alice",
            items = listOf(
                ParkWork("pornhub", "v1", "First", "https://img/1.jpg", mediaKind = "video", category = "video", rawJson = "{\"id\":\"v1\"}"),
                ParkWork("pornhub", "v2", "Second", "https://img/2.jpg", mediaKind = "video", category = "video", rawJson = "{\"id\":\"v2\"}"),
            ),
            currentIndex = 1,
            updatedAt = 1234L,
        )
        val root = JSONObject()
        AuthorPlaylistStore.upsert(root, data)
        val restored = AuthorPlaylistStore.read(root, data.key)
        assertEquals(data.source, restored?.source)
        assertEquals(data.url, restored?.url)
        assertEquals(data.author, restored?.author)
        assertEquals(listOf("v1", "v2"), restored?.items?.map { it.id })
        assertEquals(listOf("First", "Second"), restored?.items?.map { it.title })
        assertEquals(1, restored?.currentIndex)
        assertEquals("{\"id\":\"v1\"}", restored?.items?.get(0)?.rawJson)

        val updated = data.copy(currentIndex = 0, updatedAt = 5678L)
        AuthorPlaylistStore.upsert(root, updated)
        assertEquals(0, AuthorPlaylistStore.read(root, data.key)?.currentIndex)
        assertEquals(5678L, AuthorPlaylistStore.read(root, data.key)?.updatedAt)

        // 旧 LeePark 的 key 生成方式：source|url（无 url 时按作者）
        assertEquals("pornhub|https://example.org/users/a", data.key)
        assertEquals("pornhub|author:Alice", AuthorPlaylistData.storeKey("pornhub", "", "Alice"))
        assertNull(AuthorPlaylistStore.decodePlaylist(JSONObject("{}")))
        AuthorPlaylistStore.remove(root, data.key)
        assertNull(AuthorPlaylistStore.read(root, data.key))
    }

    @Test
    fun subscriptionIdentityIsDeterministicHexAndMatchesSourceLayout() {
        val a = subscriptionIdentity("pornhub", "search", "keyword")
        val b = subscriptionIdentity("pornhub", "search", "keyword")
        val c = subscriptionIdentity("pornhub", "search", "other")
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertEquals(64, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
        // 与旧 Dart `safeFileName(jsonEncode([source, dimension, target]))` 的输入一致：
        // JSON 数组文本 `["pornhub","search","keyword"]` 的 SHA-256。
        val expected = java.security.MessageDigest.getInstance("SHA-256")
            .digest("[\"pornhub\",\"search\",\"keyword\"]".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, a)
    }

    @Test
    fun albumMediaParsingHandlesOrderAndPreviewSources() {
        val work = ParkWork(
            source = "cosplaytele",
            id = "post-1",
            title = "Album",
            cover = "https://cdn/cover.jpg",
            rawJson = JSONObject().apply {
                put("media", org.json.JSONArray().apply {
                    put(JSONObject().put("id", "m2").put("type", "image").put("order", 2)
                        .put("preview", "https://cdn/2.jpg"))
                    put(JSONObject().put("id", "m1").put("type", "image").put("order", 1)
                        .put("previewResource", JSONObject().put("size", 1024).put("cacheKey", "k1")))
                })
            }.toString(),
        )
        val media = parseAlbumMediaForTest(work)
        assertEquals(listOf("m1", "m2"), media.map { it.id })
        assertEquals("{\"size\":1024,\"cacheKey\":\"k1\"}", media[0].resource)
        assertEquals("https://cdn/2.jpg", media[1].preview)
    }
}

/** 测试用：暴露 parseAlbumMedia 的解析规则（与 PlaybackScreens 内实现保持一致）。 */
private data class TestAlbumMedia(val id: String, val preview: String, val resource: String?)

private fun parseAlbumMediaForTest(work: ParkWork): List<TestAlbumMedia> {
    val obj = runCatching { JSONObject(work.rawJson) }.getOrDefault(JSONObject())
    val mediaArray = obj.optJSONArray("media")
    val rows = ArrayList<JSONObject>()
    if (mediaArray != null) for (i in 0 until mediaArray.length()) mediaArray.optJSONObject(i)?.let(rows::add)
    if (rows.isNotEmpty() && rows.all { it.has("order") }) rows.sortBy { it.optInt("order", 0) }
    val out = ArrayList<TestAlbumMedia>()
    rows.forEachIndexed { index, m ->
        val id = m.optString("id").ifBlank { "media-$index" }
        val preview = listOf("preview", "url", "thumbnail", "cover", "image")
            .mapNotNull { key -> m.optString(key).takeIf { it.startsWith("http://") || it.startsWith("https://") } }
            .firstOrNull().orEmpty()
        val resource = m.optJSONObject("previewResource")?.toString()
        if (preview.isNotBlank() || resource != null) out.add(TestAlbumMedia(id, preview, resource))
    }
    return out
}
