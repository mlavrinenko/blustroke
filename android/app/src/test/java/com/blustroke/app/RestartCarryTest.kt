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
    fun `an explicit carry beats the paused screen`() {
        val words = listOf(RecognizedWord("HELLO", 0f, 1f))
        val carry =
            RestartCarry.resume(
                explicit = RestartCarry("restart", words, continues = true),
                paused = true,
                liveText = "on screen",
                liveWords = emptyList(),
                stored = RestartCarry("stored", emptyList(), continues = true),
            )

        assertEquals("restart", carry.transcript)
        assertEquals(words, carry.words)
    }

    @Test
    fun `a paused screen seeds before the stored meta`() {
        val words = listOf(RecognizedWord("HELLO", 0f, 1f))
        val carry =
            RestartCarry.resume(
                explicit = RestartCarry.FRESH,
                paused = true,
                liveText = "on screen",
                liveWords = words,
                stored = RestartCarry("stored", emptyList(), continues = true),
            )

        assertEquals("on screen", carry.transcript)
        assertEquals(words, carry.words)
        assertTrue(carry.continues)
    }

    @Test
    fun `a cold start seeds from the stored meta`() {
        val stored = RestartCarry("stored", emptyList(), continues = true)
        val carry =
            RestartCarry.resume(
                explicit = RestartCarry.FRESH,
                paused = false,
                liveText = "on screen",
                liveWords = emptyList(),
                stored = stored,
            )

        assertEquals(stored, carry)
    }

    @Test
    fun `a fresh start with nothing stored stays fresh`() {
        val carry =
            RestartCarry.resume(
                explicit = RestartCarry.FRESH,
                paused = false,
                liveText = "",
                liveWords = emptyList(),
                stored = null,
            )

        assertEquals(RestartCarry.FRESH, carry)
    }

    @Test
    fun `fresh is the empty non-continuing default`() {
        assertEquals("", RestartCarry.FRESH.transcript)
        assertTrue(RestartCarry.FRESH.words.isEmpty())
        assertFalse(RestartCarry.FRESH.continues)
    }
}
