package com.blustroke.app

import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord
import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun `layout signature moves with the order and the chord`() {
        val base = Device("device-1", "Desk", listOf("ru", "us"))
        assertEquals(base.layoutSignature(), base.copy(name = "Other").layoutSignature())
        assertTrue(base.copy(layoutIds = listOf("us", "ru")).layoutSignature() != base.layoutSignature())
        assertTrue(
            base.copy(switchChord = SwitchChord(Mods.GUI, 0x2c)).layoutSignature() !=
                base.layoutSignature(),
        )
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
        val fresh = DeviceBook(emptyList(), null).add("One", listOf("us"), null)
        assertEquals("device-1", fresh.active?.id)
        val added = fresh.add("Two", listOf("ru"), null)
        assertEquals("device-1", added.active?.id)
        assertEquals(listOf("One", "Two"), added.devices.map { it.name })
    }

    @Test
    fun `update replaces only the named device`() {
        val book =
            DeviceBook(devices, "device-2").update(
                "device-2",
                "  Laptop  ",
                listOf("us"),
                SwitchChord(Mods.GUI, 0x2c),
            )
        assertEquals("Laptop", book.devices[1].name)
        assertEquals(listOf("us"), book.devices[1].layoutIds)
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
        val book = DeviceBook(devices, "device-1").duplicate("device-1")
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
    }

    @Test
    fun `a draft can be prefilled by the activation flow`() {
        val draft = deviceDraft(name = "Russian", layoutIds = listOf("ru"))
        assertEquals("Russian", draft.name)
        assertEquals(listOf("ru"), draft.layoutIds)
    }

    @Test
    fun `resolveDictationModel follows the global pick`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        assertEquals("b", resolveDictationModel(null, "b", entries).id)
        val device = Device("device-1", "Desk", listOf("us"))
        assertEquals("b", resolveDictationModel(device, "b", entries).id)
    }

    @Test
    fun `resolveDictationModel falls back to the catalog default`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        assertEquals("a", resolveDictationModel(null, null, entries).id)
        assertEquals("a", resolveDictationModel(null, "gone", entries).id)
    }

    @Test
    fun `resolveDictationModel never picks a 2-pass entry`() {
        val pass =
            entry("pass", listOf("en")).copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )
        val entries = listOf(entry("a", listOf("en"), default = true), pass)

        assertEquals("a", resolveDictationModel(null, "pass", entries).id)
    }

    @Test
    fun `resolveSecondPassModel only accepts a 2-pass entry`() {
        val pass =
            entry("pass", listOf("en")).copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )
        val entries = listOf(entry("a", listOf("en"), default = true), pass)

        assertEquals("pass", resolveSecondPassModel("pass", entries)?.id)
        assertNull(resolveSecondPassModel("a", entries))
        assertNull(resolveSecondPassModel("gone", entries))
        assertNull(resolveSecondPassModel(null, entries))
    }
}
