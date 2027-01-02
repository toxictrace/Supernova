package com.supernova.launcher.gesture

/**
 * JNI adapter for the Blood implementation of home-swipe classification.
 * The Kotlin implementation remains the reference and a fallback for host
 * tests or devices where the optional native library is unavailable.
 */
internal object BloodSwipeClassifier {
    private val nativeAvailable: Boolean = try {
        System.loadLibrary("blood_swipe")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeClassify(
        dx: Float,
        dy: Float,
        minDistance: Float,
        bias: Float,
        canScrollNext: Int,
        canScrollPrevious: Int
    ): Int

    private external fun nativePageOwnsSwipe(
        dx: Float,
        canScrollNext: Int,
        canScrollPrevious: Int
    ): Int

    fun classify(
        dx: Float,
        dy: Float,
        minDistance: Float,
        bias: Float,
        canScroll: (direction: Int) -> Boolean
    ): Gesture? {
        if (!nativeAvailable) {
            return HomeSwipeClassifier.classify(dx, dy, minDistance, bias, canScroll)
        }

        val code = nativeClassify(
            dx, dy, minDistance, bias,
            if (canScroll(1)) 1 else 0,
            if (canScroll(-1)) 1 else 0
        )
        return when (code) {
            -1 -> Gesture.SWIPE_UP
            1 -> Gesture.SWIPE_DOWN
            -2 -> Gesture.SWIPE_LEFT
            2 -> Gesture.SWIPE_RIGHT
            else -> null
        }
    }

    fun pageOwnsSwipe(dx: Float, canScroll: (direction: Int) -> Boolean): Boolean {
        if (!nativeAvailable) return HomeSwipeClassifier.pageOwnsSwipe(dx, canScroll)
        return nativePageOwnsSwipe(
            dx,
            if (canScroll(1)) 1 else 0,
            if (canScroll(-1)) 1 else 0
        ) != 0
    }
}
