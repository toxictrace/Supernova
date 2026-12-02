package com.supernova.launcher.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperStatusIconsTest {
    @Test
    fun lightWallpaperUsesDarkIcons() {
        assertTrue(WallpaperStatusIcons.darkIconsForColor(0xffffffff.toInt(), 0x00000000))
    }

    @Test
    fun darkWallpaperUsesLightIcons() {
        assertFalse(WallpaperStatusIcons.darkIconsForColor(0xff000000.toInt(), 0x00000000))
    }

    @Test
    fun opaqueHomeBackgroundReplacesWallpaperColor() {
        assertFalse(WallpaperStatusIcons.darkIconsForColor(0xffffffff.toInt(), 0xff000000.toInt()))
        assertTrue(WallpaperStatusIcons.darkIconsForColor(0xff000000.toInt(), 0xffffffff.toInt()))
    }

    @Test
    fun translucentHomeBackgroundIsCompositedOverWallpaper() {
        val translucentBlack = 0x80000000.toInt()
        val translucentWhite = 0xdcffffff.toInt()
        assertFalse(WallpaperStatusIcons.darkIconsForColor(0xffffffff.toInt(), translucentBlack))
        assertTrue(WallpaperStatusIcons.darkIconsForColor(0xff000000.toInt(), translucentWhite))
    }
}
