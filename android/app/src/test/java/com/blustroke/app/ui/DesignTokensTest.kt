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
        assertEquals(0xFF000000.toInt(), DesignTokens.dark.surface.toArgbInt())
        assertEquals(0xFF5BD8C7.toInt(), DesignTokens.dark.primary.toArgbInt())
        assertEquals(0xFFB6F5EA.toInt(), DesignTokens.dark.onPrimaryContainer.toArgbInt())
        assertEquals(0xFFFFB4AB.toInt(), DesignTokens.dark.error.toArgbInt())
        assertEquals(0xFF7EE2A8.toInt(), DesignTokens.dark.success.toArgbInt())
        assertEquals(0xFFFFD166.toInt(), DesignTokens.dark.warning.toArgbInt())
        assertEquals(0xFF7FB8FF.toInt(), DesignTokens.dark.info.toArgbInt())
    }

    @Test
    fun lightPaletteMatchesTheBrief() {
        assertEquals(0xFFFBFAFE.toInt(), DesignTokens.light.surface.toArgbInt())
        assertEquals(0xFF00695F.toInt(), DesignTokens.light.primary.toArgbInt())
        assertEquals(0xFFA5F2E4.toInt(), DesignTokens.light.primaryContainer.toArgbInt())
        assertEquals(0xFF4A4A55.toInt(), DesignTokens.light.onSurfaceVariant.toArgbInt())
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
        val (darkBase, dark) = resolvePalette(ThemeMode.DARK, ThemeMode.LIGHT, emptyMap())
        assertTrue(darkBase)
        assertEquals(DesignTokens.dark.surface, dark.surface)

        val (lightBase, light) = resolvePalette(ThemeMode.LIGHT, ThemeMode.DARK, emptyMap())
        assertFalse(lightBase)
        assertEquals(DesignTokens.light.surface, light.surface)

        val (customDark, custom) =
            resolvePalette(
                ThemeMode.CUSTOM,
                ThemeMode.DARK,
                mapOf("primary" to Color(0xFF123456)),
            )
        assertTrue(customDark)
        assertEquals(0xFF123456.toInt(), custom.primary.toArgbInt())
        assertEquals(DesignTokens.dark.surface, custom.surface)

        val (customLight, customLightColors) =
            resolvePalette(
                ThemeMode.CUSTOM,
                ThemeMode.LIGHT,
                mapOf("primary" to Color(0xFF123456)),
            )
        assertFalse(customLight)
        assertEquals(DesignTokens.light.surface, customLightColors.surface)
    }

    @Test
    fun themeModeFallsBackToDark() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("nonsense"))
        assertEquals(ThemeMode.CUSTOM, ThemeMode.fromKey("custom"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("light"))
    }
}

private fun Color.toArgbInt(): Int = toArgb()
