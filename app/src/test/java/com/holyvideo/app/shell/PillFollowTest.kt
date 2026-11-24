package com.holyvideo.app.shell

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PillFollowTest {
    @Test
    fun pressMovesThePillAndThePageBeforeRelease() {
        val directions = listOf(0 to 1, 0 to 2, 2 to 0, 2 to 1, 1 to 0, 1 to 2)
        directions.forEach { (from, to) ->
            val follow = PillFollow(3, from)
            val page = follow.press(to)
            assertEquals("$from->$to page", to, page)
            assertEquals("$from->$to aim", to.toFloat(), follow.aim, 0f)
            assertTrue("$from->$to still down", follow.dragging)
            assertFalse("$from->$to not a drag yet", follow.pulling)
            assertEquals("$from->$to release confirms", to, follow.release())
        }
    }

    @Test
    fun holdWithoutMovementDoesNotLeaveThePillOnTheOldCell() {
        val follow = PillFollow(3, 2)
        follow.press(0)
        assertEquals(0f, follow.aim, 0f)
        assertEquals(0, follow.page)
        assertFalse(follow.pulling)
        assertEquals(0, follow.release())
        assertEquals(0f, follow.aim, 0f)
    }

    @Test
    fun microMoveKeepsTheCellAndStillMovesTheAim() {
        val follow = PillFollow(3, 0)
        follow.press(1)
        val page = follow.drag(1.04f)
        assertEquals(1, page)
        assertEquals(1.04f, follow.aim, 0f)
        assertTrue(follow.pulling)
        assertEquals(1, follow.release())
    }

    @Test
    fun dragAcrossACellMovesThePageBeforeRelease() {
        val follow = PillFollow(3, 0)
        follow.press(0)
        assertEquals(0, follow.page)
        val crossed = follow.drag(1.6f)
        assertEquals(2, crossed)
        assertEquals(1.6f, follow.aim, 0f)
        assertEquals(2, follow.release())
        assertEquals(2f, follow.aim, 0f)
    }

    @Test
    fun cancelReturnsThePillAndThePageToThePressOrigin() {
        val follow = PillFollow(3, 1)
        follow.press(2)
        follow.drag(0.2f)
        assertEquals(1, follow.cancel())
        assertEquals(1f, follow.aim, 0f)
        assertFalse(follow.dragging)
    }

    @Test
    fun cancelAfterTheFingerIsUpStaysOnTheChosenPage() {
        val follow = PillFollow(3, 0)
        follow.press(1)
        assertEquals(1, follow.release())
        assertEquals(1, follow.cancel())
        assertEquals(1, follow.page)
        assertEquals(1f, follow.aim, 0f)
        assertFalse(follow.dragging)
    }

    @Test
    fun rapidReverseRetargetsWithoutWaitingForThePreviousCell() {
        val follow = PillFollow(3, 0)
        follow.press(2)
        assertEquals(2, follow.page)
        follow.release()
        follow.press(0)
        assertEquals(0, follow.page)
        assertEquals(0f, follow.aim, 0f)
        follow.press(1)
        assertEquals(1, follow.page)
        assertEquals(1f, follow.aim, 0f)
    }

    @Test
    fun liquidBarPressesTheCellAndDrawsTheDampedValue() {
        val root = repoRoot()
        val liquid = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/liquid/HolyLiquidBar.kt").readText()
        val drag = File(root, "app/src/main/java/com/holyvideo/app/ui/compose/liquid/DampedDragAnimation.kt").readText()
        assertTrue(liquid.contains("follow.press("))
        assertTrue(liquid.contains("follow.drag("))
        assertTrue(liquid.contains("follow.release()"))
        assertTrue(liquid.contains("follow.cancel()"))
        assertTrue(liquid.contains("dampedDrag.value"))
        assertFalse(liquid.contains("if (motion && dragging && pulling) finger"))
        val update = drag.substringAfter("fun updateValue")
        assertTrue(update.substringBefore("fun animateToValue").contains("UNDISPATCHED"))
        assertTrue(drag.contains("spring(1f, 1000f"))
        assertTrue(drag.contains("spring(0.6f, 250f"))
        assertTrue(drag.contains("spring(0.7f, 250f"))
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found")
    }
}
