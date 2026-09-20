package com.blustroke.app.ui

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpeakerPaletteTest {
    @Test
    fun every_default_clears_aa_against_its_theme_surface() {
        for ((palette, colors) in listOf(SpeakerPalette.dark to DesignTokens.dark, SpeakerPalette.light to DesignTokens.light)) {
            for (color in palette) {
                val ratio = ColorContrast.contrastRatio(color, SpeakerPalette.background(colors))
                assertTrue(
                    ColorContrast.passesText(ratio),
                    "color $color contrasts $ratio against ${colors.surface}",
                )
            }
        }
    }

    @Test
    fun defaults_are_eight_distinct_colours() {
        assertEquals(8, SpeakerPalette.dark.size)
        assertEquals(8, SpeakerPalette.light.size)
        assertEquals(8, SpeakerPalette.dark.toSet().size)
        assertEquals(8, SpeakerPalette.light.toSet().size)
    }

    @Test
    fun is_dark_follows_the_surface_luminance() {
        assertTrue(SpeakerPalette.isDark(DesignTokens.dark))
        assertFalse(SpeakerPalette.isDark(DesignTokens.light))
    }

    @Test
    fun resolve_applies_overrides_per_slot_and_keeps_defaults_elsewhere() {
        val resolved =
            SpeakerPalette.resolve(
                DesignTokens.dark,
                listOf("#112233", null),
            )

        assertEquals(Color(0xFF112233), resolved[0])
        assertEquals(SpeakerPalette.dark[1], resolved[1])
        assertEquals(SpeakerPalette.dark[7], resolved[7])
    }

    @Test
    fun resolve_falls_back_on_a_malformed_or_short_override_list() {
        val resolved = SpeakerPalette.resolve(DesignTokens.light, listOf("nope"))

        assertEquals(SpeakerPalette.light, resolved)
    }
}
