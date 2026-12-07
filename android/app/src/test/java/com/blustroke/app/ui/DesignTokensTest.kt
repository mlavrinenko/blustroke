package com.blustroke.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesignTokensTest {
    @Test
    fun darkPaletteMatchesTheBrief() {
        assertEquals(0xFF0A141A.toInt(), DesignTokens.dark.surface.toArgbInt())
        assertEquals(0xFF7FD4F0.toInt(), DesignTokens.dark.primary.toArgbInt())
        assertEquals(0xFFC3E9F7.toInt(), DesignTokens.dark.onPrimaryContainer.toArgbInt())
        assertEquals(0xFFFFB4AB.toInt(), DesignTokens.dark.error.toArgbInt())
        assertEquals(0xFF7EE2A8.toInt(), DesignTokens.dark.success.toArgbInt())
        assertEquals(0xFFFFD166.toInt(), DesignTokens.dark.warning.toArgbInt())
        assertEquals(0xFF7FB8FF.toInt(), DesignTokens.dark.info.toArgbInt())
    }

    @Test
    fun lightPaletteMatchesTheBrief() {
        assertEquals(0xFFE9F2F6.toInt(), DesignTokens.light.surface.toArgbInt())
        assertEquals(0xFF0B5C7A.toInt(), DesignTokens.light.primary.toArgbInt())
        assertEquals(0xFFC3E2F0.toInt(), DesignTokens.light.primaryContainer.toArgbInt())
        assertEquals(0xFF3F5866.toInt(), DesignTokens.light.onSurfaceVariant.toArgbInt())
    }

    @Test
    fun overridesApplyKnownKeysAndIgnoreUnknownOnes() {
        val overridden =
            DesignTokens.dark.withOverrides(
                mapOf("primary" to Color(0xFF123456), "nonsense" to Color.Red),
            )
        assertEquals(0xFF123456.toInt(), overridden.primary.toArgbInt())
        assertEquals(DesignTokens.dark.surface, overridden.surface)
    }

    @Test
    fun getReadsEveryCustomToken() {
        for (key in BlustrokeColors.customKeys) {
            assertTrue(DesignTokens.dark.get(key) != null, "missing token $key")
        }
        assertNull(DesignTokens.dark.get("not-a-token"))
    }

    @Test
    fun hexRoundTripsOpaqueColors() {
        val color = Color(0xFF5BD8C7)
        assertEquals("#5BD8C7", color.toHexString())
        assertEquals(color, parseHexColor("#5BD8C7"))
        assertEquals(color, parseHexColor("5bd8c7"))
    }

    @Test
    fun hexAcceptsAlphaAndRejectsGarbage() {
        assertEquals(Color(0x805BD8C7), parseHexColor("#805BD8C7"))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("#GGGGGG"))
        assertNull(parseHexColor(""))
    }

    @Test
    fun resolvePaletteTracksModeAndBase() {
        val (darkBase, dark) =
            resolvePalette(ThemeMode.DARK, ThemeMode.LIGHT, emptyMap(), systemDark = false)
        assertTrue(darkBase)
        assertEquals(DesignTokens.dark.surface, dark.surface)

        val (lightBase, light) =
            resolvePalette(ThemeMode.LIGHT, ThemeMode.DARK, emptyMap(), systemDark = true)
        assertFalse(lightBase)
        assertEquals(DesignTokens.light.surface, light.surface)

        val (customDark, custom) =
            resolvePalette(
                ThemeMode.CUSTOM,
                ThemeMode.DARK,
                mapOf("primary" to Color(0xFF123456)),
                systemDark = false,
            )
        assertTrue(customDark)
        assertEquals(0xFF123456.toInt(), custom.primary.toArgbInt())
        assertEquals(DesignTokens.dark.surface, custom.surface)

        val (customLight, customLightColors) =
            resolvePalette(
                ThemeMode.CUSTOM,
                ThemeMode.LIGHT,
                mapOf("primary" to Color(0xFF123456)),
                systemDark = true,
            )
        assertFalse(customLight)
        assertEquals(DesignTokens.light.surface, customLightColors.surface)
    }

    @Test
    fun systemModeFollowsThePhone() {
        val (dark, darkColors) =
            resolvePalette(ThemeMode.SYSTEM, ThemeMode.LIGHT, emptyMap(), systemDark = true)
        assertTrue(dark)
        assertEquals(DesignTokens.dark.surface, darkColors.surface)

        val (light, lightColors) =
            resolvePalette(ThemeMode.SYSTEM, ThemeMode.DARK, emptyMap(), systemDark = false)
        assertFalse(light)
        assertEquals(DesignTokens.light.surface, lightColors.surface)
    }

    @Test
    fun themeModeFallsBackToThePhone() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("nonsense"))
        assertEquals(ThemeMode.CUSTOM, ThemeMode.fromKey("custom"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("dark"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("system"))
    }

    @Test
    fun customBaseIsAlwaysOneOfTheTwoSchemes() {
        assertEquals(ThemeMode.LIGHT, ThemeMode.baseFromKey(null))
        assertEquals(ThemeMode.LIGHT, ThemeMode.baseFromKey("light"))
        assertEquals(ThemeMode.DARK, ThemeMode.baseFromKey("dark"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.baseFromKey("system"))
    }
}

private fun Color.toArgbInt(): Int = toArgb()
