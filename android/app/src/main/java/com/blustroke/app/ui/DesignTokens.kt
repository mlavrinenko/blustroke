package com.blustroke.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.blustroke.app.R

/**
 * The semantic colour set, defined once and read by both schemes.
 *
 * Success, warning and info are status colours and are always paired with a
 * ✓ / ! / i glyph in the UI, never colour alone.
 *
 * Extra roles (`onTertiary`, `onWarning`) are not Material 3 roles but are
 * needed to build a complete scheme without falling back to M3's purple
 * baseline; they carry the companion values of the same world.
 */
data class BlustrokeColors(
    val surface: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val success: Color,
    val warning: Color,
    val onWarning: Color,
    val info: Color,
) {
    /** Returns a copy with the named token replaced; unknown keys are ignored. */
    fun apply(
        key: String,
        value: Color,
    ): BlustrokeColors =
        when (key) {
            "surface" -> copy(surface = value)
            "surfaceContainerLowest" -> copy(surfaceContainerLowest = value)
            "surfaceContainerLow" -> copy(surfaceContainerLow = value)
            "surfaceContainer" -> copy(surfaceContainer = value)
            "surfaceContainerHigh" -> copy(surfaceContainerHigh = value)
            "surfaceContainerHighest" -> copy(surfaceContainerHighest = value)
            "onSurface" -> copy(onSurface = value)
            "onSurfaceVariant" -> copy(onSurfaceVariant = value)
            "outline" -> copy(outline = value)
            "outlineVariant" -> copy(outlineVariant = value)
            "primary" -> copy(primary = value)
            "onPrimary" -> copy(onPrimary = value)
            "primaryContainer" -> copy(primaryContainer = value)
            "onPrimaryContainer" -> copy(onPrimaryContainer = value)
            "secondary" -> copy(secondary = value)
            "onSecondary" -> copy(onSecondary = value)
            "secondaryContainer" -> copy(secondaryContainer = value)
            "onSecondaryContainer" -> copy(onSecondaryContainer = value)
            "tertiary" -> copy(tertiary = value)
            "onTertiary" -> copy(onTertiary = value)
            "error" -> copy(error = value)
            "onError" -> copy(onError = value)
            "errorContainer" -> copy(errorContainer = value)
            "success" -> copy(success = value)
            "warning" -> copy(warning = value)
            "onWarning" -> copy(onWarning = value)
            "info" -> copy(info = value)
            else -> this
        }

    /** The current value of the named token, or null if the key is unknown. */
    fun get(key: String): Color? =
        when (key) {
            "surface" -> surface
            "surfaceContainerLowest" -> surfaceContainerLowest
            "surfaceContainerLow" -> surfaceContainerLow
            "surfaceContainer" -> surfaceContainer
            "surfaceContainerHigh" -> surfaceContainerHigh
            "surfaceContainerHighest" -> surfaceContainerHighest
            "onSurface" -> onSurface
            "onSurfaceVariant" -> onSurfaceVariant
            "outline" -> outline
            "outlineVariant" -> outlineVariant
            "primary" -> primary
            "onPrimary" -> onPrimary
            "primaryContainer" -> primaryContainer
            "onPrimaryContainer" -> onPrimaryContainer
            "secondary" -> secondary
            "onSecondary" -> onSecondary
            "secondaryContainer" -> secondaryContainer
            "onSecondaryContainer" -> onSecondaryContainer
            "tertiary" -> tertiary
            "onTertiary" -> onTertiary
            "error" -> error
            "onError" -> onError
            "errorContainer" -> errorContainer
            "success" -> success
            "warning" -> warning
            "onWarning" -> onWarning
            "info" -> info
            else -> null
        }

    companion object {
        /**
         * The tokens the custom palette can override, matching the prototype's
         * `CUSTOM_KEYS`. Custom inherits everything else from its base scheme.
         */
        val customKeys: List<String> =
            listOf(
                "surface",
                "onSurface",
                "primary",
                "onPrimary",
                "primaryContainer",
                "onPrimaryContainer",
                "error",
                "onError",
                "surfaceContainer",
                "surfaceContainerHigh",
                "onSurfaceVariant",
                "outline",
            )

        /** Human labels for the custom editor, keyed by token. */
        val customLabels: Map<String, Int> =
            mapOf(
                "surface" to R.string.token_surface,
                "onSurface" to R.string.token_on_surface,
                "primary" to R.string.token_primary,
                "onPrimary" to R.string.token_on_primary,
                "primaryContainer" to R.string.token_primary_container,
                "onPrimaryContainer" to R.string.token_on_primary_container,
                "error" to R.string.token_error,
                "onError" to R.string.token_on_error,
                "surfaceContainer" to R.string.token_surface_container,
                "surfaceContainerHigh" to R.string.token_surface_container_high,
                "onSurfaceVariant" to R.string.token_on_surface_variant,
                "outline" to R.string.token_outline,
            )
    }
}

