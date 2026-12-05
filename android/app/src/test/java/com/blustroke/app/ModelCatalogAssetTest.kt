package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Parses the tracked catalog and language registry, not a hand-written sample:
 * a tag the registry does not name, a duplicate id or a missing default fails
 * here instead of on the phone.
 */
class ModelCatalogAssetTest {
    private fun asset(name: String): String =
        checkNotNull(ModelCatalogAssetTest::class.java.getResourceAsStream("/$name")) {
            "android/app/src/main/assets/$name is not on the unit-test classpath"
        }.bufferedReader().use { it.readText() }

    private fun entries(): List<ModelEntry> =
        ModelCatalog.parse(asset(ModelCatalog.ASSET), LanguageCatalog.parse(asset(LanguageCatalog.ASSET)))

    @Test
    fun the_tracked_catalog_parses_against_the_tracked_registry() {
        val text = asset(ModelCatalog.ASSET)

        assertTrue(entries().isNotEmpty())
        assertTrue(ModelCatalog.parseDiarizations(text).isNotEmpty())
        ModelCatalog.parseSeparators(text)
    }

    @Test
    fun parakeet_covers_the_five_layouts() {
        val entry = entries().single { it.id == "parakeet-tdt-0-6b-v3" }

        assertEquals(
            listOf("en", "ru", "de", "fr", "es"),
            entry.languages.languages.map { it.tag },
        )
        assertEquals(ModelFamily.NEMO_TRANSDUCER, entry.family)
        assertEquals(ModelMode.OFFLINE, entry.mode)
        assertEquals(640, entry.sizeMb)
    }
}
