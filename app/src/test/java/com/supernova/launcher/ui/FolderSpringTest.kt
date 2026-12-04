package com.supernova.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSpringTest {
    @Test
    fun startsClosedAndSettlesOpen() {
        assertEquals(0f, FolderSpring.at(0f), 0f)
        assertEquals(1f, FolderSpring.at(1f), 0f)
        assertEquals(1f, FolderSpring.at(0.999f), 0.005f)
    }

    @Test
    fun goesSlightlyPastTheEnd() {
        val peak = (0..100).maxOf { FolderSpring.at(it / 100f) }
        assertTrue("peak $peak", peak > 1.005f && peak < 1.03f)
    }

    @Test
    fun startsPromptlyAndDoesNotFinishTooSoon() {
        assertTrue(FolderSpring.at(0.1f) in 0.1f..0.3f)
        assertTrue(FolderSpring.at(0.25f) in 0.5f..0.75f)
    }
}
