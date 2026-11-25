package com.holyvideo.app.pikpak

import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * One folder import at a time. [allow] does not look at any other job, so a
 * finished folder listing cannot make a new import look cancelled.
 */
class PikPakImportRun {
    private val token = AtomicReference<String?>(null)
    private val cancelled = AtomicBoolean(false)

    fun tryStart(): String? {
        val next = UUID.randomUUID().toString()
        if (!token.compareAndSet(null, next)) return null
        cancelled.set(false)
        return next
    }

    fun allow(token: String): Boolean = this.token.get() == token && !cancelled.get()

    fun running(): Boolean = token.get() != null && !cancelled.get()

    fun cancel() {
        if (token.get() != null) cancelled.set(true)
    }

    fun finish(token: String) {
        if (this.token.compareAndSet(token, null)) cancelled.set(false)
    }
}
