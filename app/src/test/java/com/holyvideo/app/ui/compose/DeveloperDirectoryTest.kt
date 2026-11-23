package com.holyvideo.app.ui.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DeveloperDirectoryTest {
    @Test
    fun shippedDeveloperIsOnlyTheRepositoryOwner() {
        val people = Developers.shipped()
        assertEquals(listOf("0924lee"), people.map { it.login })
        assertEquals("https://github.com/0924lee", people.single().profileUrl)
        assertEquals("仓库作者", people.single().role)
        assertTrue(isPublicAvatar(people.single().avatarUrl!!))
        assertFalse(people.single().toString().contains("@"))
    }

    @Test
    fun publicDocumentKeepsTheProfileAndDropsAnAddress() {
        val json = """
            {"login":"0924lee","name":null,"html_url":"https://github.com/0924lee",
            "avatar_url":"https://avatars.githubusercontent.com/u/348079598?v=4",
            "email":"hidden@example.com","bio":"secret note"}
        """.trimIndent()
        val parsed = parsePublicDeveloper(json)
        assertEquals("0924lee", parsed!!.login)
        assertEquals("0924lee", parsed.name)
        assertEquals("https://avatars.githubusercontent.com/u/348079598", parsed.avatarUrl)
        assertFalse(parsed.toString().contains("hidden@example.com"))
        assertFalse(parsed.toString().contains("secret note"))
    }

    @Test
    fun otherLoginsAndUnsafeUrlsAreRejected() {
        assertNull(Developers.accept(parsePublicDeveloper("""{"login":"octocat","html_url":"https://github.com/octocat"}""")))
        assertNull(parsePublicDeveloper("""{"login":"0924lee","html_url":"https://github.com/0924lee?token=SECRET"}"""))
        assertNull(parsePublicDeveloper("""{"login":"0924lee","html_url":"http://github.com/0924lee"}"""))
        assertNull(parsePublicDeveloper("not json"))
        assertNull(Developers.accept(Developers.bundled.copy(profileUrl = "https://evil.example/0924lee")))
        assertFalse(isPublicAvatar("https://avatars.githubusercontent.com/u/1?token=SECRET"))
    }

    @Test
    fun cacheRoundTripOmitsAnythingExceptThePublicCard() {
        val dir = File("build/tmp-developers-${System.nanoTime()}").apply { mkdirs() }
        DeveloperDirectory.write(dir, Developers.bundled.copy(name = "0924lee"))
        val text = File(dir, "developer-0924lee.json").readText()
        assertFalse(text.contains("email"))
        assertFalse(text.contains("@"))
        val read = DeveloperDirectory.read(dir)
        assertEquals(Developers.bundled.login, read!!.login)
        assertEquals(Developers.bundled.profileUrl, read.profileUrl)
    }
}
