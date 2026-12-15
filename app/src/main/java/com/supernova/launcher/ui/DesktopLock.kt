package com.supernova.launcher.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import com.supernova.launcher.R
import com.supernova.launcher.data.LauncherPrefs

// The saved lock remains on. This short-lived exception exists only in memory.
object DesktopLock {
    private const val MS_PER_MINUTE = 60_000L
    private const val DEFAULT_INACTIVITY_TIMEOUT_MS = 5 * MS_PER_MINUTE
    private const val DEFAULT_MAX_UNLOCK_MS = 15 * MS_PER_MINUTE

    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var lastInteractionAt = 0L
    private var inactivityPausedAt = 0L
    private var inactivityTimeoutMs = DEFAULT_INACTIVITY_TIMEOUT_MS
    private var maxUnlockMs = DEFAULT_MAX_UNLOCK_MS
    private var onExpired: (() -> Unit)? = null

    private val expiry: Runnable = Runnable {
        if (startedAt == 0L) return@Runnable
        val now = SystemClock.elapsedRealtime()
        val maximumDeadline = startedAt + maxUnlockMs
        val deadline = if (inactivityPausedAt != 0L) {
            maximumDeadline
        } else {
            minOf(lastInteractionAt + inactivityTimeoutMs, maximumDeadline)
        }
        val remaining = deadline - now
        if (remaining > 0L) {
            handler.postDelayed(expiry, remaining)
        } else {
            val callback = onExpired
            clear()
            callback?.invoke()
        }
    }

    fun isLocked(prefs: LauncherPrefs): Boolean =
        prefs.desktopLocked && startedAt == 0L

    fun unlockTemporarily(prefs: LauncherPrefs, onExpired: () -> Unit) {
        clear()
        inactivityTimeoutMs = prefs.desktopUnlockIdleMinutes * MS_PER_MINUTE
        maxUnlockMs = prefs.desktopUnlockMaxMinutes * MS_PER_MINUTE
        val now = SystemClock.elapsedRealtime()
        startedAt = now
        lastInteractionAt = now
        this.onExpired = onExpired
        scheduleExpiry()
    }

    fun setOnExpired(callback: (() -> Unit)?) {
        if (startedAt != 0L) onExpired = callback
    }

    fun onInteraction() {
        if (startedAt == 0L || inactivityPausedAt != 0L) return
        lastInteractionAt = SystemClock.elapsedRealtime()
        scheduleExpiry()
    }

    // External widget permission and configuration screens pause inactivity.
    // The absolute maximum-unlock deadline continues to run.
    fun pauseInactivity() {
        if (startedAt == 0L || inactivityPausedAt != 0L) return
        inactivityPausedAt = SystemClock.elapsedRealtime()
        scheduleExpiry()
    }

    fun resumeInactivity() {
        if (startedAt == 0L || inactivityPausedAt == 0L) return
        val now = SystemClock.elapsedRealtime()
        lastInteractionAt += now - inactivityPausedAt
        inactivityPausedAt = 0L
        scheduleExpiry()
    }

    fun lockNow() {
        clear()
    }

    fun clear() {
        handler.removeCallbacks(expiry)
        startedAt = 0L
        lastInteractionAt = 0L
        inactivityPausedAt = 0L
        onExpired = null
    }

    private fun scheduleExpiry() {
        handler.removeCallbacks(expiry)
        if (startedAt == 0L) return
        val maximumDeadline = startedAt + maxUnlockMs
        val deadline = if (inactivityPausedAt != 0L) {
            maximumDeadline
        } else {
            minOf(lastInteractionAt + inactivityTimeoutMs, maximumDeadline)
        }
        handler.postDelayed(expiry, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    }

    fun refused(context: Context, viewModel: LauncherViewModel): Boolean {
        if (!isLocked(viewModel.state.value.prefs)) return false
        Toast.makeText(context, R.string.desktop_locked_toast, Toast.LENGTH_SHORT).show()
        return true
    }
}
