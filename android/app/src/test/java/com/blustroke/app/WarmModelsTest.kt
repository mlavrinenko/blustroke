package com.blustroke.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the warm hold's reuse, eviction and release rules. [WarmSlot] is
 * generic and takes its release callback, so the native recognizers never
 * enter a JVM test.
 */
class WarmModelsTest {
    private class Held(
        val name: String,
    )

    private val released = mutableListOf<String>()

    private fun slot(): WarmSlot<Held> = WarmSlot { released.add(it.name) }

    @Test
    fun `a held value comes back when the key matches`() {
        val slot = slot()
        val held = Held("zipformer")
        slot.hold("zipformer|greedy|", held)

        assertSame(held, slot.take("zipformer|greedy|"))
        assertFalse(slot.held())
        assertTrue(released.isEmpty())
    }

    @Test
    fun `an empty slot yields null without releasing`() {
        val slot = slot()

        assertNull(slot.take("zipformer|greedy|"))
        assertFalse(slot.held())
        assertTrue(released.isEmpty())
    }

    @Test
    fun `a different key releases the old value before the rebuild`() {
        val slot = slot()
        slot.hold("zipformer|greedy|", Held("zipformer"))

        assertNull(slot.take("t-one|greedy|"))

        assertEquals(listOf("zipformer"), released)
        assertFalse(slot.held())
    }

    @Test
    fun `clear releases the held value once`() {
        val slot = slot()
        slot.hold("zipformer|greedy|", Held("zipformer"))

        assertTrue(slot.clear())
        assertFalse(slot.clear())
        assertEquals(listOf("zipformer"), released)
        assertFalse(slot.held())
    }

    @Test
    fun `holding over a value releases the previous one`() {
        val slot = slot()
        slot.hold("first", Held("first"))
        slot.hold("second", Held("second"))

        assertEquals(listOf("first"), released)
        assertEquals("second", slot.take("second")?.name)
    }

    @Test
    fun `a failing release still frees the slot`() {
        val slot = WarmSlot<Held> { if (it.name == "bad") error("release failed") }
        slot.hold("bad", Held("bad"))

        assertNull(slot.take("other"))

        assertFalse(slot.held())
    }
}
