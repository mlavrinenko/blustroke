package com.blustroke.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.blustroke.proto.Mods

/**
 * The observable user-layout book: every edit validates, persists, and notifies
 * the host so the layout registry and any live session pick the change up.
 *
 * A layout a device still names cannot be deleted: [inUse] answers whether any
 * device's cycle lists an id, and [remove] refuses with [LayoutError.IN_USE]
 * instead of leaving a device pointing at nothing. Built-ins are not in the
 * book, so they can neither be edited nor deleted.
 */
class LayoutController(
    private val prefs: LayoutPrefs,
    private val inUse: (String) -> Boolean,
    private val onChanged: () -> Unit,
) {
    var book by mutableStateOf(LayoutBook(prefs.load()))
        private set

    /** Appends a layout; returns a refusal or null when saved. */
    fun add(
        name: String,
        defaultMods: Mods,
        entries: List<LayoutEntry>,
    ): LayoutError? {
        book.validate(name)?.let { return it }
        book = book.add(name, defaultMods, entries)
        save()
        return null
    }

    /** Replaces one layout; returns a refusal or null when saved. */
    fun update(
        id: String,
        name: String,
        defaultMods: Mods,
        entries: List<LayoutEntry>,
    ): LayoutError? {
        book.validate(name, exceptId = id)?.let { return it }
        val next = book.update(id, name, defaultMods, entries)
        if (next == book) return null
        book = next
        save()
        return null
    }

    /**
     * Copies one layout under a free name; an unknown id changes nothing.
     * [copyFormat] is the localized `%1$s copy` pattern.
     */
    fun duplicate(
        id: String,
        copyFormat: String,
    ) {
        val next = book.duplicate(id, copyFormat)
        if (next == book) return
        book = next
        save()
    }

    /** Removes one layout; a layout a device names is refused. */
    fun remove(id: String): LayoutError? {
        if (inUse(id)) return LayoutError.IN_USE
        val next = book.remove(id, inUse = false)
        if (next == book) return null
        book = next
        save()
        return null
    }

    private fun save() {
        prefs.save(book.layouts)
        onChanged()
    }
}
