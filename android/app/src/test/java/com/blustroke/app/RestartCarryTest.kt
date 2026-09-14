package com.blustroke.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the restart decision the service makes without an Android runtime. */
class RestartCarryTest {
    @Test
    fun `a link restart carries the transcript`() {
        val carry = RestartCarry.of(freshLink = true, display = "hello world")

        assertTrue(carry.continues)
        assertEquals("hello world", carry.transcript)
    }

    @Test
    fun `a profile or model switch starts fresh`() {
        val carry = RestartCarry.of(freshLink = false, display = "hello world")

        assertFalse(carry.continues)
        assertEquals("", carry.transcript)
    }

    @Test
    fun `an empty display carries nothing to seed`() {
        val carry = RestartCarry.of(freshLink = true, display = "")

        assertTrue(carry.continues)
        assertEquals("", carry.transcript)
    }

    @Test
    fun `fresh is the empty non-continuing default`() {
        assertEquals("", RestartCarry.FRESH.transcript)
        assertFalse(RestartCarry.FRESH.continues)
    }
}
