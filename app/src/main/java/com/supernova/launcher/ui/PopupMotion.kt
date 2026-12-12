package com.supernova.launcher.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.transition.TransitionValues
import android.transition.Visibility
import android.view.View
import android.view.ViewGroup

// Runs a popup's close animation after PopupWindow has been dismissed.
class PopupExit(
    below: View,
    private val animator: () -> Animator
) : Visibility() {

    private val host: View = below.rootView.let {
        it.findViewById(android.R.id.content) ?: it
    }

    init {
        mode = MODE_OUT
    }

    override fun onDisappear(
        sceneRoot: ViewGroup,
        view: View,
        startValues: TransitionValues?,
        endValues: TransitionValues?
    ): Animator = animator().also(::endWithHost)

    private fun endWithHost(animator: Animator) {
        val gone = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = animator.end()
        }
        host.addOnAttachStateChangeListener(gone)
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                host.removeOnAttachStateChangeListener(gone)
            }
        })
    }
}
