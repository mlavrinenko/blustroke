package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ModelCatalogTest {

    private val names = LanguageCatalog.parse(
        """
            en English
            ru Russian
            zh Chinese
        """.trimIndent(),
    )

    private val text = """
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
        mode 2pass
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
        assertEquals(ModelMode.TWO_PASS, big.mode)
        assertEquals(ModelFamily.TRANSDUCER, big.family)
        assertEquals(
            LanguageCoverage(listOf(Language.parse("zh"), Language.parse("en")), mixing = true),
            big.languages,
        )
        assertEquals(false, big.isDefault)
        assertEquals(1, big.files.size)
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
                    family whisper
                    languages en
                    default true
                    file encoder e a u
                """.trimIndent(),
                names,
            )
        }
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
