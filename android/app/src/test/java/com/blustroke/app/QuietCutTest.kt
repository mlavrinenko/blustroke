package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pins the quiet-point rule that moves a cap cut off a word boundary. */
class QuietCutTest {
    @Test
    fun `a silent chunk has zero energy and a full-scale square has one`() {
        assertEquals(0f, QuietCut.energy(FloatArray(1600)))
        assertEquals(1f, QuietCut.energy(FloatArray(1600) { 1f }))
    }

    @Test
    fun `a dip at the newest chunk is a cut point`() {
        assertTrue(QuietCut.isCutPoint(listOf(0.4f, 0.3f, 0.2f, 0.005f)))
    }

    @Test
    fun `a quieter chunk behind the newest is not a cut point`() {
        assertFalse(QuietCut.isCutPoint(listOf(0.005f, 0.2f, 0.3f)))
    }

    @Test
    fun `room tone above the floor is not a cut point`() {
        assertFalse(QuietCut.isCutPoint(listOf(0.2f, 0.2f, 0.05f)))
    }

    @Test
    fun `ties keep the newest chunk so the cut stays as late as possible`() {
        assertTrue(QuietCut.isCutPoint(listOf(0.005f, 0.005f)))
    }

    @Test
    fun `the window forgets chunks older than it`() {
        val energies = listOf(0.0f) + List(QuietCut.WINDOW_CHUNKS) { 0.5f } + 0.005f

        assertTrue(QuietCut.isCutPoint(energies))
    }

    @Test
    fun `an empty history is never a cut point`() {
        assertFalse(QuietCut.isCutPoint(emptyList()))
    }
}
