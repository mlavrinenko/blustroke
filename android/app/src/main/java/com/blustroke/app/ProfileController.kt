package com.blustroke.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.blustroke.proto.SwitchChord

/**
 * The observable profile book: every edit validates, persists, and notifies the
 * host so the active profile change reaches the recognizer and the live session.
 *
 * The book starts empty on a fresh install. No profile is created
 * automatically: the user adds the first one, and until then dictation uses the
 * global model choice and the US layout.
 */
class ProfileController(
    private val prefs: ProfilePrefs,
    private val onChanged: () -> Unit,
) {
    var book by mutableStateOf(profileBook(prefs.load()))
        private set

    /** The active profile, or null while the user has added none. */
    val active: Profile? get() = book.active

    /** Appends a profile; returns a refusal or null when saved. */
    fun add(
        name: String,
        layoutIds: List<String>,
        languages: List<Language>,
        modelId: String?,
        switchChord: SwitchChord?,
        secondPassModelId: String? = null,
    ): ProfileError? {
        book.validate(name)?.let { return it }
        book = book.add(name, layoutIds, languages, modelId, switchChord, secondPassModelId)
        save()
        return null
    }

    /** Replaces one profile; returns a refusal or null when saved. */
    fun update(
        id: String,
        name: String,
        layoutIds: List<String>,
        languages: List<Language>,
        modelId: String?,
        switchChord: SwitchChord?,
        secondPassModelId: String? = null,
    ): ProfileError? {
        book.validate(name, exceptId = id)?.let { return it }
        val next = book.update(id, name, layoutIds, languages, modelId, switchChord, secondPassModelId)
        if (next == book) return null
        book = next
        save()
        return null
    }

    /** Removes one profile; the last one is refused so the app keeps a choice. */
    fun remove(id: String): ProfileError? {
        val next = book.remove(id)
        if (next == book) return ProfileError.LAST_PROFILE
        book = next
        save()
        return null
    }

    /** Copies one profile under a free name; the copy is not activated. */
    fun duplicate(id: String) {
        val next = book.duplicate(id)
        if (next == book) return
        book = next
        save()
    }

    /** Makes one profile active; the host reloads the recognizer. */
    fun activate(id: String) {
        if (book.activeId == id) return
        book = book.activate(id)
        save()
    }

    /** Pins the active profile to [modelId], or clears the pin when null. */
    fun setModel(modelId: String?) {
        val profile = book.active ?: return
        if (profile.modelId == modelId) return
        book =
            book.update(
                profile.id,
                profile.name,
                profile.layoutIds,
                profile.languages,
                modelId,
                profile.switchChord,
                profile.secondPassModelId,
            )
        save()
    }

    private fun save() {
        prefs.save(book)
        onChanged()
    }
}
