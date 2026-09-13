package com.blustroke.app

import android.content.Context

/**
 * Persists the text commands next to the key registry and the keybar order in
 * the app's default `SharedPreferences`. Reads are synchronous, like
 * `KeyRegistryPrefs`, so the first frame already has the stored commands.
 */
class CommandPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The stored commands; the empty store when nothing valid is stored. */
    fun load(): CommandStore = decodeCommands(prefs.getString(KEY_COMMANDS, null))

    fun save(store: CommandStore) {
        prefs.edit().putString(KEY_COMMANDS, encodeCommands(store)).apply()
    }

    private companion object {
        const val KEY_COMMANDS = "commands"
    }
}
