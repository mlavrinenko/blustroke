package com.blustroke.app

import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceBookTest {
    private fun entry(
        id: String,
        languages: List<String>,
        default: Boolean = false,
    ) = ModelEntry(
        id = id,
        name = id,
        sizeMb = 1,
        mode = ModelMode.STREAMING,
        family = ModelFamily.TRANSDUCER,
        languages = LanguageCoverage(languages.map { Language.parse(it) }, mixing = false),
        rtf = 0.1,
        memoryMb = 1,
        isDefault = default,
        files = emptyList(),
    )

    private val devices =
        listOf(
            Device("device-1", "Desk", listOf("us")),
            Device("device-2", "Laptop", listOf("ru")),
        )

    private val fixture: Map<String, String> by lazy { readFixture() }

    private fun readFixture(): Map<String, String> {
        val text =
            checkNotNull(DeviceBookTest::class.java.getResourceAsStream("/devices.txt")) {
                "android/fixtures/devices.txt is not on the unit-test classpath"
            }.bufferedReader()
                .use { it.readText() }
        return text
            .lineSequence()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line ->
                val split = line.indexOf('=')
                require(split > 0) { "malformed fixture line: $line" }
                line.substring(0, split) to line.substring(split + 1)
            }
    }

    private val fixtureDevices =
        listOf(
            Device("device-1", "Desk", listOf("us")),
            Device("device-2", "Laptop", listOf("ru")),
            Device(
                "device-3",
                "Bilingual",
                listOf("ru", "us"),
                SwitchChord(Mods.GUI, 0x2c),
                HostOs.MACOS,
            ),
        )

    @Test
    fun `the tracked fixture is exactly what the codec encodes`() {
        val stored = fixture.getValue("devices")
        assertEquals(fixtureDevices, decodeDevices(stored))
        assertEquals(stored, encodeDevices(fixtureDevices))
    }

    @Test
    fun `the tracked fixture pins the resolved active device`() {
        val activeId = fixture.getValue("active_device")
        assertEquals("device-3", activeId)
        assertEquals(fixtureDevices[2], DeviceBook(decodeDevices(fixture.getValue("devices")), activeId).active)
    }

    @Test
    fun `encode and decode keep every field`() {
        assertEquals(devices, decodeDevices(encodeDevices(devices)))
    }

    @Test
    fun `encode and decode keep the host OS`() {
        val mac = Device("device-1", "MacBook", listOf("de"), os = HostOs.MACOS)
        assertEquals(mac, decodeDevices(encodeDevices(listOf(mac))).single())
    }

    @Test
    fun `decode defaults the host OS for a record without one`() {
        val stored = "device-1\u001fDesk\u001fus\u001f8:2c"
        val decoded = decodeDevices(stored).single()
        assertEquals(HostOs.LINUX, decoded.os)
        assertEquals(SwitchChord(Mods.GUI, 0x2c), decoded.switchChord)
    }

    @Test
    fun `decode drops an unknown host OS to Linux but keeps the chord`() {
        val stored = "device-1\u001fDesk\u001fus\u001f8:2c,plan9"
        val decoded = decodeDevices(stored).single()
        assertEquals(HostOs.LINUX, decoded.os)
        assertEquals(SwitchChord(Mods.GUI, 0x2c), decoded.switchChord)
    }

    @Test
    fun `encode and decode keep the ordered layouts and the switch chord`() {
        val mixed =
            Device(
                "device-3",
                "Mixed",
                listOf("ru", "us"),
                SwitchChord(Mods.GUI, 0x2c),
            )
        val decoded = decodeDevices(encodeDevices(listOf(mixed))).single()
        assertEquals(listOf("ru", "us"), decoded.layoutIds)
        assertEquals(SwitchChord(Mods.GUI, 0x2c), decoded.switchChord)
    }

    @Test
    fun `decode reads a legacy profile record as a device`() {
        val stored = "profile-1\u001fDesk\u001fus>ru\u001fen\u001fzipformer-en\u001f8:2c\u001fmoonshine"
        val decoded = decodeDevices(stored).single()
        assertEquals(Device("profile-1", "Desk", listOf("us", "ru"), SwitchChord(Mods.GUI, 0x2c)), decoded)
        assertEquals(HostOs.LINUX, decoded.os)
    }

    @Test
    fun `decode reads a five-field legacy record without a chord`() {
        val stored = "profile-1\u001fDesk\u001fus\u001fen\u001fzipformer-en"
        val decoded = decodeDevices(stored).single()
        assertEquals(listOf("us"), decoded.layoutIds)
        assertNull(decoded.switchChord)
    }

    @Test
    fun `decode drops a malformed chord but keeps the device`() {
        val stored = "device-1\u001fDesk\u001fus>ru\u001fZZ:QQ"
        val decoded = decodeDevices(stored).single()
        assertEquals(listOf("us", "ru"), decoded.layoutIds)
        assertNull(decoded.switchChord)
    }

    @Test
    fun `decode drops malformed and duplicate records`() {
        val stored =
            listOf(
                "device-1\u001fDesk\u001fus\u001f",
                "broken",
                "device-1\u001fAgain\u001fus\u001f",
                "device-3\u001f\u001fus\u001f",
                "device-4\u001fLaptop\u001fru\u001f",
            ).joinToString("\u001e")
        assertEquals(
            listOf(
                Device("device-1", "Desk", listOf("us")),
                Device("device-4", "Laptop", listOf("ru")),
            ),
            decodeDevices(stored),
        )
    }

    @Test
    fun `layout signature moves with the order, the chord and the OS`() {
        val base = Device("device-1", "Desk", listOf("ru", "us"))
        assertEquals(base.layoutSignature(), base.copy(name = "Other").layoutSignature())
        assertTrue(base.copy(layoutIds = listOf("us", "ru")).layoutSignature() != base.layoutSignature())
        assertTrue(
            base.copy(switchChord = SwitchChord(Mods.GUI, 0x2c)).layoutSignature() !=
                base.layoutSignature(),
        )
        assertTrue(base.copy(os = HostOs.MACOS).layoutSignature() != base.layoutSignature())
    }

    @Test
    fun `validate refuses a blank or taken name`() {
        val book = DeviceBook(devices, "device-1")
        assertEquals(DeviceError.NAME_REQUIRED, book.validate("  "))
        assertEquals(DeviceError.NAME_TAKEN, book.validate("laptop"))
        assertNull(book.validate("Laptop", exceptId = "device-2"))
        assertNull(book.validate("Phone"))
    }

    @Test
    fun `add makes the first device active and keeps a later active`() {
        val fresh = DeviceBook(emptyList(), null).add("One", listOf("us"), HostOs.LINUX)
        assertEquals("device-1", fresh.active?.id)
        val added = fresh.add("Two", listOf("ru"), HostOs.MACOS)
        assertEquals("device-1", added.active?.id)
        assertEquals(listOf("One", "Two"), added.devices.map { it.name })
        assertEquals(HostOs.MACOS, added.devices[1].os)
    }

    @Test
    fun `update replaces only the named device`() {
        val book =
            DeviceBook(devices, "device-2").update(
                "device-2",
                "  Laptop  ",
                listOf("us"),
                HostOs.WINDOWS,
                SwitchChord(Mods.GUI, 0x2c),
            )
        assertEquals("Laptop", book.devices[1].name)
        assertEquals(listOf("us"), book.devices[1].layoutIds)
        assertEquals(HostOs.WINDOWS, book.devices[1].os)
        assertEquals(SwitchChord(Mods.GUI, 0x2c), book.devices[1].switchChord)
        assertEquals("Desk", book.devices[0].name)
    }

    @Test
    fun `remove keeps the last device and falls the active back`() {
        val book = DeviceBook(devices, "device-1")
        val removed = book.remove("device-1")
        assertEquals(listOf("device-2"), removed.devices.map { it.id })
        assertEquals("device-2", removed.activeId)
        val single = DeviceBook(listOf(devices[0]), "device-1")
        assertEquals(single, single.remove("device-1"))
    }

    @Test
    fun `duplicate gets a free name and stays inactive`() {
        val book = DeviceBook(devices, "device-1").duplicate("device-1", "%1\$s copy")
        assertEquals("Desk copy", book.devices[2].name)
        assertEquals("device-1", book.activeId)
        assertEquals(devices[0].copy(id = "device-3", name = "Desk copy"), book.devices[2])
    }

    @Test
    fun `activate ignores an unknown id`() {
        val book = DeviceBook(devices, "device-1")
        assertEquals("device-2", book.activate("device-2").activeId)
        assertEquals(book, book.activate("gone"))
    }

    @Test
    fun `an absent store is an empty book with no active device`() {
        val book = deviceBook(null)
        assertTrue(book.devices.isEmpty())
        assertNull(book.active)
    }

    @Test
    fun `an empty store is left empty, never seeded`() {
        val book = deviceBook(DeviceBook(emptyList(), null))
        assertTrue(book.devices.isEmpty())
        assertNull(book.active)
    }

    @Test
    fun `an existing store is kept untouched`() {
        val stored = DeviceBook(devices, "device-2")
        assertEquals(stored, deviceBook(stored))
    }

    @Test
    fun `a draft carries the US layout and no name`() {
        val draft = deviceDraft()
        assertEquals("", draft.name)
        assertEquals(listOf("us"), draft.layoutIds)
        assertNull(draft.switchChord)
        assertEquals(HostOs.LINUX, draft.os)
    }

    @Test
    fun `a draft can be prefilled by the activation flow`() {
        val draft = deviceDraft(name = "Russian", layoutIds = listOf("ru"))
        assertEquals("Russian", draft.name)
        assertEquals(listOf("ru"), draft.layoutIds)
    }

    @Test
    fun `device languages follow the layout cycle and drop duplicates`() {
        val device = Device("device-1", "Desk", listOf("ru", "us", "ru"))
        assertEquals(listOf(ru, en), deviceLanguages(device, catalog))
    }

    @Test
    fun `device languages follow the map the device OS resolves`() {
        // Synthetic: the mac map names French so the resolved section is visible.
        val macDe = "de\tGerman\nlanguage=fr\n"
        val withMap = LayoutCatalog.parse(LAYOUTS, overlayTexts = mapOf(HostOs.MACOS to macDe))
        val device = Device("device-1", "MacBook", listOf("de"), os = HostOs.MACOS)
        assertEquals(listOf(Language.parse("fr")), deviceLanguages(device, withMap))
        assertEquals(listOf(de), deviceLanguages(device, catalog))
    }

    @Test
    fun `a user layout and an unknown id contribute no language`() {
        val user = StoredLayout("layout-1", "Custom", Mods.NONE, emptyList())
        val withUser = LayoutCatalog.parse(LAYOUTS, listOf(user))
        val device = Device("device-1", "Desk", listOf("us", "layout-1", "gone"))
        assertEquals(listOf(en), deviceLanguages(device, withUser))
        assertTrue(deviceLanguages(null, withUser).isEmpty())
    }

    @Test
    fun `resolveDictationModel follows the global pick`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        assertEquals("b", resolveDictationModel(emptyList(), "b", entries).id)
    }

    @Test
    fun `resolveDictationModel falls back to the catalog default`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        assertEquals("a", resolveDictationModel(emptyList(), null, entries).id)
        assertEquals("a", resolveDictationModel(emptyList(), "gone", entries).id)
    }

    @Test
    fun `resolveDictationModel never picks a 2-pass entry`() {
        val pass =
            entry("pass", listOf("en")).copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )
        val entries = listOf(entry("a", listOf("en"), default = true), pass)

        assertEquals("a", resolveDictationModel(emptyList(), "pass", entries).id)
    }

    @Test
    fun `resolve prefers the global pick when it covers every derived language`() {
        val entries = listOf(entry("en-default", listOf("en"), default = true), entry("mixed", listOf("en", "ru")))
        assertEquals("mixed", resolveDictationModel(listOf(en, ru), "mixed", entries).id)
    }

    @Test
    fun `resolve keeps an explicit pick even when it covers only part of the list`() {
        val entries = listOf(entry("en-only", listOf("en")), entry("en-ru", listOf("en", "ru")))
        assertEquals("en-only", resolveDictationModel(listOf(en, ru), "en-only", entries).id)
    }

    @Test
    fun `resolve falls back to coverage for an unknown pick`() {
        val entries = listOf(entry("en-only", listOf("en")), entry("en-ru", listOf("en", "ru")))
        assertEquals("en-ru", resolveDictationModel(listOf(en, ru), "gone", entries).id)
    }

    @Test
    fun `resolve picks the entry covering the most derived languages`() {
        val entries = listOf(entry("en", listOf("en")), entry("en-ru", listOf("en", "ru")))
        assertEquals("en-ru", resolveDictationModel(listOf(en, ru), null, entries).id)
    }

    @Test
    fun `resolve falls back to the default when nothing covers the first language`() {
        val entries = listOf(entry("en-default", listOf("en"), default = true), entry("ru-one", listOf("ru")))
        assertEquals("en-default", resolveDictationModel(listOf(de), null, entries).id)
    }

    @Test
    fun `resolve prefers a default covering the language over the first entry`() {
        val entries =
            listOf(
                entry("ru-one", listOf("ru")),
                entry("ru-default", listOf("ru"), default = true),
            )
        assertEquals("ru-default", resolveDictationModel(listOf(ru), null, entries).id)
    }

    @Test
    fun `resolveSecondPassModel only accepts a covering 2-pass entry`() {
        val pass =
            entry("pass", listOf("en")).copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )
        val ruPass =
            entry("ru-pass", listOf("ru")).copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )
        val entries = listOf(entry("a", listOf("en"), default = true), pass, ruPass)

        assertEquals("pass", resolveSecondPassModel(listOf(en), "pass", entries)?.id)
        assertNull(resolveSecondPassModel(listOf(en, ru), "pass", entries))
        assertNull(resolveSecondPassModel(listOf(en), "ru-pass", entries))
        assertNull(resolveSecondPassModel(listOf(en), "a", entries))
        assertNull(resolveSecondPassModel(listOf(en), "gone", entries))
        assertNull(resolveSecondPassModel(listOf(en), null, entries))
    }

    @Test
    fun `secondPassEligible needs a 2-pass entry covering the languages`() {
        val pass =
            entry("pass", listOf("en", "ru")).copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )
        assertTrue(secondPassEligible(pass, listOf(en, ru)))
        assertTrue(secondPassEligible(pass, emptyList()))
        assertFalse(secondPassEligible(pass, listOf(de)))
        assertFalse(secondPassEligible(entry("stream", listOf("en", "ru")), listOf(en)))
    }

    private companion object {
        /** A minimal built-in registry: us, ru, de, each with a language. */
        const val LAYOUTS: String =
            "us\tEnglish (US)\nlanguage=en\n" +
                "ru\tRussian\nlanguage=ru\n" +
                "de\tGerman\nlanguage=de\n"

        val en = Language.parse("en")
        val ru = Language.parse("ru")
        val de = Language.parse("de")

        val catalog: LayoutCatalog = LayoutCatalog.parse(LAYOUTS)
    }
}
