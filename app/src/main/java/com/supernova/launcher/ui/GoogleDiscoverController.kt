package com.supernova.launcher.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.math.abs

/** Hosts the experimental Discover WebView inside the launcher process. */
class GoogleDiscoverController(
    private val activity: Activity,
    private val onOverlayVisibilityChanged: (Boolean) -> Unit = {}
) {
    enum class TouchResult { PASS, TAKE_OVER, CONSUMED }

    private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
    private val content: FrameLayout =
        activity.findViewById(android.R.id.content)
    private var overlayRoot: FrameLayout? = null
    private var webView: WebView? = null
    private var animator: android.animation.ValueAnimator? = null
    private var enabled = false
    private var destroyed = false
    private var tracking = false
    private var scrolling = false
    private var closingGesture = false
    private var progress = 0f
    private var downX = 0f
    private var downY = 0f

    val isVisible: Boolean
        get() = progress > 0f

    fun setEnabled(value: Boolean) {
        if (destroyed || enabled == value) return
        enabled = value
        if (value) {
            ensureOverlay()
        } else {
            animateTo(0f)
        }
    }

    fun onStart() {
        if (enabled && !destroyed) ensureOverlay()
    }

    fun onResume() {
        webView?.onResume()
        if (progress > 0f) animateTo(0f)
    }

    fun onPause() {
        webView?.onPause()
    }

    fun onStop() {
        tracking = false
        scrolling = false
        if (progress > 0f) animateTo(0f)
    }

    fun onDestroy() {
        if (destroyed) return
        destroyed = true
        tracking = false
        scrolling = false
        animator?.cancel()
        animator = null
        overlayRoot?.let { root ->
            (root.parent as? ViewGroup)?.removeView(root)
        }
        webView?.stopLoading()
        webView?.destroy()
        webView = null
        overlayRoot = null
        setVisible(false, "controller destroyed")
    }

    fun onAttachedToWindow() {
        if (enabled && !destroyed) ensureOverlay()
    }

    fun onDetachedFromWindow() {
        overlayRoot?.let { root ->
            (root.parent as? ViewGroup)?.removeView(root)
        }
    }

    fun onTouch(event: MotionEvent, eligible: Boolean): TouchResult {
        val root = overlayRoot
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val width = activity.window.decorView.width
                    .takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels
                closingGesture = progress >= 0.5f
                tracking = enabled && eligible && root != null &&
                    (!closingGesture || event.x >= width * EDGE_CLOSE_FRACTION)
                scrolling = false
                if (tracking) {
                    downX = event.x
                    downY = event.y
                }
                return TouchResult.PASS
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (scrolling) {
                    finishScroll()
                    return TouchResult.CONSUMED
                }
                tracking = false
                return TouchResult.PASS
            }

            MotionEvent.ACTION_MOVE -> {
                if (scrolling) {
                    updateGesture(event)
                    return TouchResult.CONSUMED
                }
                if (!tracking) return TouchResult.PASS

                val dx = event.x - downX
                val dy = event.y - downY
                val horizontal = abs(dx) > abs(dy) * DIRECTION_BIAS
                val accepted = if (closingGesture) {
                    dx < -touchSlop && horizontal
                } else {
                    dx > touchSlop && horizontal
                }
                if (accepted) {
                    scrolling = true
                    Log.i(TAG, if (closingGesture) "Discover close swipe accepted" else "Discover open swipe accepted")
                    updateGesture(event)
                    return TouchResult.TAKE_OVER
                }

                if (abs(dy) > touchSlop || (closingGesture && dx > touchSlop) ||
                    (!closingGesture && dx < -touchSlop)) {
                    tracking = false
                }
                return TouchResult.PASS
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (scrolling) {
                    finishScroll()
                    return TouchResult.CONSUMED
                }
                tracking = false
                return TouchResult.PASS
            }
        }
        return if (scrolling) TouchResult.CONSUMED else TouchResult.PASS
    }

    private fun updateGesture(event: MotionEvent) {
        val width = activity.window.decorView.width
            .takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val dx = event.x - downX
        progress = if (closingGesture) {
            (1f + dx / width.toFloat()).coerceIn(0f, 1f)
        } else {
            (dx / width.toFloat()).coerceIn(0f, 1f)
        }
        applyProgress()
    }

    private fun finishScroll() {
        tracking = false
        if (!scrolling) return
        scrolling = false
        animateTo(if (progress >= OPEN_THRESHOLD) 1f else 0f)
    }

    private fun ensureOverlay() {
        if (destroyed) return
        val existing = overlayRoot
        if (existing != null) {
            if (existing.parent == null) {
                content.addView(existing, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.TOP or Gravity.START
                ))
            }
            applyProgress()
            return
        }
        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.WHITE)
            visibility = View.INVISIBLE
            elevation = activity.resources.displayMetrics.density * 24f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val web = WebView(activity).apply {
            setBackgroundColor(Color.WHITE)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.loadsImagesAutomatically = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.mediaPlaybackRequiresUserGesture = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            loadUrl(FEED_URL)
        }
        root.addView(web, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        overlayRoot = root
        webView = web
        content.addView(root, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.START
        ))
        applyProgress()
        Log.i(TAG, "Launcher-process Discover WebView created")
    }

    private fun applyProgress() {
        val root = overlayRoot ?: return
        val width = root.width.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        root.visibility = if (progress > 0f) View.VISIBLE else View.INVISIBLE
        root.translationX = -width * (1f - progress)
        setVisible(progress > 0f, "local WebView progress")
    }

    private fun animateTo(target: Float) {
        val root = overlayRoot ?: return
        animator?.cancel()
        val start = progress
        if (start == target) {
            applyProgress()
            return
        }
        animator = android.animation.ValueAnimator.ofFloat(start, target).apply {
            duration = ANIMATION_DURATION_MS
            addUpdateListener {
                progress = it.animatedValue as Float
                applyProgress()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (target == 0f) {
                        root.visibility = View.INVISIBLE
                        setVisible(false, "Discover closed")
                    }
                    animator = null
                }
            })
            start()
        }
    }

    private fun setVisible(visible: Boolean, reason: String) {
        if (reportedVisible == visible) return
        reportedVisible = visible
        Log.i(TAG, "Discover visibility=$visible reason=$reason")
        onOverlayVisibilityChanged(visible)
    }

    private var reportedVisible = false

    companion object {
        private const val TAG = "GoogleDiscover"
        private const val FEED_URL = "https://www.google.com"
        private const val DIRECTION_BIAS = 1.2f
        private const val EDGE_CLOSE_FRACTION = 0.8f
        private const val OPEN_THRESHOLD = 0.5f
        private const val ANIMATION_DURATION_MS = 220L
    }
}
