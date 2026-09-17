package com.blustroke.app

import android.content.Context

/**
 * Persists the device book and the active id. The active id lives next to the
 * devices rather than inside the encoded list, so a device edit rewrites only
 * what changed. The old `profiles` keys are read once so an upgrade keeps the
 * devices a user already had.
 */
class DevicePrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The stored book, or null before the first device store existed. */
    fun load(): DeviceBook? {
        val stored = prefs.getString(KEY_DEVICES, null) ?: prefs.getString(LEGACY_DEVICES, null) ?: return null
        return DeviceBook(
            devices = decodeDevices(stored),
            activeId =
                (prefs.getString(KEY_ACTIVE, null) ?: prefs.getString(LEGACY_ACTIVE, null))
                    ?.takeIf { it.isNotEmpty() },
        )
    }

    /** Writes both halves; the caller has already normalized the book. */
    fun save(book: DeviceBook) {
        prefs
            .edit()
            .putString(KEY_DEVICES, encodeDevices(book.devices))
            .putString(KEY_ACTIVE, book.activeId)
            .remove(LEGACY_DEVICES)
            .remove(LEGACY_ACTIVE)
            .apply()
    }

    private companion object {
        const val KEY_DEVICES = "devices"
        const val KEY_ACTIVE = "active_device"
        const val LEGACY_DEVICES = "profiles"
        const val LEGACY_ACTIVE = "active_profile"
    }
}
