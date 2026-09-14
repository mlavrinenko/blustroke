package com.blustroke.proto

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The multi-layout run planner, against the generated `us` and `ru` tables. */
class DiffTest {
    private val us = MappedLayout(Layouts.load().first { it.id == "us" }.mapping)
    private val ru = MappedLayout(Layouts.load().first { it.id == "ru" }.mapping)

    /** Super+Space, the Linux layout cycle by default; the tests pin it as data. */
    private val chord = SwitchChord(Mods.GUI, 0x2c)
    private val switch = Stroke.SwitchLayout(0x2c, Mods.GUI)

    private data class Emitted(
        val plan: RunPlan,
        val strokes: List<Stroke>,
        val unknown: List<Int>,
    )

    private fun plan(
        old: String,
        new: String,
        layouts: List<Layout>,
        index: Int,
        chord: SwitchChord? = this.chord,
    ): Emitted {
        val strokes = mutableListOf<Stroke>()
        val unknown = mutableListOf<Int>()
        val result = planRuns(old, new, layouts, index, chord, { unknown.add(it) }) { strokes.add(it) }
        return Emitted(result, strokes, unknown)
    }

    private fun strokesFor(
        layout: Layout,
        text: String,
    ): List<Stroke> {
        val out = mutableListOf<Stroke>()
        text.codePoints().forEach { out.addAll(layout.strokesFor(it).asList()) }
        return out
    }

    @Test
    fun `cyrillic plus latin types as two runs with one switch between them`() {
        val emitted = plan("", "привет Blustroke", listOf(ru, us), 0)

        assertEquals("привет Blustroke", emitted.plan.typed)
        assertEquals(1, emitted.plan.endIndex, "the host is left in the second layout")
        assertTrue(emitted.unknown.isEmpty())
        assertEquals(
            strokesFor(ru, "привет ") + switch + strokesFor(us, "Blustroke"),
            emitted.strokes,
        )
    }

    @Test
    fun `the tracker survives a segment and switches back for the next`() {
        val first = plan("", "привет Blustroke", listOf(ru, us), 0)
        assertEquals(1, first.plan.endIndex)

        val second =
            plan(first.plan.typed, "привет Blustroke ещё", listOf(ru, us), first.plan.endIndex)

        assertEquals(0, second.plan.endIndex, "it switches back to the first layout")
        assertTrue(second.unknown.isEmpty())
        // The space is typeable in the active US layout, so only the Cyrillic
        // letters follow the switch.
        assertEquals(strokesFor(us, " ") + switch + strokesFor(ru, "ещё"), second.strokes)
    }

    @Test
    fun `a character only the second layout has switches to it`() {
        val emitted = plan("", "привет@", listOf(ru, us), 0)

        assertEquals("привет@", emitted.plan.typed)
        assertEquals(1, emitted.plan.endIndex)
        assertTrue(emitted.unknown.isEmpty())
        assertEquals(
            strokesFor(ru, "привет") + switch + strokesFor(us, "@"),
            emitted.strokes,
        )
    }

    @Test
    fun `a character no listed layout can type is reported and skipped`() {
        val emitted = plan("", "привет\u2014", listOf(ru, us), 0)

        assertEquals("привет", emitted.plan.typed, "the em dash is left out of the target")
        assertEquals(0, emitted.plan.endIndex)
        assertEquals(listOf(0x2014), emitted.unknown)
        assertEquals(strokesFor(ru, "привет"), emitted.strokes)
    }

    @Test
    fun `a needed switch with no chord reports the character`() {
        val emitted = plan("", "@", listOf(ru, us), 0, chord = null)

        assertEquals("", emitted.plan.typed, "the unreachable character is left out")
        assertEquals(0, emitted.plan.endIndex)
        assertEquals(listOf('@'.code), emitted.unknown)
        assertTrue(emitted.strokes.isEmpty())
    }

    @Test
    fun `a revision backspaces the old tail and types forward in the active layout`() {
        val old = "привет"
        val emitted = plan(old, "приветик", listOf(ru), 0)

        assertEquals("приветик", emitted.plan.typed)
        assertEquals(strokesFor(ru, "ик"), emitted.strokes)
    }
}
