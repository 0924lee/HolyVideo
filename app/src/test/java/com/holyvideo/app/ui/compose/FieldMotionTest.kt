package com.holyvideo.app.ui.compose

import com.holyvideo.app.pikpak.PikPakQualities
import com.holyvideo.app.pikpak.PikPakQuality
import com.holyvideo.app.telegram.TelegramAuthGuide
import com.holyvideo.app.telegram.TelegramInput
import com.holyvideo.app.telegram.TelegramPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class FieldMotionTest {
    @Test
    fun labelLiftsOnFocusOrTextAndDropsWhenEmptyAndBlurred() {
        assertFalse(FieldMotion.floated(focused = false, text = ""))
        assertTrue(FieldMotion.floated(focused = true, text = ""))
        assertTrue(FieldMotion.floated(focused = false, text = "a"))
        assertTrue(FieldMotion.floated(focused = true, text = "a"))
        assertTrue(FieldMotion.floatedLabelClearsText())
        assertTrue(FieldMotion.labelTopDp(false) + FieldMotion.labelHeightDp(false) > FieldMotion.textTopDp(false))
    }

    @Test
    fun focusBorderIsPrimaryAndErrorReplacesIt() {
        assertEquals(FieldTone.Rest, FieldMotion.tone(focused = false, error = false))
        assertEquals(FieldTone.Focus, FieldMotion.tone(focused = true, error = false))
        assertEquals(FieldTone.Error, FieldMotion.tone(focused = true, error = true))
        assertEquals(FieldTone.Error, FieldMotion.tone(focused = false, error = true))
        assertTrue(FieldMotion.FLOAT_MS in 200..250)
        val fields = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/HolyFields.kt").readText()
        assertTrue(fields.contains("colors.primary"))
        assertTrue(fields.contains("colors.error"))
        assertFalse(fields.contains("0xFF3482FF"))
        assertFalse(fields.contains("0xFFE24B4A"))
        assertTrue(fields.contains("0xFF2F9E62"))
    }

    @Test
    fun shakeStaysInsideAFewCyclesAndReplaysFromRest() {
        assertEquals(0f, FieldMotion.shakeOffset(0f), 0.001f)
        assertEquals(0f, FieldMotion.shakeOffset(1f), 0.001f)
        assertTrue(FieldMotion.SHAKE_MS in 400..600)
        assertTrue(FieldMotion.SHAKE_AMPLITUDE_PX in 4f..7f)
        assertTrue(FieldMotion.SHAKE_CYCLES in 3f..4f)
        val samples = (1 until 48).map { FieldMotion.shakeOffset(it / 48f) }
        assertTrue(samples.maxOf { abs(it) } <= FieldMotion.SHAKE_AMPLITUDE_PX + 0.01f)
        assertTrue(samples.any { abs(it) > 1f })
        var changes = 0
        var previous = 0f
        for (sample in samples) {
            if (previous == 0f) {
                previous = sample
                continue
            }
            if (sample == 0f) continue
            if ((previous > 0f) != (sample > 0f)) changes += 1
            previous = sample
        }
        assertTrue("changes=$changes", changes in 5..8)
        val mid = FieldMotion.shakeOffset(0.35f)
        assertEquals(mid, FieldMotion.shakeOffset(0.35f), 0.0001f)
        val early = abs(FieldMotion.eased(0.15f) - FieldMotion.eased(0.05f))
        val middle = abs(FieldMotion.eased(0.55f) - FieldMotion.eased(0.45f))
        assertTrue(middle > early)
    }

    @Test
    fun guideButtonGoesForwardAndRecoversFromFailure() {
        var state = GuideButtonState()
        state = GuideButtonMotion.click(state)
        assertEquals(GuidePhase.Loading, state.phase)
        assertEquals(state, GuideButtonMotion.click(state))
        state = GuideButtonMotion.succeed(state, nowMs = 1_000L)
        assertEquals(GuidePhase.Success, state.phase)
        assertEquals(GuidePhase.Success, GuideButtonMotion.click(state).phase)
        assertEquals(GuidePhase.Success, GuideButtonMotion.fail(state, 1_000L).phase)
        assertEquals(GuidePhase.Success, GuideButtonMotion.tick(state, 1_000L + 1_599L).phase)
        assertEquals(GuidePhase.Default, GuideButtonMotion.tick(state, 1_000L + GuideButtonMotion.SUCCESS_HOLD_MS).phase)

        var failed = GuideButtonMotion.click(GuideButtonState())
        failed = GuideButtonMotion.fail(failed, nowMs = 50L)
        assertEquals(GuidePhase.Failure, failed.phase)
        assertEquals(GuidePhase.Failure, GuideButtonMotion.click(failed).phase)
        assertEquals(GuidePhase.Default, GuideButtonMotion.tick(failed, 50L + GuideButtonMotion.FAILURE_HOLD_MS).phase)
        assertEquals(GuideButtonMotion.COLOR_MS, 300)
        assertEquals(1_600L, GuideButtonMotion.SUCCESS_HOLD_MS)
        assertTrue(GuideButtonMotion.caption(GuidePhase.Success, "登录", "已登录", "没有登录").startsWith("✅"))
        assertEquals("", GuideButtonMotion.caption(GuidePhase.Loading, "登录", "已登录", "没有登录"))
    }

    @Test
    fun switchSquashReturnsToACircleAfterRapidTaps() {
        assertEquals(SwitchSquash.DURATION_MS, 400)
        assertEquals(1.35f, SwitchSquash.STRETCH_X, 0.001f)
        assertEquals(0.82f, SwitchSquash.STRETCH_Y, 0.001f)
        assertTrue(SwitchSquash.scale(0f).isCircle())
        assertTrue(SwitchSquash.scale(1f).isCircle())
        val stretch = SwitchSquash.scale(0.2f)
        assertTrue(stretch.x > 1f && stretch.y < 1f)
        val overshoot = SwitchSquash.scale(0.68f)
        assertTrue(overshoot.x < 1f && overshoot.y > 1f)
        val (checked, scale) = SwitchSquash.afterTaps(startChecked = false, taps = 7)
        assertTrue(checked)
        assertTrue(scale.isCircle())
        assertEquals(1f, if (checked) 1f else 0f, 0.001f)
        assertTrue(SwitchSquash.scaleDuring(0.4f, 1f, 1f).isCircle())
        assertTrue(SwitchSquash.afterTaps(startChecked = true, taps = 4).second.isCircle())
        assertEquals(0.42f, SwitchSquash.EASE_X1, 0.001f)
        assertEquals(0.58f, SwitchSquash.EASE_X2, 0.001f)
    }

    @Test
    fun switchTrackFollowsTravelAndRestartsFromTheShownColor() {
        val off = 0xFF8A8A8A.toInt()
        val on = 0xFF3482FF.toInt()
        assertEquals(off, SwitchTrack.mix(0f, off, on))
        assertEquals(on, SwitchTrack.mix(1f, off, on))
        assertEquals(off, SwitchTrack.mix(-0.2f, off, on))
        assertEquals(on, SwitchTrack.mix(1.4f, off, on))
        val shown = SwitchTrack.mix(0.35f, off, on)
        assertNotEquals(off, shown)
        assertNotEquals(on, shown)
        assertEquals(shown, SwitchTrack.mix(0f, shown, off))
        assertEquals(off, SwitchTrack.mix(1f, shown, off))
        val fields = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/compose/HolyFields.kt").readText()
        assertTrue(fields.contains("SwitchTrack.mix"))
        assertTrue(fields.contains("colors.disabledSecondary"))
        assertTrue(fields.contains("switchTravel()"))
    }

    @Test
    fun pikpakPlayingLabelDropsOriginalOnlyWhenAResolutionFollows() {
        assertEquals("1080P", PikPakQualities.stripOriginalResolution("原文件 1080P"))
        assertEquals("1080p", PikPakQualities.stripOriginalResolution("原文件 1080p"))
        assertEquals("原文件", PikPakQualities.stripOriginalResolution("原文件"))
        assertEquals("720P", PikPakQualities.stripOriginalResolution("720P"))
        assertEquals("高清 1080P", PikPakQualities.stripOriginalResolution("高清 1080P"))
        val original = PikPakQuality(null, "原文件", 1920, 1080, 0, true)
        assertEquals("1080p", PikPakQualities.playingLabel(original))
        val transcode = PikPakQuality("m720", "720P", 1280, 720, 0, false)
        assertEquals("720p", PikPakQualities.playingLabel(transcode))
        val bare = PikPakQuality(null, "原文件", 0, 0, 0, true)
        assertEquals("原文件", PikPakQualities.playingLabel(bare))
        val adapter = File(repoRoot(), "app/src/main/java/com/holyvideo/app/ui/FeedAdapter.kt").readText()
        assertTrue(adapter.contains("PikPakQualities.playingLabel"))
    }

    @Test
    fun emptyAndBadFormatsExplainThemselves() {
        assertEquals("请填写账号。", FieldChecks.required("  ", "请填写账号。"))
        assertNull(FieldChecks.required("a", "请填写账号。"))
        assertTrue(FieldChecks.xHandle("").orEmpty().isNotBlank())
        assertNull(FieldChecks.xHandle("holyvideo"))
        assertEquals("条数要是数字。", FieldChecks.xLimit("abc"))
        assertNull(FieldChecks.xLimit(""))
        assertNull(FieldChecks.xLimit("3"))
        assertTrue(FieldChecks.xCookie("", savedLogin = false).orEmpty().contains("cookie"))
        assertNull(FieldChecks.xCookie("", savedLogin = true))
        assertEquals("api_id 要填数字。", FieldChecks.apiId("abc"))
        assertEquals("api_hash 还空着。", FieldChecks.apiHash(" "))
        assertTrue(FieldChecks.phone("13800138000").orEmpty().contains("国际区号"))
        assertNull(FieldChecks.phone("+8613800138000"))
        assertTrue(FieldChecks.importFailed("导入失败：读不了"))
        assertTrue(FieldChecks.importFailed("没有选择文件"))
        assertFalse(FieldChecks.importFailed("已导入 2 个目录"))
        val guide = TelegramAuthGuide.forPhase(TelegramPhase.NeedCredentials)
        assertEquals(TelegramInput.Credentials, guide.field)
        val missing = telegramFieldProblem(guide, "", "", "", "")
        assertEquals("api_id 要填数字。", missing?.apiId)
        assertEquals("api_hash 还空着。", missing?.apiHash)
    }

    @Test
    fun miuixInputsGoThroughTheWrappers() {
        val root = File(repoRoot(), "app/src/main/java")
        val files = root.walkTopDown().filter { it.extension == "kt" }.toList()
        val textFields = files.filter { file ->
            file.readText().lineSequence().any { line ->
                line.contains("TextField(") &&
                    !line.contains("HolyTextField(") &&
                    !line.contains("GlassTextField(")
            }
        }.map { it.relativeTo(root).path }
        assertEquals(listOf("com/holyvideo/app/ui/compose/HolyFields.kt"), textFields)
        val glass = File(root, "com/holyvideo/app/ui/compose/HolyFields.kt").readText()
        assertTrue(glass.contains("fun ImportGlassField("))
        assertTrue(glass.contains("GlassTextField("))
        assertTrue(glass.contains("useLabelAsPlaceholder = true"))
        val switches = files.filter { file ->
            file.readText().contains("top.yukonga.miuix.kmp.basic.Switch(")
        }
        assertTrue(switches.isEmpty())
        val holySwitch = File(root, "com/holyvideo/app/ui/compose/HolyFields.kt").readText()
        assertTrue(holySwitch.contains("fun HolySwitch("))
        assertTrue(holySwitch.contains("scaleX = scale.x"))
        assertTrue(holySwitch.contains("scaleY = scale.y"))
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile && File(current, "app").isDirectory) return current
            dir = current.parentFile
        }
        error("repo root not found from ${System.getProperty("user.dir")}")
    }
}
