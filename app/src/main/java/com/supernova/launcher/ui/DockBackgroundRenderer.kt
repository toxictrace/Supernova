package com.supernova.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Shared Dock background rendering for the launcher and its settings preview. */
object DockBackgroundRenderer {
    /** Calculates the horizontal clearance required by the housing's rounded upper corners. */
    fun bodyContentInsetPx(context: Context, dockHeightPx: Int, iconSizePx: Int): Int {
        val density = context.resources.displayMetrics.density
        val radius = dockHeightPx.coerceAtLeast(1) / 2f
        val halfIcon = (iconSizePx.coerceAtLeast(0) / 2f).coerceAtMost(radius)
        val cornerInset = radius - sqrt((radius * radius - halfIcon * halfIcon).coerceAtLeast(0f))
        return maxOf((10f * density).roundToInt(), (cornerInset + 5f * density).roundToInt())
    }

    fun drawable(
        context: Context,
        style: DockBgStyle,
        surfaceColor: Int,
        radiusDp: Int,
        squareBottom: Boolean = false
    ): Drawable? {
        val density = context.resources.displayMetrics.density
        val rgb = surfaceColor and 0x00FFFFFF
        val dark = context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

        fun corners(drawable: GradientDrawable, radius: Float) {
            if (squareBottom) {
                drawable.cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            } else drawable.cornerRadius = radius
        }

        return when (style) {
            DockBgStyle.NONE -> null
            DockBgStyle.BODY -> {
                val radius = 1000f * density
                val face = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(
                        blend(rgb, Color.WHITE, if (dark) 0.14f else 0.60f),
                        opaque(rgb),
                        blend(rgb, Color.BLACK, if (dark) 0.35f else 0.12f)
                    )
                ).apply { corners(this, radius) }
                val inset = (5f * density).roundToInt()
                val wellBase = blend(rgb, Color.BLACK, if (dark) 0.30f else 0.06f)
                val well = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(
                        blend(wellBase, Color.BLACK, if (dark) 0.22f else 0.12f),
                        opaque(wellBase),
                        blend(wellBase, Color.WHITE, if (dark) 0.08f else 0.30f)
                    )
                ).apply { corners(this, maxOf(0f, radius - inset)) }
                LayerDrawable(arrayOf(face, well)).apply { setLayerInset(1, inset, inset, inset, inset) }
            }
            DockBgStyle.GLASS -> {
                val glass = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(withAlpha(rgb, 0x3D), withAlpha(rgb, 0x24))
                )
                corners(glass, 32f * density)
                glass.setStroke(maxOf(1, density.roundToInt()), 0x2EFFFFFF)
                glass
            }
            DockBgStyle.RECTANGLE, DockBgStyle.SQUARE ->
                GradientDrawable().apply { setColor(surfaceColor); cornerRadius = 0f }
            DockBgStyle.ROUNDED ->
                GradientDrawable().apply {
                    setColor(surfaceColor)
                    cornerRadius = radiusDp.coerceAtLeast(0) * density
                }
            DockBgStyle.CARD -> {
                val card = GradientDrawable().apply {
                    setColor(surfaceColor)
                    cornerRadius = 20f * density
                    setStroke(maxOf(1, density.roundToInt()), 0x22000000)
                }
                InsetDrawable(card, (5f * density).roundToInt(), (2f * density).roundToInt(),
                    (5f * density).roundToInt(), (2f * density).roundToInt())
            }
        }
    }

    fun elevationPx(context: Context, style: DockBgStyle, shadow: Boolean): Float {
        val density = context.resources.displayMetrics.density
        return when {
            style == DockBgStyle.BODY -> 8f * density
            style == DockBgStyle.NONE -> 0f
            style.castsShadow && shadow -> 8f * density
            else -> 0f
        }
    }

    private fun opaque(color: Int): Int = 0xFF000000.toInt() or (color and 0x00FFFFFF)
    private fun withAlpha(color: Int, alpha: Int): Int = ((alpha and 0xFF) shl 24) or (color and 0x00FFFFFF)

    private fun blend(from: Int, to: Int, amount: Float): Int {
        val a = amount.coerceIn(0f, 1f)
        val red = (Color.red(from) * (1f - a) + Color.red(to) * a).roundToInt()
        val green = (Color.green(from) * (1f - a) + Color.green(to) * a).roundToInt()
        val blue = (Color.blue(from) * (1f - a) + Color.blue(to) * a).roundToInt()
        return Color.rgb(red, green, blue)
    }
}
