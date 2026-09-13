package com.blustroke.app

/**
 * One remote machine's typing setup: what to recognize ([languages], in
 * preference order), which host keyboard layout the dongle should type on
 * ([layoutId]), and which model to load ([modelId], a pin that may be null to
 * follow the languages).
 *
 * An empty [languages] means any language: the global or catalog model choice
 * decides. A non-empty list is a preference, not a promise: no single model
 * may cover every entry, so [profileModelNote] says what the chosen one
 * cannot switch to.
 *
 * A profile is deliberately just data: the resolution rules and the tolerant
 * store live in [ProfileBook], and the Android store lives in [ProfilePrefs],
 * so the interesting half is exercised by JVM tests.
 */
data class Profile(
    val id: String,
    val name: String,
    val layoutId: String,
    val languages: List<Language>,
    val modelId: String?,
)

/** A refused profile edit, with the plain-language reason the screen shows. */
enum class ProfileError(
    val description: String,
) {
    NAME_REQUIRED("Give the profile a name."),
    NAME_TAKEN("Another profile already has that name."),
    LAST_PROFILE("Keep at least one profile."),
}

/**
 * Every profile plus which one is active. The active id may name a profile
 * this build no longer has (a store from a future version, a damaged line), so
 * [active] falls back to the first profile and never returns null while any
 * profile exists.
 */
data class ProfileBook(
    val profiles: List<Profile>,
    val activeId: String?,
) {
    /** The active profile, falling back to the first one. */
    val active: Profile?
        get() = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    /** The reason [name] cannot be used for a profile, or null when it can. */
    fun validate(
        name: String,
        exceptId: String? = null,
    ): ProfileError? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return ProfileError.NAME_REQUIRED
        if (profiles.any { it.id != exceptId && it.name.equals(trimmed, ignoreCase = true) }) {
            return ProfileError.NAME_TAKEN
        }
        return null
    }

    /** Appends a profile; the first one becomes active. */
    fun add(
        name: String,
        layoutId: String,
        languages: List<Language>,
        modelId: String?,
    ): ProfileBook {
        val profile = Profile(nextId(), name.trim(), layoutId, languages.distinct(), modelId)
        return copy(profiles = profiles + profile, activeId = activeId ?: profile.id)
    }

    /** Replaces one profile's fields, keeping its id. */
    fun update(
        id: String,
        name: String,
        layoutId: String,
        languages: List<Language>,
        modelId: String?,
    ): ProfileBook =
        copy(
            profiles =
                profiles.map { profile ->
                    if (profile.id == id) {
                        profile.copy(
                            name = name.trim(),
                            layoutId = layoutId,
                            languages = languages.distinct(),
                            modelId = modelId,
                        )
                    } else {
                        profile
                    }
                },
        )

    /** Removes a profile; the last one is kept, and the active one falls back. */
    fun remove(id: String): ProfileBook {
        if (profiles.size <= 1) return this
        val remaining = profiles.filterNot { it.id == id }
        return copy(
            profiles = remaining,
            activeId = if (activeId == id) remaining.first().id else activeId,
        )
    }

    /** Copies one profile under a free name; the copy is not activated. */
    fun duplicate(id: String): ProfileBook {
        val source = profiles.firstOrNull { it.id == id } ?: return this
        val copy = source.copy(id = nextId(), name = uniqueName("${source.name} copy"))
        return copy(profiles = profiles + copy)
    }

    /** Makes [id] active; an unknown id changes nothing. */
    fun activate(id: String): ProfileBook = if (profiles.any { it.id == id }) copy(activeId = id) else this

    private fun nextId(): String {
        val taken = profiles.map { it.id }.toSet()
        var n = 1
        while ("profile-$n" in taken) n++
        return "profile-$n"
    }

    private fun uniqueName(base: String): String {
        val taken = profiles.map { it.name }.toSet()
        if (base !in taken) return base
        var n = 2
        while ("$base $n" in taken) n++
        return "$base $n"
    }
}

/**
 * The starting values a new profile's editor opens with: the US layout, no
 * language preference, and [modelId] as the pin, so the first profile a user
 * adds carries the model already in force instead of starting from Auto.
 */
fun profileDraft(modelId: String?): Profile =
    Profile(
        id = "",
        name = "",
        layoutId = LayoutCatalog.DEFAULT_ID,
        languages = emptyList(),
        modelId = modelId,
    )

/**
 * The stored book, or an empty one. The app never invents a profile, so a
 * fresh or cleared store yields no active profile and dictation falls back to
 * the global model choice and the US layout.
 */
fun profileBook(stored: ProfileBook?): ProfileBook = stored ?: ProfileBook(emptyList(), null)

