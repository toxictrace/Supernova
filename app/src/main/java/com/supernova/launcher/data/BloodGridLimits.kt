package com.supernova.launcher.data

/**
 * JNI adapter for the Blood-owned grid-limit rules.
 * The constants in GridLimits remain as a fallback/reference for environments
 * where the optional native library is unavailable.
 */
internal object BloodGridLimits {
    private val nativeAvailable: Boolean = try {
        System.loadLibrary("blood_swipe")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeDesktop(bigGrid: Int): Int
    private external fun nativeDrawerColumns(bigGrid: Int): Int
    private external fun nativeDrawerRows(bigGrid: Int): Int

    fun desktop(bigGrid: Boolean, fallback: Int): Int =
        if (nativeAvailable) nativeDesktop(if (bigGrid) 1 else 0) else fallback

    fun drawerColumns(bigGrid: Boolean, fallback: Int): Int =
        if (nativeAvailable) nativeDrawerColumns(if (bigGrid) 1 else 0) else fallback

    fun drawerRows(bigGrid: Boolean, fallback: Int): Int =
        if (nativeAvailable) nativeDrawerRows(if (bigGrid) 1 else 0) else fallback
}
