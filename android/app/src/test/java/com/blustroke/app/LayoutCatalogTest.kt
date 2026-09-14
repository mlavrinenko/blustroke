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
}
