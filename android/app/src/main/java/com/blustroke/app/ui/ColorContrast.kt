package com.blustroke.app.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/**
 * The WCAG 2 contrast maths the custom colour editor validates with.
 *
 * Pure and free of Android, so the JVM tests pin the same numbers the editor
 * shows. [TEXT_MIN_RATIO] blocks a text choice; [UI_MIN_RATIO] only warns for a
 * boundary like the outline, which is decorative rather than read.
 */
object ColorContrast {
    /** The WCAG AA ratio for normal text. */
    const val TEXT_MIN_RATIO: Double = 4.5

    /** The WCAG ratio for a non-text UI boundary. */
    const val UI_MIN_RATIO: Double = 3.0

    /** WCAG relative luminance of [color] (0 for black, 1 for white). */
    fun relativeLuminance(color: Color): Double =
        0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)

    /** The WCAG contrast ratio between [a] and [b], from 1.0 to 21.0. */
    fun contrastRatio(
        a: Color,
        b: Color,
    ): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val lighter = if (la > lb) la else lb
        val darker = if (la > lb) lb else la
        return (lighter + 0.05) / (darker + 0.05)
    }

    /**
     * Black or white, whichever contrasts more with [background]. Always at or
     * above [TEXT_MIN_RATIO] because the crossover case is ~4.58:1, so a
     * derived on-colour is safe rather than a guess.
     */
    fun bestOn(background: Color): Color =
        if (contrastRatio(Color.Black, background) >= contrastRatio(Color.White, background)) {
            Color.Black
        } else {
            Color.White
        }

    /** Whether a text pair at [ratio] meets WCAG AA. */
    fun passesText(ratio: Double): Boolean = ratio >= TEXT_MIN_RATIO

    /** Whether a boundary pair at [ratio] misses the 3:1 advisory. */
    fun warnsBoundary(ratio: Double): Boolean = ratio < UI_MIN_RATIO

    /** Linearises one sRGB channel. */
    private fun channel(value: Float): Double {
        val v = value.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
}
