package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals

/** Pins the per-model blend the Models row reads. */
class MeasuredModelsTest {
    @Test
    fun `the first observation is stored alone`() {
        assertEquals(0.12, blendRtf(previous = null, observed = 0.12), 1e-9)
    }

    @Test
    fun `later observations blend a quarter at a time`() {
        assertEquals((0.12 * 3 + 0.20) / 4, blendRtf(previous = 0.12, observed = 0.20), 1e-9)
    }

    @Test
    fun `an implausible rtf is clamped to a sane range`() {
        assertEquals(RTF_MIN, blendRtf(previous = null, observed = 0.0), 1e-9)
        assertEquals(RTF_MAX, blendRtf(previous = null, observed = 100.0), 1e-9)
    }

    @Test
    fun `peak rss only rises`() {
        assertEquals(320.0, blendPeakRss(previousMb = null, observedMb = 320.0), 1e-9)
        assertEquals(320.0, blendPeakRss(previousMb = 320.0, observedMb = 200.0), 1e-9)
        assertEquals(400.0, blendPeakRss(previousMb = 320.0, observedMb = 400.0), 1e-9)
    }
}
