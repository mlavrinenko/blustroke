package com.blustroke.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the brand bar's one-line model state without Robolectric. */
class BrandBarStateTest {
    @Test
    fun `both models join on one line and split in the tooltip`() {
        val ui = brandBarState("Zipformer int8", "Moonshine base English int8")
        assertEquals(
            "Zipformer int8 & Moonshine base English int8",
            ui.line,
        )
        assertEquals(
            "Zipformer int8\nMoonshine base English int8",
            ui.tooltip,
        )
        assertTrue(ui.secondPassBadge)
    }

    @Test
    fun `a lone live model leaves the badge off`() {
        val ui = brandBarState("Zipformer int8", null)
        assertEquals("Zipformer int8", ui.line)
        assertEquals("Zipformer int8", ui.tooltip)
        assertFalse(ui.secondPassBadge)
    }

    @Test
    fun `an empty catalog keeps the line empty and the tooltip absent`() {
        val ui = brandBarState(null, null)
        assertEquals("", ui.line)
        assertNull(ui.tooltip)
        assertFalse(ui.secondPassBadge)
    }
}
