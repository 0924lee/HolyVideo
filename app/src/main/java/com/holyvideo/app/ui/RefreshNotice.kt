package com.holyvideo.app.ui

/**
 * Temporary text under the resources title.
 *
 * The line stays while that tab is showing, including the import subpage.
 * Leaving for playback or settings clears a finished line. A refresh that is
 * still running is not cancelled and keeps its progress, so coming back
 * mid-update still shows it. A run that finishes while the tab is hidden
 * does not write the summary back. A newer run ignores the older finish.
 */
internal class RefreshNotice {
    private var generation = 0
    private var visible = true
    private var refreshing = false
    private var text = ""

    fun snapshot(): Pair<Boolean, String> = synchronized(this) { refreshing to text }

    /** @return true when the stored line changed */
    fun setVisible(showing: Boolean): Boolean = synchronized(this) {
        visible = showing
        if (!showing && !refreshing && text.isNotEmpty()) {
            text = ""
            true
        } else {
            false
        }
    }

    fun begin(): Int = synchronized(this) {
        generation += 1
        refreshing = true
        text = CONFIRMING
        generation
    }

    fun progress(gen: Int, line: String) {
        synchronized(this) {
            if (gen != generation || !refreshing) return
            text = line
        }
    }

    /** A finished line. Stored only while the resources tab is on screen. */
    fun result(gen: Int, line: String) {
        synchronized(this) {
            if (gen != generation) return
            text = if (visible) line else ""
        }
    }

    fun finish(gen: Int, summary: String) {
        synchronized(this) {
            if (gen != generation) return
            refreshing = false
            text = if (visible) summary else ""
        }
    }

    /** The run ended. Keeps a result that was already stored for a visible tab. */
    fun idle(gen: Int) {
        synchronized(this) {
            if (gen != generation) return
            refreshing = false
            if (!visible) text = ""
        }
    }

    companion object {
        const val CONFIRMING = "正在确认来源"
    }
}
