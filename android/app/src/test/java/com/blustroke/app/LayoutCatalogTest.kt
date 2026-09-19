package com.blustroke.app

import com.blustroke.proto.Mods
import com.blustroke.proto.Stroke
import com.blustroke.proto.UnknownChar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The generated layout registry: ids, display names and the reverse map. */
class LayoutCatalogTest {
    private val catalog =
        LayoutCatalog.parse(
            "# a comment\n" +
                "us\tEnglish (US)\n" +
                "0061\t04\t00\n" +
                "0041\t04\t02\n" +
                "ru\tRussian (ЙЦУКЕН)\n" +
                "0440\t0b\t00\n",
        )

    @Test
    fun `an unknown or missing layout id falls back to the default`() {
        assertEquals("us", catalog.resolve(null).id)
        assertEquals("us", catalog.resolve("gone").id)
        assertEquals("ru", catalog.resolve("ru").id)
    }

    @Test
    fun `every layout has a unique id and a display name`() {
        val ids = catalog.builtIn.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(catalog.builtIn.all { it.name.isNotBlank() })
        assertTrue(catalog.builtIn.any { it.id == LayoutCatalog.DEFAULT_ID })
    }

    @Test
    fun `a generated map types what it lists and refuses the rest`() {
        val us = catalog.resolve("us").layout
        assertEquals(listOf(Stroke.Key(0x04, Mods.NONE)), us.strokesFor('a'.code).asList())
        assertEquals(listOf(Stroke.Key(0x04, Mods.SHIFT)), us.strokesFor('A'.code).asList())
        assertFailsWith<UnknownChar> { us.strokesFor('é'.code) }
    }

    @Test
    fun `a malformed asset is refused`() {
        assertFailsWith<IllegalArgumentException> { LayoutCatalog.parse("us\tEnglish (US)\nnot-hex\t04\t00\n") }
        assertFailsWith<IllegalArgumentException> { LayoutCatalog.parse("") }
        assertFailsWith<IllegalArgumentException> {
            LayoutCatalog.parse("us\tA\n0061\t04\t00\nus\tB\n0061\t04\t00\n")
        }
        assertFailsWith<IllegalArgumentException> { LayoutCatalog.parse("0061\t04\t00\n") }
    }

    /** A base registry with a German `@` on AltGr-Q and a synthetic macOS map. */
    private val perOsBase =
        "us\tEnglish (US)\n" +
            "language=en\n" +
            "0061\t04\t00\n" +
            "de\tGerman\n" +
            "language=de\n" +
            "0061\t1e\t00\n" +
            "0040\t14\t40\n"

    private val macosMap =
        "de\tGerman\n" +
            "language=de\n" +
            "0040\t0f\t40\n"

    private val macosCatalog =
        LayoutCatalog.parse(perOsBase, overlayTexts = mapOf(HostOs.MACOS to macosMap))

    @Test
    fun `a device OS with a map resolves the layout through it`() {
        assertEquals(
            listOf(Stroke.Key(0x14, Mods.RALT)),
            macosCatalog
                .resolve("de", HostOs.LINUX)
                .layout
                .strokesFor('@'.code)
                .asList(),
        )
        assertEquals(
            listOf(Stroke.Key(0x0f, Mods.RALT)),
            macosCatalog
                .resolve("de", HostOs.MACOS)
                .layout
                .strokesFor('@'.code)
                .asList(),
        )
        assertEquals(
            listOf(Stroke.Key(0x14, Mods.RALT)),
            macosCatalog
                .resolve("de")
                .layout
                .strokesFor('@'.code)
                .asList(),
        )
    }

    @Test
    fun `an OS without a map falls back to the base`() {
        assertEquals(
            listOf(Stroke.Key(0x14, Mods.RALT)),
            macosCatalog
                .resolve("de", HostOs.WINDOWS)
                .layout
                .strokesFor('@'.code)
                .asList(),
        )
        assertEquals("us", macosCatalog.resolve("ru", HostOs.MACOS).id)
    }

    @Test
    fun `a map for an unknown id or an empty map changes nothing`() {
        val stray = LayoutCatalog.parse(perOsBase, overlayTexts = mapOf(HostOs.MACOS to "gone\tGone\n0040\t0f\t40\n"))
        assertEquals("us", stray.resolve("gone", HostOs.MACOS).id)
        assertEquals(
            listOf(Stroke.Key(0x14, Mods.RALT)),
            stray
                .resolve("de", HostOs.MACOS)
                .layout
                .strokesFor('@'.code)
                .asList(),
        )
        val empty = LayoutCatalog.parse(perOsBase, overlayTexts = mapOf(HostOs.MACOS to "# no map yet\n"))
        assertEquals(
            listOf(Stroke.Key(0x14, Mods.RALT)),
            empty
                .resolve("de", HostOs.MACOS)
                .layout
                .strokesFor('@'.code)
                .asList(),
        )
    }

    @Test
    fun `overlay entries do not appear in the picker`() {
        assertEquals(listOf("us", "de"), macosCatalog.all.map { it.id })
        assertEquals(listOf("us", "de"), macosCatalog.builtIn.map { it.id })
    }
}
