package com.blustroke.app.ui.settings

import android.content.Context

/**
 * Persists the per-app language choice on Android 12 and below, where there is
 * no framework `LocaleManager`. On Android 13+ the choice lives in the platform
 * (`LocaleManager`), so this store is only read and written by the fallback.
 *
 * An empty tag means "follow the system", which is also the default.
 */
class LanguagePrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The stored BCP-47 tag, or an empty string for the system default. */
    fun load(): String = prefs.getString(KEY_LANGUAGE, null).orEmpty()

    /** Stores [tag]; an empty tag restores the system default. */
    fun save(tag: String) {
        prefs.edit().putString(KEY_LANGUAGE, tag).apply()
    }

    private companion object {
        const val KEY_LANGUAGE = "app_language"
    }
}
