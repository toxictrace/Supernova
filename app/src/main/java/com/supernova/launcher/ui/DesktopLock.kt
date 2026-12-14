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
    private const val INACTIVITY_TIMEOUT_MS = 5 * 60 * 1000L
    private const val MAX_UNLOCK_MS = 15 * 60 * 1000L

    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var lastInteractionAt = 0L
    private var onExpired: (() -> Unit)? = null

    private val expiry: Runnable = Runnable {
        val now = SystemClock.elapsedRealtime()
        val deadline = minOf(lastInteractionAt + INACTIVITY_TIMEOUT_MS, startedAt + MAX_UNLOCK_MS)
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

    fun unlockTemporarily(onExpired: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        startedAt = now
        lastInteractionAt = now
        this.onExpired = onExpired
        scheduleExpiry()
    }

    // Every touch in the launcher counts as activity during the temporary unlock.
    fun onInteraction() {
        if (startedAt == 0L) return
        lastInteractionAt = SystemClock.elapsedRealtime()
        scheduleExpiry()
    }

    fun lockNow() {
        clear()
    }

    fun clear() {
        handler.removeCallbacks(expiry)
        startedAt = 0L
        lastInteractionAt = 0L
        onExpired = null
    }

    private fun scheduleExpiry() {
        handler.removeCallbacks(expiry)
        val deadline = minOf(lastInteractionAt + INACTIVITY_TIMEOUT_MS, startedAt + MAX_UNLOCK_MS)
        handler.postDelayed(expiry, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    }

    // True, with the "locked" message, when the layout is locked.
    fun refused(context: Context, viewModel: LauncherViewModel): Boolean {
        if (!isLocked(viewModel.state.value.prefs)) return false
        Toast.makeText(context, R.string.desktop_locked_toast, Toast.LENGTH_SHORT).show()
        return true
    }
}
