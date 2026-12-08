package com.supernova.launcher.ui

import android.app.Activity
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.ui.theme.Styles
import com.supernova.launcher.ui.theme.SurfaceId

/**
 * Places the launcher-owned search pill above Google's TYPE_APPLICATION_PANEL.
 * TYPE_APPLICATION_SUB_PANEL is attached to the activity window and needs no
 * SYSTEM_ALERT_WINDOW permission.
 */
class GoogleDiscoverSearchPanel(
    private val activity: Activity,
    private val onTap: () -> Unit
) {
    private val windowManager = activity.getSystemService(WindowManager::class.java)
    private var container: FrameLayout? = null
    private var searchBar: SearchBarView? = null
    private var attached = false
    private var loggedAttachAttempt = false
    private var appliedTopInset = Int.MIN_VALUE

    fun update(prefs: LauncherPrefs, progress: Float, topInset: Int) {
        Log.i(TAG, "Update requested: enabled=${prefs.googleDiscoverEnabled} " +
            "searchEnabled=${prefs.googleDiscoverSearchEnabled} progress=$progress attached=$attached")
        if (!prefs.googleDiscoverEnabled || !prefs.googleDiscoverSearchEnabled || progress <= 0f) {
            Log.i(TAG, "Hide condition: enabled=${prefs.googleDiscoverEnabled} " +
                "searchEnabled=${prefs.googleDiscoverSearchEnabled} progress=$progress")
            hide()
            return
        }

        val root = ensureView()
        val bar = searchBar ?: return
        if (!attached && !loggedAttachAttempt) {
            loggedAttachAttempt = true
            Log.i(TAG, "Showing requested: progress=$progress topInset=$topInset")
        }
        bar.apply(
            SearchBarConfig.decode(prefs.searchBarConfig).desktop.copy(chips = emptyList()),
            Styles.resolve(activity, prefs).of(SurfaceId.SEARCH_BAR)
        )
        bar.alpha = progress.coerceIn(0f, 1f)

        if (!attached) {
            val token = activity.window.decorView.windowToken
            if (token == null) {
                Log.w(TAG, "Cannot attach panel: launcher window token is null")
                return
            }
            Log.i(
                TAG,
                "Attaching panel: token=${System.identityHashCode(token)} " +
                    "rootAttached=${activity.window.decorView.isAttachedToWindow}"
            )
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                dp(56),
                WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                this.token = token
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = topInset
                packageName = activity.packageName
                setTitle("SupernovaDiscoverSearch")
            }
            try {
                windowManager.addView(root, params)
                attached = true
                appliedTopInset = topInset
                Log.i(TAG, "Panel attached successfully")
            } catch (error: RuntimeException) {
                Log.w(TAG, "Unable to attach Discover search panel", error)
            }
        } else if (appliedTopInset != topInset) {
            val params = root.layoutParams as? WindowManager.LayoutParams ?: return
            params.y = topInset
            runCatching { windowManager.updateViewLayout(root, params) }
                .onFailure { Log.w(TAG, "Unable to update Discover search panel position", it) }
            appliedTopInset = topInset
        }
    }

    fun hide() {
        Log.i(TAG, "Hide invoked: attached=$attached")
        val root = container ?: return
        if (attached) {
            runCatching { windowManager.removeView(root) }
                .onFailure { Log.w(TAG, "Unable to remove Discover search panel", it) }
        }
        if (attached) Log.i(TAG, "Panel hidden")
        attached = false
        loggedAttachAttempt = false
        appliedTopInset = Int.MIN_VALUE
    }

    private fun ensureView(): FrameLayout {
        container?.let { return it }
        val margin = dp(16)
        val bar = SearchBarView(activity).apply {
            onTap = this@GoogleDiscoverSearchPanel.onTap
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val frame = FrameLayout(activity).apply {
            clipChildren = false
            clipToPadding = false
            addView(
                bar,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    dp(48),
                    Gravity.CENTER
                ).apply {
                    leftMargin = margin
                    rightMargin = margin
                }
            )
        }
        searchBar = bar
        container = frame
        return frame
    }

    private fun dp(value: Int): Int =
        (value * activity.resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val TAG = "DiscoverSearchPanel"
    }
}
