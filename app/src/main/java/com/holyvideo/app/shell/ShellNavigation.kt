package com.holyvideo.app.shell

/**
 * Which main tab is showing, and whether a subpage covers it.
 * The player view stays attached; this only decides what is drawn above it.
 */
enum class MainTab { Play, Resources, Settings }

enum class ShellPage { Root, Theme }

data class ShellPlace(
    val tab: MainTab = MainTab.Play,
    val page: ShellPage = ShellPage.Root,
)

object ShellNavigation {
    val tabs: List<MainTab> = listOf(MainTab.Play, MainTab.Resources, MainTab.Settings)

    fun label(tab: MainTab): String = when (tab) {
        MainTab.Play -> "播放"
        MainTab.Resources -> "资源"
        MainTab.Settings -> "设置"
    }

    fun select(tab: MainTab): ShellPlace = ShellPlace(tab, ShellPage.Root)

    fun openTheme(): ShellPlace = ShellPlace(MainTab.Settings, ShellPage.Theme)

    /**
     * Subpages return to their parent. Resources and settings return to playback.
     * Playback itself is the root, so the activity can finish.
     */
    fun back(place: ShellPlace): ShellPlace? = when {
        place.page != ShellPage.Root -> place.copy(page = ShellPage.Root)
        place.tab != MainTab.Play -> ShellPlace(MainTab.Play)
        else -> null
    }

    fun showBar(
        place: ShellPlace,
        landscape: Boolean,
        chromeVisible: Boolean,
        keyboardOpen: Boolean,
    ): Boolean {
        if (landscape || keyboardOpen) return false
        if (place.page != ShellPage.Root) return false
        if (place.tab == MainTab.Play && !chromeVisible) return false
        return true
    }

    /**
     * Seek bar and the side rail use this as their bottom inset.
     * A visible playback bar already includes the system nav padding, so it
     * replaces that inset instead of being added twice.
     */
    fun playbackBottomInset(systemBottomPx: Int, barHeightPx: Int, barCoversPlayback: Boolean): Int {
        return if (barCoversPlayback && barHeightPx > 0) barHeightPx else systemBottomPx.coerceAtLeast(0)
    }

    fun barCoversPlayback(place: ShellPlace, barVisible: Boolean): Boolean {
        return barVisible && place.tab == MainTab.Play
    }

    /** Content under the bar, in px, after the page has already padded for the system nav. */
    fun pageExtraBottomPx(systemBottomPx: Int, barHeightPx: Int, barVisible: Boolean): Int {
        if (!barVisible || barHeightPx <= 0) return 0
        return (barHeightPx - systemBottomPx.coerceAtLeast(0)).coerceAtLeast(0)
    }
}

/**
 * Floating capsule insets. The page stays full-bleed behind the bar so blur
 * can sample real content; these gaps are what make the capsule read as floating.
 */
object FloatingBarSpec {
    const val SIDE_DP = 28
    const val CAPSULE_DP = 64
    const val BOTTOM_GAP_DP = 8
    const val BOTTOM_GAP_WITHOUT_NAV_DP = 28

    fun bottomGapDp(navigationInsetDp: Int): Int {
        return if (navigationInsetDp > 0) BOTTOM_GAP_DP else BOTTOM_GAP_WITHOUT_NAV_DP
    }
}

/**
 * Leaving the playback tab pauses. Coming back resumes only when this tab
 * change was what paused, and the user had not already paused.
 */
object TabPlayback {
    fun pauseForTab(userPaused: Boolean): Boolean = !userPaused

    fun shouldResume(userPaused: Boolean, pausedByTab: Boolean): Boolean = pausedByTab && !userPaused
}
