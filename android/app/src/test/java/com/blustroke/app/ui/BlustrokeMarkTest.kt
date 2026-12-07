package com.blustroke.app.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the in-app mark to the prototype's geometry.
 */
class BlustrokeMarkTest {
    @Test
    fun `the mark is a 48 unit square`() {
        assertEquals(48.dp, BlustrokeMark.defaultWidth)
        assertEquals(48.dp, BlustrokeMark.defaultHeight)
        assertEquals(48f, BlustrokeMark.viewportWidth, 0f)
        assertEquals(48f, BlustrokeMark.viewportHeight, 0f)
    }
}
