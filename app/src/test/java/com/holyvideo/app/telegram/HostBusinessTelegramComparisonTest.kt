package com.holyvideo.app.telegram

import com.holyvideo.app.business.HostBusinessNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBusinessTelegramComparisonTest {
    @Test
    fun telegramCatalogHelpersMatchLegacy() {
        assertTrue("native unavailable: ${HostBusinessNative.lastError}", HostBusinessNative.isAvailable())
        val videos = listOf(
            video(42, date = 1_700_000_042, caption = "一条公开视频"),
            video(41, date = 1_700_000_041, caption = "旧", username = "", albumId = 9, durationSec = 0, width = 0, height = 0, mime = ""),
            video(43, date = 1_700_000_043, caption = "新", username = "@other"),
        )
        val cases = listOf(
            Triple("演示频道", "demo", -1001234567890L),
            Triple("", "", -1005L),
            Triple("  ", " @Demo ", 0L),
            Triple("标题", "", -1005L),
        )
        cases.forEach { (title, username, chat) ->
            assertEquals(
                TelegramCatalog.documentLegacy(title, username, chat, videos),
                TelegramCatalog.document(title, username, chat, videos),
            )
            assertEquals(
                TelegramCatalog.documentLegacy(title, username, chat, emptyList()),
                TelegramCatalog.document(title, username, chat, emptyList()),
            )
        }
        listOf(videos, emptyList(), videos.take(1), listOf(video(0, date = 5)), listOf(video(7, date = 9).copy(chatId = 0L))).forEach { list ->
            assertEquals(TelegramCatalog.coverMediaKeyLegacy(list), TelegramCatalog.coverMediaKey(list))
        }
        val names = listOf("", "demo", "@demo", " @demo ", "@", "  ", "a b")
        val chats = listOf(0L, -1005L, -1001234567890L)
        names.forEach { name ->
            chats.forEach { chat ->
                assertEquals(
                    TelegramCatalog.refreshTargetLegacy(name, chat),
                    TelegramCatalog.refreshTarget(name, chat),
                )
            }
        }
        val titles = listOf("演示", "", "  ", "频道")
        listOf(0, 1, 42).forEach { kept ->
            listOf(0, 2).forEach { blocked ->
                listOf(true, false).forEach { complete ->
                    assertEquals(
                        TelegramCatalog.summarizeLegacy(titles[kept % titles.size], kept, blocked, complete),
                        TelegramCatalog.summarize(titles[kept % titles.size], kept, blocked, complete),
                    )
                }
            }
        }
    }

    @Test
    fun telegramThumbPlanningMatchesLegacy() {
        val visible = (1..10).map { TelegramRef.mediaKey(-1005L, it.toLong()) } + listOf("", "  ")
        val nearby = (5..14).map { TelegramRef.mediaKey(-1005L, it.toLong()) } + listOf(TelegramRef.mediaKey(-1006L, 1L))
        assertEquals(TelegramThumbPlan.orderedLegacy(visible, nearby), TelegramThumbPlan.ordered(visible, nearby))
        listOf(true to true, true to false, false to true, false to false).forEach { (grid, hungry) ->
            assertEquals(TelegramThumbPlan.stillSlotsLegacy(grid, hungry), TelegramThumbPlan.stillSlots(grid, hungry))
        }
        val keys = visible + listOf("-1005:1", "-1006:bad", TelegramRef.mediaKey(-1006L, 2L))
        listOf(1, 2, 100, 0).forEach { limit ->
            val l = TelegramThumbPlan.batchesLegacy(keys, TelegramRef::parseMediaKey, limit)
            val n = TelegramThumbPlan.batches(keys, TelegramRef::parseMediaKey, limit)
            assertEquals(l.size, n.size)
            l.zip(n).forEach { (a, b) ->
                assertEquals(a.chatId, b.chatId)
                assertEquals(a.keys, b.keys)
                assertEquals(a.messageIds.toList(), b.messageIds.toList())
            }
        }
        val entries = listOf(
            TelegramThumbPlan.Cached("old", 50, 1L),
            TelegramThumbPlan.Cached("mid", -5, 2L),
            TelegramThumbPlan.Cached("new", 40, 3L),
            TelegramThumbPlan.Cached("pinned", 40, 1L),
            TelegramThumbPlan.Cached("same", 10, 2L),
        )
        listOf(100L, 10_000L, 0L, -1L, 50L).forEach { max ->
            listOf(setOf("pinned"), emptySet()).forEach { pinned ->
                assertEquals(
                    TelegramThumbPlan.victimsLegacy(entries, max, pinned),
                    TelegramThumbPlan.victims(entries, max, pinned),
                )
            }
        }
        val schedules = listOf(
            TelegramThumbPlan.Schedule(4, 2, 1, false) to (5 to 10),
            TelegramThumbPlan.Schedule(1, TelegramThumbPlan.STILL_SLOTS, TelegramThumbPlan.MESSAGE_BATCH, true) to (5 to 10),
            TelegramThumbPlan.Schedule(2, 3, 4, true) to (3 to 7),
            TelegramThumbPlan.Schedule(1, 1, 1, false) to (0 to 5),
            TelegramThumbPlan.Schedule(1, 1, 1, true) to (5 to 0),
        )
        listOf(0 to 0, 18 to 6, 3 to 2).forEach { (vis, near) ->
            schedules.forEach { (schedule, delays) ->
                assertEquals(
                    TelegramThumbPlan.simulateLegacy(vis, near, schedule, delays.first, delays.second),
                    TelegramThumbPlan.simulate(vis, near, schedule, delays.first, delays.second),
                )
            }
        }
    }

    private fun video(
        id: Long,
        date: Long = 1_700_000_000L + id,
        caption: String = "v$id",
        username: String = "demo",
        albumId: Long = 0L,
        durationSec: Int = 12,
        width: Int = 1280,
        height: Int = 720,
        mime: String = "video/mp4",
    ) = TelegramVideoMessage(
        chatId = -1001234567890L,
        messageId = id,
        dateUnix = date,
        caption = caption,
        width = width,
        height = height,
        durationSec = durationSec,
        mime = mime,
        albumId = albumId,
        protectedContent = false,
        username = username,
    )
}
