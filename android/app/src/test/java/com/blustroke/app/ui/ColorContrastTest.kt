package com.blustroke.app.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the WCAG maths the custom colour editor validates against. */
class ColorContrastTest {

    private val white = Color(0xFFFFFFFF)
    private val black = Color(0xFF000000)

    @Test
    fun `white on black is the maximum twenty one to one`() {
        assertEquals(21.0, ColorContrast.contrastRatio(black, white), 0.001)
        assertEquals(1.0, ColorContrast.contrastRatio(white, white), 0.001)
    }

    @Test
    fun `relative luminance spans black to white`() {
        assertEquals(0.0, ColorContrast.relativeLuminance(black), 0.0001)
        assertEquals(1.0, ColorContrast.relativeLuminance(white), 0.0001)
    }

    @Test
    fun `the known four point five four pair passes and the four point four eight pair fails`() {
        val passing = ColorContrast.contrastRatio(Color(0xFF767676), white)
        val failing = ColorContrast.contrastRatio(Color(0xFF777777), white)
        assertEquals(4.542, passing, 0.001)
        assertEquals(4.478, failing, 0.001)
        assertTrue(ColorContrast.passesText(passing))
        assertFalse(ColorContrast.passesText(failing))
    }

    @Test
    fun `a derived on colour always clears the text threshold`() {
        for (background in listOf(
            Color(0xFF777777),
            Color(0xFFFFFFFF),
            Color(0xFF000000),
            Color(0xFF5BD8C7),
            Color(0xFF00695F),
        )) {
            val ratio = ColorContrast.contrastRatio(ColorContrast.bestOn(background), background)
            assertTrue("$background -> $ratio", ColorContrast.passesText(ratio))
        }
    }

    @Test
    fun `best on picks black on light and white on dark`() {
        assertEquals(black, ColorContrast.bestOn(white))
        assertEquals(white, ColorContrast.bestOn(black))
        assertEquals(black, ColorContrast.bestOn(Color(0xFF777777)))
    }

    @Test
    fun `the boundary warning is below three to one`() {
        assertTrue(ColorContrast.warnsBoundary(2.9))
        assertFalse(ColorContrast.warnsBoundary(3.0))
        assertFalse(ColorContrast.warnsBoundary(ColorContrast.contrastRatio(Color(0xFF767676), white)))
    }
}
