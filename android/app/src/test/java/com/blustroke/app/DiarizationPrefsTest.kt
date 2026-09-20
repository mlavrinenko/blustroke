package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiarizationPrefsTest {
    private fun entry(
        id: String,
        memoryMb: Int,
    ): ModelEntry =
        ModelEntry(
            id = id,
            name = id,
            sizeMb = 0,
            mode = ModelMode.STREAMING,
            family = ModelFamily.TRANSDUCER,
            languages = LanguageCoverage(listOf(Language.parse("en")), mixing = false),
            rtf = 0.0,
            memoryMb = memoryMb,
            isDefault = true,
            files = emptyList(),
        )

    private fun bundle(memoryMb: Int): DiarizationBundle =
        DiarizationBundle(
            id = "diarizer",
            name = "Diarizer",
            sizeMb = 41,
            rtf = 0.24,
            memoryMb = memoryMb,
            files = emptyList(),
        )

    private fun bundle(
        id: String,
        isDefault: Boolean = false,
    ): DiarizationBundle =
        DiarizationBundle(
            id = id,
            name = id,
            sizeMb = 1,
            rtf = 0.0,
            memoryMb = 1,
            isDefault = isDefault,
            files = emptyList(),
        )

    @Test
    fun estimate_sums_the_stack_and_ignores_missing_parts() {
        assertEquals(
            320 + 806 + 192,
            estimatedDiarizationRssMb(entry("live", 320), entry("pass", 806), bundle(192)),
        )
        assertEquals(320, estimatedDiarizationRssMb(entry("live", 320), null, null))
        assertEquals(0, estimatedDiarizationRssMb(null, null, null))
    }

    @Test
    fun fits_admits_the_exact_budget_boundary() {
        // 75% of 1000 MB is 750 MB.
        assertTrue(diarizationFits(750, 1000))
        assertFalse(diarizationFits(751, 1000))
    }

    @Test
    fun fits_refuses_when_no_memory_is_reported() {
        assertFalse(diarizationFits(192, 0))
        assertTrue(diarizationFits(0, 0))
    }

    @Test
    fun format_parses_known_tokens_and_falls_back_to_text() {
        assertEquals(DiarizationFormat.TEXT, DiarizationFormat.parse("text"))
        assertEquals(DiarizationFormat.JSON, DiarizationFormat.parse("json"))
        assertEquals(DiarizationFormat.TEXT, DiarizationFormat.parse(null))
        assertEquals(DiarizationFormat.TEXT, DiarizationFormat.parse("rttm"))
    }

    @Test
    fun resolve_prefers_the_chosen_bundle_then_the_default_then_the_first() {
        val campplus = bundle("campplus", isDefault = true)
        val titanet = bundle("titanet")
        val bundles = listOf(campplus, titanet)

        assertEquals(titanet, resolveDiarization(bundles, "titanet"))
        assertEquals(campplus, resolveDiarization(bundles, null))
        assertEquals(campplus, resolveDiarization(bundles, "gone"))
        assertEquals(titanet, resolveDiarization(listOf(titanet), null))
        assertEquals(null, resolveDiarization(emptyList(), "x"))
    }
}
