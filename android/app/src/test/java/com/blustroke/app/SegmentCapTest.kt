package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Pins the segment-cap tokens, the fallback and the seconds each carries. */
class SegmentCapTest {
    @Test
    fun `an absent or unknown token falls back to the ten second default`() {
        assertEquals(SegmentCap.TEN, SegmentCap.parse(null))
        assertEquals(SegmentCap.TEN, SegmentCap.parse("nonsense"))
    }

    @Test
    fun `every token round-trips`() {
        for (cap in SegmentCap.entries) {
            assertEquals(cap, SegmentCap.parse(cap.token))
        }
    }

    @Test
    fun `the default is ten seconds and until-pause carries none`() {
        assertEquals(10f, SegmentCap.TEN.seconds)
        assertNull(SegmentCap.UNTIL_PAUSE.seconds)
    }
}
