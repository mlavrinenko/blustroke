package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pins the role wiring each catalog family feeds into sherpa config. */
class SherpaSessionTest {
    private fun path(role: String) = "/models/$role"

    @Test
    fun `nemotron passes the five catalog tags through and leaves the rest unset`() {
        for (tag in listOf("en", "ru", "de", "fr", "es")) {
            assertEquals(tag, nemotronLocale(Language.parse(tag)))
        }
        assertNull(nemotronLocale(Language.parse("zh")))
        assertNull(nemotronLocale(null))
    }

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

        assertTransducerWiring(
            asked,
            config.transducer.encoder,
            config.transducer.decoder,
            config.transducer.joiner,
            config.tokens,
        )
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

    @Test
    fun `transducer honors beam with the measured four active paths`() {
        assertEquals(
            "modified_beam_search" to SherpaSession.BEAM_PATHS,
            SherpaSession.decodingConfig(ModelFamily.TRANSDUCER, DecodingMode.BEAM),
        )
    }

    @Test
    fun `transducer greedy keeps one best path`() {
        assertEquals(
            "greedy_search" to SherpaSession.BEAM_PATHS,
            SherpaSession.decodingConfig(ModelFamily.TRANSDUCER, DecodingMode.GREEDY),
        )
    }

    @Test
    fun `tone ctc refuses beam and stays greedy`() {
        assertEquals(
            "greedy_search" to SherpaSession.BEAM_PATHS,
            SherpaSession.decodingConfig(ModelFamily.TONE_CTC, DecodingMode.BEAM),
        )
    }

    @Test
    fun `nemo transducer honors beam with the measured four active paths`() {
        assertEquals(
            "modified_beam_search" to SherpaSession.BEAM_PATHS,
            SherpaSession.decodingConfig(ModelFamily.NEMO_TRANSDUCER, DecodingMode.BEAM),
        )
    }

    @Test
    fun `nemo transducer greedy keeps one best path`() {
        assertEquals(
            "greedy_search" to SherpaSession.BEAM_PATHS,
            SherpaSession.decodingConfig(ModelFamily.NEMO_TRANSDUCER, DecodingMode.GREEDY),
        )
    }

    @Test
    fun `hotwords force beam on a transducer even when greedy is chosen`() {
        assertEquals(
            "modified_beam_search" to SherpaSession.BEAM_PATHS,
            SherpaSession.decodingConfig(ModelFamily.TRANSDUCER, DecodingMode.GREEDY, hotwords = true),
        )
    }

    @Test
    fun `tone ctc stays greedy with a hotword list`() {
        assertEquals(
            "greedy_search" to SherpaSession.BEAM_PATHS,
            SherpaSession.decodingConfig(ModelFamily.TONE_CTC, DecodingMode.GREEDY, hotwords = true),
        )
    }

    @Test
    fun `a biased transducer carries the modeling unit and vocab`() {
        val config =
            SherpaSession.modelConfig(
                ModelFamily.TRANSDUCER,
                modelingUnit = "bpe",
                bpeVocab = "/hotwords/librispeech-500.vocab",
            ) { path(it) }

        assertEquals("bpe", config.modelingUnit)
        assertEquals("/hotwords/librispeech-500.vocab", config.bpeVocab)
    }
}
