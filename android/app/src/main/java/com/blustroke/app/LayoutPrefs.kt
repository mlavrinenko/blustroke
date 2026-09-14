package com.blustroke.app

import android.content.Context

/**
 * Persists the user's keyboard layouts, keyed beside the profile store. The
 * codec is [encodeLayouts]/[decodeLayouts], so a malformed record is dropped
 * rather than crashing the app; built-ins are not stored here at all.
 */
class LayoutPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The stored layouts, empty before the user has defined any. */
    fun load(): List<StoredLayout> = decodeLayouts(prefs.getString(KEY_LAYOUTS, null))

    /** Writes the book; the caller has already normalized it. */
    fun save(layouts: List<StoredLayout>) {
        prefs.edit().putString(KEY_LAYOUTS, encodeLayouts(layouts)).apply()
    }

    private companion object {
        const val KEY_LAYOUTS = "layouts"
    }
}
