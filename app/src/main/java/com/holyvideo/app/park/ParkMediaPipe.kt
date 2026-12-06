package com.holyvideo.app.park

internal interface ParkMediaPipe {
    suspend fun bytes(url: String, maxBytes: Int): ParkFetched
    fun close()
}
