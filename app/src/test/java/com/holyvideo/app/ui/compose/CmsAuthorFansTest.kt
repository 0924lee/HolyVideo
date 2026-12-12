package com.holyvideo.app.ui.compose

import com.holyvideo.app.cms.CmsAuthor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CmsAuthorFansTest {
    @Test
    fun parsesPlainAndWanCounts() {
        assertEquals(2029.0, CmsAuthorFans.parse("2029")!!, 0.0)
        assertEquals(13000.0, CmsAuthorFans.parse("1.3万")!!, 0.0)
        assertEquals(13000.0, CmsAuthorFans.parse("1.3 万")!!, 0.0)
        assertEquals(1234.0, CmsAuthorFans.parse("1,234")!!, 0.0)
        assertEquals(200_000_000.0, CmsAuthorFans.parse("2亿")!!, 0.0)
        assertEquals(46.0, CmsAuthorFans.parse("46 粉丝")!!, 0.0)
        assertNull(CmsAuthorFans.parse(null))
        assertNull(CmsAuthorFans.parse(""))
        assertNull(CmsAuthorFans.parse("未知"))
    }

    @Test
    fun sortsByFansAndKeepsUnknownLastInOriginalOrder() {
        val people = listOf(
            CmsAuthor("a", "A", fans = "418"),
            CmsAuthor("b", "B"),
            CmsAuthor("c", "C", fans = "1.3万"),
            CmsAuthor("d", "D", fans = ""),
            CmsAuthor("e", "E", fans = "2029"),
            CmsAuthor("f", "F", fans = "418"),
        )
        assertEquals(listOf("C", "E", "A", "F", "B", "D"), CmsAuthorFans.byFans(people).map { it.name })
    }
}
