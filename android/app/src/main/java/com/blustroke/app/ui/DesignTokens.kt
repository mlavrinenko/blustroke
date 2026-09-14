package com.blustroke.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.blustroke.app.R

/**
 * The semantic colour set, defined once and read by both schemes.
 *
 * Every value here comes from the design prototype's `:root` /
 * `[data-theme="light"]` blocks. Success, warning and info are status colours
 * and are always paired with a ✓ / ! / i glyph in the UI, never colour alone.
 *
 * Extra roles (`onTertiary`, `onWarning`) are not in the palette brief but are
 * needed to build a complete Material 3 scheme without falling back to M3's
 * purple baseline; they take the prototype's companion values.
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

/** The two palettes, dark first because dark is the app default. */
object DesignTokens {
    val dark: BlustrokeColors =
        BlustrokeColors(
            surface = Color(0xFF000000),
            surfaceContainerLowest = Color(0xFF050506),
            surfaceContainerLow = Color(0xFF0B0B0E),
            surfaceContainer = Color(0xFF121216),
            surfaceContainerHigh = Color(0xFF1B1B20),
            surfaceContainerHighest = Color(0xFF24242A),
            onSurface = Color(0xFFE9E9EC),
            onSurfaceVariant = Color(0xFFB6B6C0),
            outline = Color(0xFF8E8E99),
            outlineVariant = Color(0xFF3C3C46),
            primary = Color(0xFF5BD8C7),
            onPrimary = Color(0xFF00201B),
            primaryContainer = Color(0xFF0C3B34),
            onPrimaryContainer = Color(0xFFB6F5EA),
            secondary = Color(0xFFA9C7E8),
            onSecondary = Color(0xFF0B2233),
            secondaryContainer = Color(0xFF22384C),
            onSecondaryContainer = Color(0xFFCFE4FA),
            tertiary = Color(0xFFD3B8E8),
            onTertiary = Color(0xFF1D1030),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            success = Color(0xFF7EE2A8),
            warning = Color(0xFFFFD166),
            onWarning = Color(0xFF241A00),
            info = Color(0xFF7FB8FF),
        )

    val light: BlustrokeColors =
        BlustrokeColors(
            surface = Color(0xFFFBFAFE),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF5F4FA),
            surfaceContainer = Color(0xFFEEEDF4),
            surfaceContainerHigh = Color(0xFFE7E6EF),
            surfaceContainerHighest = Color(0xFFE0DFEA),
            onSurface = Color(0xFF1B1B21),
            onSurfaceVariant = Color(0xFF4A4A55),
            outline = Color(0xFF767680),
            outlineVariant = Color(0xFFC7C6D2),
            primary = Color(0xFF00695F),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFA5F2E4),
            onPrimaryContainer = Color(0xFF00201B),
            secondary = Color(0xFF3A5A7A),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFD2E4F8),
            onSecondaryContainer = Color(0xFF0B2233),
            tertiary = Color(0xFF6B4E84),
            onTertiary = Color(0xFFFFFFFF),
            error = Color(0xFFBA1A1A),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFFFDAD6),
            success = Color(0xFF1E6B3A),
            warning = Color(0xFF8A5A00),
            onWarning = Color(0xFFFFFFFF),
            info = Color(0xFF205FA6),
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
