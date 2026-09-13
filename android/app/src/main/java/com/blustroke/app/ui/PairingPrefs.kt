package com.blustroke.app.ui

import android.content.Context

/**
 * Persists whether the first-run pairing overlay has been shown.
 *
 * The same `blustroke` store as [ThemePrefs]; the flag flips when the user
 * chooses Pair now or Skip for now, so the overlay appears once per install.
 */
class PairingPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    fun shown(): Boolean = prefs.getBoolean(KEY_SHOWN, false)

    fun markShown() {
        prefs.edit().putBoolean(KEY_SHOWN, true).apply()
    }

    private companion object {
        const val KEY_SHOWN = "pairing_shown"
    }
}
