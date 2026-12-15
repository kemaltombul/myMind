package com.mymind.app.wallpaper

import android.os.SystemClock

class WallpaperAdvancePolicy(
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private var lastAdvanceAtMs: Long? = null

    @Synchronized
    fun shouldAdvanceOnScreenOff(): Boolean {
        return tryConsumeDebounce()
    }

    @Synchronized
    fun shouldAdvanceOnVisibilityChange(visible: Boolean, isInteractive: Boolean): Boolean {
        if (visible || isInteractive) {
            return false
        }
        return tryConsumeDebounce()
    }

    @Synchronized
    fun reset() {
        lastAdvanceAtMs = null
    }

    private fun tryConsumeDebounce(): Boolean {
        val now = nowMs()
        val last = lastAdvanceAtMs
        if (last != null && now >= last && (now - last) < debounceMs) {
            return false
        }
        lastAdvanceAtMs = now
        return true
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 2_000L
    }
}
