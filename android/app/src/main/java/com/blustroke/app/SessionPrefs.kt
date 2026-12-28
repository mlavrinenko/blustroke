package com.blustroke.app

import android.content.Context

const val DEFAULT_KEEP_RECORDINGS: Boolean = false

/**
 * Persists the session-recording switch.
 */
class SessionPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    fun keepRecordings(): Boolean = prefs.getBoolean(KEY_KEEP, DEFAULT_KEEP_RECORDINGS)

    fun setKeepRecordings(keep: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP, keep).apply()
    }

    private companion object {
        const val KEY_KEEP = "session_keep_recordings"
    }
}
