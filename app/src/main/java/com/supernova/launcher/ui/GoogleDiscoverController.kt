package com.supernova.launcher.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.util.Log
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.supernova.googlecompanion.bridge.IDiscoverBridge
import com.supernova.googlecompanion.bridge.IDiscoverBridgeCallback
import com.google.android.libraries.launcherclient.ILauncherOverlay
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback
import kotlin.math.abs

/**
 * Connects through the companion Binder bridge and forwards a rightward swipe.
 *
 * Google App's launcher-overlay protocol is private. The companion uses its own
 * package identity when binding to Google App, then forwards the original Binder.
 */
class GoogleDiscoverController(
    private val activity: Activity,
    private val onOverlayVisibilityChanged: (Boolean) -> Unit = {},
    private val onFallbackProgress: (Float) -> Unit = {},
    private val onFallbackFinished: (Intent?) -> Unit = { intent ->
        if (intent != null) activity.startActivity(intent)
    }
) {

    enum class TouchResult { PASS, TAKE_OVER, CONSUMED }

    private var enabled = false
    private var mode = "COMPANION"
    private var providerPackage = GOOGLE_PACKAGE
    private var fallbackSwipe = false
    private var fallbackProgress = 0f
    private var started = false
    private var resumed = false
    private var destroyed = false
    private var directBound = false
    private var bridgeBound = false
    private var companionInstalled = companionPackageInstalled()
    private var attached = false
    private var windowAttached = false
    private var bridge: IDiscoverBridge? = null
    private var overlay: ILauncherOverlay? = null
    private var apiVersion = 1
    private val reconnectHandler = Handler(Looper.getMainLooper())
    private var reconnectAttempt = 0
    private val bridgeResponseTimeout = Runnable {
        if (enabled && started && !destroyed && bridgeBound && overlay == null) {
            Log.w(TAG, "Google overlay response timed out; restarting companion binding")
            bindingFailed(
                "Google overlay response timed out",
                ComponentName(BRIDGE_PACKAGE, "DiscoverBridgeService")
            )
        }
    }
    private val reconnectRunnable = Runnable {
        if (enabled && started && !destroyed && !directBound && !bridgeBound) {
            Log.i(TAG, "Retrying Discover bridge connection")
            connect()
        }
    }

    private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
    private var tracking = false
    private var scrolling = false
    private var discoverVisible = false
    private var remoteOverlayWasOpen = false
    private var downX = 0f
    private var downY = 0f

    private val callback = object : ILauncherOverlayCallback.Stub() {
        override fun overlayScrollChanged(progress: Float) {
            Log.i(TAG, "Remote overlay progress=$progress")
            activity.runOnUiThread {
                if (progress > 0f) {
                    remoteOverlayWasOpen = true
                    setDiscoverVisible(true, "remote overlay progress")
                } else if (!scrolling && (remoteOverlayWasOpen || discoverVisible)) {
                    remoteOverlayWasOpen = false
                    setDiscoverVisible(false, "remote overlay closed")
                }
            }
        }

        override fun overlayStatusChanged(status: Int) {
            Log.i(TAG, "Google overlay status=$status")
        }
    }

    private val directConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            activity.runOnUiThread {
                if (destroyed || !enabled) {
                    releaseDirectConnection()
                    return@runOnUiThread
                }
                overlay = ILauncherOverlay.Stub.asInterface(service)
                windowAttached = false
                attachWindow()
                updateActivityState()
                Log.i(TAG, "Connected directly to Google overlay service")
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            activity.runOnUiThread {
                Log.w(TAG, "Selected Ultimate feed service disconnected")
                handleDirectServiceUnavailable("direct service disconnected", name)
            }
        }

        override fun onBindingDied(name: ComponentName) {
            activity.runOnUiThread {
                handleDirectServiceUnavailable("direct binding died", name)
            }
        }

        override fun onNullBinding(name: ComponentName) {
            activity.runOnUiThread {
                handleDirectServiceUnavailable("direct service returned null binding", name)
            }
        }
    }

    private val bridgeCallback = object : IDiscoverBridgeCallback.Stub() {
        override fun onServiceConnected(name: ComponentName, service: IBinder, version: Int) {
            activity.runOnUiThread {
                if (destroyed || !enabled) return@runOnUiThread
                reconnectHandler.removeCallbacks(bridgeResponseTimeout)
                apiVersion = version
                Log.i(TAG, "Bridge delivered Google overlay Binder: apiVersion=$apiVersion")
                overlay = ILauncherOverlay.Stub.asInterface(service)
                windowAttached = false
                attachWindow()
                updateActivityState()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            activity.runOnUiThread {
                finishScroll()
                remoteOverlayWasOpen = false
                setDiscoverVisible(false, "overlay disconnected")
                overlay = null
                windowAttached = false
                Log.w(TAG, "Google overlay disconnected through bridge")
                reconnectHandler.removeCallbacks(bridgeResponseTimeout)
                reconnectHandler.postDelayed(bridgeResponseTimeout, BRIDGE_RESPONSE_TIMEOUT_MS)
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            activity.runOnUiThread {
                reconnectHandler.removeCallbacks(reconnectRunnable)
                reconnectAttempt = 0
                bridge = IDiscoverBridge.Stub.asInterface(service)
                try {
                    bridge?.bindService(
                        bridgeCallback,
                        Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
                    )
                    reconnectHandler.removeCallbacks(bridgeResponseTimeout)
                    reconnectHandler.postDelayed(bridgeResponseTimeout, BRIDGE_RESPONSE_TIMEOUT_MS)
                    Log.i(TAG, "Connected to Discover bridge service")
                } catch (error: RemoteException) {
                    Log.w(TAG, "Unable to request Google overlay through bridge", error)
                    bindingFailed("bridge request failed", name)
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            activity.runOnUiThread {
                finishScroll()
                remoteOverlayWasOpen = false
                setDiscoverVisible(false, "overlay disconnected")
                bridge = null
                overlay = null
                windowAttached = false
                Log.w(TAG, "Discover bridge process disconnected; restarting binding")
                releaseBridgeConnection()
                scheduleReconnect("bridge process disconnected")
            }
        }

        override fun onBindingDied(name: ComponentName) {
            activity.runOnUiThread { bindingFailed("bridge binding died", name) }
        }

        override fun onNullBinding(name: ComponentName) {
            activity.runOnUiThread { bindingFailed("bridge returned null binding", name) }
        }
    }

    fun setEnabled(value: Boolean) = setConfiguration(value, mode, providerPackage)

    fun setConfiguration(value: Boolean, selectedMode: String, selectedProvider: String) {
        if (destroyed) return
        val nextMode = selectedMode.takeIf { it == "ULTIMATE" } ?: "COMPANION"
        val nextProvider = selectedProvider.takeIf { it.isNotBlank() } ?: GOOGLE_PACKAGE
        if (enabled == value && mode == nextMode && providerPackage == nextProvider) return
        val shouldReconnect = started && value
        disconnect()
        enabled = value
        mode = nextMode
        providerPackage = nextProvider
        reconnectAttempt = 0
        if (shouldReconnect) connect()
    }

    fun onStart() {
        if (destroyed) return
        started = true
        attached = attached || activity.window.decorView.isAttachedToWindow
        if (enabled) connect()
        updateActivityState()
    }

    fun onResume() {
        if (destroyed) return
        resumed = true
        // Returning to the launcher means Discover has been dismissed.
        // Do not wait for Google's asynchronous progress callback to hide UI.
        remoteOverlayWasOpen = false
        setDiscoverVisible(false, "launcher resumed")

        if (mode != "ULTIMATE") {
            val installedNow = companionPackageInstalled()
            if (installedNow != companionInstalled) {
                companionInstalled = installedNow
                if (!installedNow) {
                    disconnect()
                    Log.i(TAG, "Google Companion was removed")
                } else {
                    Log.i(TAG, "Google Companion was installed; retrying bridge connection")
                }
            }
        }

        if (enabled && started && !directBound && !bridgeBound) {
            reconnectHandler.removeCallbacks(reconnectRunnable)
            connect()
        }
        updateActivityState()
    }

    fun onPause() {
        resumed = false
        // The launcher may pause while Google Discover is opening or visible.
        // Keep the active swipe alive until Google reports that it has closed.
        Log.i(TAG, "Lifecycle pause: preserving Discover visibility")
        updateActivityState()
    }

    fun onStop() {
        if (scrolling || remoteOverlayWasOpen) {
            Log.i(TAG, "Lifecycle stop: preserving active Discover overlay")
            return
        }
        started = false
        resumed = false
        updateActivityState()
        disconnect()
    }

    fun onDestroy() {
        destroyed = true
        enabled = false
        disconnect()
    }

    fun onAttachedToWindow() {
        if (destroyed) return
        attached = true
        attachWindow()
        updateActivityState()
    }

    fun onDetachedFromWindow() {
        attached = false
        detachWindow()
    }

    fun onTouch(event: MotionEvent, eligible: Boolean): TouchResult {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = enabled && eligible && ((overlay != null && windowAttached) || (mode == "ULTIMATE" && providerLaunchIntent() != null))
                if (mode == "ULTIMATE") onFallbackProgress(0f)
                fallbackSwipe = false
                fallbackProgress = 0f
                Log.d(
                    TAG,
                    "Swipe down: enabled=$enabled eligible=$eligible overlay=${overlay != null} " +
                        "windowAttached=$windowAttached tracking=$tracking"
                )
                scrolling = false
                if (tracking) {
                    downX = event.x
                    downY = event.y
                }
                return TouchResult.PASS
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (scrolling) {
                    if (fallbackSwipe) {
                        fallbackSwipe = false
                        fallbackProgress = 0f
                        onFallbackFinished(null)
                        scrolling = false
                        tracking = false
                    } else {
                        finishScroll()
                    }
                    return TouchResult.CONSUMED
                }
                tracking = false
                return TouchResult.PASS
            }

            MotionEvent.ACTION_MOVE -> {
                if (scrolling) {
                    if (fallbackSwipe) {
                        fallbackProgress = ((event.x - downX) / activity.window.decorView.width.coerceAtLeast(1))
                            .coerceIn(0f, 1f)
                        onFallbackProgress(fallbackProgress)
                    } else {
                        sendScroll(event)
                    }
                    return TouchResult.CONSUMED
                }
                if (!tracking) return TouchResult.PASS

                val dx = event.x - downX
                val dy = event.y - downY
                if (dx > touchSlop && dx > abs(dy) * DIRECTION_BIAS) {
                    val current = overlay
                    if (current == null || !windowAttached) {
                        if (mode != "ULTIMATE" || providerLaunchIntent() == null) {
                            tracking = false
                            return TouchResult.PASS
                        }
                        fallbackSwipe = true
                        scrolling = true
                        fallbackProgress = (dx / activity.window.decorView.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onFallbackProgress(fallbackProgress)
                        Log.i(TAG, "Ultimate feed app-launch swipe accepted: dx=$dx dy=$dy")
                        return TouchResult.TAKE_OVER
                    }
                    return try {
                        current.startScroll()
                        scrolling = true
                        Log.i(TAG, "Discover swipe accepted: dx=$dx dy=$dy")
                        sendScroll(event)
                        TouchResult.TAKE_OVER
                    } catch (error: RemoteException) {
                        tracking = false
                        scrolling = false
                        Log.w(TAG, "Unable to start Google Discover swipe", error)
                        TouchResult.PASS
                    }
                }

                if ((abs(dy) > touchSlop && abs(dy) >= dx) || dx < -touchSlop) {
                    tracking = false
                }
                return TouchResult.PASS
            }

            MotionEvent.ACTION_CANCEL -> {
                if (scrolling) {
                    if (fallbackSwipe) finishFallbackSwipe(false) else finishScroll()
                    return TouchResult.CONSUMED
                }
                tracking = false
                return TouchResult.PASS
            }

            MotionEvent.ACTION_UP -> {
                if (scrolling) {
                    if (fallbackSwipe) finishFallbackSwipe(true) else finishScroll()
                    return TouchResult.CONSUMED
                }
                tracking = false
                return TouchResult.PASS
            }
        }
        return if (scrolling) TouchResult.CONSUMED else TouchResult.PASS
    }

    private fun sendScroll(event: MotionEvent) {
        val current = overlay ?: return
        val width = activity.window.decorView.width
            .takeIf { it > 0 }
            ?: activity.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val progress = ((event.x - downX) / width.toFloat()).coerceIn(0f, 1f)
        // Mirror the exact drag progress locally. The remote overlay callback
        // may arrive later, but launcher-owned chrome must track the gesture.
        Log.i(TAG, "Local overlay progress=$progress")
        setDiscoverVisible(true, "local Discover swipe")
        try {
            current.onScroll(progress)
        } catch (error: RemoteException) {
            Log.w(TAG, "Unable to update Google Discover swipe", error)
        }
    }

    private fun setDiscoverVisible(visible: Boolean, reason: String) {
        if (discoverVisible == visible) return
        discoverVisible = visible
        Log.i(TAG, "Discover visibility=$visible reason=$reason")
        onOverlayVisibilityChanged(visible)
    }

    private fun finishScroll() {
        tracking = false
        if (!scrolling) return
        scrolling = false
        runCatching { overlay?.endScroll() }
            .onFailure { Log.w(TAG, "Unable to finish Google Discover swipe", it) }
    }

    private fun finishFallbackSwipe(open: Boolean) {
        val shouldOpen = open && fallbackProgress >= MIN_OPEN_PROGRESS
        fallbackSwipe = false
        scrolling = false
        tracking = false
        val intent = if (shouldOpen) providerLaunchIntent() else null
        if (shouldOpen && intent == null) {
            Log.w(TAG, "Selected feed app has no launch intent: $providerPackage")
        }
        onFallbackFinished(intent)
    }

    private fun providerLaunchIntent(): Intent? = runCatching {
        activity.packageManager.getLaunchIntentForPackage(providerPackage)
    }.getOrNull()

    private fun companionPackageInstalled(): Boolean {
        return runCatching {
            activity.packageManager.getPackageInfo(BRIDGE_PACKAGE, 0)
        }.isSuccess
    }

    private fun connect() {
        if (!enabled || !started || destroyed || directBound || bridgeBound) return

        if (mode == "COMPANION") {
            connectBridge()
            return
        }

        val googleIntent = overlayIntent(providerPackage)
        val resolvedGoogle = runCatching {
            activity.packageManager.resolveService(googleIntent, PackageManager.GET_META_DATA)
        }.onFailure {
            Log.w(TAG, "Unable to resolve Google overlay service", it)
        }.getOrNull()
        val googleInfo = resolvedGoogle?.serviceInfo
        apiVersion = googleInfo?.metaData?.getInt("service.api.version", 1) ?: 1

        val googleAppVersion = runCatching {
            val info = activity.packageManager.getPackageInfo(providerPackage, 0)
            "${info.versionName} (${info.longVersionCode})"
        }.getOrElse { "unavailable: ${it.javaClass.simpleName}" }

        Log.i(TAG, "Selected feed app=$providerPackage ($googleAppVersion); overlay API=$apiVersion")
        directBound = try {
            activity.bindService(
                googleIntent,
                directConnection,
                Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
            )
        } catch (error: SecurityException) {
            Log.w(TAG, "Google App rejected direct overlay connection", error)
            false
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to bind Google overlay directly", error)
            false
        }

        Log.i(TAG, "Direct feed overlay bindService returned $directBound for $providerPackage")
        if (directBound) return

        Log.i(TAG, "Selected Ultimate feed has no embeddable service; swipe will open its app")
    }

    private fun connectBridge() {
        if (!enabled || !started || destroyed || directBound || bridgeBound) return
        if (!companionPackageInstalled()) {
            Log.w(TAG, "Google Companion is not installed; direct overlay binding failed")
            return
        }

        val bridgeIntent = bridgeServiceIntent()
        val resolvedBridge = runCatching {
            activity.packageManager.resolveService(bridgeIntent, PackageManager.MATCH_ALL)
        }.getOrNull()

        Log.i(
            TAG,
            "Bridge resolve: component=${resolvedBridge?.serviceInfo?.packageName}/" +
                "${resolvedBridge?.serviceInfo?.name}, exported=${resolvedBridge?.serviceInfo?.exported}"
        )

        bridgeBound = try {
            activity.bindService(
                bridgeIntent,
                connection,
                Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
            )
        } catch (error: SecurityException) {
            Log.w(TAG, "Discover bridge rejected the connection", error)
            false
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to bind Discover bridge service", error)
            false
        }
        Log.i(TAG, "Discover bridge bindService returned $bridgeBound")
        if (!bridgeBound) {
            Log.w(TAG, "Discover bridge is unavailable")
            scheduleReconnect("bridge bindService returned false")
        }
    }

    private fun handleDirectServiceUnavailable(reason: String, name: ComponentName) {
        Log.w(TAG, "Ultimate feed service unavailable: $reason; component=${name.flattenToShortString()}")
        finishScroll()
        remoteOverlayWasOpen = false
        setDiscoverVisible(false, "Ultimate feed service unavailable")
        overlay = null
        windowAttached = false
        releaseDirectConnection()
        scheduleReconnect(reason)
    }

    private fun releaseDirectConnection() {
        if (directBound) {
            runCatching { activity.unbindService(directConnection) }
                .onFailure { Log.w(TAG, "Unable to unbind direct Google overlay", it) }
        }
        directBound = false
    }

    private fun bridgeServiceIntent(): Intent {
        return Intent(OVERLAY_ACTION)
            .setPackage(BRIDGE_PACKAGE)
            .setData(overlayUri())
    }

    private fun overlayIntent(packageName: String): Intent {
        return Intent(OVERLAY_ACTION)
            .setPackage(packageName)
            .setData(overlayUri())
    }

    private fun overlayUri(): Uri {
        return Uri.parse("app://${activity.packageName}:${Process.myUid()}")
            .buildUpon()
            .appendQueryParameter("v", "7")
            .appendQueryParameter("cv", "9")
            .build()
    }

    private fun attachWindow() {
        val current = overlay ?: return
        if (!attached || windowAttached) return
        try {
            val layoutParams = activity.window.attributes
            if (apiVersion < 3) {
                current.windowAttached(layoutParams, callback, CLIENT_OPTIONS)
            } else {
                val bundle = Bundle().apply {
                    putParcelable("layout_params", layoutParams)
                    putParcelable("configuration", activity.resources.configuration)
                    putInt("client_options", CLIENT_OPTIONS)
                }
                current.windowAttached2(bundle, callback)
            }
            windowAttached = true
            Log.i(TAG, "Launcher window attached to Google overlay: apiVersion=$apiVersion")
        } catch (error: RemoteException) {
            Log.w(TAG, "Unable to attach launcher window to Google overlay", error)
        }
    }

    private fun detachWindow() {
        if (!windowAttached) return
        try {
            overlay?.windowDetached(activity.isChangingConfigurations)
        } catch (error: RemoteException) {
            Log.w(TAG, "Unable to detach launcher window from Google overlay", error)
        } finally {
            windowAttached = false
        }
    }

    private fun updateActivityState() {
        val current = overlay ?: return
        if (!windowAttached) return
        try {
            if (apiVersion >= 4) {
                val state = (if (started) 1 else 0) or (if (resumed) 2 else 0)
                current.setActivityState(state)
            } else if (resumed) {
                current.onResume()
            } else {
                current.onPause()
            }
        } catch (error: RemoteException) {
            Log.w(TAG, "Unable to update Google overlay activity state", error)
        }
    }

    private fun disconnect() {
        reconnectHandler.removeCallbacks(reconnectRunnable)
        reconnectHandler.removeCallbacks(bridgeResponseTimeout)
        Log.i(TAG, "Reset progress: disconnect")
        if (fallbackSwipe) finishFallbackSwipe(false)
        finishScroll()
        remoteOverlayWasOpen = false
        setDiscoverVisible(false, "controller disconnected")
        detachWindow()
        releaseDirectConnection()
        releaseBridgeConnection()
    }

    private fun releaseBridgeConnection() {
        reconnectHandler.removeCallbacks(bridgeResponseTimeout)
        if (bridgeBound) {
            runCatching { activity.unbindService(connection) }
                .onFailure { Log.w(TAG, "Unable to unbind Discover bridge", it) }
        }
        bridgeBound = false
        bridge = null
        overlay = null
        windowAttached = false
    }

    private fun bindingFailed(reason: String, name: ComponentName) {
        Log.w(TAG, "Discover bridge binding failed: " + reason + "; component=" + name.flattenToShortString())
        releaseBridgeConnection()
        scheduleReconnect(reason)
    }

    private fun scheduleReconnect(reason: String) {
        if (!enabled || !started || destroyed) return
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(MAX_RECONNECT_ATTEMPTS)
        val delayMs = (1_000L shl (reconnectAttempt - 1)).coerceAtMost(MAX_RECONNECT_DELAY_MS)
        reconnectHandler.removeCallbacks(reconnectRunnable)
        Log.w(TAG, "Scheduling Discover bridge reconnect in ${delayMs}ms: $reason")
        reconnectHandler.postDelayed(reconnectRunnable, delayMs)
    }

    private companion object {
        const val TAG = "GoogleDiscover"
        const val GOOGLE_PACKAGE = "com.google.android.googlequicksearchbox"
        const val BRIDGE_PACKAGE = "com.supernova.googlecompanion.blood"
        const val OVERLAY_ACTION = "com.android.launcher3.WINDOW_OVERLAY"
        const val CLIENT_OPTIONS = 15
        const val DIRECTION_BIAS = 1.2f
        const val MIN_OPEN_PROGRESS = 0.25f
        const val MAX_RECONNECT_ATTEMPTS = 6
        const val MAX_RECONNECT_DELAY_MS = 30_000L
        const val BRIDGE_RESPONSE_TIMEOUT_MS = 40_000L
    }
}
