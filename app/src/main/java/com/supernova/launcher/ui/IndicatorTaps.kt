package com.supernova.launcher.ui

import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.hypot

class IndicatorTaps(
    private val indicator: PageIndicatorView,
    private val replay: (MotionEvent) -> Unit,
    private val goTo: (Int) -> Unit
) {
    private val slop = ViewConfiguration.get(indicator.context).scaledTouchSlop.toFloat()
    private val location = IntArray(2)
    private var held: MotionEvent? = null
    private var page = -1
    private var replaying = false
    private val longPress = Runnable { release() }

    fun onTouch(ev: MotionEvent): Boolean = when {
        replaying -> false
        ev.actionMasked == MotionEvent.ACTION_DOWN -> hold(ev)
        held == null -> false
        else -> follow(ev)
    }

    private fun follow(ev: MotionEvent): Boolean {
        val down = checkNotNull(held)
        val keep = when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> hypot(ev.x - down.x, ev.y - down.y) <= slop
            MotionEvent.ACTION_POINTER_DOWN -> false
            MotionEvent.ACTION_UP -> {
                drop()
                goTo(page)
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                drop()
                true
            }
            else -> true
        }
        if (!keep) release()
        return keep
    }

    private fun hold(ev: MotionEvent): Boolean {
        drop()
        indicator.getLocationInWindow(location)
        page = indicator.pageAt(ev.x - location[0], ev.y - location[1])
        if (page < 0) return false
        held = MotionEvent.obtain(ev)
        indicator.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
        return true
    }

    private fun release() {
        val down = held ?: return
        indicator.removeCallbacks(longPress)
        held = null
        replaying = true
        try {
            replay(down)
        } finally {
            replaying = false
            down.recycle()
        }
    }

    private fun drop() {
        indicator.removeCallbacks(longPress)
        held?.recycle()
        held = null
    }
}
