package com.blustroke.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pins the brand bar's one-line model state without Robolectric. */
class BrandBarStateTest {
    @Test
    fun `the model shows on the line and full in the tooltip`() {
        val ui = brandBarState("Zipformer int8")
        assertEquals("Zipformer int8", ui.line)
        assertEquals("Zipformer int8", ui.tooltip)
    }

    @Test
    fun `an empty catalog keeps the line empty and the tooltip absent`() {
        val ui = brandBarState(null)
        assertEquals("", ui.line)
        assertNull(ui.tooltip)
    }
}
