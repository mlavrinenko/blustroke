package com.blustroke.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the ring buffer's eviction and ordering, away from the Android log. */
class LogRingTest {

    private fun entry(n: Int) = LogEntry(n.toLong(), LogLevel.INFO, "line $n")

    @Test
    fun `entries come back oldest first`() {
        val ring = LogRing(10)
        ring.add(entry(1))
        ring.add(entry(2))
        ring.add(entry(3))
        assertEquals(listOf(1L, 2L, 3L), ring.snapshot().map { it.at })
    }

    @Test
    fun `a full ring evicts the oldest`() {
        val ring = LogRing(3)
        for (n in 1..5) {
            ring.add(entry(n))
        }
        assertEquals(listOf(3L, 4L, 5L), ring.snapshot().map { it.at })
    }

    @Test
    fun `clear empties the buffer but keeps the ring usable`() {
        val ring = LogRing(2)
        ring.add(entry(1))
        ring.add(entry(2))
        ring.clear()
        assertTrue(ring.snapshot().isEmpty())
        ring.add(entry(9))
        assertEquals(listOf(9L), ring.snapshot().map { it.at })
    }

    @Test
    fun `a capacity of one keeps only the newest`() {
        val ring = LogRing(1)
        ring.add(entry(1))
        ring.add(entry(2))
        assertEquals(listOf(2L), ring.snapshot().map { it.at })
    }
}
