package com.blustroke.app

import com.blustroke.proto.Mods
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pins the device-for-model rules the Models activation flow renders. */
class DeviceMatchTest {
    private val en = Language.parse("en")
    private val ru = Language.parse("ru")
    private val zh = Language.parse("zh")

    private val layouts: LayoutCatalog =
        LayoutCatalog.parse(
            "us\tEnglish (US)\nlanguage=en\n" +
                "ru\tRussian\nlanguage=ru\n",
        )

    private val languageCatalog = LanguageCatalog.parse("en English\nru Russian\nzh Chinese")

    private fun entry(
        id: String,
        languages: List<Language>,
        default: Boolean = false,
    ) = ModelEntry(
        id = id,
        name = id,
        sizeMb = 1,
        mode = ModelMode.STREAMING,
        family = ModelFamily.TRANSDUCER,
        languages = LanguageCoverage(languages, mixing = false),
        rtf = 0.1,
        memoryMb = 1,
        isDefault = default,
        files = emptyList(),
    )

    private val english = entry("en", listOf(en))
    private val mixed = entry("zh-en", listOf(zh, en))

    @Test
    fun `matches put full devices first and name what the rest miss`() {
        val devices =
            listOf(
                Device("device-1", "Russian PC", listOf("ru")),
                Device("device-2", "Desk", listOf("us")),
            )
        val matches = deviceMatches(english, devices, layouts)
        assertEquals(listOf("Desk", "Russian PC"), matches.map { it.device.name })
        assertEquals(DeviceFit.FULL, matches[0].fit)
        assertEquals(DeviceFit.NONE, matches[1].fit)
        assertEquals(listOf(ru), matches[1].missing)
    }

    @Test
    fun `the quick pick takes the first full fit, else the first of the rest`() {
        val partial = Device("device-1", "Bilingual", listOf("ru", "us"))
        val full = Device("device-2", "Desk", listOf("us"))
        assertEquals("Desk", firstDeviceMatch(english, listOf(partial, full), layouts)?.device?.name)
        val onlyPartial = firstDeviceMatch(english, listOf(partial), layouts)
        assertEquals("Bilingual", onlyPartial?.device?.name)
        assertEquals(DeviceFit.PARTIAL, onlyPartial?.fit)
        assertNull(firstDeviceMatch(english, emptyList(), layouts))
    }

    @Test
    fun `a device naming no language is a full fit`() {
        val devices = listOf(Device("device-1", "Custom PC", listOf("homebrew")))
        val matches = deviceMatches(english, devices, layouts)
        assertEquals(DeviceFit.FULL, matches.single().fit)
        assertTrue(matches.single().missing.isEmpty())
    }

    @Test
    fun `a partial fit keeps the languages it misses`() {
        val devices = listOf(Device("device-1", "Bilingual", listOf("ru", "us")))
        val matches = deviceMatches(english, devices, layouts)
        assertEquals(DeviceFit.PARTIAL, matches.single().fit)
        assertEquals(listOf(ru), matches.single().missing)
    }

    @Test
    fun `missing languages name what the model cannot recognize`() {
        val device = Device("device-1", "PC", listOf("ru", "us"))
        assertEquals(listOf(ru), missingLanguages(device, english, layouts))
        assertTrue(missingLanguages(Device("device-1", "PC", listOf("us")), english, layouts).isEmpty())
        assertTrue(missingLanguages(null, english, layouts).isEmpty())
        assertTrue(missingLanguages(device, null, layouts).isEmpty())
    }

    @Test
    fun `languages in use fall back to the main model`() {
        assertEquals(listOf(en), languagesInUse(emptyList(), english))
        assertEquals(listOf(ru, en), languagesInUse(listOf(ru, en), mixed))
        assertTrue(languagesInUse(emptyList(), null).isEmpty())
    }

    @Test
    fun `auto layout exists only for a single language with a built-in`() {
        assertEquals("us", autoDeviceLayout(english, layouts))
        assertNull(autoDeviceLayout(mixed, layouts))
        assertNull(autoDeviceLayout(entry("zh", listOf(zh)), layouts))
    }

    @Test
    fun `activation seed lays out every language that ships a layout`() {
        val seed = activationSeed(english, layouts, languageCatalog)
        assertEquals("English", seed.name)
        assertEquals(listOf("us"), seed.layoutIds)

        val mixedSeed = activationSeed(mixed, layouts, languageCatalog)
        assertEquals("Chinese, English", mixedSeed.name)
        assertEquals(listOf("us"), mixedSeed.layoutIds)
    }

    @Test
    fun `activation seed falls back to the US layout when none matches`() {
        val seed = activationSeed(entry("zh", listOf(zh)), layouts, languageCatalog)
        assertEquals("Chinese", seed.name)
        assertEquals(listOf("us"), seed.layoutIds)
    }

    @Test
    fun `a custom layout contributes no language`() {
        val user = StoredLayout("layout-1", "Homebrew", Mods.NONE, emptyList())
        val catalog = LayoutCatalog.parse("us\tEnglish (US)\nlanguage=en\n", listOf(user))
        val device = Device("device-1", "Custom PC", listOf("layout-1"))
        assertTrue(deviceLanguages(device, catalog).isEmpty())
        assertEquals(DeviceFit.FULL, deviceMatches(english, listOf(device), catalog).single().fit)
    }

    @Test
    fun `the summary names the host OS only when it is not Linux`() {
        val mac = deviceSummary(Device("device-1", "MacBook", listOf("ru"), os = HostOs.MACOS), layouts, languageCatalog)
        assertTrue(mac.startsWith("macOS · "))
        val pc = deviceSummary(Device("device-1", "Desk", listOf("ru")), layouts, languageCatalog)
        assertTrue(!pc.startsWith("Linux"))
    }
}
