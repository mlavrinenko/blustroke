package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pins the decoding store's token round-trip and the beam-capable families. */
class DecodingTest {
    @Test
    fun `every decoding mode round-trips the token the store writes`() {
        for (mode in DecodingMode.entries) {
            assertEquals(mode, DecodingMode.parse(mode.token))
        }
    }

    @Test
    fun `an absent or unknown stored token falls back to greedy`() {
        assertEquals(DecodingMode.GREEDY, DecodingMode.parse(null))
        assertEquals(DecodingMode.GREEDY, DecodingMode.parse(""))
        assertEquals(DecodingMode.GREEDY, DecodingMode.parse("greedy_search"))
    }

    @Test
    fun `only the transducer families can beam`() {
        assertTrue(ModelFamily.TRANSDUCER.canBeam)
        assertTrue(ModelFamily.NEMO_TRANSDUCER.canBeam)
        assertFalse(ModelFamily.TONE_CTC.canBeam)
        assertFalse(ModelFamily.WHISPER.canBeam)
        assertFalse(ModelFamily.MOONSHINE.canBeam)
        assertFalse(ModelFamily.SENSE_VOICE.canBeam)
    }
}
