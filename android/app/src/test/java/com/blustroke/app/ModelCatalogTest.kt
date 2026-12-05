package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ModelCatalogTest {
    private val names =
        LanguageCatalog.parse(
            """
            en English
            ru Russian
            zh Chinese
            """.trimIndent(),
        )

    private val text =
        """
        # a comment
        [model small]
        name Small English
        size 73
        mode streaming
        family tone-ctc
        languages en
        rtf 0.09
        memory 320
        default true
        file encoder enc.int8.onnx aabb https://example.test/enc
        file tokens tokens.txt ccdd https://example.test/tokens

        [model big]
        name Big Bilingual
        size 265
        mode offline
        languages zh en
        mix true
        rtf 0.40
        memory 900
        default false
        file encoder enc.onnx eeff https://example.test/enc-fp32
        """.trimIndent()

    @Test
    fun parse_reads_multiple_entries_with_metadata_and_files() {
        val entries = ModelCatalog.parse(text, names)

        assertEquals(listOf("small", "big"), entries.map { it.id })
        val small = entries[0]
        assertEquals("Small English", small.name)
        assertEquals(73, small.sizeMb)
        assertEquals(ModelMode.STREAMING, small.mode)
        assertEquals(ModelFamily.TONE_CTC, small.family)
        assertEquals(LanguageCoverage(listOf(Language.parse("en")), mixing = false), small.languages)
        assertEquals(0.09, small.rtf)
        assertEquals(320, small.memoryMb)
        assertEquals(true, small.isDefault)
        assertEquals(
            listOf(
                ModelFile("encoder", "enc.int8.onnx", "aabb", "https://example.test/enc"),
                ModelFile("tokens", "tokens.txt", "ccdd", "https://example.test/tokens"),
            ),
            small.files,
        )

        val big = entries[1]
        assertEquals(ModelMode.OFFLINE, big.mode)
        assertEquals(ModelFamily.TRANSDUCER, big.family)
        assertEquals(
            LanguageCoverage(listOf(Language.parse("zh"), Language.parse("en")), mixing = true),
            big.languages,
        )
        assertEquals(false, big.isDefault)
        assertEquals(1, big.files.size)
    }

    private val diarizationText =
        """
        # a comment
        [model small]
        name Small English
        size 73
        mode streaming
        family tone-ctc
        languages en
        rtf 0.09
        memory 320
        default true
        file encoder enc.int8.onnx aabb https://example.test/enc
        file tokens tokens.txt ccdd https://example.test/tokens

        [diarization diarizer-int8]
        name Pyannote + ERes2Net
        size 41
        rtf 0.24
        memory 192
        default true
        languages zh
        threshold 0.7
        match 0.6
        min_duration_on 0.4
        min_duration_off 0.6
        file segmentation model.int8.onnx deadbeef https://example.test/seg
        file embedding emb.onnx feedface https://example.test/emb
        """.trimIndent()

    private val otherBundle =
        """
        [diarization another]
        name Another
        size 1
        memory 1
        file segmentation seg.onnx a u
        file embedding emb.onnx b v
        """.trimIndent()

    @Test
    fun parse_reads_models_and_skips_the_diarization_bundle() {
        val entries = ModelCatalog.parse(diarizationText, names)

        assertEquals(listOf("small"), entries.map { it.id })
    }

    @Test
    fun parse_diarizations_reads_a_bundle_with_metadata_tuning_and_files() {
        val bundle = ModelCatalog.parseDiarizations(diarizationText).single()

        assertEquals("diarizer-int8", bundle.id)
        assertEquals("Pyannote + ERes2Net", bundle.name)
        assertEquals(41, bundle.sizeMb)
        assertEquals(0.24, bundle.rtf)
        assertEquals(192, bundle.memoryMb)
        assertTrue(bundle.isDefault)
        assertEquals(listOf("zh"), bundle.languages)
        assertEquals(0.7f, bundle.clusteringThreshold)
        assertEquals(0.6f, bundle.matchThreshold)
        assertEquals(0.4f, bundle.minDurationOn)
        assertEquals(0.6f, bundle.minDurationOff)
        assertEquals(
            listOf(
                ModelFile("segmentation", "model.int8.onnx", "deadbeef", "https://example.test/seg"),
                ModelFile("embedding", "emb.onnx", "feedface", "https://example.test/emb"),
            ),
            bundle.files,
        )
        assertEquals("model.int8.onnx", bundle.segmentation.name)
        assertEquals("emb.onnx", bundle.embedding.name)
    }

    @Test
    fun parse_diarizations_defaults_tuning_when_keys_are_absent() {
        val bundles =
            ModelCatalog.parseDiarizations(
                """
                [diarization x]
                name X
                size 1
                memory 1
                default true
                file segmentation seg.onnx a u
                file embedding emb.onnx b v
                """.trimIndent(),
            )
        val bundle = bundles.single()

        assertEquals(DiarizationBundle.DEFAULT_CLUSTERING, bundle.clusteringThreshold)
        assertEquals(DiarizationBundle.DEFAULT_MATCH, bundle.matchThreshold)
        assertEquals(DiarizationBundle.DEFAULT_VAD, bundle.vadThreshold)
        assertEquals(DiarizationBundle.DEFAULT_MIN_ON, bundle.minDurationOn)
        assertEquals(DiarizationBundle.DEFAULT_MIN_OFF, bundle.minDurationOff)
        assertTrue(bundle.languages.isEmpty())
    }

    @Test
    fun `the default run floor keeps a 0_3 second interjection`() {
        assertTrue(DiarizationBundle.DEFAULT_MIN_ON < 0.3f)
        assertTrue(DiarizationBundle.DEFAULT_MIN_OFF in 0.3f..0.5f)
    }

    @Test
    fun parse_diarizations_reads_an_optional_vad() {
        val bundle =
            ModelCatalog
                .parseDiarizations(
                    """
                    [diarization x]
                    name X
                    size 1
                    memory 1
                    default true
                    file segmentation seg.onnx a u
                    file embedding emb.onnx b v
                    file vad silero_vad.onnx c w
                    """.trimIndent(),
                ).single()

        assertEquals("silero_vad.onnx", bundle.vad?.name)
    }

    @Test
    fun parse_diarizations_reads_the_vad_threshold() {
        val bundle =
            ModelCatalog
                .parseDiarizations(
                    """
                    [diarization x]
                    name X
                    size 1
                    memory 1
                    default true
                    vad_threshold 0.35
                    file segmentation seg.onnx a u
                    file embedding emb.onnx b v
                    file vad silero_vad.onnx c w
                    """.trimIndent(),
                ).single()

        assertEquals(0.35f, bundle.vadThreshold)
    }

    @Test
    fun parse_diarization_rejects_a_bundle_without_both_roles() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parseDiarizations(
                """
                [diarization x]
                name X
                size 1
                memory 1
                default true
                file segmentation seg.onnx a u
                """.trimIndent(),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parseDiarizations(
                """
                [diarization x]
                name X
                size 1
                memory 1
                default true
                file embedding emb.onnx a u
                """.trimIndent(),
            )
        }
    }

    @Test
    fun parse_diarization_rejects_an_unknown_key() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parseDiarizations(
                """
                [diarization x]
                name X
                size 1
                memory 1
                mode streaming
                file segmentation seg.onnx a u
                file embedding emb.onnx b v
                """.trimIndent(),
            )
        }
    }

    @Test
    fun parse_diarizations_requires_a_default() {
        assertFailsWith<IllegalArgumentException> { ModelCatalog.parseDiarizations(text) }
        assertFailsWith<IllegalArgumentException> { ModelCatalog.parseDiarizations(otherBundle) }
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parseDiarizations("$diarizationText\n\n$otherBundle\ndefault true")
        }
    }

    @Test
    fun parse_diarizations_rejects_a_repeated_id() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parseDiarizations(
                "$diarizationText\n\n" +
                    """
                    [diarization diarizer-int8]
                    name Again
                    size 1
                    memory 1
                    default true
                    file segmentation seg.onnx a u
                    file embedding emb.onnx b v
                    """.trimIndent(),
            )
        }
    }

    @Test
    fun parse_separators_reads_the_entry() {
        val entry =
            ModelCatalog
                .parseSeparators(
                    """
                    [separator sep]
                    name SepFormer int8
                    size 30
                    rtf 2.1
                    memory 210
                    file model sepformer_int8.onnx deadbeef https://example.test/sep
                    """.trimIndent(),
                ).single()

        assertEquals("sep", entry.id)
        assertEquals("SepFormer int8", entry.name)
        assertEquals(30, entry.sizeMb)
        assertEquals(210, entry.memoryMb)
        assertEquals(2.1, entry.rtf)
        assertEquals(ModelFile("model", "sepformer_int8.onnx", "deadbeef", "https://example.test/sep"), entry.file)
        assertEquals(listOf(entry.file), entry.files)
    }

    @Test
    fun parse_separators_allows_none() {
        assertTrue(ModelCatalog.parseSeparators(text).isEmpty())
    }

    @Test
    fun parse_separators_rejects_a_wrong_or_missing_file() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parseSeparators(
                """
                [separator sep]
                name X
                size 1
                memory 1
                file embedding sep.onnx a u
                """.trimIndent(),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parseSeparators(
                """
                [separator sep]
                name X
                size 1
                memory 1
                """.trimIndent(),
            )
        }
    }

    @Test
    fun parse_separators_rejects_an_unknown_key() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parseSeparators(
                """
                [separator sep]
                name X
                size 1
                memory 1
                default true
                file model sep.onnx a u
                """.trimIndent(),
            )
        }
    }

    @Test
    fun parse_models_ignore_a_separator_section() {
        val entries = ModelCatalog.parse("$text\n\n[separator sep]\nname X\nsize 1\nmemory 1\nfile model sep.onnx a u", names)

        assertEquals(2, entries.size)
    }

    @Test
    fun parse_rejects_an_unknown_section_kind() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [mystery x]
                name X
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_rejects_an_unknown_mode() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                mode whisper
                languages en
                default true
                file encoder e a u
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_rejects_an_unknown_family() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                family nope
                languages en
                default true
                file encoder e a u
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_reads_offline_families_as_offline_entries() {
        val entries =
            ModelCatalog.parse(
                """
                [model stream]
                languages en
                default true
                file encoder e a u
                file tokens t b v

                [model pass]
                mode offline
                family moonshine
                languages en
                file encoder encoder_model.ort a u
                file decoder decoder_model_merged.ort b v
                file tokens tokens.txt c w

                [model voice]
                mode offline
                family sense-voice
                languages en zh
                mix true
                file model model.int8.onnx d x
                file tokens tokens.txt e y

                [model whisper]
                mode offline
                family whisper
                languages en
                file encoder enc.onnx f z
                file decoder dec.onnx g q
                file tokens tokens.txt h r

                [model qwen]
                mode offline
                family qwen3-asr
                languages en zh
                file conv-frontend front.onnx i s
                file encoder enc.int8.onnx j t
                file decoder dec.int8.onnx k u
                file tokenizer tokenizer/vocab.json l v
                file tokenizer tokenizer/merges.txt m w

                [model nemo]
                mode offline
                family nemo-transducer
                languages ru en
                file encoder encoder.int8.onnx n x
                file decoder decoder.onnx o y
                file joiner joiner.onnx p z
                file tokens tokens.txt q a
                """.trimIndent(),
                names,
            )

        assertEquals(
            listOf(
                ModelFamily.TRANSDUCER,
                ModelFamily.MOONSHINE,
                ModelFamily.SENSE_VOICE,
                ModelFamily.WHISPER,
                ModelFamily.QWEN3_ASR,
                ModelFamily.NEMO_TRANSDUCER,
            ),
            entries.map { it.family },
        )
        assertEquals(listOf(true, false, false, false, false, false), entries.map { it.isStreaming })
        assertEquals(ModelMode.OFFLINE, entries[1].mode)
        assertEquals(ModelMode.STREAMING, entries[0].mode)
        assertEquals(2, entries[4].files.count { it.role == "tokenizer" })
        assertEquals(
            listOf("encoder", "decoder", "joiner", "tokens"),
            entries[5].files.map { it.role },
        )
    }

    @Test
    fun parse_rejects_an_unknown_key() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                colour blue
                languages en
                default true
                file encoder e a u
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_reads_a_hotword_vocabulary_and_defaults_it_off() {
        val entries =
            ModelCatalog.parse(
                """
                [model x]
                languages en
                default true
                hotwords bpe librispeech-500.vocab aabb https://example.test/bpe.model
                file encoder e a u
                """.trimIndent(),
                names,
            )

        assertEquals(
            HotwordVocabulary(
                modelingUnit = "bpe",
                asset = "librispeech-500.vocab",
                modelSha256 = "aabb",
                modelUrl = "https://example.test/bpe.model",
            ),
            entries[0].hotwordVocabulary,
        )
        assertEquals(true, entries[0].canBias)

        val plain =
            ModelCatalog.parse(
                """
                [model y]
                family tone-ctc
                languages ru
                default true
                file model m a u
                """.trimIndent(),
                names,
            )
        assertEquals(null, plain[0].hotwordVocabulary)
        assertEquals(false, plain[0].canBias)
    }

    @Test
    fun parse_reads_a_cjkchar_vocabulary_without_an_asset() {
        val entries =
            ModelCatalog.parse(
                """
                [model x]
                languages zh
                default true
                hotwords cjkchar
                file model m a u
                """.trimIndent(),
                names,
            )

        assertEquals(HotwordVocabulary(modelingUnit = "cjkchar"), entries[0].hotwordVocabulary)
        assertEquals(true, entries[0].canBias)
    }

    @Test
    fun parse_rejects_an_unknown_hotword_modeling_unit() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                languages en
                default true
                hotwords words words.vocab aabb https://example.test/bpe.model
                file encoder e a u
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_rejects_a_malformed_hotwords_line() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                languages en
                default true
                hotwords bpe librispeech-500.vocab
                file encoder e a u
                """.trimIndent(),
                names,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                languages zh
                default true
                hotwords cjkchar cjk.vocab
                file model m a u
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_rejects_a_model_without_languages() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                default true
                file encoder e a u
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_rejects_an_unregistered_language() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                languages en xx
                default true
                file encoder e a u
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_rejects_a_malformed_file_line() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                languages en
                default true
                file encoder only-three-fields
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_rejects_a_missing_or_duplicate_default() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse("[model x]\nlanguages en\nfile encoder e a u", names)
        }
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                languages en
                default true
                [model y]
                languages en
                default true
                """.trimIndent(),
                names,
            )
        }
    }

    @Test
    fun parse_rejects_a_duplicate_id() {
        assertFailsWith<IllegalArgumentException> {
            ModelCatalog.parse(
                """
                [model x]
                languages en
                default true
                [model x]
                languages en
                """.trimIndent(),
                names,
            )
        }
    }
}
