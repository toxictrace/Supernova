package com.supernova.launcher.ui

import android.graphics.Color
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperStatusIconsTest {
    @Test
    fun lightWallpaperUsesDarkIcons() {
        assertTrue(WallpaperStatusIcons.darkIconsForColor(Color.WHITE, Color.TRANSPARENT))
    }

    @Test
    fun darkWallpaperUsesLightIcons() {
        assertFalse(WallpaperStatusIcons.darkIconsForColor(Color.BLACK, Color.TRANSPARENT))
    }

    @Test
    fun opaqueHomeBackgroundReplacesWallpaperColor() {
        assertFalse(WallpaperStatusIcons.darkIconsForColor(Color.WHITE, Color.BLACK))
        assertTrue(WallpaperStatusIcons.darkIconsForColor(Color.BLACK, Color.WHITE))
    }

    @Test
    fun translucentHomeBackgroundIsCompositedOverWallpaper() {
        val translucentBlack = Color.argb(128, 0, 0, 0)
        val translucentWhite = Color.argb(220, 255, 255, 255)
        assertFalse(WallpaperStatusIcons.darkIconsForColor(Color.WHITE, translucentBlack))
        assertTrue(WallpaperStatusIcons.darkIconsForColor(Color.BLACK, translucentWhite))
    }
}
