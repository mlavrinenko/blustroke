package com.blustroke.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The learned startup duration and the fill it drives: a prior-run estimate so
 * the Listen button fills from the first frame instead of waiting for a
 * measurable signal.
 */
class StartupTimingTest {
    @Test
    fun `the first successful start seeds the estimate`() {
        assertEquals(3_200L, blendStartupMs(previousMs = null, observedMs = 3_200L))
    }

    @Test
    fun `later starts take a quarter weight`() {
        assertEquals(3_000L, blendStartupMs(previousMs = 3_200L, observedMs = 2_400L))
    }

    @Test
    fun `observations are clamped to a sane range`() {
        assertEquals(STARTUP_MIN_MS, blendStartupMs(previousMs = null, observedMs = 1L))
        assertEquals(STARTUP_MAX_MS, blendStartupMs(previousMs = null, observedMs = 99_999_999L))
    }

    @Test
    fun `the fill floors at the start and caps short of done`() {
        assertEquals(STARTUP_FILL_FLOOR, startupFill(elapsedMs = 0L, expectedMs = 3_000L), 1e-6f)
        assertEquals(0.5f, startupFill(elapsedMs = 1_500L, expectedMs = 3_000L), 1e-6f)
        assertEquals(STARTUP_FILL_CEILING, startupFill(elapsedMs = 30_000L, expectedMs = 3_000L), 1e-6f)
    }

    @Test
    fun `the default scales with the pair and errs long of the measured init`() {
        // The shipped 73 MB zipformer measured ~3.0 s, so the default must
        // exceed that for the same bytes and add the fixed overhead.
        assertTrue(defaultStartupMs(73) > 3_000L)
        assertEquals(STARTUP_BASE_MS + 73 * STARTUP_MS_PER_MB, defaultStartupMs(73))
        assertEquals(STARTUP_BASE_MS + 208 * STARTUP_MS_PER_MB, defaultStartupMs(73, 135))
    }

    @Test
    fun `the default is clamped to the sane maximum`() {
        assertEquals(STARTUP_MAX_MS, defaultStartupMs(10_000))
    }
}
