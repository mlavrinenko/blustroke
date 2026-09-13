package com.blustroke.app

/**
 * One remote machine's typing setup: what to recognize ([language]), which
 * host keyboard layout the dongle should type on ([layoutId]), and which model
 * to load ([modelId], a pin that may be null to follow the language).
 *
 * A profile is deliberately just data: the resolution rules and the tolerant
 * store live in [ProfileBook], and the Android store lives in [ProfilePrefs],
 * so the interesting half is exercised by JVM tests.
 */
data class Profile(
    val id: String,
    val name: String,
    val layoutId: String,
    val language: Language?,
    val modelId: String?,
)

/** A refused profile edit, with the plain-language reason the screen shows. */
enum class ProfileError(val description: String) {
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
data class ProfileBook(val profiles: List<Profile>, val activeId: String?) {

    /** The active profile, falling back to the first one. */
    val active: Profile?
        get() = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    /** The reason [name] cannot be used for a profile, or null when it can. */
    fun validate(name: String, exceptId: String? = null): ProfileError? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return ProfileError.NAME_REQUIRED
        if (profiles.any { it.id != exceptId && it.name.equals(trimmed, ignoreCase = true) }) {
            return ProfileError.NAME_TAKEN
        }
        return null
    }

    /** Appends a profile; the first one becomes active. */
    fun add(name: String, layoutId: String, language: Language?, modelId: String?): ProfileBook {
        val profile = Profile(nextId(), name.trim(), layoutId, language, modelId)
        return copy(profiles = profiles + profile, activeId = activeId ?: profile.id)
    }

    /** Replaces one profile's fields, keeping its id. */
    fun update(
        id: String,
        name: String,
        layoutId: String,
        language: Language?,
        modelId: String?,
    ): ProfileBook = copy(
        profiles = profiles.map { profile ->
            if (profile.id == id) {
                profile.copy(
                    name = name.trim(),
                    layoutId = layoutId,
                    language = language,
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
    fun activate(id: String): ProfileBook =
        if (profiles.any { it.id == id }) copy(activeId = id) else this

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

/** A fresh book with one profile that preserves the pre-profiles model choice. */
fun defaultProfileBook(modelId: String?): ProfileBook {
    val profile = Profile(
        id = "profile-1",
        name = "Default",
        layoutId = LayoutCatalog.DEFAULT_ID,
        language = null,
        modelId = modelId,
    )
    return ProfileBook(profiles = listOf(profile), activeId = profile.id)
}

/**
 * The stored book when it has any profile, or a migrated default. A store with
 * no usable profile is treated as absent, so a damaged store never leaves the
 * app without a profile to dictate with.
 */
fun profileBook(stored: ProfileBook?, legacyModelId: String?): ProfileBook =
    stored?.takeIf { it.profiles.isNotEmpty() } ?: defaultProfileBook(legacyModelId)

/**
 * The catalog entry [profile] dictates with: its pinned model when that entry
 * exists and covers the language, otherwise a model that covers the language
 * (the catalog default first), otherwise the catalog default.
 */
fun resolveProfileModel(profile: Profile?, entries: List<ModelEntry>): ModelEntry {
    require(entries.isNotEmpty()) { "the model catalog is empty" }
    val language = profile?.language
    val covering = entries.filter { language == null || it.languages.supports(language) }
    val pinned = entries.firstOrNull { it.id == profile?.modelId }
    if (pinned != null && (language == null || pinned.languages.supports(language))) return pinned
    return covering.firstOrNull { it.isDefault }
        ?: covering.firstOrNull()
        ?: entries.first { it.isDefault }
}

private const val RECORD_SEPARATOR = '\u001e'
private const val FIELD_SEPARATOR = '\u001f'

/** Encodes the profiles, one record per line: `id, name, layout, language, model`. */
fun encodeProfiles(profiles: List<Profile>): String =
    profiles.joinToString(RECORD_SEPARATOR.toString()) { profile ->
        listOf(
            profile.id,
            profile.name,
            profile.layoutId,
            profile.language?.tag.orEmpty(),
            profile.modelId.orEmpty(),
        ).joinToString(FIELD_SEPARATOR.toString())
    }

/**
 * Decodes stored profiles, dropping every malformed or duplicate record so a
 * damaged store degrades to fewer profiles instead of poisoning the app.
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
        val language = fields[3].takeIf { it.isNotEmpty() }?.let {
            runCatching { Language.parse(it) }.getOrNull()
        }
        profiles.add(Profile(id, name, layoutId, language, fields[4].takeIf { it.isNotEmpty() }))
    }
    return profiles
}
