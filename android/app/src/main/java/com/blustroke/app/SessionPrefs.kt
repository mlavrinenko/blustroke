package com.blustroke.app

import android.content.Context

/**
 * Recording is on by default: it is what makes a session reopenable. */
const val DEFAULT_KEEP_RECORDINGS: Boolean = true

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