/**
 * The two palettes: one world, milk glass by day and glacial water by night.
 *
 * The surface is never neutral. Every step of the ramp carries the same cool
 * blue cast, so the app reads as a sheet of pale blue paper rather than a grey
 * panel with a blue accent on it. The ink is a deep blue-black, not black, and
 * the single accent is the ink itself — there is no second hue competing for
 * "selected".
 *
 * Light is the default because the identity is the paper. Dark is the same
 * world after the lights go out: the paper becomes deep water and the ink
 * becomes the only thing that glows.
 *
 * The light ramp is deliberately not monotonic. A card is a sheet laid on the
 * page, so `surfaceContainerLow` is *lighter* than `surface`; a sheet, a
 * toolbar and a keycap are wells cut into it, so `surfaceContainer` and up are
 * darker. Material's tonal-elevation tint is switched off in the scheme, so
 * these values are what the screen shows.
 */
object DesignTokens {
    val light: BlustrokeColors =
        BlustrokeColors(
            surface = Color(0xFFE9F2F6),
            surfaceContainerLowest = Color(0xFFFCFEFF),
            surfaceContainerLow = Color(0xFFF4F9FC),
            surfaceContainer = Color(0xFFDCE9F1),
            surfaceContainerHigh = Color(0xFFD2E2EC),
            surfaceContainerHighest = Color(0xFFC7DAE6),
            onSurface = Color(0xFF0C1E28),
            onSurfaceVariant = Color(0xFF3F5866),
            outline = Color(0xFF4E6A7A),
            outlineVariant = Color(0xFFAFC5D2),
            primary = Color(0xFF0B5C7A),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFC3E2F0),
            onPrimaryContainer = Color(0xFF06384C),
            secondary = Color(0xFF4A6B7C),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFD3E5EE),
            onSecondaryContainer = Color(0xFF12303E),
            tertiary = Color(0xFF8A5A3C),
            onTertiary = Color(0xFFFFFFFF),
            error = Color(0xFFA32B2B),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFF6D9D6),
            success = Color(0xFF1F6B4A),
            warning = Color(0xFF8A5A00),
            onWarning = Color(0xFFFFFFFF),
            info = Color(0xFF1F5F8A),
        )

    val dark: BlustrokeColors =
        BlustrokeColors(
            surface = Color(0xFF0A141A),
            surfaceContainerLowest = Color(0xFF060E13),
            surfaceContainerLow = Color(0xFF0E1A21),
            surfaceContainer = Color(0xFF132029),
            surfaceContainerHigh = Color(0xFF1A2A34),
            surfaceContainerHighest = Color(0xFF22343F),
            onSurface = Color(0xFFDCE9F0),
            onSurfaceVariant = Color(0xFFA3BAC7),
            outline = Color(0xFF7A93A2),
            outlineVariant = Color(0xFF2E4350),
            primary = Color(0xFF7FD4F0),
            onPrimary = Color(0xFF00323F),
            primaryContainer = Color(0xFF0E4A5E),
            onPrimaryContainer = Color(0xFFC3E9F7),
            secondary = Color(0xFF9FC4D6),
            onSecondary = Color(0xFF0B2233),
            secondaryContainer = Color(0xFF1B3A4A),
            onSecondaryContainer = Color(0xFFCFE4FA),
            tertiary = Color(0xFFD9B08C),
            onTertiary = Color(0xFF2A1608),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            // A stain, not a warning light: the send badge is a background span
            // inside the transcript, so the container has to sit close to the
            // page. Material's #93000A reads as a red block on this surface.
            errorContainer = Color(0xFF521A17),
            success = Color(0xFF7EE2A8),
            warning = Color(0xFFFFD166),
            onWarning = Color(0xFF241A00),
            info = Color(0xFF7FB8FF),
        )
}

/** Overlays [overrides] (token name to colour) on top of this palette. */
fun BlustrokeColors.withOverrides(overrides: Map<String, Color>): BlustrokeColors =
    overrides.entries.fold(this) { colors, (key, value) -> colors.apply(key, value) }

/** Formats an opaque colour as `#RRGGBB`, the form the store persists. */
fun Color.toHexString(): String = "#%06X".format(toArgb() and 0xFFFFFF)

/**
 * Parses `#RRGGBB` or `#AARRGGBB` (the leading `#` optional, case
 * insensitive), returning null for anything else so a half-typed field never
 * replaces a good colour.
 */
fun parseHexColor(text: String): Color? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return null
    if (!hex.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return null
    val value = hex.toLongOrNull(16) ?: return null
    val argb = if (hex.length == 6) 0xFF000000L or value else value
    return Color(argb.toInt())
}
