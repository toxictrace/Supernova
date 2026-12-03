package com.supernova.launcher.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Color
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.ui.theme.Styles
import com.supernova.launcher.ui.theme.SurfaceId

private const val DARK_TEXT = 0xFF11161D.toInt()

// "Based on wallpaper" icons use the wallpaper's overall primary colour.
// The active surface is composited over it before luminance is measured.
object WallpaperStatusIcons {
    fun contentColor(context: Context, prefs: LauncherPrefs): Int {
        val wallpaperColor = runCatching {
            WallpaperManager.getInstance(context)
                .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                ?.primaryColor
                ?.toArgb()
        }.getOrNull() ?: return context.getColor(com.supernova.launcher.R.color.onWallpaper)

        val homeBackground = Styles.resolve(context, prefs).of(SurfaceId.HOME).surface
        return contentColorForColor(wallpaperColor, homeBackground)
    }

    fun contentColorForColor(wallpaperColor: Int, homeBackground: Int): Int =
        if (darkIconsForColor(wallpaperColor, homeBackground)) DARK_TEXT else Color.WHITE

    fun darkIcons(
        context: Context,
        prefs: LauncherPrefs,
        surfaceId: SurfaceId = SurfaceId.HOME
    ): Boolean? {
        val wallpaperColor = runCatching {
            WallpaperManager.getInstance(context)
                .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                ?.primaryColor
                ?.toArgb()
        }.getOrNull() ?: return null

        val surfaceBackground = Styles.resolve(context, prefs).of(surfaceId).surface
        return darkIconsForColor(wallpaperColor, surfaceBackground)
    }

    // Pure Kotlin implementation keeps colour calculations testable on the JVM.
    fun darkIconsForColor(wallpaperColor: Int, homeBackground: Int): Boolean {
        val visibleColor = compositeColors(homeBackground, wallpaperColor)
        return luminance(visibleColor) > DARK_TEXT_LUMINANCE
    }

    private fun compositeColors(foreground: Int, background: Int): Int {
        val foregroundAlpha = (foreground ushr 24 and 0xff) / 255.0
        val backgroundAlpha = (background ushr 24 and 0xff) / 255.0
        val outputAlpha = foregroundAlpha + backgroundAlpha * (1.0 - foregroundAlpha)
        if (outputAlpha <= 0.0) return 0

        fun channel(shift: Int): Int {
            val foregroundChannel = (foreground ushr shift and 0xff).toDouble()
            val backgroundChannel = (background ushr shift and 0xff).toDouble()
            val value = (
                foregroundChannel * foregroundAlpha +
                    backgroundChannel * backgroundAlpha * (1.0 - foregroundAlpha)
                ) / outputAlpha
            return value.toInt().coerceIn(0, 255)
        }

        return ((outputAlpha * 255.0).toInt() shl 24) or
            (channel(16) shl 16) or
            (channel(8) shl 8) or
            channel(0)
    }

    private fun luminance(color: Int): Double {
        fun linearChannel(shift: Int): Double {
            val channel = (color ushr shift and 0xff) / 255.0
            return if (channel <= 0.04045) {
                channel / 12.92
            } else {
                Math.pow((channel + 0.055) / 1.055, 2.4)
            }
        }

        return 0.2126 * linearChannel(16) +
            0.7152 * linearChannel(8) +
            0.0722 * linearChannel(0)
    }

    private const val DARK_TEXT_LUMINANCE = 0.5
}
