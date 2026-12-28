package com.blustroke.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the Settings section registry and the back behaviour. */
class SettingsNavTest {
    @Test
    fun `a new nav opens on the section list`() {
        val nav = SettingsNav()
        assertTrue(nav.onList)
        assertEquals(null, nav.section)
    }

    @Test
    fun `open selects exactly one section and back returns to the list`() {
        for (section in SettingsSection.entries) {
            val open = SettingsNav().open(section)
            assertFalse(open.onList)
            assertEquals(section, open.section)
            val back = open.back()
            assertTrue(back.onList)
            assertEquals(null, back.section)
        }
    }

    @Test
    fun `opening a second section replaces the first`() {
        val nav = SettingsNav().open(SettingsSection.PAIRING).open(SettingsSection.ABOUT)
        assertEquals(SettingsSection.ABOUT, nav.section)
    }

    @Test
    fun `every section is labelled and described`() {
        assertTrue(SettingsSection.entries.isNotEmpty())
        for (section in SettingsSection.entries) {
            assertTrue("${section.name} has no title", section.titleRes != 0)
            assertTrue("${section.name} has no summary", section.summaryRes != 0)
        }
    }

    @Test
    fun `only debug builds offer the WAV probe`() {
        val support = SettingsGroup.SUPPORT
        assertTrue(SettingsSection.DEBUG in support.sections(debug = true))
        assertEquals(listOf(SettingsSection.LOGS, SettingsSection.ABOUT), support.sections(debug = false))
    }

    @Test
    fun `section titles are unique`() {
        val titles = SettingsSection.entries.map { it.titleRes }
        assertEquals(titles.size, titles.distinct().size)
    }

    @Test
    fun `the registry lists every current subject in order`() {
        assertEquals(
            listOf(
                SettingsSection.DEVICES,
                SettingsSection.KEYBOARD_LAYOUTS,
                SettingsSection.PAIRING,
                SettingsSection.DECODING,
                SettingsSection.HOTWORDS,
                SettingsSection.COMMANDS,
                SettingsSection.KEYS,
                SettingsSection.APPEARANCE,
                SettingsSection.LANGUAGE,
                SettingsSection.SESSIONS,
                SettingsSection.DIARIZATION,
                SettingsSection.LOGS,
                SettingsSection.DEBUG,
                SettingsSection.ABOUT,
            ),
            SettingsSection.entries,
        )
    }
}
