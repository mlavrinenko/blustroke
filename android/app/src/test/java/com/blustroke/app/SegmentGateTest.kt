package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pins the link-on-never-types-backwards rule the service applies per segment. */
class SegmentGateTest {
    @Test
    fun `a segment that began with the link up is eligible`() {
        val gate = SegmentGate()

        gate.observe("hello", linked = true)

        assertTrue(gate.eligible())
        assertTrue(gate.close())
    }

    @Test
    fun `a segment that began with the link down stays ineligible when the link arrives`() {
        val gate = SegmentGate()

        gate.observe("hello", linked = false)
        gate.observe("hello world", linked = true)

        assertFalse(gate.eligible())
        assertFalse(gate.close())
    }

    @Test
    fun `a segment that began linked stays eligible after a drop`() {
        val gate = SegmentGate()

        gate.observe("hello", linked = true)
        gate.observe("hello world", linked = false)

        assertTrue(gate.eligible())
        assertTrue(gate.close())
    }

    @Test
    fun `empty text before the first word does not fix eligibility`() {
        val gate = SegmentGate()

        gate.observe("", linked = true)
        gate.observe("hello", linked = false)

        assertFalse(gate.eligible())
    }

    @Test
    fun `the next segment fixes its own eligibility`() {
        val gate = SegmentGate()

        gate.observe("first", linked = false)
        gate.close()
        gate.observe("second", linked = true)

        assertTrue(gate.eligible())
    }

    @Test
    fun `reset lets the next segment start fresh`() {
        val gate = SegmentGate()

        gate.observe("hello", linked = true)
        gate.reset()

        assertFalse(gate.eligible())
        gate.observe("hello again", linked = false)
        assertFalse(gate.eligible())
    }
}
