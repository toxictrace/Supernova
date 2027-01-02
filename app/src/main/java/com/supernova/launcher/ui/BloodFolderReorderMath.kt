package com.supernova.launcher.ui

/**
 * JNI adapter for the pure folder-drag edge-band calculations.
 * FolderReorderMath retains the Kotlin implementation as a fallback/reference.
 */
internal object BloodFolderReorderMath {
    private val nativeAvailable: Boolean = try {
        System.loadLibrary("blood_swipe")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeEdgeScrollStep(
        pos: Float,
        start: Float,
        end: Float,
        band: Float,
        maxStep: Float
    ): Float

    private external fun nativeEdgeSide(
        pos: Float,
        start: Float,
        end: Float,
        band: Float
    ): Int

    private external fun nativeCandidateIsBetter(
        x: Float,
        y: Float,
        left: Float,
        top: Float,
        right: Float,
        rowBottom: Float,
        position: Int,
        bestVerticalGap: Float,
        bestHorizontalGap: Float,
        bestPosition: Int
    ): Int

    fun candidateIsBetter(
        x: Float,
        y: Float,
        left: Float,
        top: Float,
        right: Float,
        rowBottom: Float,
        position: Int,
        bestVerticalGap: Float,
        bestHorizontalGap: Float,
        bestPosition: Int,
        fallback: () -> Boolean
    ): Boolean = if (nativeAvailable) {
        nativeCandidateIsBetter(
            x, y, left, top, right, rowBottom, position,
            bestVerticalGap, bestHorizontalGap, bestPosition
        ) != 0
    } else {
        fallback()
    }

    fun edgeScrollStep(
        pos: Float,
        start: Float,
        end: Float,
        band: Float,
        maxStep: Float,
        fallback: () -> Float
    ): Float = if (nativeAvailable) {
        nativeEdgeScrollStep(pos, start, end, band, maxStep)
    } else {
        fallback()
    }

    fun edgeSide(
        pos: Float,
        start: Float,
        end: Float,
        band: Float,
        fallback: () -> Int
    ): Int = if (nativeAvailable) {
        nativeEdgeSide(pos, start, end, band)
    } else {
        fallback()
    }
}
