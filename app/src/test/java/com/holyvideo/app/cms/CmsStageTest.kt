package com.holyvideo.app.cms

import androidx.media3.common.TrackSelectionParameters
import com.holyvideo.app.catalog.LandscapeBars
import com.holyvideo.app.catalog.PlayerChrome
import com.holyvideo.app.shell.MotionPace
import com.holyvideo.app.ui.compose.importMotionMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CmsStageTest {
    @Test
    fun posterUsesListedEpisodesBeforeRemarks() {
        val urls = "第1集\$https://cdn.example/a.m3u8#第2集\$https://cdn.example/b.m3u8"
        assertEquals("全 2 集", CmsPosterCopy.episodeBadge("更新至8集", "线路", urls))
        assertEquals("全 12 集", CmsPosterCopy.episodeBadge("全12集"))
        assertEquals("全 12 集", CmsPosterCopy.episodeBadge("共 12 集"))
        assertEquals("更新至 8 集", CmsPosterCopy.episodeBadge("更新至8集"))
        assertEquals("更新至 3 集", CmsPosterCopy.episodeBadge("更新到第3集"))
        assertEquals("全 4 集", CmsPosterCopy.episodeBadge("4集"))
        assertNull(CmsPosterCopy.episodeBadge("HD"))
        assertNull(CmsPosterCopy.episodeBadge("正片"))
        assertNull(CmsPosterCopy.episodeBadge(""))
    }

    @Test
    fun placeLineDropsTheBlankHalf() {
        assertEquals("电影 · 大陆", CmsPosterCopy.placeLine("电影", "大陆"))
        assertEquals("电影", CmsPosterCopy.placeLine(" 电影 ", ""))
        assertEquals("香港", CmsPosterCopy.placeLine("", "香港"))
        assertEquals("", CmsPosterCopy.placeLine(" ", " "))
    }

    @Test
    fun selectedChipScrollsFullyIntoView() {
        assertEquals(0, CmsChipReveal.offset(100, 400, 10, 40, 0, 8))
        assertEquals(208, CmsChipReveal.offset(viewport = 100, content = 400, chipStart = 260, chipWidth = 40, current = 0, margin = 8))
        assertEquals(32, CmsChipReveal.offset(viewport = 100, content = 400, chipStart = 40, chipWidth = 30, current = 80, margin = 8))
        assertEquals(40, CmsChipReveal.offset(viewport = 100, content = 400, chipStart = 50, chipWidth = 20, current = 40, margin = 4))
        assertEquals(300, CmsChipReveal.offset(viewport = 100, content = 400, chipStart = 380, chipWidth = 40, current = 0, margin = 8))
    }

    @Test
    fun headerSeedIsReservedBeforeTheBarIsMeasured() {
        assertEquals(88f, CmsSourceInset.headerSeedDp(24f))
        assertEquals(64f, CmsSourceInset.headerSeedDp(0f))
        assertEquals(70f, CmsSourceInset.headerSeedDp(-4f, 70f))
    }

    @Test
    fun posterFrameCropsIntoAThreeByFourCard() {
        assertEquals(0.75f, CmsPosterFrame.FRAME_ASPECT, 0.001f)
        assertEquals(CmsCrop.Horizontal, CmsPosterFrame.crop(16f / 9f))
        assertEquals(CmsCrop.Vertical, CmsPosterFrame.crop(2f / 3f))
        assertEquals(CmsCrop.None, CmsPosterFrame.crop(3f / 4f))
        assertEquals(4, CmsEpisodeGrid.COLUMNS)
        assertEquals("标题", CmsQuery.confirmed("  标题  "))
        assertEquals("", CmsQuery.confirmed("   "))
    }

    @Test
    fun waitSpinnerUsesGraceForOpenSeekAndBuffer() {
        assertEquals(CmsWait.Opening, CmsWaitCue.next(CmsWait.Off, CmsWaitEvent.Open))
        assertEquals(CmsWait.Opening, CmsWaitCue.next(CmsWait.Opening, CmsWaitEvent.Buffer))
        assertEquals(CmsWait.Seeking, CmsWaitCue.next(CmsWait.Off, CmsWaitEvent.Seek))
        assertEquals(CmsWait.Seeking, CmsWaitCue.next(CmsWait.Buffering, CmsWaitEvent.Seek))
        assertEquals(CmsWait.Buffering, CmsWaitCue.next(CmsWait.Off, CmsWaitEvent.Buffer))
        assertEquals(CmsWait.Buffering, CmsWaitCue.next(CmsWait.Buffering, CmsWaitEvent.Buffer))
        assertEquals(CmsWait.Off, CmsWaitCue.next(CmsWait.Seeking, CmsWaitEvent.Playing))
        assertEquals(CmsWait.Off, CmsWaitCue.next(CmsWait.Opening, CmsWaitEvent.Failed))
        assertEquals(CmsWait.Off, CmsWaitCue.next(CmsWait.Buffering, CmsWaitEvent.PausedReady))
        assertTrue(CmsWaitCue.dimImmediate(CmsWait.Opening))
        assertTrue(CmsWaitCue.dimImmediate(CmsWait.Seeking))
        assertFalse(CmsWaitCue.dimImmediate(CmsWait.Buffering))
        assertFalse(CmsWaitCue.visible(CmsWait.Opening, 0L))
        assertFalse(CmsWaitCue.visible(CmsWait.Seeking, 0L))
        assertTrue(CmsWaitCue.visible(CmsWait.Opening, CmsWaitCue.WAIT_GRACE_MS))
        assertTrue(CmsWaitCue.visible(CmsWait.Seeking, CmsWaitCue.WAIT_GRACE_MS))
        assertFalse(CmsWaitCue.visible(CmsWait.Buffering, 100L))
        assertTrue(CmsWaitCue.visible(CmsWait.Buffering, CmsWaitCue.WAIT_GRACE_MS))
        assertFalse(CmsWaitCue.visible(CmsWait.Off, 5_000L))
    }

    @Test
    fun throughputUsesBytesInAShortWindow() {
        val meter = CmsThroughput()
        assertNull(meter.perSecond(1_000L))
        assertNull(CmsThroughput.label(null))
        assertNull(CmsThroughput.label(0L))
        meter.add(512, 1_000L)
        val early = meter.perSecond(1_000L)
        assertTrue(early != null && early > 0L)
        assertEquals("1.0 KB/s", CmsThroughput.label(1024L))
        assertEquals("512 KB/s", CmsThroughput.label(512L * 1024L))
        assertEquals("2.0 MB/s", CmsThroughput.label(2L * 1024L * 1024L))
        assertNull(meter.perSecond(3_000L))
    }

    @Test
    fun scrubFollowsTheFingerAndSnapsBackOnCancel() {
        assertFalse(CmsScrubber.canDrag(0L))
        assertFalse(CmsScrubber.canDrag(10_000L, seekable = false))
        assertNull(CmsScrubber.begin(1_000L, 0L, true))
        val unset = CmsScrubber.playbackWindow(Long.MIN_VALUE + 1, seekable = true, live = true)
        assertEquals(0L, unset.durationMs)
        assertFalse(unset.seekable)
        val vod = CmsScrubber.playbackWindow(12_000L, seekable = true, live = false)
        assertTrue(vod.seekable)
        assertEquals(12_000L, vod.durationMs)
        val pressed = CmsScrubber.begin(1_000L, 10_000L, playing = true, fraction = 0.25f)
        assertEquals(2_500L, pressed!!.previewMs)
        assertEquals(2_500L, CmsScrubber.finish(pressed, commit = true).seekTo)
        val held = CmsScrubber.begin(1_000L, 10_000L, playing = true)
        assertTrue(held != null)
        val moved = CmsScrubber.move(held!!, 0.5f, 10_000L)
        assertEquals(5_000L, moved.previewMs)
        assertEquals(5_000L, CmsScrubber.shownMs(moved, 1_200L))
        assertEquals(1_200L, CmsScrubber.shownMs(CmsScrub(), 1_200L))
        assertTrue(CmsScrubber.shouldClear(moved, 0L, seekable = true))
        assertTrue(CmsScrubber.shouldClear(moved, 10_000L, seekable = false))
        assertFalse(CmsScrubber.shouldClear(CmsScrub(), 10_000L, seekable = true))
        assertFalse(CmsScrubber.shouldClear(moved, 10_000L, seekable = true))
        val cancelled = CmsScrubber.finish(moved, commit = false)
        assertNull(cancelled.seekTo)
        assertTrue(cancelled.playing)
        assertFalse(cancelled.scrub.active)
        val committed = CmsScrubber.finish(moved, commit = true)
        assertEquals(5_000L, committed.seekTo)
        assertTrue(committed.playing)
        val paused = CmsScrubber.finish(moved.copy(wasPlaying = false), commit = true)
        assertFalse(paused.playing)
        assertEquals("0:05 / 0:10", CmsScrubber.label(5_000L, 10_000L))
        assertEquals(0f, CmsScrubber.fraction(0L, 0L))
        val width = 1000
        val inset = 80f
        val thumb = 64f
        assertEquals(0f, CmsScrubber.trackFraction(inset, width, inset))
        assertEquals(1f, CmsScrubber.trackFraction(width - inset, width, inset))
        assertEquals(0f, CmsScrubber.trackFraction(-20f, width, inset))
        assertEquals(1f, CmsScrubber.trackFraction(width + 40f, width, inset))
        assertEquals(0f, CmsScrubber.trackFraction(10f, 0, inset))
        val start = CmsScrubber.thumbStartPx(0f, width, inset, thumb)
        val end = CmsScrubber.thumbStartPx(1f, width, inset, thumb)
        assertEquals(inset, start + thumb / 2f, 0.01f)
        assertEquals(width - inset, end + thumb / 2f, 0.01f)
        assertTrue(start >= 0f)
        assertTrue(end + thumb <= width + 0.01f)
    }

    @Test
    fun singleTapTogglesChromeAndDoubleTapDoesNot() {
        assertEquals(CmsTap.Chrome, CmsPlayerGestures.tap(1))
        assertEquals(CmsTap.Playback, CmsPlayerGestures.tap(2))
        assertNull(CmsPlayerGestures.tap(0))
        assertFalse(CmsPlayerGestures.chromeAfter(visible = true, CmsTap.Chrome))
        assertTrue(CmsPlayerGestures.chromeAfter(visible = true, CmsTap.Playback))
        assertTrue(CmsPlayerGestures.chromeAfter(visible = false, CmsTap.Chrome))
        assertFalse(CmsPlayerGestures.chromeAfter(visible = false, CmsTap.Playback))
        assertEquals(1.25f, CmsPlayerGestures.nextSpeed(1f, listOf(0.5f, 1f, 1.25f)))
        assertEquals(0.5f, CmsPlayerGestures.nextSpeed(1.25f, listOf(0.5f, 1f, 1.25f)))
        assertEquals("1x", CmsPlayerGestures.speedLabel(1f))
        assertEquals("0.75x", CmsPlayerGestures.speedLabel(0.75f))
    }

    @Test
    fun qualityLabelsStayOnKnownHeights() {
        assertEquals("清晰度", CmsQualities.label(0))
        assertEquals("720P", CmsQualities.label(720))
        assertEquals("1080P", CmsQualities.label(1080))
        assertEquals("4K", CmsQualities.label(2160))
        assertEquals("4K", CmsQualities.label(4319))
        assertEquals("8K", CmsQualities.label(4320))
        assertEquals("8K", CmsQualities.label(5760))
        assertEquals("720P", CmsQualities.label(722))
        assertEquals(listOf(1080, 720), CmsQualities.choices(listOf(720, 1080, 720)))
        assertEquals(listOf(1080, 722), CmsQualities.choices(listOf(722, 1080)))
        assertEquals(emptyList<Int>(), CmsQualities.choices(emptyList()))
        assertEquals(emptyList<Int>(), CmsQualities.choices(listOf(480)))
        assertEquals(emptyList<Int>(), CmsQualities.choices(listOf(1080, 0, -1, 1080)))
    }

    @Test
    fun autoClearsMinAndMaxAndLockUsesTheRealHeight() {
        val open = TrackSelectionParameters.Builder().build()
        val locked = CmsQualityConstraints.locked(open, 720)
        assertEquals(0, locked.minVideoWidth)
        assertEquals(720, locked.minVideoHeight)
        assertEquals(Int.MAX_VALUE, locked.maxVideoWidth)
        assertEquals(720, locked.maxVideoHeight)
        val taller = CmsQualityConstraints.locked(locked, 1080)
        assertEquals(0, taller.minVideoWidth)
        assertEquals(1080, taller.minVideoHeight)
        assertEquals(1080, taller.maxVideoHeight)
        val auto = CmsQualityConstraints.automatic(taller)
        assertEquals(0, auto.minVideoWidth)
        assertEquals(0, auto.minVideoHeight)
        assertEquals(Int.MAX_VALUE, auto.maxVideoWidth)
        assertEquals(Int.MAX_VALUE, auto.maxVideoHeight)
        val clearedMaxOnly = taller.buildUpon().clearVideoSizeConstraints().build()
        assertEquals(1080, clearedMaxOnly.minVideoHeight)
        assertEquals(0, CmsQualityConstraints.automatic(clearedMaxOnly).minVideoHeight)
    }

    @Test
    fun lockFollowsTheNextEpisodeOrReturnsToAuto() {
        val locked = QualityMode.Locked(720)
        assertEquals(QualityMode.Locked(720), QualityLock.reconcile(locked, listOf(1080, 720), tracksReady = true))
        assertEquals(QualityMode.Locked(720), QualityLock.reconcile(locked, listOf(720), tracksReady = true))
        assertEquals(QualityMode.Locked(480), QualityLock.reconcile(locked, listOf(480, 1080), tracksReady = true))
        assertEquals(QualityMode.Auto, QualityLock.reconcile(locked, listOf(1080), tracksReady = true))
        assertEquals(QualityMode.Auto, QualityLock.reconcile(locked, emptyList(), tracksReady = true))
        assertEquals(locked, QualityLock.reconcile(locked, emptyList(), tracksReady = false))
        assertEquals(QualityMode.Auto, QualityLock.reconcile(QualityMode.Auto, listOf(1080, 720), tracksReady = true))
        assertEquals(QualityMode.Auto, QualityLock.reconcile(QualityMode.Auto, listOf(480), tracksReady = true))
        val playback = text("app/src/main/java/com/holyvideo/app/cms/CmsExoPlayback.kt")
        assertTrue(playback.contains("clearVideoSizeConstraints()"))
        assertTrue(playback.contains("setMinVideoSize(0, 0)"))
        assertTrue(playback.contains("setMinVideoSize(0, height)"))
        assertTrue(playback.contains("setMaxVideoSize(Int.MAX_VALUE, height)"))
        assertFalse(playback.contains("TrackSelectionOverride"))
        assertFalse(playback.contains("setOverrideForType"))
        val model = text("app/src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt")
        assertTrue(model.contains("fun selectAuto()"))
        assertTrue(model.contains("QualityLock.reconcile"))
        val player = text("app/src/main/java/com/holyvideo/app/ui/compose/CmsPlayerScreen.kt")
        assertTrue(player.contains("CmsQualities.AUTO"))
        assertTrue(player.contains("CmsQualities.EMPTY"))
        assertTrue(player.contains("model.selectAuto()"))
        assertTrue(player.contains("mode is QualityMode.Auto"))
        assertTrue(player.contains("mode is QualityMode.Locked && mode.height == height"))
        val imported = text("app/src/main/java/com/holyvideo/app/ui/QualitySheet.kt")
        assertFalse(imported.contains("selectAuto"))
        assertFalse(imported.contains("QualityMode"))
    }

    @Test
    fun portraitTransportOpensTheSameQualitySheet() {
        val player = text("app/src/main/java/com/holyvideo/app/ui/compose/CmsPlayerScreen.kt")
        val transport = player.substringAfter("private fun CmsTransport").substringBefore("private fun CmsEpisodeBar")
        val volume = transport.indexOf("ic_volume_on")
        val quality = transport.indexOf("ic_quality")
        val rotate = transport.indexOf("ic_rotate")
        assertTrue(volume >= 0 && quality > volume && rotate > quality)
        assertTrue(transport.contains("onQuality"))
        assertTrue(transport.contains("\"清晰度\""))
        assertFalse(transport.contains("1080"))
        assertFalse(transport.contains("CmsRoundLabel"))
        val portrait = player.substringAfter("private fun CmsPortrait").substringBefore("private fun CmsLandscape")
        assertTrue(portrait.contains("onQuality = { qualityOpen = true }") || player.contains("onQuality = { qualityOpen = true }"))
        assertEquals(2, Regex("onQuality = \\{ qualityOpen = true \\}").findAll(player).count())
        assertTrue(player.contains("CmsSheet(qualityOpen, panel)"))
        assertEquals(1, Regex("fun CmsQualitySheet").findAll(player).count())
    }

    @Test
    fun turnSettlesFromAShortRotateAndZoom() {
        assertEquals(0.88f, CmsTurn.scale(0f))
        assertEquals(1f, CmsTurn.scale(1f))
        assertEquals(-16f, CmsTurn.rotationDeg(0f, toLandscape = true))
        assertEquals(0f, CmsTurn.rotationDeg(1f, toLandscape = true))
        assertEquals(16f, CmsTurn.rotationDeg(0f, toLandscape = false))
    }

    @Test
    fun episodeBarNamesARealCountOnly() {
        assertEquals("选集", CmsPlayerGestures.episodeBarLabel(0))
        assertEquals("选集", CmsPlayerGestures.episodeBarLabel(-1))
        assertEquals("选集 · 全 5 集", CmsPlayerGestures.episodeBarLabel(5))
    }

    @Test
    fun motionMatchesTheExistingPageAndImportClocks() {
        assertEquals(MotionPace.pageTweenMs(320), CmsMotionClock.pageInMs())
        assertEquals(MotionPace.pageTweenMs(260), CmsMotionClock.pageOutMs())
        assertEquals(importMotionMs(1f), CmsMotionClock.contentMs(1f))
        assertEquals(0, CmsMotionClock.contentMs(0f))
        assertEquals(0, CmsMotionClock.pressMs(0f))
        assertEquals(0, CmsMotionClock.panelMs(0f))
        assertEquals(528, CmsMotionClock.pageInMs())
        assertEquals(429, CmsMotionClock.pageOutMs())
        val enter = text("app/src/main/res/anim/cms_player_in.xml")
        val exit = text("app/src/main/res/anim/cms_player_out.xml")
        assertTrue(enter.contains("android:duration=\"${CmsMotionClock.pageInMs()}\""))
        assertTrue(exit.contains("android:duration=\"${CmsMotionClock.pageOutMs()}\""))
        val colors = text("app/src/main/res/values/colors.xml")
        assertTrue(colors.contains(String.format("#%08X", CmsScrubber.BRASS)))
        val browse = text("app/src/main/java/com/holyvideo/app/ui/compose/CmsBrowseScreens.kt")
        assertTrue(browse.contains("GridCells.Adaptive(CmsSourceGrid.MIN_CELL_DP.dp)"))
        assertTrue(browse.contains("CmsSourceGrid.SPACING_DP"))
        assertFalse(browse.contains("GridCells.Fixed(2)"))
        assertTrue(browse.contains("headerSeed = headerSeed"))
        assertTrue(browse.contains("CmsPosterCopy.episodeBadge"))
        assertTrue(browse.contains("CmsPosterFrame"))
        assertTrue(browse.contains("CmsEpisodeChip"))
        assertTrue(browse.contains("CmsDetailGroup"))
        assertTrue(browse.contains("CmsEpisodeGrid.COLUMNS"))
        assertTrue(browse.contains("ContentScale.Crop"))
        assertTrue(browse.contains("ImeAction.Search"))
        assertTrue(browse.contains("delay(300)")) // tag-open auto-retry from 1.7.236
        assertFalse(browse.contains("spacedBy(8.dp, Alignment.CenterHorizontally)"))
        assertFalse(browse.contains("heightIn(min = 40.dp)"))
        assertTrue(browse.contains("CmsProbe.progress"))
        val shell = text("app/src/main/java/com/holyvideo/app/ui/compose/AppShell.kt")
        assertTrue(shell.contains("place.page == ShellPage.CmsSource || place.page == ShellPage.CmsDetail"))
        assertTrue(shell.contains("CatalogPageSlide"))
        assertTrue(browse.contains("CmsAuthorMark"))
        assertTrue(browse.contains("GlassMotion.transformBounds"))
        assertFalse(browse.contains("slideInHorizontally"))
        val deck = text("app/src/main/java/com/holyvideo/app/ui/compose/CmsDeck.kt")
        assertTrue(deck.contains("MotionPace.pageTweenMs(320)"))
        assertTrue(deck.contains("MotionPace.pageTweenMs(260)"))
        val channel = text("app/src/main/java/com/holyvideo/app/cms/CmsRustls.kt")
        assertTrue(channel.contains("CmsTransfer.note"))
        val transfer = text("app/src/main/java/com/holyvideo/app/cms/CmsStage.kt")
        assertTrue(transfer.contains("suppressing"))
        assertTrue(transfer.contains("suppressDepth"))
        val player = text("app/src/main/java/com/holyvideo/app/ui/compose/CmsPlayerScreen.kt")
        assertFalse(player.contains("搜视频"))
        assertTrue(player.contains("CmsScrubber"))
        assertTrue(player.contains("trackFraction"))
        assertTrue(player.contains("onDoubleTap"))
        assertFalse(player.contains("aspectRatio(16f / 9f)"))
        assertTrue(player.contains("RESIZE_MODE_FIT"))
        assertTrue(player.contains("ContentScale.Fit"))
        assertTrue(player.contains("PlayerChrome.PORTRAIT_TIME_GAP_DP"))
        assertTrue(player.contains("Alignment.BottomCenter"))
        assertTrue("portrait clock must overlay video",
            player.indexOf("CmsScrubClock(") < player.indexOf("CmsBrassSeek(") ||
                player.contains("Overlay clock on the video"))
        assertTrue(player.contains("PlayerChrome.SEEK_BAR_DP"))
        assertTrue(player.contains("PlayerChrome.elapsedShown"))
        assertTrue(player.contains("CmsHeadline.split"))
        assertTrue(player.contains("R.drawable.ic_back"))
        assertTrue(player.contains("R.drawable.ic_volume_on"))
        assertTrue(player.contains("R.drawable.ic_rotate"))
        assertTrue(player.contains("R.drawable.ic_quality"))
        assertTrue(player.contains("R.drawable.ic_lock"))
        assertFalse(player.contains("textStyles.title2"))
        assertTrue(player.contains("episodeBarLabel"))
        val fit = CmsScrubber.playbackWindow(10_000L, seekable = true, live = false)
        assertTrue(fit.seekable)
        val tall = CmsHeadline.split(availablePx = 100, titlePx = 80, episodePx = 40, gapPx = 8)
        assertEquals(52, tall.first)
        assertEquals(40, tall.second)
        val episodeWins = CmsHeadline.split(availablePx = 50, titlePx = 40, episodePx = 80, gapPx = 8)
        assertEquals(0, episodeWins.first)
        assertEquals(42, episodeWins.second)
        assertFalse(LandscapeBars.immersive(landscape = false, playerVisible = true))
        assertTrue(LandscapeBars.immersive(landscape = true, playerVisible = true))
        assertFalse(LandscapeBars.immersive(landscape = true, playerVisible = false))
        assertEquals(PlayerChrome.AUTO_HIDE_MS, LandscapeBars.hideAfterMs())
        assertTrue(player.contains("CmsWaitCue"))
        assertTrue(player.contains("CmsBrassSpinner"))
        assertTrue(player.contains("cmsBottomCard"))
        assertTrue(player.contains("CmsEpisodeWindows.ranges"))
        assertTrue(player.contains("CmsEpisodeGrid.COLUMNS"))
        assertTrue(player.contains("CmsPlayerTagCapsule"))
        assertTrue(player.contains("GroupedSurface.page"))
        assertTrue(player.contains("EpisodeResourcePagePlate"))
        assertTrue(player.contains("catalogPageGlass"))
        assertTrue(player.contains("Color.White.copy(alpha = 0.06f)"))
        assertTrue(player.contains("border(1.5.dp, accentBorder"))
        val episodeSheet = player.substring(
            player.indexOf("private fun CmsEpisodeSheet("),
            player.indexOf("private fun CmsQualitySheet("),
        )
        assertFalse(episodeSheet.contains("FlowRow"))
        assertTrue(episodeSheet.contains("CmsEpisodeWindows"))
        assertTrue(episodeSheet.contains("EpisodeResourcePagePlate"))
        assertTrue(episodeSheet.contains("CatalogWash"))
        assertFalse(episodeSheet.contains("showAll"))
        assertFalse(episodeSheet.contains("全部 \${"))
        assertFalse(episodeSheet.contains("navigationBarsPadding"))
        assertTrue(episodeSheet.contains("matchParentSize"))
        assertTrue(episodeSheet.contains("CmsEpisodeCloseButton"))
        val browseScreen = browse.substring(
            browse.indexOf("fun CmsSourceScreen("),
            browse.indexOf("private fun sourceActionEnabled("),
        )
        assertFalse(browseScreen.contains("Spacer(Modifier.height(20.dp))"))
        val layout = text("app/src/main/java/com/holyvideo/app/ui/compose/HolyLayout.kt")
        assertTrue(layout.contains("glassHeader && contentBleed -> Modifier.imePadding()"))
        val feed = text("app/src/main/java/com/holyvideo/app/ui/FeedActivity.kt")
        assertTrue(feed.contains("SystemBarStyle.auto"))
        assertTrue(feed.contains("navigationBarStyle = SystemBarStyle.auto"))
        assertTrue(feed.contains("android.graphics.Color.TRANSPARENT"))
        assertTrue(player.contains("CmsIconChip"))
        assertTrue(player.contains("CmsPageCover.shown"))
        assertFalse(player.contains("topStart = 20.dp"))
        assertFalse(browse.contains("topStart = 20.dp"))
        assertTrue(browse.contains("CmsSheetChrome.RADIUS_DP"))
        assertEquals(20, CmsSheetChrome.RADIUS_DP)
        assertEquals(16, CmsSheetChrome.MARGIN_DP)
        assertEquals(44, CmsLandscapeBarMetrics.CONTROL_DP)
        assertEquals(10, CmsLandscapeBarMetrics.GAP_DP)
        assertTrue(CmsPageCover.shown(showPoster = true, position = 0, settled = 0))
        assertFalse(CmsPageCover.shown(showPoster = false, position = 2, settled = 2))
        assertFalse(CmsPageCover.shown(showPoster = false, position = 1, settled = 2))
        assertEquals(CmsTap.Chrome, CmsPlayerGestures.tap(1))
        assertEquals(CmsTap.Playback, CmsPlayerGestures.tap(2))
        assertTrue(CmsVideoTouch.claimsStream())
        assertTrue(player.contains("CmsVideoTouch.claimsStream()"))
        assertTrue(player.contains("notifyItemRangeChanged(0, pages.itemCount, CmsEpisodePageAdapter.COVER)"))
        assertTrue(player.contains("videoSurfaceView"))
        val model = text("app/src/main/java/com/holyvideo/app/cms/CmsPlayerViewModel.kt")
        assertTrue(model.contains("CmsOpeningSpeed.sessionStart()"))
        assertTrue(model.contains("settings.copy(speed = opening)"))
        assertTrue(model.contains("CmsOpeningSpeed.withinSession"))
        assertFalse(model.contains("publish(loaded, settings.speed)"))
        val saved = com.holyvideo.app.catalog.PlayerSettings(speed = 2f)
        assertEquals(1f, CmsOpeningSpeed.sessionStart())
        assertEquals(2f, saved.speed)
        assertEquals(1.5f, CmsOpeningSpeed.withinSession(1.5f))
        assertEquals(2f, CmsOpeningSpeed.withinSession(2f))
    }

    private fun text(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val current = dir ?: return@repeat
            val found = File(current, relative)
            if (found.isFile) return found.readText()
            dir = current.parentFile
        }
        error("$relative not found")
    }

    @Test
    fun openingDimsImmediatelyButSpinnerWaits() {
        assertTrue(CmsWaitCue.dimImmediate(CmsWait.Opening))
        assertFalse(CmsWaitCue.visible(CmsWait.Opening, elapsedMs = 0L))
        assertTrue(CmsWaitCue.visible(CmsWait.Opening, elapsedMs = CmsWaitCue.WAIT_GRACE_MS))
        assertEquals(CmsWait.Opening, CmsWaitCue.next(CmsWait.Off, CmsWaitEvent.Open))
        assertEquals(CmsWait.Off, CmsWaitCue.next(CmsWait.Opening, CmsWaitEvent.Playing))
    }

    @Test
    fun bufferingKeepsOpeningUntilPlaying() {
        assertEquals(CmsWait.Opening, CmsWaitCue.next(CmsWait.Opening, CmsWaitEvent.Buffer))
        assertEquals(CmsWait.Buffering, CmsWaitCue.next(CmsWait.Off, CmsWaitEvent.Buffer))
        assertFalse(CmsWaitCue.visible(CmsWait.Buffering, elapsedMs = 0L))
        assertTrue(CmsWaitCue.visible(CmsWait.Buffering, elapsedMs = CmsWaitCue.WAIT_GRACE_MS))
    }


    @Test
    fun episodeAttachAffectedCoversSettledAndStandbyOnly() {
        assertEquals(
            listOf(2, 3, 1),
            CmsEpisodeAttach.affected(prevSettled = 2, settled = 3, prevStandby = 3, standby = 1),
        )
        assertEquals(
            listOf(5),
            CmsEpisodeAttach.affected(prevSettled = 5, settled = 5, prevStandby = -1, standby = -1),
        )
        assertTrue(CmsEpisodeAttach.affected(-1, -1, -1, -1).isEmpty())
    }

    @Test
    fun frontSyncWaitsForProgrammaticPagerJump() {
        // Auto-next: episodeIndex already advanced, pager still on the old page.
        assertFalse(
            CmsEpisodeAttach.canSyncFront(
                pagerIdle = true,
                freezeAttachments = false,
                pagerItem = 7,
                episodeIndex = 8,
            ),
        )
        // After the jump lands on the new episode, frontSlot may sync.
        assertTrue(
            CmsEpisodeAttach.canSyncFront(
                pagerIdle = true,
                freezeAttachments = false,
                pagerItem = 8,
                episodeIndex = 8,
            ),
        )
        // Manual swipe keeps attachments frozen until idle.
        assertFalse(
            CmsEpisodeAttach.canSyncFront(
                pagerIdle = true,
                freezeAttachments = true,
                pagerItem = 8,
                episodeIndex = 8,
            ),
        )
        assertFalse(
            CmsEpisodeAttach.canSyncFront(
                pagerIdle = false,
                freezeAttachments = false,
                pagerItem = 8,
                episodeIndex = 8,
            ),
        )
    }

    @Test
    fun seekWaitClearsAfterTwoAdvances() {
        var tracker = CmsSeekWait.arm()
        var clear = false
        var pair = CmsSeekWait.onSample(tracker, 1_000L, active = true, paused = false, seeking = false, ended = false)
        tracker = pair.first!!
        assertFalse(pair.second)
        pair = CmsSeekWait.onSample(tracker, 1_060L, active = true, paused = false, seeking = false, ended = false)
        tracker = pair.first!!
        assertFalse(pair.second)
        pair = CmsSeekWait.onSample(tracker, 1_120L, active = true, paused = false, seeking = false, ended = false)
        assertTrue(pair.second)
        assertNull(pair.first)
    }

    @Test
    fun homePreviewGateLoadsNearbyRailsOnly() {
        assertEquals(setOf(0, 1), CmsHomePreviewGate.want(5, firstRail = -1, lastRail = -1))
        assertEquals(setOf(0, 1, 2, 3), CmsHomePreviewGate.want(5, firstRail = 2, lastRail = 2))
        assertEquals(setOf(0, 1), CmsHomePreviewGate.want(2, firstRail = 0, lastRail = 1))
    }

}
