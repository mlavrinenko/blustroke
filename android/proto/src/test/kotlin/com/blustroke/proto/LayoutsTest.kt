package com.blustroke.proto

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The per-OS map resource: absent is no map, empty is a build with none captured. */
class LayoutsTest {
    @Test
    fun `a per-OS map this build does not ship is no map`() {
        assertTrue(Layouts.loadOverlay("plan9").isEmpty())
    }

    @Test
    fun `an empty registry is only allowed for a map`() {
        assertTrue(Layouts.parse("# no map yet\n", allowEmpty = true).isEmpty())
        assertFailsWith<IllegalArgumentException> { Layouts.parse("# no map yet\n") }
    }
}
