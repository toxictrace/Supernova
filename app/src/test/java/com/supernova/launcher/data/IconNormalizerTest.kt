package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sqrt

// Normalize icon size (#332): a full square or disc shrinks to the Material
// guideline share of its box, an icon already inside it keeps its size.
class IconNormalizerTest {

    private val size = 192

    private fun alpha(paint: (x: Int, y: Int) -> Boolean): IntArray =
        IntArray(size * size) { if (paint(it % size, it / size)) 255 else 0 }

    private fun scale(paint: (x: Int, y: Int) -> Boolean) =
        IconNormalizer.scale(alpha(paint), size, size, size)

    private fun inDisc(x: Int, y: Int, radius: Float): Boolean {
        val (dx, dy) = x + 0.5f - size / 2f to y + 0.5f - size / 2f
        return dx * dx + dy * dy <= radius * radius
    }

    @Test
    fun fullSquareShrinksToTheSquareShare() {
        assertEquals(sqrt(375f / 576f), scale { _, _ -> true }, 0.005f)
    }

    @Test
    fun fullDiscShrinksToTheRoundShare() {
        val disc = scale { x, y -> inDisc(x, y, size / 2f) }
        // A disc's hull is about a quarter-circle short of its bounds.
        assertEquals(sqrt((380f / 576f) / (Math.PI.toFloat() / 4f)), disc, 0.02f)
    }

    @Test
    fun smallIconKeepsItsSize() {
        assertEquals(1f, scale { x, y -> x in 48 until 144 && y in 48 until 144 }, 0f)
    }

    @Test
    fun thinRingCountsItsHullNotItsInk() {
        // Line art: a ring is measured by the disc it outlines.
        val ring = scale { x, y -> inDisc(x, y, size / 2f) && !inDisc(x, y, size / 2f - 6) }
        val disc = scale { x, y -> inDisc(x, y, size / 2f) }
        assertEquals(disc, ring, 0.01f)
    }

    @Test
    fun visibleLegacyBoundsAreNormalizedAndCentered() {
        val alpha = IntArray(size * size)
        for (y in 17 until 153) {
            for (x in 17 until 151) alpha[y * size + x] = 255
        }
        val transform = IconNormalizer.contentTransform(alpha, size, size, size, 0.72f)
        assertEquals(0.72f * size / 136f, transform.scale, 0.0001f)
        assertEquals(84f, transform.centerX, 0f)
        assertEquals(85f, transform.centerY, 0f)
    }

    @Test
    fun smallLegacyArtworkIsEnlargedWithoutChangingItsCenter() {
        val alpha = IntArray(size * size)
        for (y in 54 until 138) {
            for (x in 54 until 138) alpha[y * size + x] = 255
        }
        val transform = IconNormalizer.contentTransform(alpha, size, size, size, 0.72f)
        assertEquals(0.72f * size / 84f, transform.scale, 0.0001f)
        assertEquals(96f, transform.centerX, 0f)
        assertEquals(96f, transform.centerY, 0f)
    }

    @Test
    fun systemLegacyContentFillsTheTargetFrame() {
        val alpha = IntArray(size * size)
        for (y in 17 until 153) {
            for (x in 17 until 151) alpha[y * size + x] = 255
        }
        val transform = IconNormalizer.contentTransform(alpha, size, size, size, 1f)
        assertEquals(size.toFloat() / 136f, transform.scale, 0.0001f)
    }

    @Test
    fun systemLegacyOpaqueUniformPlateUsesLogoBounds() {
        val pixels = IntArray(size * size) { 0xff203040.toInt() }
        for (y in 58 until 134) {
            for (x in 60 until 132) pixels[y * size + x] = 0xfff0f0f0.toInt()
        }
        val transform = IconNormalizer.systemLegacyContentTransform(pixels, size, size, 1f)
        assertEquals(size.toFloat() / 76f, transform.scale, 0.0001f)
        assertEquals(96f, transform.centerX, 0f)
        assertEquals(96f, transform.centerY, 0f)
    }

    @Test
    fun systemLegacyNonUniformOpaqueArtworkKeepsFullBounds() {
        val pixels = IntArray(size * size) { index ->
            if (((index % size) + (index / size)) % 2 == 0) 0xff203040.toInt()
            else 0xffd0c0b0.toInt()
        }
        val transform = IconNormalizer.systemLegacyContentTransform(pixels, size, size, 1f)
        assertEquals(1f, transform.scale, 0f)
        assertEquals(size / 2f, transform.centerX, 0f)
        assertEquals(size / 2f, transform.centerY, 0f)
    }

    @Test
    fun systemLegacyTransparentMarginsUseVisibleBounds() {
        val pixels = IntArray(size * size)
        for (y in 54 until 138) {
            for (x in 54 until 138) pixels[y * size + x] = 0xffffffff.toInt()
        }
        val transform = IconNormalizer.systemLegacyContentTransform(pixels, size, size, 1f)
        assertEquals(size.toFloat() / 84f, transform.scale, 0.0001f)
        assertEquals(96f, transform.centerX, 0f)
        assertEquals(96f, transform.centerY, 0f)
    }

    @Test
    fun systemLegacyPlateUsesDominantOpaqueColourAndDarkensIt() {
        val pixels = IntArray(size * size) { 0xffc02020.toInt() }
        for (index in 0 until 100) pixels[index] = 0xff204060.toInt()
        val color = IconNormalizer.systemLegacyPlateColor(pixels)
        assertEquals(0xff961919.toInt(), color)
    }

    @Test
    fun systemLegacyBlackPlateLightensWhenDarkeningChangesNothing() {
        val pixels = IntArray(size * size) { 0xff000000.toInt() }
        assertEquals(0xff303030.toInt(), IconNormalizer.systemLegacyPlateColor(pixels))
    }

    @Test
    fun emptyVisibleBoundsKeepOriginalGeometry() {
        val transform = IconNormalizer.contentTransform(IntArray(size * size), size, size, size, 0.72f)
        assertEquals(1f, transform.scale, 0f)
        assertEquals(size / 2f, transform.centerX, 0f)
        assertEquals(size / 2f, transform.centerY, 0f)
    }

    @Test
    fun emptyPictureKeepsItsSize() {
        assertEquals(1f, scale { _, _ -> false }, 0f)
    }
}
