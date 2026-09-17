package com.blustroke.app

import com.blustroke.app.ui.UiText
import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord

/**
 * One remote machine's typing setup: what to recognize ([languages], in
 * preference order), the host keyboard layouts the dongle types through
 * ([layoutIds], in the order the host cycles them), the [switchChord] that
 * cycles them, which model to load ([modelId], a pin that may be null to
 * follow the languages), and which offline model re-recognizes each finalized
 * segment ([secondPassModelId], null for off).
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
    val layoutIds: List<String>,
    val languages: List<Language>,
    val modelId: String?,
    val switchChord: SwitchChord? = null,
    val secondPassModelId: String? = null,
)

/**
 * A stable key for "the live session must be rebuilt when this changes": the
 * ordered layout ids plus the switch chord, so a reorder, an added layout or a
 * new chord restarts dictation instead of leaving the old table in force.
 */
fun Profile.layoutSignature(): String {
    val layouts = layoutIds.joinToString(">")
    val chord = switchChord?.let { "${it.mods.bits.toString(16)}:${it.scancode.toString(16)}" }.orEmpty()
    return "$layouts|$chord"
}

/** A refused profile edit, with the plain-language reason the screen shows. */
enum class ProfileError(
    val descriptionRes: Int,
) {
    NAME_REQUIRED(R.string.profile_error_name),
    NAME_TAKEN(R.string.profile_error_taken),
    LAST_PROFILE(R.string.profile_error_last),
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
        layoutIds: List<String>,
        languages: List<Language>,
        modelId: String?,
        switchChord: SwitchChord? = null,
        secondPassModelId: String? = null,
    ): ProfileBook {
        val profile =
            Profile(
                nextId(),
                name.trim(),
                layoutIds.distinct(),
                languages.distinct(),
                modelId,
                switchChord,
                secondPassModelId,
            )
        return copy(profiles = profiles + profile, activeId = activeId ?: profile.id)
    }

    /** Replaces one profile's fields, keeping its id. */
    fun update(
        id: String,
        name: String,
        layoutIds: List<String>,
        languages: List<Language>,
        modelId: String?,
        switchChord: SwitchChord? = null,
        secondPassModelId: String? = null,
    ): ProfileBook =
        copy(
            profiles =
                profiles.map { profile ->
                    if (profile.id == id) {
                        profile.copy(
                            name = name.trim(),
                            layoutIds = layoutIds.distinct(),
                            languages = languages.distinct(),
                            modelId = modelId,
                            switchChord = switchChord,
                            secondPassModelId = secondPassModelId,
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
        layoutIds = listOf(LayoutCatalog.DEFAULT_ID),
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
    val streaming = entries.filter { it.isStreaming }
    require(streaming.isNotEmpty()) { "the model catalog has no streaming entries" }
    val first =
        profile.languages.firstOrNull()
            ?: return streaming.firstOrNull { it.id == profile.modelId } ?: streaming.first { it.isDefault }
    val pinned = streaming.firstOrNull { it.id == profile.modelId }
    if (pinned != null && profile.languages.all { pinned.languages.supports(it) }) return pinned
    val covering = streaming.filter { it.languages.supports(first) }
    if (covering.isEmpty()) return streaming.first { it.isDefault }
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
): UiText? {
    if (profile.languages.isEmpty()) return null
    val covered = profile.languages.filter { entry.languages.supports(it) }
    if (covered.size == profile.languages.size) return null
    val coveredLabel = covered.joinToString(", ") { languages.name(it) }
    val missing = profile.languages.filterNot { entry.languages.supports(it) }
    val missingLabel = missing.joinToString(", ") { languages.name(it) }
    return if (covered.isEmpty()) {
        UiText(R.string.profiles_note_no_cover, missingLabel, entry.name)
    } else {
        UiText(R.string.profiles_note_partial, entry.name, coveredLabel, missingLabel)
    }
}

/**
 * The catalog entry dictation uses. A profile resolves through its pin and
 * language; with no profile the global model choice wins when the catalog
 * still has it, falling back to the catalog default. Only streaming entries
 * compete: an offline entry is a second pass, never the live recognizer.
 */
fun resolveDictationModel(
    profile: Profile?,
    globalModelId: String?,
    entries: List<ModelEntry>,
): ModelEntry {
    require(entries.any { it.isStreaming }) { "the model catalog has no streaming entries" }
    if (profile != null) return resolveProfileModel(profile, entries)
    return entries.firstOrNull { it.isStreaming && it.id == globalModelId }
        ?: entries.firstOrNull { it.isStreaming && it.isDefault }
        ?: entries.first { it.isStreaming }
}

/**
 * The 2-pass entry [profile] names for its second pass, or null when the
 * profile has none or the named entry is gone or is not an offline model.
 * The mode is off by default: null is the normal case.
 */
fun resolveSecondPassModel(
    profile: Profile?,
    entries: List<ModelEntry>,
): ModelEntry? {
    val id = profile?.secondPassModelId ?: return null
    return entries.firstOrNull { it.id == id && it.mode == ModelMode.TWO_PASS }
}

private const val RECORD_SEPARATOR = '\u001e'
private const val FIELD_SEPARATOR = '\u001f'
private const val LANGUAGE_SEPARATOR = ','
private const val LAYOUT_SEPARATOR = '>'
private const val CHORD_SEPARATOR = ':'

/**
 * Encodes the profiles, one record per line: `id, name, layouts, languages,
 * model, chord, second pass`. The layouts are one ordered, host-cycle-ordered
 * list; the languages are one comma-separated, ordered preference list; the
 * chord is `mods:scancode` in hex or empty when unset; the second pass is a
 * catalog model id or empty when off.
 */
fun encodeProfiles(profiles: List<Profile>): String =
    profiles.joinToString(RECORD_SEPARATOR.toString()) { profile ->
        listOf(
            profile.id,
            profile.name,
            profile.layoutIds.joinToString(LAYOUT_SEPARATOR.toString()),
            profile.languages.joinToString(LANGUAGE_SEPARATOR.toString()) { it.tag },
            profile.modelId.orEmpty(),
            profile.switchChord
                ?.let { "${it.mods.bits.toString(16)}${CHORD_SEPARATOR}${it.scancode.toString(16)}" }
                .orEmpty(),
            profile.secondPassModelId.orEmpty(),
        ).joinToString(FIELD_SEPARATOR.toString())
    }

/**
 * Decodes stored profiles, dropping every malformed or duplicate record so a
 * damaged store degrades to fewer profiles instead of poisoning the app.
 *
 * A five-field record predates the ordered layout list and the switch chord:
 * its single layout id becomes a one-layout list and its chord is unset. A
 * six-field record predates the second pass, which stays off. Blank tags and
 * repeats are dropped; a blank or malformed chord is unset, never a reason to
 * lose the profile.
 */
fun decodeProfiles(stored: String?): List<Profile> {
    if (stored.isNullOrEmpty()) return emptyList()
    val profiles = mutableListOf<Profile>()
    for (record in stored.split(RECORD_SEPARATOR)) {
        if (record.isEmpty()) continue
        val fields = record.split(FIELD_SEPARATOR)
        if (fields.size !in MIN_FIELD_COUNT..FIELD_COUNT) continue
        val id = fields[0]
        val name = fields[1].trim()
        val layoutIds = fields[2].split(LAYOUT_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
        if (id.isEmpty() || name.isEmpty() || layoutIds.isEmpty()) continue
        if (profiles.any { it.id == id }) continue
        val languages =
            fields[3]
                .split(LANGUAGE_SEPARATOR)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { runCatching { Language.parse(it) }.getOrNull() }
                .distinct()
        val chord = if (fields.size >= CHORD_FIELD_COUNT) decodeSwitchChord(fields[5]) else null
        val secondPass = fields.getOrNull(SECOND_PASS_FIELD)?.takeIf { it.isNotEmpty() }
        profiles.add(
            Profile(id, name, layoutIds, languages, fields[4].takeIf { it.isNotEmpty() }, chord, secondPass),
        )
    }
    return profiles
}

/** The fields a stored record may have: legacy short, chord, and second pass. */
private const val MIN_FIELD_COUNT = 5
private const val CHORD_FIELD_COUNT = 6
private const val FIELD_COUNT = 7
private const val SECOND_PASS_FIELD = 6

/** `mods:scancode` in hex to a [SwitchChord], or null when it is not one. */
private fun decodeSwitchChord(field: String): SwitchChord? {
    val parts = field.split(CHORD_SEPARATOR)
    if (parts.size != 2) return null
    val mods = parts[0].toIntOrNull(16) ?: return null
    val scancode = parts[1].toIntOrNull(16) ?: return null
    if (scancode !in 0x01..0xff) return null
    return SwitchChord(Mods.fromBits(mods), scancode)
}
