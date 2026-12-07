package com.blustroke.app.ui

import androidx.compose.ui.graphics.Color

/**
 * The eight colours the Dictate transcript paints speaker runs with.
 *
 * The defaults follow the active theme: bright hues on a dark background and
 * deep ones on a light one, each clearing WCAG AA against the theme's surface.
 * A user override replaces one slot; the store keeps `#RRGGBB` strings, so
 * resolution stays pure and JVM-testable.
 */
object SpeakerPalette {
    /** The default colours on a dark surface, bright enough for AA text. */
    val dark: List<Color> =
        listOf(
            Color(0xFF7FD4F0), // ink
            Color(0xFFFFD166), // ochre
            Color(0xFF7EE2A8), // moss
            Color(0xFFFF9E8A), // rust
            Color(0xFFC3A8F0), // plum
            Color(0xFF6FD8C8), // teal
            Color(0xFFF2A65A), // sienna
            Color(0xFFA9C7E8), // slate
        )

    /** The default colours on a light surface, dark enough for AA text. */
    val light: List<Color> =
        listOf(
            Color(0xFF0B5C7A), // ink
            Color(0xFF8A5A00), // ochre
            Color(0xFF1F6B4A), // moss
            Color(0xFFA33A2B), // rust
            Color(0xFF5B4B8A), // plum
            Color(0xFF2F6E7E), // teal
            Color(0xFF7A4A1F), // sienna
            Color(0xFF4A5A6A), // slate
        )

    /** True when [colors] is a dark scheme. */
    fun isDark(colors: BlustrokeColors): Boolean = ColorContrast.relativeLuminance(colors.surface) < 0.5

    /** The default palette for [colors]. */
    fun defaults(colors: BlustrokeColors): List<Color> = if (isDark(colors)) dark else light

    /**
     * The effective palette: [overrides] (a `#RRGGBB` string or null per
     * slot) on top of the defaults. A malformed or short list falls back per
     * slot, so a bad store can never leave a speaker uncoloured.
     */
    fun resolve(
        colors: BlustrokeColors,
        overrides: List<String?>,
    ): List<Color> =
        defaults(colors).mapIndexed { slot, fallback ->
            overrides.getOrNull(slot)?.let(::parseHexColor) ?: fallback
        }

    /** The surface speaker colors are read against. */
    fun background(colors: BlustrokeColors): Color = colors.surface
}
