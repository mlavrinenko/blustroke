package com.blustroke.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** The active [BlustrokeColors], including the success/warning/info extras. */
val LocalBlustrokeColors = staticCompositionLocalOf { DesignTokens.dark }

/**
 * Resolves a mode and its custom overrides to a base scheme and palette.
 * [systemDark] is the phone's own night setting, read only by [ThemeMode.SYSTEM].
 */
fun resolvePalette(
    mode: ThemeMode,
    customBase: ThemeMode,
    overrides: Map<String, Color>,
    systemDark: Boolean,
): Pair<Boolean, BlustrokeColors> {
    val dark =
        when (mode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> systemDark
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
        // Elevation is carried by the container ramp, not by a tint: a card
        // is a lighter sheet, not a bluer one.
        surfaceTint = Color.Transparent,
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
    val (dark, colors) =
        resolvePalette(
            theme.mode,
            theme.customBase,
            theme.customOverrides,
            systemDark = isSystemInDarkTheme(),
        )
    val view = LocalView.current
    if (!view.isInEditMode) {
        // The status and navigation bar icons belong to the scheme, not to the
        // system's night setting: on milky paper they must be dark, and a
        // white clock on a pale surface is unreadable.
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = colors.toColorScheme(dark), typography = blustrokeTypography()) {
        CompositionLocalProvider(LocalBlustrokeColors provides colors, content = content)
    }
}

/** Unwraps the activity behind a Compose view's context. */
private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) {
            return context
        }
        context = context.baseContext
    }
    return null
}
