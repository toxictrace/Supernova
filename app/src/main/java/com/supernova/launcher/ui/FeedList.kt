package com.supernova.launcher.ui

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

// A widget's own scrolling content gets the drag before the feed does.
// Full-page widgets hand the drag back when their content reaches an edge.
class FeedRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : RecyclerView(context, attrs) {

    var widgetHolds = false
        private set

    var fullPageRow: ((View) -> Boolean)? = null

    private var downY = 0f
    private var directionKnown = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = ev.rawY
                directionKnown = false
                widgetHolds = scrollState != SCROLL_STATE_SETTLING &&
                    scrollingWidgetAt(this, ev.rawX, ev.rawY, false, EITHER_WAY)
            }
            MotionEvent.ACTION_MOVE -> onDragStarts(ev)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Unit
        }
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            widgetHolds = false
        }
        return handled
    }

    private fun onDragStarts(ev: MotionEvent) {
        if (!widgetHolds || directionKnown) return
        val travel = ev.rawY - downY
        if (abs(travel) <= ViewConfiguration.get(context).scaledTouchSlop) return
        directionKnown = true
        val row = findChildViewUnder(ev.x, ev.y)?.takeIf { fullPageRow?.invoke(it) == true }
        if (row != null) {
            val up = travel < 0
            widgetHolds = !(up && row.top > 0) &&
                scrollingWidgetAt(this, ev.rawX, ev.rawY, false, if (up) 1 else -1)
        }
    }

    private companion object {
        const val EITHER_WAY = 0
    }
}

class FeedLayoutManager(context: Context, private val held: () -> Boolean) : LinearLayoutManager(context) {
    override fun canScrollVertically(): Boolean = !held() && super.canScrollVertically()
}

private fun scrollingWidgetAt(view: View, x: Float, y: Float, inWidget: Boolean, direction: Int): Boolean {
    if (view.visibility != View.VISIBLE || !contains(view, x, y)) return false
    val widget = inWidget || view is AppWidgetHostView
    val scrolls = if (direction == 0) {
        view.canScrollVertically(1) || view.canScrollVertically(-1)
    } else {
        view.canScrollVertically(direction)
    }
    return (widget && scrolls) ||
        view is ViewGroup &&
        (0 until view.childCount).any { scrollingWidgetAt(view.getChildAt(it), x, y, widget, direction) }
}

private val location = IntArray(2)

private fun contains(view: View, x: Float, y: Float): Boolean {
    view.getLocationOnScreen(location)
    return x >= location[0] && x < location[0] + view.width &&
        y >= location[1] && y < location[1] + view.height
}
