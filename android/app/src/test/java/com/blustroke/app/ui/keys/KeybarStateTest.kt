package com.blustroke.app.ui.keys

import com.blustroke.proto.ENTER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the toolbar's modifier and edit rules without Robolectric. */
class KeybarStateTest {

    private val enter = DEFAULT_KEYS.first { it.id == "enter" }
    private val shift = DEFAULT_KEYS.first { it.id == "shift" }
    private val caps = DEFAULT_KEYS.first { it.id == "caps" }

    @Test
    fun `the default bar is enter tab shift ctrl caps`() {
        assertEquals(
            listOf("enter", "tab", "shift", "ctrl", "caps"),
            KeybarState().keys.map { it.id },
        )
        assertEquals(KeyKind.SEND, enter.kind)
        assertEquals(KeyKind.MOD, shift.kind)
        assertEquals(KeyKind.CAPS, caps.kind)
    }

    @Test
    fun `a single modifier tap applies to the next key`() {
        val state = KeybarState().tapModifier("shift", 1000L)
        assertEquals(ModState.ONCE, state.mods["shift"])
    }

    @Test
    fun `a double tap locks the modifier`() {
        val locked = KeybarState()
            .tapModifier("shift", 1000L)
            .tapModifier("shift", 1100L)
        assertEquals(ModState.LOCKED, locked.mods["shift"])
    }

    @Test
    fun `a tap after the window turns a locked modifier off`() {
        val locked = KeybarState()
            .tapModifier("shift", 1000L)
            .tapModifier("shift", 1100L)
        assertEquals(ModState.OFF, locked.tapModifier("shift", 2000L).mods["shift"])
    }

    @Test
    fun `a second slow tap turns a one-shot modifier off`() {
        val once = KeybarState().tapModifier("shift", 1000L)
        assertEquals(ModState.OFF, once.tapModifier("shift", 2000L).mods["shift"])
    }

    @Test
    fun `only a double tap inside the window locks`() {
        val once = KeybarState().tapModifier("shift", 1000L)
        assertEquals(ModState.LOCKED, once.tapModifier("shift", 1319L).mods["shift"])
        assertEquals(ModState.OFF, once.tapModifier("shift", 1320L).mods["shift"])
    }

    @Test
    fun `active mods combine the shift and ctrl bits`() {
        val state = KeybarState()
            .tapModifier("shift", 1000L)
            .tapModifier("ctrl", 1000L)
        assertEquals(0x03, state.activeMods().bits)
    }

    @Test
    fun `a chord carries the active modifiers and spends the one-shot`() {
        val chord = KeybarState().tapModifier("ctrl", 1000L).chord(enter)
        requireNotNull(chord)
        assertEquals(0x01, chord.mods.bits)
        assertEquals(ENTER, chord.scancode)
        assertEquals(ModState.OFF, chord.state.mods["ctrl"])
    }

    @Test
    fun `a locked modifier survives one key`() {
        val locked = KeybarState()
            .tapModifier("ctrl", 1000L)
            .tapModifier("ctrl", 1100L)
        val first = requireNotNull(locked.chord(enter))
        assertEquals(ModState.LOCKED, first.state.mods["ctrl"])
        val second = requireNotNull(first.state.chord(enter))
        assertEquals(0x01, second.mods.bits)
        assertEquals(ModState.LOCKED, second.state.mods["ctrl"])
    }

    @Test
    fun `a modifier or caps key produces no chord`() {
        assertNull(KeybarState().chord(shift))
        assertNull(KeybarState().chord(caps))
    }

    @Test
    fun `caps toggles and clears the belief`() {
        assertTrue(KeybarState().toggleCaps().capsOn)
        assertFalse(KeybarState(capsOn = true).clearCaps().capsOn)
    }

    @Test
    fun `edit mode toggles`() {
        assertTrue(KeybarState().toggleEditing().editing)
        assertFalse(KeybarState(editing = true).toggleEditing().editing)
        assertTrue(KeybarState().startEditing().editing)
        assertFalse(KeybarState(editing = true).stopEditing().editing)
    }

    @Test
    fun `move reorders and ignores out-of-range moves`() {
        val moved = KeybarState().moveKey(0, 2)
        assertEquals(
            listOf("tab", "shift", "enter", "ctrl", "caps"),
            moved.keys.map { it.id },
        )
        val same = KeybarState()
        assertSame(same, same.moveKey(0, 99))
        assertSame(same, same.moveKey(3, 3))
    }

    @Test
    fun `remove and add keep the bar consistent`() {
        val without = KeybarState().removeKey("tab")
        assertEquals(listOf("enter", "shift", "ctrl", "caps"), without.keys.map { it.id })
        val restored = without.addKey(DEFAULT_KEYS.first { it.id == "tab" })
        assertEquals(5, restored.keys.size)
        assertSame(restored, restored.addKey(DEFAULT_KEYS.first { it.id == "tab" }))
    }

    @Test
    fun `addable keys exclude the visible ones`() {
        val addable = KeybarState().addableKeys().map { it.id }
        assertTrue(addable.contains("escape"))
        assertFalse(addable.contains("enter"))
        assertTrue(KeybarState().removeKey("caps").addableKeys().map { it.id }.contains("caps"))
    }

    @Test
    fun `key ids round trip and unknown ids drop`() {
        val keys = listOf(DEFAULT_KEYS[0], KEY_CATALOG.first { it.id == "home" })
        assertEquals(keys, decodeKeyIds(encodeKeyIds(keys)))
        assertEquals(listOf("enter", "home"), decodeKeyIds("enter,gone,home").map { it.id })
        assertEquals(DEFAULT_KEYS, decodeKeyIds(null))
        assertEquals(DEFAULT_KEYS, decodeKeyIds(""))
        assertEquals(DEFAULT_KEYS, decodeKeyIds("nope,also-nope"))
        assertEquals(listOf("enter"), decodeKeyIds("enter,enter").map { it.id })
    }
}
