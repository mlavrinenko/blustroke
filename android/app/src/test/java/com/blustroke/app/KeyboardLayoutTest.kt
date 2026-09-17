package com.blustroke.app

import com.blustroke.proto.Mods
import com.blustroke.proto.Stroke
import com.blustroke.proto.UnknownChar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The user layout model, its tolerant codec and the merged catalog. */
class KeyboardLayoutTest {
    private val mine =
        StoredLayout(
            id = "layout-1",
            name = "Mine",
            defaultMods = Mods.NONE,
            entries =
                listOf(
                    LayoutEntry('a'.code, 0x04, Mods.NONE),
                    LayoutEntry('A'.code, 0x04, Mods.SHIFT),
                    LayoutEntry('₽'.code, 0x20, Mods.RALT),
                ),
        )

    private val asset =
        "# a comment\n" +
            "us\tEnglish (US)\n" +
            "0061\t04\t00\n" +
            "ru\tRussian (ЙЦУКЕН)\n" +
            "0440\t0b\t00\n"

    @Test
    fun `one key carries several characters at different levels`() {
        assertEquals(listOf(Stroke.Key(0x04, Mods.NONE)), mine.strokesFor('a'.code).asList())
        assertEquals(listOf(Stroke.Key(0x04, Mods.SHIFT)), mine.strokesFor('A'.code).asList())
        assertEquals(listOf(Stroke.Key(0x20, Mods.RALT)), mine.strokesFor('₽'.code).asList())
        assertFailsWith<UnknownChar> { mine.strokesFor('é'.code) }
    }

    @Test
    fun `encode and decode keep every field`() {
        assertEquals(listOf(mine), decodeLayouts(encodeLayouts(listOf(mine))))
    }

    @Test
    fun `decode falls back to the default modifiers when an entry omits them`() {
        val stored = "layout-1\u001fMine\u001f40\u001f03b8:08"
        val decoded = decodeLayouts(stored).single()
        assertEquals(Mods.RALT, decoded.entries.single().mods)
        assertEquals(0x08, decoded.entries.single().scancode)
    }

    @Test
    fun `decode drops a malformed entry but keeps the rest of the layout`() {
        val stored = "layout-1\u001fMine\u001f0\u001f0061:04:0,ZZ:04:0,0062:04:0,0063:e0:0,0064:04:ZZ,0061:05:0"
        val decoded = decodeLayouts(stored).single()
        assertEquals(listOf('a'.code, 'b'.code), decoded.entries.map { it.character })
    }

    @Test
    fun `decode drops malformed and duplicate records`() {
        val stored =
            listOf(
                "layout-1\u001fMine\u001f0\u001f0061:04:0",
                "broken",
                "layout-1\u001fAgain\u001f0\u001f0062:04:0",
                "layout-2\u001f\u001f0\u001f0063:04:0",
                "layout-3\u001fTheirs\u001f0\u001f0064:04:0",
            ).joinToString("\u001e")
        assertEquals(
            listOf(
                StoredLayout("layout-1", "Mine", Mods.NONE, listOf(LayoutEntry('a'.code, 0x04, Mods.NONE))),
                StoredLayout("layout-3", "Theirs", Mods.NONE, listOf(LayoutEntry('d'.code, 0x04, Mods.NONE))),
            ),
            decodeLayouts(stored),
        )
    }

    @Test
    fun `an absent store decodes to no layouts`() {
        assertTrue(decodeLayouts(null).isEmpty())
        assertTrue(decodeLayouts("").isEmpty())
    }

    @Test
    fun `validate refuses a blank or taken name`() {
        val book = LayoutBook(listOf(mine))
        assertEquals(LayoutError.NAME_REQUIRED, book.validate("  "))
        assertEquals(LayoutError.NAME_TAKEN, book.validate("mine"))
        assertNull(book.validate("Mine", exceptId = "layout-1"))
        assertNull(book.validate("Other"))
    }

    @Test
    fun `add trims, dedupes by character and gives a stable id`() {
        val book =
            LayoutBook(emptyList()).add(
                "  Mine  ",
                Mods.NONE,
                listOf(LayoutEntry('a'.code, 0x04, Mods.NONE), LayoutEntry('a'.code, 0x05, Mods.SHIFT)),
            )
        assertEquals("layout-1", book.layouts.single().id)
        assertEquals("Mine", book.layouts.single().name)
        assertEquals(
            listOf('a'.code),
            book.layouts
                .single()
                .entries
                .map { it.character },
        )
    }

    @Test
    fun `duplicate copies under a free name and update keeps the id`() {
        val book = LayoutBook(listOf(mine))
        val copied = book.duplicate("layout-1", "%1\$s copy")
        assertEquals("Mine copy", copied.layouts[1].name)
        assertEquals("layout-2", copied.layouts[1].id)
        val updated = book.update("layout-1", "Renamed", Mods.SHIFT, emptyList())
        assertEquals("layout-1", updated.layouts.single().id)
        assertEquals("Renamed", updated.layouts.single().name)
        assertEquals(Mods.SHIFT, updated.layouts.single().defaultMods)
    }

    @Test
    fun `remove keeps a layout a device names`() {
        val book = LayoutBook(listOf(mine))
        assertEquals(book, book.remove("layout-1", inUse = true))
        assertTrue(book.remove("layout-1", inUse = false).layouts.isEmpty())
        assertTrue(book.remove("gone", inUse = false) == book)
    }

    @Test
    fun `the catalog merges built-ins and user layouts by id`() {
        val catalog = LayoutCatalog.parse(asset, listOf(mine))
        assertEquals(listOf("us", "ru"), catalog.builtIn.map { it.id })
        assertEquals(listOf("layout-1"), catalog.user.map { it.id })
        assertEquals(listOf("us", "ru", "layout-1"), catalog.all.map { it.id })
        assertEquals("Mine", catalog.resolve("layout-1").name)
        assertEquals(
            listOf(Stroke.Key(0x20, Mods.RALT)),
            catalog
                .resolve("layout-1")
                .layout
                .strokesFor('₽'.code)
                .asList(),
        )
    }

    @Test
    fun `a stored id never shadows a read-only built-in`() {
        val shadow = StoredLayout("us", "Shadow", Mods.NONE, listOf(LayoutEntry('a'.code, 0x05, Mods.NONE)))
        val catalog = LayoutCatalog.parse(asset, listOf(shadow))
        assertEquals("English (US)", catalog.resolve("us").name)
        assertTrue(catalog.user.isEmpty())
    }

    @Test
    fun `an unknown device layout id falls back to the default`() {
        val catalog = LayoutCatalog.parse(asset, listOf(mine))
        assertEquals("us", catalog.resolve("deleted-layout").id)
        assertEquals("us", catalog.resolve(null).id)
        assertEquals("English (US)", catalog.name("gone"))
    }

    @Test
    fun `entriesOf seeds a copy of either a built-in or a user layout`() {
        val catalog = LayoutCatalog.parse(asset, listOf(mine))
        assertEquals(listOf(LayoutEntry('a'.code, 0x04, Mods.NONE)), catalog.entriesOf("us"))
        assertEquals(mine.entries, catalog.entriesOf("layout-1"))
        assertNull(catalog.entriesOf("gone"))
    }
}
