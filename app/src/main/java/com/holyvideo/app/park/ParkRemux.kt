package com.holyvideo.app.park

/**
 * A single MPEG-TS resource is remuxed to MP4 before the player sees it.
 * A long HLS playlist stays transport-stream segments: Media3 plays those,
 * and rewriting every segment into its own MP4 would drop the init map.
 */
object ParkRemux {
    const val LONG_PLAYLIST = 120

    fun singleTransportStream(format: String, url: String, segmentCount: Int): Boolean {
        if (segmentCount != 1) return false
        val path = url.substringBefore('?').lowercase()
        return format == "ts" || format == "mpegts" || path.endsWith(".ts")
    }

    fun longTransportPlaylist(segmentCount: Int, sampleUrl: String): Boolean {
        return segmentCount > LONG_PLAYLIST && sampleUrl.substringBefore('?').lowercase().endsWith(".ts")
    }
}
