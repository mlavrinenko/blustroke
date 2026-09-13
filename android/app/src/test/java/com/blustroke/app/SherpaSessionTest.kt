package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pins the role wiring each catalog family feeds into sherpa config. */
class SherpaSessionTest {
    private fun path(role: String) = "/models/$role"

    @Test
    fun `flush silence covers the right context and stays bounded`() {
        val pad = SherpaSession.flushSilence()

        assertEquals(0.0f, pad.sum())
        assertTrue(pad.size >= SherpaSession.SAMPLE_RATE / 2, "pad covers a right context")
        assertTrue(pad.size <= SherpaSession.SAMPLE_RATE * 2, "pad keeps Stop bounded")
    }

    @Test
    fun `transducer family asks for encoder decoder joiner and tokens`() {
        val asked = mutableListOf<String>()
        val config =
            SherpaSession.modelConfig(ModelFamily.TRANSDUCER) {
                asked += it
                path(it)
            }

        assertEquals(listOf("encoder", "decoder", "joiner", "tokens"), asked)
        assertEquals("/models/encoder", config.transducer.encoder)
        assertEquals("/models/decoder", config.transducer.decoder)
        assertEquals("/models/joiner", config.transducer.joiner)
        assertEquals("/models/tokens", config.tokens)
        assertEquals("", config.toneCtc.model)
    }

    @Test
    fun `tone ctc family asks for one model file and tokens`() {
        val asked = mutableListOf<String>()
        val config =
            SherpaSession.modelConfig(ModelFamily.TONE_CTC) {
                asked += it
                path(it)
            }

        assertEquals(listOf("model", "tokens"), asked)
        assertEquals("/models/model", config.toneCtc.model)
        assertEquals("/models/tokens", config.tokens)
        assertEquals("", config.transducer.encoder)
    }
}
