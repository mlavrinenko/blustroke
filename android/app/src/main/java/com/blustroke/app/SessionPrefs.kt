package com.blustroke.app

import android.content.Context

/** Recording is on by default: it is what makes a session reopenable. */
const val DEFAULT_KEEP_RECORDINGS: Boolean = true

/**
 * Persists the session-recording switch. Off means Listen writes no audio at
 * all — no file, no directory — so a user who does not want recordings on the
 * phone pays nothing. The store is plain SharedPreferences beside the model,
 * theme and diarization stores.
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
