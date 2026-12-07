package com.blustroke.app

import android.content.Context

/** Persists every device's hotword list, one entry per device id, in `SharedPreferences`. */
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

    fun remove(deviceId: String) {
        prefs.edit().remove(key(deviceId)).apply()
    }

    private fun key(deviceId: String): String = "$KEY_PREFIX$deviceId"

    private companion object {
        const val KEY_PREFIX = "hotwords_"
    }
}
