package com.supernova.launcher.ui

/**
 * JNI boundary for the complete numeric navigation-math layer.
 * Kotlin keeps the orchestration and exact fallback implementations.
 */
internal object BloodNavigationMath {
    private val nativeAvailable: Boolean = try {
        System.loadLibrary("blood_swipe")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeSectionTarget(along: Float, index: Int, from: Int, to: Int): Int
    private external fun nativeThumbOffset(offset: Int, scrollable: Int, span: Float): Float
    private external fun nativeDotTarget(scroll: Float, pageCount: Int): Float
    private external fun nativeNextDotStop(position: Float, target: Float): Float
    private external fun nativeDotSpanLeft(position: Float, radius: Float, spacing: Float): Float
    private external fun nativeDotSpanRight(position: Float, radius: Float, spacing: Float): Float
    private external fun nativeDotFit(pageCount: Int, radius: Float, spacing: Float, room: Float): Float
    private external fun nativeDotAt(along: Float, firstX: Float, spacing: Float, pageCount: Int): Int
    private external fun nativeWrapped(scroll: Float, pageCount: Int): Float
    private external fun nativeLineLeft(scroll: Float, pageCount: Int, width: Float): Float

    fun sectionTarget(along: Float, index: Int, from: Int, to: Int, fallback: () -> Int): Int =
        if (nativeAvailable) nativeSectionTarget(along, index, from, to) else fallback()

    fun thumbOffset(offset: Int, scrollable: Int, span: Float, fallback: () -> Float): Float =
        if (nativeAvailable) nativeThumbOffset(offset, scrollable, span).takeUnless { it.isNaN() } ?: fallback()
        else fallback()

    fun dotTarget(scroll: Float, pageCount: Int, fallback: () -> Float): Float =
        if (nativeAvailable) nativeDotTarget(scroll, pageCount) else fallback()

    fun nextDotStop(position: Float, target: Float, fallback: () -> Float): Float =
        if (nativeAvailable) nativeNextDotStop(position, target) else fallback()

    fun dotSpanLeft(position: Float, radius: Float, spacing: Float, fallback: () -> Float): Float =
        if (nativeAvailable) nativeDotSpanLeft(position, radius, spacing) else fallback()

    fun dotSpanRight(position: Float, radius: Float, spacing: Float, fallback: () -> Float): Float =
        if (nativeAvailable) nativeDotSpanRight(position, radius, spacing) else fallback()

    fun dotFit(pageCount: Int, radius: Float, spacing: Float, room: Float, fallback: () -> Float): Float =
        if (nativeAvailable) nativeDotFit(pageCount, radius, spacing, room) else fallback()

    fun dotAt(along: Float, firstX: Float, spacing: Float, pageCount: Int, fallback: () -> Int): Int =
        if (nativeAvailable) nativeDotAt(along, firstX, spacing, pageCount) else fallback()

    fun wrapped(scroll: Float, pageCount: Int, fallback: () -> Float): Float =
        if (nativeAvailable) nativeWrapped(scroll, pageCount) else fallback()

    fun lineLeft(scroll: Float, pageCount: Int, width: Float, fallback: () -> Float): Float =
        if (nativeAvailable) nativeLineLeft(scroll, pageCount, width) else fallback()
}
