package com.blustroke.app.ui.keys

import android.content.Context

/**
 * Persists the custom registry entries next to the keybar order in the app's
 * default `SharedPreferences`. Reads are synchronous, like `ThemePrefs` and
 * `KeycapPrefs`, so the first frame already shows the stored registry.
 */
class KeyRegistryPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The stored registry; the defaults when nothing valid is stored. */
    fun load(): KeyRegistry = decodeRegistry(prefs.getString(KEY_REGISTRY, null))

    fun save(registry: KeyRegistry) {
        prefs.edit().putString(KEY_REGISTRY, encodeRegistry(registry)).apply()
    }

    private companion object {
        const val KEY_REGISTRY = "key_registry"
    }
}
