package com.blustroke.app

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

    private val profiles = listOf(
        Profile("profile-1", "Desk", "us", en, "zipformer-en"),
        Profile("profile-2", "Laptop", "ru", ru, null),
    )

    @Test
    fun `encode and decode keep every field`() {
        val decoded = decodeProfiles(encodeProfiles(profiles))
        assertEquals(profiles, decoded)
    }

    @Test
    fun `decode drops malformed and duplicate records`() {
        val stored = listOf(
            "profile-1\u001fDesk\u001fus\u001fen\u001fzipformer-en",
            "broken",
            "profile-1\u001fAgain\u001fus\u001f\u001f",
            "profile-3\u001f\u001fus\u001fru",
            "profile-4\u001fLaptop\u001fru\u001fru\u001f",
        ).joinToString("\u001e")
        assertEquals(
            listOf(
                Profile("profile-1", "Desk", "us", en, "zipformer-en"),
                Profile("profile-4", "Laptop", "ru", ru, null),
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
        val fresh = ProfileBook(emptyList(), null).add("One", "us", en, null)
        assertEquals("profile-1", fresh.active?.id)
        val added = fresh.add("Two", "ru", ru, null)
        assertEquals("profile-1", added.active?.id)
        assertEquals(listOf("One", "Two"), added.profiles.map { it.name })
        assertEquals("Two", added.profiles[1].name)
    }

    @Test
    fun `update replaces only the named profile`() {
        val book = ProfileBook(profiles, "profile-2").update(
            "profile-2",
            "  Laptop  ",
            "us",
            en,
            "zipformer-en",
        )
        assertEquals("Laptop", book.profiles[1].name)
        assertEquals(en, book.profiles[1].language)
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
    fun `a draft carries the current model and the US layout`() {
        val draft = profileDraft("t-one-ru")
        assertEquals("", draft.name)
        assertEquals("us", draft.layoutId)
        assertNull(draft.language)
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
        val profile = Profile("profile-1", "Desk", "us", en, "b")
        assertEquals("b", resolveDictationModel(profile, "a", entries).id)
    }

    @Test
    fun `resolve prefers the pinned model`() {
        val entries = listOf(entry("a", listOf("en"), default = true), entry("b", listOf("en")))
        val profile = Profile("profile-2", "Desk", "us", en, "b")
        assertEquals("b", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve falls back when the pin cannot cover the language`() {
        val entries = listOf(
            entry("en-default", listOf("en"), default = true),
            entry("ru-one", listOf("ru")),
            entry("ru-two", listOf("ru")),
            entry("mixed", listOf("en", "ru")),
        )
        val profile = Profile("profile-2", "Laptop", "ru", ru, "en-default")
        assertEquals("ru-one", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve falls back to the catalog default for an unknown language`() {
        val entries = listOf(entry("en-default", listOf("en"), default = true), entry("ru-one", listOf("ru")))
        val profile = Profile("profile-2", "Laptop", "us", Language.parse("de"), null)
        assertEquals("en-default", resolveProfileModel(profile, entries).id)
    }

    @Test
    fun `resolve prefers a default covering the language over the first entry`() {
        val entries = listOf(
            entry("ru-one", listOf("ru")),
            entry("ru-default", listOf("ru"), default = true),
            entry("en-default", listOf("en"), default = true),
        )
        val profile = Profile("profile-2", "Laptop", "ru", ru, null)
        assertEquals("ru-default", resolveProfileModel(profile, entries).id)
    }
}
