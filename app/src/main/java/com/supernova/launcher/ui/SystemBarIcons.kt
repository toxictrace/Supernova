package com.supernova.launcher.ui

import android.content.Context
import android.content.res.Configuration
import com.supernova.launcher.data.LauncherPrefs

// Which icon tint the home screen's system bars get. True means the
// light-bar appearance, i.e. dark icons (isAppearanceLight*Bars).
object SystemBarIcons {
    // Opaque bars are black, so they always need light icons. Transparent bars
    // follow the selected mode; wallpaper colours are meaningful only there.
    fun lightBar(
        choice: StatusBarIcons,
        night: Boolean,
        transparent: Boolean,
        wallpaperDarkIcons: () -> Boolean?
    ): Boolean {
        if (!transparent) return false
        return when (choice) {
            StatusBarIcons.AUTO -> !night
            StatusBarIcons.WALLPAPER -> wallpaperDarkIcons() ?: !night
            StatusBarIcons.LIGHT -> true
            StatusBarIcons.DARK -> false
        }
    }

    // The nav bar's own choice, or the status bar's choice applied to the
    // nav bar (its own transparency decides an opaque, black bar).
    fun navChoice(prefs: LauncherPrefs): StatusBarIcons = when (prefs.navBarButtons) {
        NavBarButtons.STATUS_BAR -> prefs.darkStatusIcons
        NavBarButtons.AUTO -> StatusBarIcons.AUTO
        NavBarButtons.WALLPAPER -> StatusBarIcons.WALLPAPER
        NavBarButtons.LIGHT -> StatusBarIcons.LIGHT
        NavBarButtons.DARK -> StatusBarIcons.DARK
    }

    fun lightStatusBar(
        context: Context,
        prefs: LauncherPrefs,
        drawerOpen: Boolean = false
    ): Boolean =
        lightBar(prefs.darkStatusIcons, isNight(context), prefs.transparentStatus) {
            val surface = if (drawerOpen) {
                com.supernova.launcher.ui.theme.SurfaceId.DRAWER
            } else {
                com.supernova.launcher.ui.theme.SurfaceId.HOME
            }
            WallpaperStatusIcons.darkIcons(context, prefs, surface)
        }

    fun lightNavBar(context: Context, prefs: LauncherPrefs): Boolean =
        lightBar(navChoice(prefs), isNight(context), prefs.transparentNav) {
            WallpaperStatusIcons.darkIcons(context, prefs)
        }

    private fun isNight(context: Context): Boolean =
        context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}
