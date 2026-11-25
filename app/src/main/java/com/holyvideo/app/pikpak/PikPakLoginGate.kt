package com.holyvideo.app.pikpak

/**
 * One password sign-in at a time. A second tap keeps the request that is
 * already running instead of starting another.
 */
class PikPakLoginGate {
    private val lock = Any()
    private var running = false

    fun tryStart(): Boolean = synchronized(lock) {
        if (running) return false
        running = true
        true
    }

    fun finish() = synchronized(lock) {
        running = false
    }

    fun isRunning(): Boolean = synchronized(lock) { running }
}
