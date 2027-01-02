package com.supernova.launcher.ui

import kotlin.math.abs
import kotlin.math.floor

// The page indicator's arithmetic, kept apart from the view so it can be
// tested. Positions are in pages: 1.25 is a quarter of the way from page 1 to
// page 2. Past the last page is the infinite-scroll wrap round to the first.
internal object PageIndicatorMath {

    // Within this much of a page the stretching dot settles onto it
    // (Launcher3's SHIFT_THRESHOLD).
    const val SETTLE_ZONE = 0.1f

    // Where the DOTS style's dot is headed for a scroll position: onto a page
    // it is within SETTLE_ZONE of, stretched across both neighbours in
    // between. Wrapping round from the last page it stays on the last until
    // the move is half done, then heads for the first.
    fun dotTarget(scroll: Float, pageCount: Int): Float {
        return BloodNavigationMath.dotTarget(scroll, pageCount) {
            val last = (pageCount - 1).toFloat()
            if (scroll > last) return@dotTarget if (scroll - last > 0.5f) 0f else last
            val left = floor(scroll)
            val fraction = scroll - left
            when {
                fraction < SETTLE_ZONE -> left
                fraction > 1f - SETTLE_ZONE -> left + 1f
                else -> left + 0.5f
            }
        }
    }

    // The next stop on the dot's way to its target. It moves half a page at a
    // time, so it first stretches over the next page and then lets go of the
    // one it left (Launcher3's animateToPosition), and goes straight there
    // from within half a page - or from over a page away, the wrap from one
    // end to the other, which would otherwise crawl across every page.
    fun nextDotStop(position: Float, target: Float): Float {
        return BloodNavigationMath.nextDotStop(position, target) {
            val distance = abs(target - position)
            when {
                distance <= 0.5f || distance > 1f -> target
                target > position -> position + 0.5f
                else -> position - 0.5f
            }
        }
    }

    // The stretching dot's left and right edges, measured from the first
    // dot's centre, for a position between pages: over the first half page
    // its right edge runs on to cover the next dot, over the second its left
    // edge catches up.
    fun dotSpan(position: Float, radius: Float, spacing: Float, out: FloatArray) {
        out[0] = BloodNavigationMath.dotSpanLeft(position, radius, spacing) {
            val start = floor(position)
            val delta = position - start
            var left = start * spacing - radius
            if (delta >= 0.5f) left += (delta - 0.5f) * spacing * 2f
            left
        }
        out[1] = BloodNavigationMath.dotSpanRight(position, radius, spacing) {
            val start = floor(position)
            val delta = position - start
            var right = start * spacing - radius + 2f * radius
            if (delta < 0.5f) right += delta * spacing * 2f else right += spacing
            right
        }
    }

    const val CIRCLE_CURRENT_SCALE = 1.5f
    private const val DOT_RADIUS_DP = 4f
    private const val DOT_SPACING_RADII = 3f
    private const val DOT_EDGE_DP = 16f

    fun dotFit(pageCount: Int, radius: Float, spacing: Float, room: Float): Float {
        return BloodNavigationMath.dotFit(pageCount, radius, spacing, room) {
            val natural = (pageCount - 1) * spacing + 2f * radius * CIRCLE_CURRENT_SCALE
            if (natural <= room || natural <= 0f) 1f else (room / natural).coerceAtLeast(0f)
        }
    }

    data class DotRow(val radius: Float, val firstX: Float, val spacing: Float)

    fun dotRow(pageCount: Int, width: Float, density: Float): DotRow {
        val fullRadius = DOT_RADIUS_DP * density
        val fit = dotFit(pageCount, fullRadius, fullRadius * DOT_SPACING_RADII, width - 2f * DOT_EDGE_DP * density)
        val radius = fullRadius * fit
        val spacing = radius * DOT_SPACING_RADII
        return DotRow(radius, (width - (pageCount - 1) * spacing) / 2f, spacing)
    }

    fun dotAt(along: Float, firstX: Float, spacing: Float, pageCount: Int): Int {
        if (spacing <= 0f) return -1
        return BloodNavigationMath.dotAt(along, firstX, spacing, pageCount) {
            val slot = (along - firstX) / spacing
            if (slot < -0.5f || slot >= pageCount - 0.5f) -1 else (slot + 0.5f).toInt().coerceIn(0, pageCount - 1)
        }
    }

    // A scroll position as the gliding styles draw it. Once a wrap from the
    // last page is half done the mark comes in from before the first page, so
    // it slides off one end and on at the other rather than running back
    // across the whole row.
    fun wrapped(scroll: Float, pageCount: Int): Float {
        return BloodNavigationMath.wrapped(scroll, pageCount) {
            val last = (pageCount - 1).toFloat()
            if (scroll > last + 0.5f) scroll - pageCount else scroll
        }
    }

    // The LINE style's left edge: a 1/pageCount share of the width, gliding
    // from the left end on the first page to the right end on the last.
    fun lineLeft(scroll: Float, pageCount: Int, width: Float): Float {
        return BloodNavigationMath.lineLeft(scroll, pageCount, width) {
            if (pageCount <= 1) 0f
            else {
                val segment = width / pageCount
                wrapped(scroll, pageCount) / (pageCount - 1) * (width - segment)
            }
        }
    }
}
