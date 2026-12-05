package com.supernova.launcher.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import com.supernova.launcher.R
import kotlin.math.min

class FolderReveal(private val card: ViewGroup, anchor: View, private val cornerPx: Float) {
    private val restX = card.translationX
    private var restY = card.translationY
    private val iconX: Float
    private val iconY: Float
    private val iconPx: Float
    private var progress = 0f
    private var running: ValueAnimator? = null

    val isRunning: Boolean get() = running != null

    init {
        val icon: View? = anchor.findViewById(R.id.icon) ?: anchor.findViewById(R.id.appIcon)
        val from = icon ?: anchor
        val at = IntArray(2).also(from::getLocationOnScreen)
        val fromX = at[0] + from.width * from.scaleX / 2f
        val fromY = at[1] + from.height * from.scaleY / 2f
        val fallback = card.resources.displayMetrics.density * FALLBACK_ICON_DP
        iconPx = icon?.let { min(it.width, it.height).toFloat() }?.takeIf { it > 0f } ?: fallback
        val parentAt = IntArray(2).also((card.parent as View)::getLocationOnScreen)
        iconX = fromX - parentAt[0]
        iconY = fromY - parentAt[1]
    }

    private val outline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val shape = progress.coerceIn(0f, 1f)
            val side = min(view.width, view.height).toFloat()
            val halfWidth = mix(side, view.width.toFloat(), shape) / 2f
            val halfHeight = mix(side, view.height.toFloat(), shape) / 2f
            outline.setRoundRect(
                (view.width / 2f - halfWidth).toInt(),
                (view.height / 2f - halfHeight).toInt(),
                (view.width / 2f + halfWidth).toInt(),
                (view.height / 2f + halfHeight).toInt(),
                mix(side / 2f, cornerPx, shape)
            )
        }
    }

    fun prepare() {
        card.outlineProvider = outline
        card.clipToOutline = true
        apply(0f)
    }

    fun open(durationMs: Long, onOpen: () -> Unit) {
        run(1f, durationMs, SPRING) {
            card.outlineProvider = ViewOutlineProvider.BACKGROUND
            card.clipToOutline = false
            onOpen()
        }.start()
    }

    fun close(durationMs: Long): Animator {
        running?.cancel()
        if (progress >= 1f) restY = card.translationY
        card.outlineProvider = outline
        card.clipToOutline = true
        return run(0f, durationMs, CLOSE) {}
    }

    private fun run(to: Float, durationMs: Long, curve: TimeInterpolator, onEnd: () -> Unit): ValueAnimator =
        ValueAnimator.ofFloat(progress, to).apply {
            duration = durationMs
            interpolator = curve
            addUpdateListener { apply(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (running === animation) running = null
                    if (!cancelled) onEnd()
                }
            })
            running = this
        }

    private fun apply(value: Float) {
        progress = value
        val side = min(card.width, card.height).coerceAtLeast(1)
        val scale = mix(min(iconPx / side, 1f), 1f, value)
        card.pivotX = card.width / 2f
        card.pivotY = card.height / 2f
        card.scaleX = scale
        card.scaleY = scale
        card.translationX = mix(iconX - card.left - card.width / 2f, restX, value)
        card.translationY = mix(iconY - card.top - card.height / 2f, restY, value)
        val contents = ((value - CONTENTS_FROM) / (CONTENTS_TO - CONTENTS_FROM)).coerceIn(0f, 1f)
        var childIndex = 0
        while (childIndex < card.childCount) {
            card.getChildAt(childIndex).alpha = contents
            childIndex++
        }
        card.invalidateOutline()
    }

    companion object {
        const val OPEN_MS = 340L
        const val CLOSE_MS = 220L
        private const val FALLBACK_ICON_DP = 48
        private const val CONTENTS_FROM = 0.15f
        private const val CONTENTS_TO = 0.65f
        private fun mix(from: Float, to: Float, at: Float) = from + (to - from) * at
        private val SPRING = TimeInterpolator { t -> FolderSpring.at(t) }
        private val CLOSE = android.view.animation.DecelerateInterpolator()
    }
}

object FolderSpring {
    private const val DECAY = 6.2
    private const val SWING = 4.65
    fun at(t: Float): Float = when {
        t <= 0f -> 0f
        t >= 1f -> 1f
        else -> {
            val swing = kotlin.math.cos(SWING * t) + DECAY / SWING * kotlin.math.sin(SWING * t)
            (1.0 - kotlin.math.exp(-DECAY * t) * swing).toFloat()
        }
    }
}
