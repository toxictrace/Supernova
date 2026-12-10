package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GeneratedPackIconMathTest {

    @Test
    fun foregroundScaleIsIndependentOfTheSelectedShape() {
        assertEquals(0.72f, IconRenderer.generatedPackForegroundFraction(1f), 0.0001f)
        assertEquals(0.72f, IconRenderer.generatedPackForegroundFraction(0.9f), 0.0001f)
        assertEquals(0.72f, IconRenderer.generatedPackForegroundFraction(0.72f), 0.0001f)
    }

    @Test
    fun packScaleCanReduceForegroundSize() {
        assertEquals(0.5f, IconRenderer.generatedPackForegroundFraction(0.5f), 0.0001f)
    }

    @Test
    fun packScaleIsClampedToTheSupportedRange() {
        assertEquals(0.05f, IconRenderer.generatedPackForegroundFraction(0f), 0.0001f)
        assertEquals(0.72f, IconRenderer.generatedPackForegroundFraction(2f), 0.0001f)
    }
}
