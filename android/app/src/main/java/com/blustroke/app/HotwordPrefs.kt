package com.blustroke.app

import android.content.Context

/**
 * Persists every device's hotword list in the app's default
 * `SharedPreferences`, one entry per device id, so a name entered for one host
 * never biases another host's recognizer. Reads are synchronous, like the
 * command store, so the first frame already has the stored list.
 */
class HotwordPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The stored list for one device; empty when it has none. */
    fun load(deviceId: String): List<Hotword> = parseHotwords(prefs.getString(key(deviceId), null))

    fun save(
        deviceId: String,
        hotwords: List<Hotword>,
    ) {
        val edit = prefs.edit()
        if (hotwords.isEmpty()) {
            edit.remove(key(deviceId))
        } else {
            edit.putString(key(deviceId), encodeHotwords(hotwords))
        }
        edit.apply()
    }

    /**
     * Drops a deleted device's list. Device ids are reused, so leaving the
     * entry behind would hand the old machine's names to its replacement.
     */
    fun remove(deviceId: String) {
        prefs.edit().remove(key(deviceId)).apply()
    }

    private fun key(deviceId: String): String = "$KEY_PREFIX$deviceId"

    private companion object {
        const val KEY_PREFIX = "hotwords_"
    }
}
