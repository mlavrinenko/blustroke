package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The language registry, coverage labels and generated mixing notes. */
class LanguageCatalogTest {
    private val names =
        LanguageCatalog.parse(
            """
            # a comment
            en English
            ru Russian
            zh Chinese
            """.trimIndent(),
        )

    private fun coverage(
        vararg tags: String,
        mixing: Boolean = false,
    ) = LanguageCoverage(tags.map { Language.parse(it) }, mixing)

    @Test
    fun `parses tags to display names`() {
        assertEquals("English", names.name(Language.parse("en")))
        assertEquals("Russian", names.name(Language.parse("ru")))
    }

    @Test
    fun `an unregistered tag falls back to itself`() {
        assertEquals("xx", names.name(Language.parse("xx")))
    }

    @Test
    fun `require rejects an unregistered tag`() {
        assertFailsWith<IllegalArgumentException> { names.require(Language.parse("xx")) }
        assertEquals(Language.parse("ru"), names.require(Language.parse("ru")))
    }

    @Test
    fun `label joins the covered languages`() {
        assertEquals("Russian", names.label(coverage("ru")))
        assertEquals("Chinese + English", names.label(coverage("zh", "en")))
    }

    @Test
    fun `note states a focused model's limit`() {
        assertEquals("Russian only.", names.note(coverage("ru")))
    }

    @Test
    fun `note states code-switching`() {
        assertEquals("Freely mixes Chinese and English in one utterance.", names.note(coverage("zh", "en", mixing = true)))
    }

    @Test
    fun `note states one language per utterance`() {
        assertEquals("Chinese and English, one language per utterance.", names.note(coverage("zh", "en")))
    }

    @Test
    fun `coverage rejects empty and duplicate languages`() {
        assertFailsWith<IllegalArgumentException> { coverage() }
        assertFailsWith<IllegalArgumentException> { coverage("en", "en") }
    }

    @Test
    fun `a language tag is trimmed and lowercased`() {
        assertEquals(Language.parse("en"), Language.parse(" EN "))
        assertFailsWith<IllegalArgumentException> { Language.parse("  ") }
    }

    @Test
    fun `parse rejects malformed, blank and duplicate lines`() {
        assertFailsWith<IllegalArgumentException> { LanguageCatalog.parse("english") }
        assertFailsWith<IllegalArgumentException> { LanguageCatalog.parse("en ") }
        assertFailsWith<IllegalArgumentException> { LanguageCatalog.parse("en English\nen Anglais") }
        assertFailsWith<IllegalArgumentException> { LanguageCatalog.parse("# only comments") }
    }
}
