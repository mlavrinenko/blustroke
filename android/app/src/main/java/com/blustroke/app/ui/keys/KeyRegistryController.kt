package com.blustroke.app.ui.keys

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The observable registry the activity builds once and the screens read.
 *
 * The constructor reads [KeyRegistryPrefs] synchronously, so the first
 * composition already has the stored entries. Every accepted edit writes
 * through to the store; a refused edit changes nothing.
 */
class KeyRegistryController(
    context: Context,
) {
    private val prefs = KeyRegistryPrefs(context)

    var registry by mutableStateOf(prefs.load())
        private set

    /** Validates without changing anything, for live editor feedback. */
    fun errorFor(
        label: String,
        usageId: Int,
        modifiers: Int,
        exceptId: String? = null,
    ): KeyRegistryError? = registry.validate(label, usageId, modifiers, exceptId)

    /** Adds a validated entry; returns the refusal, or null when saved. */
    fun add(
        label: String,
        usageId: Int,
        modifiers: Int,
    ): KeyRegistryError? {
        val error = registry.validate(label, usageId, modifiers)
        if (error != null) return error
        commit(registry.add(label, usageId, modifiers))
        return null
    }

    /** Rewrites a validated custom entry; returns the refusal, or null. */
    fun update(
        id: String,
        label: String,
        usageId: Int,
        modifiers: Int,
    ): KeyRegistryError? {
        val error = registry.validate(label, usageId, modifiers, exceptId = id)
        if (error != null) return error
        commit(registry.update(id, label, usageId, modifiers))
        return null
    }

    /** Removes a custom entry; a default id is ignored. */
    fun remove(id: String) {
        commit(registry.remove(id))
    }

    private fun commit(next: KeyRegistry) {
        registry = next
        prefs.save(next)
    }
}
