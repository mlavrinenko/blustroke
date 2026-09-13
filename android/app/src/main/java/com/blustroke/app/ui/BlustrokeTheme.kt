package com.blustroke.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** The active [BlustrokeColors], including the success/warning/info extras. */
val LocalBlustrokeColors = staticCompositionLocalOf { DesignTokens.dark }

/** Resolves a mode and its custom overrides to a base scheme and palette. */
fun resolvePalette(
    mode: ThemeMode,
    customBase: ThemeMode,
    overrides: Map<String, Color>,
): Pair<Boolean, BlustrokeColors> {
    val dark =
        when (mode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.CUSTOM -> customBase != ThemeMode.LIGHT
        }
    val base = if (dark) DesignTokens.dark else DesignTokens.light
    val colors = if (mode == ThemeMode.CUSTOM) base.withOverrides(overrides) else base
    return dark to colors
}

/** Maps the token set onto a complete Material 3 scheme, no purple defaults. */
fun BlustrokeColors.toColorScheme(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = primary,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = surfaceContainerHigh,
        onTertiaryContainer = onSurface,
        background = surface,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceContainerHighest,
        onSurfaceVariant = onSurfaceVariant,
        surfaceTint = primary,
        inverseSurface = onSurface,
        inverseOnSurface = surface,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onSurface,
        outline = outline,
        outlineVariant = outlineVariant,
        scrim = Color.Black,
        surfaceBright = surfaceContainerHighest,
        surfaceDim = surfaceContainer,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainerLowest = surfaceContainerLowest,
    )
}

/**
 * Wraps [content] in the current [BlustrokeColors] and the matching Material 3
 * scheme. Reads the controller's observable state, so switching mode or editing
 * a custom token recomposes the whole shell.
 */
@Composable
fun BlustrokeTheme(
    theme: ThemeController,
    content: @Composable () -> Unit,
) {
    val (dark, colors) = resolvePalette(theme.mode, theme.customBase, theme.customOverrides)
    MaterialTheme(colorScheme = colors.toColorScheme(dark)) {
        CompositionLocalProvider(LocalBlustrokeColors provides colors, content = content)
    }
}
