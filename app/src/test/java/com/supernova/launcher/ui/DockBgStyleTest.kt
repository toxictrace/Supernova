package com.supernova.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DockBgStyleTest {

    // A dock saved with the removed Pill style keeps a background.
    @Test
    fun removedPillReadsAsRounded() {
        assertEquals(DockBgStyle.ROUNDED, DockBgStyle.fromName("PILL"))
        assertEquals(DockBgStyle.ROUNDED, DockBgStyle.fromName("pill"))
    }

    @Test
    fun unknownStillFallsBackToNone() {
        assertEquals(DockBgStyle.NONE, DockBgStyle.fromName("SPARKLY"))
        assertEquals(DockBgStyle.SQUARE, DockBgStyle.fromName("SQUARE"))
    }

    @Test
    fun onlyPlainShapesUseOpacity() {
        assertEquals(false, DockBgStyle.BODY.usesOpacity)
        assertEquals(false, DockBgStyle.GLASS.usesOpacity)
        assertEquals(false, DockBgStyle.NONE.usesOpacity)
        assertEquals(true, DockBgStyle.RECTANGLE.usesOpacity)
        assertEquals(true, DockBgStyle.ROUNDED.usesOpacity)
        assertEquals(true, DockBgStyle.CARD.usesOpacity)
    }

    @Test
    fun housingHasItsOwnShadow() {
        assertEquals(false, DockBgStyle.BODY.castsShadow)
        assertEquals(false, DockBgStyle.NONE.castsShadow)
        assertEquals(true, DockBgStyle.GLASS.castsShadow)
        assertEquals(true, DockBgStyle.CARD.castsShadow)
    }
}
