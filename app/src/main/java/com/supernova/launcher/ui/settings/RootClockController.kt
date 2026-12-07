package com.supernova.launcher.ui.settings

import android.content.Context
import android.util.Log
import com.supernova.launcher.data.LauncherPreferences
import com.supernova.launcher.data.Pref
import com.supernova.launcher.data.RootClockMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the clock's desired state for the lifetime of the app process.
 *
 * The preference store is authoritative. Activity callbacks only report which
 * launcher surface is currently visible; they never replace the saved mode.
 */
internal class RootClockController(
    context: Context,
    private val preferences: LauncherPreferences,
    scope: CoroutineScope
) {
    private val logTag = context.applicationContext.packageName

    private data class LauncherState(
        val active: Boolean = false,
        val homeSurface: Boolean = false
    )

    private val launcherState = java.util.concurrent.atomic.AtomicReference(LauncherState())
    private val launcherStateInitialized = java.util.concurrent.atomic.AtomicBoolean(false)
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val blockedMode = java.util.concurrent.atomic.AtomicReference<RootClockMode?>(null)
    private val internalNoHideReset = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        scope.launch {
            var previousMode: RootClockMode? = null
            preferences.flow.map { it.rootClockMode }.distinctUntilChanged().collect { mode ->
                if (previousMode == null) {
                    previousMode = mode
                    return@collect
                }
                previousMode = mode
                if (internalNoHideReset.compareAndSet(true, false)) return@collect
                blockedMode.set(null)
                requests.trySend(Unit)
            }
        }

        scope.launch {
            for (ignored in requests) {
                val prefs = runCatching { preferences.flow.first() }.getOrNull()
                if (prefs == null) {
                    Log.w(logTag, "Unable to read root clock preferences")
                    continue
                }

                val mode = prefs.rootClockMode
                if (blockedMode.get() == mode) continue

                val owned = runCatching { preferences.rootClockEntryOwned() }.getOrDefault(false)
                val needsRoot = mode != RootClockMode.NO_HIDE || owned
                val rootAvailable = !needsRoot || withContext(Dispatchers.IO) { RootStatusBarClock.hasRoot() }
                if (!rootAvailable) {
                    blockedMode.set(mode)
                    if (mode != RootClockMode.NO_HIDE) {
                        internalNoHideReset.set(true)
                        val reset = runCatching {
                            preferences.set(Pref.rootClockMode, RootClockMode.NO_HIDE)
                        }.isSuccess
                        if (reset) {
                            blockedMode.set(RootClockMode.NO_HIDE)
                        } else {
                            internalNoHideReset.set(false)
                            blockedMode.set(mode)
                        }
                        Log.w(logTag, "Root is unavailable; clock mode was reset to NO_HIDE")
                    } else {
                        Log.w(logTag, "Root is unavailable; the clock restore is deferred")
                    }
                    continue
                }

                val state = launcherState.get()
                val target = shouldHideRootClock(mode, state.active, state.homeSurface)
                val succeeded = runCatching {
                    withContext(Dispatchers.IO) {
                        RootStatusBarClock.setHidden(target, preferences)
                    }
                }.getOrElse { error ->
                    Log.w(logTag, "Root clock reconciliation failed", error)
                    false
                }

                val latestMode = runCatching { preferences.flow.first().rootClockMode }.getOrNull()
                if (!succeeded && latestMode == mode) {
                    blockedMode.compareAndSet(null, mode)
                    Log.w(
                        logTag,
                        "Root clock reconciliation failed; further attempts are paused " +
                            "until the clock mode changes (mode=$mode)"
                    )
                }

                val stillCurrent = latestMode == mode && launcherState.get() == state
                if (!stillCurrent) requests.trySend(Unit)
            }
        }
    }

    fun updateLauncherState(active: Boolean, homeSurface: Boolean) {
        val next = LauncherState(active, homeSurface)
        val previous = launcherState.getAndSet(next)
        if (!launcherStateInitialized.getAndSet(true)) return
        if (previous != next) requests.trySend(Unit)
    }

    // The first lifecycle report initializes state without requesting root.
    // Later surface changes reconcile only an already-selected clock mode.
    fun reapply() = Unit
}
