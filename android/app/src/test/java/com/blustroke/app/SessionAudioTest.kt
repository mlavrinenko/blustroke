package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pins [SessionAudio]'s bound and its offset without a device: the buffer that
 * feeds an on-demand re-diarization must never grow past its cap, and a
 * snapshot's times must still be placeable on the session clock.
 */
class SessionAudioTest {
    @Test
    fun `a snapshot returns the appended audio in order`() {
        val audio = SessionAudio(maxSeconds = 2f, sampleRate = 4)

        audio.append(floatArrayOf(1f, 2f, 3f, 4f))
        audio.append(floatArrayOf(5f, 6f, 7f, 8f))

        assertContentEquals(floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f), audio.snapshot())
        assertEquals(2f, audio.seconds())
        assertFalse(audio.isEmpty())
    }

    @Test
    fun `the bound drops the oldest audio and advances the base`() {
        val audio = SessionAudio(maxSeconds = 2f, sampleRate = 4)

        audio.append(floatArrayOf(1f, 2f, 3f, 4f))
        audio.append(floatArrayOf(5f, 6f, 7f, 8f))
        audio.append(floatArrayOf(9f, 10f, 11f, 12f))

        assertEquals(2f, audio.seconds())
        assertEquals(1f, audio.baseSeconds)
        assertContentEquals(floatArrayOf(5f, 6f, 7f, 8f, 9f, 10f, 11f, 12f), audio.snapshot())
    }

    @Test
    fun `an empty chunk changes nothing`() {
        val audio = SessionAudio(maxSeconds = 1f, sampleRate = 4)

        audio.append(FloatArray(0))

        assertTrue(audio.isEmpty())
        assertEquals(0f, audio.baseSeconds)
        assertContentEquals(FloatArray(0), audio.snapshot())
    }

    @Test
    fun `clear releases the audio and restarts the clock`() {
        val audio = SessionAudio(maxSeconds = 2f, sampleRate = 4)

        audio.append(floatArrayOf(1f, 2f, 3f, 4f))
        audio.append(floatArrayOf(5f, 6f, 7f, 8f))
        audio.append(floatArrayOf(9f, 10f, 11f, 12f))
        audio.clear()

        assertTrue(audio.isEmpty())
        assertEquals(0f, audio.baseSeconds)
        assertEquals(0, audio.snapshot().size)
    }
}
