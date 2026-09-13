package com.blustroke.proto

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RussianTest {
    private fun key(
        scancode: Int,
        mods: Mods = Mods.NONE,
    ): Stroke = Stroke.Key(scancode, mods)

    private fun strokes(character: Char): List<Stroke> = Russian.strokesFor(character).asList()

    @Test
    fun `every letter sits on its qwerty key`() {
        assertEquals(listOf(key(0x14)), strokes('й'))
        assertEquals(listOf(key(0x1a)), strokes('ц'))
        assertEquals(listOf(key(0x04)), strokes('ф'))
        assertEquals(listOf(key(0x0f)), strokes('д'))
        assertEquals(listOf(key(0x1d)), strokes('я'))
        assertEquals(listOf(key(0x37)), strokes('ю'))
        assertEquals(listOf(key(0x35)), strokes('ё'))
    }

    @Test
    fun `uppercase is shift plus the lowercase key`() {
        assertEquals(listOf(key(0x14, Mods.SHIFT)), strokes('Й'))
        assertEquals(listOf(key(0x34, Mods.SHIFT)), strokes('Э'))
        assertEquals(listOf(key(0x35, Mods.SHIFT)), strokes('Ё'))
    }

    @Test
    fun `the russian punctuation set is on the shifted digits`() {
        assertEquals(listOf(key(0x24, Mods.SHIFT)), strokes('?'))
        assertEquals(listOf(key(0x1f, Mods.SHIFT)), strokes('"'))
        assertEquals(listOf(key(0x20, Mods.SHIFT)), strokes('№'))
        assertEquals(listOf(key(0x2d, Mods.SHIFT)), strokes('_'))
    }

    @Test
    fun `a period and a comma share one key`() {
        assertEquals(listOf(key(0x38)), strokes('.'))
        assertEquals(listOf(key(0x38, Mods.SHIFT)), strokes(','))
    }

    @Test
    fun `characters only a compose step can make are refused`() {
        for (character in listOf('«', '»', '—', 'a')) {
            assertFailsWith<UnknownChar>("expected $character to be unknown") {
                Russian.strokesFor(character)
            }
        }
    }

    @Test
    fun `a russian word plans to one stroke per letter`() {
        val emitted = mutableListOf<Stroke>()
        plan("", "привет", Russian) { emitted.add(it) }
        assertEquals(
            listOf(key(0x0a), key(0x0b), key(0x05), key(0x07), key(0x17), key(0x11)),
            emitted,
        )
    }

    @Test
    fun `an unknown character refuses before any stroke is emitted`() {
        val emitted = mutableListOf<Stroke>()
        assertFailsWith<UnknownChar> {
            plan("", "да—", Russian) { emitted.add(it) }
        }
        assertTrue(emitted.isEmpty(), "a refused plan must not press anything")
    }
}
