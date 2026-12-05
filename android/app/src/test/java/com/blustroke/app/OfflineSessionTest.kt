package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Pins the role wiring each offline catalog family feeds into sherpa config. */
class OfflineSessionTest {
    private fun path(role: String) = "/models/$role"

    private fun entry(
        family: ModelFamily,
        languages: List<String> = listOf("en"),
    ) = ModelEntry(
        id = "pass",
        name = "pass",
        sizeMb = 1,
        mode = ModelMode.OFFLINE,
        family = family,
        languages = LanguageCoverage(languages.map { Language.parse(it) }, mixing = false),
        rtf = 0.0,
        memoryMb = 0,
        isDefault = false,
        files = emptyList(),
    )

    @Test
    fun `moonshine asks for encoder merged decoder and tokens`() {
        val asked = mutableListOf<String>()
        val config =
            offlineModelConfig(entry(ModelFamily.MOONSHINE)) {
                asked += it
                path(it)
            }

        assertEquals(listOf("encoder", "decoder", "tokens"), asked)
        assertEquals("/models/encoder", config.moonshine.encoder)
        assertEquals("/models/decoder", config.moonshine.mergedDecoder)
        assertEquals("/models/tokens", config.tokens)
    }

    @Test
    fun `sense voice asks for one model file and tokens and detects the language`() {
        val asked = mutableListOf<String>()
        val config =
            offlineModelConfig(entry(ModelFamily.SENSE_VOICE, listOf("en", "zh"))) {
                asked += it
                path(it)
            }

        assertEquals(listOf("model", "tokens"), asked)
        assertEquals("/models/model", config.senseVoice.model)
        assertEquals("", config.senseVoice.language)
        assertEquals("/models/tokens", config.tokens)
    }

    @Test
    fun `whisper asks for encoder decoder and tokens and pins a single language`() {
        val asked = mutableListOf<String>()
        val config =
            offlineModelConfig(entry(ModelFamily.WHISPER), Language.parse("ru")) {
                asked += it
                path(it)
            }

        assertEquals(listOf("encoder", "decoder", "tokens"), asked)
        assertEquals("/models/encoder", config.whisper.encoder)
        assertEquals("/models/decoder", config.whisper.decoder)
        assertEquals("en", config.whisper.language)
        assertEquals("/models/tokens", config.tokens)
    }

    @Test
    fun `a multilingual whisper takes the active device's first language as the hint`() {
        val config =
            offlineModelConfig(entry(ModelFamily.WHISPER, listOf("en", "ru", "zh")), Language.parse("ru")) {
                path(it)
            }

        assertEquals("ru", config.whisper.language)
    }

    @Test
    fun `a multilingual whisper auto-detects when the device names no language`() {
        val config = offlineModelConfig(entry(ModelFamily.WHISPER, listOf("en", "ru"))) { path(it) }

        assertEquals("", config.whisper.language)
    }

    @Test
    fun `a hint outside the coverage falls back to auto-detect`() {
        val config =
            offlineModelConfig(entry(ModelFamily.WHISPER, listOf("en", "ru")), Language.parse("zh")) {
                path(it)
            }

        assertEquals("", config.whisper.language)
    }

    @Test
    fun `a streaming family is refused as an offline config`() {
        assertFailsWith<IllegalStateException> {
            offlineModelConfig(entry(ModelFamily.TRANSDUCER)) { path(it) }
        }
    }

    @Test
    fun `qwen3 asks for frontend encoder decoder and tokenizer`() {
        val asked = mutableListOf<String>()
        val config =
            offlineModelConfig(entry(ModelFamily.QWEN3_ASR, listOf("en", "zh"))) {
                asked += it
                path(it)
            }

        assertEquals(listOf("conv-frontend", "encoder", "decoder", "tokenizer"), asked)
        assertEquals("/models/conv-frontend", config.qwen3Asr.convFrontend)
        assertEquals("/models/encoder", config.qwen3Asr.encoder)
        assertEquals("/models/decoder", config.qwen3Asr.decoder)
        assertEquals("/models/tokenizer", config.qwen3Asr.tokenizer)
        assertEquals("", config.tokens)
    }

    @Test
    fun `nemo transducer asks for encoder decoder joiner and tokens and names its model type`() {
        val asked = mutableListOf<String>()
        val config =
            offlineModelConfig(entry(ModelFamily.NEMO_TRANSDUCER, listOf("ru", "en"))) {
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
        assertEquals("nemo_transducer", config.modelType)
    }

    @Test
    fun `only sense voice is declared to report token times`() {
        assertEquals(true, ModelFamily.SENSE_VOICE.reportsTokenTimes)
        assertEquals(false, ModelFamily.WHISPER.reportsTokenTimes)
        assertEquals(false, ModelFamily.MOONSHINE.reportsTokenTimes)
        assertEquals(false, ModelFamily.QWEN3_ASR.reportsTokenTimes)
        assertEquals(false, ModelFamily.NEMO_TRANSDUCER.reportsTokenTimes)
        assertEquals(false, ModelFamily.CANARY.reportsTokenTimes)
        assertEquals(false, ModelFamily.OMNILINGUAL.reportsTokenTimes)
    }

    @Test
    fun `canary takes the hint it covers and falls back to english`() {
        val multilingual = entry(ModelFamily.CANARY, listOf("en", "de", "fr", "es"))

        assertEquals("de", canaryLanguage(multilingual, Language.parse("de")))
        assertEquals("en", canaryLanguage(multilingual, Language.parse("ru")))
        assertEquals("en", canaryLanguage(multilingual, null))
    }

    @Test
    fun `canary pins a focused entry whatever the hint says`() {
        val focused = entry(ModelFamily.CANARY, listOf("de"))

        assertEquals("de", canaryLanguage(focused, Language.parse("en")))
    }

    @Test
    fun `omnilingual asks for the model and tokens`() {
        val asked = mutableListOf<String>()
        val config =
            offlineModelConfig(entry(ModelFamily.OMNILINGUAL)) {
                asked += it
                path(it)
            }

        assertEquals(listOf("model", "tokens"), asked)
        assertEquals("/models/model", config.omnilingual.model)
        assertEquals("/models/tokens", config.tokens)
    }

    @Test
    fun `canary asks for encoder decoder and tokens with both languages`() {
        val asked = mutableListOf<String>()
        val config =
            offlineModelConfig(entry(ModelFamily.CANARY, listOf("en", "de")), Language.parse("de")) {
                asked += it
                path(it)
            }

        assertEquals(listOf("encoder", "decoder", "tokens"), asked)
        assertEquals("/models/encoder", config.canary.encoder)
        assertEquals("/models/decoder", config.canary.decoder)
        assertEquals("de", config.canary.srcLang)
        assertEquals("de", config.canary.tgtLang)
        assertEquals(true, config.canary.usePnc)
    }
}
