package com.supernova.launcher.data

import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import kotlin.math.sqrt
import kotlin.math.roundToInt

// Normalize icon size (#332): how far to shrink an icon that is not adaptive
// so its visible area keeps within the Material icon guidelines - a round
// icon to about 66% of its box, a square one to about 65%, and a shape in
// between on a line from one to the other. It never enlarges: an icon that
// already covers less than that keeps its size (scale 1). The visible area is
// the convex hull of the pixels at least ALPHA_MIN opaque, as Android's
// launcher measures it.
object IconNormalizer {

    data class ContentTransform(
        val scale: Float,
        val centerX: Float,
        val centerY: Float
    )

    // Fit visible legacy artwork to a target fraction without changing its proportions.
    // The caller applies this transform to the complete bitmap, not a cropped copy.
    fun contentTransform(
        alpha: IntArray,
        stride: Int,
        width: Int,
        height: Int,
        targetFraction: Float
    ): ContentTransform {
        require(width > 0 && height > 0 && stride >= width)
        require(alpha.size >= stride * height)
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (alpha[y * stride + x] > ALPHA_MIN) {
                    minX = minOf(minX, x)
                    minY = minOf(minY, y)
                    maxX = maxOf(maxX, x)
                    maxY = maxOf(maxY, y)
                }
            }
        }
        if (maxX < minX || maxY < minY) {
            return ContentTransform(1f, width / 2f, height / 2f)
        }
        val contentWidth = maxX - minX + 1
        val contentHeight = maxY - minY + 1
        val targetSide = minOf(width, height) * targetFraction.coerceIn(0.01f, 1f)
        val scale = targetSide / maxOf(contentWidth, contentHeight).toFloat()
        return ContentTransform(
            scale,
            (minX + maxX + 1) / 2f,
            (minY + maxY + 1) / 2f
        )
    }

    // System-variant Legacy icons may contain a small logo on an opaque,
    // uniform edge-to-edge plate. Alpha bounds alone cannot see that logo.
    // Use a uniform edge-connected background only when detection is unambiguous.
    fun systemLegacyContentTransform(
        pixels: IntArray,
        width: Int,
        height: Int,
        targetFraction: Float
    ): ContentTransform {
        require(width > 0 && height > 0)
        require(pixels.size == width * height)

        val alpha = IntArray(width * height) { pixels[it] ushr ALPHA_SHIFT }
        val visible = contentTransform(alpha, width, width, height, targetFraction)
        val edgeCounts = HashMap<Int, Int>()
        val edgeSums = HashMap<Int, IntArray>()
        var opaqueEdgePixels = 0

        fun sampleEdge(index: Int) {
            val pixel = pixels[index]
            if ((pixel ushr ALPHA_SHIFT) <= 200) return
            val red = (pixel shr 16) and 0xff
            val green = (pixel shr 8) and 0xff
            val blue = pixel and 0xff
            val key = ((red shr 4) shl 8) or ((green shr 4) shl 4) or (blue shr 4)
            edgeCounts[key] = (edgeCounts[key] ?: 0) + 1
            val sum = edgeSums.getOrPut(key) { IntArray(4) }
            sum[0] += red
            sum[1] += green
            sum[2] += blue
            sum[3]++
            opaqueEdgePixels++
        }

        for (x in 0 until width) {
            sampleEdge(x)
            if (height > 1) sampleEdge((height - 1) * width + x)
        }
        for (y in 1 until height - 1) {
            sampleEdge(y * width)
            if (width > 1) sampleEdge(y * width + width - 1)
        }

        val perimeter = (2 * width + 2 * height - 4).coerceAtLeast(1)
        if (opaqueEdgePixels < perimeter * 0.75f) return visible
        val dominantKey = edgeCounts.maxByOrNull { it.value }?.key ?: return visible
        if (edgeCounts.getValue(dominantKey) < opaqueEdgePixels * 0.65f) return visible

        val dominant = edgeSums.getValue(dominantKey)
        val backgroundRed = dominant[0] / dominant[3]
        val backgroundGreen = dominant[1] / dominant[3]
        val backgroundBlue = dominant[2] / dominant[3]

        fun isBackground(index: Int): Boolean {
            val pixel = pixels[index]
            if ((pixel ushr ALPHA_SHIFT) <= ALPHA_MIN) return false
            val red = (pixel shr 16) and 0xff
            val green = (pixel shr 8) and 0xff
            val blue = pixel and 0xff
            return kotlin.math.abs(red - backgroundRed) <= EDGE_COLOR_TOLERANCE &&
                kotlin.math.abs(green - backgroundGreen) <= EDGE_COLOR_TOLERANCE &&
                kotlin.math.abs(blue - backgroundBlue) <= EDGE_COLOR_TOLERANCE
        }

        val background = BooleanArray(width * height)
        val queue = IntArray(width * height)
        var head = 0
        var tail = 0
        fun addBackground(index: Int) {
            if (!background[index] && isBackground(index)) {
                background[index] = true
                queue[tail++] = index
            }
        }

        for (x in 0 until width) {
            addBackground(x)
            if (height > 1) addBackground((height - 1) * width + x)
        }
        for (y in 1 until height - 1) {
            addBackground(y * width)
            if (width > 1) addBackground(y * width + width - 1)
        }

        var touchesLeft = false
        var touchesTop = false
        var touchesRight = false
        var touchesBottom = false
        while (head < tail) {
            val index = queue[head++]
            val x = index % width
            val y = index / width
            if (x == 0) touchesLeft = true
            if (x == width - 1) touchesRight = true
            if (y == 0) touchesTop = true
            if (y == height - 1) touchesBottom = true
            if (x > 0) addBackground(index - 1)
            if (x + 1 < width) addBackground(index + 1)
            if (y > 0) addBackground(index - width)
            if (y + 1 < height) addBackground(index + width)
        }
        if (!touchesLeft || !touchesTop || !touchesRight || !touchesBottom) return visible

        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        var foregroundPixels = 0
        for (index in pixels.indices) {
            if ((pixels[index] ushr ALPHA_SHIFT) <= ALPHA_MIN || background[index]) continue
            foregroundPixels++
            val x = index % width
            val y = index / width
            minX = minOf(minX, x)
            minY = minOf(minY, y)
            maxX = maxOf(maxX, x)
            maxY = maxOf(maxY, y)
        }
        if (foregroundPixels < MIN_FOREGROUND_PIXELS || maxX < minX || maxY < minY) return visible
        if (minX <= 1 || minY <= 1 || maxX >= width - 2 || maxY >= height - 2) return visible

        val foregroundWidth = maxX - minX + 1
        val foregroundHeight = maxY - minY + 1
        var alphaMinX = width
        var alphaMinY = height
        var alphaMaxX = -1
        var alphaMaxY = -1
        for (index in alpha.indices) {
            if (alpha[index] <= ALPHA_MIN) continue
            val x = index % width
            val y = index / width
            alphaMinX = minOf(alphaMinX, x)
            alphaMinY = minOf(alphaMinY, y)
            alphaMaxX = maxOf(alphaMaxX, x)
            alphaMaxY = maxOf(alphaMaxY, y)
        }
        if (alphaMaxX < alphaMinX || alphaMaxY < alphaMinY) return visible
        val originalSpan = maxOf(alphaMaxX - alphaMinX + 1, alphaMaxY - alphaMinY + 1)
        if (maxOf(foregroundWidth, foregroundHeight) >= originalSpan * 0.85f) return visible

        val targetSide = minOf(width, height) * targetFraction.coerceIn(0.01f, 1f)
        return ContentTransform(
            targetSide / maxOf(foregroundWidth, foregroundHeight).toFloat(),
            (minX + maxX + 1) / 2f,
            (minY + maxY + 1) / 2f
        )
    }

    // The scale (at most 1) for the drawable drawn into a box `side` pixels
    // across, keeping its own proportions.
    fun scale(source: Drawable, side: Int): Float {
        var width = source.intrinsicWidth.takeIf { it > 0 } ?: side
        var height = source.intrinsicHeight.takeIf { it > 0 } ?: side
        val longer = maxOf(width, height)
        width = (width.toLong() * side / longer).toInt().coerceAtLeast(1)
        height = (height.toLong() * side / longer).toInt().coerceAtLeast(1)
        val bitmap = createBitmap(side, side)
        val bounds = source.copyBounds()
        source.setBounds(0, 0, width, height)
        source.draw(Canvas(bitmap))
        source.bounds = bounds
        val pixels = IntArray(side * side)
        bitmap.getPixels(pixels, 0, side, 0, 0, side, side)
        bitmap.recycle()
        return scale(IntArray(pixels.size) { pixels[it] ushr ALPHA_SHIFT }, side, width, height)
    }

    // The same from alpha values (0-255), row by row with `stride` per row,
    // of a picture `width` by `height`.
    fun scale(alpha: IntArray, stride: Int, width: Int, height: Int): Float {
        val left = FloatArray(height) { -1f }
        val right = FloatArray(height) { -1f }
        var minX = width + 1
        var maxX = -1
        var top = -1
        var bottom = -1
        for (y in 0 until height) {
            val first = (0 until width).firstOrNull { alpha[y * stride + it] > ALPHA_MIN } ?: -1
            val last = (width - 1 downTo 0).firstOrNull { alpha[y * stride + it] > ALPHA_MIN } ?: -1
            left[y] = first.toFloat()
            right[y] = last.toFloat()
            if (first != -1) {
                bottom = y
                if (top == -1) top = y
                minX = minOf(minX, first)
                maxX = maxOf(maxX, last)
            }
        }
        if (top == -1 || maxX == -1) return 1f
        convex(left, 1, top, bottom)
        convex(right, -1, top, bottom)
        var area = 0f
        for (y in top..bottom) {
            if (left[y] <= -1f) continue
            area += right[y] - left[y] + 1
        }
        val rectArea = (bottom + 1 - top).toFloat() * (maxX + 1 - minX)
        val hullByRect = area / rectArea
        val allowed = if (hullByRect < CIRCLE_AREA_BY_RECT) {
            MAX_CIRCLE_AREA
        } else {
            MAX_SQUARE_AREA + SQUARE_SLOPE * (1 - hullByRect)
        }
        val share = area / (width.toFloat() * height)
        return if (share > allowed) sqrt(allowed / share) else 1f
    }

    // Turns one side's row edges into that side of the convex hull: an edge
    // that dents in (a concave turn) is replaced by the straight line past it.
    // `direction` is 1 for the left edges and -1 for the right.
    private fun convex(edges: FloatArray, direction: Int, top: Int, bottom: Int) {
        val angles = FloatArray(edges.size)
        var last = -1
        var lastAngle = Float.MAX_VALUE
        for (i in top + 1..bottom) {
            if (edges[i] <= -1f) continue
            val start = when {
                lastAngle == Float.MAX_VALUE -> top
                // A concave turn: back up until the line to row i turns convex.
                ((edges[i] - edges[last]) / (i - last) - lastAngle) * direction < 0 ->
                    (last - 1 downTo top).firstOrNull { from ->
                        ((edges[i] - edges[from]) / (i - from) - angles[from]) * direction >= 0
                    } ?: top
                else -> last
            }
            lastAngle = (edges[i] - edges[start]) / (i - start)
            for (j in start until i) {
                angles[j] = lastAngle
                edges[j] = edges[start] + lastAngle * (j - start)
            }
            last = i
        }
    }

    // Select the most frequent opaque colour for the System Legacy square plate.
    // Nearby shades share a 4-bit RGB bucket to avoid splitting antialiased colours.
    fun systemLegacyPlateColor(pixels: IntArray): Int {
        if (pixels.isEmpty()) return DEFAULT_PLATE_COLOR
        val counts = HashMap<Int, Long>()
        val sums = HashMap<Int, LongArray>()
        for (pixel in pixels) {
            val alpha = (pixel ushr ALPHA_SHIFT) and 0xff
            if (alpha < 96) continue
            val red = (pixel ushr 16) and 0xff
            val green = (pixel ushr 8) and 0xff
            val blue = pixel and 0xff
            val key = ((red shr 4) shl 8) or ((green shr 4) shl 4) or (blue shr 4)
            counts[key] = (counts[key] ?: 0L) + alpha
            val sum = sums.getOrPut(key) { LongArray(4) }
            sum[0] += red.toLong() * alpha
            sum[1] += green.toLong() * alpha
            sum[2] += blue.toLong() * alpha
            sum[3] += alpha.toLong()
        }
        val key = counts.maxByOrNull { it.value }?.key ?: return DEFAULT_PLATE_COLOR
        val sum = sums.getValue(key)
        val weight = sum[3].coerceAtLeast(1L)
        val red = (sum[0].toFloat() / weight).roundToInt().coerceIn(0, 255)
        val green = (sum[1].toFloat() / weight).roundToInt().coerceIn(0, 255)
        val blue = (sum[2].toFloat() / weight).roundToInt().coerceIn(0, 255)
        var plateRed = (red * PLATE_DARKEN_FACTOR).roundToInt().coerceIn(0, 255)
        var plateGreen = (green * PLATE_DARKEN_FACTOR).roundToInt().coerceIn(0, 255)
        var plateBlue = (blue * PLATE_DARKEN_FACTOR).roundToInt().coerceIn(0, 255)
        if (plateRed == red && plateGreen == green && plateBlue == blue) {
            plateRed = (red + PLATE_LIGHTEN_STEP).coerceAtMost(255)
            plateGreen = (green + PLATE_LIGHTEN_STEP).coerceAtMost(255)
            plateBlue = (blue + PLATE_LIGHTEN_STEP).coerceAtMost(255)
        }
        return (0xff shl 24) or (plateRed shl 16) or (plateGreen shl 8) or plateBlue
    }

    private const val EDGE_COLOR_TOLERANCE = 24
    private const val MIN_FOREGROUND_PIXELS = 8
    private const val ALPHA_SHIFT = 24
    private const val ALPHA_MIN = 40
    private const val PLATE_DARKEN_FACTOR = 0.78f
    private const val PLATE_LIGHTEN_STEP = 48
    private const val DEFAULT_PLATE_COLOR = 0xfff3f3f3.toInt()

    // A hull filling less of its bounds than a circle does counts as round.
    private const val CIRCLE_AREA_BY_RECT = Math.PI.toFloat() / 4f

    // The largest share of its box a round icon may cover (380/576), and a
    // square one (375/576), plus how much more a shape between them may.
    private const val MAX_CIRCLE_AREA = 380f / 576f
    private const val MAX_SQUARE_AREA = 375f / 576f
    private const val SQUARE_SLOPE = 0.040449437f
}
