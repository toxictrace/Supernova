package com.supernova.launcher.ui

import android.app.WallpaperManager
import android.content.Context
import androidx.core.graphics.ColorUtils
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.ui.theme.Styles
import com.supernova.launcher.ui.theme.SurfaceId

// "Based on wallpaper" icons use the wallpaper's overall primary colour.
// The HOME surface is composited over it before luminance is measured.
object WallpaperStatusIcons {
    fun darkIcons(context: Context, prefs: LauncherPrefs): Boolean? {
        val wallpaperColor = runCatching {
            WallpaperManager.getInstance(context)
                .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                ?.primaryColor
                ?.toArgb()
        }.getOrNull() ?: return null

        val homeBackground = Styles.resolve(context, prefs).of(SurfaceId.HOME).surface
        return darkIconsForColor(wallpaperColor, homeBackground)
    }

    // The foreground is the launcher's HOME background, including its alpha.
    fun darkIconsForColor(wallpaperColor: Int, homeBackground: Int): Boolean {
        val visibleColor = ColorUtils.compositeColors(homeBackground, wallpaperColor)
        return ColorUtils.calculateLuminance(visibleColor) > DARK_TEXT_LUMINANCE
    }

    private const val DARK_TEXT_LUMINANCE = 0.5
}
