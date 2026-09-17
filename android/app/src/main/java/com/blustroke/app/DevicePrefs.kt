package com.blustroke.app

import android.content.Context

/**
 * Persists the profile book and the active id. The active id lives next to the
 * profiles rather than inside the encoded list, so a profile edit rewrites only
 * what changed.
 */
class ProfilePrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The stored book, or null before the first profile store existed. */
    fun load(): ProfileBook? {
        val stored = prefs.getString(KEY_PROFILES, null) ?: return null
        return ProfileBook(
            profiles = decodeProfiles(stored),
            activeId = prefs.getString(KEY_ACTIVE, null)?.takeIf { it.isNotEmpty() },
        )
    }

    /** Writes both halves; the caller has already normalized the book. */
    fun save(book: ProfileBook) {
        prefs
            .edit()
            .putString(KEY_PROFILES, encodeProfiles(book.profiles))
            .putString(KEY_ACTIVE, book.activeId)
            .apply()
    }

    private companion object {
        const val KEY_PROFILES = "profiles"
        const val KEY_ACTIVE = "active_profile"
    }
}
