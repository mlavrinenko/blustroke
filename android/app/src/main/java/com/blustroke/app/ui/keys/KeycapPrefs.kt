package com.blustroke.app.ui.keys

import android.content.Context

/**
 * Persists the visible keycaps and their order in the app's default
 * `SharedPreferences`. Reads are synchronous, like `ThemePrefs`, so the first
 * frame already shows the stored bar.
 */
class KeycapPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The stored keys, or the defaults when nothing valid is stored. */
    fun load(catalog: List<Keycap>): List<Keycap> =
        decodeKeyIds(prefs.getString(KEY_KEYS, null), catalog)

    fun save(keys: List<Keycap>) {
        prefs.edit().putString(KEY_KEYS, encodeKeyIds(keys)).apply()
    }

    private companion object {
        const val KEY_KEYS = "keycap_ids"
    }
}
