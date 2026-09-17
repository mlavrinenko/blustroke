package com.blustroke.app

import com.blustroke.app.ui.UiText
import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileBookTest {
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

    private val en = Language.parse("en")
    private val ru = Language.parse("ru")
    private val de = Language.parse("de")

    private val profiles =
        listOf(
            Profile("profile-1", "Desk", listOf("us"), listOf(en), "zipformer-en"),
            Profile("profile-2", "Laptop", listOf("ru"), listOf(ru), null),
        )

    private val fixture: Map<String, String> by lazy { readFixture() }

    private fun readFixture(): Map<String, String> {
        val text =
            checkNotNull(ProfileBookTest::class.java.getResourceAsStream("/profiles.txt")) {
                "android/fixtures/profiles.txt is not on the unit-test classpath"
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

    private val fixtureProfiles =
        listOf(
            Profile("profile-1", "Desk", listOf("us"), listOf(en), null),
            Profile("profile-2", "Laptop", listOf("ru"), listOf(ru), "t-one-ru"),
            Profile(
                "profile-3",
                "Bilingual",
                listOf("ru", "us"),
                listOf(en, ru),
                null,
                SwitchChord(Mods.GUI, 0x2c),
            ),
        )

    @Test
    fun `the tracked fixture is exactly what the codec encodes`() {
        val stored = fixture.getValue("profiles")
        assertEquals(fixtureProfiles, decodeProfiles(stored))
        assertEquals(stored, encodeProfiles(fixtureProfiles))
    }

    @Test
    fun `the tracked fixture pins the resolved active profile`() {
        val activeId = fixture.getValue("active_profile")
        assertEquals("profile-3", activeId)
        assertEquals(fixtureProfiles[2], ProfileBook(decodeProfiles(fixture.getValue("profiles")), activeId).active)
    }

    @Test
    fun `encode and decode keep every field`() {
        val decoded = decodeProfiles(encodeProfiles(profiles))
        assertEquals(profiles, decoded)
    }

    @Test
    fun `encode and decode keep several languages in order`() {
        val mixed = Profile("profile-3", "Bilingual", listOf("ru"), listOf(en, ru), null)
        val decoded = decodeProfiles(encodeProfiles(listOf(mixed)))
        assertEquals(listOf(en, ru), decoded.single().languages)
    }

    @Test
    fun `encode and decode keep the ordered layouts and the switch chord`() {
        val mixed =
            Profile(
                "profile-3",
                "Mixed",
                listOf("ru", "us"),
                listOf(en, ru),
                null,
                SwitchChord(Mods.GUI, 0x2c),
            )
        val decoded = decodeProfiles(encodeProfiles(listOf(mixed)))
        assertEquals(listOf("ru", "us"), decoded.single().layoutIds)
        assertEquals(SwitchChord(Mods.GUI, 0x2c), decoded.single().switchChord)
    }

    @Test
    fun `decode migrates a single-layout record to a one-layout list without a chord`() {
        val stored = "profile-1\u001fDesk\u001fus\u001fen\u001fzipformer-en"
        val decoded = decodeProfiles(stored).single()
        assertEquals(listOf("us"), decoded.layoutIds)
        assertNull(decoded.switchChord)
        assertNull(decoded.secondPassModelId)
    }

    @Test
    fun `decode keeps a six-field record with the second pass off`() {
        val stored = "profile-1\u001fDesk\u001fus>ru\u001fen\u001fzipformer-en\u001f8:2c"
        val decoded = decodeProfiles(stored).single()
        assertEquals(SwitchChord(Mods.GUI, 0x2c), decoded.switchChord)
        assertNull(decoded.secondPassModelId)
    }

    @Test
    fun `encode and decode keep the second-pass model`() {
        val profile =
            Profile(
                "profile-1",
                "Desk",
                listOf("us"),
                listOf(en),
                "zipformer-en",
                secondPassModelId = "moonshine-base-en-v2",
            )
        assertEquals(profile, decodeProfiles(encodeProfiles(listOf(profile))).single())
    }

    @Test
    fun `decode drops a malformed chord but keeps the profile`() {
        val stored = "profile-1\u001fDesk\u001fus>ru\u001fen\u001f\u001fZZ:QQ"
        val decoded = decodeProfiles(stored).single()
        assertEquals(listOf("us", "ru"), decoded.layoutIds)
        assertNull(decoded.switchChord)
    }

    @Test
    fun `layout signature moves with the order and the chord`() {
        val base = Profile("profile-1", "Desk", listOf("ru", "us"), emptyList(), null)
        assertEquals(base.layoutSignature(), base.copy(name = "Other").layoutSignature())
        assertTrue(base.copy(layoutIds = listOf("us", "ru")).layoutSignature() != base.layoutSignature())
        assertTrue(
            base.copy(switchChord = SwitchChord(Mods.GUI, 0x2c)).layoutSignature() !=
                base.layoutSignature(),
        )
    }

    @Test
    fun `decode migrates a single-tag record to a one-language list`() {
        val stored = "profile-1\u001fDesk\u001fus\u001fen\u001fzipformer-en"
        assertEquals(listOf(en), decodeProfiles(stored).single().languages)
    }

    @Test
    fun `decode drops blank and duplicate language tags, keeping order`() {
        val stored = "profile-1\u001fDesk\u001fus\u001fen, ,ru,en\u001f"
        assertEquals(listOf(en, ru), decodeProfiles(stored).single().languages)
    }

    @Test
    fun `decode drops malformed and duplicate records`() {
        val stored =
            listOf(
                "profile-1\u001fDesk\u001fus\u001fen\u001fzipformer-en",
                "broken",
                "profile-1\u001fAgain\u001fus\u001f\u001f",
                "profile-3\u001f\u001fus\u001fru",
                "profile-4\u001fLaptop\u001fru\u001fru\u001f",
            ).joinToString("\u001e")
        assertEquals(
            listOf(
                Profile("profile-1", "Desk", listOf("us"), listOf(en), "zipformer-en"),
                Profile("profile-4", "Laptop", listOf("ru"), listOf(ru), null),
            ),
            decodeProfiles(stored),
        )
    }

    @Test
    fun `validate refuses a blank or taken name`() {
        val book = ProfileBook(profiles, "profile-1")
        assertEquals(ProfileError.NAME_REQUIRED, book.validate("  "))
        assertEquals(ProfileError.NAME_TAKEN, book.validate("laptop"))
        assertNull(book.validate("Laptop", exceptId = "profile-2"))
        assertNull(book.validate("Phone"))
    }

    @Test
    fun `add makes the first profile active and keeps a later active`() {
        val fresh = ProfileBook(emptyList(), null).add("One", listOf("us"), listOf(en), null)
        assertEquals("profile-1", fresh.active?.id)
        val added = fresh.add("Two", listOf("ru"), listOf(ru), null)
        assertEquals("profile-1", added.active?.id)
        assertEquals(listOf("One", "Two"), added.profiles.map { it.name })
        assertEquals("Two", added.profiles[1].name)
    }

    @Test
    fun `update replaces only the named profile`() {
        val book =
            ProfileBook(profiles, "profile-2").update(
                "profile-2",
                "  Laptop  ",
                listOf("us"),
                listOf(en, ru),
                "zipformer-en",
            )
        assertEquals("Laptop", book.profiles[1].name)
        assertEquals(listOf(en, ru), book.profiles[1].languages)
        assertEquals("zipformer-en", book.profiles[1].modelId)
        assertEquals("Desk", book.profiles[0].name)
    }

    @Test
    fun `remove keeps the last profile and falls the active back`() {
        val book = ProfileBook(profiles, "profile-1")
        val removed = book.remove("profile-1")
        assertEquals(listOf("profile-2"), removed.profiles.map { it.id })
        assertEquals("profile-2", removed.activeId)
        val single = ProfileBook(listOf(profiles[0]), "profile-1")
        assertEquals(single, single.remove("profile-1"))
    }

    @Test
    fun `duplicate gets a free name and stays inactive`() {
        val book = ProfileBook(profiles, "profile-1").duplicate("profile-1")
        assertEquals("Desk copy", book.profiles[2].name)
        assertEquals("profile-1", book.activeId)
        assertEquals(profiles[0].copy(id = "profile-3", name = "Desk copy"), book.profiles[2])
    }

    @Test
    fun `activate ignores an unknown id`() {
        val book = ProfileBook(profiles, "profile-1")
        assertEquals("profile-2", book.activate("profile-2").activeId)
        assertEquals(book, book.activate("gone"))
    }

    @Test
    fun `an absent store is an empty book with no active profile`() {
        val book = profileBook(null)
        assertTrue(book.profiles.isEmpty())
        assertNull(book.active)
    }

    @Test
    fun `an empty store is left empty, never seeded`() {
        val book = profileBook(ProfileBook(emptyList(), null))
        assertTrue(book.profiles.isEmpty())
        assertNull(book.active)
    }

    @Test
    fun `an existing store is kept untouched`() {
        val stored = ProfileBook(profiles, "profile-2")
        assertEquals(stored, profileBook(stored))
    }

    @Test
    fun `a draft carries the current model, no language and the US layout`() {
        val draft = profileDraft("t-one-ru")
        assertEquals("", draft.name)
        assertEquals(listOf("us"), draft.layoutIds)
        assertTrue(draft.languages.isEmpty())
        assertEquals("t-one-ru", draft.modelId)
    }

    @Test
    fun `resolveDictationModel with no profile follows the global pick`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        assertEquals("b", resolveDictationModel(null, "b", entries).id)
    }

    @Test
    fun `resolveDictationModel with no profile falls back to the catalog default`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        assertEquals("a", resolveDictationModel(null, null, entries).id)
        assertEquals("a", resolveDictationModel(null, "gone", entries).id)
    }

    @Test
    fun `resolveDictationModel defers to a profile pin`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(en), "b")
        assertEquals("b", resolveDictationModel(profile, "a", entries).id)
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
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(en), "pass")
        assertEquals("a", resolveDictationModel(profile, null, entries).id)
    }

    @Test
    fun `resolveSecondPassModel only accepts a 2-pass entry`() {
        val pass =
            entry("pass", listOf("en")).copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )
        val entries = listOf(entry("a", listOf("en"), default = true), pass)
        val profile =
            Profile(
                "profile-1",
                "Desk",
                listOf("us"),
                listOf(en),
                "a",
                secondPassModelId = "pass",
            )

        assertEquals("pass", resolveSecondPassModel(profile, entries)?.id)
        assertNull(resolveSecondPassModel(profile.copy(secondPassModelId = "a"), entries))
        assertNull(resolveSecondPassModel(profile.copy(secondPassModelId = "gone"), entries))
        assertNull(resolveSecondPassModel(null, entries))
    }

    @Test
    fun `resolve prefers the pinned model`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        val profile = Profile("profile-2", "Desk", listOf("us"), listOf(en), "b")
        assertEquals("b", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve falls back when the pin cannot cover the language`() {
        val entries =
            listOf(
                entry("en-default", listOf("en"), default = true),
                entry("ru-one", listOf("ru")),
                entry("ru-two", listOf("ru")),
                entry("mixed", listOf("en", "ru")),
            )
        val profile = Profile("profile-2", "Laptop", listOf("ru"), listOf(ru), "en-default")
        assertEquals("ru-one", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve falls back to the catalog default for an unknown language`() {
        val entries = listOf(entry("en-default", listOf("en"), default = true), entry("ru-one", listOf("ru")))
        val profile = Profile("profile-2", "Laptop", listOf("us"), listOf(de), null)
        assertEquals("en-default", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve prefers a default covering the language over the first entry`() {
        val entries =
            listOf(
                entry("ru-one", listOf("ru")),
                entry("ru-default", listOf("ru"), default = true),
                entry("en-default", listOf("en"), default = true),
            )
        val profile = Profile("profile-2", "Laptop", listOf("ru"), listOf(ru), null)
        assertEquals("ru-default", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve ignores a pin that covers only part of the list`() {
        val entries = listOf(entry("en-only", listOf("en")), entry("mixed", listOf("en", "ru")))
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(en, ru), "en-only")
        assertEquals("mixed", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve picks the entry covering the most listed languages`() {
        val entries = listOf(entry("en", listOf("en")), entry("en-ru", listOf("en", "ru")))
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(en, ru), null)
        assertEquals("en-ru", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve keeps the first language when no entry covers the set`() {
        val entries =
            listOf(
                entry("en-default", listOf("en"), default = true),
                entry("ru-one", listOf("ru")),
            )
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(en, ru), null)
        assertEquals("en-default", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve falls back to the default when the first language has no model`() {
        val entries =
            listOf(
                entry("en-default", listOf("en"), default = true),
                entry("ru-one", listOf("ru")),
            )
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(de, ru), null)
        assertEquals("en-default", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `note is silent when the model covers the list`() {
        val catalog = LanguageCatalog.parse("en English\nru Russian")
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(en, ru), null)
        assertNull(profileModelNote(profile, entry("mixed", listOf("en", "ru")), catalog))
        val any = Profile("profile-2", "Desk", listOf("us"), emptyList(), null)
        assertNull(profileModelNote(any, entry("en", listOf("en")), catalog))
    }

    @Test
    fun `note names the languages the model cannot switch to`() {
        val catalog = LanguageCatalog.parse("en English\nru Russian")
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(en, ru), null)
        assertEquals(
            UiText(R.string.profiles_note_partial, "en-only", "English", "Russian"),
            profileModelNote(profile, entry("en-only", listOf("en")), catalog),
        )
    }

    @Test
    fun `note reports when no model covers the first language`() {
        val catalog = LanguageCatalog.parse("de German\nen English")
        val profile = Profile("profile-1", "Desk", listOf("us"), listOf(de), null)
        assertEquals(
            UiText(R.string.profiles_note_no_cover, "German", "en-default"),
            profileModelNote(profile, entry("en-default", listOf("en")), catalog),
        )
    }
}
