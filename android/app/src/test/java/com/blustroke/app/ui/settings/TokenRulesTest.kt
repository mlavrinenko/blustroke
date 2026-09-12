package com.blustroke.app.ui.settings

import com.blustroke.app.ui.BlustrokeColors
import com.blustroke.app.ui.ColorContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the token rule table the custom editor walks. */
class TokenRulesTest {

    @Test
    fun `every editable token has exactly one rule`() {
        assertEquals(BlustrokeColors.customKeys.sorted(), TokenRules.all.map { it.key }.sorted())
        for (key in BlustrokeColors.customKeys) {
            assertNotNull("no rule for $key", TokenRules.forKey(key))
        }
    }

    @Test
    fun `every text token names the fill it is read against`() {
        for (rule in TokenRules.all.filter { it.role == TokenRole.TEXT }) {
            assertTrue("${rule.key} has no against", !rule.against.isNullOrEmpty())
        }
    }

    @Test
    fun `derived on colours clear the text threshold against their token`() {
        val dark = com.blustroke.app.ui.DesignTokens.dark
        for (rule in TokenRules.all.filter { it.role == TokenRole.TEXT }) {
            val background = dark.get(requireNotNull(rule.against))
            assertNotNull(background)
            val ratio = ColorContrast.contrastRatio(ColorContrast.bestOn(requireNotNull(background)), requireNotNull(background))
            assertTrue("${rule.key} derives to $ratio", ColorContrast.passesText(ratio))
        }
    }

    @Test
    fun `the outline is a boundary and the surface is a fill`() {
        assertEquals(TokenRole.BOUNDARY, TokenRules.forKey("outline")?.role)
        assertEquals(TokenRole.BACKGROUND, TokenRules.forKey("surface")?.role)
    }
}
