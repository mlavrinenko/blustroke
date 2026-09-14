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
            assertTrue("${section.name} has no title", section.title.isNotBlank())
            assertTrue("${section.name} has no summary", section.summary.isNotBlank())
        }
    }

    @Test
    fun `section titles are unique`() {
        val titles = SettingsSection.entries.map { it.title }
        assertEquals(titles.size, titles.distinct().size)
    }

    @Test
    fun `the registry lists every current subject in order`() {
        assertEquals(
            listOf(
                "Profiles",
                "Keyboard layouts",
                "Pairing",
                "Appearance",
                "Keys",
                "Commands",
                "Logs",
                "Debug",
                "About",
            ),
            SettingsSection.entries.map { it.title },
        )
    }
}
