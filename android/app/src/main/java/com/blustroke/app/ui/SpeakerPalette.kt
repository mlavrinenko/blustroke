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
            Color(0xFF5BD8C7), // teal
            Color(0xFFFFD166), // amber
            Color(0xFF7FB8FF), // blue
            Color(0xFFFFB4AB), // coral
            Color(0xFF7EE2A8), // green
            Color(0xFFD3B8E8), // lilac
            Color(0xFFA9C7E8), // steel
            Color(0xFFF2A65A), // orange
        )

    /** The default colours on a light surface, dark enough for AA text. */
    val light: List<Color> =
        listOf(
            Color(0xFF00695F), // teal
            Color(0xFF8A5A00), // amber
            Color(0xFF205FA6), // blue
            Color(0xFFBA1A1A), // coral
            Color(0xFF1E6B3A), // green
            Color(0xFF6B4E84), // lilac
            Color(0xFF3A5A7A), // steel
            Color(0xFFA34A1F), // orange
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
