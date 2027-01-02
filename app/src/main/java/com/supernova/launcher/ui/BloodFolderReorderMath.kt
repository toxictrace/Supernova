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
