package com.supernova.launcher.ui

import kotlin.math.abs

// The arithmetic behind moving an app inside an open folder
// (FolderReorderDrag), kept free of views so it can be tested.
internal object FolderReorderMath {

    // A laid-out member tile: its adapter position and its bounds on screen.
    data class Slot(val position: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

    // One entry taken from `from` and put back at `to`, everything between
    // shifting one place toward the gap it left.
    fun <T> moved(list: List<T>, from: Int, to: Int): List<T> {
        if (from !in list.indices || to !in list.indices || from == to) return list
        return list.toMutableList().apply { add(to, removeAt(from)) }
    }

    // The slot a finger at (x, y) aims at. Grids fill row by row (a paged
    // one too, page by page), so the row is found first and the place in it
    // second: a finger in the empty end of the last row aims at the last app,
    // not at the one above it. Tiles in a row can differ in height (a label
    // wrapping to two lines), so each row counts as tall as its tallest tile.
    // Only tiles centred inside [0, width) count: a paged grid lays out the
    // page beside the one in view too, and a finger under the short last row
    // of a page must not aim at a fuller row of the page next to it. -1 with
    // no slots.
    fun targetSlot(slots: List<Slot>, x: Float, y: Float, width: Float = Float.POSITIVE_INFINITY): Int {
        val shown = slots.filter { (it.left + it.right) / 2f in 0f..<width }.ifEmpty { slots }
        if (shown.isEmpty()) return -1
        val bands = shown.groupBy { it.top }.mapValues { (_, row) -> row.maxOf { it.bottom } }
        val first = shown.first()
        var best = first
        var bestVerticalGap = gap(y, first.top, bands.getValue(first.top))
        var bestHorizontalGap = gap(x, first.left, first.right)
        for (candidate in shown.drop(1)) {
            val rowBottom = bands.getValue(candidate.top)
            val verticalGap = gap(y, candidate.top, rowBottom)
            val horizontalGap = gap(x, candidate.left, candidate.right)
            val better = BloodFolderReorderMath.candidateIsBetter(
                x, y, candidate.left, candidate.top, candidate.right, rowBottom, candidate.position,
                bestVerticalGap, bestHorizontalGap, best.position
            ) {
                compareValues(verticalGap, bestVerticalGap) < 0 ||
                    (verticalGap == bestVerticalGap &&
                        (compareValues(horizontalGap, bestHorizontalGap) < 0 ||
                            (horizontalGap == bestHorizontalGap && candidate.position < best.position)))
            }
            if (better) {
                best = candidate
                bestVerticalGap = verticalGap
                bestHorizontalGap = horizontalGap
            }
        }
        return best.position
    }

    // How far v lies outside [start, end); 0 inside.
    private fun gap(v: Float, start: Float, end: Float): Float = when {
        v < start -> start - v
        v >= end -> v - end
        else -> 0f
    }

    // How far a grid held near one of its ends scrolls this frame: nothing
    // outside the edge bands, faster the deeper the finger is in one, up to
    // maxStep at the very edge and past it. Negative scrolls back toward the
    // start. pos, start and end lie along the grid's scroll axis.
    fun edgeScrollStep(pos: Float, start: Float, end: Float, band: Float, maxStep: Float): Float =
        BloodFolderReorderMath.edgeScrollStep(pos, start, end, band, maxStep) {
            edgeScrollStepKotlin(pos, start, end, band, maxStep)
        }

    private fun edgeScrollStepKotlin(pos: Float, start: Float, end: Float, band: Float, maxStep: Float): Float {
        if (band <= 0f || end - start <= band * 2) return 0f
        val intoStart = start + band - pos
        val intoEnd = pos - (end - band)
        return when {
            intoStart > 0f -> -maxStep * (intoStart / band).coerceAtMost(1f)
            intoEnd > 0f -> maxStep * (intoEnd / band).coerceAtMost(1f)
            else -> 0f
        }
    }

    // Whether the finger sits in an edge band at all (a paged grid flips a
    // page after a hover there): -1 the start, 1 the end, 0 neither.
    fun edgeSide(pos: Float, start: Float, end: Float, band: Float): Int =
        BloodFolderReorderMath.edgeSide(pos, start, end, band) {
            val step = edgeScrollStepKotlin(pos, start, end, band, 1f)
            if (abs(step) > 0f) (if (step < 0f) -1 else 1) else 0
        }
}
