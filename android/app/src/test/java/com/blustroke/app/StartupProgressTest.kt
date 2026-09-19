package com.blustroke.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The startup estimate: the process's RAM climb from the pre-build baseline to
 * the catalog's measured peak, as a fill the Listen button can draw.
 */
class StartupProgressTest {
    @Test
    fun `the climb is a monotonic fraction of the catalog peak`() {
        val progress = StartupProgress(targetMb = 320.0, baselineMb = 120.0)
        assertEquals(StartupProgress.FLOOR, progress.observe(120.0)!!, 1e-5f)
        assertEquals(0.5f, progress.observe(220.0)!!, 1e-5f)
        // A dip (the allocator giving a buffer back) never walks the bar back.
        assertEquals(0.5f, progress.observe(180.0)!!, 1e-5f)
        // The estimate stops short of done: only the phase flip completes it.
        assertEquals(StartupProgress.CEILING, progress.observe(400.0)!!, 1e-5f)
    }

    @Test
    fun `no baseline or no room to grow means no estimate`() {
        assertNull(StartupProgress(targetMb = 320.0, baselineMb = 0.0).observe(150.0))
        assertNull(StartupProgress(targetMb = 320.0, baselineMb = 320.0).observe(150.0))
        assertNull(StartupProgress(targetMb = 0.0, baselineMb = 120.0).observe(150.0))
    }

    @Test
    fun `an unreadable rss keeps the last estimate`() {
        val progress = StartupProgress(targetMb = 320.0, baselineMb = 120.0)
        progress.observe(220.0)
        assertEquals(0.5f, progress.observe(0.0)!!, 1e-5f)
    }
}
