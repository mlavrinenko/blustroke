package com.blustroke.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the restart decision the service makes without an Android runtime. */
class RestartCarryTest {
    @Test
    fun `a carry restart carries the transcript`() {
        val carry = RestartCarry.of(carryTranscript = true, display = "hello world")

        assertTrue(carry.continues)
        assertEquals("hello world", carry.transcript)
    }

    @Test
    fun `a device or model switch starts fresh`() {
        val carry = RestartCarry.of(carryTranscript = false, display = "hello world")

        assertFalse(carry.continues)
        assertEquals("", carry.transcript)
    }

    @Test
    fun `an empty display carries nothing to seed`() {
        val carry = RestartCarry.of(carryTranscript = true, display = "")

        assertTrue(carry.continues)
        assertEquals("", carry.transcript)
    }

    @Test
    fun `a carry restart carries the word timeline`() {
        val words = listOf(RecognizedWord("HELLO", 0f, 1f))
        val carry = RestartCarry.of(carryTranscript = true, display = "hello world", words = words)

        assertTrue(carry.continues)
        assertEquals(words, carry.words)
    }

    @Test
    fun `a device or model switch drops the word timeline`() {
        val carry =
            RestartCarry.of(
                carryTranscript = false,
                display = "hello world",
                words = listOf(RecognizedWord("HELLO", 0f, 1f)),
            )

        assertFalse(carry.continues)
        assertTrue(carry.words.isEmpty())
    }

    @Test
    fun `fresh is the empty non-continuing default`() {
        assertEquals("", RestartCarry.FRESH.transcript)
        assertTrue(RestartCarry.FRESH.words.isEmpty())
        assertFalse(RestartCarry.FRESH.continues)
    }
}
