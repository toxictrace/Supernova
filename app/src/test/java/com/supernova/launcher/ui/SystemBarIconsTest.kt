package com.supernova.launcher.ui

import com.supernova.launcher.data.LauncherPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemBarIconsTest {
    @Test
    fun navButtonsCanFollowTheStatusBarChoice() {
        val prefs = LauncherPrefs(
            darkStatusIcons = StatusBarIcons.WALLPAPER,
            navBarButtons = NavBarButtons.STATUS_BAR
        )
        assertEquals(StatusBarIcons.WALLPAPER, SystemBarIcons.navChoice(prefs))
        assertEquals(StatusBarIcons.DARK, SystemBarIcons.navChoice(prefs.copy(navBarButtons = NavBarButtons.DARK)))
    }

    @Test
    fun navButtonsDefaultToTheTheme() {
        assertEquals(NavBarButtons.AUTO, LauncherPrefs().navBarButtons)
        assertEquals(NavBarButtons.AUTO, NavBarButtons.fromName("SOMETHING_ELSE"))
    }

    @Test
    fun opaqueBlackBarsAlwaysUseLightIcons() {
        for (choice in StatusBarIcons.entries) {
            assertFalse(SystemBarIcons.lightBar(choice, night = false, transparent = false) { true })
            assertFalse(SystemBarIcons.lightBar(choice, night = true, transparent = false) { false })
        }
    }

    @Test
    fun transparentBarsFollowTheSelectedMode() {
        assertTrue(SystemBarIcons.lightBar(StatusBarIcons.AUTO, night = false, transparent = true) { null })
        assertFalse(SystemBarIcons.lightBar(StatusBarIcons.AUTO, night = true, transparent = true) { true })
        assertTrue(SystemBarIcons.lightBar(StatusBarIcons.WALLPAPER, night = true, transparent = true) { true })
        assertFalse(SystemBarIcons.lightBar(StatusBarIcons.WALLPAPER, night = false, transparent = true) { false })
        assertTrue(SystemBarIcons.lightBar(StatusBarIcons.LIGHT, night = true, transparent = true) { false })
        assertFalse(SystemBarIcons.lightBar(StatusBarIcons.DARK, night = false, transparent = true) { true })
    }

    @Test
    fun wallpaperChoiceFallsBackToTheThemeWhenColoursAreUnavailable() {
        assertTrue(SystemBarIcons.lightBar(StatusBarIcons.WALLPAPER, night = false, transparent = true) { null })
        assertFalse(SystemBarIcons.lightBar(StatusBarIcons.WALLPAPER, night = true, transparent = true) { null })
    }
}