/**
 * The catalog entry [profile] dictates with. The languages are a preference
 * order, so with several listed the rule is:
 *
 * - a pinned entry wins when it covers every listed language;
 * - otherwise the entry covering the most of them wins, the catalog default
 *   breaking a tie, so the first language is the one dictation falls back to;
 * - when no entry covers the first language at all, the catalog default wins,
 *   exactly as it did for a single unknown language.
 *
 * An empty list means any language: the pin wins, else the catalog default.
 */
fun resolveProfileModel(
    profile: Profile,
    entries: List<ModelEntry>,
): ModelEntry {
    require(entries.isNotEmpty()) { "the model catalog is empty" }
    val first =
        profile.languages.firstOrNull()
            ?: return entries.firstOrNull { it.id == profile.modelId } ?: entries.first { it.isDefault }
    val pinned = entries.firstOrNull { it.id == profile.modelId }
    if (pinned != null && profile.languages.all { pinned.languages.supports(it) }) return pinned
    val covering = entries.filter { it.languages.supports(first) }
    if (covering.isEmpty()) return entries.first { it.isDefault }
    val rank =
        compareBy<ModelEntry> { entry ->
            profile.languages.count { entry.languages.supports(it) }
        }.thenBy { entry -> if (entry.isDefault) 1 else 0 }
    return covering.reduce { best, entry -> if (rank.compare(entry, best) > 0) entry else best }
}

/**
 * One sentence on how well the resolved [entry] matches [profile]'s language
 * list, for the profile editor: null when the entry covers every listed
 * language (or the list is empty), otherwise what it can and cannot switch to,
 * so a partial model is never mistaken for a full one. The UI shows the loaded
 * entry's own coverage next to it; this names the gap in the user's terms.
 */
fun profileModelNote(
    profile: Profile,
    entry: ModelEntry,
    languages: LanguageCatalog,
): String? {
    if (profile.languages.isEmpty()) return null
    val covered = profile.languages.filter { entry.languages.supports(it) }
    if (covered.size == profile.languages.size) return null
    val coveredLabel = covered.joinToString(", ") { languages.name(it) }
    val missing = profile.languages.filterNot { entry.languages.supports(it) }
    val missingLabel = missing.joinToString(", ") { languages.name(it) }
    return if (covered.isEmpty()) {
        "No catalog model covers $missingLabel; dictation falls back to ${entry.name}."
    } else {
        "${entry.name} covers $coveredLabel; cannot switch to $missingLabel."
    }
}

/**
 * The catalog entry dictation uses. A profile resolves through its pin and
 * language; with no profile the global model choice wins when the catalog
 * still has it, falling back to the catalog default.
 */
fun resolveDictationModel(
    profile: Profile?,
    globalModelId: String?,
    entries: List<ModelEntry>,
): ModelEntry {
    require(entries.isNotEmpty()) { "the model catalog is empty" }
    if (profile != null) return resolveProfileModel(profile, entries)
    return entries.firstOrNull { it.id == globalModelId }
        ?: entries.firstOrNull { it.isDefault }
        ?: entries.first()
}

private const val RECORD_SEPARATOR = '\u001e'
private const val FIELD_SEPARATOR = '\u001f'
private const val LANGUAGE_SEPARATOR = ','

/**
 * Encodes the profiles, one record per line: `id, name, layout, languages,
 * model`. The languages are one comma-separated, ordered preference list.
 */
fun encodeProfiles(profiles: List<Profile>): String =
    profiles.joinToString(RECORD_SEPARATOR.toString()) { profile ->
        listOf(
            profile.id,
            profile.name,
            profile.layoutId,
            profile.languages.joinToString(LANGUAGE_SEPARATOR.toString()) { it.tag },
            profile.modelId.orEmpty(),
        ).joinToString(FIELD_SEPARATOR.toString())
    }

/**
 * Decodes stored profiles, dropping every malformed or duplicate record so a
 * damaged store degrades to fewer profiles instead of poisoning the app. One
 * record's language field is the ordered list, so a record from an older build
 * (one tag) simply migrates to a one-language list; blank tags and repeats are
 * dropped.
 */
fun decodeProfiles(stored: String?): List<Profile> {
    if (stored.isNullOrEmpty()) return emptyList()
    val profiles = mutableListOf<Profile>()
    for (record in stored.split(RECORD_SEPARATOR)) {
        if (record.isEmpty()) continue
        val fields = record.split(FIELD_SEPARATOR)
        if (fields.size != 5) continue
        val id = fields[0]
        val name = fields[1].trim()
        val layoutId = fields[2]
        if (id.isEmpty() || name.isEmpty() || layoutId.isEmpty()) continue
        if (profiles.any { it.id == id }) continue
        val languages =
            fields[3]
                .split(LANGUAGE_SEPARATOR)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { runCatching { Language.parse(it) }.getOrNull() }
                .distinct()
        profiles.add(Profile(id, name, layoutId, languages, fields[4].takeIf { it.isNotEmpty() }))
    }
    return profiles
}
